package com.lumen.launcher.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lumen.launcher.db.LaunchRun
import com.lumen.launcher.db.TaskRecord
import com.lumen.launcher.launch.CrashFix
import com.lumen.launcher.launch.CrashFixPlan
import com.lumen.launcher.launch.CrashKind
import com.lumen.launcher.launch.ModBisect
import com.lumen.launcher.ui.AppState
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.components.LumenButton
import com.lumen.launcher.ui.components.LumenCard
import com.lumen.launcher.ui.components.LumenPill
import com.lumen.launcher.ui.components.LumenSwitch
import com.lumen.launcher.ui.components.PillTone
import com.lumen.launcher.ui.components.ScreenshotsCard
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenDimens
import com.lumen.launcher.ui.theme.LumenType

/**
 * Diagnostics screen: latest crash analysis, recovery steps, launch history and
 * the task centre.
 *
 * Every button leads to the same actions as the post-crash banner — the user should not
 * have to remember two different places for the same repair.
 */

/** A list row without a separate component: title, subtitle and trailing label. */
@Composable
private fun DiagnosticRow(
    title: String,
    subtitle: String,
    trailing: String,
    tone: PillTone = PillTone.Neutral,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = LumenType.BodyStrong, color = LumenColors.Text)
            Text(subtitle, style = LumenType.Caption, color = LumenColors.TextMuted2)
        }
        Spacer(Modifier.width(10.dp))
        LumenPill(text = trailing, tone = tone, showDot = true)
    }
}

@Composable
fun DiagnosticsScreen(state: AppState, modifier: Modifier = Modifier) {
    // Task list and history are read on screen entry, not in the background: the task centre is useful
    // exactly when the user has come to see what broke.
    LaunchedEffect(Unit) {
        state.analyzeLastCrash()
        state.refreshLaunchHistory()
        state.refreshTasks()
    }

    Column(
        modifier
            .fillMaxSize()
            .padding(horizontal = LumenDimens.ScreenPadding, vertical = LumenDimens.ScreenPaddingVertical)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SupportFeedbackCard(state)
        CrashPlanCard(state)
        BisectCard(state)
        InstanceArchiveCard(state)
        ScreenshotsCard(state)
        WorldsCard(state)
        LaunchHistoryCard(state)
        TaskCenterCard(state)
    }
}

@Composable
private fun SupportFeedbackCard(state: AppState) {
    LumenCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(22.dp)) {
            Text(Localization.tr("support.title"), style = LumenType.SectionTitle, color = LumenColors.Text)
            Spacer(Modifier.height(4.dp))
            Text(
                Localization.tr("support.subtitle"),
                style = LumenType.BodyText,
                color = LumenColors.TextMuted,
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LumenButton(
                    text = if (state.supportBundleExporting) {
                        Localization.tr("support.exporting")
                    } else {
                        Localization.tr("support.exportBundle")
                    },
                    onClick = state::exportSupportBundle,
                    enabled = !state.supportBundleExporting,
                    snowCap = true,
                )
                LumenButton(
                    text = Localization.tr("support.reportIssue"),
                    onClick = state::openBugTracker,
                    primary = false,
                    snowCap = true,
                )
            }
        }
    }
}

/**
 * Worlds: cards with seed, play time and achievements, backups and schematics.
 *
 * Data is read from `level.dat` and `advancements` without executing NBT; a backup is the same zip as
 * the automatic one, just triggered manually. Restoration does not delete the old world; it renames
 * it, so "restore" never erases a world irreversibly.
 */
