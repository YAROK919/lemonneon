package com.lumen.launcher.ui.effects

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lumen.launcher.ui.theme.LocalLumenTheme
import com.lumen.launcher.ui.theme.LumenDimens

/** Visual profile of a decorative snowdrift along a control's top edge. */
enum class SnowCapStyle {
    /** Plush snow cap perched over CTA buttons. */
    BUTTON,

    /** Slim, understated frost overhang along the top rim of main cards. */
    CARD,
}

/**
 * Decorative snow cap along the top edge of key CTA buttons and main cards.
 *
 * Apply this modifier **before** `.clip(...)` (or outside `Surface`) so the sculpted top crest
 * can rise slightly above `y = 0` and draw after background/border without being clipped flat.
 * Reads [LocalLumenTheme] so it stays in sync with snowfall, snow-caps toggle, and dark/light mode.
 */
@Composable
fun Modifier.snowCap(
    enabled: Boolean = true,
    cornerRadius: Dp = LumenDimens.ButtonRadius,
    style: SnowCapStyle = SnowCapStyle.BUTTON,
): Modifier {
    val theme = LocalLumenTheme.current
    val active = enabled && theme.config.snowEnabled && theme.config.snowCapsEnabled
    return snowCap(
        enabled = active,
        cornerRadius = cornerRadius,
        darkTheme = theme.palette.dark,
        style = style,
    )
}

/**
 * Pure draw-phase snow cap modifier: never intercepts pointer input, draws after [drawContent],
 * and stays within the upper rim so centered button labels and card headings stay unobstructed.
 */
fun Modifier.snowCap(
    enabled: Boolean,
    cornerRadius: Dp = 14.dp,
    darkTheme: Boolean = true,
    style: SnowCapStyle = SnowCapStyle.BUTTON,
): Modifier {
    if (!enabled) return this
    return this.drawWithContent {
        drawContent()
        val minW = if (style == SnowCapStyle.CARD) 80.dp.toPx() else 28.dp.toPx()
        val minH = if (style == SnowCapStyle.CARD) 40.dp.toPx() else 18.dp.toPx()
        if (size.width < minW || size.height < minH) return@drawWithContent
        when (style) {
            SnowCapStyle.BUTTON -> drawButtonSnowCap(
                cornerRadiusPx = cornerRadius.toPx(),
                darkTheme = darkTheme,
            )

            SnowCapStyle.CARD -> drawCardSnowCap(
                cornerRadiusPx = cornerRadius.toPx(),
                darkTheme = darkTheme,
            )
        }
    }
}

private fun DrawScope.drawButtonSnowCap(
    cornerRadiusPx: Float,
    darkTheme: Boolean,
) {
    val w = size.width
    val h = size.height
    val radius = cornerRadiusPx.coerceIn(2.dp.toPx(), minOf(h * 0.48f, w * 0.28f))

    // Rise gently above the top border while capping downward thickness so compact 32 dp buttons
    // keep plenty of clearance above centered labels.
    val crestLift = (h * 0.055f).coerceIn(1.5.dp.toPx(), 2.8.dp.toPx())
    val baseDepth = (h * 0.16f).coerceIn(3.4.dp.toPx(), 8.0.dp.toPx())
    val dripDepth = (baseDepth * 1.46f).coerceAtMost(h * 0.27f)
    val edgeDepth = baseDepth * 0.72f
    val overhangX = 0.7.dp.toPx()

    val leftInset = (radius * 0.14f).coerceAtMost(3.dp.toPx())
    val rightInset = w - leftInset
    val span = (rightInset - leftInset).coerceAtLeast(1f)
    fun xAt(fraction: Float): Float = leftInset + span * fraction

    val path = Path().apply {
        moveTo(-overhangX, edgeDepth + radius * 0.14f)
        // Hug the top-left rounded corner and swell softly over the upper edge.
        quadraticTo(-overhangX, -crestLift * 0.45f, radius, -crestLift * 0.75f)
        cubicTo(
            xAt(0.32f), -crestLift * 1.10f,
            xAt(0.64f), -crestLift * 0.55f,
            w - radius, -crestLift * 0.78f,
        )
        // Hug the top-right rounded corner.
        quadraticTo(w + overhangX, -crestLift * 0.45f, w + overhangX, edgeDepth + radius * 0.14f)

        // Return right-to-left along an organic wavy underside with two gentle snow overhangs.
        cubicTo(
            xAt(0.92f), baseDepth * 1.08f,
            xAt(0.84f), baseDepth * 0.68f,
            xAt(0.75f), dripDepth,
        )
        cubicTo(
            xAt(0.68f), dripDepth * 1.05f,
            xAt(0.61f), baseDepth * 0.70f,
            xAt(0.51f), baseDepth * 0.98f,
        )
        cubicTo(
            xAt(0.41f), baseDepth * 1.14f,
            xAt(0.34f), baseDepth * 0.64f,
            xAt(0.25f), dripDepth * 0.95f,
        )
        cubicTo(
            xAt(0.18f), dripDepth * 0.98f,
            xAt(0.10f), baseDepth * 0.80f,
            -overhangX, edgeDepth + radius * 0.14f,
        )
        close()
    }

    paintSnowDrift(
        path = path,
        startY = -crestLift,
        endY = dripDepth,
        highlightStart = Offset(radius * 0.9f, -crestLift * 0.25f + baseDepth * 0.18f),
        highlightEnd = Offset(w - radius * 0.9f, -crestLift * 0.25f + baseDepth * 0.18f),
        shadowOffsetY = if (darkTheme) 1.7.dp.toPx() else 1.9.dp.toPx(),
        shadowAlpha = if (darkTheme) 0.34f else 0.38f,
        strokeWidth = if (darkTheme) 0.9.dp.toPx() else 1.05.dp.toPx(),
        darkTheme = darkTheme,
    )
}

