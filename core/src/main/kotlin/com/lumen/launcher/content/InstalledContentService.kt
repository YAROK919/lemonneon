package com.lumen.launcher.content

import com.lumen.launcher.db.Db
import com.lumen.launcher.db.InstalledContentRow
import com.lumen.launcher.db.Queries
import com.lumen.launcher.instances.Instance
import com.lumen.launcher.mods.ModFileName
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.SafePaths
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/** The four kinds of content the library manages. */
enum class ContentType(val token: String, val label: String) {
    MOD("mod", "Мод"),
    SHADER("shader", "Шейдер"),
    RESOURCEPACK("resourcepack", "Ресурспак"),
    DATAPACK("datapack", "Датапак"),
    ;

    companion object {
        fun fromToken(raw: String?): ContentType? =
            entries.firstOrNull { it.token.equals(raw?.trim(), ignoreCase = true) }
    }
}

/** One row of the "Установленные" tab: what the DB knows, plus what is on disk right now. */
data class InstalledContent(
    val instanceId: Long,
    val contentType: ContentType,
    val projectId: String?,
    val title: String,
    val versionNumber: String?,
    val fileName: String,
    val source: String?,
    val enabled: Boolean,
    val installedAt: Long,
    /** Set when the file exists in the instance but the database has never seen it. */
    val orphan: Boolean = false,
    /**
     * Эталонный SHA-1, записанный при установке.
     *
     * Нужен проверке целостности: без него о повреждении файла можно только догадываться по
     * внешности архива. `null` — файл положили в папку вручную, для него эталона нет.
     */
    val sha1: String? = null,
    /** World directory name under `saves/` for [ContentType.DATAPACK]; `null` for instance-level content. */
    val worldName: String? = null,
)

/**
 * The installed-content directory: what the user has, where, in a form the library tab can show.
 *
 * One table backs all four content kinds (`mod`, `shader`, `resourcepack`, `datapack`). Two writers
 * feed it: the installer records every successful install, and a folder scan discovers files the
 * user dropped in by hand and records those too. Reading is always a join of the two, so a file
 * deleted by hand disappears from the tab on the next open rather than lingering as a phantom.
 */
class InstalledContentService(private val db: Db? = null) {

    private val log = Log.get("InstalledContentService")

    // -- reading ------------------------------------------------------------

    /**
     * Everything installed in [instance], optionally filtered by [contentType], sorted by title.
     *
     * The database rows are merged with the folder scan: a row whose file has vanished is dropped,
     * and a file that has no row is listed as an [InstalledContent.orphan] so the UI can still show
     * it (with the file name as its title) and offer to remove it.
     */
    fun load(instance: Instance, contentType: ContentType? = null): List<InstalledContent> {
        val rows = database()?.let {
            Queries.loadInstalledContent(it, instance.id, contentType?.token)
        }.orEmpty()
        // Files are keyed by `(contentType, recordedFileName)` so a disabled `x.jar.disabled` is
        // still `x.jar` in the table, and datapacks are keyed by `<worldName>/<pack.zip>`.
        val onDisk = onDiskEntries(instance, contentType)

        val fromRows = rows
            .filter { row ->
                val rowType = contentType ?: ContentType.fromToken(row.contentType) ?: ContentType.MOD
                (rowType to row.fileName) in onDisk
            }
            .map { row ->
                val rowType = contentType ?: ContentType.fromToken(row.contentType) ?: ContentType.MOD
                val diskPath = onDisk.getValue(rowType to row.fileName)
                val resolvedWorld = row.worldName ?: if (rowType == ContentType.DATAPACK && '/' in row.fileName) {
                    row.fileName.substringBefore('/')
                } else null
                InstalledContent(
                    instanceId = row.instanceId,
                    contentType = rowType,
                    projectId = row.projectId,
                    title = row.title,
                    versionNumber = row.versionNumber,
                    fileName = row.fileName,
                    source = row.source,
                    enabled = !diskPath.fileName.toString().endsWith(".disabled", ignoreCase = true),
                    installedAt = row.installedAt,
                    sha1 = row.sha1,
                    worldName = resolvedWorld,
                )
            }

        val claimed = rows.map { row ->
            val rowType = contentType ?: ContentType.fromToken(row.contentType) ?: ContentType.MOD
            rowType to row.fileName
        }.toSet()
        val orphans = onDisk
            .filterKeys { key -> key !in claimed }
            .map { (key, path) ->
                val (type, fileName) = key
                val world = if (type == ContentType.DATAPACK && '/' in fileName) {
                    fileName.substringBefore('/')
                } else null
                InstalledContent(
                    instanceId = instance.id,
                    contentType = type,
                    projectId = null,
                    title = prettyName(fileName),
                    versionNumber = null,
                    fileName = fileName,
                    source = null,
                    enabled = !path.fileName.toString().endsWith(".disabled", ignoreCase = true),
                    installedAt = 0L,
                    orphan = true,
                    worldName = world,
                )
            }

        return (fromRows + orphans).sortedBy { it.title.lowercase() }
    }

