package com.lumen.launcher.cloud

import com.lumen.launcher.content.ContentType
import com.lumen.launcher.content.InstalledContentService
import com.lumen.launcher.db.Db
import com.lumen.launcher.db.Queries
import com.lumen.launcher.instances.Instance
import com.lumen.launcher.instances.InstanceDraft
import com.lumen.launcher.instances.InstanceService
import com.lumen.launcher.instances.InstanceTarget
import com.lumen.launcher.loaders.LoaderService
import com.lumen.launcher.mods.CompatibilityChecker
import com.lumen.launcher.mods.CurseForgeFingerprint
import com.lumen.launcher.mods.CurseForgeRepository
import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.mods.ModProgress
import com.lumen.launcher.mods.ModService
import com.lumen.launcher.mods.ModSource
import com.lumen.launcher.mods.ModrinthRepository
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Hashes
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.SafePaths
import com.lumen.launcher.util.Sanitizers
import com.lumen.launcher.util.SensitiveDataRedactor
import com.lumen.launcher.util.UrlSafety
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Result of building a clean, path-free manifest for sharing via Lumen Cloud. */
data class BuiltShareManifest(
    val manifest: CloudShareManifest,
    val omittedLocalMods: List<String>,
)

/** Result of uploading an instance manifest to Lumen Share. */
data class SharedInstanceResult(
    val shared: CloudSharedModpack,
    val omittedLocalMods: List<String>,
)

/** Summary returned after importing a shared modpack by code. */
data class ShareImportSummary(
    val code: String,
    val instance: Instance,
    val installedMods: List<String>,
    val skippedMods: List<String>,
)

/** Progress events emitted while importing a shared modpack by code. */
sealed interface ShareImportEvent {
    data class Fetching(val code: String) : ShareImportEvent
    data class CreatingInstance(val name: String, val mcVersion: String, val loader: String) : ShareImportEvent
    data class InstallingMod(val index: Int, val total: Int, val modName: String) : ShareImportEvent
    data class Completed(val summary: ShareImportSummary) : ShareImportEvent
}

/** Local mod tracked in an imported shared pack that the author removed in a newer version. */
data class ShareSyncRemovedMod(
    val title: String,
    val fileName: String,
    val projectId: String? = null,
    val source: String? = null,
)

/** Comparison between the local instance's installed mods and the author's latest shared manifest. */
data class ShareSyncDiff(
    val code: String,
    val localVersion: Int,
    val remoteVersion: Int,
    val remotePack: CloudSharedModpack,
    val addedMods: List<CloudShareModEntry>,
    val removedMods: List<ShareSyncRemovedMod>,
    val updatedMods: List<CloudShareModEntry>,
    val replacedLocalFiles: Map<String, String> = emptyMap(),
) {
    val hasChanges: Boolean
        get() = remoteVersion > localVersion || addedMods.isNotEmpty() || removedMods.isNotEmpty() || updatedMods.isNotEmpty()
}

/** Summary returned after syncing an imported shared modpack with the author's latest version. */
data class ShareSyncSummary(
    val code: String,
    val instance: Instance,
    val previousVersion: Int,
    val newVersion: Int,
    val backupDir: Path,
    val backedUpCount: Int,
    val addedMods: List<String>,
    val removedMods: List<String>,
    val skippedMods: List<String>,
)

/** Progress events emitted while syncing an imported shared modpack with the author. */
sealed interface ShareSyncEvent {
    data class BackingUp(val modCount: Int) : ShareSyncEvent
    data class RemovingMod(val index: Int, val total: Int, val modName: String) : ShareSyncEvent
    data class InstallingMod(val index: Int, val total: Int, val modName: String) : ShareSyncEvent
    data class Completed(val summary: ShareSyncSummary) : ShareSyncEvent
}

/**
 * Publishes and imports lightweight modpack manifests (`LMN-XXXX`) through Lumen Cloud.
 *
 * Only mod identifiers, versions, and leaf file names leave the machine — absolute directories,
 * saves, configs, API keys, and account tokens are strictly excluded.
 */
