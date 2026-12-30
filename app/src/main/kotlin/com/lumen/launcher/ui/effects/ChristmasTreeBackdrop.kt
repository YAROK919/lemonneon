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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.lumen.launcher.ui.theme.LocalLumenTheme
import com.lumen.launcher.ui.theme.ThemePalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Default animated winter backdrop drawn purely with lightweight Canvas primitives and gradients.
 *
 * Composes a deep nocturnal winter gradient, slowly drifting aurora ribbons tuned to the active
 * theme palette, subtle twinkling stars, soft snowy ground drifts, and a stylized multi-tiered
 * Christmas tree tucked into the bottom-right corner so cards and text on the left stay clean and
 * effortless to read.
 *
 * When Windows' reduce-motion flag is active or the window is minimized ([paused]), the frame loop
 * does not run and the entire scene renders statically with warm balanced lights.
 */
@Composable
fun ChristmasTreeBackdrop(
    modifier: Modifier = Modifier,
    paused: Boolean = false,
) {
    val palette = LocalLumenTheme.current.palette
    val reduceMotion = MotionPreferences.reduceMotion
    val staticScene = reduceMotion || paused

    val stars = remember { buildSkyStars() }
    val lights = remember { buildGarlandLights() }
    var seconds by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(staticScene) {
        if (staticScene) return@LaunchedEffect
        var previousNanos: Long? = null
        while (true) {
            withFrameNanos { now ->
                val dtNanos = previousNanos?.let { (now - it).coerceIn(0L, MAX_FRAME_NANOS) } ?: 0L
                previousNanos = now
                if (dtNanos > 0L) {
                    seconds += dtNanos / 1_000_000_000f
                }
            }
        }
    }

    Canvas(
        modifier
            .fillMaxSize()
            .clipToBounds()
            // Reading snapshot state inside graphicsLayer isolates per-frame invalidation to the
            // draw phase without recomposing the shell tree.
            .graphicsLayer { alpha = if (seconds >= 0f) 1f else 1f },
    ) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val t = if (reduceMotion) 0f else seconds
        drawWinterSky(palette)
        drawAuroraRibbons(palette, t)
        drawSkyStars(stars, palette, t, animated = !reduceMotion)
        drawSnowyHorizon(palette)
        drawFestiveTree(lights, palette, t, animated = !reduceMotion)
    }
}

private data class SkyStar(
    val x: Float,
    val y: Float,
    val radiusDp: Float,
    val baseAlpha: Float,
    val phase: Float,
    val speed: Float,
    val sparkle: Boolean,
)

private enum class BulbTone { GOLD, AMBER, CORAL, ACCENT, LAVENDER }

private data class GarlandLight(
    /** Normalized position from top of tree (0f) to base of foliage (1f). */
    val verticalFrac: Float,
    /** Normalized horizontal position across the tier width at [verticalFrac] (-1f..1f). */
    val horizontalFrac: Float,
    val tone: BulbTone,
    val radiusDp: Float,
    val phase: Float,
    val speed: Float,
)

private fun buildSkyStars(): List<SkyStar> {
    val rng = Random(2026_1225)
    return List(38) { idx ->
        SkyStar(
            x = 0.08f + rng.nextFloat() * 0.89f,
            y = 0.04f + rng.nextFloat() * 0.56f,
            radiusDp = 0.85f + rng.nextFloat() * 1.45f,
            baseAlpha = 0.30f + rng.nextFloat() * 0.42f,
            phase = rng.nextFloat() * (2f * PI.toFloat()),
            speed = 0.65f + rng.nextFloat() * 1.35f,
            sparkle = idx < 6,
        )
    }
}

