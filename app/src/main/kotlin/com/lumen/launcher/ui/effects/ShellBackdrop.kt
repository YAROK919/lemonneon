package com.lumen.launcher.ui.effects

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lumen.launcher.ui.theme.BackgroundMode
import com.lumen.launcher.ui.theme.BackgroundScale
import com.lumen.launcher.ui.theme.LocalLumenTheme
import com.lumen.launcher.ui.theme.ThemeConfig
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The window backdrop, one layer below every screen.
 *
 * Supports the default animated Christmas tree winter scene, the launcher's classic vertical
 * gradient, solid or two-color backgrounds, and custom static images or animated GIFs with live
 * blur, dim, and fill/fit scaling.
 */
@Composable
fun ShellBackdrop(
    config: ThemeConfig,
    modifier: Modifier = Modifier,
    paused: Boolean = false,
    onImageLoadFailed: (String) -> Unit = {},
) {
    val palette = LocalLumenTheme.current.palette
    val wantImage = config.background == BackgroundMode.IMAGE && !config.imagePath.isNullOrBlank()
    val imageKey = if (wantImage) config.imagePath else null

    var loadResult by remember(imageKey) { mutableStateOf<BackdropLoadResult?>(null) }

    LaunchedEffect(imageKey) {
        loadResult = if (imageKey == null) {
            BackdropLoadResult.Empty
        } else {
            loadBackdropMedia(imageKey)
        }
    }

    val loadedMedia = (loadResult as? BackdropLoadResult.Loaded)?.media

    // Release native Skia bitmaps and codec handles whenever the background file changes,
    // the user switches away from IMAGE mode, or the shell leaves composition.
    DisposableEffect(loadedMedia) {
        onDispose {
            loadedMedia?.close()
        }
    }

    // Surface a clear warning banner once when a configured wallpaper file was deleted or corrupted.
    LaunchedEffect(loadResult) {
        val failed = loadResult as? BackdropLoadResult.Failed ?: return@LaunchedEffect
        onImageLoadFailed(failed.path)
    }

    when (config.background) {
        BackgroundMode.CHRISTMAS_TREE -> {
            ChristmasTreeBackdrop(modifier = modifier, paused = paused)
        }

        BackgroundMode.GRADIENT -> {
            Canvas(modifier.fillMaxSize()) {
                drawRect(
                    Brush.verticalGradient(
                        0f to palette.bg2,
                        0.4f to palette.bg,
                        1f to palette.bg,
                    ),
                )
            }
        }

        BackgroundMode.SOLID -> {
            Canvas(modifier.fillMaxSize()) {
                drawRect(Color(config.color1Argb))
            }
        }

        BackgroundMode.TWO_COLOR -> {
            Canvas(modifier.fillMaxSize()) {
                drawRect(
                    Brush.verticalGradient(
                        0f to Color(config.color1Argb),
                        1f to Color(config.color2Argb),
                    ),
                )
            }
        }

        BackgroundMode.IMAGE -> {
            if (loadedMedia == null) {
                // Missing, cleared, or corrupt custom wallpaper gracefully falls back to the
                // default winter backdrop instead of leaving a black hole.
                ChristmasTreeBackdrop(modifier = modifier, paused = paused)
            } else {
                ImageBackdropLayer(
                    media = loadedMedia,
                    config = config,
                    paused = paused,
                    modifier = modifier,
                )
            }
        }
    }
}

