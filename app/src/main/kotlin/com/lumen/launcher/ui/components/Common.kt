package com.lumen.launcher.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lumen.launcher.ui.effects.SnowCapStyle
import com.lumen.launcher.ui.effects.snowCap
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenDimens
import com.lumen.launcher.ui.theme.LumenType

/**
 * The 2 px focus ring the accessibility contract requires.
 *
 * It is drawn *inside* the component bounds so it never clips against a card edge, and it
 * applies only to keyboard focus (Compose's `hasFocus` covers both pointer and keyboard, but
 * the pointer leaves focus on click — matching the mockup's always-visible hover state).
 */
@Composable
fun Modifier.lumenFocusRing(
    focused: Boolean,
    shape: Shape = LumenDimens.ButtonShape,
): Modifier = this.then(
    if (focused) {
        Modifier.border(
            width = LumenDimens.FocusRingWidth,
            color = LumenColors.Mint,
            shape = shape,
        )
    } else Modifier,
)

/** A hover lift of 1 dp, per the design contract. */
@Composable
fun Modifier.hoverLift(enabled: Boolean): Modifier {
    val lift = remember { Animatable(0f) }
    LaunchedEffect(enabled) { lift.animateTo(if (enabled) -1f else 0f, tactileSpec(160)) }
    return this.then(Modifier.padding(bottom = lift.value.dp))
}

/**
 * Primary and ghost buttons.
 *
 * Hover animates fill, border and a soft mint halo; press gives a 0.97f scale response. The
 * default dark Material ripple is suppressed with `indication = null` so it never fights the
 * themed hover glow.
 */
@Composable
fun LumenButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    height: Dp = 44.dp,
    textStyle: TextStyle = LumenType.Button,
    snowCap: Boolean = false,
) {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val active = enabled && (hovered || focused)
    val fill by animateColorAsState(
        targetValue = when {
            !enabled -> LumenColors.FillLow
            active -> LumenColors.Mint.copy(alpha = 0.16f)
            else -> LumenColors.FillLow
        },
        animationSpec = tactileSpec(140),
        label = "button-fill",
    )
    val border by animateColorAsState(
        targetValue = when {
            !enabled -> LumenColors.Stroke
            active -> LumenColors.Mint.copy(alpha = 0.45f)
            else -> LumenColors.Stroke2
        },
        animationSpec = tactileSpec(140),
        label = "button-border",
    )
    val glow by animateColorAsState(
        targetValue = haloColor(enabled && hovered, enabled && focused),
        animationSpec = tactileSpec(140),
        label = "button-glow",
    )
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) 0.97f else 1f,
        animationSpec = pressSpec(),
        label = "button-scale",
    )
    val bright by animateColorAsState(
        targetValue = when {
            !enabled -> LumenColors.MintBright.copy(alpha = 0.48f)
            primary && active -> LumenColors.MintBright
            else -> LumenColors.MintBright
        },
        animationSpec = tactileSpec(140),
        label = "button-primary-bright",
    )
    val deep by animateColorAsState(
        targetValue = when {
            !enabled -> LumenColors.MintDeep.copy(alpha = 0.48f)
            primary && active -> LumenColors.Mint
            else -> LumenColors.MintDeep
        },
        animationSpec = tactileSpec(140),
        label = "button-primary-deep",
    )
    val background = when {
        primary -> Brush.linearGradient(listOf(bright, deep))
        else -> Brush.linearGradient(listOf(fill, fill))
    }

    Box(
        modifier = modifier
            .height(height)
            .pressScale(scale)
            .background(glow, LumenDimens.ButtonShape)
            .padding(2.dp)
            // Keep snowCap outside .clip(ButtonShape) so the sculpted snow crest rises cleanly
            // above the top edge and draws after the button fill and border without clipping flat.
            .snowCap(
                enabled = snowCap,
                cornerRadius = LumenDimens.ButtonRadius,
                style = SnowCapStyle.BUTTON,
            )
            .focusRequester(focus)
            .focusable(enabled)
            .onFocusChanged { focused = it.hasFocus }
            .hoverable(interactionSource = interactionSource, enabled = enabled)
            .lumenFocusRing(focused)
            .clip(LumenDimens.ButtonShape)
            .background(background, LumenDimens.ButtonShape)
            .border(1.dp, if (primary) Color.Transparent else border, LumenDimens.ButtonShape)
            .clickable(enabled = enabled, indication = null, interactionSource = interactionSource, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .fillMaxHeight()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (leadingIcon != null) {
                // A fixed 18 dp box inside the Row (not a BoxScope child) makes the glyph's
                // optical centre line up with the text's baseline, whatever the SVG's own
                // margins are. `.align` would need a BoxScope, which a Row cannot provide.
                Box(
                    Modifier.size(18.dp).clip(RoundedCornerShape(0.dp)),
                    contentAlignment = Alignment.Center,
                ) { leadingIcon() }
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = textStyle,
                color = if (primary) {
                    LumenColors.OnMint.copy(alpha = if (enabled) 1f else 0.62f)
                } else {
                    LumenColors.Text.copy(alpha = if (enabled) 1f else 0.55f)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (trailingIcon != null) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(18.dp).clip(RoundedCornerShape(0.dp)),
                    contentAlignment = Alignment.Center,
                ) { trailingIcon() }
            }
        }
    }
}