    /**
     * Map of every `(contentType, recordedFileName)` in the instance, keyed by its enabled spelling.
     *
     * For datapacks, `recordedFileName` is `<worldName>/<pack.zip>` so two worlds can hold the
     * same pack file name without colliding in the database primary key.
     */
    private fun onDiskEntries(instance: Instance, contentType: ContentType?): Map<Pair<ContentType, String>, Path> {
        val types = contentType?.let { listOf(it) } ?: ContentType.entries.toList()
        val result = LinkedHashMap<Pair<ContentType, String>, Path>()
        for (type in types) {
            scanForType(instance, type).forEach { (name, path) ->
                val key = type to enabledName(name)
                val existing = result[key]
                // Prefer the live enabled path when both `<name>` and `<name>.disabled` exist on disk.
                if (existing == null || existing.fileName.toString().endsWith(".disabled", ignoreCase = true)) {
                    result[key] = path
                }
            }
        }
        return result
    }

    /** `x.jar.disabled` -> `x.jar`; anything else is already its enabled spelling. */
    private fun enabledName(fileName: String): String =
        if (fileName.endsWith(".disabled", ignoreCase = true)) {
            fileName.substring(0, fileName.length - ".disabled".length)
        } else {
            fileName
        }

    /**
     * Пути к файлам проверки целостности: путь плюс ожидаемый SHA-1.
     */
    fun integrityTargets(instance: Instance, contentType: ContentType? = null): List<Pair<Path, String>> =
        load(instance, contentType)
            .mapNotNull { item ->
                val sha1 = item.sha1 ?: return@mapNotNull null
                val path = fileFor(instance, item.contentType, item.fileName)
                    ?: resolveTargetDirAndLeaf(instance, item.contentType, item.fileName).let { (dir, leaf) ->
                        if (dir != null && leaf != null) dir.resolve(leaf) else null
                    }
                (path ?: return@mapNotNull null) to sha1
            }

    /** Counts per content type, for the tab badges. */
    fun counts(instance: Instance): Map<ContentType, Int> =
        ContentType.entries.associateWith { type -> load(instance, type).size }

    // -- writing ------------------------------------------------------------

    /**
     * Record a successful install. The installer calls this for every file it wrote, whatever the
     * content type, so the tab fills in without a second scan after each install.
     */
    fun record(
        instance: Instance,
        contentType: ContentType,
        fileName: String,
        title: String,
        projectId: String? = null,
        versionNumber: String? = null,
        source: String? = null,
        sha1: String? = null,
        worldName: String? = null,
    ) {
        val database = database() ?: return
        val storedName = if (contentType == ContentType.DATAPACK && !worldName.isNullOrBlank() && '/' !in fileName) {
            "$worldName/$fileName"
        } else {
            fileName
        }
        val resolvedWorld = worldName ?: if (contentType == ContentType.DATAPACK && '/' in storedName) {
            storedName.substringBefore('/')
        } else null
        runCatching {
            Queries.upsertInstalledContent(
                database,
                InstalledContentRow(
                    instanceId = instance.id,
                    contentType = contentType.token,
                    projectId = projectId,
                    title = title,
                    versionNumber = versionNumber,
                    fileName = storedName,
                    source = source,
                    enabled = true,
                    installedAt = System.currentTimeMillis(),
                    sha1 = sha1,
                    worldName = resolvedWorld,
                ),
            )
        }.onFailure { log.warn("Не удалось записать установленный контент {}: {}", storedName, it.message) }
    }

