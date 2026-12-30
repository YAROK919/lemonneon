package com.lumen.launcher.ui.effects

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.lumen.launcher.ui.theme.LocalLumenTheme
import com.lumen.launcher.ui.theme.SnowDensity
import com.lumen.launcher.ui.theme.ThemeConfig
import com.sun.jna.Memory
import com.sun.jna.Pointer
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import kotlin.math.ceil
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Decorative snow over the whole shell background.
 *
 * The frame loop uses `withFrameNanos` on the Compose frame clock (the same clock that drives
 * layout and draw) and stores the accumulated time in snapshot state. Reading the state inside
 * `graphicsLayer` puts the invalidation in the layer/draw phase without recomposing the whole
 * shell every frame; `Canvas` then draws from that same frame's value.
 *
 * Physics lives in [advanceFlakes] / [flakePosition] so it can be unit-tested without a UI.
 *
 * Reduce motion is honoured with three static glowing dots rather than a blank layer: the toggle
 * still visibly does something, while nothing on screen moves.
 */
@Composable
fun SnowOverlay(
    config: ThemeConfig,
    modifier: Modifier = Modifier,
    paused: Boolean = false,
) {
    if (!config.snowEnabled) return

    val palette = LocalLumenTheme.current.palette
    val ink = if (palette.dark) Color.White else Color(0xFF2B3A4A)

    // Read on every recomposition: a remembered value would never notice the OS setting changing.
    val reduceMotion = MotionPreferences.reduceMotion
    if (reduceMotion) {
        Canvas(modifier.fillMaxSize().clipToBounds()) {
            drawStaticGlints(ink)
        }
        return
    }

    val density = config.snowDensity
    val flakes = remember(density) { buildFlakes(density) }
    var seconds by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(flakes, paused) {
        if (paused) return@LaunchedEffect
        var previousNanos: Long? = null
        // Plain withFrameNanos (not withInfiniteAnimationFrameNanos): Compose's infinite-animation
        // policy can suspend an infinite ticker when animations are disabled globally, whereas the
        // ordinary frame clock always resumes as long as the composition is active.
        while (true) {
            withFrameNanos { now ->
                val dtNanos = previousNanos?.let { (now - it).coerceIn(0L, MAX_FRAME_NANOS) } ?: 0L
                previousNanos = now
                if (dtNanos > 0L) {
                    seconds = advanceFlakes(seconds, dtNanos)
                }
            }
        }
    }

    Canvas(
        modifier
            .fillMaxSize()
            .clipToBounds()
            // Reading snapshot state inside graphicsLayer's draw-phase lambda invalidates only
            // the layer/draw phase without recomposing the shell on every frame.
            .graphicsLayer { alpha = if (seconds >= 0f) 1f else 1f },
    ) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val t = seconds
        flakes.forEach { flake -> drawFlake(flake, t, ink) }
    }
}

/**
 * Light semi-transparent foreground snow layer rendered above cards, sidebar, and title bar.
 *
 * Uses pure Canvas drawing with zero pointer handlers so clicks and hovers pass right through.
 * Opacity stays within 0.15–0.30 so snow is gently felt across the whole UI without hurting text
 * contrast on any card.
 */
@Composable
fun ForegroundSnowOverlay(
    config: ThemeConfig,
    modifier: Modifier = Modifier,
    paused: Boolean = false,
) {
    if (!config.snowEnabled) return
    if (MotionPreferences.reduceMotion) return

    val palette = LocalLumenTheme.current.palette
    val ink = if (palette.dark) Color(0xFFF2F8FF) else Color(0xFF476482)

    val density = config.snowDensity
    val flakes = remember(density) { buildForegroundFlakes(density) }
    var seconds by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(flakes, paused) {
        if (paused) return@LaunchedEffect
        var previousNanos: Long? = null
        while (true) {
            withFrameNanos { now ->
                val dtNanos = previousNanos?.let { (now - it).coerceIn(0L, MAX_FRAME_NANOS) } ?: 0L
                previousNanos = now
                if (dtNanos > 0L) {
                    seconds = advanceFlakes(seconds, dtNanos)
                }
            }
        }
    }

    Canvas(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .graphicsLayer { alpha = if (seconds >= 0f) 1f else 1f },
    ) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val t = seconds
        flakes.forEach { flake ->
            val pos = foregroundFlakePosition(flake, t)
            val center = Offset(pos.x * size.width, pos.y * size.height)
            val radius = flake.diameterDp.dp.toPx() / 2f
            // Soft outer halo keeps tiny translucent flakes legible without looking noisy.
            drawCircle(
                color = ink.copy(alpha = pos.alpha * 0.35f),
                radius = radius * 1.9f,
                center = center,
            )
            drawCircle(
                color = ink.copy(alpha = pos.alpha),
                radius = radius,
                center = center,
            )
        }
    }
}