private fun buildGarlandLights(): List<GarlandLight> {
    // Arranged along five swooping garland bands so bulbs hug the tree silhouette naturally.
    val bands = listOf(
        0.19f to floatArrayOf(-0.42f, 0.04f, 0.46f),
        0.36f to floatArrayOf(-0.62f, -0.20f, 0.22f, 0.64f),
        0.54f to floatArrayOf(-0.72f, -0.34f, 0.02f, 0.38f, 0.72f),
        0.72f to floatArrayOf(-0.76f, -0.42f, -0.10f, 0.22f, 0.52f, 0.78f),
        0.88f to floatArrayOf(-0.80f, -0.48f, -0.16f, 0.16f, 0.48f, 0.80f),
    )
    val tones = listOf(
        BulbTone.GOLD,
        BulbTone.CORAL,
        BulbTone.ACCENT,
        BulbTone.AMBER,
        BulbTone.LAVENDER,
    )
    val rng = Random(7_771)
    val out = ArrayList<GarlandLight>(24)
    var index = 0
    for ((bandY, xs) in bands) {
        xs.forEachIndexed { i, xFrac ->
            // Gentle downward catenary sag across each garland strand.
            val sag = (1f - xFrac * xFrac) * 0.032f
            val tilt = xFrac * 0.022f
            out += GarlandLight(
                verticalFrac = (bandY + sag + tilt).coerceIn(0.12f, 0.94f),
                horizontalFrac = xFrac,
                tone = tones[(index + i) % tones.size],
                radiusDp = 2.3f + (index % 3) * 0.45f,
                phase = rng.nextFloat() * (2f * PI.toFloat()),
                speed = 1.15f + rng.nextFloat() * 1.45f,
            )
            index++
        }
    }
    return out
}

private fun DrawScope.drawWinterSky(palette: ThemePalette) {
    val stops = if (palette.dark) {
        arrayOf(
            0.0f to blendColor(palette.bg2, Color(0xFF061124), 0.58f),
            0.46f to blendColor(palette.bg, Color(0xFF091529), 0.44f),
            0.84f to blendColor(palette.bg, Color(0xFF0D1D33), 0.36f),
            1.0f to blendColor(palette.bg, Color(0xFF12253E), 0.42f),
        )
    } else {
        arrayOf(
            0.0f to Color(0xFFD5E5F7),
            0.48f to Color(0xFFE5EEF8),
            1.0f to Color(0xFFF3F6FB),
        )
    }
    drawRect(Brush.verticalGradient(colorStops = stops))

    // Soft nocturnal vignette along the left edge so left-aligned navigation and typography stay calm.
    val vignetteColor = if (palette.dark) palette.bg.copy(alpha = 0.40f) else Color(0xFFDCE7F5).copy(alpha = 0.25f)
    drawRect(
        Brush.horizontalGradient(
            0.0f to vignetteColor,
            0.45f to Color.Transparent,
            1.0f to Color.Transparent,
        ),
    )
}

private fun DrawScope.drawAuroraRibbons(palette: ThemePalette, seconds: Float) {
    val w = size.width
    val h = size.height
    val primaryAlpha = if (palette.dark) 0.17f else 0.14f
    val secondaryAlpha = if (palette.dark) 0.13f else 0.11f

    // Primary aurora curtain flowing softly in the active theme's accent hue.
    drawAuroraBand(
        yStart = h * 0.14f,
        bandHeight = h * 0.28f,
        waveAmp = h * 0.048f,
        phase = seconds * 0.24f,
        xShift = w * 0.06f * sin(seconds * 0.15f),
        color = palette.accent.copy(alpha = primaryAlpha),
        peakCenterX = w * (0.64f + 0.04f * sin(seconds * 0.19f)),
        peakRadius = w * 0.58f,
    )

    // Secondary lavender aurora curtain gliding gently behind the primary wave.
    drawAuroraBand(
        yStart = h * 0.07f,
        bandHeight = h * 0.24f,
        waveAmp = h * 0.040f,
        phase = seconds * 0.19f + 2.1f,
        xShift = w * 0.05f * cos(seconds * 0.13f),
        color = palette.lavender.copy(alpha = secondaryAlpha),
        peakCenterX = w * (0.48f + 0.05f * cos(seconds * 0.16f)),
        peakRadius = w * 0.54f,
    )

    // High subtle accent shimmer crowning the upper-right sky above the Christmas tree.
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(
                palette.accentBright.copy(alpha = if (palette.dark) 0.11f else 0.09f),
                Color.Transparent,
            ),
            center = Offset(
                w * (0.82f + 0.025f * sin(seconds * 0.22f + 0.8f)),
                h * (0.19f + 0.018f * cos(seconds * 0.17f)),
            ),
            radius = min(w, h) * 0.52f,
        ),
    )
}

