package com.lumen.launcher.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import com.lumen.launcher.ui.effects.MotionPreferences
import com.lumen.launcher.ui.theme.LumenColors

/** True only when Windows' own reduce-motion flag is enabled; animations run by default. */
val reduceMotion: Boolean get() = MotionPreferences.reduceMotion

/** Short tactile specification used by hover colour/border/glow transitions (120–160 ms). */
fun <T> tactileSpec(durationMillis: Int = 140): AnimationSpec<T> =
    if (reduceMotion) tween(0) else tween(durationMillis)

/** Press response: a quick spring back to 1f, or an instant jump under reduce motion. */
fun <T> pressSpec(): AnimationSpec<T> =
    if (reduceMotion) {
        tween(0)
    } else {
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessHigh)
    }

/** Screen and dialog transition duration. */
val screenTransitionMillis: Int get() = if (reduceMotion) 0 else 150

/** Soft mint halo drawn behind a hovered control without an extra shadow pass. */
fun haloColor(hovered: Boolean, focused: Boolean): Color =
    if (hovered || focused) LumenColors.Mint.copy(alpha = 0.10f) else Color.Transparent

/** Scale micro-response for pressed controls: 0.97f at press and 1f at rest. */
fun Modifier.pressScale(scale: Float): Modifier = graphicsLayer {
    scaleX = scale
    scaleY = scale
}

/** Inline text action with hover tint, press scale and no default ripple. */
@Composable
fun TactileTextAction(
    text: String,
    style: TextStyle,
    color: Color,
    hoverColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = pressSpec(),
        label = "text-action-press",
    )
    val tint by animateColorAsState(
        targetValue = if (hovered) hoverColor else color,
        animationSpec = tactileSpec(140),
        label = "text-action-color",
    )
    Text(
        text = text,
        style = style.copy(color = tint),
        modifier = modifier
            .pressScale(scale)
            .hoverable(interactionSource = interactionSource)
            .clickable(
                indication = null,
                interactionSource = interactionSource,
                onClick = onClick,
            ),
    )
}