@Composable
private fun WorldsCard(state: AppState) {
    LaunchedEffect(state.selectedInstanceId) { state.refreshWorldData() }
    LumenCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Localization.format("ui.0133"), style = LumenType.SectionTitle, color = LumenColors.Text)
                Spacer(Modifier.weight(1f))
                LumenButton(
                    text = if (state.worldBackupInFlight == "*") {
                        Localization.tr("worlds.backingUp")
                    } else {
                        Localization.format("ui.0134")
                    },
                    onClick = state::backupNow,
                    primary = false,
                    enabled = state.worldBackupInFlight == null,
                    snowCap = true,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LumenSwitch(
                    checked = state.backupWorldsBeforeModUpdate,
                    onCheckedChange = state::setBackupWorldsBeforeModUpdate,
                )
                Text(
                    text = Localization.tr("worlds.autoBackupBeforeModUpdate"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted,
                )
            }
            Spacer(Modifier.height(12.dp))

            val worlds = state.worldInfos
            if (worlds.isEmpty()) {
                Text(
                    Localization.format("ui.0135"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            } else {
                worlds.forEach { world ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(world.worldName, style = LumenType.BodyStrong, color = LumenColors.Text)
                                val seed = world.seed?.toString() ?: "—"
                                val playTime = world.gameTimeTicks?.let { ticks ->
                                    val minutes = ticks / 20 / 60
                                    Localization.format("ui.0136", minutes)
                                } ?: "—"
                                Text(
                                    Localization.format("ui.0137", seed, playTime, world.gameModeLabel()),
                                    style = LumenType.Caption,
                                    color = LumenColors.TextMuted2,
                                )
                            }
                            LumenButton(
                                text = if (state.worldBackupInFlight == world.worldName) {
                                    Localization.tr("worlds.backingUp")
                                } else {
                                    Localization.tr("worlds.backupSingle")
                                },
                                onClick = { state.backupWorld(world.worldName) },
                                primary = false,
                                enabled = state.worldBackupInFlight == null,
                                height = 30.dp,
                                textStyle = LumenType.Caption,
                            )
                            Spacer(Modifier.width(8.dp))
                            LumenPill(
                                text = Localization.format("ui.0138", world.advancements.size),
                                tone = if (world.advancements.isEmpty()) PillTone.Neutral else PillTone.Mint,
                                showDot = true,
                            )
                        }
                        val backups = state.worldBackups(world.worldName)
                        if (backups.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                Localization.format("ui.0139", backups.size, backups.first().fileName),
                                style = LumenType.Caption,
                                color = LumenColors.TextMuted2,
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                backups.take(3).forEach { archive ->
                                    LumenButton(
                                        text = Localization.format("ui.0140", archive.fileName.toString().takeLast(14)),
                                        onClick = { state.restoreWorld(archive) },
                                        primary = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val schematics = state.schematics
            if (schematics.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(Localization.format("ui.0141"), style = LumenType.BodyStrong, color = LumenColors.Text)
                Spacer(Modifier.height(4.dp))
                schematics.take(8).forEach { schema ->
                    val dims = schema.dimensions?.let { "${it.first}×${it.second}×${it.third}" } ?: Localization.format("ui.0142")
                    Text(
                        Localization.format("ui.0143", schema.name, schema.format, dims, schema.totalBlocks),
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted2,
                    )
                }
            }
        }
    }
}

private fun com.lumen.launcher.worlds.WorldData.Info.gameModeLabel(): String =
    gameType ?: Localization.format("ui.0144")

/**
 * Instance export and import.
 *
 * The two buttons are deliberately different: export writes a ZIP through the system save dialog, import
 * reads the chosen archive. Neither needs the network to explain a format error.
 */
@Composable
private fun InstanceArchiveCard(state: AppState) {
    var includeSaves by remember { mutableStateOf(false) }
    LumenCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(22.dp)) {
            Text(Localization.format("ui.0145"), style = LumenType.SectionTitle, color = LumenColors.Text)
            Spacer(Modifier.height(4.dp))
            Text(
                Localization.format("ui.0146") +
                    Localization.format("ui.0147"),
                style = LumenType.BodyText,
                color = LumenColors.TextMuted,
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LumenSwitch(checked = includeSaves, onCheckedChange = { includeSaves = it })
                Spacer(Modifier.width(10.dp))
                Text(Localization.format("ui.0148"), style = LumenType.Caption, color = LumenColors.TextMuted2)
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LumenButton(
                    text = Localization.format("ui.0149"),
                    onClick = { state.pickExportPath(includeSaves) },
                    enabled = state.selectedInstance != null,
                    snowCap = true,
                )
                LumenButton(
                    text = Localization.format("ui.0150"),
                    onClick = { state.pickImportPath() },
                    primary = false,
                    snowCap = true,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CrashPlanCard(state: AppState) {
    val plan = state.crashPlan
    LumenCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(22.dp)) {
            Text(Localization.format("ui.0151"), style = LumenType.SectionTitle, color = LumenColors.Text)
            Spacer(Modifier.height(4.dp))
            Text(
                plan?.report?.fileName?.toString()
                    ?: Localization.format("ui.0152"),
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
            )
            Spacer(Modifier.height(14.dp))

            if (plan != null) {
                Text(
                    text = plan.analysis.kind.displayName,
                    style = LumenType.BodyStrong,
                    color = when (plan.analysis.kind) {
                        CrashKind.OUT_OF_MEMORY -> LumenColors.Mint
                        CrashKind.UNKNOWN -> LumenColors.TextMuted
                        else -> LumenColors.Rose
                    },
                )
                Spacer(Modifier.height(3.dp))
                Text(plan.analysis.detail, style = LumenType.BodyText, color = LumenColors.TextMuted)
                if (plan.analysis.suspects.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        Localization.format("ui.0153", plan.analysis.suspects.joinToString(", ")),
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted2,
                    )
                }
                Spacer(Modifier.height(16.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    plan.fixes.forEach { fix ->
                        val label = when (fix) {
                            is CrashFix.DisableMod -> Localization.format("ui.0117", fix.title)
                            is CrashFix.RaiseMemory -> Localization.format("ui.0154", fix.fromMb, fix.toMb)
                            CrashFix.VerifyIntegrity -> Localization.format("ui.0115")
                            CrashFix.StartBisect -> Localization.format("ui.0155")
                            CrashFix.OpenLogs -> Localization.format("ui.0156")
                        }
                        LumenButton(
                            text = label,
                            onClick = { state.applyCrashFix(fix) },
                            primary = fix is CrashFix.VerifyIntegrity || fix is CrashFix.DisableMod,
                            snowCap = true,
                        )
                    }
                    LumenButton(
                        text = Localization.tr("cloud.ai.analyzeCrash"),
                        onClick = state::analyzeCrashWithAi,
                        primary = false,
                        snowCap = true,
                    )
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LumenButton(
                        text = Localization.format("ui.0156"),
                        onClick = state::openLogs,
                        primary = false,
                        snowCap = true,
                    )
                    LumenButton(
                        text = Localization.tr("cloud.ai.analyzeCrash"),
                        onClick = state::analyzeCrashWithAi,
                        primary = false,
                        snowCap = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun BisectCard(state: AppState) {
    val session = state.bisectSession
    LumenCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(22.dp)) {
            Text(Localization.format("ui.0157"), style = LumenType.SectionTitle, color = LumenColors.Text)
            Spacer(Modifier.height(4.dp))
            if (session == null) {
                Text(
                    Localization.format("ui.0158") +
                        Localization.format("ui.0159"),
                    style = LumenType.BodyText,
                    color = LumenColors.TextMuted,
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LumenButton(text = Localization.format("ui.0160"), onClick = state::startModBisect, snowCap = true)
                    LumenButton(text = Localization.format("ui.0115"), onClick = state::verifyIntegrity, primary = false, snowCap = true)
                }
            } else {
                val step = ModBisect.nextStep(session)
                val enabled = ModBisect.enabledFor(step, session)
                Text(
                    stepLabel(step),
                    style = LumenType.BodyStrong,
                    color = LumenColors.Text,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    Localization.format("ui.0161", enabled.size, session.candidates.size) +
                        Localization.format("ui.0162"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LumenButton(text = Localization.format("ui.0163"), onClick = { state.answerBisect(true) })
                    LumenButton(text = Localization.format("ui.0164"), onClick = { state.answerBisect(false) }, primary = false)
                    LumenButton(text = Localization.format("ui.0165"), onClick = state::undoBisect, primary = false)
                    LumenButton(text = Localization.format("ui.0166"), onClick = { state.stopModBisect() }, primary = false)
                }
                Spacer(Modifier.height(12.dp))
                enabled.forEach { name ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .background(LumenColors.Mint, CircleShape),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(name, style = LumenType.BodyText, color = LumenColors.Text)
                    }
                }
            }
        }
    }
}

private fun stepLabel(step: ModBisect.Step): String = when (step) {
    is ModBisect.Step.Test -> Localization.format("ui.0167")
    is ModBisect.Step.Found -> Localization.format("ui.0168", step.fileName)
    ModBisect.Step.Inconsistent -> Localization.format("ui.0169")
    ModBisect.Step.NotReproduced -> Localization.format("ui.0170")
}

@Composable
private fun LaunchHistoryCard(state: AppState) {
    LumenCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(22.dp)) {
            Text(Localization.format("ui.0171"), style = LumenType.SectionTitle, color = LumenColors.Text)
            Spacer(Modifier.height(12.dp))
            val runs = state.launchHistory
            if (runs.isEmpty()) {
                Text(
                    Localization.format("ui.0172"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            } else {
                runs.forEach { run -> HistoryRow(run) }
            }
        }
    }
}

@Composable
private fun HistoryRow(run: LaunchRun) {
    val seconds = run.durationMs / 1000.0
    val duration = if (seconds < 90) Localization.format("ui.0173", seconds) else Localization.format("ui.0174", seconds / 60)
    val outcome = if (run.exitCode == 0) Localization.format("ui.0175") else Localization.format("ui.0176", run.exitCode)
    DiagnosticRow(
        title = run.versionId + (run.loaderKind?.let { " · $it" } ?: ""),
        subtitle = run.instanceName + " · " + duration + " · " + (run.logPath?.substringAfterLast('\\') ?: Localization.format("ui.0177")),
        trailing = outcome,
        tone = if (run.exitCode == 0) PillTone.Mint else PillTone.Rose,
    )
}

@Composable
private fun TaskCenterCard(state: AppState) {
    LumenCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(22.dp)) {
            Text(Localization.format("ui.0178"), style = LumenType.SectionTitle, color = LumenColors.Text)
            Spacer(Modifier.height(4.dp))
            Text(
                Localization.format("ui.0179"),
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
            )
            Spacer(Modifier.height(12.dp))
            val tasks = state.taskRecords
            if (tasks.isEmpty()) {
                Text(Localization.format("ui.0180"), style = LumenType.Caption, color = LumenColors.TextMuted2)
            } else {
                tasks.forEach { task -> TaskRow(task) { state.retryTask(task) } }
            }
        }
    }
}

@Composable
private fun TaskRow(task: TaskRecord, onRetry: () -> Unit) {
    val stateLabel = when (task.state) {
        "done" -> Localization.format("ui.0181")
        "failed" -> Localization.format("ui.0182")
        "cancelled" -> Localization.format("ui.0183")
        else -> Localization.format("ui.0184")
    }
    val tone = when (task.state) {
        "done" -> PillTone.Mint
        "failed" -> PillTone.Rose
        "cancelled" -> PillTone.Neutral
        else -> PillTone.Amber
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(task.label, style = LumenType.BodyStrong, color = LumenColors.Text)
                Text(
                    Localization.format("ui.0185", task.doneFiles, task.totalFiles) +
                        if (task.failedFiles > 0) Localization.format("ui.0186", task.failedFiles) else "",
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            }
            LumenPill(text = stateLabel, tone = tone, showDot = true)
        }
        if (task.fileErrors.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            task.fileErrors.forEach { (file, error) ->
                Text(
                    "$file — ${error.error}",
                    style = LumenType.Caption,
                    color = if (error.retryable) LumenColors.TextMuted else LumenColors.Rose,
                )
            }
        }
        if (task.failedFiles > 0) {
            Spacer(Modifier.height(8.dp))
            LumenButton(text = Localization.format("ui.0187"), onClick = onRetry, primary = false, snowCap = true)
        }
    }
}