private fun DrawScope.drawAuroraBand(
    yStart: Float,
    bandHeight: Float,
    waveAmp: Float,
    phase: Float,
    xShift: Float,
    color: Color,
    peakCenterX: Float,
    peakRadius: Float,
) {
    val w = size.width
    val path = Path().apply {
        val y0 = yStart + sin(phase) * waveAmp
        val y1 = yStart + sin(phase + 1.4f) * waveAmp * 1.15f
        val y2 = yStart + sin(phase + 2.9f) * waveAmp * 0.95f
        val y3 = yStart + sin(phase + 4.2f) * waveAmp * 0.85f

        moveTo(-w * 0.10f + xShift, y0)
        cubicTo(
            w * 0.22f + xShift, y1 - waveAmp,
            w * 0.52f + xShift, y2 + waveAmp,
            w * 1.10f + xShift, y3,
        )
        lineTo(w * 1.10f + xShift, y3 + bandHeight)
        cubicTo(
            w * 0.56f + xShift, y2 + bandHeight + waveAmp * 0.65f,
            w * 0.24f + xShift, y1 + bandHeight - waveAmp * 0.55f,
            -w * 0.10f + xShift, y0 + bandHeight * 0.82f,
        )
        close()
    }
    drawPath(
        path = path,
        brush = Brush.radialGradient(
            colors = listOf(color, color.copy(alpha = color.alpha * 0.35f), Color.Transparent),
            center = Offset(peakCenterX, yStart + bandHeight * 0.42f),
            radius = peakRadius.coerceAtLeast(1f),
        ),
    )
}

private fun DrawScope.drawSkyStars(
    stars: List<SkyStar>,
    palette: ThemePalette,
    seconds: Float,
    animated: Boolean,
) {
    val starInk = if (palette.dark) Color(0xFFF3F8FF) else Color(0xFF4B6D92)
    val glowInk = if (palette.dark) palette.accentBright else Color(0xFF6B8FB8)

    stars.forEach { star ->
        val twinkle = if (animated) {
            0.55f + 0.45f * sin(seconds * star.speed + star.phase)
        } else {
            0.82f
        }
        val alpha = (star.baseAlpha * twinkle).coerceIn(0.14f, 0.85f)
        val center = Offset(size.width * star.x, size.height * star.y)
        val r = star.radiusDp.dp.toPx()

        if (star.sparkle) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(glowInk.copy(alpha = alpha * 0.34f), Color.Transparent),
                    center = center,
                    radius = r * 5.2f,
                ),
                radius = r * 5.2f,
                center = center,
            )
            // Delicate four-point star glint.
            val arm = r * 3.0f
            drawLine(
                color = starInk.copy(alpha = alpha * 0.72f),
                start = Offset(center.x - arm, center.y),
                end = Offset(center.x + arm, center.y),
                strokeWidth = 0.8.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = starInk.copy(alpha = alpha * 0.72f),
                start = Offset(center.x, center.y - arm),
                end = Offset(center.x, center.y + arm),
                strokeWidth = 0.8.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        drawCircle(
            color = starInk.copy(alpha = alpha),
            radius = r,
            center = center,
        )
    }
}

