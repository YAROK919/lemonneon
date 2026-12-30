package com.lumen.launcher.mods

import com.lumen.launcher.content.ContentType
import com.lumen.launcher.content.InstalledContentService
import com.lumen.launcher.db.Db
import com.lumen.launcher.db.Queries
import com.lumen.launcher.downloader.DownloadRequest
import com.lumen.launcher.downloader.DownloadState
import com.lumen.launcher.downloader.Downloader
import com.lumen.launcher.instances.Instance
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Hashes
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.LumenException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One outdated mod file resolved for an instance's Minecraft version and loader. */
data class ModUpdateCandidate(
    val diskFileName: String,
    val logicalFileName: String,
    val enabled: Boolean,
    val projectId: String,
    val title: String,
    val currentVersion: String?,
    val targetVersion: ModVersion,
    val source: ModSource,
    val localSha1: String,
    val localSha512: String,
)

/** One backed-up mod replacement entry stored in `backup-manifest.json`. */
@Serializable
data class ModBackupEntry(
    val oldDiskFileName: String,
    val newDiskFileName: String,
    val logicalOldName: String,
    val logicalNewName: String,
    val projectId: String,
    val title: String,
    val oldVersion: String?,
    val newVersion: String,
    val source: String,
    val enabled: Boolean,
    val oldSha1: String,
)

/** Manifest persisted inside `.backup-mods/<timestamp>/` to support exact rollback. */
@Serializable
data class ModBackupManifest(
    val timestamp: String,
    val instanceId: Long,
    val createdAtMs: Long,
    val entries: List<ModBackupEntry>,
)

/** Result of a batch mod update run. */
data class ModBatchUpdateSummary(
    val updatedCount: Int,
    val failedFiles: List<String>,
    val backupDir: Path?,
)

/** Result of rolling back the newest mod backup batch. */
data class ModRollbackSummary(
    val restoredCount: Int,
    val backupTimestamp: String,
)

/** Progress events emitted during a mass mod update. */
sealed interface ModBatchUpdateEvent {
    data class BackingUp(val index: Int, val total: Int, val fileName: String) : ModBatchUpdateEvent
    data class Downloading(val index: Int, val total: Int, val fileName: String, val fraction: Float?) : ModBatchUpdateEvent
    data class UpdatedFile(val index: Int, val total: Int, val fileName: String, val newVersion: String) : ModBatchUpdateEvent
    data class FailedFile(val index: Int, val total: Int, val fileName: String, val reason: String) : ModBatchUpdateEvent
    data class Completed(val summary: ModBatchUpdateSummary) : ModBatchUpdateEvent
}

/**
 * Checks installed mod jars against Modrinth (by SHA-512/SHA-1) and CurseForge (when keyed),
 * performs atomic batch updates backed up into `.backup-mods/<timestamp>/`, and supports rollback.
 */
