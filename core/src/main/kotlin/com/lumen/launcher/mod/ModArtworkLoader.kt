package com.lumen.launcher.mod

import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Hashes
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/**
 * Disk-backed cache for catalogue artwork (mods, shaders and resource packs).
 *
 * Every project, from either source, gets one stable cache key: its project id plus the SHA-1 of
 * the exact source URL. A changed icon URL therefore fetches fresh bytes instead of serving the
 * old artwork under a recycled id — the classic "stale thumbnail" bug after a project updates its
 * icon. Files land under `%APPDATA%\Lumen\cache\mod-icons`, never near the install directory, and
 * are written atomically so a crash mid-download cannot leave a truncated image that would be
 * served forever.
 *
 * A failed fetch (404, timeout, undecodable image) is recorded for one hour. Artwork hosts are
 * notoriously flaky and a scrolling grid can re-composing a card dozens of times per second; a
 * negative cache is the only way to avoid a retry storm while still recovering on its own.
 */
object ModArtworkLoader {

    /** Where cached artwork lives. Overridable in tests. */
    var directory: Path = AppPaths.cache.resolve("mod-icons")

    private const val NEGATIVE_CACHE_MS = 60 * 60 * 1000L
    private val failures = ConcurrentHashMap<String, Long>()

    /**
     * Key of a cached icon: `<safe-project-id>-<sha1(url)>`.
     *
     * The id gives a readable filename in the cache folder; the digest binds the *exact* URL, so
     * two different hosts/ports/gallery entries for the same project can never collide. Every
     * character outside `[A-Za-z0-9._-]` is replaced, which keeps the key safe on Windows and
     * preserves the SHA-1 as the unique part.
     */
    fun cacheKey(projectId: String?, url: String): String {
        val safeId = (projectId?.takeIf { it.isNotBlank() } ?: "unknown")
            .map { if (it.isLetterOrDigit() || it == '.' || it == '_' || it == '-') it else '_' }
            .joinToString("")
            .take(80)
            .ifEmpty { "unknown" }
        val digest = Hashes.sha1(url.toByteArray(StandardCharsets.UTF_8)).take(12)
        return "$safeId-$digest"
    }

    /** Absolute path for a cached icon, even if it has not been written yet. */
    fun pathFor(projectId: String?, url: String): Path = directory.resolve("${cacheKey(projectId, url)}.png")

    /** True when this URL failed recently enough that another fetch must not be attempted. */
    fun isNegativeCached(projectId: String?, url: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val key = cacheKey(projectId, url)
        val until = failures[key] ?: return false
        if (nowMs < until) return true
        failures.remove(key, until)
        return false
    }

    /** Record a failed fetch for one hour. */
    fun recordFailure(projectId: String?, url: String, nowMs: Long = System.currentTimeMillis()) {
        failures[cacheKey(projectId, url)] = nowMs + NEGATIVE_CACHE_MS
    }

    /** Clear failure markers; used by the "reload artwork" action and by tests. */
    fun clearFailures() = failures.clear()

    /**
     * Read cached bytes if they are still present.
     *
     * A file that disappears between the existence check and the read is treated as a miss — the
     * cache is best-effort and must never throw into composition.
     */
    fun read(projectId: String?, url: String): ByteArray? = runCatching {
        val path = pathFor(projectId, url)
        if (Files.isRegularFile(path)) Files.readAllBytes(path) else null
    }.getOrNull()

    /**
     * Store decoded PNG bytes atomically. The temporary file is created in the *same* directory so
     * the rename cannot cross a volume boundary; a partially written file is never visible under
     * the final name.
     */
    fun write(projectId: String?, url: String, pngBytes: ByteArray) {
        runCatching {
            Files2.ensureDir(directory)
            val target = pathFor(projectId, url)
            val temp = Files.createTempFile(directory, "icon-", ".part")
            try {
                Files.write(temp, pngBytes)
                Files2.atomicMove(temp, target)
            } finally {
                runCatching { Files.deleteIfExists(temp) }
            }
        }
    }
}
