package com.lumen.launcher.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lumen.launcher.content.ContentType
import com.lumen.launcher.instances.DiscoveredExternalProfile
import com.lumen.launcher.instances.ExternalLauncherKind
import com.lumen.launcher.instances.Instance
import com.lumen.launcher.instances.JvmPreset
import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.mods.OptimizationPreset
import com.lumen.launcher.ui.AppState
import com.lumen.launcher.ui.components.LumenButton
import com.lumen.launcher.ui.components.LumenChip
import com.lumen.launcher.ui.components.LumenIndeterminateBar
import com.lumen.launcher.ui.components.LumenPill
import com.lumen.launcher.ui.components.LumenProgressBar
import com.lumen.launcher.ui.components.LumenSwitch
import com.lumen.launcher.ui.components.PillTone
import com.lumen.launcher.ui.components.TactileTextAction
import com.lumen.launcher.updater.UpdateStage
import com.lumen.launcher.ui.components.pressScale
import com.lumen.launcher.ui.components.pressSpec
import com.lumen.launcher.ui.components.screenTransitionMillis
import com.lumen.launcher.ui.components.tactileSpec
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenDimens
import com.lumen.launcher.ui.theme.LumenType
import com.lumen.launcher.versions.VersionChannel

/**
 * A dimmed modal over the whole window. Lumen has no OS-native dialogs: every decision the
 * launcher asks for is a card in its own visual language, which keeps the design coherent and
 * makes keyboard focus tractable (the scrim closes on click-away).
 */
@Composable
fun LumenDialog(
    onDismiss: () -> Unit,
    width: androidx.compose.ui.unit.Dp = 560.dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(screenTransitionMillis)) +
            scaleIn(tween(screenTransitionMillis), initialScale = 0.96f),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xB3000000))
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .width(width)
                    .heightIn(max = 640.dp)
                    .clip(LumenDimens.CardShape)
                    .background(LumenColors.Panel)
                    .border(1.dp, LumenColors.Stroke2, LumenDimens.CardShape)
                    .clickable(
                        enabled = false,
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = {},
                    ),
            ) {
                content()
            }
        }
    }
}

/**
 * Titled variant of [LumenDialog]: a heading, a scrollable body and a fixed action row.
 *
 * Used by the dialogs that ask a real question (optional dependencies, confirmations):
 * the body can scroll past a long list while the buttons stay reachable, which is what the
 * plain [LumenDialog]'s raw `content` slot cannot promise.
 */
@Composable
fun LumenTitledDialog(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    width: androidx.compose.ui.unit.Dp = 620.dp,
    actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    LumenDialog(onDismiss = onDismiss, width = width, modifier = modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(LumenColors.Panel)
                .padding(22.dp),
        ) {
            Text(title, style = LumenType.SectionTitle, color = LumenColors.Text)
            Spacer(Modifier.height(14.dp))
            content()
            if (actions != {}) {
                Spacer(Modifier.height(18.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actions()
                }
            }
        }
    }
}
@Composable
fun LumenTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minHeight: Dp = 0.dp,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onSubmit: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (focused) LumenColors.Mint else LumenColors.Stroke,
        animationSpec = tactileSpec(140),
        label = "input-border",
    )
    Box(
        modifier
            .fillMaxWidth()
            .then(if (minHeight > 0.dp) Modifier.heightIn(min = minHeight) else Modifier)
            .clip(RoundedCornerShape(LumenDimens.InputRadius))
            .background(LumenColors.MonoBackground)
            .border(
                if (focused) 2.dp else 1.dp,
                borderColor,
                RoundedCornerShape(LumenDimens.InputRadius),
            )
            .onFocusChanged { focused = it.isFocused }
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (value.isEmpty()) {
            Text(placeholder, style = LumenType.BodyText, color = LumenColors.TextMuted2)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = LumenType.BodyText.copy(color = LumenColors.Text),
            cursorBrush = SolidColor(LumenColors.Mint),
            singleLine = singleLine,
            visualTransformation = visualTransformation,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (singleLine && onSubmit != null) {
                        Modifier.onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown &&
                                (event.key == Key.Enter || event.key == Key.NumPadEnter)
                            ) {
                                onSubmit()
                                true
                            } else {
                                false
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        )
    }
}

/**
 * Create an instance: name, game version, optional loader. The version list is the real
 * Mojang manifest, so the dialog shows exactly what the launcher can actually install.
 */