class ModUpdateService(
    private val modrinth: ModrinthRepository,
    private val curseForge: CurseForgeRepository,
    private val modService: ModService,
    private val installedContent: InstalledContentService,
    private val downloader: Downloader,
    private val db: Db? = null,
) {
    private val log = Log.get("ModUpdateService")
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private data class LocalModFile(
        val diskFileName: String,
        val logicalFileName: String,
        val enabled: Boolean,
        val path: Path,
        val sha1: String,
        val sha512: String,
        val projectId: String?,
        val title: String,
        val currentVersion: String?,
        val source: String?,
    )

    /** Inspect every `.jar`/`.jar.disabled` in `mods/` and return strictly compatible updates. */
    suspend fun checkUpdates(instance: Instance): List<ModUpdateCandidate> = withContext(Dispatchers.IO) {
        val loader = instance.loaderKind ?: return@withContext emptyList()
        val gameVersion = instance.gameVersion.ifBlank { instance.versionId.substringBefore('-') }
        if (gameVersion.isBlank()) return@withContext emptyList()

        val modsDir = instance.gameDir.resolve("mods")
        if (!Files.isDirectory(modsDir)) return@withContext emptyList()

        val contentByFile = runCatching {
            installedContent.load(instance, ContentType.MOD).associateBy { it.fileName.lowercase() }
        }.getOrDefault(emptyMap())
        val modRowsByFile = db?.let { database ->
            runCatching { Queries.loadInstanceMods(database, instance.id) }.getOrDefault(emptyList())
                .associateBy { it.modId.lowercase() }
        }.orEmpty()

        val localFiles = Files2.listDir(modsDir)
            .filter { path ->
                if (!Files.isRegularFile(path)) return@filter false
                val lower = path.fileName.toString().lowercase()
                lower.endsWith(".jar") || lower.endsWith(".jar.disabled")
            }
            .mapNotNull { path ->
                val diskName = path.fileName.toString()
                val enabled = !diskName.endsWith(".disabled", ignoreCase = true)
                val logicalName = if (enabled) diskName else diskName.removeSuffix(".disabled")
                val sha1 = Hashes.sha1OrNull(path) ?: return@mapNotNull null
                val sha512 = Hashes.sha512OrNull(path) ?: return@mapNotNull null
                val contentRow = contentByFile[logicalName.lowercase()]
                val modId = logicalName.removeSuffix(".jar").lowercase()
                val modRow = modRowsByFile[modId] ?: modRowsByFile[logicalName.lowercase()]
                LocalModFile(
                    diskFileName = diskName,
                    logicalFileName = logicalName,
                    enabled = enabled,
                    path = path,
                    sha1 = sha1.lowercase(),
                    sha512 = sha512.lowercase(),
                    projectId = contentRow?.projectId ?: modRow?.projectId,
                    title = contentRow?.title?.takeIf { it.isNotBlank() }
                        ?: modRow?.modName?.takeIf { it.isNotBlank() }
                        ?: logicalName.removeSuffix(".jar"),
                    currentVersion = contentRow?.versionNumber?.takeIf { it.isNotBlank() }
                        ?: modRow?.installedVersion?.takeIf { it.isNotBlank() },
                    source = contentRow?.source ?: modRow?.source,
                )
            }

        if (localFiles.isEmpty()) return@withContext emptyList()

        val candidates = ArrayList<ModUpdateCandidate>()
        val matchedFiles = HashSet<String>()

        // Step 1: Modrinth batch update check by SHA-512, then SHA-1 for unmatched jars.
        val modrinthBySha512 = runCatching {
            modrinth.latestUpdatesByHash(localFiles.map { it.sha512 }, gameVersion, loader, "sha512")
        }.onFailure { log.warn("Modrinth SHA-512 update check failed: {}", it.message) }
            .getOrDefault(emptyMap())

        val unmatchedForSha1 = localFiles.filter { it.sha512 !in modrinthBySha512 }
        val modrinthBySha1 = if (unmatchedForSha1.isNotEmpty()) {
            runCatching {
                modrinth.latestUpdatesByHash(unmatchedForSha1.map { it.sha1 }, gameVersion, loader, "sha1")
            }.onFailure { log.warn("Modrinth SHA-1 update check failed: {}", it.message) }
                .getOrDefault(emptyMap())
        } else {
            emptyMap()
        }

        val pendingModrinth = ArrayList<Pair<LocalModFile, ModVersion>>()
        for (local in localFiles) {
            val target = modrinthBySha512[local.sha512] ?: modrinthBySha1[local.sha1] ?: continue
            matchedFiles += local.diskFileName.lowercase()
            if (isGenuineUpdate(target, local.sha1, local.sha512, gameVersion, loader)) {
                pendingModrinth += local to target
            }
        }

        if (pendingModrinth.isNotEmpty()) {
            val currentBySha512 = runCatching {
                modrinth.currentVersionsByHash(pendingModrinth.map { it.first.sha512 }, "sha512")
            }.getOrDefault(emptyMap())
            val projectsById = runCatching {
                modrinth.projectsByIds(pendingModrinth.map { it.second.projectId })
            }.getOrDefault(emptyMap())

            for ((local, target) in pendingModrinth) {
                val resolvedCurrent = local.currentVersion ?: currentBySha512[local.sha512]?.versionNumber
                val resolvedTitle = projectsById[target.projectId]?.title?.takeIf { it.isNotBlank() }
                    ?: local.title
                candidates += ModUpdateCandidate(
                    diskFileName = local.diskFileName,
                    logicalFileName = local.logicalFileName,
                    enabled = local.enabled,
                    projectId = target.projectId,
                    title = resolvedTitle,
                    currentVersion = resolvedCurrent,
                    targetVersion = target.copy(projectType = ModProjectType.MOD),
                    source = ModSource.MODRINTH,
                    localSha1 = local.sha1,
                    localSha512 = local.sha512,
                )
            }
        }

        // Step 2: CurseForge fallback for unmatched jars when an API key is configured.
        val remaining = localFiles.filter { it.diskFileName.lowercase() !in matchedFiles }
        if (remaining.isNotEmpty() && curseForge.isConfigured) {
            val needFingerprint = remaining.filter {
                !(it.source.equals("CURSEFORGE", ignoreCase = true) && !it.projectId.isNullOrBlank())
            }
            val fingerprintByFile = needFingerprint.associate { it.diskFileName.lowercase() to CurseForgeFingerprint.ofFile(it.path) }
            val cfMatches = runCatching {
                curseForge.matchFingerprints(fingerprintByFile.values.toList())
            }.onFailure { err ->
                if (err is LumenException && err.code == ErrorCode.AUTH) {
                    log.warn("CurseForge key unavailable during mod update check; skipping CurseForge.")
                } else {
                    log.warn("CurseForge fingerprint lookup failed: {}", err.message)
                }
            }.getOrDefault(emptyMap())

            for (local in remaining) {
                val knownCfProjectId = local.projectId?.takeIf {
                    local.source.equals("CURSEFORGE", ignoreCase = true) && it.isNotBlank()
                } ?: fingerprintByFile[local.diskFileName.lowercase()]?.let { fp -> cfMatches[fp]?.projectId }
                    ?: continue

                val versions = runCatching {
                    curseForge.versions(knownCfProjectId, gameVersion, loader)
                }.onFailure { err ->
                    log.debug("CurseForge versions lookup failed for {}: {}", knownCfProjectId, err.message)
                }.getOrDefault(emptyList())

                // Filter strictly before pickVersion because ModService.pickVersion falls back to
                // incompatible candidates when no compatible file exists.
                val compatible = versions.filter {
                    it.downloadUrl.isNotBlank() &&
                        CompatibilityChecker.check(it, gameVersion, loader).compatible
                }
                val best = modService.pickVersion(compatible, gameVersion, loader) ?: continue
                if (!isGenuineUpdate(best, local.sha1, local.sha512, gameVersion, loader)) continue
                if (local.currentVersion != null && best.versionNumber == local.currentVersion) continue

                candidates += ModUpdateCandidate(
                    diskFileName = local.diskFileName,
                    logicalFileName = local.logicalFileName,
                    enabled = local.enabled,
                    projectId = knownCfProjectId,
                    title = local.title,
                    currentVersion = local.currentVersion,
                    targetVersion = best.copy(projectType = ModProjectType.MOD),
                    source = ModSource.CURSEFORGE,
                    localSha1 = local.sha1,
                    localSha512 = local.sha512,
                )
            }
        }

        candidates.sortedBy { it.title.lowercase() }
    }

    /**
     * Back up every old jar into `.backup-mods/<timestamp>/` and atomically swap in the new jars.
     *
     * Backup copies live outside `mods/` so loaders and `.mrpack` exports never see them.
     */
    fun updateAll(
        instance: Instance,
        candidates: List<ModUpdateCandidate>,
    ): Flow<ModBatchUpdateEvent> = channelFlow {
        if (candidates.isEmpty()) {
            send(ModBatchUpdateEvent.Completed(ModBatchUpdateSummary(0, emptyList(), null)))
            return@channelFlow
        }

        val modsDir = Files2.ensureDir(instance.gameDir.resolve("mods"))
        val backupsRoot = Files2.ensureDir(instance.gameDir.resolve(BACKUP_ROOT_DIR))
        val timestamp = createUniqueTimestamp(backupsRoot)
        val backupDir = Files2.ensureDir(backupsRoot.resolve(timestamp))

        val entries = ArrayList<ModBackupEntry>()
        val failedFiles = ArrayList<String>()
        val total = candidates.size

        for ((idx, candidate) in candidates.withIndex()) {
            val step = idx + 1
            val oldFile = ModFileName.resolveIn(modsDir, candidate.diskFileName)
            if (!Files2.isFile(oldFile)) {
                val reason = "Missing original jar"
                failedFiles += candidate.diskFileName
                send(ModBatchUpdateEvent.FailedFile(step, total, candidate.title, reason))
                continue
            }

            try {
                send(ModBatchUpdateEvent.BackingUp(step, total, candidate.title))
                val backupTarget = ModFileName.resolveIn(backupDir, candidate.diskFileName)
                copyAtomically(oldFile, backupTarget)

                val newLogicalName = ModFileName.sanitize(
                    candidate.targetVersion.fileName.ifBlank { candidate.logicalFileName },
                )
                val newDiskName = if (candidate.enabled) newLogicalName else "$newLogicalName.disabled"
                val stagingTarget = backupDir.resolve(".staging-$newLogicalName")
                val finalTarget = ModFileName.resolveIn(modsDir, newDiskName)

                val downloadRequest = DownloadRequest(
                    url = candidate.targetVersion.downloadUrl,
                    target = stagingTarget,
                    sha1 = candidate.targetVersion.sha1,
                    size = candidate.targetVersion.fileSize.takeIf { it > 0 },
                    label = newLogicalName,
                )

                var downloadError: String? = null
                downloader.download(downloadRequest).collect { state ->
                    when (state) {
                        is DownloadState.Running -> send(
                            ModBatchUpdateEvent.Downloading(step, total, candidate.title, state.fraction),
                        )
                        is DownloadState.Failed -> downloadError = state.error
                        else -> Unit
                    }
                }
                if (downloadError != null) {
                    runCatching { Files.deleteIfExists(stagingTarget) }
                    throw IllegalStateException(downloadError)
                }
                if (!Files2.isFile(stagingTarget)) {
                    throw IllegalStateException("Downloaded file missing")
                }

                // Atomically place the verified jar into mods/ before touching the old file.
                val movePart = Files2.partFile(finalTarget)
                Files.copy(stagingTarget, movePart, StandardCopyOption.REPLACE_EXISTING)
                Files2.atomicMove(movePart, finalTarget)
                runCatching { Files.deleteIfExists(stagingTarget) }

                if (!newDiskName.equals(candidate.diskFileName, ignoreCase = true)) {
                    runCatching { Files.deleteIfExists(oldFile) }
                }
                updateDbAfterSwap(instance, candidate, newLogicalName)

                entries += ModBackupEntry(
                    oldDiskFileName = candidate.diskFileName,
                    newDiskFileName = newDiskName,
                    logicalOldName = candidate.logicalFileName,
                    logicalNewName = newLogicalName,
                    projectId = candidate.projectId,
                    title = candidate.title,
                    oldVersion = candidate.currentVersion,
                    newVersion = candidate.targetVersion.versionNumber,
                    source = candidate.source.name,
                    enabled = candidate.enabled,
                    oldSha1 = candidate.localSha1,
                )
                send(ModBatchUpdateEvent.UpdatedFile(step, total, candidate.title, candidate.targetVersion.versionNumber))
            } catch (t: Throwable) {
                log.warn("Failed updating mod {} ({}): {}", candidate.title, candidate.diskFileName, t.message)
                failedFiles += candidate.diskFileName
                send(ModBatchUpdateEvent.FailedFile(step, total, candidate.title, t.message ?: "error"))
            }
        }

        if (entries.isNotEmpty()) {
            val manifest = ModBackupManifest(
                timestamp = timestamp,
                instanceId = instance.id,
                createdAtMs = System.currentTimeMillis(),
                entries = entries,
            )
            writeManifestAtomically(backupDir.resolve(MANIFEST_FILE_NAME), manifest)
            send(
                ModBatchUpdateEvent.Completed(
                    ModBatchUpdateSummary(entries.size, failedFiles, backupDir),
                ),
            )
        } else {
            runCatching { Files2.deleteRecursively(backupDir) }
            send(
                ModBatchUpdateEvent.Completed(
                    ModBatchUpdateSummary(0, failedFiles, null),
                ),
            )
        }
    }.flowOn(Dispatchers.IO)

    /** Return the newest backup batch folder under `.backup-mods/`, or null if none exist. */
    fun latestBackupDir(instance: Instance): Path? {
        val root = instance.gameDir.resolve(BACKUP_ROOT_DIR)
        if (!Files.isDirectory(root)) return null
        return Files2.listDir(root)
            .filter { dir ->
                Files.isDirectory(dir) &&
                    (Files.isRegularFile(dir.resolve(MANIFEST_FILE_NAME)) ||
                        Files2.listDir(dir).any {
                            val lower = it.fileName.toString().lowercase()
                            lower.endsWith(".jar") || lower.endsWith(".jar.disabled")
                        })
            }
            .maxByOrNull { it.fileName.toString() }
    }

    /** Root folder holding timestamped mod backup snapshots for [instance]. */
    fun backupsRoot(instance: Instance): Path = instance.gameDir.resolve(BACKUP_ROOT_DIR)

    /** Restore the newest backup batch into `mods/`, removing the replaced jars atomically. */
    suspend fun rollbackLatest(instance: Instance): ModRollbackSummary = withContext(Dispatchers.IO) {
        val backupDir = latestBackupDir(instance)
            ?: throw IllegalStateException("No mod backup found")
        val modsDir = Files2.ensureDir(instance.gameDir.resolve("mods"))
        val manifestFile = backupDir.resolve(MANIFEST_FILE_NAME)
        var restored = 0

        if (Files.isRegularFile(manifestFile)) {
            val manifest = json.decodeFromString(
                ModBackupManifest.serializer(),
                Files.readString(manifestFile, StandardCharsets.UTF_8),
            )
            for (entry in manifest.entries) {
                val backupJar = ModFileName.resolveIn(backupDir, entry.oldDiskFileName)
                if (!Files2.isFile(backupJar)) continue
                val restoreTarget = ModFileName.resolveIn(modsDir, entry.oldDiskFileName)
                copyAtomically(backupJar, restoreTarget)

                if (!entry.newDiskFileName.equals(entry.oldDiskFileName, ignoreCase = true)) {
                    val newJar = ModFileName.resolveIn(modsDir, entry.newDiskFileName)
                    runCatching { Files.deleteIfExists(newJar) }
                }
                restoreDbAfterRollback(instance, entry)
                restored++
            }
        } else {
            val jars = Files2.listDir(backupDir).filter {
                val lower = it.fileName.toString().lowercase()
                Files.isRegularFile(it) && (lower.endsWith(".jar") || lower.endsWith(".jar.disabled"))
            }
            for (jar in jars) {
                val target = ModFileName.resolveIn(modsDir, jar.fileName.toString())
                copyAtomically(jar, target)
                restored++
            }
        }

        // Consume the restored snapshot so repeated rollbacks walk back through older backups.
        runCatching { Files2.deleteRecursively(backupDir) }
        ModRollbackSummary(restoredCount = restored, backupTimestamp = backupDir.fileName.toString())
    }

    private fun updateDbAfterSwap(
        instance: Instance,
        candidate: ModUpdateCandidate,
        newLogicalName: String,
    ) {
        if (!newLogicalName.equals(candidate.logicalFileName, ignoreCase = true)) {
            installedContent.forget(instance, ContentType.MOD, candidate.logicalFileName)
            db?.let { database ->
                val oldModId = candidate.logicalFileName.removeSuffix(".jar")
                runCatching { Queries.unlinkInstanceMod(database, instance.id, oldModId) }
                runCatching { Queries.unlinkInstanceMod(database, instance.id, candidate.projectId) }
            }
        }
        installedContent.record(
            instance = instance,
            contentType = ContentType.MOD,
            fileName = newLogicalName,
            title = candidate.title,
            projectId = candidate.projectId,
            versionNumber = candidate.targetVersion.versionNumber,
            source = candidate.source.name,
            sha1 = candidate.targetVersion.sha1,
        )
        if (!candidate.enabled) {
            installedContent.setEnabled(instance, ContentType.MOD, newLogicalName, enabled = false)
        }
        db?.let { database ->
            val newModId = newLogicalName.removeSuffix(".jar")
            runCatching {
                Queries.linkInstanceMod(
                    db = database,
                    instanceId = instance.id,
                    modId = newModId,
                    modName = candidate.title,
                    projectId = candidate.projectId,
                    source = candidate.source.name,
                    installedVersion = candidate.targetVersion.versionNumber,
                )
                Queries.setModEnabled(database, instance.id, newModId, candidate.enabled)
            }
        }
    }

    private fun restoreDbAfterRollback(instance: Instance, entry: ModBackupEntry) {
        if (!entry.logicalNewName.equals(entry.logicalOldName, ignoreCase = true)) {
            installedContent.forget(instance, ContentType.MOD, entry.logicalNewName)
            db?.let { database ->
                val newModId = entry.logicalNewName.removeSuffix(".jar")
                runCatching { Queries.unlinkInstanceMod(database, instance.id, newModId) }
            }
        }
        installedContent.record(
            instance = instance,
            contentType = ContentType.MOD,
            fileName = entry.logicalOldName,
            title = entry.title,
            projectId = entry.projectId,
            versionNumber = entry.oldVersion,
            source = entry.source,
            sha1 = entry.oldSha1,
        )
        if (!entry.enabled) {
            installedContent.setEnabled(instance, ContentType.MOD, entry.logicalOldName, enabled = false)
        }
        db?.let { database ->
            val oldModId = entry.logicalOldName.removeSuffix(".jar")
            runCatching {
                Queries.linkInstanceMod(
                    db = database,
                    instanceId = instance.id,
                    modId = oldModId,
                    modName = entry.title,
                    projectId = entry.projectId,
                    source = entry.source,
                    installedVersion = entry.oldVersion,
                )
                Queries.setModEnabled(database, instance.id, oldModId, entry.enabled)
            }
        }
    }

    private fun writeManifestAtomically(target: Path, manifest: ModBackupManifest) {
        Files2.ensureParent(target)
        val part = Files2.partFile(target)
        val text = json.encodeToString(ModBackupManifest.serializer(), manifest)
        Files.writeString(part, text, StandardCharsets.UTF_8)
        Files2.atomicMove(part, target)
    }

    private fun copyAtomically(source: Path, target: Path) {
        Files2.ensureParent(target)
        val part = Files2.partFile(target)
        try {
            Files.copy(source, part, StandardCopyOption.REPLACE_EXISTING)
            Files2.atomicMove(part, target)
        } finally {
            runCatching { Files.deleteIfExists(part) }
        }
    }

    private fun createUniqueTimestamp(backupsRoot: Path): String {
        val base = Instant.now().atZone(ZoneId.systemDefault()).format(BACKUP_TIME_FORMAT)
        var candidate = base
        var suffix = 1
        while (Files.exists(backupsRoot.resolve(candidate))) {
            candidate = "$base-$suffix"
            suffix++
        }
        return candidate
    }

    companion object {
        const val BACKUP_ROOT_DIR = ".backup-mods"
        const val MANIFEST_FILE_NAME = "backup-manifest.json"
        private val BACKUP_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

        /** Check whether [target] is a genuine, compatible update different from the local jar. */
        internal fun isGenuineUpdate(
            target: ModVersion,
            localSha1: String,
            localSha512: String,
            gameVersion: String,
            loader: LoaderKind,
        ): Boolean {
            if (target.downloadUrl.isBlank()) return false
            if (!CompatibilityChecker.check(target, gameVersion, loader).compatible) return false
            val sameSha512 = !target.sha512.isNullOrBlank() && target.sha512.equals(localSha512, ignoreCase = true)
            val sameSha1 = !target.sha1.isNullOrBlank() && target.sha1.equals(localSha1, ignoreCase = true)
            return !sameSha512 && !sameSha1
        }
    }
}