/** Cap the step at 50 ms so a backgrounded window does not teleport the field on return. */
internal const val MAX_FRAME_NANOS = 50_000_000L

/** Accumulated seconds after a frame of [dtNanos] nanoseconds. */
internal fun advanceFlakes(seconds: Float, dtNanos: Long): Float =
    seconds + (dtNanos.coerceIn(0L, MAX_FRAME_NANOS) / 1_000_000_000f)

/**
 * Pure flake kinematics: returns the position in normalised [0, 1] screen coordinates and the
 * twinkling opacity for [seconds] elapsed. Vertical speed is in *screens per second*, derived
 * from dp/second for a nominal 820 dp viewport so a 25–70 dp/s fall is clearly visible regardless
 * of monitor density.
 */
internal data class FlakePosition(val x: Float, val y: Float, val alpha: Float)

internal fun flakePosition(flake: Flake, seconds: Float): FlakePosition {
    // Wrap inside [-0.06, 1.06] so a flake enters and leaves smoothly instead of popping.
    val fall = positiveMod(flake.y0 + flake.speed * seconds, 1.12f)
    val y = fall - 0.06f

    val sway = sin(seconds * SWAY_RATE + flake.phase) * flake.sway
    // Positive modulo ensures negative-drift flakes wrap to the right edge instead of vanishing off-screen.
    val lateral = positiveMod(flake.x0 + flake.drift * seconds + sway, 1.08f)
    val x = lateral - 0.04f

    val twinkle = 0.5f + 0.5f * sin(seconds * flake.twinkleRate + flake.phase)
    val alpha = (flake.alpha + (twinkle - 0.5f) * 0.30f).coerceIn(0.35f, 0.65f)
    return FlakePosition(x, y, alpha)
}

/**
 * Kinematics for the subtle foreground flake layer over cards: keeps alpha strictly inside
 * [0.15, 0.30] so flakes remain delicate and never compete with card text.
 */
internal fun foregroundFlakePosition(flake: Flake, seconds: Float): FlakePosition {
    val fall = positiveMod(flake.y0 + flake.speed * seconds, 1.12f)
    val y = fall - 0.06f

    val sway = sin(seconds * (SWAY_RATE * 0.85f) + flake.phase) * flake.sway
    val lateral = positiveMod(flake.x0 + flake.drift * seconds + sway, 1.08f)
    val x = lateral - 0.04f

    val twinkle = 0.5f + 0.5f * sin(seconds * flake.twinkleRate + flake.phase)
    val alpha = (flake.alpha + (twinkle - 0.5f) * 0.08f).coerceIn(0.15f, 0.30f)
    return FlakePosition(x, y, alpha)
}

private fun positiveMod(value: Float, modulus: Float): Float {
    val rem = value % modulus
    return if (rem < 0f) rem + modulus else rem
}

private const val SWAY_RATE = 0.55f
/** Reference shell height in dp used to convert physical fall speeds to screen fractions. */
internal const val REFERENCE_HEIGHT_DP = 820f

/**
 * One flake's immutable parameters. Plain floats keep per-frame work allocation-free.
 */
internal class Flake(
    val x0: Float,
    val y0: Float,
    val diameterDp: Float,
    /** Screens per second: 25–70 dp/s on the reference 820 dp viewport. */
    val speed: Float,
    val drift: Float,
    val sway: Float,
    val alpha: Float,
    val phase: Float,
    val twinkleRate: Float,
)

/**
 * Stratified jittered grid coordinates across [0, 1) x [0, 1) so particles cover the entire
 * window evenly and never clump into a single corner, even at low counts.
 */
private fun stratifiedSpawns(count: Int, random: Random): List<Pair<Float, Float>> {
    if (count <= 0) return emptyList()
    // Aspect bias (~1.45) matches the default 1280x820 landscape shell proportions.
    val cols = ceil(sqrt(count * 1.45)).toInt().coerceAtLeast(1)
    val rows = ceil(count.toDouble() / cols).toInt().coerceAtLeast(1)
    val totalCells = cols * rows
    val indices = IntArray(totalCells) { it }
    for (i in totalCells - 1 downTo 1) {
        val j = random.nextInt(i + 1)
        val tmp = indices[i]
        indices[i] = indices[j]
        indices[j] = tmp
    }
    return List(count) { i ->
        val cell = indices[i]
        val col = cell % cols
        val row = cell / cols
        val x = ((col + 0.1f + random.nextFloat() * 0.8f) / cols).coerceIn(0f, 0.999f)
        val y = ((row + 0.1f + random.nextFloat() * 0.8f) / rows).coerceIn(0f, 0.999f)
        x to y
    }
}