@Composable
fun CreateInstanceDialog(
    state: AppState,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var versionId by remember { mutableStateOf(state.versions.firstOrNull()?.id.orEmpty()) }
    var channel by remember { mutableStateOf(VersionChannel.RELEASE) }
    var loader by remember { mutableStateOf<LoaderKind?>(null) }
    var selectedPreset by remember { mutableStateOf<OptimizationPreset?>(null) }

    val listed = remember(state.versions, channel) {
        state.versions.filter { it.channel == channel }.take(60)
    }

    LumenDialog(onDismiss = onDismiss, width = 640.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(26.dp),
        ) {
            Text(state.strings.newInstance, style = LumenType.ScreenTitle, color = LumenColors.Text)
            Spacer(Modifier.height(4.dp))
            Text(
                state.strings.instanceDescription,
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
            )

            Spacer(Modifier.height(20.dp))
            FieldLabel(state.strings.name)
            LumenTextField(name, { name = it }, state.strings.exampleInstanceName)

            Spacer(Modifier.height(18.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FieldLabel(state.strings.versionLabel, inline = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LumenChip(
                        text = state.strings.all,
                        selected = channel == VersionChannel.RELEASE,
                        onClick = { channel = VersionChannel.RELEASE },
                    )
                    LumenChip(
                        text = state.strings.snapshots,
                        selected = channel == VersionChannel.SNAPSHOT,
                        onClick = { channel = VersionChannel.SNAPSHOT },
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 152.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(LumenColors.MonoBackground)
                    .border(1.dp, LumenColors.Stroke, RoundedCornerShape(12.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(6.dp),
            ) {
                if (state.versionsLoading) {
                    Text(
                        state.strings.loadingVersions,
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                if (listed.isEmpty() && !state.versionsLoading) {
                    Text(
                        state.versionsError ?: state.strings.noVersions,
                        style = LumenType.Caption,
                        color = LumenColors.Rose,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                listed.forEach { entry ->
                    VersionRow(
                        id = entry.id,
                        type = entry.type,
                        selected = entry.id == versionId,
                        onClick = { versionId = entry.id },
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            FieldLabel(state.strings.loader)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LumenChip(
                    text = state.strings.noLoader,
                    selected = loader == null,
                    onClick = {
                        loader = null
                        selectedPreset = null
                    },
                )
                LoaderKind.entries.forEach { kind ->
                    LumenChip(
                        text = kind.displayName,
                        selected = loader == kind,
                        onClick = { loader = kind },
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            FieldLabel(Localization.tr("preset.sectionTitle"))
            OptimizationPresetsRow(
                selectedPreset = selectedPreset,
                enabled = true,
                onSelect = { preset ->
                    selectedPreset = if (selectedPreset == preset) null else preset
                    if (selectedPreset != null && loader == null) {
                        loader = LoaderKind.FABRIC
                    }
                },
            )

            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                LumenButton(state.strings.cancel, onDismiss, primary = false)
                Spacer(Modifier.width(10.dp))
                LumenButton(
                    text = state.strings.create,
                    onClick = {
                        state.createInstance(name, versionId, loader, null, selectedPreset)
                        onDismiss()
                    },
                    enabled = name.isNotBlank() && versionId.isNotBlank(),
                    snowCap = true,
                )
            }
        }
    }
}

/** Three one-click optimization preset cards shared by instance creation and editing. */
@Composable
fun OptimizationPresetsRow(
    selectedPreset: OptimizationPreset?,
    enabled: Boolean,
    onSelect: (OptimizationPreset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries = listOf(
        Triple(OptimizationPreset.LOW_END_PC, "preset.lowEnd.title", "preset.lowEnd.desc"),
        Triple(OptimizationPreset.BEAUTIFUL_GRAPHICS, "preset.graphics.title", "preset.graphics.desc"),
        Triple(OptimizationPreset.PVP, "preset.pvp.title", "preset.pvp.desc"),
    )
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for ((preset, titleKey, descKey) in entries) {
            val selected = selectedPreset == preset
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val pressed by interaction.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (enabled && pressed) 0.97f else 1f,
                animationSpec = pressSpec(),
                label = "preset-card-scale",
            )
            val fill by animateColorAsState(
                targetValue = when {
                    selected -> LumenColors.Mint.copy(alpha = 0.16f)
                    enabled && hovered -> LumenColors.FillHigh
                    else -> LumenColors.FillLow
                },
                animationSpec = tactileSpec(140),
                label = "preset-card-fill",
            )
            val border by animateColorAsState(
                targetValue = when {
                    selected -> LumenColors.Mint.copy(alpha = 0.72f)
                    enabled && hovered -> LumenColors.Mint.copy(alpha = 0.35f)
                    else -> LumenColors.Stroke
                },
                animationSpec = tactileSpec(140),
                label = "preset-card-border",
            )
            Column(
                Modifier
                    .weight(1f)
                    .pressScale(scale)
                    .clip(RoundedCornerShape(12.dp))
                    .background(fill)
                    .border(1.dp, border, RoundedCornerShape(12.dp))
                    .hoverable(interactionSource = interaction, enabled = enabled)
                    .clickable(
                        enabled = enabled,
                        indication = null,
                        interactionSource = interaction,
                        onClick = { onSelect(preset) },
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = Localization.tr(titleKey),
                    style = LumenType.BodyStrong,
                    color = if (selected) LumenColors.MintBright else LumenColors.Text,
                    maxLines = 1,
                )
                Text(
                    text = Localization.tr(descKey),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun FieldLabel(text: String, inline: Boolean = false) {
    Text(
        text,
        style = LumenType.Crumb,
        color = LumenColors.TextMuted2,
        modifier = if (inline) Modifier else Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun VersionRow(id: String, type: String, selected: Boolean, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = pressSpec(),
        label = "version-press",
    )
    val fill by animateColorAsState(
        targetValue = when {
            selected -> LumenColors.Mint.copy(alpha = 0.10f)
            hovered -> LumenColors.FillLow
            else -> Color.Transparent
        },
        animationSpec = tactileSpec(140),
        label = "version-fill",
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) LumenColors.Mint else LumenColors.Text,
        animationSpec = tactileSpec(140),
        label = "version-label",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .pressScale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(fill)
            .hoverable(interactionSource = interactionSource)
            .clickable(
                indication = null,
                interactionSource = interactionSource,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            id,
            style = LumenType.BodyStrong.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = labelColor,
        )
        Spacer(Modifier.width(10.dp))
        if (type != "release") {
            Text(
                text = if (type == "snapshot") Localization.tr("dialog.snapshotKind") else type,
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
            )
        }
        Spacer(Modifier.weight(1f))
        if (selected) Box(Modifier.size(6.dp).background(LumenColors.Mint, androidx.compose.foundation.shape.CircleShape))
    }
}

/** "Play mode" dialog: the version chip in the hero opens this instance overview card. */
@Composable
fun PlayModeDialog(
    state: AppState,
    instance: Instance,
    onDismiss: () -> Unit,
) {
    val worlds = remember(instance.id) { state.worlds() }
    val shaders = state.installedOf(ContentType.SHADER)
    val resourcePacks = state.installedOf(ContentType.RESOURCEPACK)
    var packTab by remember { mutableStateOf(0) }

    LumenDialog(onDismiss = onDismiss, width = 540.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(26.dp),
        ) {
            Text(instance.name, style = LumenType.ScreenTitle, color = LumenColors.Text)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LumenPill(text = instance.versionId, tone = PillTone.Mint, showDot = true)
                instance.loaderKind?.let { LumenPill(text = it.displayName, tone = PillTone.Lavender) }
                LumenPill(text = "${instance.memoryMb} ${Localization.tr("unit.mb")}", tone = PillTone.Neutral)
            }

            Spacer(Modifier.height(18.dp))
            Text(Localization.tr("instanceContent.cardTitle"), style = LumenType.SectionTitle, color = LumenColors.Text)
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LumenChip(
                    text = Localization.format("instanceContent.shadersTab", shaders.size),
                    selected = packTab == 0,
                    onClick = { packTab = 0 },
                )
                LumenChip(
                    text = Localization.format("instanceContent.resourcepacksTab", resourcePacks.size),
                    selected = packTab == 1,
                    onClick = { packTab = 1 },
                )
                Spacer(Modifier.weight(1f))
                TactileTextAction(
                    text = state.strings.openFolder,
                    style = LumenType.Caption,
                    color = LumenColors.Mint,
                    hoverColor = LumenColors.MintBright,
                    onClick = {
                        state.openContentFolder(
                            if (packTab == 0) ContentType.SHADER else ContentType.RESOURCEPACK,
                        )
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
            val activePacks = if (packTab == 0) shaders else resourcePacks
            if (activePacks.isEmpty()) {
                Text(
                    text = if (packTab == 0) {
                        Localization.tr("instanceContent.emptyShaders")
                    } else {
                        Localization.tr("instanceContent.emptyResourcepacks")
                    },
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            } else {
                activePacks.take(6).forEach { pack ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = pack.title,
                            style = LumenType.BodyText,
                            color = LumenColors.Text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(10.dp))
                        TactileTextAction(
                            text = state.strings.delete,
                            style = LumenType.Caption,
                            color = LumenColors.Rose,
                            hoverColor = LumenColors.Text,
                            onClick = { state.removeContent(pack) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(Localization.tr("dialog.worlds"), style = LumenType.SectionTitle, color = LumenColors.Text)
            Spacer(Modifier.height(8.dp))
            if (worlds.isEmpty()) {
                Text(Localization.tr("dialog.noWorlds"), style = LumenType.Caption, color = LumenColors.TextMuted2)
            } else {
                worlds.take(5).forEach { world ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(world.name, style = LumenType.BodyText, color = LumenColors.Text)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${world.sizeBytes / (1024 * 1024)} ${Localization.tr("unit.mb")}",
                            style = LumenType.Caption,
                            color = LumenColors.TextMuted2,
                        )
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                LumenButton(
                    text = Localization.tr("clone.shortButton"),
                    onClick = {
                        onDismiss()
                        state.openCloneInstanceDialog(instance.id)
                    },
                    primary = false,
                )
                Spacer(Modifier.width(10.dp))
                LumenButton(Localization.tr("dialog.backup"), { state.backupNow(); onDismiss() }, primary = false)
                Spacer(Modifier.width(10.dp))
                LumenButton(state.strings.play, { state.play(instance); onDismiss() }, snowCap = true)
            }
        }
    }
}

/**
 * Interactive launcher update modal showing changelog, SHA-256 verification status, download
 * progress (% and MB), cancellation, and manual browser download fallback.
 */
@Composable
fun UpdateDialog(
    state: AppState,
    onDismiss: () -> Unit,
) {
    val manifest = state.availableUpdate ?: return
    val progress = state.updateProgress
    val activeTransfer = progress != null &&
        (progress.stage == UpdateStage.DOWNLOADING || progress.stage == UpdateStage.VERIFYING)

    LumenTitledDialog(
        title = Localization.format("update.availableTitle", manifest.version),
        onDismiss = { if (!activeTransfer) onDismiss() },
        width = 620.dp,
        actions = {
            if (activeTransfer) {
                LumenButton(
                    text = state.strings.cancel,
                    onClick = state::cancelUpdateDownload,
                    primary = false,
                )
            } else {
                LumenButton(
                    text = Localization.tr("update.updateNow"),
                    onClick = state::startUpdateDownload,
                    snowCap = true,
                )
                LumenButton(
                    text = Localization.tr("update.remindLater"),
                    onClick = state::remindUpdateLater,
                    primary = false,
                )
                LumenButton(
                    text = Localization.tr("update.downloadBrowser"),
                    onClick = state::openUpdateInBrowser,
                    primary = false,
                )
            }
        },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LumenPill(
                text = if (manifest.prerelease) {
                    Localization.tr("update.channelBeta")
                } else {
                    Localization.tr("update.channelStable")
                },
                tone = if (manifest.prerelease) PillTone.Amber else PillTone.Mint,
                showDot = true,
            )
            if (manifest.sha256.isNotBlank()) {
                LumenPill(
                    text = Localization.tr("update.sha256Badge"),
                    tone = PillTone.Mint,
                )
            }
            if (manifest.size > 0) {
                Text(
                    text = formatUpdateMb(manifest.size),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Text(
            text = Localization.tr("update.whatsNew"),
            style = LumenType.BodyStrong,
            color = LumenColors.Text,
        )
        Spacer(Modifier.height(6.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 80.dp, max = 240.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(LumenColors.MonoBackground)
                .border(1.dp, LumenColors.Stroke, RoundedCornerShape(12.dp))
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
        ) {
            Text(
                text = manifest.notes.ifBlank { Localization.tr("update.noNotes") },
                style = LumenType.BodyText,
                color = LumenColors.TextMuted,
            )
        }

        if (progress != null) {
            Spacer(Modifier.height(14.dp))
            val label = when (progress.stage) {
                UpdateStage.DOWNLOADING -> if (progress.total > 0) {
                    Localization.format(
                        "update.downloading",
                        (progress.fraction * 100f).toInt().coerceIn(0, 100),
                        formatUpdateMb(progress.received),
                        formatUpdateMb(progress.total),
                    )
                } else {
                    Localization.format("update.downloadingUnknown", formatUpdateMb(progress.received))
                }
                UpdateStage.VERIFYING -> Localization.tr("update.verifying")
                UpdateStage.READY -> Localization.tr("update.installing")
                UpdateStage.FAILED -> state.updateStatusText ?: Localization.tr("update.errorGeneric")
                else -> Localization.tr("update.checking")
            }
            Text(
                text = label,
                style = LumenType.Caption,
                color = if (progress.stage == UpdateStage.FAILED) LumenColors.Rose else LumenColors.Mint,
            )
            Spacer(Modifier.height(8.dp))
            when {
                progress.stage == UpdateStage.DOWNLOADING && progress.total > 0 ->
                    LumenProgressBar(progress.fraction)
                progress.stage == UpdateStage.DOWNLOADING || progress.stage == UpdateStage.VERIFYING ->
                    LumenIndeterminateBar()
                else -> Unit
            }
        }
    }
}

internal fun formatUpdateMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(java.util.Locale.US, "%.1f MB", mb)
}

/** Modal dialog that builds a sanitized manifest for the active instance and displays its `LMN-XXXX` code. */
@Composable
fun ShareModpackDialog(state: AppState, onDismiss: () -> Unit) {
    val instance = state.selectedInstance
    val result = state.sharedPackResult

    LumenTitledDialog(
        title = Localization.tr("share.dialogTitle"),
        onDismiss = onDismiss,
        width = 520.dp,
        actions = {
            if (result != null) {
                LumenButton(
                    text = Localization.tr("share.copyCode"),
                    onClick = { state.copyShareCodeToClipboard(result.shared.code) },
                    snowCap = true,
                )
            } else {
                LumenButton(
                    text = if (state.shareBusy) {
                        Localization.tr("share.generating")
                    } else {
                        Localization.tr("share.generate")
                    },
                    onClick = state::generateShareCode,
                    enabled = instance != null && !state.shareBusy,
                    snowCap = true,
                )
            }
            LumenButton(
                text = state.strings.close,
                onClick = onDismiss,
                primary = false,
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (instance != null) {
                Text(
                    Localization.format(
                        "share.instanceSummary",
                        instance.name,
                        instance.loaderKind?.displayName ?: "Vanilla",
                        instance.gameVersion.ifBlank { instance.versionId },
                    ),
                    style = LumenType.BodyStrong,
                    color = LumenColors.Text,
                )
            }
            Text(
                Localization.tr("share.dialogSubtitle"),
                style = LumenType.Caption,
                color = LumenColors.TextMuted,
            )
            if (state.shareBusy) {
                LumenIndeterminateBar()
            }
            state.shareError?.let { err ->
                Text(err, style = LumenType.Caption, color = LumenColors.Rose)
            }
            if (result != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(LumenColors.MonoBackground)
                        .border(1.dp, LumenColors.Mint.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        Localization.tr("share.codeReadyLabel"),
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted,
                    )
                    Text(
                        result.shared.code,
                        style = LumenType.ScreenTitle.copy(fontWeight = FontWeight.Bold),
                        color = LumenColors.MintBright,
                    )
                    Text(
                        Localization.format("share.modsIncluded", result.shared.manifest.mods.size),
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted2,
                    )
                }
                if (result.omittedLocalMods.isNotEmpty()) {
                    Text(
                        Localization.format(
                            "share.omittedLocal",
                            result.omittedLocalMods.take(5).joinToString(", "),
                        ),
                        style = LumenType.Caption,
                        color = LumenColors.Amber,
                    )
                }
            }
        }
    }
}

/** Modal dialog for importing a shared modpack from an `LMN-XXXX` code. */
@Composable
fun ImportSharedModpackDialog(state: AppState, onDismiss: () -> Unit) {
    var codeText by remember { mutableStateOf("") }
    var nameOverride by remember { mutableStateOf("") }
    val summary = state.importShareSummary

    LumenTitledDialog(
        title = Localization.tr("share.importTitle"),
        onDismiss = onDismiss,
        width = 520.dp,
        actions = {
            if (summary == null) {
                LumenButton(
                    text = if (state.importShareBusy) {
                        Localization.tr("share.importing")
                    } else {
                        Localization.tr("share.importAction")
                    },
                    onClick = { state.importModpackByCode(codeText, nameOverride) },
                    enabled = codeText.isNotBlank() && !state.importShareBusy,
                    snowCap = true,
                )
            }
            LumenButton(
                text = state.strings.close,
                onClick = onDismiss,
                primary = false,
                enabled = !state.importShareBusy,
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                Localization.tr("share.importSubtitle"),
                style = LumenType.Caption,
                color = LumenColors.TextMuted,
            )
            if (summary == null) {
                LumenTextField(
                    value = codeText,
                    onValueChange = { codeText = it.uppercase() },
                    placeholder = Localization.tr("share.codePlaceholder"),
                    onSubmit = {
                        if (codeText.isNotBlank() && !state.importShareBusy) {
                            state.importModpackByCode(codeText, nameOverride)
                        }
                    },
                )
                LumenTextField(
                    value = nameOverride,
                    onValueChange = { nameOverride = it },
                    placeholder = Localization.tr("share.customNamePlaceholder"),
                )
            }
            if (state.importShareBusy) {
                LumenIndeterminateBar()
                state.importShareStageText?.let { stage ->
                    Text(stage, style = LumenType.Caption, color = LumenColors.Mint)
                }
            }
            state.importShareError?.let { err ->
                Text(err, style = LumenType.Caption, color = LumenColors.Rose)
            }
            if (summary != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(LumenColors.MonoBackground)
                        .border(1.dp, LumenColors.Mint.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        Localization.format(
                            "share.importResultTitle",
                            summary.instance.name,
                            summary.code,
                        ),
                        style = LumenType.BodyStrong,
                        color = LumenColors.Text,
                    )
                    Text(
                        Localization.format("share.importInstalledCount", summary.installedMods.size),
                        style = LumenType.Caption,
                        color = LumenColors.Mint,
                    )
                    if (summary.skippedMods.isNotEmpty()) {
                        Text(
                            Localization.format(
                                "share.importSkippedList",
                                summary.skippedMods.take(8).joinToString(", "),
                            ),
                            style = LumenType.Caption,
                            color = LumenColors.Amber,
                        )
                    }
                }
            }
        }
    }
}

/** Modal dialog for previewing and applying author updates to an imported Lumen Share instance. */
@Composable
fun ShareSyncDialog(state: AppState, onDismiss: () -> Unit) {
    val diff = state.shareSyncDiff
    val summary = state.shareSyncSummary

    LumenTitledDialog(
        title = Localization.tr("share.syncDialogTitle"),
        onDismiss = onDismiss,
        width = 560.dp,
        actions = {
            if (summary == null && diff != null && diff.hasChanges) {
                LumenButton(
                    text = if (state.shareSyncBusy) {
                        Localization.tr("share.syncing")
                    } else {
                        Localization.tr("share.syncConfirmButton")
                    },
                    onClick = state::confirmShareSync,
                    enabled = !state.shareSyncBusy && !state.shareSyncChecking,
                    snowCap = true,
                )
            }
            LumenButton(
                text = state.strings.close,
                onClick = onDismiss,
                primary = false,
                enabled = !state.shareSyncBusy,
            )
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.shareSyncChecking) {
                LumenIndeterminateBar()
                Text(
                    Localization.tr("share.syncChecking"),
                    style = LumenType.Caption,
                    color = LumenColors.Mint,
                )
            }

            state.shareSyncError?.let { err ->
                Text(err, style = LumenType.Caption, color = LumenColors.Rose)
            }

            if (state.shareSyncBusy) {
                LumenIndeterminateBar()
                state.shareSyncStageText?.let { stage ->
                    Text(stage, style = LumenType.Caption, color = LumenColors.Mint)
                }
            }

            if (summary != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(LumenColors.MonoBackground)
                        .border(1.dp, LumenColors.Mint.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        Localization.format(
                            "share.syncDoneTitle",
                            summary.previousVersion,
                            summary.newVersion,
                        ),
                        style = LumenType.BodyStrong,
                        color = LumenColors.Text,
                    )
                    Text(
                        Localization.format(
                            "share.syncDoneStats",
                            summary.addedMods.size,
                            summary.removedMods.size,
                            summary.backedUpCount,
                        ),
                        style = LumenType.Caption,
                        color = LumenColors.Mint,
                    )
                    if (summary.skippedMods.isNotEmpty()) {
                        Text(
                            Localization.format(
                                "share.syncSkipped",
                                summary.skippedMods.take(8).joinToString(", "),
                            ),
                            style = LumenType.Caption,
                            color = LumenColors.Amber,
                        )
                    }
                }
            } else if (diff != null) {
                Text(
                    Localization.format(
                        "share.syncVersionCompare",
                        diff.code,
                        diff.localVersion,
                        diff.remoteVersion,
                    ),
                    style = LumenType.BodyStrong,
                    color = LumenColors.Text,
                )

                if (!diff.hasChanges) {
                    Text(
                        Localization.format("share.syncUpToDate", diff.remoteVersion),
                        style = LumenType.Caption,
                        color = LumenColors.Mint,
                    )
                } else {
                    if (diff.addedMods.isNotEmpty()) {
                        Text(
                            Localization.format("share.syncAddedHeader", diff.addedMods.size),
                            style = LumenType.Caption,
                            color = LumenColors.Mint,
                        )
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(LumenColors.MonoBackground)
                                .border(1.dp, LumenColors.Mint.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            diff.addedMods.take(25).forEach { mod ->
                                Text("+ ${mod.name}", style = LumenType.Caption, color = LumenColors.MintBright)
                            }
                        }
                    }

                    if (diff.updatedMods.isNotEmpty()) {
                        Text(
                            Localization.format("share.syncUpdatedHeader", diff.updatedMods.size),
                            style = LumenType.Caption,
                            color = LumenColors.Lavender,
                        )
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(LumenColors.MonoBackground)
                                .border(1.dp, LumenColors.Lavender.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            diff.updatedMods.take(25).forEach { mod ->
                                Text("~ ${mod.name}", style = LumenType.Caption, color = LumenColors.Lavender)
                            }
                        }
                    }

                    if (diff.removedMods.isNotEmpty()) {
                        Text(
                            Localization.format("share.syncRemovedHeader", diff.removedMods.size),
                            style = LumenType.Caption,
                            color = LumenColors.Rose,
                        )
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(LumenColors.MonoBackground)
                                .border(1.dp, LumenColors.Rose.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            diff.removedMods.take(25).forEach { mod ->
                                Text("- ${mod.title}", style = LumenType.Caption, color = LumenColors.Rose)
                            }
                        }
                    }

                    Text(
                        Localization.tr("share.syncBackupHint"),
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted2,
                    )
                }
            }
        }
    }
}

/**
 * Background instance cloning dialog with customizable copy name and opt-in `saves/` world copying
 * (unchecked by default to avoid duplicating gigabytes of world data).
 */
@Composable
fun CloneInstanceDialog(
    state: AppState,
    onDismiss: () -> Unit,
) {
    val target = state.cloneDialogTarget ?: return
    var newName by remember(target.id, state.cloneSuggestedName) {
        mutableStateOf(state.cloneSuggestedName)
    }
    var includeSaves by remember(target.id) { mutableStateOf(false) }

    LumenTitledDialog(
        title = Localization.tr("clone.dialogTitle"),
        onDismiss = { if (!state.cloneBusy) onDismiss() },
        width = 520.dp,
        actions = {
            LumenButton(
                text = if (state.cloneBusy) {
                    Localization.format("clone.cloningProgress", state.cloneCopiedFiles)
                } else {
                    Localization.tr("clone.action")
                },
                onClick = { state.startCloneInstance(newName, includeSaves) },
                enabled = newName.isNotBlank() && !state.cloneBusy,
                snowCap = true,
            )
            LumenButton(
                text = state.strings.cancel,
                onClick = state::cancelCloneInstance,
                primary = false,
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = Localization.format("clone.dialogSubtitle", target.name),
                style = LumenType.Caption,
                color = LumenColors.TextMuted,
            )
            FieldLabel(Localization.tr("clone.newNameLabel"))
            LumenTextField(
                value = newName,
                onValueChange = { newName = it },
                placeholder = Localization.tr("clone.newNamePlaceholder"),
                onSubmit = {
                    if (newName.isNotBlank() && !state.cloneBusy) {
                        state.startCloneInstance(newName, includeSaves)
                    }
                },
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(LumenColors.FillLow)
                    .border(1.dp, LumenColors.Stroke, RoundedCornerShape(12.dp))
                    .clickable(enabled = !state.cloneBusy) { includeSaves = !includeSaves }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LumenSwitch(
                    checked = includeSaves,
                    onCheckedChange = { includeSaves = it },
                    enabled = !state.cloneBusy,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = Localization.tr("clone.includeSaves"),
                        style = LumenType.BodyStrong,
                        color = LumenColors.Text,
                    )
                    Text(
                        text = Localization.tr("clone.includeSavesHint"),
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted2,
                    )
                    if (state.cloneSavesSizeMb > 0L) {
                        Text(
                            text = Localization.format("clone.includeSavesSize", state.cloneSavesSizeMb),
                            style = LumenType.Caption,
                            color = LumenColors.Amber,
                        )
                    }
                }
            }
            if (state.cloneBusy) {
                LumenIndeterminateBar(Modifier.fillMaxWidth())
                Text(
                    text = Localization.format("clone.cloningProgress", state.cloneCopiedFiles),
                    style = LumenType.Caption,
                    color = LumenColors.Mint,
                )
            }
            state.cloneError?.let { err ->
                Text(err, style = LumenType.Caption, color = LumenColors.Rose)
            }
        }
    }
}

/**
 * Shared 3-way JVM GC preset selector (`Standard`, `Aikar's G1GC`, `ZGC for Java 21+`) rendered on
 * both the global/instance Settings screen and inside [InstanceEditorDialog].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JvmPresetsSelector(
    selectedPreset: JvmPreset?,
    warningText: String?,
    onSelect: (JvmPreset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = listOf(
        JvmPreset.STANDARD to "jvmPreset.standard",
        JvmPreset.AIKAR_G1GC to "jvmPreset.aikar",
        JvmPreset.ZGC to "jvmPreset.zgc",
    )
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for ((preset, labelKey) in options) {
                LumenChip(
                    text = Localization.tr(labelKey),
                    selected = selectedPreset == preset,
                    onClick = { onSelect(preset) },
                )
            }
        }
        if (!warningText.isNullOrBlank()) {
            Text(
                text = warningText,
                style = LumenType.Caption,
                color = LumenColors.Amber,
            )
        }
    }
}

/**
 * Dialog for importing an existing instance from Official Launcher, Prism/MultiMC, Modrinth App,
 * TLauncher, or a manually chosen folder / `.mrpack` / `.zip` archive.
 */
@Composable
fun ExternalLauncherImportDialog(
    state: AppState,
    onDismiss: () -> Unit,
) {
    val selected = state.externalSelectedProfile
    var customName by remember(selected?.id) { mutableStateOf(selected?.name.orEmpty()) }
    var importMods by remember(selected?.id) { mutableStateOf(true) }
    var importConfig by remember(selected?.id) { mutableStateOf(true) }
    var importSaves by remember(selected?.id) { mutableStateOf(false) }

    LumenTitledDialog(
        title = Localization.tr("extImport.dialogTitle"),
        onDismiss = { if (!state.externalImportBusy) onDismiss() },
        width = 660.dp,
        actions = {
            LumenButton(
                text = Localization.tr("extImport.action"),
                onClick = {
                    if (selected != null) {
                        state.startExternalImport(
                            profile = selected,
                            customName = customName,
                            importMods = importMods,
                            importConfig = importConfig,
                            importSaves = importSaves,
                        )
                    }
                },
                enabled = selected != null &&
                    !state.externalImportBusy &&
                    (importMods || importConfig || importSaves),
                snowCap = true,
            )
            LumenButton(
                text = state.strings.cancel,
                onClick = state::cancelExternalImport,
                primary = false,
            )
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = Localization.tr("extImport.dialogSubtitle"),
                style = LumenType.Caption,
                color = LumenColors.TextMuted,
            )

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LumenButton(
                    text = Localization.tr("extImport.pickFolder"),
                    onClick = state::pickExternalImportFolder,
                    primary = false,
                    enabled = !state.externalImportBusy,
                    height = 34.dp,
                    textStyle = LumenType.Caption,
                )
                LumenButton(
                    text = Localization.tr("extImport.pickArchive"),
                    onClick = state::pickExternalImportArchive,
                    primary = false,
                    enabled = !state.externalImportBusy,
                    height = 34.dp,
                    textStyle = LumenType.Caption,
                )
                Spacer(Modifier.weight(1f))
                LumenButton(
                    text = Localization.tr("extImport.refresh"),
                    onClick = state::refreshExternalProfiles,
                    primary = false,
                    enabled = !state.externalDiscoveryLoading && !state.externalImportBusy,
                    height = 34.dp,
                    textStyle = LumenType.Caption,
                )
            }

            if (state.externalDiscoveryLoading) {
                LumenIndeterminateBar(Modifier.fillMaxWidth())
                Text(
                    text = Localization.tr("extImport.scanning"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted,
                )
            } else if (state.externalProfiles.isEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(LumenColors.MonoBackground)
                        .border(1.dp, LumenColors.Stroke, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                ) {
                    Text(
                        text = Localization.tr("extImport.emptyDetected"),
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted2,
                    )
                }
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 190.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(LumenColors.MonoBackground)
                        .border(1.dp, LumenColors.Stroke, RoundedCornerShape(12.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (profile in state.externalProfiles) {
                        val isSelected = selected?.id == profile.id
                        ExternalProfileRow(
                            profile = profile,
                            selected = isSelected,
                            enabled = !state.externalImportBusy,
                            onClick = { state.selectExternalProfile(profile) },
                        )
                    }
                }
            }

            if (selected != null) {
                FieldLabel(Localization.tr("extImport.nameLabel"))
                LumenTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    placeholder = Localization.tr("extImport.namePlaceholder"),
                )

                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(LumenColors.FillLow)
                        .border(1.dp, LumenColors.Stroke, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ImportOptionToggleRow(
                        label = Localization.tr("extImport.optionMods"),
                        checked = importMods,
                        enabled = !state.externalImportBusy,
                        onChange = { importMods = it },
                    )
                    ImportOptionToggleRow(
                        label = Localization.tr("extImport.optionConfig"),
                        checked = importConfig,
                        enabled = !state.externalImportBusy,
                        onChange = { importConfig = it },
                    )
                    val savesMb = selected.savesSizeBytes / (1024L * 1024L)
                    ImportOptionToggleRow(
                        label = Localization.tr("extImport.optionSaves"),
                        hint = if (savesMb > 0L) Localization.format("extImport.optionSavesSize", savesMb) else null,
                        checked = importSaves,
                        enabled = !state.externalImportBusy,
                        onChange = { importSaves = it },
                    )
                }
            }

            if (state.externalImportBusy) {
                val fraction = state.externalImportProgressFraction
                if (fraction != null) {
                    LumenProgressBar(fraction, Modifier.fillMaxWidth())
                } else {
                    LumenIndeterminateBar(Modifier.fillMaxWidth())
                }
                state.externalImportProgressText?.let { status ->
                    Text(status, style = LumenType.Caption, color = LumenColors.Mint)
                }
            }

            state.externalImportError?.let { err ->
                Text(err, style = LumenType.Caption, color = LumenColors.Rose)
            }
        }
    }
}

@Composable
private fun ExternalProfileRow(
    profile: DiscoveredExternalProfile,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val loaderLabel = profile.loaderKind?.displayName ?: Localization.tr("extImport.vanilla")
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) LumenColors.Mint.copy(alpha = 0.14f) else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) LumenColors.Mint.copy(alpha = 0.55f) else Color.Transparent,
                shape = RoundedCornerShape(9.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = profile.name,
                style = LumenType.BodyStrong,
                color = if (selected) LumenColors.MintBright else LumenColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = Localization.format("extImport.profileMeta", profile.gameVersion, loaderLabel, profile.modsCount),
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        LumenPill(
            text = externalSourceLabel(profile.source),
            tone = when (profile.source) {
                ExternalLauncherKind.MODRINTH_APP, ExternalLauncherKind.ARCHIVE_MRPACK -> PillTone.Mint
                ExternalLauncherKind.PRISM_MULTIMC -> PillTone.Lavender
                ExternalLauncherKind.TLAUNCHER -> PillTone.Amber
                else -> PillTone.Neutral
            },
        )
    }
}

@Composable
private fun ImportOptionToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
    hint: String? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LumenSwitch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
        )
        Column(Modifier.weight(1f)) {
            Text(label, style = LumenType.BodyText, color = LumenColors.Text)
            if (!hint.isNullOrBlank()) {
                Text(hint, style = LumenType.Caption, color = LumenColors.Amber)
            }
        }
    }
}

private fun externalSourceLabel(source: ExternalLauncherKind): String = when (source) {
    ExternalLauncherKind.OFFICIAL -> Localization.tr("extImport.sourceOfficial")
    ExternalLauncherKind.PRISM_MULTIMC -> Localization.tr("extImport.sourcePrism")
    ExternalLauncherKind.MODRINTH_APP -> Localization.tr("extImport.sourceModrinth")
    ExternalLauncherKind.TLAUNCHER -> Localization.tr("extImport.sourceTLauncher")
    ExternalLauncherKind.CUSTOM_FOLDER -> Localization.tr("extImport.sourceCustomFolder")
    ExternalLauncherKind.ARCHIVE_MRPACK -> Localization.tr("extImport.sourceMrpack")
    ExternalLauncherKind.ARCHIVE_ZIP -> Localization.tr("extImport.sourceZip")
}