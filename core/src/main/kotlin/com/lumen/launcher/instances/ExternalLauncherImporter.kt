package com.lumen.launcher.instances

import com.lumen.launcher.content.InstalledContentService
import com.lumen.launcher.downloader.DownloadRequest
import com.lumen.launcher.downloader.DownloadState
import com.lumen.launcher.downloader.Downloader
import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.SafePaths
import com.lumen.launcher.util.UrlSafety
import com.lumen.launcher.util.lumenError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlin.coroutines.cancellation.CancellationException

/** External launcher or package format recognized by [ExternalLauncherImporter]. */
enum class ExternalLauncherKind {
    OFFICIAL,
    PRISM_MULTIMC,
    MODRINTH_APP,
    TLAUNCHER,
    CUSTOM_FOLDER,
    ARCHIVE_MRPACK,
    ARCHIVE_ZIP,
}

/** One discovered external profile or manually selected folder/archive ready for import. */
data class DiscoveredExternalProfile(
    val id: String,
    val source: ExternalLauncherKind,
    val name: String,
    val gameVersion: String,
    val loaderKind: LoaderKind?,
    val loaderVersion: String?,
    val rootDir: Path,
    val gameDir: Path,
    val isArchive: Boolean = false,
    val modsCount: Int = 0,
    val hasConfig: Boolean = false,
    val hasSaves: Boolean = false,
    val savesSizeBytes: Long = 0L,
)

/** User-selectable categories when importing an external profile or archive. */
data class ExternalImportOptions(
    val importMods: Boolean = true,
    val importConfig: Boolean = true,
    val importSaves: Boolean = false,
    val importResourcePacks: Boolean = true,
    val importShaderPacks: Boolean = true,
    val customName: String? = null,
)

/** Hardened resource ceilings applied to every external import to block zip bombs and DoS. */
data class ExternalImportLimits(
    val maxFileCount: Int = DEFAULT_MAX_FILE_COUNT,
    val maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    val maxSingleFileBytes: Long = DEFAULT_MAX_SINGLE_FILE_BYTES,
    val maxArchiveEntries: Int = DEFAULT_MAX_ARCHIVE_ENTRIES,
    val maxMrpackDownloads: Int = DEFAULT_MAX_MRPACK_DOWNLOADS,
) {
    companion object {
        const val DEFAULT_MAX_FILE_COUNT = 25_000
        const val DEFAULT_MAX_TOTAL_BYTES = 4L * 1024L * 1024L * 1024L // 4 GiB
        const val DEFAULT_MAX_SINGLE_FILE_BYTES = 512L * 1024L * 1024L // 512 MiB
        const val DEFAULT_MAX_ARCHIVE_ENTRIES = 25_000
        const val DEFAULT_MAX_MRPACK_DOWNLOADS = 1_500
    }
}

/** Summary of a completed external import. */
data class ExternalImportResult(
    val instance: Instance,
    val copiedFiles: Int,
    val downloadedFiles: Int,
    val skippedSecretFiles: Int,
    val skippedSymlinks: Int,
    val skippedFiles: Int,
)

/** Progress events emitted while importing an external profile or archive. */
sealed interface ExternalImportProgress {
    data class Scanning(val label: String) : ExternalImportProgress
    data class Copying(val copiedFiles: Int, val totalFiles: Int, val currentFile: String) : ExternalImportProgress
    data class Downloading(val completed: Int, val total: Int, val fileName: String) : ExternalImportProgress
    data class Done(val result: ExternalImportResult) : ExternalImportProgress
}

/**
 * Read-only auto-discoverer and hardened importer for external Minecraft launchers and packages.
 *
 * Supported auto-discovery roots on Windows (strictly read-only):
 * - Official Minecraft Launcher (`%APPDATA%\.minecraft\launcher_profiles.json`)
 * - Prism Launcher / MultiMC (`%APPDATA%\PrismLauncher\instances\`, `%APPDATA%\MultiMC\instances\`)
 * - Modrinth App (`%APPDATA%\ModrinthApp\profiles\`, `%APPDATA%\com.modrinth.theseus\profiles\`)
 * - TLauncher (`%APPDATA%\.minecraft\versions\`)
 *
 * Also supports manual selection of any instance folder or `.mrpack` / `.zip` archive.
 *
 * Security invariants:
 * - Never modifies or deletes files inside source launchers.
 * - Rejects or skips all symbolic links and Windows NTFS junctions (`NOFOLLOW_LINKS`).
 * - Validates every relative path through [SafePaths].
 * - Never copies authentication, account, token, or private key files.
 * - Validates every `.mrpack` download URL through [UrlSafety.isTrustedContentUrl].
 * - Enforces hard file-count, entry-count, single-file, and total decompressed byte ceilings.
 * - Writes atomically (`*.part` + move) and rolls back cleanly on cancellation or failure.
 */
