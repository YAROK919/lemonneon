package com.lumen.launcher.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenType
import kotlin.math.roundToInt

/**
 * Crisp pixel-art 2D character preview rendered directly from a Minecraft skin PNG (`64x64` or
 * legacy `64x32`) using [FilterQuality.None].
 *
 * Supports both Classic (4 px arms) and Slim (3 px arms), outer overlay layers (hat, jacket,
 * sleeves, pants), front/back views, and an optional cape on the back view.
 */
@Composable
fun SkinPreview(
    skin: ImageBitmap?,
    cape: ImageBitmap? = null,
    slim: Boolean = false,
    showBack: Boolean = false,
    emptyLabel: String = Localization.tr("skin.empty"),
    width: Dp = 124.dp,
    height: Dp = 200.dp,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(width, height)
            .clip(RoundedCornerShape(14.dp))
            .background(LumenColors.MonoBackground)
            .border(1.dp, LumenColors.Stroke, RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (skin == null) {
            Text(emptyLabel, style = LumenType.Caption, color = LumenColors.TextMuted2)
        } else {
            Canvas(Modifier.size(width - 16.dp, height - 16.dp)) {
                drawCharacter(skin, cape, slim, showBack)
            }
        }
    }
}

/**
 * Crisp 8x8 pixel-art player head avatar (base face plus outer hat overlay) drawn with
 * [FilterQuality.None]. Falls back to a gradient monogram when no skin texture is available.
 */
@Composable
fun SkinHeadAvatar(
    skin: ImageBitmap?,
    fallbackInitial: String,
    size: Dp = 38.dp,
    modifier: Modifier = Modifier,
) {
    if (skin != null && skin.width >= 48 && skin.height >= 16) {
        Canvas(
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp))
                .background(LumenColors.MonoBackground),
        ) {
            val dstSize = IntSize(this.size.width.roundToInt().coerceAtLeast(1), this.size.height.roundToInt().coerceAtLeast(1))
            drawImage(
                image = skin,
                srcOffset = IntOffset(8, 8),
                srcSize = IntSize(8, 8),
                dstOffset = IntOffset.Zero,
                dstSize = dstSize,
                filterQuality = FilterQuality.None,
            )
            drawImage(
                image = skin,
                srcOffset = IntOffset(40, 8),
                srcSize = IntSize(8, 8),
                dstOffset = IntOffset.Zero,
                dstSize = dstSize,
                filterQuality = FilterQuality.None,
            )
        }
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(LumenColors.Lavender.copy(alpha = 0.75f), LumenColors.Mint.copy(alpha = 0.55f)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = fallbackInitial,
                style = LumenType.BodyStrong.copy(fontWeight = FontWeight.SemiBold),
                color = LumenColors.Bg,
            )
        }
    }
}

private fun DrawScope.drawCharacter(
    skin: ImageBitmap,
    cape: ImageBitmap?,
    slim: Boolean,
    showBack: Boolean,
) {
    val modern = skin.height >= 64
    val armW = if (slim) 3 else 4
    // Character canvas is 16x32 Minecraft pixels (4+8+4 wide, 8+12+12 tall).
    val totalW = (armW * 2 + 8).toFloat()
    val totalH = 32f
    val px = minOf(size.width / totalW, size.height / totalH)
    val originX = (size.width - totalW * px) / 2f
    val originY = (size.height - totalH * px) / 2f

    fun blit(srcX: Int, srcY: Int, srcW: Int, srcH: Int, dstX: Float, dstY: Float, dstW: Float = srcW.toFloat(), dstH: Float = srcH.toFloat()) {
        if (srcX + srcW > skin.width || srcY + srcH > skin.height) return
        drawImage(
            image = skin,
            srcOffset = IntOffset(srcX, srcY),
            srcSize = IntSize(srcW, srcH),
            dstOffset = IntOffset((originX + dstX * px).roundToInt(), (originY + dstY * px).roundToInt()),
            dstSize = IntSize((dstW * px).roundToInt().coerceAtLeast(1), (dstH * px).roundToInt().coerceAtLeast(1)),
            filterQuality = FilterQuality.None,
        )
    }

    val bodyX = armW.toFloat()
    val rightArmX = if (showBack) (armW + 8).toFloat() else 0f
    val leftArmX = if (showBack) 0f else (armW + 8).toFloat()
    val rightLegX = if (showBack) (armW + 4).toFloat() else armW.toFloat()
    val leftLegX = if (showBack) armW.toFloat() else (armW + 4).toFloat()

    if (!showBack) {
        // Front base layer
        blit(8, 8, 8, 8, bodyX, 0f)                     // Head
        blit(20, 20, 8, 12, bodyX, 8f)                  // Torso
        blit(44, 20, armW, 12, rightArmX, 8f)           // Right arm
        blit(if (modern) 36 else 44, if (modern) 52 else 20, armW, 12, leftArmX, 8f) // Left arm
        blit(4, 20, 4, 12, rightLegX, 20f)              // Right leg
        blit(if (modern) 20 else 4, if (modern) 52 else 20, 4, 12, leftLegX, 20f)    // Left leg

        // Front overlay layer
        blit(40, 8, 8, 8, bodyX, 0f)                    // Hat
        if (modern) {
            blit(20, 36, 8, 12, bodyX, 8f)              // Jacket
            blit(44, 36, armW, 12, rightArmX, 8f)       // Right sleeve
            blit(52, 52, armW, 12, leftArmX, 8f)        // Left sleeve
            blit(4, 36, 4, 12, rightLegX, 20f)          // Right pant
            blit(4, 52, 4, 12, leftLegX, 20f)           // Left pant
        }
    } else {
        // Back base layer
        blit(24, 8, 8, 8, bodyX, 0f)                    // Head back
        blit(32, 20, 8, 12, bodyX, 8f)                  // Torso back
        val armBackX = 44 + armW + 4
        val leftArmBackX = 36 + armW + 4
        blit(armBackX, 20, armW, 12, rightArmX, 8f)     // Right arm back
        blit(if (modern) leftArmBackX else armBackX, if (modern) 52 else 20, armW, 12, leftArmX, 8f)
        blit(12, 20, 4, 12, rightLegX, 20f)             // Right leg back
        blit(if (modern) 28 else 12, if (modern) 52 else 20, 4, 12, leftLegX, 20f)

        // Back overlay layer
        blit(56, 8, 8, 8, bodyX, 0f)                    // Hat back
        if (modern) {
            blit(32, 36, 8, 12, bodyX, 8f)              // Jacket back
            blit(armBackX, 36, armW, 12, rightArmX, 8f)
            blit(52 + armW + 4, 52, armW, 12, leftArmX, 8f)
            blit(12, 36, 4, 12, rightLegX, 20f)
            blit(12, 52, 4, 12, leftLegX, 20f)
        }

        // Cape overlay on back view (standard cape front face sits at 1,1 10x16)
        if (cape != null && cape.width >= 11 && cape.height >= 17) {
            drawImage(
                image = cape,
                srcOffset = IntOffset(1, 1),
                srcSize = IntSize(10, 16),
                dstOffset = IntOffset((originX + (bodyX - 1f) * px).roundToInt(), (originY + 8f * px).roundToInt()),
                dstSize = IntSize((10f * px).roundToInt().coerceAtLeast(1), (16f * px).roundToInt().coerceAtLeast(1)),
                filterQuality = FilterQuality.None,
            )
        }
    }
}