class LumenShareService(
    private val cloudClient: CloudClient,
    private val instanceService: InstanceService,
    private val modService: ModService,
    private val modrinth: ModrinthRepository,
    private val curseForge: CurseForgeRepository,
    private val installedContent: InstalledContentService,
    private val loaderService: LoaderService? = null,
    private val db: Db? = null,
    private val allowLoopbackHttpForTests: Boolean = false,
) {
    private val log = Log.get("LumenShareService")

    /**
     * Build a sanitized [CloudShareManifest] for [instance].
     *
     * Any enabled `.jar` lacking database metadata is batch-matched by SHA-512 on Modrinth (and
     * fingerprint on CurseForge when keyed). Unmatched local-only jars are omitted and reported
     * in [BuiltShareManifest.omittedLocalMods].
     */
    suspend fun buildManifest(
        instance: Instance,
        extraSecrets: Collection<String> = emptyList(),
    ): BuiltShareManifest = withContext(Dispatchers.IO) {
        val contentByFile = runCatching {
            installedContent.load(instance, ContentType.MOD)
                .associateBy { it.fileName.lowercase() }
        }.getOrDefault(emptyMap())
        val modRowsByFile = db?.let { database ->
            runCatching { Queries.loadInstanceMods(database, instance.id) }.getOrDefault(emptyList())
                .associateBy { it.modId.lowercase() }
        }.orEmpty()

        val modsDir = instance.gameDir.resolve("mods")
        val localJars = if (Files.isDirectory(modsDir)) {
            Files2.listDir(modsDir)
                .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".jar", ignoreCase = true) }
                .sortedBy { it.fileName.toString().lowercase() }
        } else {
            emptyList()
        }

        val resolved = LinkedHashMap<String, CloudShareModEntry>()
        val unresolved = ArrayList<Pair<Path, String>>()

        // First pass: reuse metadata already recorded in SQLite when source & projectId exist.
        for (jar in localJars) {
            val fileName = jar.fileName.toString()
            val key = fileName.lowercase()
            val content = contentByFile[key]
            if (content != null && !content.enabled) continue
            val row = modRowsByFile[key]
            val rawSource = (content?.source ?: row?.source)?.trim()?.lowercase()
            val source = when (rawSource) {
                "modrinth", "curseforge" -> rawSource
                else -> null
            }
            val projectId = (content?.projectId ?: row?.projectId)?.trim()?.takeIf { it.isNotEmpty() }
            if (source != null && projectId != null) {
                val rawTitle = (content?.title ?: row?.modName ?: fileName.removeSuffix(".jar"))
                val safeTitle = SensitiveDataRedactor.redact(rawTitle, extraSecrets = extraSecrets)
                    .trim()
                    .ifBlank { projectId }
                    .take(120)
                resolved[key] = CloudShareModEntry(
                    source = source,
                    projectId = projectId.take(64),
                    name = safeTitle,
                    versionNumber = (content?.versionNumber ?: row?.installedVersion)?.trim()?.takeIf { it.isNotEmpty() }?.take(64),
                    fileName = sanitizeLeafFileName(fileName),
                )
            } else {
                unresolved += jar to fileName
            }
        }

        // Second pass: resolve orphan jars via Modrinth SHA-512 batch lookup.
        val stillUnresolved = ArrayList<Pair<Path, String>>()
        if (unresolved.isNotEmpty()) {
            val sha512ByFile = unresolved.associate { (path, name) -> name.lowercase() to runCatching { Hashes.sha512(path) }.getOrNull() }
            val hashes = sha512ByFile.values.filterNotNull().distinct()
            val modrinthMatches = if (hashes.isNotEmpty()) {
                runCatching { modrinth.currentVersionsByHash(hashes, "sha512") }.getOrDefault(emptyMap())
            } else {
                emptyMap()
            }
            val projectsById = if (modrinthMatches.isNotEmpty()) {
                runCatching {
                    modrinth.projectsByIds(modrinthMatches.values.map { it.projectId }.distinct())
                }.getOrDefault(emptyMap())
            } else {
                emptyMap()
            }

            for ((path, fileName) in unresolved) {
                val key = fileName.lowercase()
                val match = sha512ByFile[key]?.let { modrinthMatches[it] }
                if (match != null && match.projectId.isNotBlank()) {
                    val title = projectsById[match.projectId]?.title
                        ?: contentByFile[key]?.title
                        ?: fileName.removeSuffix(".jar")
                    val safeTitle = SensitiveDataRedactor.redact(title, extraSecrets = extraSecrets)
                        .trim()
                        .ifBlank { match.projectId }
                        .take(120)
                    resolved[key] = CloudShareModEntry(
                        source = "modrinth",
                        projectId = match.projectId.take(64),
                        name = safeTitle,
                        versionId = match.id.takeIf { it.isNotBlank() }?.take(64),
                        versionNumber = match.versionNumber.takeIf { it.isNotBlank() }?.take(64),
                        fileName = sanitizeLeafFileName(fileName),
                    )
                } else {
                    stillUnresolved += path to fileName
                }
            }
        }

        // Third pass: optional CurseForge fingerprint lookup for remaining jars.
        val omitted = ArrayList<String>()
        if (stillUnresolved.isNotEmpty() && curseForge.isConfigured) {
            val fpByFile = stillUnresolved.associate { (path, name) ->
                name.lowercase() to runCatching { CurseForgeFingerprint.ofFile(path) }.getOrNull()
            }
            val fingerprints = fpByFile.values.filterNotNull().distinct()
            val cfMatches = if (fingerprints.isNotEmpty()) {
                runCatching { curseForge.matchFingerprints(fingerprints) }.getOrDefault(emptyMap())
            } else {
                emptyMap()
            }
            for ((_, fileName) in stillUnresolved) {
                val key = fileName.lowercase()
                val match = fpByFile[key]?.let { cfMatches[it] }
                if (match != null && match.projectId.isNotBlank()) {
                    val safeTitle = SensitiveDataRedactor.redact(
                        contentByFile[key]?.title ?: fileName.removeSuffix(".jar"),
                        extraSecrets = extraSecrets,
                    ).trim().ifBlank { match.projectId }.take(120)
                    resolved[key] = CloudShareModEntry(
                        source = "curseforge",
                        projectId = match.projectId.take(64),
                        name = safeTitle,
                        fileName = sanitizeLeafFileName(fileName),
                    )
                } else {
                    omitted += sanitizeLeafFileName(fileName) ?: fileName
                }
            }
        } else {
            stillUnresolved.forEach { (_, fileName) ->
                omitted += sanitizeLeafFileName(fileName) ?: fileName
            }
        }

        // Include DB-tracked mods when running against synthetic/empty test dirs without jar scans.
        if (localJars.isEmpty()) {
            for (item in contentByFile.values) {
                if (!item.enabled) continue
                val src = item.source?.trim()?.lowercase()
                val pid = item.projectId?.trim()
                if ((src == "modrinth" || src == "curseforge") && !pid.isNullOrEmpty()) {
                    val safeTitle = SensitiveDataRedactor.redact(item.title, extraSecrets = extraSecrets)
                        .trim()
                        .ifBlank { pid }
                        .take(120)
                    resolved[item.fileName.lowercase()] = CloudShareModEntry(
                        source = src,
                        projectId = pid.take(64),
                        name = safeTitle,
                        versionNumber = item.versionNumber?.trim()?.takeIf { it.isNotEmpty() }?.take(64),
                        fileName = sanitizeLeafFileName(item.fileName),
                    )
                }
            }
        }

        val safeTitle = sanitizeManifestTitle(instance.name, extraSecrets)
        val mcVersion = instance.gameVersion.ifBlank { instance.versionId.substringBefore('-') }.trim().take(32)
        val loader = instance.loaderKind?.name?.lowercase() ?: "vanilla"

        BuiltShareManifest(
            manifest = CloudShareManifest(
                formatVersion = 1,
                title = safeTitle,
                description = null,
                mcVersion = mcVersion,
                loader = loader,
                loaderVersion = instance.loaderVersion?.trim()?.takeIf { it.isNotEmpty() }?.take(64),
                mods = resolved.values.take(500).toList(),
            ),
            omittedLocalMods = omitted,
        )
    }

    /** Build a sanitized manifest for [instance] and publish it to Lumen Cloud. */
    suspend fun shareInstance(
        instance: Instance,
        extraSecrets: Collection<String> = emptyList(),
    ): SharedInstanceResult {
        val built = buildManifest(instance, extraSecrets)
        val shared = cloudClient.shareModpack(built.manifest)
        runCatching {
            instanceService.updateShareMetadata(
                instanceId = instance.id,
                shareCode = shared.code,
                shareVersion = shared.version,
                isShareOwner = true,
            )
        }.onFailure { err ->
            log.debug("Could not persist share metadata on instance {}: {}", instance.id, err.message)
        }
        return SharedInstanceResult(shared = shared, omittedLocalMods = built.omittedLocalMods)
    }

    /** Push updated mod list for an instance already shared by the current user (`PUT /api/packs/:code`). */
    suspend fun updateSharedInstance(
        instance: Instance,
        extraSecrets: Collection<String> = emptyList(),
    ): SharedInstanceResult {
        val normalizedCode = instance.shareCode?.let(::normalizeShareCode)
            ?: throw CloudException(
                CloudErrorKind.VALIDATION,
                "invalid_share_code",
                status = 400,
                message = "Instance has no linked share code to update.",
            )
        val built = buildManifest(instance, extraSecrets)
        val updated = cloudClient.updateSharedModpack(normalizedCode, built.manifest)
        runCatching {
            instanceService.updateShareMetadata(
                instanceId = instance.id,
                shareCode = updated.code,
                shareVersion = updated.version,
                isShareOwner = true,
            )
        }.onFailure { err ->
            log.debug("Could not persist updated share version on instance {}: {}", instance.id, err.message)
        }
        return SharedInstanceResult(shared = updated, omittedLocalMods = built.omittedLocalMods)
    }

    /** Fetch the author's latest manifest for an imported instance and compute added/removed/updated mods. */
    suspend fun checkShareUpdate(
        instance: Instance,
        extraSecrets: Collection<String> = emptyList(),
    ): ShareSyncDiff = withContext(Dispatchers.IO) {
        val normalizedCode = instance.shareCode?.let(::normalizeShareCode)
            ?: throw CloudException(
                CloudErrorKind.VALIDATION,
                "invalid_share_code",
                status = 400,
                message = "Instance has no linked share code.",
            )
        val remote = cloudClient.fetchSharedModpack(normalizedCode)
        validateRemotePack(remote)

        val localBuilt = buildManifest(instance, extraSecrets)
        val localByKey = LinkedHashMap<String, CloudShareModEntry>()
        for (entry in localBuilt.manifest.mods) {
            localByKey[modIdentityKey(entry.source, entry.projectId)] = entry
        }

        val remoteByKey = LinkedHashMap<String, CloudShareModEntry>()
        for (entry in remote.manifest.mods) {
            remoteByKey[modIdentityKey(entry.source, entry.projectId)] = entry
        }

        val added = ArrayList<CloudShareModEntry>()
        val updated = ArrayList<CloudShareModEntry>()
        val replacedLocalFiles = LinkedHashMap<String, String>()

        for ((key, remoteEntry) in remoteByKey) {
            val localEntry = localByKey[key]
            if (localEntry == null) {
                added += remoteEntry
            } else {
                val remoteVer = remoteEntry.versionNumber?.trim().orEmpty()
                val localVer = localEntry.versionNumber?.trim().orEmpty()
                val remoteFile = remoteEntry.fileName?.trim().orEmpty()
                val localFile = localEntry.fileName?.trim().orEmpty()
                val versionDiffers = remoteVer.isNotEmpty() && localVer.isNotEmpty() &&
                    !remoteVer.equals(localVer, ignoreCase = true)
                val fileDiffers = remoteVer.isEmpty() && remoteFile.isNotEmpty() && localFile.isNotEmpty() &&
                    !remoteFile.equals(localFile, ignoreCase = true)
                if (versionDiffers || fileDiffers) {
                    updated += remoteEntry
                    if (localFile.isNotEmpty()) {
                        replacedLocalFiles[key] = localFile
                    }
                }
            }
        }

        val removed = ArrayList<ShareSyncRemovedMod>()
        for ((key, localEntry) in localByKey) {
            if (key !in remoteByKey) {
                val file = sanitizeLeafFileName(localEntry.fileName) ?: continue
                removed += ShareSyncRemovedMod(
                    title = localEntry.name,
                    fileName = file,
                    projectId = localEntry.projectId,
                    source = localEntry.source,
                )
            }
        }

        ShareSyncDiff(
            code = remote.code,
            localVersion = instance.shareVersion ?: 1,
            remoteVersion = remote.version,
            remotePack = remote,
            addedMods = added,
            removedMods = removed,
            updatedMods = updated,
            replacedLocalFiles = replacedLocalFiles,
        )
    }

    /**
     * Synchronize an imported shared instance with the author's latest manifest.
     *
     * Validates the remote manifest, creates an atomic backup of all existing `.jar` files in
     * `<gameDir>/.backup-mods/share-sync-<timestamp>/`, removes mods dropped by the author,
     * downloads added/updated mods through [UrlSafety.isTrustedContentUrl], and records the
     * updated `shareVersion` on the instance.
     */
    fun syncSharedInstance(
        instance: Instance,
        diff: ShareSyncDiff,
    ): Flow<ShareSyncEvent> = channelFlow {
        val remote = diff.remotePack
        validateRemotePack(remote)

        val modsDir = SafePaths.resolveUnder(instance.gameDir, "mods")
        Files2.ensureDir(modsDir)

        val backupResult = backupCurrentMods(instance.gameDir, modsDir)
        send(ShareSyncEvent.BackingUp(backupResult.second))

        val removedNames = ArrayList<String>()
        val totalRemovals = diff.removedMods.size
        for ((idx, removed) in diff.removedMods.withIndex()) {
            send(ShareSyncEvent.RemovingMod(idx + 1, totalRemovals, removed.title))
            if (removeModFileSafely(instance, modsDir, removed.fileName)) {
                removedNames += removed.title
            }
        }

        val mcVersion = instance.gameVersion.ifBlank { remote.manifest.mcVersion.trim() }
        val loaderKind = instance.loaderKind ?: LoaderKind.fromStored(remote.manifest.loader.trim())
        val toInstall = diff.addedMods + diff.updatedMods
        val totalInstalls = toInstall.size
        val addedNames = ArrayList<String>()
        val skippedNames = ArrayList<String>()

        for ((idx, entry) in toInstall.withIndex()) {
            send(ShareSyncEvent.InstallingMod(idx + 1, totalInstalls, entry.name))
            val key = modIdentityKey(entry.source, entry.projectId)
            val previousFile = diff.replacedLocalFiles[key]
            val installedFile = installManifestModEntry(entry, instance, mcVersion, loaderKind)
            if (installedFile != null) {
                addedNames += entry.name
                if (previousFile != null && !previousFile.equals(installedFile, ignoreCase = true)) {
                    removeModFileSafely(instance, modsDir, previousFile)
                }
            } else {
                skippedNames += entry.name
            }
        }

        runCatching { installedContent.load(instance, ContentType.MOD) }
        val updatedInstance = runCatching {
            instanceService.updateShareMetadata(
                instanceId = instance.id,
                shareCode = diff.code,
                shareVersion = diff.remoteVersion,
                isShareOwner = false,
            )
        }.getOrElse {
            instance.copy(shareCode = diff.code, shareVersion = diff.remoteVersion, isShareOwner = false)
        }

        send(
            ShareSyncEvent.Completed(
                ShareSyncSummary(
                    code = diff.code,
                    instance = updatedInstance,
                    previousVersion = diff.localVersion,
                    newVersion = diff.remoteVersion,
                    backupDir = backupResult.first,
                    backedUpCount = backupResult.second,
                    addedMods = addedNames,
                    removedMods = removedNames,
                    skippedMods = skippedNames,
                ),
            ),
        )
    }.flowOn(Dispatchers.IO)

    /** Fetch a shared modpack by code, create a new instance, and download compatible mods. */
    fun importByCode(
        rawCode: String,
        customName: String? = null,
        memoryMb: Int = 4096,
    ): Flow<ShareImportEvent> = channelFlow {
        val normalizedCode = normalizeShareCode(rawCode)
            ?: throw CloudException(
                CloudErrorKind.VALIDATION,
                "invalid_share_code",
                status = 400,
                message = "Share code must match format LMN-XXXX.",
            )

        send(ShareImportEvent.Fetching(normalizedCode))
        val shared = cloudClient.fetchSharedModpack(normalizedCode)
        validateRemotePack(shared)
        val manifest = shared.manifest
        val rawMcVersion = manifest.mcVersion.trim().ifBlank { shared.mcVersion.trim() }
        val mcVersion = Sanitizers.versionId(rawMcVersion)
            ?: throw CloudException(
                CloudErrorKind.VALIDATION,
                "invalid_manifest",
                status = 400,
                message = "Shared modpack contains an invalid Minecraft version identifier.",
            )
        val loaderKind = LoaderKind.fromStored(manifest.loader.trim())
        val rawLoaderVersion = if (loaderKind == null) {
            null
        } else {
            manifest.loaderVersion?.trim()?.takeIf { it.isNotEmpty() }
                ?: runCatching { loaderService?.recommended(loaderKind, mcVersion)?.loaderVersion }.getOrNull()
        }
        val loaderVersion = rawLoaderVersion?.let { candidate ->
            Sanitizers.versionId(candidate)
                ?: throw CloudException(
                    CloudErrorKind.VALIDATION,
                    "invalid_manifest",
                    status = 400,
                    message = "Shared modpack contains an invalid loader version identifier.",
                )
        }

        val desiredBase = customName?.trim()?.takeIf { it.isNotEmpty() } ?: manifest.title.ifBlank { shared.title }
        val uniqueName = pickUniqueName(desiredBase)
        val versionId = if (loaderKind != null && loaderVersion != null) {
            InstanceTarget(mcVersion, loaderKind, loaderVersion).profileId() ?: mcVersion
        } else {
            mcVersion
        }

        send(ShareImportEvent.CreatingInstance(uniqueName, mcVersion, loaderKind?.displayName ?: "Vanilla"))
        val created = instanceService.create(
            InstanceDraft(
                name = uniqueName,
                versionId = versionId,
                loaderKind = loaderKind,
                loaderVersion = loaderVersion,
                memoryMb = memoryMb,
            ),
        )
        val withVersion = if (created.gameVersion != mcVersion) {
            created.copy(gameVersion = mcVersion).also { instanceService.update(it) }
        } else {
            created
        }
        val instance = runCatching {
            instanceService.updateShareMetadata(
                instanceId = withVersion.id,
                shareCode = shared.code,
                shareVersion = shared.version,
                isShareOwner = false,
            )
        }.getOrElse {
            withVersion.copy(shareCode = shared.code, shareVersion = shared.version, isShareOwner = false)
        }

        if (loaderService != null && loaderKind != null && loaderVersion != null) {
            runCatching {
                val build = com.lumen.launcher.loaders.LoaderVersion(
                    kind = loaderKind,
                    loaderVersion = loaderVersion,
                    gameVersion = mcVersion,
                    stable = true,
                )
                loaderService.install(build).collect { }
            }.onFailure { err ->
                log.warn("Loader install skipped during share import ({}): {}", normalizedCode, err.message)
            }
        }

        val installedMods = ArrayList<String>()
        val skippedMods = ArrayList<String>()
        val mods = manifest.mods
        val total = mods.size

        for ((idx, entry) in mods.withIndex()) {
            send(ShareImportEvent.InstallingMod(idx + 1, total, entry.name))
            val installedFile = installManifestModEntry(entry, instance, mcVersion, loaderKind)
            if (installedFile != null) {
                installedMods += entry.name
            } else {
                skippedMods += entry.name
            }
        }

        send(
            ShareImportEvent.Completed(
                ShareImportSummary(
                    code = shared.code,
                    instance = instance,
                    installedMods = installedMods,
                    skippedMods = skippedMods,
                ),
            ),
        )
    }.flowOn(Dispatchers.IO)

    /** Install one validated manifest entry into [instance]; returns the installed file name or null. */
    private suspend fun installManifestModEntry(
        entry: CloudShareModEntry,
        instance: Instance,
        mcVersion: String,
        loaderKind: LoaderKind?,
    ): String? {
        val source = when (entry.source.trim().lowercase()) {
            "modrinth" -> ModSource.MODRINTH
            "curseforge" -> ModSource.CURSEFORGE
            else -> return null
        }
        if (source == ModSource.CURSEFORGE && !curseForge.isConfigured) {
            return null
        }

        return runCatching {
            val project = modService.project(source, entry.projectId) ?: return@runCatching null
            val versions = modService.versions(project, mcVersion, loaderKind)
            val compatible = if (loaderKind != null) {
                versions.filter {
                    it.downloadUrl.isNotBlank() &&
                        CompatibilityChecker.check(it, mcVersion, loaderKind).compatible
                }
            } else {
                versions.filter {
                    it.downloadUrl.isNotBlank() &&
                        (it.gameVersions.isEmpty() || mcVersion in it.gameVersions)
                }
            }
            val exact = compatible.firstOrNull {
                (!entry.versionId.isNullOrBlank() && it.id == entry.versionId) ||
                    (!entry.versionNumber.isNullOrBlank() && it.versionNumber == entry.versionNumber)
            }
            val chosen = exact ?: modService.pickVersion(compatible, mcVersion, loaderKind)
                ?: return@runCatching null

            if (!UrlSafety.isTrustedContentUrl(chosen.downloadUrl, allowLoopbackHttp = allowLoopbackHttpForTests)) {
                log.warn("Blocked untrusted download URL during share sync/import for mod {}", entry.name)
                return@runCatching null
            }

            var failed = false
            modService.install(chosen, instance).collect { event ->
                if (event is ModProgress.Failed) failed = true
            }
            if (failed) null else chosen.fileName
        }.onFailure { err ->
            log.warn("Share mod install failed for {}: {}", entry.name, err.message)
        }.getOrNull()
    }

    /** Copy all current `.jar` files in `mods/` to `<gameDir>/.backup-mods/share-sync-<timestamp>/` atomically. */
    private fun backupCurrentMods(gameDir: Path, modsDir: Path): Pair<Path, Int> {
        val backupRoot = SafePaths.resolveUnder(gameDir, SHARE_BACKUP_DIR_NAME)
        val stamp = BACKUP_TIMESTAMP_FORMAT.format(Instant.now())
        val backupDir = SafePaths.resolveLeafFile(backupRoot, "share-sync-$stamp")
        Files2.ensureDir(backupDir)

        if (!Files.isDirectory(modsDir)) return backupDir to 0
        var copied = 0
        Files2.listDir(modsDir).forEach { source ->
            if (Files.isSymbolicLink(source)) return@forEach
            if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) return@forEach
            val fileName = source.fileName.toString()
            if (!fileName.endsWith(".jar", ignoreCase = true) &&
                !fileName.endsWith(".jar.disabled", ignoreCase = true)
            ) {
                return@forEach
            }
            val target = SafePaths.resolveLeafFile(backupDir, fileName)
            val part = Files2.partFile(target)
            Files.copy(source, part, StandardCopyOption.REPLACE_EXISTING)
            Files2.atomicMove(part, target)
            copied++
        }
        return backupDir to copied
    }

    private fun removeModFileSafely(instance: Instance, modsDir: Path, rawFileName: String): Boolean {
        val safeName = sanitizeLeafFileName(rawFileName) ?: return false
        val target = runCatching { SafePaths.resolveLeafFile(modsDir, safeName) }.getOrNull() ?: return false
        if (Files.isSymbolicLink(target)) return false
        val deleted = runCatching { Files.deleteIfExists(target) }.getOrDefault(false)
        db?.let { database ->
            runCatching {
                Queries.deleteInstalledContent(database, instance.id, ContentType.MOD.token, safeName)
            }
            runCatching {
                Queries.unlinkInstanceMod(database, instance.id, safeName)
            }
        }
        return deleted
    }

    private fun modIdentityKey(source: String, projectId: String): String =
        "${source.trim().lowercase()}:${projectId.trim().lowercase()}"

    private fun pickUniqueName(base: String): String {
        val cleaned = base.trim().ifBlank { "Shared Modpack" }.take(64)
        val existing = runCatching { instanceService.list().map { it.name.lowercase() }.toSet() }
            .getOrDefault(emptySet())
        if (cleaned.lowercase() !in existing) return cleaned
        for (i in 2..99) {
            val candidate = "$cleaned ($i)"
            if (candidate.lowercase() !in existing) return candidate
        }
        return "$cleaned-${System.currentTimeMillis() % 1000}"
    }

    companion object {
        const val SHARE_BACKUP_DIR_NAME = ".backup-mods"
        private const val MAX_REMOTE_MODS = 500
        private val SHARE_CODE_REGEX = Regex("^LMN-[A-Z0-9]{4,8}$")
        private val BARE_CODE_REGEX = Regex("^[A-Z0-9]{4,8}$")
        private val PROJECT_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")
        private val SAFE_LEAF_MOD_FILENAME_REGEX = Regex("^[A-Za-z0-9._+ ()-]{1,120}\\.(jar|zip)$", RegexOption.IGNORE_CASE)
        private val BACKUP_TIMESTAMP_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC)

        /** Validate untrusted remote modpack manifest before creating or mutating any instance files. */
        fun validateRemotePack(shared: CloudSharedModpack) {
            val code = normalizeShareCode(shared.code)
                ?: throw CloudException(
                    CloudErrorKind.VALIDATION,
                    "invalid_share_code",
                    status = 400,
                    message = "Remote modpack contains an invalid share code.",
                )
            if (code != shared.code.trim().uppercase()) {
                throw CloudException(CloudErrorKind.VALIDATION, "invalid_share_code", status = 400)
            }
            val manifest = shared.manifest
            val rawMcVersion = manifest.mcVersion.trim().ifBlank { shared.mcVersion.trim() }
            if (Sanitizers.versionId(rawMcVersion) == null) {
                throw CloudException(
                    CloudErrorKind.VALIDATION,
                    "invalid_manifest",
                    status = 400,
                    message = "Shared modpack contains an invalid Minecraft version identifier.",
                )
            }
            val rawLoaderVersion = manifest.loaderVersion?.trim()?.takeIf { it.isNotEmpty() }
            if (rawLoaderVersion != null && Sanitizers.versionId(rawLoaderVersion) == null) {
                throw CloudException(
                    CloudErrorKind.VALIDATION,
                    "invalid_manifest",
                    status = 400,
                    message = "Shared modpack contains an invalid loader version identifier.",
                )
            }
            if (manifest.mods.size > MAX_REMOTE_MODS) {
                throw CloudException(
                    CloudErrorKind.VALIDATION,
                    "invalid_manifest",
                    status = 400,
                    message = "Shared modpack exceeds maximum mod count ($MAX_REMOTE_MODS).",
                )
            }
            for (entry in manifest.mods) {
                val src = entry.source.trim().lowercase()
                if (src != "modrinth" && src != "curseforge") {
                    throw CloudException(
                        CloudErrorKind.VALIDATION,
                        "invalid_manifest",
                        status = 400,
                        message = "Shared modpack contains an unsupported mod source.",
                    )
                }
                if (!PROJECT_ID_REGEX.matches(entry.projectId.trim())) {
                    throw CloudException(
                        CloudErrorKind.VALIDATION,
                        "invalid_manifest",
                        status = 400,
                        message = "Shared modpack contains an invalid mod project identifier.",
                    )
                }
                val rawFile = entry.fileName?.trim()?.takeIf { it.isNotEmpty() }
                if (rawFile != null) {
                    val sanitized = sanitizeLeafFileName(rawFile)
                    if (sanitized == null || sanitized != rawFile || !SAFE_LEAF_MOD_FILENAME_REGEX.matches(rawFile)) {
                        throw CloudException(
                            CloudErrorKind.VALIDATION,
                            "invalid_manifest",
                            status = 400,
                            message = "Shared modpack contains an unsafe mod file name.",
                        )
                    }
                }
            }
        }

        /** Normalize user input such as `lmn-9x2k` or `9x2k` into canonical `LMN-9X2K`. */
        fun normalizeShareCode(raw: String): String? {
            val compact = raw.trim().uppercase().replace(" ", "")
            val candidate = if (!compact.startsWith("LMN-") && BARE_CODE_REGEX.matches(compact)) {
                "LMN-$compact"
            } else {
                compact
            }
            return candidate.takeIf { SHARE_CODE_REGEX.matches(it) }
        }

        /** Strip safe relative directory prefixes while rejecting traversal, absolute paths, and reserved names. */
        fun sanitizeLeafFileName(raw: String?): String? {
            val value = raw?.trim().orEmpty()
            if (value.isEmpty()) return null
            if (value.any { it.code < 0x20 || it == '\u007F' }) return null
            val normalized = value.replace('\\', '/')
            if (normalized.startsWith("/") || ':' in normalized) return null
            val segments = normalized.split('/')
            if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
            val leaf = segments.last().trim().trimEnd('.', ' ').take(120)
            if (leaf.isEmpty() || ".." in leaf) return null
            if (leaf.any { it in "<>\"|?*" } || SafePaths.isWindowsReservedName(leaf)) return null
            return leaf
        }

        private fun sanitizeManifestTitle(raw: String, extraSecrets: Collection<String>): String {
            var cleaned = SensitiveDataRedactor.redact(raw, extraSecrets = extraSecrets)
            // Strip any accidental absolute Windows/POSIX paths from shared pack titles.
            cleaned = cleaned.replace(Regex("""[A-Za-z]:\\[^\s"']+"""), "")
            cleaned = cleaned.replace(Regex("""/(?:home|Users)/[^\s"']+"""), "")
            cleaned = cleaned.replace(Regex("""\s{2,}"""), " ").trim()
            if (cleaned.isBlank()) cleaned = "Shared Modpack"
            if (cleaned.length < 2) cleaned = "$cleaned Pack"
            return cleaned.take(80)
        }
    }
}