/** Pill tag with optional dot: the `<span class="pill">` from the mockup. */
@Composable
fun LumenPill(
    text: String,
    modifier: Modifier = Modifier,
    tone: PillTone = PillTone.Neutral,
    showDot: Boolean = false,
) {
    val accent = when (tone) {
        PillTone.Neutral -> LumenColors.TextMuted
        PillTone.Mint -> LumenColors.Mint
        PillTone.Lavender -> LumenColors.Lavender
        PillTone.Amber -> LumenColors.Amber
        PillTone.Rose -> LumenColors.Rose
    }
    val container = when (tone) {
        PillTone.Neutral -> LumenColors.FillLow
        PillTone.Mint -> LumenColors.MintDim.copy(alpha = 0.35f)
        PillTone.Lavender -> LumenColors.Lavender.copy(alpha = 0.12f)
        PillTone.Amber -> LumenColors.Amber.copy(alpha = 0.12f)
        PillTone.Rose -> LumenColors.Rose.copy(alpha = 0.12f)
    }
    Box(
        modifier = modifier
            .clip(LumenDimens.PillShape)
            .background(container)
            .border(1.dp, accent.copy(alpha = 0.28f), LumenDimens.PillShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showDot) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(accent, CircleShape),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(text, style = LumenType.PillText, color = accent, maxLines = 1)
        }
    }
}

enum class PillTone { Neutral, Mint, Lavender, Amber, Rose }

/**
 * The segmented tab bar shared by the library and the servers screen.
 *
 * One pill-shaped track with a sliding indicator measured from the actual tab widths, so the
 * active highlight glides to the selected segment rather than jumping.
 */