    /** Remove a row (its file is deleted by the caller). */
    fun forget(instance: Instance, contentType: ContentType, fileName: String) {
        val database = database() ?: return
        runCatching { Queries.deleteInstalledContent(database, instance.id, contentType.token, fileName) }
            .onFailure { log.warn("Не удалось удалить запись о контенте {}: {}", fileName, it.message) }
    }

    /**
     * Enable or disable a file by renaming it to `.disabled` and back with conflict checks.
     *
     * Pass [renameFile] = `false` when the caller already performed the atomic file rename and
     * only wants the database row synchronized.
     */
    fun setEnabled(
        instance: Instance,
        contentType: ContentType,
        fileName: String,
        enabled: Boolean,
        renameFile: Boolean = true,
    ) {
        val logicalRecordName = enabledName(fileName)
        if (renameFile) {
            val (directory, leafName) = resolveTargetDirAndLeaf(instance, contentType, logicalRecordName)
            if (directory != null && leafName != null) {
                ModFileName.toggle(directory, leafName, enabled)
            }
        }
        val database = database() ?: return
        runCatching {
            Queries.setInstalledContentEnabled(database, instance.id, contentType.token, logicalRecordName, enabled)
        }.onFailure { log.warn("Не удалось обновить состояние {}: {}", logicalRecordName, it.message) }
    }

    /**
     * Delete an installed file, then its row.
     */
    fun remove(instance: Instance, contentType: ContentType, fileName: String): Boolean {
        val (directory, leafName) = resolveTargetDirAndLeaf(instance, contentType, fileName)
        if (directory == null || leafName == null) return false
        var deleted = false
        for (candidate in listOf(leafName, "$leafName.disabled")) {
            val path = safeResolve(directory, candidate) ?: continue
            if (Files2.isFile(path)) {
                runCatching { Files2.deleteRecursively(path) }
                    .onSuccess { deleted = true }
                    .onFailure { log.warn("Не удалось удалить {}: {}", candidate, it.message) }
            }
        }
        forget(instance, contentType, fileName)
        return deleted
    }

    /**
     * First-run reconciliation: scan every folder (including per-world datapacks) and record what is found.
     */
    fun reconcile(instance: Instance): Int {
        var added = 0
        for (type in ContentType.entries) {
            val present = scanForType(instance, type)
                .mapKeys { (name, _) -> enabledName(name) }
            val known = database()
                ?.let { Queries.loadInstalledContent(it, instance.id, type.token) }
                .orEmpty()
                .map { it.fileName }
                .toSet()
            for (fileName in present.keys) {
                if (fileName !in known) {
                    val world = if (type == ContentType.DATAPACK && '/' in fileName) {
                        fileName.substringBefore('/')
                    } else null
                    record(
                        instance = instance,
                        contentType = type,
                        fileName = fileName,
                        title = prettyName(fileName),
                        worldName = world,
                    )
                    added++
                }
            }
            for (row in known) {
                if (row !in present) forget(instance, type, row)
            }
        }
        if (added > 0) log.info("Найдено файлов в инстансе «{}»: {}", instance.name, added)
        return added
    }

    // -- directories ---------------------------------------------------------

    /**
     * Where each content type lives inside an instance (or inside a world for datapacks).
     */
    fun directoryFor(instance: Instance, contentType: ContentType?, worldName: String? = null): Path? = when (contentType) {
        ContentType.MOD -> instance.gameDir.resolve("mods")
        ContentType.SHADER -> instance.gameDir.resolve("shaderpacks")
        ContentType.RESOURCEPACK -> instance.gameDir.resolve("resourcepacks")
        ContentType.DATAPACK -> worldName?.takeIf { it.isNotBlank() }?.let { world ->
            safeResolve(instance.gameDir.resolve("saves"), world)?.resolve("datapacks")
        }
        null -> null
    }

