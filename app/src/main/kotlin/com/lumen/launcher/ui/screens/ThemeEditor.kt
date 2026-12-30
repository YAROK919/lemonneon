package com.lumen.launcher.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumen.launcher.ui.AppState
import com.lumen.launcher.ui.components.LumenButton
import com.lumen.launcher.ui.components.LumenChip
import com.lumen.launcher.ui.components.LumenPill
import com.lumen.launcher.ui.components.PillTone
import com.lumen.launcher.ui.components.LumenSwitch
import com.lumen.launcher.ui.components.pressScale
import com.lumen.launcher.ui.components.pressSpec
import com.lumen.launcher.ui.components.tactileSpec
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.theme.BackgroundMode
import com.lumen.launcher.ui.theme.BackgroundScale
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenDimens
import com.lumen.launcher.ui.theme.LumenType
import com.lumen.launcher.ui.theme.SnowDensity
import com.lumen.launcher.ui.theme.ThemeConfig
import com.lumen.launcher.ui.theme.ThemePresets

private fun displayTitle(key: String): String = Localization.tr(key)

/**
 * The theme editor, as a stack of cards inside Appearance.
 *
 * Everything here writes through [AppState.applyTheme]. Slider drags pass `persist = false` —
 * repainting has to be instant, but a disk write per pointer move is not free — and the matching
 * `onValueChangeFinished` persists once. Nothing in this file touches files or JSON directly.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemeEditorSection(state: AppState) {
    val theme = state.themeConfig

    SectionCard(
        title = Localization.tr("theme.title"),
        subtitle = Localization.tr("theme.subtitle"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ThemePresets.all.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { preset ->
                        val active = theme.preset == preset.id && theme.accentArgb == null
                        PresetTile(
                            title = displayTitle(preset.title),
                            bg = preset.bg,
                            panel = preset.panel,
                            accent = preset.accent,
                            active = active,
                            onClick = {
                                state.applyTheme(
                                    theme.copy(preset = preset.id, accentArgb = null),
                                )
                            },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(Localization.tr("theme.preview"), style = LumenType.Crumb, color = LumenColors.TextMuted2)
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(LumenDimens.ChipRadius))
                .background(LumenColors.FillLow)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            LumenButton(text = state.strings.play, onClick = {}, height = 36.dp, snowCap = true)
            LumenPill(text = Localization.tr("theme.ready"), tone = PillTone.Mint, showDot = true)
            Slider(
                value = 0.65f,
                onValueChange = {},
                modifier = Modifier.width(140.dp),
                colors = SliderDefaults.colors(
                    thumbColor = LumenColors.Mint,
                    activeTrackColor = LumenColors.MintDeep,
                    inactiveTrackColor = LumenColors.Track,
                ),
            )
        }
    }

    SectionCard(
        title = Localization.tr("theme.accentTitle"),
        subtitle = Localization.tr("theme.accentSubtitle"),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            accentSwatches.forEach { argb ->
                Swatch(
                    argb = argb,
                    selected = theme.accentArgb == argb,
                    onClick = { state.applyTheme(theme.copy(accentArgb = argb)) },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            LumenButton(
                text = Localization.tr("theme.presetAccent"),
                onClick = { state.applyTheme(theme.copy(accentArgb = null)) },
                primary = false,
                height = 36.dp,
            )
            Spacer(Modifier.width(12.dp))
            LumenPill(
                text = if (theme.accentArgb == null) Localization.tr("theme.fromPreset") else Localization.tr("theme.customAccent"),
                tone = if (theme.accentArgb == null) PillTone.Neutral else PillTone.Mint,
            )
        }
    }

    SectionCard(
        title = Localization.tr("theme.backgroundTitle"),
        subtitle = Localization.tr("theme.backgroundSubtitle"),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BackgroundMode.entries.forEach { mode ->
                LumenChip(
                    text = displayTitle(mode.titleKey),
                    selected = theme.background == mode,
                    onClick = { state.applyTheme(theme.copy(background = mode)) },
                )
            }
        }

        when (theme.background) {
            BackgroundMode.CHRISTMAS_TREE -> {
                Spacer(Modifier.height(10.dp))
                Text(
                    Localization.tr("theme.christmasTreeHint"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            }

            BackgroundMode.GRADIENT -> {
                Spacer(Modifier.height(10.dp))
                Text(
                    Localization.tr("theme.gradientHint"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            }

            BackgroundMode.SOLID -> {
                Spacer(Modifier.height(14.dp))
                ColorRow(
                    label = Localization.tr("theme.color"),
                    argb = theme.color1Argb,
                    onPick = { state.applyTheme(theme.copy(color1Argb = it)) },
                )
            }

            BackgroundMode.TWO_COLOR -> {
                Spacer(Modifier.height(14.dp))
                ColorRow(
                    label = Localization.tr("theme.top"),
                    argb = theme.color1Argb,
                    onPick = { state.applyTheme(theme.copy(color1Argb = it)) },
                )
                Spacer(Modifier.height(10.dp))
                ColorRow(
                    label = Localization.tr("theme.bottom"),
                    argb = theme.color2Argb,
                    onPick = { state.applyTheme(theme.copy(color2Argb = it)) },
                )
            }

            BackgroundMode.IMAGE -> {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LumenButton(
                        text = if (theme.imagePath == null) {
                            Localization.tr("theme.chooseImage")
                        } else {
                            Localization.tr("theme.replaceImage")
                        },
                        onClick = state::pickThemeBackgroundImage,
                        height = 36.dp,
                        snowCap = true,
                    )
                    LumenButton(
                        text = Localization.tr("theme.resetBackground"),
                        onClick = state::resetThemeBackground,
                        primary = false,
                        height = 36.dp,
                    )
                    Text(
                        text = theme.imagePath?.substringAfterLast('\\')?.substringAfterLast('/')
                            ?: Localization.tr("theme.noImage"),
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        Localization.tr("theme.scale"),
                        style = LumenType.BodyText,
                        color = LumenColors.TextMuted,
                        modifier = Modifier.width(118.dp),
                    )
                    BackgroundScale.entries.forEach { scale ->
                        LumenChip(
                            text = displayTitle(scale.titleKey),
                            selected = theme.imageScale == scale,
                            onClick = { state.applyTheme(theme.copy(imageScale = scale)) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                PercentSliderRow(
                    label = Localization.tr("theme.blur"),
                    value = theme.imageBlur / 48f,
                    valueLabel = "${theme.imageBlur.toInt()} px",
                    onChange = { state.applyTheme(state.themeConfig.copy(imageBlur = it * 48f), persist = false) },
                    onFinished = { state.applyTheme(state.themeConfig, persist = true) },
                )
                PercentSliderRow(
                    label = Localization.tr("theme.darken"),
                    value = theme.imageDarken / 0.85f,
                    valueLabel = "${(theme.imageDarken * 100).toInt()}%",
                    onChange = { state.applyTheme(state.themeConfig.copy(imageDarken = it * 0.85f), persist = false) },
                    onFinished = { state.applyTheme(state.themeConfig, persist = true) },
                )
                PercentSliderRow(
                    label = Localization.tr("theme.position"),
                    value = theme.imagePosition,
                    valueLabel = when {
                        theme.imagePosition < 0.34f -> Localization.tr("theme.topPos")
                        theme.imagePosition > 0.66f -> Localization.tr("theme.bottomPos")
                        else -> Localization.tr("theme.center")
                    },
                    onChange = { state.applyTheme(state.themeConfig.copy(imagePosition = it), persist = false) },
                    onFinished = { state.applyTheme(state.themeConfig, persist = true) },
                )
            }
        }
    }

    SectionCard(
        title = Localization.tr("theme.typographyTitle"),
        subtitle = Localization.tr("theme.typographySubtitle"),
    ) {
        PercentSliderRow(
            label = Localization.tr("theme.textSize"),
            value = (theme.fontScale - 0.90f) / 0.25f,
            valueLabel = "${(theme.fontScale * 100).toInt()}%",
            onChange = { state.applyTheme(theme.copy(fontScale = 0.90f + it * 0.25f), persist = false) },
            onFinished = { state.applyTheme(theme.copy(fontScale = theme.fontScale), persist = true) },
        )
        PercentSliderRow(
            label = Localization.tr("theme.corners"),
            value = (theme.cornerScale - 0.6f) / 0.8f,
            valueLabel = "${(theme.cornerScale * 100).toInt()}%",
            onChange = { state.applyTheme(theme.copy(cornerScale = 0.6f + it * 0.8f), persist = false) },
            onFinished = { state.applyTheme(theme.copy(cornerScale = theme.cornerScale), persist = true) },
        )
    }

    SectionCard(
        title = Localization.tr("theme.snowTitle"),
        subtitle = Localization.tr("theme.snowSubtitle"),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(Localization.tr("theme.snowfall"), style = LumenType.BodyText, color = LumenColors.Text)
                Text(
                    Localization.tr("theme.snowHint"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            }
            LumenSwitch(
                checked = theme.snowEnabled,
                onCheckedChange = { state.applyTheme(theme.copy(snowEnabled = it)) },
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    Localization.tr("theme.snowCaps"),
                    style = LumenType.BodyText,
                    color = if (theme.snowEnabled) LumenColors.Text else LumenColors.TextMuted2,
                )
                Text(
                    Localization.tr("theme.snowCapsHint"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            }
            LumenSwitch(
                checked = theme.snowCapsEnabled && theme.snowEnabled,
                onCheckedChange = { enabled ->
                    // Toggling button caps on when snowfall was off keeps the user's intent clear.
                    state.applyTheme(
                        theme.copy(
                            snowCapsEnabled = enabled,
                            snowEnabled = if (enabled) true else theme.snowEnabled,
                        ),
                    )
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    Localization.tr("theme.santaHat"),
                    style = LumenType.BodyText,
                    color = if (theme.snowEnabled) LumenColors.Text else LumenColors.TextMuted2,
                )
                Text(
                    Localization.tr("theme.santaHatHint"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            }
            LumenSwitch(
                checked = theme.santaHatEnabled && theme.snowEnabled,
                onCheckedChange = { enabled ->
                    state.applyTheme(
                        theme.copy(
                            santaHatEnabled = enabled,
                            snowEnabled = if (enabled) true else theme.snowEnabled,
                        ),
                    )
                },
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SnowDensity.entries.forEach { density ->
                LumenChip(
                    text = displayTitle(density.titleKey),
                    selected = theme.snowDensity == density,
                    onClick = { state.applyTheme(theme.copy(snowDensity = density)) },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            Localization.tr("theme.reduceMotionHint"),
            style = LumenType.Caption,
            color = LumenColors.TextMuted2,
        )
    }

    SectionCard(
        title = Localization.tr("theme.fileTitle"),
        subtitle = Localization.tr("theme.fileSubtitle"),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LumenButton(text = state.strings.export, onClick = state::exportTheme, primary = false)
            LumenButton(text = state.strings.import, onClick = state::importTheme, primary = false)
            LumenButton(text = state.strings.reset, onClick = state::resetTheme, primary = false)
        }
    }
}

@Composable
private fun PresetTile(
    title: String,
    bg: Color,
    panel: Color,
    accent: Color,
    active: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(LumenDimens.ChipRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = pressSpec(),
        label = "preset-press",
    )
    val fill by animateColorAsState(
        targetValue = when {
            active -> accent.copy(alpha = 0.10f)
            hovered -> LumenColors.Stroke.copy(alpha = 0.28f)
            else -> LumenColors.FillLow
        },
        animationSpec = tactileSpec(140),
        label = "preset-fill",
    )
    val stroke by animateColorAsState(
        targetValue = when {
            active -> accent.copy(alpha = 0.45f)
            hovered -> LumenColors.Mint.copy(alpha = 0.40f)
            else -> LumenColors.Stroke
        },
        animationSpec = tactileSpec(140),
        label = "preset-stroke",
    )
    Row(
        Modifier
            .pressScale(scale)
            .clip(shape)
            .background(fill)
            .border(1.dp, stroke, shape)
            .hoverable(interactionSource = interactionSource)
            .clickable(
                indication = null,
                interactionSource = interactionSource,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Three dots read as a palette at a glance: canvas, surface, accent.
        Box(Modifier.size(18.dp).clip(CircleShape).background(bg).border(1.dp, LumenColors.Stroke2, CircleShape))
        Spacer(Modifier.width(5.dp))
        Box(Modifier.size(10.dp).clip(CircleShape).background(panel).border(1.dp, LumenColors.Stroke2, CircleShape))
        Spacer(Modifier.width(5.dp))
        Box(Modifier.size(12.dp).clip(CircleShape).background(accent))
        Spacer(Modifier.width(9.dp))
        Text(title, style = LumenType.BodyText, color = LumenColors.Text)
    }
}

@Composable
private fun Swatch(argb: Long, selected: Boolean, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else if (hovered) 1.06f else 1f,
        animationSpec = pressSpec(),
        label = "swatch-scale",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            selected -> LumenColors.Text
            hovered -> LumenColors.MintBright
            else -> LumenColors.Stroke2
        },
        animationSpec = tactileSpec(140),
        label = "swatch-border",
    )
    Box(
        Modifier
            .size(28.dp)
            .pressScale(scale)
            .clip(CircleShape)
            .background(Color(argb))
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = borderColor,
                shape = CircleShape,
            )
            .hoverable(interactionSource = interactionSource)
            .clickable(
                indication = null,
                interactionSource = interactionSource,
                onClick = onClick,
            ),
    )
}

@Composable
private fun ColorRow(label: String, argb: Long, onPick: (Long) -> Unit) {
    var text by remember { mutableStateOf(formatArgb(argb)) }
    LaunchedEffect(argb) { text = formatArgb(argb) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = LumenType.BodyText, color = LumenColors.TextMuted, modifier = Modifier.width(64.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            surfaceSwatches.forEach { swatch ->
                val interactionSource = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color(swatch))
                        .border(
                            width = if (argb == swatch) 2.dp else 1.dp,
                            color = if (argb == swatch) LumenColors.Text else LumenColors.Stroke2,
                            shape = CircleShape,
                        )
                        .hoverable(interactionSource = interactionSource)
                        .clickable(
                            indication = null,
                            interactionSource = interactionSource,
                            onClick = { onPick(swatch) },
                        ),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        LumenTextField(
            value = text,
            onValueChange = { raw ->
                text = raw
                parseArgb(raw)?.let(onPick)
            },
            placeholder = "#RRGGBB",
            modifier = Modifier.width(120.dp),
        )
    }
}

@Composable
private fun PercentSliderRow(
    label: String,
    value: Float,
    valueLabel: String,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = LumenType.BodyText,
            color = LumenColors.TextMuted,
            modifier = Modifier.width(118.dp),
        )
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = LumenColors.Mint,
                activeTrackColor = LumenColors.MintDeep,
                inactiveTrackColor = LumenColors.Track,
            ),
        )
        Text(
            valueLabel,
            style = LumenType.Path.copy(color = LumenColors.Mint),
            modifier = Modifier.width(76.dp),
        )
    }
}

private val accentSwatches = listOf(
    0xFF7DF0C4, // the shipped mint
    0xFF7DA2FF,
    0xFFA9A2FF,
    0xFFFF5FD2,
    0xFF9BE07A,
    0xFFFFCF7A,
    0xFFFF8F9C,
    0xFF8FE8FF,
    0xFFFFFFFF,
    0xFFB8C0D4,
)

private val surfaceSwatches = listOf(
    0xFF060810, 0xFF0B0D11, 0xFF10131A, 0xFF141821, 0xFF1B2030, 0xFF262C3A,
    0xFF3A4A6B, 0xFF6B7A99, 0xFFEDF0F5, 0xFFFFFFFF,
)

private fun formatArgb(argb: Long): String = "#%06X".format(argb and 0xFFFFFF)

private fun parseArgb(raw: String): Long? {
    val cleaned = raw.trim().removePrefix("#")
    if (cleaned.length != 6) return null
    val value = cleaned.toLongOrNull(16) ?: return null
    return 0xFF000000L or value
}