private fun DrawScope.drawSnowyHorizon(palette: ThemePalette) {
    val w = size.width
    val h = size.height

    // Far gentle winter hill rising softly beneath the tree on the right.
    val backHill = Path().apply {
        moveTo(0f, h * 0.96f)
        cubicTo(
            w * 0.30f, h * 0.90f,
            w * 0.62f, h * 0.84f,
            w, h * 0.88f,
        )
        lineTo(w, h)
        lineTo(0f, h)
        close()
    }
    val backBrush = if (palette.dark) {
        Brush.verticalGradient(
            colors = listOf(
                blendColor(palette.bg2, Color(0xFF1A334E), 0.45f).copy(alpha = 0.72f),
                palette.bg.copy(alpha = 0.92f),
            ),
            startY = h * 0.84f,
            endY = h,
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFFCDE0F3).copy(alpha = 0.72f),
                Color(0xFFEAF2FA).copy(alpha = 0.90f),
            ),
            startY = h * 0.84f,
            endY = h,
        )
    }
    drawPath(backHill, brush = backBrush)

    // Foreground drift anchoring the bottom-right corner.
    val frontHill = Path().apply {
        moveTo(w * 0.44f, h)
        cubicTo(
            w * 0.64f, h * 0.915f,
            w * 0.84f, h * 0.895f,
            w, h * 0.925f,
        )
        lineTo(w, h)
        close()
    }
    val frontBrush = if (palette.dark) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF223E5C).copy(alpha = 0.62f),
                Color(0xFF102033).copy(alpha = 0.88f),
            ),
            startY = h * 0.89f,
            endY = h,
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFFFFFFFF).copy(alpha = 0.86f),
                Color(0xFFDCEBF8).copy(alpha = 0.92f),
            ),
            startY = h * 0.89f,
            endY = h,
        )
    }
    drawPath(frontHill, brush = frontBrush)

    // Soft moonlit snow crest highlight along the front hill.
    val crest = Path().apply {
        moveTo(w * 0.46f, h * 0.996f)
        cubicTo(
            w * 0.65f, h * 0.916f,
            w * 0.84f, h * 0.896f,
            w, h * 0.926f,
        )
    }
    drawPath(
        path = crest,
        color = if (palette.dark) Color(0xFF9AC9EE).copy(alpha = 0.24f) else Color.White.copy(alpha = 0.85f),
        style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round),
    )
}