@Composable
fun LumenTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val trackShape = RoundedCornerShape(12.dp)
    val segmentShape = RoundedCornerShape(9.dp)
    val inset = 3.dp
    val density = LocalDensity.current
    var tabWidths by remember(labels) { mutableStateOf(List(labels.size) { 0f }) }
    val clamped = selectedIndex.coerceIn(0, (labels.size - 1).coerceAtLeast(0))
    val startDp = tabWidths.take(clamped).sum()
    val widthDp = tabWidths.getOrNull(clamped) ?: 0f
    val indicatorX by animateDpAsState(
        targetValue = inset + startDp.dp,
        animationSpec = tactileSpec(160),
        label = "tab-indicator-x",
    )
    val indicatorWidth by animateDpAsState(
        targetValue = widthDp.dp,
        animationSpec = tactileSpec(160),
        label = "tab-indicator-width",
    )

    Box(
        modifier
            .clip(trackShape)
            .background(LumenColors.FillLow)
            .border(1.dp, LumenColors.Stroke, trackShape),
    ) {
        if (indicatorWidth > 0.dp) {
            Box(
                Modifier
                    .matchParentSize()
                    .padding(vertical = inset),
            ) {
                Box(
                    Modifier
                        .offset(x = indicatorX)
                        .width(indicatorWidth)
                        .fillMaxHeight()
                        .clip(segmentShape)
                        .background(LumenColors.Panel2)
                        .border(1.dp, LumenColors.Stroke2, segmentShape),
                )
            }
        }
        Row(Modifier.padding(inset)) {
            labels.forEachIndexed { index, label ->
                val active = index == selectedIndex
                val interactionSource = remember { MutableInteractionSource() }
                val hovered by interactionSource.collectIsHoveredAsState()
                val pressed by interactionSource.collectIsPressedAsState()
                val labelColor by animateColorAsState(
                    targetValue = when {
                        active || hovered -> LumenColors.Text
                        else -> LumenColors.TextMuted
                    },
                    animationSpec = tactileSpec(130),
                    label = "tab-label",
                )
                val scale by animateFloatAsState(
                    targetValue = if (pressed && !active) 0.97f else 1f,
                    animationSpec = pressSpec(),
                    label = "tab-scale",
                )
                Box(
                    Modifier
                        .onSizeChanged { size ->
                            val dp = with(density) { size.width.toDp().value }
                            if (tabWidths.getOrNull(index) != dp) {
                                tabWidths = tabWidths.toMutableList().also {
                                    if (it.size == labels.size) it[index] = dp else it.clear()
                                }
                            }
                        }
                        .clip(segmentShape)
                        .hoverable(interactionSource = interactionSource)
                        .clickable(
                            indication = null,
                            interactionSource = interactionSource,
                            onClick = { if (!active) onSelect(index) },
                        )
                        .pressScale(scale)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        label,
                        style = LumenType.BodyText.copy(
                            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                        ),
                        color = labelColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * A button icon in a fixed box: the centering rule from the design contract.
 *
 * The box is [size] on both sides and the content is centred in it with no internal padding, so
 * a leading icon, a trailing icon and a rail glyph all sit on the same optical centre and — when
 * they share a Row with text — their baseline lines up with the text's, whatever the glyph's own
 * intrinsic bounds are (an SVG path that fills its viewBox and one that leaves margins both land
 * centred).
 */
@Composable
fun BoxScope.ButtonIcon(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .size(size)
            .align(Alignment.Center)
            .clip(RoundedCornerShape(0.dp)),
        propagateMinConstraints = true,
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** Selectable chip; lavender fill when active. */
@Composable
fun LumenChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val active = selected || hovered || focused
    val fill by animateColorAsState(
        targetValue = when {
            selected -> LumenColors.Lavender.copy(alpha = 0.14f)
            active -> LumenColors.FillHigh
            else -> LumenColors.FillLow
        },
        animationSpec = tactileSpec(140),
        label = "chip-fill",
    )
    val border by animateColorAsState(
        targetValue = when {
            selected -> LumenColors.Lavender.copy(alpha = 0.35f)
            active -> LumenColors.Mint.copy(alpha = 0.35f)
            else -> LumenColors.Stroke
        },
        animationSpec = tactileSpec(140),
        label = "chip-border",
    )
    val glow by animateColorAsState(
        targetValue = haloColor(hovered, focused),
        animationSpec = tactileSpec(140),
        label = "chip-glow",
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = pressSpec(),
        label = "chip-scale",
    )
    val textColor by animateColorAsState(
        targetValue = if (active) LumenColors.Text else LumenColors.TextMuted,
        animationSpec = tactileSpec(140),
        label = "chip-text",
    )

    Box(
        modifier = modifier
            .pressScale(scale)
            .focusRequester(focus)
            .focusable()
            .onFocusChanged { focused = it.hasFocus }
            .lumenFocusRing(focused, LumenDimens.ChipShape)
            .clip(LumenDimens.ChipShape)
            .border(1.dp, border, LumenDimens.ChipShape)
            .background(fill, LumenDimens.ChipShape)
            .hoverable(interactionSource = interactionSource)
            .clickable(onClick = onClick, indication = null, interactionSource = interactionSource),
    ) {
        if (glow.alpha > 0f) {
            Box(Modifier.matchParentSize().background(glow, LumenDimens.ChipShape))
        }
        Text(
            text = text,
            style = LumenType.Caption.copy(color = textColor),
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            maxLines = 1,
        )
    }
}

/** Card shell: gradient, hairline border, 18–20 dp radius; hover softly lifts and glows. */
@Composable
fun LumenCard(
    modifier: Modifier = Modifier,
    shape: Shape = LumenDimens.CardShape,
    snowCap: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val border by animateColorAsState(
        targetValue = if (hovered) LumenColors.Mint.copy(alpha = 0.28f) else LumenColors.Stroke2,
        animationSpec = tactileSpec(150),
        label = "card-border",
    )
    val glow by animateColorAsState(
        targetValue = haloColor(hovered, false),
        animationSpec = tactileSpec(150),
        label = "card-glow",
    )

    Box(
        modifier = modifier
            .hoverable(interactionSource = interactionSource)
            .background(glow, shape)
            .padding(2.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                // Placed on Surface's outer modifier so it draws after the card background and
                // border and is not clipped by Surface's internal rounded-corner clip.
                .snowCap(
                    enabled = snowCap,
                    cornerRadius = LumenDimens.CardRadius,
                    style = SnowCapStyle.CARD,
                ),
            shape = shape,
            color = Color.Transparent,
            border = BorderStroke(1.dp, border),
        ) {
            androidx.compose.foundation.layout.Column(
                modifier = Modifier.background(
                    Brush.verticalGradient(
                        listOf(LumenColors.Panel2.copy(alpha = 0.9f), LumenColors.Panel.copy(alpha = 0.85f)),
                    ),
                    shape,
                ),
                content = content,
            )
        }
    }
}

/** Indeterminate progress bar; the small bar that slides left-to-right forever. */
@Composable
fun LumenIndeterminateBar(
    modifier: Modifier = Modifier,
    color: Color = LumenColors.Mint,
    track: Color = LumenColors.ProgressActive.copy(alpha = 0.1f),
) {
    val transition = rememberInfiniteTransition(label = "lumen-indeterminate")
    val offset by transition.animateFloat(
        initialValue = -1f,
        targetValue = 3.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "indeterminate-offset",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(track),
    ) {
        Box(
            Modifier
                .fillMaxWidth(0.31f)
                .height(3.dp)
                .offset(x = (offset * 100).dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, color, Color.Transparent),
                    ),
                    RoundedCornerShape(999.dp),
                ),
        )
    }
}

/** Determinant progress bar used by the splash and downloads. */
@Composable
fun LumenProgressBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    val bounded = fraction.coerceIn(0f, 1f)
    Box(modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp)).background(LumenColors.Track)) {
        Box(
            Modifier
                .fillMaxWidth(bounded)
                .height(5.dp)
                .background(
                    Brush.horizontalGradient(listOf(LumenColors.MintDeep, LumenColors.Lavender)),
                    RoundedCornerShape(999.dp),
                ),
        )
    }
    if (label != null) {
        Text(label, style = LumenType.Caption, modifier = Modifier.padding(top = 9.dp))
    }
}

