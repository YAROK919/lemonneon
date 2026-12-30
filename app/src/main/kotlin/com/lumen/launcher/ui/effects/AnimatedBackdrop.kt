package com.lumen.launcher.ui.effects

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean

/** Minimum delay between animated GIF frames to avoid zero-delay CPU spin loops. */
internal const val MIN_GIF_FRAME_DURATION_MS = 20L

/** Maximum total decoded RGBA memory kept in RAM for pre-decoded animations (96 MiB). */
private const val MAX_PREDECODE_BYTES = 96L * 1024L * 1024L

/** Maximum frame count pre-decoded eagerly; longer animations switch to streaming decode. */
private const val MAX_PREDECODE_FRAMES = 300

/** Hard ceiling for custom wallpaper/GIF files read into memory (50 MiB). */
internal const val MAX_BACKDROP_FILE_BYTES = 50L * 1024L * 1024L

/** Clamp a raw GIF/WebP frame duration (ms) to a safe minimum of [MIN_GIF_FRAME_DURATION_MS]. */
internal fun normalizeGifFrameDurationMs(rawDurationMs: Int): Long =
    rawDurationMs.toLong().coerceAtLeast(MIN_GIF_FRAME_DURATION_MS)

/** One decoded animation frame paired with its display delay in milliseconds. */
internal data class BackdropFrame(
    val image: ImageBitmap,
    val durationMs: Long,
)

/**
 * Decoded backdrop media ready for Compose Canvas rendering.
 *
 * Callers must invoke [close] (typically via `DisposableEffect`) when the backdrop switches or
 * leaves composition so native Skia bitmaps and codec handles are released promptly.
 */
internal sealed interface BackdropMedia : AutoCloseable {
    val firstFrame: ImageBitmap
    val frameCount: Int
    val isAnimated: Boolean

    /** Static single-frame image (PNG, JPEG, WebP, BMP, or 1-frame GIF). */
    class Static(
        override val firstFrame: ImageBitmap,
        private val ownedBitmap: Bitmap? = null,
    ) : BackdropMedia {
        private val closed = AtomicBoolean(false)
        override val frameCount: Int = 1
        override val isAnimated: Boolean = false

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                runCatching { ownedBitmap?.close() }
            }
        }
    }

    /**
     * Multi-frame animation where every frame has been pre-composited in RAM so playback incurs
     * zero per-frame decoding cost.
     */
    class PredecodedAnimated(
        private val frames: List<BackdropFrame>,
        private val ownedBitmaps: List<Bitmap>,
    ) : BackdropMedia {
        private val closed = AtomicBoolean(false)
        override val firstFrame: ImageBitmap = frames.first().image
        override val frameCount: Int = frames.size
        override val isAnimated: Boolean = frames.size > 1

        fun frameAt(index: Int): BackdropFrame = frames[index.mod(frames.size)]

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                ownedBitmaps.forEach { bitmap -> runCatching { bitmap.close() } }
            }
        }
    }

    /**
     * Memory-bounded streaming animation for very large or long GIFs/WebPs that exceed the
     * pre-decode RAM budget. Keeps the Skia [Codec] open and decodes frames on demand on IO.
     */
    class StreamingAnimated(
        private val codec: Codec,
        private val data: Data,
        private val imageInfo: ImageInfo,
        private val durationsMs: LongArray,
        private val requiredFrames: IntArray,
        firstBitmap: Bitmap,
        firstDisplayBitmap: Bitmap,
    ) : BackdropMedia {
        private val lock = Any()
        private val closed = AtomicBoolean(false)
        private var lastFrameIndex: Int = 0
        private var lastWorkBitmap: Bitmap? = firstBitmap
        private var activeDisplayBitmap: Bitmap? = firstDisplayBitmap
        private val firstImmutableBitmap: Bitmap = firstDisplayBitmap

        override val firstFrame: ImageBitmap = firstDisplayBitmap.asComposeImageBitmap()
        override val frameCount: Int = durationsMs.size
        override val isAnimated: Boolean = durationsMs.size > 1

        fun durationAt(index: Int): Long = durationsMs[index.mod(durationsMs.size)]

        suspend fun decodeFrame(index: Int): BackdropFrame? = withContext(Dispatchers.IO) {
            val safeIndex = index.mod(frameCount)
            synchronized(lock) {
                if (closed.get()) return@synchronized null
                if (safeIndex == 0 && activeDisplayBitmap === firstImmutableBitmap) {
                    return@synchronized BackdropFrame(firstFrame, durationsMs[0])
                }
                val req = requiredFrames[safeIndex]
                val nextWork = if (req >= 0 && req == lastFrameIndex && lastWorkBitmap != null) {
                    copyBitmapPixels(lastWorkBitmap!!, imageInfo)
                } else {
                    Bitmap().apply {
                        allocPixels(imageInfo)
                        erase(0)
                    }
                }
                val prior = if (req >= 0 && req == lastFrameIndex && lastWorkBitmap != null) req else -1
                val decoded = runCatching {
                    codec.readPixels(nextWork, safeIndex, prior)
                    copyBitmapPixels(nextWork, imageInfo).apply { setImmutable() }
                }.getOrElse {
                    runCatching { nextWork.close() }
                    return@synchronized null
                }

                // Release superseded work and display bitmaps while keeping frame 0 pinned for pause/reducedMotion.
                val oldWork = lastWorkBitmap
                lastWorkBitmap = nextWork
                lastFrameIndex = safeIndex
                if (oldWork != null && oldWork !== nextWork) {
                    runCatching { oldWork.close() }
                }

                val oldDisplay = activeDisplayBitmap
                activeDisplayBitmap = decoded
                if (oldDisplay != null && oldDisplay !== firstImmutableBitmap && oldDisplay !== decoded) {
                    runCatching { oldDisplay.close() }
                }

                BackdropFrame(decoded.asComposeImageBitmap(), durationsMs[safeIndex])
            }
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            synchronized(lock) {
                val active = activeDisplayBitmap
                activeDisplayBitmap = null
                if (active != null && active !== firstImmutableBitmap) {
                    runCatching { active.close() }
                }
                runCatching { firstImmutableBitmap.close() }
                runCatching { lastWorkBitmap?.close() }
                lastWorkBitmap = null
                runCatching { codec.close() }
                runCatching { data.close() }
            }
        }
    }
}

