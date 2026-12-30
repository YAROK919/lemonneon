package com.lumen.launcher.util

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Filesystem helpers shared by every subsystem.
 *
 * The important one is [atomicMove]: nothing in the launcher may be observed half-written,
 * so every download lands in a `.part` file and is renamed on completion. A failed download
 * leaves the `.part` behind and the real file untouched.
 */
object Files2 {

    fun ensureDir(path: Path): Path {
        if (!Files.isDirectory(path)) Files.createDirectories(path)
        return path
    }

    fun ensureParent(file: Path): Path {
        file.parent?.let(::ensureDir)
        return file
    }

    /** Create an empty file and its parents. No-op if it exists. */
    fun ensureFile(file: Path): Path {
        ensureParent(file)
        if (!Files.exists(file)) Files.createFile(file)
        return file
    }

    /** `file`, `file.part` while downloading. Never overwrites an existing `.part`. */
    fun partFile(target: Path): Path = Paths2.sibling(target, "${target.fileName}.part")

    /**
     * Atomically move `source` onto `target`, replacing any stale file.
     * On the same volume this is a metadata-only rename.
     */
    fun atomicMove(source: Path, target: Path) {
        ensureParent(target)
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /**
     * Atomically move `source` onto `target` without replacing an existing destination file.
     * Throws [java.nio.file.FileAlreadyExistsException] on concurrent name conflicts.
     */
    fun atomicMoveNoReplace(source: Path, target: Path) {
        ensureParent(target)
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(source, target)
        }
    }

    /** Hash a file as lowercase hex SHA-1 — the format Minecraft manifests use. */
    fun sha1(file: Path): String = Hashes.sha1(file)

    fun exists(path: Path): Boolean = Files.exists(path)

    fun isFile(path: Path): Boolean = Files.isRegularFile(path)

    fun isDir(path: Path): Boolean = Files.isDirectory(path)

    fun deleteOnExit(path: Path) {
        try {
            if (Files.exists(path)) deleteRecursively(path)
        } catch (_: Exception) {
            System.err.println("cleanup failed for $path")
        }
    }

    fun deleteRecursively(path: Path) {
        if (!Files.exists(path)) return
        Files.walk(path).use { stream ->
            stream.sorted(java.util.Comparator.reverseOrder()).forEach { p ->
                try { Files.deleteIfExists(p as Path) } catch (_: Exception) {}
            }
        }
    }

    fun listDir(path: Path): List<Path> {
        if (!Files.isDirectory(path)) return emptyList()
        return Files.list(path).use { stream -> stream.toList() }
    }

    fun dirSize(path: Path): Long {
        if (!Files.exists(path)) return 0L
        return try {
            Files.walk(path).use { s ->
                s.filter { Files.isRegularFile(it) }.mapToLong { Files.size(it) }.sum()
            }
        } catch (_: Exception) { 0L }
    }

    /** Free space on the volume holding [path], or 0 when it cannot be determined. */
    fun freeSpace(path: Path): Long = runCatching { path.toFile().usableSpace }.getOrDefault(0L)
}