class ExternalLauncherImporter(
    private val instanceService: InstanceService,
    private val downloader: Downloader,
    private val installedContent: InstalledContentService? = null,
    private val limits: ExternalImportLimits = ExternalImportLimits(),
    private val allowLoopbackHttpForTests: Boolean = false,
) {
    private val log = Log.get("ExternalLauncherImporter")

    // -- auto-discovery (read-only) -----------------------------------------

    /**
     * Scan standard Windows launcher directories in read-only mode and return discovered profiles.
     */
    suspend fun discover(
        appDataDir: Path? = defaultAppDataDir(),
    ): List<DiscoveredExternalProfile> = withContext(Dispatchers.IO) {
        val root = appDataDir?.toAbsolutePath()?.normalize() ?: return@withContext emptyList()
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return@withContext emptyList()

        val discovered = ArrayList<DiscoveredExternalProfile>()
        val officialKeys = HashSet<String>()

        // 1. Official Minecraft Launcher (%APPDATA%\.minecraft\launcher_profiles.json)
        val dotMinecraft = root.resolve(".minecraft")
        val officialProfiles = discoverOfficialLauncher(dotMinecraft)
        officialProfiles.forEach { profile ->
            discovered += profile
            officialKeys += "${profile.gameDir.toAbsolutePath().normalize()}|${profile.gameVersion.lowercase()}|${profile.loaderKind?.name.orEmpty()}"
        }

        // 2. Prism Launcher & MultiMC (%APPDATA%\PrismLauncher\instances\, %APPDATA%\MultiMC\instances\)
        for (launcherFolder in listOf("PrismLauncher", "MultiMC")) {
            discovered += discoverPrismOrMultiMc(root.resolve(launcherFolder).resolve("instances"))
        }

        // 3. Modrinth App (%APPDATA%\ModrinthApp\profiles\ and legacy com.modrinth.theseus\profiles\)
        for (modrinthFolder in listOf("ModrinthApp", "com.modrinth.theseus")) {
            discovered += discoverModrinthApp(root.resolve(modrinthFolder).resolve("profiles"))
        }

        // 4. TLauncher (%APPDATA%\.minecraft\versions\)
        discoverTLauncher(dotMinecraft).forEach { profile ->
            val key = "${profile.gameDir.toAbsolutePath().normalize()}|${profile.gameVersion.lowercase()}|${profile.loaderKind?.name.orEmpty()}"
            if (key !in officialKeys) {
                discovered += profile
            }
        }

        discovered.distinctBy { it.id }
            .sortedWith(compareBy({ it.source.ordinal }, { it.name.lowercase() }))
    }

    /** Inspect a manually picked external instance folder (read-only). */
    suspend fun inspectFolder(folder: Path): DiscoveredExternalProfile = withContext(Dispatchers.IO) {
        val normalized = folder.toAbsolutePath().normalize()
        if (!Files.isDirectory(normalized, LinkOption.NOFOLLOW_LINKS) || isSymbolicLinkOrJunction(normalized)) {
            throw lumenError(
                ErrorCode.NOT_FOUND,
                "Selected folder does not exist or is a symbolic link: ${normalized.fileName}",
            )
        }

        // Detect Prism/MultiMC layout if instance.cfg or mmc-pack.json sits in the chosen folder.
        val cfgFile = normalized.resolve("instance.cfg")
        val mmcPackFile = normalized.resolve("mmc-pack.json")
        if (Files.isRegularFile(cfgFile, LinkOption.NOFOLLOW_LINKS) ||
            Files.isRegularFile(mmcPackFile, LinkOption.NOFOLLOW_LINKS)
        ) {
            parsePrismInstance(normalized)?.let { return@withContext it }
        }

        // Detect Modrinth App layout if profile.json sits in the chosen folder.
        val modrinthProfile = normalized.resolve("profile.json")
        if (Files.isRegularFile(modrinthProfile, LinkOption.NOFOLLOW_LINKS)) {
            parseModrinthProfile(normalized)?.let { return@withContext it }
        }

        // Generic folder: support either direct gameDir or a wrapper containing .minecraft/ / minecraft/.
        val gameDir = resolveNestedGameDir(normalized)
        val rawName = normalized.fileName?.toString()?.takeIf { it.isNotBlank() } ?: "Imported Instance"
        val (inferredVersion, inferredLoader, inferredLoaderVersion) = inferVersionAndLoaderFromFolder(normalized, gameDir)
        buildProfileStats(
            id = "folder:${normalized}",
            source = ExternalLauncherKind.CUSTOM_FOLDER,
            name = rawName,
            gameVersion = inferredVersion ?: DEFAULT_FALLBACK_GAME_VERSION,
            loaderKind = inferredLoader,
            loaderVersion = inferredLoaderVersion,
            rootDir = normalized,
            gameDir = gameDir,
        )
    }

    /** Inspect a manually picked `.mrpack` or `.zip` modpack archive (read-only). */
    suspend fun inspectArchive(archive: Path): DiscoveredExternalProfile = withContext(Dispatchers.IO) {
        val normalized = archive.toAbsolutePath().normalize()
        if (!Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS) || isSymbolicLinkOrJunction(normalized)) {
            throw lumenError(
                ErrorCode.NOT_FOUND,
                "Selected archive does not exist or is a symbolic link: ${normalized.fileName}",
            )
        }
        val fileName = normalized.fileName?.toString().orEmpty()
        val lower = fileName.lowercase()
        if (!lower.endsWith(".mrpack") && !lower.endsWith(".zip")) {
            throw lumenError(
                ErrorCode.INCOMPATIBLE,
                "Only .mrpack and .zip archives are supported.",
            )
        }

        val probe = probeArchiveMetadata(normalized)
        val kind = if (probe.format == InstanceFormat.MODRINTH_MRPACK || lower.endsWith(".mrpack")) {
            ExternalLauncherKind.ARCHIVE_MRPACK
        } else {
            ExternalLauncherKind.ARCHIVE_ZIP
        }
        DiscoveredExternalProfile(
            id = "archive:$normalized",
            source = kind,
            name = probe.name.ifBlank { fileName.substringBeforeLast('.') },
            gameVersion = probe.gameVersion.ifBlank { DEFAULT_FALLBACK_GAME_VERSION },
            loaderKind = probe.loaderKind,
            loaderVersion = probe.loaderVersion,
            rootDir = normalized,
            gameDir = normalized,
            isArchive = true,
            modsCount = probe.modsCount,
            hasConfig = probe.hasConfig,
            hasSaves = probe.hasSaves,
            savesSizeBytes = probe.savesSizeBytes,
        )
    }

    // -- import execution ---------------------------------------------------

    /**
     * Import [profile] into a fresh Lumen Launcher instance with full path/URL/secret hardening.
     *
     * Never writes anything into [profile.rootDir] or [profile.gameDir]. On cancellation or any
     * error, the partially created instance row and directory are rolled back completely.
     */
    fun importProfile(
        profile: DiscoveredExternalProfile,
        options: ExternalImportOptions = ExternalImportOptions(),
        memoryMb: Int = 4096,
        jvmArgs: List<String> = emptyList(),
    ): Flow<ExternalImportProgress> = channelFlow {
        val ctx = currentCoroutineContext()
        val checkCancelled: () -> Unit = { ctx.ensureActive() }
        checkCancelled()

        send(ExternalImportProgress.Scanning(profile.name))

        val requestedName = options.customName?.trim()?.takeIf { it.isNotEmpty() } ?: profile.name
        val uniqueName = allocateUniqueInstanceName(requestedName)
        val safeGameVersion = profile.gameVersion.trim().ifEmpty { DEFAULT_FALLBACK_GAME_VERSION }
        val resolvedVersionId = InstanceTarget(
            gameVersion = safeGameVersion,
            loaderKind = profile.loaderKind,
            loaderVersion = profile.loaderVersion,
        ).profileId() ?: if (profile.loaderKind != null) {
            "$safeGameVersion-${profile.loaderKind.apiToken}"
        } else {
            safeGameVersion
        }

        val created = instanceService.create(
            InstanceDraft(
                name = uniqueName,
                versionId = resolvedVersionId,
                loaderKind = profile.loaderKind,
                loaderVersion = profile.loaderVersion,
                memoryMb = memoryMb,
                jvmArgs = jvmArgs,
            ),
        )
        // Ensure plain gameVersion is persisted accurately even when versionId encodes a loader suffix.
        val instance = if (created.gameVersion != safeGameVersion) {
            val fixed = created.copy(gameVersion = safeGameVersion)
            instanceService.update(fixed)
            fixed
        } else {
            created
        }

        try {
            val result = if (profile.isArchive) {
                importFromArchive(
                    archive = profile.rootDir,
                    instance = instance,
                    options = options,
                    checkCancelled = checkCancelled,
                    emitProgress = { event -> send(event) },
                )
            } else {
                importFromDirectory(
                    sourceGameDir = profile.gameDir,
                    instance = instance,
                    options = options,
                    checkCancelled = checkCancelled,
                    emitProgress = { event -> send(event) },
                )
            }

            checkCancelled()
            installedContent?.let { svc ->
                runCatching { svc.reconcile(instance) }
                    .onFailure { log.warn("Failed to reconcile installed content after import: {}", it.message) }
            }
            InstanceConfigSchema.write(instance)
            log.info(
                "External import completed: '{}' ({}) -> copied={}, downloaded={}, skippedSecrets={}, skippedSymlinks={}",
                instance.name,
                profile.source,
                result.copiedFiles,
                result.downloadedFiles,
                result.skippedSecretFiles,
                result.skippedSymlinks,
            )
            send(ExternalImportProgress.Done(result))
        } catch (t: Throwable) {
            runCatching { instanceService.delete(instance, deleteFiles = true) }
            if (t is CancellationException) throw t
            throw t
        }
    }.flowOn(Dispatchers.IO)

    // -- directory import ---------------------------------------------------

    private suspend fun importFromDirectory(
        sourceGameDir: Path,
        instance: Instance,
        options: ExternalImportOptions,
        checkCancelled: () -> Unit,
        emitProgress: suspend (ExternalImportProgress) -> Unit,
    ): ExternalImportResult {
        val sourceRoot = sourceGameDir.toAbsolutePath().normalize()
        if (!Files.isDirectory(sourceRoot, LinkOption.NOFOLLOW_LINKS) || isSymbolicLinkOrJunction(sourceRoot)) {
            throw lumenError(ErrorCode.NOT_FOUND, "Source instance directory is missing or a symbolic link.")
        }

        val targetRoot = instance.gameDir.toAbsolutePath().normalize()
        val filesToCopy = ArrayList<Pair<Path, String>>()
        var skippedSecrets = 0
        var skippedSymlinks = 0
        var skippedOther = 0

        Files.walkFileTree(
            sourceRoot,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    checkCancelled()
                    if (dir == sourceRoot) return FileVisitResult.CONTINUE
                    if (isSymbolicLinkOrJunction(dir)) {
                        skippedSymlinks++
                        log.warn("Skipped symbolic link directory during import: {}", dir.fileName)
                        return FileVisitResult.SKIP_SUBTREE
                    }
                    val relUnix = toRelativeUnix(sourceRoot, dir)
                    if (isForbiddenSecretPath(relUnix)) {
                        skippedSecrets++
                        return FileVisitResult.SKIP_SUBTREE
                    }
                    if (!shouldEnterDirectory(relUnix, options)) {
                        return FileVisitResult.SKIP_SUBTREE
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    checkCancelled()
                    if (isSymbolicLinkOrJunction(file) || !attrs.isRegularFile) {
                        if (isSymbolicLinkOrJunction(file)) {
                            skippedSymlinks++
                            log.warn("Skipped symbolic link file during import: {}", file.fileName)
                        } else {
                            skippedOther++
                        }
                        return FileVisitResult.CONTINUE
                    }
                    val relUnix = toRelativeUnix(sourceRoot, file)
                    if (isForbiddenSecretPath(relUnix)) {
                        skippedSecrets++
                        return FileVisitResult.CONTINUE
                    }
                    if (!shouldImportRelativePath(relUnix, options)) {
                        skippedOther++
                        return FileVisitResult.CONTINUE
                    }
                    // Validate every path strictly through SafePaths before queueing.
                    if (!SafePaths.isSafeRelativePath(relUnix)) {
                        skippedOther++
                        log.warn("Skipped unsafe relative path during import: {}", relUnix)
                        return FileVisitResult.CONTINUE
                    }
                    if (filesToCopy.size >= limits.maxFileCount) {
                        throw lumenError(
                            ErrorCode.INCOMPATIBLE,
                            "Import exceeds maximum file limit (${limits.maxFileCount}).",
                        )
                    }
                    filesToCopy += file to relUnix
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException?): FileVisitResult {
                    checkCancelled()
                    if (isSymbolicLinkOrJunction(file)) {
                        skippedSymlinks++
                        return FileVisitResult.CONTINUE
                    }
                    skippedOther++
                    return FileVisitResult.CONTINUE
                }
            },
        )

        var totalBytes = 0L
        var copiedFiles = 0
        val totalCount = filesToCopy.size

        for ((srcFile, relUnix) in filesToCopy) {
            checkCancelled()
            val destination = try {
                SafePaths.resolveUnder(targetRoot, relUnix)
            } catch (sec: SecurityException) {
                throw lumenError(ErrorCode.INCOMPATIBLE, "Unsafe import target path: $relUnix", cause = sec)
            }
            val copiedBytes = copySingleFileBounded(
                source = srcFile,
                destination = destination,
                remainingTotalBytes = limits.maxTotalBytes - totalBytes,
                checkCancelled = checkCancelled,
            )
            totalBytes += copiedBytes
            copiedFiles++
            if (copiedFiles <= 5 || copiedFiles % 10 == 0 || copiedFiles == totalCount) {
                emitProgress(ExternalImportProgress.Copying(copiedFiles, totalCount, relUnix))
            }
        }

        return ExternalImportResult(
            instance = instance,
            copiedFiles = copiedFiles,
            downloadedFiles = 0,
            skippedSecretFiles = skippedSecrets,
            skippedSymlinks = skippedSymlinks,
            skippedFiles = skippedOther,
        )
    }

    // -- archive (.mrpack / .zip) import ------------------------------------

    private suspend fun importFromArchive(
        archive: Path,
        instance: Instance,
        options: ExternalImportOptions,
        checkCancelled: () -> Unit,
        emitProgress: suspend (ExternalImportProgress) -> Unit,
    ): ExternalImportResult {
        val targetRoot = instance.gameDir.toAbsolutePath().normalize()
        var copiedFiles = 0
        var downloadedFiles = 0
        var skippedSecrets = 0
        var skippedSymlinks = 0
        var skippedOther = 0
        var totalBytes = 0L

        val parsedManifest = readKnownArchiveManifestOrNull(archive)
        val mrpack = parsedManifest?.takeIf { it.format == InstanceFormat.MODRINTH_MRPACK }

        // 1. Validate and extract archive entries (overrides/ for mrpack/CurseForge, or root layout for plain zip).
        val overridePrefixes = when (parsedManifest?.format) {
            InstanceFormat.MODRINTH_MRPACK -> listOf("overrides/", "client-overrides/")
            InstanceFormat.CURSEFORGE_ZIP -> listOf("${parsedManifest.overridePrefix.trimEnd('/')}/")
            else -> emptyList()
        }

        ZipFile(archive.toFile()).use { zip ->
            val entries = ArrayList<Pair<ZipEntry, String>>()
            var seenEntries = 0
            val enumEntries = zip.entries()
            while (enumEntries.hasMoreElements()) {
                checkCancelled()
                val entry = enumEntries.nextElement()
                seenEntries++
                if (seenEntries > limits.maxArchiveEntries) {
                    throw lumenError(
                        ErrorCode.INCOMPATIBLE,
                        "Archive exceeds maximum entry count (${limits.maxArchiveEntries}).",
                    )
                }
                if (entry.isDirectory) continue

                val rawName = entry.name.replace('\\', '/')
                // Always validate the raw entry path against Zip Slip before stripping any prefix.
                val validatedSegments = try {
                    SafePaths.validateRelativePath(rawName, allowTrailingSlash = false)
                } catch (sec: SecurityException) {
                    throw lumenError(
                        ErrorCode.INCOMPATIBLE,
                        "Archive contains unsafe path entry: ${entry.name}",
                        cause = sec,
                    )
                }
                val normalizedRaw = validatedSegments.joinToString("/")

                // Detect POSIX symlink entries stored in zip external attributes (0120000).
                if (isZipEntrySymlink(entry)) {
                    skippedSymlinks++
                    log.warn("Skipped symlink entry in archive: {}", normalizedRaw)
                    continue
                }

                // Determine relative path inside the destination instance directory.
                val mappedRel = if (overridePrefixes.isNotEmpty()) {
                    val matchedPrefix = overridePrefixes.firstOrNull { prefix ->
                        normalizedRaw.startsWith(prefix, ignoreCase = true)
                    } ?: continue
                    normalizedRaw.substring(matchedPrefix.length)
                } else {
                    stripOptionalWrapperPrefix(normalizedRaw)
                }
                if (mappedRel.isBlank()) continue

                if (isForbiddenSecretPath(mappedRel) || isForbiddenSecretPath(normalizedRaw)) {
                    skippedSecrets++
                    continue
                }
                if (!shouldImportRelativePath(mappedRel, options)) {
                    skippedOther++
                    continue
                }
                if (entries.size >= limits.maxFileCount) {
                    throw lumenError(
                        ErrorCode.INCOMPATIBLE,
                        "Archive import exceeds maximum file limit (${limits.maxFileCount}).",
                    )
                }
                entries += entry to mappedRel
            }

            val totalExtract = entries.size
            for ((entry, relUnix) in entries) {
                checkCancelled()
                val destination = try {
                    SafePaths.resolveUnder(targetRoot, relUnix)
                } catch (sec: SecurityException) {
                    throw lumenError(ErrorCode.INCOMPATIBLE, "Archive entry escapes target directory: $relUnix", cause = sec)
                }
                val written = extractZipEntryBounded(
                    zip = zip,
                    entry = entry,
                    destination = destination,
                    remainingTotalBytes = limits.maxTotalBytes - totalBytes,
                    checkCancelled = checkCancelled,
                )
                totalBytes += written
                copiedFiles++
                if (copiedFiles <= 5 || copiedFiles % 10 == 0 || copiedFiles == totalExtract) {
                    emitProgress(ExternalImportProgress.Copying(copiedFiles, totalExtract, relUnix))
                }
            }
        }

        // 2. For Modrinth .mrpack, download declared files strictly via UrlSafety + shared Downloader.
        if (mrpack != null) {
            val downloads = mrpack.files.filter { file ->
                val rel = file.path.replace('\\', '/')
                if (isForbiddenSecretPath(rel)) {
                    skippedSecrets++
                    return@filter false
                }
                if (!shouldImportRelativePath(rel, options)) {
                    skippedOther++
                    return@filter false
                }
                true
            }
            if (downloads.size > limits.maxMrpackDownloads) {
                throw lumenError(
                    ErrorCode.INCOMPATIBLE,
                    "Modpack requests more than ${limits.maxMrpackDownloads} downloads.",
                )
            }
            if (copiedFiles + downloads.size > limits.maxFileCount) {
                throw lumenError(
                    ErrorCode.INCOMPATIBLE,
                    "Import exceeds maximum file limit (${limits.maxFileCount}).",
                )
            }

            val totalDownloads = downloads.size
            for ((index, file) in downloads.withIndex()) {
                checkCancelled()
                val rel = file.path.replace('\\', '/')
                val target = try {
                    SafePaths.resolveUnder(targetRoot, rel)
                } catch (sec: SecurityException) {
                    throw lumenError(ErrorCode.INCOMPATIBLE, "Unsafe .mrpack file path: $rel", cause = sec)
                }
                if (!UrlSafety.isTrustedContentUrl(file.url, allowLoopbackHttp = allowLoopbackHttpForTests)) {
                    throw lumenError(
                        ErrorCode.PLATFORM,
                        "Untrusted download URL rejected in .mrpack: ${file.path}",
                        RecoveryAction.None,
                    )
                }
                val declaredSize = file.size ?: 0L
                if (declaredSize > limits.maxSingleFileBytes || totalBytes + declaredSize > limits.maxTotalBytes) {
                    throw lumenError(
                        ErrorCode.INCOMPATIBLE,
                        "Download exceeds allowed import size limit for ${file.path}.",
                    )
                }
                emitProgress(ExternalImportProgress.Downloading(index, totalDownloads, target.fileName.toString()))
                val request = DownloadRequest(
                    url = file.url,
                    target = target,
                    sha1 = file.sha1,
                    size = file.size,
                    label = target.fileName.toString(),
                )
                var failure: String? = null
                downloader.download(request).collect { state ->
                    if (state is DownloadState.Failed) failure = state.error
                }
                failure?.let { msg ->
                    throw lumenError(ErrorCode.NETWORK, msg, RecoveryAction.Retry)
                }
                val actualSize = runCatching { Files.size(target) }.getOrDefault(0L)
                if (actualSize > limits.maxSingleFileBytes || totalBytes + actualSize > limits.maxTotalBytes) {
                    runCatching { Files.deleteIfExists(target) }
                    throw lumenError(
                        ErrorCode.INCOMPATIBLE,
                        "Downloaded file exceeds allowed size limit: ${target.fileName}",
                    )
                }
                totalBytes += actualSize
                downloadedFiles++
                emitProgress(ExternalImportProgress.Downloading(downloadedFiles, totalDownloads, target.fileName.toString()))
            }
        }

        return ExternalImportResult(
            instance = instance,
            copiedFiles = copiedFiles,
            downloadedFiles = downloadedFiles,
            skippedSecretFiles = skippedSecrets,
            skippedSymlinks = skippedSymlinks,
            skippedFiles = skippedOther,
        )
    }

    // -- discovery parsers --------------------------------------------------

    private fun discoverOfficialLauncher(dotMinecraft: Path): List<DiscoveredExternalProfile> {
        val profilesJson = dotMinecraft.resolve("launcher_profiles.json")
        if (!Files.isRegularFile(profilesJson, LinkOption.NOFOLLOW_LINKS) || isSymbolicLinkOrJunction(dotMinecraft)) {
            return emptyList()
        }
        val text = readSmallTextFile(profilesJson) ?: return emptyList()
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyList()
        val profilesObj = root["profiles"] as? JsonObject ?: return emptyList()

        val result = ArrayList<DiscoveredExternalProfile>()
        for ((profileKey, elem) in profilesObj) {
            val obj = elem as? JsonObject ?: continue
            val type = obj["type"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
            val lastVersionId = obj["lastVersionId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val rawName = obj["name"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: when (type) {
                    "latest-release" -> "Official Latest Release"
                    "latest-snapshot" -> "Official Latest Snapshot"
                    else -> profileKey
                }
            val customDir = obj["gameDir"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { runCatching { Paths.get(it).toAbsolutePath().normalize() }.getOrNull() }
                ?.takeIf { Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS) && !isSymbolicLinkOrJunction(it) }
            val gameDir = customDir ?: dotMinecraft

            val parsed = parseVersionAndLoader(lastVersionId)
            val gameVersion = parsed.gameVersion
                ?: latestInstalledVersionIn(dotMinecraft.resolve("versions"))
                ?: DEFAULT_FALLBACK_GAME_VERSION

            // Skip generic latest-release entries when the shared .minecraft has no mods/config/saves at all.
            val stats = buildProfileStats(
                id = "official:$profileKey:${gameDir.toAbsolutePath().normalize()}",
                source = ExternalLauncherKind.OFFICIAL,
                name = rawName,
                gameVersion = gameVersion,
                loaderKind = parsed.loaderKind,
                loaderVersion = parsed.loaderVersion,
                rootDir = dotMinecraft,
                gameDir = gameDir,
            )
            if (type == "latest-snapshot" && stats.modsCount == 0 && !stats.hasSaves) continue
            result += stats
        }
        return result
    }

    private fun discoverPrismOrMultiMc(instancesDir: Path): List<DiscoveredExternalProfile> {
        if (!Files.isDirectory(instancesDir, LinkOption.NOFOLLOW_LINKS) || isSymbolicLinkOrJunction(instancesDir)) {
            return emptyList()
        }
        return Files2.listDir(instancesDir)
            .filter { dir ->
                Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS) &&
                    !isSymbolicLinkOrJunction(dir) &&
                    !dir.fileName.toString().startsWith("_") &&
                    !dir.fileName.toString().startsWith(".")
            }
            .mapNotNull { dir -> parsePrismInstance(dir) }
    }

    private fun parsePrismInstance(instanceDir: Path): DiscoveredExternalProfile? {
        val cfgPath = instanceDir.resolve("instance.cfg")
        val mmcPackPath = instanceDir.resolve("mmc-pack.json")
        if (!Files.isRegularFile(cfgPath, LinkOption.NOFOLLOW_LINKS) &&
            !Files.isRegularFile(mmcPackPath, LinkOption.NOFOLLOW_LINKS)
        ) {
            return null
        }

        val cfgProps = readSimpleKeyValueFile(cfgPath)
        val name = cfgProps["name"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: instanceDir.fileName?.toString().orEmpty().ifBlank { "Prism Instance" }

        var gameVersion: String? = null
        var loaderKind: LoaderKind? = null
        var loaderVersion: String? = null

        val packText = readSmallTextFile(mmcPackPath)
        if (packText != null) {
            val packObj = runCatching { json.parseToJsonElement(packText) as? JsonObject }.getOrNull()
            val components = packObj?.get("components") as? JsonArray
            components?.forEach { item ->
                val comp = item as? JsonObject ?: return@forEach
                val uid = comp["uid"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
                val version = comp["version"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                when (uid) {
                    "net.minecraft" -> gameVersion = version
                    "net.fabricmc.fabric-loader" -> {
                        loaderKind = LoaderKind.FABRIC
                        loaderVersion = version
                    }
                    "net.minecraftforge" -> {
                        loaderKind = LoaderKind.FORGE
                        loaderVersion = version
                    }
                    "net.neoforged" -> {
                        loaderKind = LoaderKind.NEOFORGE
                        loaderVersion = version
                    }
                    "org.quiltmc.quilt-loader" -> {
                        loaderKind = LoaderKind.QUILT
                        loaderVersion = version
                    }
                }
            }
        }

        val gameDir = resolveNestedGameDir(instanceDir)
        return buildProfileStats(
            id = "prism:${instanceDir.toAbsolutePath().normalize()}",
            source = ExternalLauncherKind.PRISM_MULTIMC,
            name = name,
            gameVersion = gameVersion ?: DEFAULT_FALLBACK_GAME_VERSION,
            loaderKind = loaderKind,
            loaderVersion = loaderVersion,
            rootDir = instanceDir,
            gameDir = gameDir,
        )
    }

    private fun discoverModrinthApp(profilesDir: Path): List<DiscoveredExternalProfile> {
        if (!Files.isDirectory(profilesDir, LinkOption.NOFOLLOW_LINKS) || isSymbolicLinkOrJunction(profilesDir)) {
            return emptyList()
        }
        return Files2.listDir(profilesDir)
            .filter { dir ->
                Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS) &&
                    !isSymbolicLinkOrJunction(dir) &&
                    !dir.fileName.toString().startsWith(".")
            }
            .mapNotNull { dir -> parseModrinthProfile(dir) }
    }

    private fun parseModrinthProfile(profileDir: Path): DiscoveredExternalProfile? {
        val profileJson = profileDir.resolve("profile.json")
        var name = profileDir.fileName?.toString().orEmpty().ifBlank { "Modrinth Profile" }
        var gameVersion: String? = null
        var loaderKind: LoaderKind? = null
        var loaderVersion: String? = null

        val text = readSmallTextFile(profileJson)
        if (text != null) {
            val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            val meta = (root?.get("metadata") as? JsonObject) ?: root
            meta?.get("name")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let {
                name = it
            }
            meta?.get("game_version")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let {
                gameVersion = it
            }
            val rawLoader = meta?.get("loader")?.jsonPrimitive?.contentOrNull?.trim()
            loaderKind = LoaderKind.fromApiToken(rawLoader) ?: LoaderKind.fromStored(rawLoader)
            val loaderVerElem = meta?.get("loader_version")
            loaderVersion = when (loaderVerElem) {
                is JsonObject -> loaderVerElem["id"]?.jsonPrimitive?.contentOrNull?.trim()
                else -> loaderVerElem?.jsonPrimitive?.contentOrNull?.trim()
            }?.takeIf { it.isNotEmpty() }
        } else {
            // Newer Modrinth App builds store metadata in SQLite; still detect profiles with actual game files.
            val hasGameContent = listOf("mods", "config", "saves", "resourcepacks", "shaderpacks")
                .any { Files.isDirectory(profileDir.resolve(it), LinkOption.NOFOLLOW_LINKS) }
            if (!hasGameContent) return null
            val inferred = inferVersionAndLoaderFromFolder(profileDir, profileDir)
            gameVersion = inferred.first
            loaderKind = inferred.second
            loaderVersion = inferred.third
        }

        return buildProfileStats(
            id = "modrinth:${profileDir.toAbsolutePath().normalize()}",
            source = ExternalLauncherKind.MODRINTH_APP,
            name = name,
            gameVersion = gameVersion ?: DEFAULT_FALLBACK_GAME_VERSION,
            loaderKind = loaderKind,
            loaderVersion = loaderVersion,
            rootDir = profileDir,
            gameDir = profileDir,
        )
    }

    private fun discoverTLauncher(dotMinecraft: Path): List<DiscoveredExternalProfile> {
        val versionsDir = dotMinecraft.resolve("versions")
        if (!Files.isDirectory(versionsDir, LinkOption.NOFOLLOW_LINKS) || isSymbolicLinkOrJunction(versionsDir)) {
            return emptyList()
        }
        val hasTLauncherMarker = Files.isRegularFile(dotMinecraft.resolve("TLauncherProfiles.json"), LinkOption.NOFOLLOW_LINKS) ||
            Files.isRegularFile(dotMinecraft.resolve("tlauncher-2.0.properties"), LinkOption.NOFOLLOW_LINKS)

        val result = ArrayList<DiscoveredExternalProfile>()
        for (versionDir in Files2.listDir(versionsDir)) {
            if (!Files.isDirectory(versionDir, LinkOption.NOFOLLOW_LINKS) || isSymbolicLinkOrJunction(versionDir)) {
                continue
            }
            val dirName = versionDir.fileName?.toString().orEmpty()
            if (dirName.isBlank() || dirName.startsWith(".")) continue

            val hasOwnContent = listOf("mods", "config", "saves", "resourcepacks", "shaderpacks")
                .any { Files.isDirectory(versionDir.resolve(it), LinkOption.NOFOLLOW_LINKS) }
            val versionJsonFile = versionDir.resolve("$dirName.json")
            val versionJson = readSmallTextFile(versionJsonFile)
                ?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
            val inheritsFrom = versionJson?.get("inheritsFrom")?.jsonPrimitive?.contentOrNull?.trim()
            val idField = versionJson?.get("id")?.jsonPrimitive?.contentOrNull?.trim() ?: dirName
            val parsed = parseVersionAndLoader(idField, inheritsFrom = inheritsFrom)

            val looksLikeTLauncher = hasTLauncherMarker ||
                hasOwnContent ||
                dirName.contains("Forge", ignoreCase = true) ||
                dirName.contains("Fabric", ignoreCase = true) ||
                dirName.contains("NeoForge", ignoreCase = true) ||
                dirName.contains("Quilt", ignoreCase = true) ||
                dirName.contains("OptiFine", ignoreCase = true) ||
                dirName.contains("TL", ignoreCase = false)

            if (!looksLikeTLauncher) continue
            val gameVersion = parsed.gameVersion ?: continue
            val effectiveGameDir = if (hasOwnContent) versionDir else dotMinecraft

            result += buildProfileStats(
                id = "tlauncher:${versionDir.toAbsolutePath().normalize()}",
                source = ExternalLauncherKind.TLAUNCHER,
                name = dirName,
                gameVersion = gameVersion,
                loaderKind = parsed.loaderKind,
                loaderVersion = parsed.loaderVersion,
                rootDir = versionDir,
                gameDir = effectiveGameDir,
            )
        }
        return result
    }

    // -- helpers ------------------------------------------------------------

    private data class ArchiveProbe(
        val name: String,
        val gameVersion: String,
        val loaderKind: LoaderKind?,
        val loaderVersion: String?,
        val format: InstanceFormat?,
        val modsCount: Int,
        val hasConfig: Boolean,
        val hasSaves: Boolean,
        val savesSizeBytes: Long,
    )

    private fun readKnownArchiveManifestOrNull(archive: Path): ImportedInstance? {
        val hasKnownManifest = ZipFile(archive.toFile()).use { zip ->
            var seen = 0
            var found = false
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                seen++
                if (seen > limits.maxArchiveEntries) {
                    throw lumenError(
                        ErrorCode.INCOMPATIBLE,
                        "Archive exceeds maximum entry count (${limits.maxArchiveEntries}).",
                    )
                }
                if (entry.isDirectory) continue
                val clean = entry.name.replace('\\', '/').removePrefix("/")
                if (clean.equals("modrinth.index.json", ignoreCase = true) ||
                    clean.equals("manifest.json", ignoreCase = true)
                ) {
                    found = true
                    break
                }
            }
            found
        }
        if (!hasKnownManifest) return null
        // Never swallow security, path-traversal, or untrusted-URL errors from known modpack manifests.
        return InstanceArchiveReader.read(archive, allowLoopbackHttpForTests = allowLoopbackHttpForTests)
    }

    private fun probeArchiveMetadata(archive: Path): ArchiveProbe {
        val parsed = readKnownArchiveManifestOrNull(archive)
        var modsCount = parsed?.files?.count { it.path.lowercase().startsWith("mods/") } ?: 0
        var hasConfig = parsed?.files?.any { it.path.lowercase().startsWith("config/") } == true
        var hasSaves = false
        var savesSizeBytes = 0L
        var fallbackName = parsed?.name.orEmpty()
        var fallbackVersion = parsed?.gameVersion.orEmpty()
        var fallbackLoader = parsed?.loader
        var fallbackLoaderVersion = parsed?.loaderVersion

        ZipFile(archive.toFile()).use { zip ->
            var seen = 0
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                seen++
                if (seen > limits.maxArchiveEntries) {
                    throw lumenError(
                        ErrorCode.INCOMPATIBLE,
                        "Archive exceeds maximum entry count (${limits.maxArchiveEntries}).",
                    )
                }
                if (entry.isDirectory) continue
                val raw = entry.name.replace('\\', '/')
                // Fail fast on Zip Slip even during inspection.
                try {
                    SafePaths.validateRelativePath(raw, allowTrailingSlash = false)
                } catch (sec: SecurityException) {
                    throw lumenError(ErrorCode.INCOMPATIBLE, "Archive contains unsafe path entry: ${entry.name}", cause = sec)
                }
                val lower = raw.lowercase()
                if (lower == "instance.json" && parsed == null) {
                    readZipEntryText(zip, entry)?.let { text ->
                        runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()?.let { obj ->
                            if (fallbackName.isBlank()) {
                                fallbackName = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            }
                            if (fallbackVersion.isBlank()) {
                                fallbackVersion = obj["gameVersion"]?.jsonPrimitive?.contentOrNull
                                    ?: obj["versionId"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            }
                            if (fallbackLoader == null) {
                                fallbackLoader = LoaderKind.fromStored(obj["loaderKind"]?.jsonPrimitive?.contentOrNull)
                            }
                            if (fallbackLoaderVersion == null) {
                                fallbackLoaderVersion = obj["loaderVersion"]?.jsonPrimitive?.contentOrNull
                            }
                        }
                    }
                }
                val stripped = lower
                    .removePrefix("overrides/")
                    .removePrefix("client-overrides/")
                    .let(::stripOptionalWrapperPrefix)
                when {
                    stripped.startsWith("mods/") && (stripped.endsWith(".jar") || stripped.endsWith(".jar.disabled")) ->
                        modsCount++
                    stripped.startsWith("config/") || stripped.startsWith("defaultconfigs/") || stripped == "options.txt" ->
                        hasConfig = true
                    stripped.startsWith("saves/") -> {
                        hasSaves = true
                        if (entry.size > 0L) savesSizeBytes += entry.size
                    }
                }
            }
        }

        return ArchiveProbe(
            name = fallbackName,
            gameVersion = fallbackVersion,
            loaderKind = fallbackLoader,
            loaderVersion = fallbackLoaderVersion,
            format = parsed?.format,
            modsCount = modsCount,
            hasConfig = hasConfig,
            hasSaves = hasSaves,
            savesSizeBytes = savesSizeBytes,
        )
    }

    private fun buildProfileStats(
        id: String,
        source: ExternalLauncherKind,
        name: String,
        gameVersion: String,
        loaderKind: LoaderKind?,
        loaderVersion: String?,
        rootDir: Path,
        gameDir: Path,
    ): DiscoveredExternalProfile {
        val modsDir = gameDir.resolve("mods")
        val modsCount = if (Files.isDirectory(modsDir, LinkOption.NOFOLLOW_LINKS) && !isSymbolicLinkOrJunction(modsDir)) {
            Files2.listDir(modsDir).count { file ->
                Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) &&
                    !isSymbolicLinkOrJunction(file) &&
                    file.fileName.toString().lowercase().let { it.endsWith(".jar") || it.endsWith(".jar.disabled") }
            }
        } else {
            0
        }
        val configDir = gameDir.resolve("config")
        val hasConfig = (Files.isDirectory(configDir, LinkOption.NOFOLLOW_LINKS) && Files2.listDir(configDir).isNotEmpty()) ||
            Files.isRegularFile(gameDir.resolve("options.txt"), LinkOption.NOFOLLOW_LINKS)
        val savesDir = gameDir.resolve("saves")
        val hasSaves = Files.isDirectory(savesDir, LinkOption.NOFOLLOW_LINKS) &&
            !isSymbolicLinkOrJunction(savesDir) &&
            Files2.listDir(savesDir).any { Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS) }
        val savesSizeBytes = if (hasSaves) instanceService.safeDirSizeBytes(savesDir) else 0L

        return DiscoveredExternalProfile(
            id = id,
            source = source,
            name = name,
            gameVersion = gameVersion,
            loaderKind = loaderKind,
            loaderVersion = loaderVersion,
            rootDir = rootDir,
            gameDir = gameDir,
            isArchive = false,
            modsCount = modsCount,
            hasConfig = hasConfig,
            hasSaves = hasSaves,
            savesSizeBytes = savesSizeBytes,
        )
    }

    private fun copySingleFileBounded(
        source: Path,
        destination: Path,
        remainingTotalBytes: Long,
        checkCancelled: () -> Unit,
    ): Long {
        if (remainingTotalBytes <= 0L) {
            throw lumenError(ErrorCode.INCOMPATIBLE, "Import exceeds maximum allowed total size.")
        }
        Files2.ensureParent(destination)
        val part = Files2.partFile(destination)
        var written = 0L
        try {
            Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS).use { input ->
                Files.newOutputStream(part).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        checkCancelled()
                        val read = input.read(buffer)
                        if (read < 0) break
                        written += read
                        if (written > limits.maxSingleFileBytes || written > remainingTotalBytes) {
                            throw lumenError(
                                ErrorCode.INCOMPATIBLE,
                                "Import file exceeds allowed size limit: ${source.fileName}",
                            )
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
            checkCancelled()
            Files2.atomicMove(part, destination)
            return written
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(part) }
            throw t
        }
    }

    private fun extractZipEntryBounded(
        zip: ZipFile,
        entry: ZipEntry,
        destination: Path,
        remainingTotalBytes: Long,
        checkCancelled: () -> Unit,
    ): Long {
        if (remainingTotalBytes <= 0L) {
            throw lumenError(ErrorCode.INCOMPATIBLE, "Archive exceeds maximum allowed extracted size.")
        }
        Files2.ensureParent(destination)
        val part = Files2.partFile(destination)
        var written = 0L
        try {
            zip.getInputStream(entry).use { input ->
                Files.newOutputStream(part).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        checkCancelled()
                        val read = input.read(buffer)
                        if (read < 0) break
                        written += read
                        if (written > limits.maxSingleFileBytes || written > remainingTotalBytes) {
                            throw lumenError(
                                ErrorCode.INCOMPATIBLE,
                                "Archive entry exceeds allowed size limit: ${entry.name}",
                            )
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
            checkCancelled()
            Files2.atomicMove(part, destination)
            return written
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(part) }
            throw t
        }
    }

    private fun allocateUniqueInstanceName(baseName: String): String {
        val clean = baseName.trim().ifEmpty { "Imported Instance" }
        val existing = instanceService.list().map { it.name.lowercase() }.toSet()
        if (clean.lowercase() !in existing) return clean
        var index = 2
        while ("$clean ($index)".lowercase() in existing) {
            index++
        }
        return "$clean ($index)"
    }

    private fun resolveNestedGameDir(root: Path): Path {
        for (candidate in listOf(".minecraft", "minecraft")) {
            val sub = root.resolve(candidate)
            if (Files.isDirectory(sub, LinkOption.NOFOLLOW_LINKS) && !isSymbolicLinkOrJunction(sub)) {
                return sub
            }
        }
        return root
    }

    private fun inferVersionAndLoaderFromFolder(
        rootDir: Path,
        gameDir: Path,
    ): Triple<String?, LoaderKind?, String?> {
        // Check Lumen instance.json first if present.
        val lumenSnap = gameDir.resolve(InstanceConfigSchema.FILE_NAME)
        if (Files.isRegularFile(lumenSnap, LinkOption.NOFOLLOW_LINKS)) {
            readSmallTextFile(lumenSnap)?.let { text ->
                runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()?.let { obj ->
                    val ver = obj["gameVersion"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: obj["versionId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    val loader = LoaderKind.fromStored(obj["loaderKind"]?.jsonPrimitive?.contentOrNull)
                    val loaderVer = obj["loaderVersion"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    if (ver != null) return Triple(ver, loader, loaderVer)
                }
            }
        }
        val fromDirName = parseVersionAndLoader(rootDir.fileName?.toString().orEmpty())
        if (fromDirName.gameVersion != null || fromDirName.loaderKind != null) {
            return Triple(fromDirName.gameVersion, fromDirName.loaderKind, fromDirName.loaderVersion)
        }
        // Probe mods/ folder to detect Fabric vs Forge vs NeoForge if folder name carried no hint.
        val modsDir = gameDir.resolve("mods")
        var detectedLoader: LoaderKind? = null
        if (Files.isDirectory(modsDir, LinkOption.NOFOLLOW_LINKS) && !isSymbolicLinkOrJunction(modsDir)) {
            for (jar in Files2.listDir(modsDir).take(12)) {
                if (!Files.isRegularFile(jar, LinkOption.NOFOLLOW_LINKS) || isSymbolicLinkOrJunction(jar)) continue
                if (!jar.fileName.toString().lowercase().endsWith(".jar")) continue
                detectedLoader = runCatching {
                    ZipFile(jar.toFile()).use { z ->
                        when {
                            z.getEntry("fabric.mod.json") != null -> LoaderKind.FABRIC
                            z.getEntry("quilt.mod.json") != null -> LoaderKind.QUILT
                            z.getEntry("META-INF/neoforge.mods.toml") != null -> LoaderKind.NEOFORGE
                            z.getEntry("META-INF/mods.toml") != null -> LoaderKind.FORGE
                            else -> null
                        }
                    }
                }.getOrNull()
                if (detectedLoader != null) break
            }
        }
        return Triple(null, detectedLoader, null)
    }

    private fun latestInstalledVersionIn(versionsDir: Path): String? {
        if (!Files.isDirectory(versionsDir, LinkOption.NOFOLLOW_LINKS)) return null
        return Files2.listDir(versionsDir)
            .filter { Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS) }
            .mapNotNull { MC_VERSION_REGEX.find(it.fileName.toString())?.value }
            .sortedDescending()
            .firstOrNull()
    }

    private fun readSmallTextFile(path: Path): String? {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || isSymbolicLinkOrJunction(path)) return null
        return runCatching {
            val size = Files.size(path)
            if (size <= 0L || size > MAX_METADATA_BYTES) return@runCatching null
            Files.readString(path, StandardCharsets.UTF_8)
        }.getOrNull()
    }

    private fun readZipEntryText(zip: ZipFile, entry: ZipEntry): String? = runCatching {
        zip.getInputStream(entry).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > MAX_METADATA_BYTES) return@runCatching null
                out.write(buf, 0, read)
            }
            out.toString(StandardCharsets.UTF_8)
        }
    }.getOrNull()

    private fun readSimpleKeyValueFile(path: Path): Map<String, String> {
        val text = readSmallTextFile(path) ?: return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("[")) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            map[line.substring(0, eq).trim()] = line.substring(eq + 1).trim()
        }
        return map
    }

    private fun toRelativeUnix(root: Path, child: Path): String {
        val rel = root.relativize(child)
        return (0 until rel.nameCount).joinToString("/") { idx -> rel.getName(idx).toString() }
    }

    private fun stripOptionalWrapperPrefix(relUnix: String): String {
        val lower = relUnix.lowercase()
        return when {
            lower.startsWith(".minecraft/") -> relUnix.substring(".minecraft/".length)
            lower.startsWith("minecraft/") -> relUnix.substring("minecraft/".length)
            else -> relUnix
        }
    }

    companion object {
        private const val DEFAULT_FALLBACK_GAME_VERSION = "1.21.4"
        private const val MAX_METADATA_BYTES = 4 * 1024 * 1024L

        private val MC_VERSION_REGEX = Regex("""\b1\.\d{1,2}(?:\.\d{1,2})?\b""")
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            explicitNulls = false
        }

        private val FORBIDDEN_SECRET_FILENAMES = setOf(
            "launcher_accounts.json",
            "launcher_accounts_microsoft_store.json",
            "launcher_msa_credentials.bin",
            "launcher_entitlements.json",
            "launcher_gamer_pics.json",
            "launcher_profiles.json",
            "launcher_settings.json",
            "accounts.json",
            "accounts.dat",
            "account.json",
            "usercache.json",
            "usernamecache.json",
            "realms_persistence.json",
            "tlauncherprofiles.json",
            "tlauncher-2.0.properties",
            "app.db",
            "app.db-wal",
            "app.db-shm",
            "tokens.json",
            "token.json",
            "auth.json",
            "session.json",
            "secrets.json",
            "secret.json",
            ".env",
            "id_rsa",
            "id_ed25519",
            "id_ecdsa",
            "instance.json",
            "instance.json.bak",
        )

        private val FORBIDDEN_SECRET_EXTENSIONS = setOf(
            ".key",
            ".pem",
            ".p12",
            ".pfx",
            ".jks",
            ".keystore",
            ".kdbx",
            ".token",
            ".secret",
            ".part",
            ".lock",
        )

        private val FORBIDDEN_SECRET_DIRS = setOf(
            ".ssh",
            ".gnupg",
            "credentials",
            "keystore",
            "keystores",
            "tokens",
        )

        private val CONFIG_ROOT_FILES = setOf(
            "options.txt",
            "optionsof.txt",
            "optionsshaders.txt",
            "servers.dat",
        )

        /** Default Windows `%APPDATA%` roaming folder. */
        fun defaultAppDataDir(): Path? {
            val env = System.getenv("APPDATA")?.trim()?.takeIf { it.isNotEmpty() }
            if (env != null) return Paths.get(env)
            val home = System.getProperty("user.home")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return Paths.get(home, "AppData", "Roaming")
        }

        /**
         * True when [relativePath] matches any launcher account, credential, token, or private-key
         * file that must NEVER be copied during an external import.
         */
        fun isForbiddenSecretPath(relativePath: String): Boolean {
            val normalized = relativePath.replace('\\', '/').trim().trimStart('/')
            if (normalized.isEmpty()) return true
            val segments = normalized.split('/').filter { it.isNotEmpty() }
            if (segments.isEmpty()) return true

            val lowerSegments = segments.map { it.lowercase() }
            val fileName = lowerSegments.last()

            if (fileName in FORBIDDEN_SECRET_FILENAMES) return true
            if (fileName.startsWith("credentials") ||
                fileName.startsWith("launcher_accounts") ||
                fileName.startsWith("accounts.")
            ) {
                return true
            }
            if (FORBIDDEN_SECRET_EXTENSIONS.any { fileName.endsWith(it) }) return true
            if (fileName.contains("oauth") ||
                fileName.contains("refresh_token") ||
                fileName.contains("access_token") ||
                fileName.contains("auth_token")
            ) {
                return true
            }
            // Block any directory named .ssh / credentials / tokens / keystore at any depth.
            for (seg in lowerSegments) {
                if (seg in FORBIDDEN_SECRET_DIRS) return true
            }
            return false
        }

        /** True when [dirRelUnix] is inside one of the user-selected import categories. */
        internal fun shouldEnterDirectory(dirRelUnix: String, options: ExternalImportOptions): Boolean {
            val first = dirRelUnix.substringBefore('/').lowercase()
            return when (first) {
                "mods" -> options.importMods
                "config", "defaultconfigs" -> options.importConfig
                "saves" -> options.importSaves
                "resourcepacks" -> options.importResourcePacks
                "shaderpacks" -> options.importShaderPacks
                else -> false
            }
        }

        /** True when a file at [relUnix] belongs to one of the enabled import categories. */
        internal fun shouldImportRelativePath(relUnix: String, options: ExternalImportOptions): Boolean {
            val clean = relUnix.replace('\\', '/').trimStart('/')
            val lower = clean.lowercase()
            if ('/' !in lower) {
                return options.importConfig && lower in CONFIG_ROOT_FILES
            }
            val first = lower.substringBefore('/')
            return when (first) {
                "mods" -> options.importMods
                "config", "defaultconfigs" -> options.importConfig
                "saves" -> options.importSaves
                "resourcepacks" -> options.importResourcePacks
                "shaderpacks" -> options.importShaderPacks
                else -> false
            }
        }

        internal data class ParsedVersionLoader(
            val gameVersion: String?,
            val loaderKind: LoaderKind?,
            val loaderVersion: String?,
        )

        /** Parse Minecraft version and optional loader from Official/TLauncher profile identifiers. */
        internal fun parseVersionAndLoader(rawId: String, inheritsFrom: String? = null): ParsedVersionLoader {
            val clean = rawId.trim()
            val lower = clean.lowercase()
            var gameVersion = inheritsFrom?.takeIf { MC_VERSION_REGEX.containsMatchIn(it) }
                ?.let { MC_VERSION_REGEX.find(it)?.value }
                ?: MC_VERSION_REGEX.find(clean)?.value

            val loaderKind = when {
                "neoforge" in lower || "neo-forge" in lower -> LoaderKind.NEOFORGE
                "fabric" in lower -> LoaderKind.FABRIC
                "quilt" in lower -> LoaderKind.QUILT
                "forge" in lower -> LoaderKind.FORGE
                else -> null
            }

            val loaderVersion = when (loaderKind) {
                LoaderKind.FABRIC -> Regex("""fabric-loader-([0-9A-Za-z.+-]+)-1\.\d+""").find(clean)?.groupValues?.get(1)
                LoaderKind.QUILT -> Regex("""quilt-loader-([0-9A-Za-z.+-]+)-1\.\d+""").find(clean)?.groupValues?.get(1)
                LoaderKind.FORGE -> Regex("""forge-([0-9A-Za-z._-]+)$""").find(clean)?.groupValues?.get(1)
                LoaderKind.NEOFORGE -> Regex("""neoforge-([0-9A-Za-z._-]+)$""").find(clean)?.groupValues?.get(1)
                null -> null
            }

            // NeoForge versions encode MC minor/patch as 21.1.x -> 1.21.1 when inheritsFrom is absent.
            if (gameVersion == null && loaderKind == LoaderKind.NEOFORGE && loaderVersion != null) {
                val parts = loaderVersion.split('.')
                val major = parts.getOrNull(0)?.toIntOrNull()
                val minor = parts.getOrNull(1)?.toIntOrNull()
                if (major != null && major >= 20) {
                    gameVersion = if (minor == null || minor == 0) "1.$major" else "1.$major.$minor"
                }
            }

            return ParsedVersionLoader(gameVersion, loaderKind, loaderVersion)
        }

        internal fun isSymbolicLinkOrJunction(path: Path): Boolean {
            if (Files.isSymbolicLink(path)) return true
            val attrs = runCatching {
                Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            }.getOrNull() ?: return false
            return attrs.isSymbolicLink || attrs.isOther
        }

        /** Check ZIP external attributes for POSIX symlink mode bits (`0120000` in upper 16 bits). */
        internal fun isZipEntrySymlink(entry: ZipEntry): Boolean {
            val unixMode = runCatching {
                val field = ZipEntry::class.java.getDeclaredField("externalAttributes")
                field.isAccessible = true
                ((field.getLong(entry) ushr 16) and 0xF000L)
            }.getOrNull() ?: 0L
            return unixMode == 0xA000L
        }
    }
}