/** Result of decoding a custom wallpaper path from disk. */
internal sealed interface BackdropLoadResult {
    data object Empty : BackdropLoadResult
    data class Loaded(val media: BackdropMedia) : BackdropLoadResult
    data class Failed(val path: String) : BackdropLoadResult
}

/**
 * Validate that [path] exists and decodes cleanly through Skia before copying it into the theme
 * backgrounds store.
 */
internal fun validateBackdropImageFile(path: Path): Boolean {
    if (!Files.isRegularFile(path)) return false
    val size = runCatching { Files.size(path) }.getOrDefault(-1L)
    if (size !in 1L..MAX_BACKDROP_FILE_BYTES) return false
    val bytes = runCatching { Files.readAllBytes(path) }.getOrNull() ?: return false
    return validateBackdropImageBytes(bytes)
}

internal fun validateBackdropImageBytes(bytes: ByteArray): Boolean {
    if (bytes.isEmpty()) return false
    return runCatching {
        val data = Data.makeFromBytes(bytes)
        try {
            val codec = runCatching { Codec.makeFromData(data) }.getOrNull()
            if (codec != null) {
                try {
                    if (codec.width <= 0 || codec.height <= 0) return false
                    val info = ImageInfo.makeN32Premul(codec.width, codec.height)
                    val probe = Bitmap()
                    try {
                        probe.allocPixels(info)
                        probe.erase(0)
                        codec.readPixels(probe, 0, -1)
                        true
                    } finally {
                        probe.close()
                    }
                } finally {
                    codec.close()
                }
            } else {
                val image = Image.makeFromEncoded(bytes)
                try {
                    image.width > 0 && image.height > 0
                } finally {
                    image.close()
                }
            }
        } finally {
            data.close()
        }
    }.getOrDefault(false)
}

/**
 * Load and decode a static image or animated GIF/WebP from [path] off the UI thread.
 */
internal suspend fun loadBackdropMedia(path: String?): BackdropLoadResult {
    if (path.isNullOrBlank()) return BackdropLoadResult.Empty
    return withContext(Dispatchers.IO) {
        val file = runCatching { Path.of(path) }.getOrNull() ?: return@withContext BackdropLoadResult.Failed(path)
        if (!Files.isRegularFile(file)) return@withContext BackdropLoadResult.Failed(path)
        val size = runCatching { Files.size(file) }.getOrDefault(-1L)
        if (size !in 1L..MAX_BACKDROP_FILE_BYTES) return@withContext BackdropLoadResult.Failed(path)
        val bytes = runCatching { Files.readAllBytes(file) }.getOrNull()
            ?: return@withContext BackdropLoadResult.Failed(path)
        val media = decodeBackdropMediaBytes(bytes)
        if (!isActive) {
            media?.close()
            throw CancellationException("Backdrop image load cancelled")
        }
        if (media != null) BackdropLoadResult.Loaded(media) else BackdropLoadResult.Failed(path)
    }
}

/**
 * Pure byte-array decoder shared by production loading and unit tests.
 */