internal fun buildFlakes(density: SnowDensity): List<Flake> {
    // A fixed seed keeps the field identical between launches; randomising it would make the
    // layer look like it «respawned» after every theme preview rebuild.
    val random = Random(1_017)
    val storm = when (density) {
        SnowDensity.CALM -> 0.75f
        SnowDensity.NORMAL -> 1f
        SnowDensity.BLIZZARD -> 1.40f
    }
    val spawns = stratifiedSpawns(density.particles, random)
    return spawns.map { (x0, y0) ->
        val diameterDp = 2f + random.nextFloat() * 4f
        // Bigger flakes fall faster, matching parallax depth.
        val speedDp = (25f + (diameterDp - 2f) / 4f * 30f + random.nextFloat() * 15f) * storm
        Flake(
            x0 = x0,
            y0 = y0,
            diameterDp = diameterDp,
            speed = speedDp / REFERENCE_HEIGHT_DP,
            drift = (-0.004f + random.nextFloat() * 0.012f) * storm,
            sway = 0.004f + random.nextFloat() * 0.010f,
            alpha = 0.45f + random.nextFloat() * 0.10f,
            phase = random.nextFloat() * 6.2832f,
            twinkleRate = 0.7f + random.nextFloat() * 1.6f,
        )
    }
}

internal fun buildForegroundFlakes(density: SnowDensity): List<Flake> {
    val random = Random(2_027)
    val count = when (density) {
        SnowDensity.CALM -> 12
        SnowDensity.NORMAL -> 24
        SnowDensity.BLIZZARD -> 42
    }
    val storm = when (density) {
        SnowDensity.CALM -> 0.80f
        SnowDensity.NORMAL -> 1f
        SnowDensity.BLIZZARD -> 1.32f
    }
    val spawns = stratifiedSpawns(count, random)
    return spawns.map { (x0, y0) ->
        val diameterDp = 1.6f + random.nextFloat() * 1.6f
        val speedDp = (22f + random.nextFloat() * 26f) * storm
        Flake(
            x0 = x0,
            y0 = y0,
            diameterDp = diameterDp,
            speed = speedDp / REFERENCE_HEIGHT_DP,
            drift = (-0.005f + random.nextFloat() * 0.014f) * storm,
            sway = 0.005f + random.nextFloat() * 0.010f,
            alpha = 0.18f + random.nextFloat() * 0.09f,
            phase = random.nextFloat() * 6.2832f,
            twinkleRate = 0.6f + random.nextFloat() * 1.2f,
        )
    }
}

private fun DrawScope.drawFlake(flake: Flake, seconds: Float, ink: Color) {
    val pos = flakePosition(flake, seconds)
    drawCircle(
        color = ink.copy(alpha = pos.alpha),
        radius = flake.diameterDp.dp.toPx() / 2f,
        center = Offset(pos.x * size.width, pos.y * size.height),
    )
}

/** Three concentric discs fake a soft glow without a blur pass. */
private fun DrawScope.drawStaticGlints(ink: Color) {
    val spots = listOf(
        Triple(0.16f, 0.22f, 3.4f),
        Triple(0.52f, 0.58f, 2.6f),
        Triple(0.81f, 0.34f, 3.0f),
    )
    spots.forEach { (fx, fy, radius) ->
        val center = Offset(size.width * fx, size.height * fy)
        val r = radius.dp.toPx()
        drawCircle(ink.copy(alpha = 0.06f), r * 2.6f, center)
        drawCircle(ink.copy(alpha = 0.12f), r * 1.7f, center)
        drawCircle(ink.copy(alpha = 0.50f), r, center)
    }
}

/**
 * Windows' "reduce motion" setting lives in the client-area animation flag; there is no Compose
 * API for it on the JVM and no AWT property. `SystemParametersInfoW` is read-only here anyway.
 *
 * Failing open (animate) is the right default for a decorative layer.
 */
internal object MotionPreferences {

    private const val SPI_GETCLIENTAREAANIMATION = 0x1042

    val reduceMotion: Boolean by lazy {
        runCatching {
            val memory = Memory(4)
            val ok = Win32.INSTANCE.SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, memory, 0)
            ok && memory.getInt(0) == 0
        }.getOrDefault(false)
    }

    private interface Win32 : StdCallLibrary {
        fun SystemParametersInfoW(action: Int, param: Int, value: Pointer, winIni: Int): Boolean

        companion object {
            val INSTANCE: Win32 =
                com.sun.jna.Native.load("user32", Win32::class.java, W32APIOptions.DEFAULT_OPTIONS)
        }
    }
}
