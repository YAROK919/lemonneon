package com.lumen.launcher.screenshots

import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Hashes
import com.lumen.launcher.util.Log
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

/** One discovered screenshot file inside an instance's `screenshots/` folder. */
data class ScreenshotEntry(
    val path: Path,
    val fileName: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
) {
    /** Stable cache key incorporating path, size, and timestamp so edits invalidate old thumbnails. */
    val cacheKey: String
        get() = "${path.toAbsolutePath().normalize()}|$sizeBytes|$lastModifiedMillis"
}

/**
 * Discovers instance screenshots and maintains an atomic disk cache of downscaled PNG thumbnails.
 *
 * Subsampling during decode keeps heap usage bounded even for 4K/8K screenshots.
 */
class ScreenshotService(
    private val cacheDir: Path = AppPaths.cache.resolve("screenshots-thumbs"),
) {
    private val log = Log.get("ScreenshotService")

    /** List supported screenshot images newest first, capped at [limit]. */
    fun listScreenshots(instanceGameDir: Path, limit: Int = 60): List<ScreenshotEntry> {
        val dir = instanceGameDir.resolve("screenshots")
        if (!Files.isDirectory(dir)) return emptyList()
        return runCatching {
            Files2.listDir(dir)
                .filter { path ->
                    if (!Files.isRegularFile(path)) return@filter false
                    val ext = path.fileName.toString().substringAfterLast('.', "").lowercase()
                    if (ext !in SUPPORTED_EXTENSIONS) return@filter false
                    val size = runCatching { Files.size(path) }.getOrDefault(0L)
                    size in 1L..MAX_FILE_BYTES
                }
                .map { path ->
                    ScreenshotEntry(
                        path = path,
                        fileName = path.fileName.toString(),
                        sizeBytes = runCatching { Files.size(path) }.getOrDefault(0L),
                        lastModifiedMillis = runCatching { Files.getLastModifiedTime(path).toMillis() }.getOrDefault(0L),
                    )
                }
                .sortedWith(
                    compareByDescending<ScreenshotEntry> { it.lastModifiedMillis }
                        .thenByDescending { it.fileName.lowercase() },
                )
                .take(limit.coerceAtLeast(1))
        }.onFailure { err ->
            log.warn("Failed listing screenshots in {}: {}", dir, err.message)
        }.getOrDefault(emptyList())
    }

    /** Load a cached PNG thumbnail or decode, downscale, and cache it atomically on disk. */
    fun loadOrCreateThumbnailPng(
        entry: ScreenshotEntry,
        maxWidth: Int = DEFAULT_THUMB_WIDTH,
        maxHeight: Int = DEFAULT_THUMB_HEIGHT,
    ): ByteArray? {
        val safeMaxW = maxWidth.coerceAtLeast(16)
        val safeMaxH = maxHeight.coerceAtLeast(16)
        val cacheFile = thumbnailCachePath(entry)
        if (Files2.isFile(cacheFile)) {
            val cached = runCatching { Files.readAllBytes(cacheFile) }.getOrNull()
            if (cached != null && cached.isNotEmpty()) return cached
        }

        val source = decodeSubsampled(entry.path, safeMaxW, safeMaxH) ?: return null
        val pngBytes = renderThumbnailPng(source, safeMaxW, safeMaxH) ?: return null

        runCatching {
            Files2.ensureDir(cacheDir)
            val part = Files2.partFile(cacheFile)
            Files.write(part, pngBytes)
            Files2.atomicMove(part, cacheFile)
        }.onFailure { err ->
            log.debug("Failed writing screenshot thumbnail cache {}: {}", cacheFile.fileName, err.message)
        }
        return pngBytes
    }

    /** Compute the deterministic disk cache path for [entry]. */
    fun thumbnailCachePath(entry: ScreenshotEntry): Path {
        val hash = Hashes.sha1(entry.cacheKey.toByteArray(StandardCharsets.UTF_8))
        return cacheDir.resolve("$hash.png")
    }

    /** Read full-resolution image for clipboard copy; returns null when unreadable. */
    fun readFullImage(entry: ScreenshotEntry): BufferedImage? =
        if (!Files2.isFile(entry.path)) null
        else runCatching { Files.newInputStream(entry.path).use { ImageIO.read(it) } }.getOrNull()

    private fun decodeSubsampled(path: Path, maxWidth: Int, maxHeight: Int): BufferedImage? =
        runCatching {
            Files.newInputStream(path).use { input ->
                ImageIO.createImageInputStream(input)?.use { stream ->
                    val readers = ImageIO.getImageReaders(stream)
                    if (!readers.hasNext()) return@runCatching null
                    val reader = readers.next()
                    try {
                        reader.input = stream
                        val rawW = reader.getWidth(0)
                        val rawH = reader.getHeight(0)
                        if (rawW <= 0 || rawH <= 0) return@runCatching null
                        val param = reader.defaultReadParam
                        val subX = (rawW / (maxWidth * 2)).coerceAtLeast(1)
                        val subY = (rawH / (maxHeight * 2)).coerceAtLeast(1)
                        val subsample = minOf(subX, subY)
                        if (subsample > 1) {
                            param.setSourceSubsampling(subsample, subsample, 0, 0)
                        }
                        reader.read(0, param)
                    } finally {
                        reader.dispose()
                    }
                }
            }
        }.onFailure { err ->
            log.debug("Failed decoding screenshot {}: {}", path.fileName, err.message)
        }.getOrNull()

    private fun renderThumbnailPng(source: BufferedImage, maxWidth: Int, maxHeight: Int): ByteArray? =
        runCatching {
            val scale = minOf(
                maxWidth.toDouble() / source.width.toDouble(),
                maxHeight.toDouble() / source.height.toDouble(),
                1.0,
            )
            val targetW = (source.width * scale).toInt().coerceAtLeast(1)
            val targetH = (source.height * scale).toInt().coerceAtLeast(1)
            val canvas = BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB)
            val graphics = canvas.createGraphics()
            try {
                graphics.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR,
                )
                graphics.drawImage(source, 0, 0, targetW, targetH, null)
            } finally {
                graphics.dispose()
            }
            ByteArrayOutputStream().use { out ->
                if (!ImageIO.write(canvas, "png", out)) return@runCatching null
                out.toByteArray()
            }
        }.getOrNull()

    companion object {
        const val DEFAULT_THUMB_WIDTH = 320
        const val DEFAULT_THUMB_HEIGHT = 180
        private const val MAX_FILE_BYTES = 32L * 1024L * 1024L
        private val SUPPORTED_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "bmp")
    }
}