internal fun decodeBackdropMediaBytes(bytes: ByteArray): BackdropMedia? {
    if (bytes.isEmpty()) return null
    val data = runCatching { Data.makeFromBytes(bytes) }.getOrNull() ?: return null
    val codec = runCatching { Codec.makeFromData(data) }.getOrNull()
    if (codec == null) {
        data.close()
        return runCatching {
            val image = Image.makeFromEncoded(bytes)
            try {
                if (image.width <= 0 || image.height <= 0) return null
                BackdropMedia.Static(image.toComposeImageBitmap())
            } finally {
                image.close()
            }
        }.getOrNull()
    }

    var keepCodecAndDataOpen = false
    try {
        val width = codec.width
        val height = codec.height
        if (width <= 0 || height <= 0) return null

        val imageInfo = ImageInfo.makeN32Premul(width, height)
        val frameCount = codec.frameCount.coerceAtLeast(1)

        if (frameCount == 1) {
            val bitmap = Bitmap()
            try {
                bitmap.allocPixels(imageInfo)
                bitmap.erase(0)
                codec.readPixels(bitmap, 0, -1)
                bitmap.setImmutable()
                return BackdropMedia.Static(bitmap.asComposeImageBitmap(), ownedBitmap = bitmap)
            } catch (_: Throwable) {
                runCatching { bitmap.close() }
                return null
            }
        }

        val framesInfo = runCatching { codec.framesInfo }.getOrNull()
        val durations = LongArray(frameCount) { idx ->
            val raw = framesInfo?.getOrNull(idx)?.duration
                ?: runCatching { codec.getFrameInfo(idx).duration }.getOrDefault(100)
            normalizeGifFrameDurationMs(raw)
        }
        val requiredFrames = IntArray(frameCount) { idx ->
            framesInfo?.getOrNull(idx)?.requiredFrame
                ?: runCatching { codec.getFrameInfo(idx).requiredFrame }.getOrDefault(-1)
        }

        val bytesPerFrame = width.toLong() * height.toLong() * 4L
        val totalEstimatedBytes = bytesPerFrame * frameCount.toLong()

        if (frameCount <= MAX_PREDECODE_FRAMES && totalEstimatedBytes in 1L..MAX_PREDECODE_BYTES) {
            val bitmaps = ArrayList<Bitmap>(frameCount)
            try {
                for (i in 0 until frameCount) {
                    val req = requiredFrames[i]
                    val target = if (req in 0 until i) {
                        copyBitmapPixels(bitmaps[req], imageInfo)
                    } else {
                        Bitmap().apply {
                            allocPixels(imageInfo)
                            erase(0)
                        }
                    }
                    val prior = if (req in 0 until i) req else -1
                    codec.readPixels(target, i, prior)
                    bitmaps.add(target)
                }
                val frames = bitmaps.mapIndexed { idx, bmp ->
                    bmp.setImmutable()
                    BackdropFrame(bmp.asComposeImageBitmap(), durations[idx])
                }
                return BackdropMedia.PredecodedAnimated(frames, bitmaps)
            } catch (_: Throwable) {
                bitmaps.forEach { bmp -> runCatching { bmp.close() } }
                return null
            }
        }

        // Streaming path for oversized animations: decode frame 0 eagerly and stream the rest on demand.
        val firstWork = Bitmap()
        var firstDisplay: Bitmap? = null
        try {
            firstWork.allocPixels(imageInfo)
            firstWork.erase(0)
            codec.readPixels(firstWork, 0, -1)
            firstDisplay = copyBitmapPixels(firstWork, imageInfo).apply { setImmutable() }
            keepCodecAndDataOpen = true
            return BackdropMedia.StreamingAnimated(
                codec = codec,
                data = data,
                imageInfo = imageInfo,
                durationsMs = durations,
                requiredFrames = requiredFrames,
                firstBitmap = firstWork,
                firstDisplayBitmap = firstDisplay,
            )
        } catch (_: Throwable) {
            runCatching { firstDisplay?.close() }
            runCatching { firstWork.close() }
            return null
        }
    } finally {
        if (!keepCodecAndDataOpen) {
            runCatching { codec.close() }
            runCatching { data.close() }
        }
    }
}

/**
 * Deep-copy Skia bitmap pixels into a fresh independent [Bitmap].
 *
 * `Bitmap.makeClone()` shares the underlying native `SkPixelRef`, which would cause delta GIF
 * frames to overwrite earlier frames in place. Copying the raw pixel buffer guarantees each frame
 * owns isolated memory.
 */
private fun copyBitmapPixels(source: Bitmap, info: ImageInfo): Bitmap {
    val rowBytes = info.minRowBytes
    val pixels = source.readPixels(info, rowBytes, 0, 0)
        ?: error("Could not read pixels from Skia bitmap")
    return Bitmap().apply {
        val installed = installPixels(info, pixels, rowBytes)
        if (!installed) {
            close()
            error("Could not install copied pixels into Skia bitmap")
        }
    }
}