/** Two-state switch matching the mockup's 42×24 track. */
@Composable
fun LumenSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val track by animateColorAsState(
        targetValue = when {
            checked -> LumenColors.Mint.copy(alpha = 0.35f)
            hovered || focused -> LumenColors.FillHigh
            else -> LumenColors.FillLow
        },
        animationSpec = tactileSpec(140),
        label = "switch-track",
    )
    val border by animateColorAsState(
        targetValue = if (checked) LumenColors.Mint.copy(alpha = 0.4f) else LumenColors.Stroke,
        animationSpec = tactileSpec(140),
        label = "switch-border",
    )
    val thumb by animateColorAsState(
        targetValue = if (checked) LumenColors.Mint else LumenColors.TextMuted,
        animationSpec = tactileSpec(140),
        label = "switch-thumb",
    )
    val thumbX by animateDpAsState(
        targetValue = if (checked) 21.dp else 3.dp,
        animationSpec = tactileSpec(150),
        label = "switch-thumb-x",
    )
    val thumbSize by animateDpAsState(
        targetValue = if (pressed && enabled) 14.dp else 16.dp,
        animationSpec = pressSpec(),
        label = "switch-thumb-size",
    )

    Box(
        modifier = modifier
            .size(width = 42.dp, height = 24.dp)
            .clip(LumenDimens.PillShape)
            .background(track)
            .border(1.dp, border, LumenDimens.PillShape)
            .focusRequester(focus)
            .focusable(enabled)
            .onFocusChanged { focused = it.hasFocus }
            .lumenFocusRing(focused, LumenDimens.PillShape)
            .hoverable(interactionSource = interactionSource, enabled = enabled)
            .clickable(enabled = enabled, indication = null, interactionSource = interactionSource) {
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Spacer(
            Modifier
                .padding(start = thumbX)
                .size(thumbSize)
                .background(thumb, CircleShape),
        )
    }
}

/** Mono path field with a mint action link. */
@Composable
fun LumenPathRow(
    path: String,
    action: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = LumenColors.MonoBackground,
        border = BorderStroke(1.dp, LumenColors.Stroke),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(path, style = LumenType.Path, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            TactileTextAction(
                text = action,
                style = LumenType.BodyStrong,
                color = LumenColors.Mint,
                hoverColor = LumenColors.MintBright,
                onClick = onAction,
            )
        }
    }
}