private fun DrawScope.drawFestiveTree(
    lights: List<GarlandLight>,
    palette: ThemePalette,
    seconds: Float,
    animated: Boolean,
) {
    val w = size.width
    val h = size.height

    // Tuck the tree cleanly into the bottom-right quadrant so left-aligned cards stay uncluttered.
    val cx = w * 0.865f
    val treeHeight = min(h * 0.56f, w * 0.36f).coerceIn(220.dp.toPx(), 480.dp.toPx())
    val maxHalfWidth = treeHeight * 0.43f
    val foliageBottomY = h * 0.935f
    val topY = foliageBottomY - treeHeight

    // Soft atmospheric halo behind the tree so its pine silhouette reads clearly on dark themes.
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                palette.accent.copy(alpha = if (palette.dark) 0.12f else 0.10f),
                Color(0xFFFFD885).copy(alpha = if (palette.dark) 0.05f else 0.04f),
                Color.Transparent,
            ),
            center = Offset(cx, topY + treeHeight * 0.48f),
            radius = treeHeight * 0.72f,
        ),
        radius = treeHeight * 0.72f,
        center = Offset(cx, topY + treeHeight * 0.48f),
    )

    // Ground shadow beneath the tree.
    drawOval(
        color = Color(0xFF040B14).copy(alpha = if (palette.dark) 0.42f else 0.14f),
        topLeft = Offset(cx - maxHalfWidth * 0.82f, foliageBottomY + treeHeight * 0.01f),
        size = Size(maxHalfWidth * 1.64f, treeHeight * 0.075f),
    )

    // Trunk tucked neatly below the bottom pine bough.
    val trunkW = maxHalfWidth * 0.22f
    val trunkH = treeHeight * 0.11f
    val trunkPath = Path().apply {
        moveTo(cx - trunkW * 0.44f, foliageBottomY - treeHeight * 0.03f)
        lineTo(cx + trunkW * 0.44f, foliageBottomY - treeHeight * 0.03f)
        lineTo(cx + trunkW * 0.58f, foliageBottomY + trunkH)
        lineTo(cx - trunkW * 0.58f, foliageBottomY + trunkH)
        close()
    }
    drawPath(
        path = trunkPath,
        brush = Brush.horizontalGradient(
            colors = listOf(Color(0xFF472C1E), Color(0xFF2B1911)),
            startX = cx - trunkW * 0.6f,
            endX = cx + trunkW * 0.6f,
        ),
    )

    // Five overlapping scalloped evergreen tiers, drawn bottom-to-top for natural depth.
    data class Tier(val topFrac: Float, val bottomFrac: Float, val widthFrac: Float)
    val tiers = listOf(
        Tier(topFrac = 0.60f, bottomFrac = 1.00f, widthFrac = 1.00f),
        Tier(topFrac = 0.43f, bottomFrac = 0.82f, widthFrac = 0.84f),
        Tier(topFrac = 0.27f, bottomFrac = 0.64f, widthFrac = 0.68f),
        Tier(topFrac = 0.13f, bottomFrac = 0.46f, widthFrac = 0.50f),
        Tier(topFrac = 0.00f, bottomFrac = 0.29f, widthFrac = 0.32f),
    )

    tiers.forEachIndexed { idx, tier ->
        val tierTopY = topY + treeHeight * tier.topFrac
        val tierBottomY = topY + treeHeight * tier.bottomFrac
        val halfW = maxHalfWidth * tier.widthFrac
        val tierH = (tierBottomY - tierTopY).coerceAtLeast(1f)
        val tierPath = buildPineTierPath(cx, tierTopY, tierBottomY, halfW)

        // Subtle shadow beneath upper tiers onto the boughs below.
        if (idx > 0) {
            val shadow = Path().apply { addPath(tierPath, Offset(0f, 3.dp.toPx())) }
            drawPath(shadow, color = Color(0xFF03100E).copy(alpha = if (palette.dark) 0.32f else 0.16f))
        }

        val pineLight = if (palette.dark) Color(0xFF19614D) else Color(0xFF217A5F)
        val pineMid = if (palette.dark) Color(0xFF104638) else Color(0xFF165B47)
        val pineDeep = if (palette.dark) Color(0xFF082620) else Color(0xFF0E3D30)
        drawPath(
            path = tierPath,
            brush = Brush.linearGradient(
                colors = listOf(pineLight, pineMid, pineDeep),
                start = Offset(cx - halfW * 0.35f, tierTopY),
                end = Offset(cx + halfW * 0.75f, tierBottomY),
            ),
        )

        // Soft theme-tinted rim light kissing the upper slopes of each bough.
        drawPath(
            path = tierPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    palette.accent.copy(alpha = if (palette.dark) 0.18f else 0.14f),
                    Color.Transparent,
                ),
                startY = tierTopY,
                endY = tierTopY + tierH * 0.55f,
            ),
        )

        // Delicate frosted snow resting along the outer lower tips of each tier.
        val snowAlpha = if (palette.dark) 0.36f else 0.62f
        val leftSnow = Path().apply {
            moveTo(cx - halfW * 0.96f, tierBottomY - tierH * 0.08f)
            quadraticTo(cx - halfW * 0.68f, tierBottomY - tierH * 0.24f, cx - halfW * 0.44f, tierBottomY - tierH * 0.04f)
            quadraticTo(cx - halfW * 0.70f, tierBottomY + tierH * 0.04f, cx - halfW * 0.96f, tierBottomY - tierH * 0.08f)
            close()
        }
        val rightSnow = Path().apply {
            moveTo(cx + halfW * 0.96f, tierBottomY - tierH * 0.08f)
            quadraticTo(cx + halfW * 0.68f, tierBottomY - tierH * 0.24f, cx + halfW * 0.44f, tierBottomY - tierH * 0.04f)
            quadraticTo(cx + halfW * 0.70f, tierBottomY + tierH * 0.04f, cx + halfW * 0.96f, tierBottomY - tierH * 0.08f)
            close()
        }
        drawPath(leftSnow, color = Color(0xFFEAF6FF).copy(alpha = snowAlpha))
        drawPath(rightSnow, color = Color(0xFFDDF0FF).copy(alpha = snowAlpha * 0.85f))
    }

    // Draping golden garland threads across the branches.
    val garlandBands = floatArrayOf(0.19f, 0.36f, 0.54f, 0.72f, 0.88f)
    val garlandColor = if (palette.dark) {
        Color(0xFFFFE49E).copy(alpha = 0.24f)
    } else {
        Color(0xFFC48E2A).copy(alpha = 0.34f)
    }
    garlandBands.forEach { frac ->
        val yLeft = topY + treeHeight * (frac - 0.018f)
        val yRight = topY + treeHeight * (frac + 0.018f)
        val hw = treeHalfWidthAt(frac, maxHalfWidth) * 0.84f
        val swag = Path().apply {
            moveTo(cx - hw, yLeft)
            quadraticTo(cx, topY + treeHeight * (frac + 0.046f), cx + hw, yRight)
        }
        drawPath(
            path = swag,
            color = garlandColor,
            style = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round),
        )
    }

    // Softly twinkling fairy lights with smooth sinusoidal alpha and radial glow halos.
    lights.forEach { light ->
        val halfW = treeHalfWidthAt(light.verticalFrac, maxHalfWidth) * 0.86f
        val lx = cx + light.horizontalFrac * halfW
        val ly = topY + treeHeight * light.verticalFrac
        val pulse = if (animated) {
            0.46f + 0.54f * (0.5f + 0.5f * sin(seconds * light.speed + light.phase))
        } else {
            0.85f
        }
        val bulbColor = when (light.tone) {
            BulbTone.GOLD -> Color(0xFFFFE28A)
            BulbTone.AMBER -> Color(0xFFFFB45C)
            BulbTone.CORAL -> Color(0xFFFF7585)
            BulbTone.ACCENT -> palette.accentBright
            BulbTone.LAVENDER -> Color(0xFFDCCBFF)
        }
        val r = light.radiusDp.dp.toPx()
        val glowRadius = r * (4.4f + 1.4f * pulse)
        val center = Offset(lx, ly)

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    bulbColor.copy(alpha = (if (palette.dark) 0.44f else 0.36f) * pulse),
                    bulbColor.copy(alpha = 0.12f * pulse),
                    Color.Transparent,
                ),
                center = center,
                radius = glowRadius,
            ),
            radius = glowRadius,
            center = center,
        )
        drawCircle(
            color = bulbColor.copy(alpha = (0.76f * pulse).coerceIn(0.28f, 0.95f)),
            radius = r * 1.25f,
            center = center,
        )
        drawCircle(
            color = Color.White.copy(alpha = (0.88f * pulse).coerceIn(0.35f, 0.96f)),
            radius = r * 0.58f,
            center = center,
        )
    }

    // Gently pulsing golden star crowning the treetop.
    drawTreeStar(
        center = Offset(cx, topY - 2.dp.toPx()),
        outerRadius = (treeHeight * 0.056f).coerceIn(11.dp.toPx(), 20.dp.toPx()),
        seconds = seconds,
        animated = animated,
        darkTheme = palette.dark,
    )
}

