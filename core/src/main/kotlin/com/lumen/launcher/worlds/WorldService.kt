package com.lumen.launcher.worlds

import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.SafePaths
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Metadata shown for a single world in the saves list. */
data class WorldInfo(
    val dir: Path,
    val name: String,
    val lastModified: Long,
    val sizeBytes: Long,
    val hasPlayerData: Boolean,
)

/** Discovery, timestamped zip backups and restore of Minecraft worlds. */
class WorldService(private val backupsRoot: Path = AppPaths.backups) {

    companion object {
        /** Timestamp format used in archive names; sortable and safe on Windows. */
        val TIMESTAMP_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

        private const val MAX_RESTORE_ENTRIES = 20_000
        private const val MAX_RESTORE_TOTAL_BYTES = 1024L * 1024L * 1024L
    }

    /** Scan `saves/` for world directories; `level.dat` is never parsed as NBT. */
    fun listWorlds(instanceGameDir: Path): List<WorldInfo> {
        val saves = instanceGameDir.resolve("saves")
        if (!Files.isDirectory(saves)) return emptyList()
        return Files2.listDir(saves)
            .filter { Files.isDirectory(it) }
            .map { dir -> worldInfo(dir) }
            .sortedByDescending { it.lastModified }
    }

    /**
     * Zip one world into `backups/<sanitized instance>/<world>-<timestamp>.zip`, verify the
     * archive, and remove all but the newest [keep] backups.
     */
    fun backup(instanceName: String, world: WorldInfo, keep: Int = 7): Path {
        require(keep > 0) { "Нельзя хранить меньше одной резервной копии." }
        val destinationDir = backupsRoot.resolve(sanitize(instanceName))
        Files2.ensureDir(destinationDir)
        val stamp = Instant.ofEpochMilli(System.currentTimeMillis())
            .atZone(ZoneId.systemDefault()).format(TIMESTAMP_FORMAT)
        val archive = destinationDir.resolve("${sanitize(world.name)}-$stamp.zip")

        val part = Files2.partFile(archive)
        Files2.ensureParent(part)
        // The world directory itself is the archive root, so restore can name the world back
        // from the entries alone and two worlds never collide inside one zip.
        val worldRootName = zipRootName(world.dir)
        ZipOutputStream(Files.newOutputStream(part)).use { zip ->
            val root = world.dir.toAbsolutePath().normalize()
            Files.walk(root).use { stream ->
                stream.filter { Files.isRegularFile(it) }.forEach { file ->
                    val relative = root.relativize(file).toString().replace('\\', '/')
                    val entry = ZipEntry("$worldRootName/$relative")
                    entry.time = Files.getLastModifiedTime(file).toMillis()
                    zip.putNextEntry(entry)
                    Files.newInputStream(file).use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        Files2.atomicMove(part, archive)

        ZipFile(archive.toFile()).use { zip ->
            if (zip.size() == 0) {
                Files.deleteIfExists(archive)
                error("Архив ${archive.fileName} пуст.")
            }
        }
        pruneBackups(destinationDir, "${sanitize(world.name)}-", keep)
        return archive
    }

    /** All backups of [instanceName], newest first. */
    fun backups(instanceName: String): List<Path> {
        val dir = backupsRoot.resolve(sanitize(instanceName))
        if (!Files.isDirectory(dir)) return emptyList()
        return Files2.listDir(dir)
            .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".zip", ignoreCase = true) }
            .sortedWith(compareByDescending<Path> { Files.getLastModifiedTime(it).toMillis() }
                .thenByDescending { it.fileName.toString() })
    }

    /** Backups belonging only to [worldName] inside [instanceName], newest first. */
    fun backupsForWorld(instanceName: String, worldName: String): List<Path> {
        val prefix = "${sanitize(worldName)}-"
        return backups(instanceName).filter { it.fileName.toString().startsWith(prefix) }
    }

    /**
     * Extract a backup into `saves/`. Every entry path is validated before any file is written so
     * nothing can escape the target directory or create Windows reserved device names; extraction
     * streams atomically through `.part` siblings with zip-bomb bounds.
     */
    fun restore(archive: Path, instanceGameDir: Path, overwrite: Boolean): Path {
        val saves = instanceGameDir.resolve("saves").toAbsolutePath().normalize()
        Files2.ensureDir(saves)
        val validatedEntries = mutableListOf<Pair<ZipEntry, List<String>>>()
        var worldName: String? = null

        ZipFile(archive.toFile()).use { zip ->
            zip.entries().asSequence().forEach { entry ->
                if (entry.isDirectory) return@forEach
                if (validatedEntries.size >= MAX_RESTORE_ENTRIES) {
                    error("Архив содержит слишком много файлов (превышен лимит безопасности).")
                }
                val segments = try {
                    SafePaths.validateRelativePath(entry.name, allowTrailingSlash = false)
                } catch (_: SecurityException) {
                    error("Архив содержит небезопасный путь: ${entry.name}")
                }
                if (segments.size < 2) {
                    error("Архив содержит небезопасный путь: ${entry.name}")
                }
                val rootSegment = segments[0]
                if (worldName == null) {
                    worldName = rootSegment
                } else if (rootSegment != worldName) {
                    error("Архив содержит несколько корневых каталогов миров: ${entry.name}")
                }
                validatedEntries += entry to segments.drop(1)
            }

            if (validatedEntries.isEmpty() || worldName == null) {
                error("Архив $archive не содержит файлов мира.")
            }
            val safeWorldName = worldName!!
            val target = try {
                SafePaths.resolveLeafFile(saves, safeWorldName)
            } catch (_: SecurityException) {
                error("Архив пытается выйти за пределы каталога saves.")
            }

            if (Files.exists(target)) {
                if (!overwrite) error("Мир $safeWorldName уже существует. Включите перезапись.")
                val stamp = Instant.ofEpochMilli(System.currentTimeMillis())
                    .atZone(ZoneId.systemDefault()).format(TIMESTAMP_FORMAT)
                val renamed = target.resolveSibling("$safeWorldName.backup-$stamp")
                Files.move(target, renamed, StandardCopyOption.REPLACE_EXISTING)
            }
            Files2.ensureDir(target)

            val buffer = ByteArray(64 * 1024)
            var totalBytes = 0L
            for ((entry, relativeSegments) in validatedEntries) {
                val relativePath = relativeSegments.joinToString("/")
                val file = try {
                    SafePaths.resolveUnder(target, relativePath, allowTrailingSlash = false)
                } catch (_: SecurityException) {
                    error("Архив содержит небезопасный путь: ${entry.name}")
                }
                Files2.ensureParent(file)
                val part = Files2.partFile(file)
                try {
                    zip.getInputStream(entry).use { input ->
                        Files.newOutputStream(
                            part,
                            StandardOpenOption.CREATE,
                            StandardOpenOption.TRUNCATE_EXISTING,
                            StandardOpenOption.WRITE,
                        ).use { out ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                totalBytes += read
                                if (totalBytes > MAX_RESTORE_TOTAL_BYTES) {
                                    error("Размер распакованного мира превышает безопасный лимит.")
                                }
                                out.write(buffer, 0, read)
                            }
                        }
                    }
                    Files2.atomicMove(part, file)
                    runCatching {
                        Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(entry.time))
                    }
                } catch (t: Throwable) {
                    runCatching { Files.deleteIfExists(part) }
                    throw t
                }
            }
            return target
        }
    }

    private fun worldInfo(dir: Path): WorldInfo {
        val nameFile = dir.resolve("levelname.txt")
        val name = if (Files.isRegularFile(nameFile)) {
            runCatching { Files.readString(nameFile).trim().ifEmpty { dir.fileName.toString() } }
                .getOrDefault(dir.fileName.toString())
        } else {
            val hasData = Files.isDirectory(dir.resolve("Data")) || Files.isRegularFile(dir.resolve("level.dat"))
            if (hasData) dir.fileName.toString() else "Безымянный мир"
        }
        val levelDat = dir.resolve("level.dat")
        val modified = if (Files.isRegularFile(levelDat)) {
            Files.getLastModifiedTime(levelDat).toMillis()
        } else {
            Files.getLastModifiedTime(dir).toMillis()
        }
        return WorldInfo(
            dir = dir,
            name = name,
            lastModified = modified,
            sizeBytes = Files2.dirSize(dir),
            hasPlayerData = Files.isDirectory(dir.resolve("playerdata")) ||
                Files.isDirectory(dir.resolve("Data")) ||
                Files.isRegularFile(levelDat),
        )
    }

    private fun sanitize(value: String): String {
        val cleaned = value.map { ch -> if (ch.isLetterOrDigit() || ch == '-' || ch == '_') ch else '_' }
            .joinToString("")
            .ifEmpty { "unnamed" }
            .take(80)
        return if (SafePaths.isWindowsReservedName(cleaned)) "w_$cleaned" else cleaned
    }

    /** Directory name used as the zip root; must be a single safe path segment. */
    private fun zipRootName(dir: Path): String {
        val raw = dir.fileName?.toString().orEmpty()
        val safe = raw.filter { ch -> ch.isLetterOrDigit() || ch in "-_ ." && ch != '.' }
            .trim()
            .ifEmpty { "world" }
        return if (SafePaths.isWindowsReservedName(safe)) "world_$safe" else safe
    }

    private fun pruneBackups(dir: Path, worldPrefix: String, keep: Int) {
        val old = dirBackups(dir)
            .filter { it.fileName.toString().startsWith(worldPrefix) }
            .drop(keep)
        old.forEach { runCatching { Files.deleteIfExists(it) } }
    }

    private fun dirBackups(dir: Path): List<Path> =
        if (!Files.isDirectory(dir)) emptyList()
        else Files2.listDir(dir)
            .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".zip", ignoreCase = true) }
            .sortedWith(compareByDescending<Path> { Files.getLastModifiedTime(it).toMillis() }
                .thenByDescending { it.fileName.toString() })
}
