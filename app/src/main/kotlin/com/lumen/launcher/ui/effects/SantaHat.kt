package com.lumen.launcher.ui.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.unit.dp
import com.lumen.launcher.ui.theme.LocalLumenTheme

/**
 * Unclipped wrapper around a circular user avatar that perches a crisp vector Santa hat over the
 * top rim when winter styling and the Santa hat toggle are active.
 *
 * Drawing on the outer wrapper (outside `clip(CircleShape)`) lets the red cone rise naturally above
 * the avatar circle and the white pom-pom hang cleanly off the upper-right edge.
 */
@Composable
fun SantaHatAvatarBox(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val theme = LocalLumenTheme.current
    val active = enabled && theme.config.snowEnabled && theme.config.santaHatEnabled
    val darkTheme = theme.palette.dark

    Box(
        modifier = modifier.drawWithContent {
            drawContent()
            if (active && size.minDimension >= 20.dp.toPx()) {
                drawSantaHat(darkTheme = darkTheme)
            }
        },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

private fun DrawScope.drawSantaHat(darkTheme: Boolean) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = size.minDimension / 2f

    // Brim arc endpoints perched slightly tilted over the upper curve of the circle.
    val brimLeft = Offset(cx - r * 0.90f, cy - r * 0.44f)
    val brimCtrl = Offset(cx - r * 0.04f, cy - r * 0.84f)
    val brimRight = Offset(cx + r * 0.86f, cy - r * 0.62f)
    val tip = Offset(cx + r * 1.18f, cy - r * 0.72f)

    // 1. Soft shadow cast by the brim onto the top of the avatar circle.
    val brimShadow = Path().apply {
        moveTo(brimLeft.x + r * 0.06f, brimLeft.y + r * 0.14f)
        quadraticTo(brimCtrl.x, brimCtrl.y + r * 0.18f, brimRight.x - r * 0.04f, brimRight.y + r * 0.14f)
    }
    drawPath(
        path = brimShadow,
        color = Color(0xFF07111C).copy(alpha = if (darkTheme) 0.34f else 0.24f),
        style = Stroke(width = r * 0.28f, cap = StrokeCap.Round),
    )

    // 2. Plush red cap with a cozy slouching bend toward the upper right.
    val capPath = Path().apply {
        moveTo(brimLeft.x + r * 0.08f, brimLeft.y - r * 0.02f)
        // Left side sweeping up into a rounded crown.
        cubicTo(
            cx - r * 0.76f, cy - r * 1.16f,
            cx - r * 0.32f, cy - r * 1.56f,
            cx + r * 0.10f, cy - r * 1.52f,
        )
        // Crown curving gracefully over and drooping down toward the tip.
        cubicTo(
            cx + r * 0.56f, cy - r * 1.48f,
            cx + r * 1.06f, cy - r * 1.16f,
            tip.x, tip.y,
        )
        // Underside of the bent tip folding back into the right side of the cap.
        cubicTo(
            cx + r * 0.94f, cy - r * 0.86f,
            cx + r * 0.78f, cy - r * 0.98f,
            cx + r * 0.64f, cy - r * 0.90f,
        )
        quadraticTo(
            cx + r * 0.78f, cy - r * 0.76f,
            brimRight.x - r * 0.06f, brimRight.y - r * 0.02f,
        )
        quadraticTo(brimCtrl.x, brimCtrl.y + r * 0.04f, brimLeft.x + r * 0.08f, brimLeft.y - r * 0.02f)
        close()
    }

    val capBrush = Brush.linearGradient(
        colors = listOf(
            Color(0xFFF2473C),
            Color(0xFFD62828),
            Color(0xFF9E1919),
        ),
        start = Offset(cx - r * 0.55f, cy - r * 1.50f),
        end = Offset(cx + r * 0.95f, cy - r * 0.55f),
    )
    drawPath(path = capPath, brush = capBrush)

    // Soft velvet highlight along the upper-left curve of the cap.
    val capHighlight = Path().apply {
        moveTo(cx - r * 0.58f, cy - r * 0.78f)
        cubicTo(
            cx - r * 0.44f, cy - r * 1.18f,
            cx - r * 0.14f, cy - r * 1.38f,
            cx + r * 0.24f, cy - r * 1.36f,
        )
    }
    drawPath(
        path = capHighlight,
        color = Color(0xFFFF8E82).copy(alpha = 0.48f),
        style = Stroke(width = (r * 0.11f).coerceAtLeast(1.1.dp.toPx()), cap = StrokeCap.Round),
    )

    // Crisp dark-crimson outline so the hat stays sharp on every theme background.
    drawPath(
        path = capPath,
        color = Color(0xFF751212).copy(alpha = 0.58f),
        style = Stroke(width = 0.85.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    // 3. Fluffy white fur trim along the brim, built from overlapping rounded puffs.
    val puffFractions = floatArrayOf(0.02f, 0.20f, 0.39f, 0.58f, 0.77f, 0.97f)
    val puffScale = floatArrayOf(0.22f, 0.25f, 0.27f, 0.26f, 0.24f, 0.21f)
    val puffCenters = Array(puffFractions.size) { i ->
        quadPoint(brimLeft, brimCtrl, brimRight, puffFractions[i])
    }
    val furOutlineColor = if (darkTheme) {
        Color(0xFF102033).copy(alpha = 0.46f)
    } else {
        Color(0xFF6B8FB5).copy(alpha = 0.55f)
    }
    val outlinePad = 0.95.dp.toPx()

    // Draw outer shadow/rim first so all puffs fuse into one cohesive fluffy trim.
    puffCenters.forEachIndexed { idx, pt ->
        drawCircle(
            color = furOutlineColor,
            radius = r * puffScale[idx] + outlinePad,
            center = pt,
        )
    }
    val furBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFFFFFFFF), Color(0xFFE3EFFA)),
        startY = cy - r * 1.05f,
        endY = cy - r * 0.25f,
    )
    puffCenters.forEachIndexed { idx, pt ->
        drawCircle(
            brush = furBrush,
            radius = r * puffScale[idx],
            center = pt,
        )
    }
    // Tiny top highlights on the central fur puffs.
    for (idx in 1..4) {
        val pt = puffCenters[idx]
        drawCircle(
            color = Color.White.copy(alpha = 0.92f),
            radius = r * puffScale[idx] * 0.42f,
            center = Offset(pt.x - r * 0.04f, pt.y - r * 0.06f),
        )
    }

    // 4. Fluffy white pom-pom at the bent tip.
    val pomR = r * 0.26f
    val pomCenter = Offset(tip.x + r * 0.03f, tip.y + r * 0.05f)
    val pomSubPuffs = arrayOf(
        Offset(pomCenter.x - pomR * 0.42f, pomCenter.y - pomR * 0.22f),
        Offset(pomCenter.x + pomR * 0.40f, pomCenter.y - pomR * 0.16f),
        Offset(pomCenter.x - pomR * 0.20f, pomCenter.y + pomR * 0.36f),
        Offset(pomCenter.x + pomR * 0.28f, pomCenter.y + pomR * 0.34f),
    )

    // Drop shadow behind pom-pom.
    drawCircle(
        color = Color(0xFF07111C).copy(alpha = if (darkTheme) 0.30f else 0.22f),
        radius = pomR * 1.05f,
        center = Offset(pomCenter.x + 0.8.dp.toPx(), pomCenter.y + 1.2.dp.toPx()),
    )
    // Rim around main pom-pom + sub-puffs for crisp fluffy silhouette.
    drawCircle(color = furOutlineColor, radius = pomR + outlinePad, center = pomCenter)
    pomSubPuffs.forEach { sub ->
        drawCircle(color = furOutlineColor, radius = pomR * 0.64f + outlinePad * 0.85f, center = sub)
    }
    // White fill.
    val pomBrush = Brush.radialGradient(
        colors = listOf(Color(0xFFFFFFFF), Color(0xFFE1EEF9)),
        center = Offset(pomCenter.x - pomR * 0.25f, pomCenter.y - pomR * 0.25f),
        radius = pomR * 1.6f,
    )
    pomSubPuffs.forEach { sub ->
        drawCircle(brush = pomBrush, radius = pomR * 0.64f, center = sub)
    }
    drawCircle(brush = pomBrush, radius = pomR, center = pomCenter)
    drawCircle(
        color = Color.White,
        radius = pomR * 0.40f,
        center = Offset(pomCenter.x - pomR * 0.24f, pomCenter.y - pomR * 0.24f),
    )
}

/** Evaluate a quadratic Bézier curve at parameter [t] in [0, 1]. */
private fun quadPoint(p0: Offset, p1: Offset, p2: Offset, t: Float): Offset {
    val u = 1f - t
    val x = u * u * p0.x + 2f * u * t * p1.x + t * t * p2.x
    val y = u * u * p0.y + 2f * u * t * p1.y + t * t * p2.y
    return Offset(x, y)
}