/** Stylized curved pine tier with gently scalloped lower boughs. */
private fun buildPineTierPath(
    cx: Float,
    topY: Float,
    bottomY: Float,
    halfW: Float,
): Path {
    val h = bottomY - topY
    return Path().apply {
        moveTo(cx, topY)
        // Right slope curving softly outward.
        cubicTo(
            cx + halfW * 0.34f, topY + h * 0.38f,
            cx + halfW * 0.76f, topY + h * 0.72f,
            cx + halfW, bottomY - h * 0.08f,
        )
        // Scalloped lower pine boughs across bottom from right to left.
        quadraticTo(cx + halfW * 0.68f, bottomY + h * 0.09f, cx + halfW * 0.36f, bottomY - h * 0.02f)
        quadraticTo(cx, bottomY + h * 0.12f, cx - halfW * 0.36f, bottomY - h * 0.02f)
        quadraticTo(cx - halfW * 0.68f, bottomY + h * 0.09f, cx - halfW, bottomY - h * 0.08f)
        // Left slope sweeping back up to the apex.
        cubicTo(
            cx - halfW * 0.76f, topY + h * 0.72f,
            cx - halfW * 0.34f, topY + h * 0.38f,
            cx, topY,
        )
        close()
    }
}

/** Approximate foliage half-width at normalized vertical position [frac] in [0, 1]. */
private fun treeHalfWidthAt(frac: Float, maxHalfWidth: Float): Float =
    maxHalfWidth * (0.14f + 0.86f * frac.coerceIn(0f, 1f))