    /** Path of one installed file, for deletion. Tries the enabled spelling, then the parked one. */
    fun fileFor(instance: Instance, contentType: ContentType, fileName: String): Path? {
        val (directory, leafName) = resolveTargetDirAndLeaf(instance, contentType, fileName)
        if (directory == null || leafName == null) return null
        for (candidate in listOf(leafName, "$leafName.disabled")) {
            val resolved = safeResolve(directory, candidate)
            if (resolved != null && Files2.isFile(resolved)) return resolved
        }
        return null
    }

    /** Human-readable title from a file name: strip archives, the `.disabled` marker and extensions. */
    fun prettyName(fileName: String): String {
        val leaf = fileName.substringAfterLast('/')
        var stem = Paths.get(leaf).fileName.toString().removeSuffix(".disabled")
        stem = stem.substringBeforeLast('.', stem)
        stem = stem.trim().trim('-', '_', '.').ifBlank { leaf }
        return stem.replace('-', ' ').replace('_', ' ').trim().ifBlank { leaf }
    }

    /**
     * True when a file name belongs to [contentType].
     */
    fun matchesType(fileName: String, contentType: ContentType): Boolean {
        val lower = fileName.substringAfterLast('/').lowercase().removeSuffix(".disabled")
        return when (contentType) {
            ContentType.MOD -> lower.endsWith(".jar")
            ContentType.SHADER -> lower.endsWith(".zip") || lower.endsWith(".shader")
            ContentType.RESOURCEPACK, ContentType.DATAPACK -> lower.endsWith(".zip")
        }
    }

    // -- internals ----------------------------------------------------------

    private fun database(): Db? = db

    private fun scanForType(instance: Instance, contentType: ContentType): Map<String, Path> {
        if (contentType != ContentType.DATAPACK) {
            return scanDirectory(instance, contentType, directoryFor(instance, contentType))
        }
        val saves = instance.gameDir.resolve("saves")
        return runCatching {
            val result = LinkedHashMap<String, Path>()
            for (worldDir in Files2.listDir(saves)) {
                if (!Files.isDirectory(worldDir)) continue
                val worldName = worldDir.fileName.toString()
                val dpDir = worldDir.resolve("datapacks")
                for (file in Files2.listDir(dpDir)) {
                    if (Files2.isFile(file) && matchesType(file.fileName.toString(), ContentType.DATAPACK)) {
                        result["$worldName/${file.fileName}"] = file
                    }
                }
            }
            result
        }.getOrElse {
            log.warn("Не удалось просканировать датапаки в «{}»: {}", instance.name, it.message)
            emptyMap()
        }
    }

    private fun resolveTargetDirAndLeaf(
        instance: Instance,
        contentType: ContentType,
        fileName: String,
    ): Pair<Path?, String?> {
        if (contentType != ContentType.DATAPACK) {
            return directoryFor(instance, contentType) to fileName
        }
        val slash = fileName.indexOf('/')
        if (slash <= 0 || slash >= fileName.length - 1) return null to null
        val worldName = fileName.substring(0, slash)
        val leaf = fileName.substring(slash + 1)
        return directoryFor(instance, ContentType.DATAPACK, worldName) to leaf
    }

    private fun scanDirectory(
        instance: Instance,
        contentType: ContentType,
        directory: Path?,
    ): Map<String, Path> {
        if (directory == null) return emptyMap()
        return runCatching {
            Files2.listDir(directory)
                .filter { Files2.isFile(it) }
                .filter { matchesType(it.fileName.toString(), contentType) }
                .associate { it.fileName.toString() to it }
        }.getOrElse {
            log.warn("Не удалось просканировать {} в «{}»: {}", contentType.token, instance.name, it.message)
            emptyMap()
        }
    }

    /** Join an untrusted file name through [SafePaths], refusing anything that escapes the directory. */
    private fun safeResolve(directory: Path, fileName: String): Path? = runCatching {
        SafePaths.resolveLeafFile(directory, fileName)
    }.getOrNull()
}
