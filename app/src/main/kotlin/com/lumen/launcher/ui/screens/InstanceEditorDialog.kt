package com.lumen.launcher.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.lumen.launcher.instances.InstanceStatus
import com.lumen.launcher.instances.WindowSize
import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.ui.AppState
import com.lumen.launcher.ui.JavaMode
import com.lumen.launcher.ui.components.LumenButton
import com.lumen.launcher.ui.components.LumenChip
import com.lumen.launcher.ui.components.LumenIndeterminateBar
import com.lumen.launcher.ui.components.LumenPill
import com.lumen.launcher.ui.components.PillTone
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenType

/** Edit an existing build without touching the database or the network from the dialog. */
@Composable
fun InstanceEditorDialog(state: AppState) {
    val editor = state.instanceEditor ?: return
    val draft = editor.draft
    val range = state.memoryRange
    val strings = state.strings

    fun update(transform: (com.lumen.launcher.ui.InstanceEditorDraft) -> com.lumen.launcher.ui.InstanceEditorDraft) {
        state.updateInstanceDraft(transform)
    }

    LaunchedEffect(draft.gameVersion, draft.loaderKind) {
        state.loadLoaderVersions(draft.loaderKind, draft.gameVersion)
    }

    LumenTitledDialog(
        title = strings.editInstance,
        onDismiss = state::closeInstanceEditor,
        width = 680.dp,
        actions = {
            if (editor.status is InstanceStatus.NotInstalled && !editor.installing) {
                LumenButton(
                    strings.repeatInstall,
                    { state.repeatInstanceInstall(editor.instanceId) },
                    primary = false,
                )
            }
            LumenButton(
                text = Localization.tr("clone.shortButton"),
                onClick = {
                    val targetId = editor.instanceId
                    state.closeInstanceEditor()
                    state.openCloneInstanceDialog(targetId)
                },
                primary = false,
            )
            LumenButton(strings.rollbackTarget, { state.rollbackInstanceTarget(editor.instanceId) }, primary = false)
            LumenButton(strings.cancel, state::closeInstanceEditor, primary = false)
            if (editor.targetChanged && editor.complete) {
                LumenButton(
                    strings.saveOnly,
                    { state.saveInstanceEditor(alsoInstall = false) },
                    primary = false,
                )
            }
            LumenButton(
                text = if (editor.targetChanged) strings.saveAndInstall else strings.save,
                onClick = { state.saveInstanceEditor(alsoInstall = editor.targetChanged) },
                enabled = editor.complete && !editor.installing && draft.name.isNotBlank(),
            )
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 440.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            EditorLabel(strings.name)
            LumenTextField(draft.name, { value -> update { it.copy(name = value) } }, strings.instanceName)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LumenButton(strings.chooseIcon, state::pickInstanceEditorIcon, primary = false)
                LumenButton(
                    strings.removeIcon,
                    state::clearInstanceEditorIcon,
                    primary = false,
                    enabled = draft.iconSource != null || draft.iconCleared,
                )
            }
            Spacer(Modifier.height(16.dp))

            EditorLabel(strings.versionLabel)
            VersionList(
                versions = state.versions,
                selected = draft.gameVersion,
                onSelect = { value -> update { it.copy(gameVersion = value, loaderVersion = null) } },
            )
            Spacer(Modifier.height(16.dp))

            EditorLabel(strings.loader)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LumenChip(
                    text = strings.noLoader,
                    selected = draft.loaderKind == null,
                    onClick = { update { it.copy(loaderKind = null, loaderVersion = null) } },
                )
                LoaderKind.entries.forEach { kind ->
                    LumenChip(
                        text = kind.displayName,
                        selected = draft.loaderKind == kind,
                        onClick = { update { it.copy(loaderKind = kind, loaderVersion = null) } },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            if (draft.loaderKind == null) {
                Text(
                    strings.noLoaderHint,
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            } else if (editor.loaderVersionsLoading) {
                Text(strings.loadingLoaderVersions, style = LumenType.Caption, color = LumenColors.TextMuted)
            } else if (editor.loaderVersions.isEmpty()) {
                Text(
                    strings.noLoaderVersions,
                    style = LumenType.Caption,
                    color = LumenColors.Amber,
                )
            } else {
                editor.loaderVersions.take(12).forEach { build ->
                    val selected = build.loaderVersion == draft.loaderVersion
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) LumenColors.MintDim.copy(alpha = 0.35f) else Color.Transparent)
                            .clickable { update { draft.copy(loaderVersion = build.loaderVersion) } }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            build.displayName + if (build.stable) strings.recommended else strings.unstable,
                            style = LumenType.BodyText,
                            color = if (selected) LumenColors.Mint else LumenColors.Text,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            EditorLabel(Localization.tr("preset.sectionTitle"))
            OptimizationPresetsRow(
                selectedPreset = null,
                enabled = !state.presetApplying && !editor.installing,
                onSelect = state::applyOptimizationPresetFromEditor,
            )
            if (state.presetApplying || !state.presetStatusText.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                if (state.presetApplying) {
                    LumenIndeterminateBar(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                }
                state.presetStatusText?.let { status ->
                    Text(status, style = LumenType.Caption, color = LumenColors.TextMuted)
                }
            }
            Spacer(Modifier.height(16.dp))

            val editorMemoryRec = state.editorMemoryRecommendation()
            EditorLabel(strings.memory)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(
                    value = draft.memoryMb.toFloat().coerceIn(range.first.toFloat(), range.last.toFloat()),
                    onValueChange = { raw ->
                        val mb = ((raw / 512).toInt() * 512).coerceIn(range.first, range.last)
                        update { it.copy(memoryMb = mb) }
                    },
                    valueRange = range.first.toFloat()..range.last.toFloat(),
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = LumenColors.Mint,
                        activeTrackColor = LumenColors.MintDeep,
                        inactiveTrackColor = LumenColors.Track,
                    ),
                )
                Spacer(Modifier.width(16.dp))
                Text("${draft.memoryMb} ${Localization.tr("unit.mb")}", style = LumenType.Path.copy(color = LumenColors.Mint))
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LumenPill(
                    text = Localization.format("memory.recommendedZone", editorMemoryRec.zoneGbRangeText),
                    tone = PillTone.Mint,
                    showDot = true,
                )
                Spacer(Modifier.weight(1f))
                LumenButton(
                    text = Localization.tr("memory.pickOptimal"),
                    onClick = state::applyOptimalMemoryInEditor,
                    primary = false,
                    height = 30.dp,
                    textStyle = LumenType.Caption,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = Localization.format(
                    "memory.systemInfo",
                    editorMemoryRec.totalGbText,
                    com.lumen.launcher.instances.MemoryAdvisor.formatGb(editorMemoryRec.systemReserveMb),
                    editorMemoryRec.modCount,
                ),
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
            )
            Spacer(Modifier.height(16.dp))

            EditorLabel(strings.javaRuntime)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LumenChip(
                    text = strings.automatic,
                    selected = draft.javaMode is JavaMode.Auto,
                    onClick = { update { it.copy(javaMode = JavaMode.Auto) } },
                )
                LumenChip(
                    text = strings.javaPath,
                    selected = draft.javaMode is JavaMode.Custom,
                    onClick = { update { it.copy(javaMode = JavaMode.Custom("")) } },
                )
            }
            if (draft.javaMode is JavaMode.Custom) {
                Spacer(Modifier.height(8.dp))
                LumenTextField(
                    value = draft.javaMode.path,
                    onValueChange = { value -> update { it.copy(javaMode = JavaMode.Custom(value)) } },
                    placeholder = strings.javaPath,
                )
            }
            Spacer(Modifier.height(16.dp))

            EditorLabel(strings.jvmArguments)
            JvmPresetsSelector(
                selectedPreset = state.detectEditorJvmPreset(),
                warningText = state.editorJvmPresetWarning,
                onSelect = state::selectEditorJvmPreset,
            )
            Spacer(Modifier.height(8.dp))
            LumenTextField(
                value = draft.jvmArgs,
                onValueChange = { value -> update { it.copy(jvmArgs = value) } },
                placeholder = "-XX:+UseG1GC",
            )
            Spacer(Modifier.height(16.dp))

            EditorLabel(strings.windowSize)
            Row(verticalAlignment = Alignment.CenterVertically) {
                LumenChip(
                    text = strings.byDefault,
                    selected = draft.windowSize == null,
                    onClick = { update { it.copy(windowSize = null) } },
                )
                Spacer(Modifier.width(10.dp))
                LumenTextField(
                    value = draft.windowSize?.width?.toString().orEmpty(),
                    onValueChange = { value ->
                        update { it.copy(windowSize = WindowSize(value.toIntOrNull() ?: 0, it.windowSize?.height ?: 0)) }
                    },
                    placeholder = strings.width,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                LumenTextField(
                    value = draft.windowSize?.height?.toString().orEmpty(),
                    onValueChange = { value ->
                        update { it.copy(windowSize = WindowSize(it.windowSize?.width ?: 0, value.toIntOrNull() ?: 0)) }
                    },
                    placeholder = strings.height,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(16.dp))

            if (!editor.complete) {
                Text(
                    strings.chooseLoaderVersion,
                    style = LumenType.Caption,
                    color = LumenColors.Amber,
                )
            }
            editor.errors.forEach { message ->
                Text(message, style = LumenType.Caption, color = LumenColors.Rose)
            }
        }
    }
}

@Composable
private fun EditorLabel(text: String) {
    Text(
        text,
        style = LumenType.Crumb,
        color = LumenColors.TextMuted2,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun VersionList(
    versions: List<com.lumen.launcher.versions.VersionEntry>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 130.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(LumenColors.MonoBackground)
            .border(1.dp, LumenColors.Stroke, RoundedCornerShape(10.dp))
            .verticalScroll(rememberScrollState())
            .padding(6.dp),
    ) {
        versions.take(60).forEach { entry ->
            val isSelected = entry.id == selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) LumenColors.MintDim.copy(alpha = 0.35f) else Color.Transparent)
                    .clickable { onSelect(entry.id) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    entry.id,
                    style = LumenType.BodyText,
                    color = if (isSelected) LumenColors.Mint else LumenColors.Text,
                )
            }
        }
    }
}