private fun DrawScope.drawCardSnowCap(
    cornerRadiusPx: Float,
    darkTheme: Boolean,
) {
    val w = size.width
    val h = size.height
    val radius = cornerRadiusPx.coerceIn(4.dp.toPx(), minOf(h * 0.35f, w * 0.18f))

    val crestLift = 1.6.dp.toPx()
    val baseDepth = 3.1.dp.toPx()
    val dripDepth = 5.4.dp.toPx()
    val edgeDepth = 2.4.dp.toPx()
    val overhangX = 0.5.dp.toPx()

    val leftInset = (radius * 0.22f).coerceAtMost(5.dp.toPx())
    val rightInset = w - leftInset
    val span = (rightInset - leftInset).coerceAtLeast(1f)
    fun xAt(fraction: Float): Float = leftInset + span * fraction

    val path = Path().apply {
        moveTo(-overhangX, edgeDepth + radius * 0.16f)
        quadraticTo(-overhangX, -crestLift * 0.35f, radius, -crestLift * 0.65f)
        cubicTo(
            xAt(0.28f), -crestLift * 1.0f,
            xAt(0.55f), -crestLift * 0.45f,
            xAt(0.76f), -crestLift * 0.90f,
        )
        quadraticTo(xAt(0.88f), -crestLift * 0.72f, w - radius, -crestLift * 0.62f)
        quadraticTo(w + overhangX, -crestLift * 0.35f, w + overhangX, edgeDepth + radius * 0.16f)

        // Three subtle organic wave crests spanning wide cards without looking stretched.
        cubicTo(
            xAt(0.93f), baseDepth * 0.95f,
            xAt(0.87f), baseDepth * 0.62f,
            xAt(0.80f), dripDepth * 0.96f,
        )
        cubicTo(
            xAt(0.73f), dripDepth * 1.02f,
            xAt(0.66f), baseDepth * 0.65f,
            xAt(0.58f), baseDepth * 0.90f,
        )
        cubicTo(
            xAt(0.50f), baseDepth * 1.08f,
            xAt(0.43f), baseDepth * 0.62f,
            xAt(0.36f), dripDepth,
        )
        cubicTo(
            xAt(0.29f), dripDepth * 0.98f,
            xAt(0.22f), baseDepth * 0.66f,
            xAt(0.14f), baseDepth * 0.96f,
        )
        cubicTo(
            xAt(0.08f), baseDepth * 0.90f,
            xAt(0.03f), baseDepth * 0.72f,
            -overhangX, edgeDepth + radius * 0.16f,
        )
        close()
    }

    paintSnowDrift(
        path = path,
        startY = -crestLift,
        endY = dripDepth,
        highlightStart = Offset(radius * 0.95f, 0.3.dp.toPx()),
        highlightEnd = Offset(w - radius * 0.95f, 0.3.dp.toPx()),
        shadowOffsetY = 1.4.dp.toPx(),
        shadowAlpha = if (darkTheme) 0.24f else 0.30f,
        strokeWidth = if (darkTheme) 0.75.dp.toPx() else 0.95.dp.toPx(),
        darkTheme = darkTheme,
    )
}

private fun DrawScope.paintSnowDrift(
    path: Path,
    startY: Float,
    endY: Float,
    highlightStart: Offset,
    highlightEnd: Offset,
    shadowOffsetY: Float,
    shadowAlpha: Float,
    strokeWidth: Float,
    darkTheme: Boolean,
) {
    // Cool underside shadow gives crisp separation even over bright mint primary CTAs.
    val shadowPath = Path().apply {
        addPath(path, Offset(0f, shadowOffsetY))
    }
    val shadowColor = if (darkTheme) {
        Color(0xFF061626).copy(alpha = shadowAlpha)
    } else {
        Color(0xFF4B7CA6).copy(alpha = shadowAlpha)
    }
    drawPath(path = shadowPath, color = shadowColor)

    val fillBrush = if (darkTheme) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFFFFFFFF).copy(alpha = 0.98f),
                Color(0xFFE0F1FF).copy(alpha = 0.93f),
            ),
            startY = startY,
            endY = endY,
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFFFFFFFF).copy(alpha = 0.99f),
                Color(0xFFD5EBFF).copy(alpha = 0.96f),
            ),
            startY = startY,
            endY = endY,
        )
    }
    drawPath(path = path, brush = fillBrush)

    val strokeColor = if (darkTheme) {
        Color(0xFFC8E7FF).copy(alpha = 0.52f)
    } else {
        Color(0xFF6A9BC7).copy(alpha = 0.64f)
    }
    drawPath(
        path = path,
        color = strokeColor,
        style = Stroke(
            width = strokeWidth,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        ),
    )

    drawLine(
        color = Color.White.copy(alpha = if (darkTheme) 0.85f else 0.95f),
        start = highlightStart,
        end = highlightEnd,
        strokeWidth = 1.15.dp.toPx(),
        cap = StrokeCap.Round,
    )
}