@Composable
private fun ImageBackdropLayer(
    media: BackdropMedia,
    config: ThemeConfig,
    paused: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalLumenTheme.current.palette
    val animationPaused = paused || MotionPreferences.reduceMotion
    var activeFrame by remember(media) { mutableStateOf(media.firstFrame) }

    LaunchedEffect(media, animationPaused) {
        if (!media.isAnimated || animationPaused) {
            activeFrame = media.firstFrame
            return@LaunchedEffect
        }
        var frameIndex = 0
        when (media) {
            is BackdropMedia.PredecodedAnimated -> {
                while (true) {
                    val frame = media.frameAt(frameIndex)
                    activeFrame = frame.image
                    delay(frame.durationMs)
                    frameIndex = (frameIndex + 1) % media.frameCount
                }
            }

            is BackdropMedia.StreamingAnimated -> {
                while (true) {
                    val frame = media.decodeFrame(frameIndex)
                    if (frame != null) {
                        activeFrame = frame.image
                        delay(frame.durationMs)
                    } else {
                        delay(media.durationAt(frameIndex))
                    }
                    frameIndex = (frameIndex + 1) % media.frameCount
                }
            }

            is BackdropMedia.Static -> {
                activeFrame = media.firstFrame
            }
        }
    }

    val blurModifier = if (config.imageBlur > 0.5f) {
        Modifier.blur(config.imageBlur.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }

    Box(modifier.fillMaxSize().clipToBounds()) {
        // Underlay fills letterbox margins cleanly in FIT mode and prevents edge transparency under blur.
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                Brush.verticalGradient(
                    0f to palette.bg2,
                    1f to palette.bg,
                ),
            )
        }

        // Apply blur strictly to the image layer so dim and bottom gradient stay crisp.
        Canvas(Modifier.fillMaxSize().then(blurModifier)) {
            when (config.imageScale) {
                BackgroundScale.FILL -> drawImageFill(activeFrame, config.imagePosition, config.imageBlur > 0.5f)
                BackgroundScale.FIT -> drawImageFit(activeFrame, config.imagePosition)
            }
        }

        // Dim scrim + bottom theme blend so panels and text remain effortlessly legible.
        Canvas(Modifier.fillMaxSize()) {
            if (config.imageDarken > 0.001f) {
                drawRect(Color.Black.copy(alpha = config.imageDarken))
            }
            drawRect(
                Brush.verticalGradient(
                    0.55f to Color.Transparent,
                    1f to palette.bg.copy(alpha = 0.72f),
                ),
            )
        }
    }
}

/** Draw [image] with `ContentScale.Crop` (Fill) semantics around a vertical focal point. */
private fun DrawScope.drawImageFill(
    image: ImageBitmap,
    position: Float,
    blurred: Boolean,
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f || image.width <= 0 || image.height <= 0) return

    val iw = image.width.toFloat()
    val ih = image.height.toFloat()
    val scale = max(w / iw, h / ih)
    val srcW = (w / scale).roundToInt().coerceIn(1, image.width)
    val srcH = (h / scale).roundToInt().coerceIn(1, image.height)
    val srcX = ((image.width - srcW) / 2f).roundToInt().coerceIn(0, image.width - srcW)
    val srcY = ((image.height - srcH) * position.coerceIn(0f, 1f)).roundToInt()
        .coerceIn(0, image.height - srcH)

    // Overscan when blurred so the blur kernel never samples transparent outside pixels at window edges.
    val pad = if (blurred) 36 else 0
    drawImage(
        image = image,
        srcOffset = IntOffset(srcX, srcY),
        srcSize = IntSize(srcW, srcH),
        dstOffset = IntOffset(-pad, -pad),
        dstSize = IntSize(w.roundToInt() + pad * 2, h.roundToInt() + pad * 2),
        filterQuality = FilterQuality.Medium,
    )
}

/** Draw the full [image] inside the viewport (`ContentScale.Fit`) without cropping edges. */
private fun DrawScope.drawImageFit(
    image: ImageBitmap,
    position: Float,
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f || image.width <= 0 || image.height <= 0) return

    val iw = image.width.toFloat()
    val ih = image.height.toFloat()
    val scale = min(w / iw, h / ih)
    val dstW = (iw * scale).roundToInt().coerceAtLeast(1)
    val dstH = (ih * scale).roundToInt().coerceAtLeast(1)
    val dstX = ((w - dstW) / 2f).roundToInt()
    val dstY = ((h - dstH) * position.coerceIn(0f, 1f)).roundToInt()

    drawImage(
        image = image,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(image.width, image.height),
        dstOffset = IntOffset(dstX, dstY),
        dstSize = IntSize(dstW, dstH),
        filterQuality = FilterQuality.Medium,
    )
}