private fun DrawScope.drawTreeStar(
    center: Offset,
    outerRadius: Float,
    seconds: Float,
    animated: Boolean,
    darkTheme: Boolean,
) {
    val pulse = if (animated) 0.72f + 0.28f * sin(seconds * 1.45f) else 0.90f
    val haloRadius = outerRadius * (3.2f + 0.6f * pulse)

    // Soft golden radiance around the treetop star.
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFFFFE58F).copy(alpha = (if (darkTheme) 0.48f else 0.40f) * pulse),
                Color(0xFFFFC14D).copy(alpha = 0.14f * pulse),
                Color.Transparent,
            ),
            center = center,
            radius = haloRadius,
        ),
        radius = haloRadius,
        center = center,
    )

    // Subtle cross rays extending slightly beyond the star points.
    val rayLen = outerRadius * (1.55f + 0.20f * pulse)
    val rayColor = Color(0xFFFFF4C7).copy(alpha = 0.45f * pulse)
    drawLine(
        color = rayColor,
        start = Offset(center.x - rayLen, center.y),
        end = Offset(center.x + rayLen, center.y),
        strokeWidth = 1.2.dp.toPx(),
        cap = StrokeCap.Round,
    )
    drawLine(
        color = rayColor,
        start = Offset(center.x, center.y - rayLen),
        end = Offset(center.x, center.y + rayLen),
        strokeWidth = 1.2.dp.toPx(),
        cap = StrokeCap.Round,
    )

    // Five-point golden star.
    val innerRadius = outerRadius * 0.44f
    val starPath = Path().apply {
        for (i in 0 until 10) {
            val angle = -PI / 2.0 + i * (PI / 5.0)
            val rad = if (i % 2 == 0) outerRadius else innerRadius
            val x = center.x + (cos(angle) * rad).toFloat()
            val y = center.y + (sin(angle) * rad).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
    drawPath(
        path = starPath,
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFFFFCE6), Color(0xFFFFD86B), Color(0xFFE5A42B)),
            center = center,
            radius = outerRadius * 1.15f,
        ),
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.85f * pulse),
        radius = outerRadius * 0.24f,
        center = center,
    )
}

private fun blendColor(a: Color, b: Color, ratio: Float): Color {
    val t = ratio.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * t,
        green = a.green + (b.green - a.green) * t,
        blue = a.blue + (b.blue - a.blue) * t,
        alpha = 1f,
    )
}
