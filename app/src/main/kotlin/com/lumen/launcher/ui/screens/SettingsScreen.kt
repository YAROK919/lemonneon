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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.lumen.launcher.auth.SkinVariant
import com.lumen.launcher.ui.components.SkinHeadAvatar
import com.lumen.launcher.ui.components.SkinPreview
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.lumen.launcher.Version
import com.lumen.launcher.cloud.CloudRole
import com.lumen.launcher.mods.CurseForgeKeySource
import com.lumen.launcher.ui.AppState
import com.lumen.launcher.ui.HelpTab
import com.lumen.launcher.ui.components.LumenButton
import com.lumen.launcher.ui.components.LumenCard
import com.lumen.launcher.ui.components.LumenIndeterminateBar
import com.lumen.launcher.ui.components.LumenPathRow
import com.lumen.launcher.ui.components.LumenPill
import com.lumen.launcher.ui.components.LumenProgressBar
import com.lumen.launcher.ui.components.LumenSwitch
import com.lumen.launcher.ui.components.PillTone
import com.lumen.launcher.updater.UpdateStage
import com.lumen.launcher.ui.components.pressScale
import com.lumen.launcher.ui.components.pressSpec
import com.lumen.launcher.ui.components.tactileSpec
import com.lumen.launcher.ui.effects.SantaHatAvatarBox
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenDimens
import com.lumen.launcher.ui.theme.LumenType
import com.lumen.launcher.util.AppPaths

/**
 * Settings sections shown in the left pane.
 *
 * Keys are stored instead of resolved strings so switching RU/EN updates section titles live.
 * `About` is absent on purpose: the ticket asks for a **hidden** "About" entry rather
 * than a visible section, so the version/commit/build-date lines live in [AboutDialog], opened
 * by a key sequence typed on this screen (see [SettingsScreen]) and never by clicking a row.
 */
private enum class SettingsSection(val titleKey: String) {
    Game("ui.0269"),
    Automation("ui.0270"),
    Appearance("ui.0271"),
    Network("ui.0272"),
    Accounts("ui.0273"),
    Updates("settings.updates"),
}

/**
 * Settings: the two-pane layout from the mockup — a 190 dp section list and the content pane.
 *
 * Every control writes through [AppState] and is persisted; nothing on this screen is
 * decorative. The memory slider's range comes from [AppState.memoryRange], which delegates to
 * `InstanceService.memoryRange()` so it cannot offer more than half of the machine's RAM.
 */
@Composable
fun SettingsScreen(state: AppState, modifier: Modifier = Modifier) {
    var section by remember { mutableStateOf(SettingsSection.Game) }

    // The hidden "About" entry. Typing the sequence opens the dialog; it is not in the
    // section list, so nothing on screen advertises it. It exists so a user filing a bug can
    // quote the exact build — version, commit and build date — without a visible section for
    // it. The sequence resets on a wrong key, so a stray tap cannot open it.
    var secretStep by remember { mutableStateOf(0) }
    var aboutOpen by remember { mutableStateOf(false) }
    val secretSequence = remember {
        listOf(
            Key.DirectionUp,
            Key.DirectionUp,
            Key.DirectionDown,
            Key.DirectionDown,
            Key.DirectionLeft,
            Key.DirectionRight,
        )
    }
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) {
                    false
                } else {
                    val code = event.key
                    val expected = secretSequence.getOrNull(secretStep)
                    when {
                        code == expected -> {
                            secretStep++
                            if (secretStep >= secretSequence.size) {
                                secretStep = 0
                                aboutOpen = true
                            }
                            true
                        }
                        code == secretSequence.first() -> {
                            secretStep = 1
                            true
                        }
                        else -> {
                            secretStep = 0
                            false
                        }
                    }
                }
            },
    ) {
        SettingsPane(state, section, modifier) { picked -> section = picked }
    }

    if (aboutOpen) {
        AboutDialog(state = state, onDismiss = { aboutOpen = false })
    }
}

@Composable
private fun SettingsPane(
    state: AppState,
    section: SettingsSection,
    modifier: Modifier = Modifier,
    onSection: (SettingsSection) -> Unit,
) {
    Row(
        modifier
            .fillMaxSize()
            .padding(
                horizontal = LumenDimens.ScreenPadding,
                vertical = LumenDimens.ScreenPaddingVertical,
            ),
        horizontalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Column(Modifier.width(190.dp).fillMaxHeight()) {
            Text(state.strings.settings, style = LumenType.Crumb, color = LumenColors.TextMuted2)
            Spacer(Modifier.height(10.dp))
            SettingsSection.entries.forEach { entry ->
                val active = entry == section
                val interactionSource = remember { MutableInteractionSource() }
                val hovered by interactionSource.collectIsHoveredAsState()
                val pressed by interactionSource.collectIsPressedAsState()
                val scale by animateFloatAsState(
                    targetValue = if (pressed && !active) 0.97f else 1f,
                    animationSpec = pressSpec(),
                    label = "settings-nav-scale",
                )
                val fill by animateColorAsState(
                    targetValue = when {
                        active -> LumenColors.FillMid
                        hovered -> LumenColors.FillLow
                        else -> Color.Transparent
                    },
                    animationSpec = tactileSpec(140),
                    label = "settings-nav-fill",
                )
                val labelColor by animateColorAsState(
                    targetValue = if (active || hovered) LumenColors.Text else LumenColors.TextMuted,
                    animationSpec = tactileSpec(140),
                    label = "settings-nav-label",
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressScale(scale)
                        .clip(RoundedCornerShape(10.dp))
                        .background(fill)
                        .hoverable(interactionSource = interactionSource)
                        .clickable(
                            indication = null,
                            interactionSource = interactionSource,
                            onClick = { onSection(entry) },
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (active) {
                        Box(Modifier.size(4.dp).background(LumenColors.Mint, CircleShape))
                        Spacer(Modifier.width(9.dp))
                    }
                    Text(
                        Localization.tr(entry.titleKey),
                        style = LumenType.BodyText.copy(
                            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                        ),
                        color = labelColor,
                    )
                }
                Spacer(Modifier.height(2.dp))
            }
        }

        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (section) {
                SettingsSection.Game -> GameSection(state)
                SettingsSection.Automation -> AutomationSection(state)
                SettingsSection.Appearance -> AppearanceSection(state)
                SettingsSection.Network -> NetworkSection(state)
                SettingsSection.Accounts -> AccountsSection(state)
                SettingsSection.Updates -> UpdatesSection(state)
            }
        }
    }
}

@Composable
internal fun SectionCard(title: String, subtitle: String? = null, content: @Composable () -> Unit) {
    LumenCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(22.dp)) {
            Text(title, style = LumenType.SectionTitle, color = LumenColors.Text)
            if (subtitle != null) {
                Spacer(Modifier.height(3.dp))
                Text(subtitle, style = LumenType.Caption, color = LumenColors.TextMuted2)
            }
            Spacer(Modifier.height(18.dp))
            content()
        }
    }
}

@Composable
private fun GameSection(state: AppState) {
    val instance = state.selectedInstance
    val range = state.memoryRange
    val rec = state.activeMemoryRecommendation

    SectionCard(
        title = Localization.format("ui.0274"),
        subtitle = instance?.let { Localization.format("ui.0275", it.name) }
            ?: Localization.format("ui.0276"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = state.memoryMb.toFloat().coerceIn(range.first.toFloat(), range.last.toFloat()),
                onValueChange = { raw -> state.memoryMb = ((raw / 512).toInt() * 512).coerceIn(range.first, range.last) },
                valueRange = range.first.toFloat()..range.last.toFloat(),
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = LumenColors.Mint,
                    activeTrackColor = LumenColors.MintDeep,
                    inactiveTrackColor = LumenColors.Track,
                ),
            )
            Spacer(Modifier.width(16.dp))
            Text(
                Localization.format("ui.0277", state.memoryMb),
                style = LumenType.Path.copy(color = LumenColors.Mint),
                modifier = Modifier.width(104.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LumenPill(
                text = Localization.format("memory.recommendedZone", rec.zoneGbRangeText),
                tone = PillTone.Mint,
                showDot = true,
            )
            Text(
                text = Localization.format(
                    "memory.systemInfo",
                    rec.totalGbText,
                    com.lumen.launcher.instances.MemoryAdvisor.formatGb(rec.systemReserveMb),
                    rec.modCount,
                ),
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LumenButton(
                text = state.strings.apply,
                onClick = state::saveSettings,
                enabled = true,
                snowCap = true,
            )
            LumenButton(
                text = Localization.tr("memory.pickOptimal"),
                onClick = state::applyOptimalMemory,
                primary = false,
                snowCap = true,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                Localization.format("ui.0278", range.first, range.last),
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = Localization.tr("jvmPreset.label"),
            style = LumenType.BodyStrong,
            color = LumenColors.Text,
        )
        Spacer(Modifier.height(8.dp))
        JvmPresetsSelector(
            selectedPreset = state.activeJvmPreset,
            warningText = state.jvmPresetWarning,
            onSelect = state::selectJvmPreset,
        )
        Spacer(Modifier.height(12.dp))
        SwitchRow(
            title = Localization.format("settings.trayOnClose"),
            subtitle = Localization.format("settings.trayOnCloseHint"),
            checked = state.minimizeToTrayOnClose,
            onChange = state::setMinimizeToTrayOnClose,
        )
    }

    SectionCard(title = "Java") {
        Text(
            Localization.format("ui.0279"),
            style = LumenType.Caption,
            color = LumenColors.TextMuted,
        )
        Spacer(Modifier.height(10.dp))
        LumenPathRow(
            path = state.javaPathText,
            action = Localization.format("ui.0280"),
            onAction = { state.openPath(AppPaths.javaRuntime(21)) },
        )
        Spacer(Modifier.height(10.dp))
        LumenButton(
            text = Localization.format("ui.0281"),
            onClick = { state.handleAction(com.lumen.launcher.util.RecoveryAction.InstallJava) },
            primary = false,
            snowCap = true,
        )
    }

    SectionCard(title = Localization.format("ui.0282", instance?.let { " — «${it.name}»" } ?: "")) {
        LumenPathRow(
            path = state.gameDirText,
            action = state.strings.openFolder,
            onAction = state::openInstanceFolder,
        )
        if (instance != null) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LumenButton(
                    text = Localization.format("ui.0283"),
                    onClick = { state.openInstanceEditor(instance.id) },
                    primary = false,
                    snowCap = true,
                )
                LumenButton(
                    text = Localization.tr("clone.button"),
                    onClick = { state.openCloneInstanceDialog(instance.id) },
                    primary = false,
                    snowCap = true,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            Localization.format("ui.0284") +
                Localization.format("ui.0285"),
            style = LumenType.Caption,
            color = LumenColors.TextMuted2,
        )
    }
}

@Composable
private fun AutomationSection(state: AppState) {
    SectionCard(title = Localization.format("ui.0270")) {
        SwitchRow(
            title = Localization.format("ui.0286"),
            subtitle = Localization.format("ui.0287"),
            checked = state.autoDependencies,
            onChange = state::setAutoDependenciesEnabled,
        )
        SwitchRow(
            title = Localization.format("ui.0288"),
            subtitle = Localization.format("ui.0289"),
            checked = state.checkModUpdates,
            onChange = { state.checkModUpdates = it },
        )
        SwitchRow(
            title = Localization.format("ui.0290"),
            subtitle = Localization.format("ui.0291"),
            checked = state.autoBackupWorlds,
            onChange = { state.autoBackupWorlds = it },
        )
    }
}

@Composable
private fun AppearanceSection(state: AppState) {
    SectionCard(title = state.strings.language) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Localization.available.forEach { (code, label) ->
                val active = state.language == code
                val interactionSource = remember { MutableInteractionSource() }
                val hovered by interactionSource.collectIsHoveredAsState()
                val pressed by interactionSource.collectIsPressedAsState()
                val scale by animateFloatAsState(
                    targetValue = if (pressed && !active) 0.97f else 1f,
                    animationSpec = pressSpec(),
                    label = "lang-scale",
                )
                val fill by animateColorAsState(
                    targetValue = when {
                        active -> LumenColors.Mint.copy(alpha = 0.12f)
                        hovered -> LumenColors.FillHigh
                        else -> LumenColors.FillLow
                    },
                    animationSpec = tactileSpec(140),
                    label = "lang-fill",
                )
                val border by animateColorAsState(
                    targetValue = when {
                        active -> LumenColors.Mint.copy(alpha = 0.4f)
                        hovered -> LumenColors.Mint.copy(alpha = 0.35f)
                        else -> LumenColors.Stroke
                    },
                    animationSpec = tactileSpec(140),
                    label = "lang-border",
                )
                val textColor by animateColorAsState(
                    targetValue = when {
                        active -> LumenColors.Mint
                        hovered -> LumenColors.Text
                        else -> LumenColors.TextMuted
                    },
                    animationSpec = tactileSpec(140),
                    label = "lang-text",
                )
                Box(
                    Modifier
                        .pressScale(scale)
                        .clip(RoundedCornerShape(12.dp))
                        .background(fill)
                        .border(1.dp, border, RoundedCornerShape(12.dp))
                        .hoverable(interactionSource = interactionSource)
                        .clickable(
                            indication = null,
                            interactionSource = interactionSource,
                            onClick = { state.selectLanguage(code) },
                        )
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(
                        label,
                        style = LumenType.BodyText,
                        color = textColor,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            Localization.format("ui.0292"),
            style = LumenType.Caption,
            color = LumenColors.TextMuted2,
        )
    }

    SectionCard(title = Localization.format("ui.0293")) {
        SwitchRow(
            title = Localization.format("ui.0294"),
            subtitle = Localization.format("ui.0295"),
            checked = state.streamerMode,
            onChange = { state.toggleStreamerMode(it) },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            Localization.format("ui.0296") +
                Localization.format("ui.0297"),
            style = LumenType.Caption,
            color = LumenColors.TextMuted2,
        )
    }

    SectionCard(title = "Discord Rich Presence") {
        SwitchRow(
            title = Localization.format("ui.0298"),
            subtitle = Localization.format("ui.0299"),
            checked = state.discordPresence,
            onChange = {
                state.discordPresence = it
                state.applyDiscordPresence()
            },
        )
        Spacer(Modifier.height(14.dp))
        LumenTextField(
            value = state.discordClientIdText,
            onValueChange = {
                state.discordClientIdText = it
                state.saveDiscordClientId()
            },
            placeholder = Localization.format("ui.0300"),
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            LumenPill(
                text = if (state.discordClientIdConfigured) Localization.format("ui.0301") else Localization.format("ui.0302"),
                tone = if (state.discordClientIdConfigured) PillTone.Mint else PillTone.Neutral,
                showDot = true,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = Localization.format("ui.0303"),
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            Localization.format("ui.0304") +
                Localization.format("ui.0305") +
                Localization.format("ui.0306") +
                Localization.format("ui.0307") +
                Localization.format("ui.0308"),
            style = LumenType.Caption,
            color = LumenColors.TextMuted2,
        )
    }

    ThemeEditorSection(state)
}

@Composable
private fun NetworkSection(state: AppState) {
    SectionCard(
        title = "CurseForge",
        subtitle = Localization.format("ui.0309"),
    ) {
        Text(
            Localization.format("ui.0310") +
                Localization.format("ui.0311") +
                Localization.format("ui.0312") +
                Localization.format("ui.0313"),
            style = LumenType.BodyText,
            color = LumenColors.TextMuted,
        )
        Spacer(Modifier.height(14.dp))
        LumenTextField(
            value = state.curseForgeKeyText,
            onValueChange = { state.curseForgeKeyText = it },
            placeholder = Localization.format("ui.0314"),
        )
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LumenButton(
                Localization.format("ui.0315"),
                state::saveCurseForgeKey,
                enabled = state.curseForgeKeyText.isNotBlank(),
                snowCap = true,
            )
            LumenButton(
                Localization.format("ui.0216"),
                state::clearCurseForgeKey,
                primary = false,
                enabled = state.curseForgeKeyConfigured,
            )
            LumenPill(
                text = localizedKeySourceLabel(state.curseForgeKeySource),
                tone = if (state.curseForgeKeyConfigured) PillTone.Mint else PillTone.Neutral,
                showDot = true,
            )
        }
        if (state.curseForgeKeyRevoked) {
            Spacer(Modifier.height(10.dp))
            Text(
                Localization.format("ui.0316") +
                    Localization.format("ui.0317"),
                style = LumenType.Caption,
                color = LumenColors.Rose,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            Localization.format("ui.0318") +
                Localization.format("ui.0319"),
            style = LumenType.Caption,
            color = LumenColors.TextMuted2,
        )
    }

    SectionCard(title = Localization.format("ui.0272")) {
        Text(
            Localization.format("ui.0320") +
                Localization.format("ui.0321"),
            style = LumenType.BodyText,
            color = LumenColors.TextMuted,
        )
    }
}

@Composable
private fun AccountsSection(state: AppState) {
    SectionCard(title = Localization.format("ui.0322")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SantaHatAvatarBox {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(LumenColors.FillLow, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    SkinHeadAvatar(
                        skin = state.skinBitmap,
                        fallbackInitial = state.accountInitial,
                        size = 38.dp,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    state.accountName ?: state.strings.noAccount,
                    style = LumenType.BodyStrong,
                    color = LumenColors.Text,
                )
                Text(state.accountSubtitle, style = LumenType.Caption, color = LumenColors.TextMuted2)
            }
            LumenPill(
                text = if (state.accountName == null) Localization.format("ui.0131") else Localization.format("ui.0323"),
                tone = if (state.accountName == null) PillTone.Neutral else PillTone.Mint,
                showDot = true,
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LumenButton(state.strings.signIn, { state.signInWithMicrosoft() }, enabled = !state.signingIn, snowCap = true)
            LumenButton(state.strings.signOut, state::signOut, primary = false)
        }
        Spacer(Modifier.height(16.dp))
        LumenTextField(
            value = state.microsoftClientIdText,
            onValueChange = { state.microsoftClientIdText = it },
            placeholder = Localization.format("ui.0324"),
        )
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LumenButton(Localization.format("ui.0325"), state::saveMicrosoftClientId, primary = false)
            LumenPill(
                text = if (state.microsoftClientIdConfigured) Localization.format("ui.0326") else Localization.format("ui.0327"),
                tone = if (state.microsoftClientIdConfigured) PillTone.Mint else PillTone.Neutral,
                showDot = true,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            Localization.format("ui.0328") +
                Localization.format("ui.0329") +
                Localization.format("ui.0330") +
                Localization.format("ui.0331"),
            style = LumenType.Caption,
            color = LumenColors.TextMuted2,
        )
    }

    SectionCard(title = Localization.format("ui.0332")) {
        LaunchedEffect(state.accountSession?.profile?.uuid, state.accountName, state.isMicrosoftAccount) {
            if (state.skinBitmap == null && !state.skinBusy && !state.accountName.isNullOrBlank()) {
                state.refreshActiveAccountSkin()
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SkinPreview(
                    skin = state.skinBitmap,
                    cape = state.capeBitmap,
                    slim = state.skinVariant == SkinVariant.SLIM,
                    showBack = state.skinShowBack,
                    emptyLabel = Localization.format("skin.empty"),
                    onClick = { state.skinShowBack = !state.skinShowBack },
                )
                Spacer(Modifier.height(8.dp))
                LumenButton(
                    text = if (state.skinShowBack) Localization.format("skin.front") else Localization.format("skin.back"),
                    onClick = { state.skinShowBack = !state.skinShowBack },
                    primary = false,
                    height = 30.dp,
                    textStyle = LumenType.Caption,
                )
            }
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                            onClick = { state.skinVariant = SkinVariant.CLASSIC },
                        ),
                    ) {
                        LumenPill(
                            text = Localization.format("skin.classic"),
                            tone = if (state.skinVariant == SkinVariant.CLASSIC) PillTone.Mint else PillTone.Neutral,
                            showDot = state.skinVariant == SkinVariant.CLASSIC,
                        )
                    }
                    Box(
                        Modifier.clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                            onClick = { state.skinVariant = SkinVariant.SLIM },
                        ),
                    ) {
                        LumenPill(
                            text = Localization.format("skin.slim"),
                            tone = if (state.skinVariant == SkinVariant.SLIM) PillTone.Mint else PillTone.Neutral,
                            showDot = state.skinVariant == SkinVariant.SLIM,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LumenButton(
                        text = Localization.tr("skin.uploadCustomPng"),
                        onClick = {
                            pickSkinPngFile()?.let { state.applyCustomSkinPng(it) }
                        },
                        enabled = !state.skinBusy,
                        snowCap = true,
                    )
                    LumenButton(
                        text = Localization.format("skin.reset"),
                        onClick = state::resetSkin,
                        primary = false,
                        enabled = !state.skinBusy,
                    )
                }
                state.skinLocalFileName?.let { picked ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        Localization.format("skin.selectedFile", picked),
                        style = LumenType.Caption,
                        color = LumenColors.Mint,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (state.isMicrosoftAccount) {
                        Localization.tr("skin.previewFlipHint")
                    } else {
                        Localization.format("skin.offlineLocalHint")
                    },
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
                if (state.isMicrosoftAccount) {
                    Spacer(Modifier.height(10.dp))
                    LumenButton(
                        text = Localization.format("skin.refresh"),
                        onClick = state::refreshSkinProfile,
                        primary = false,
                        height = 30.dp,
                        textStyle = LumenType.Caption,
                        enabled = !state.skinBusy,
                    )
                }
                val capes = state.accountSession?.profile?.capes.orEmpty()
                if (state.isMicrosoftAccount && capes.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text(Localization.format("skin.capes"), style = LumenType.Caption, color = LumenColors.TextMuted)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (cape in capes) {
                            val active = cape.state.equals("ACTIVE", ignoreCase = true)
                            Box(
                                Modifier.clickable(
                                    enabled = !state.skinBusy,
                                    indication = null,
                                    interactionSource = remember { MutableInteractionSource() },
                                    onClick = { state.equipCape(cape.id) },
                                ),
                            ) {
                                LumenPill(
                                    text = cape.alias?.takeIf { it.isNotBlank() } ?: cape.id.take(8),
                                    tone = if (active) PillTone.Mint else PillTone.Neutral,
                                    showDot = active,
                                )
                            }
                        }
                        Box(
                            Modifier.clickable(
                                enabled = !state.skinBusy,
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() },
                                onClick = { state.equipCape(null) },
                            ),
                        ) {
                            LumenPill(
                                text = Localization.format("skin.hideCape"),
                                tone = PillTone.Neutral,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                state.accountSession?.profile?.uuid?.let { uuid ->
                    Text("UUID: $uuid", style = LumenType.Path, color = LumenColors.TextMuted2)
                }
            }
        }
    }

    CloudSupportAccountCard(state)
}

@Composable
private fun CloudSupportAccountCard(state: AppState) {
    val user = state.cloudUser
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var registerMode by remember { mutableStateOf(false) }

    SectionCard(
        title = Localization.tr("cloud.settings.title"),
        subtitle = Localization.tr("cloud.settings.subtitle"),
    ) {
        if (user != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("@${user.username}", style = LumenType.BodyStrong, color = LumenColors.Text)
                    Text(
                        localizedCloudRoleLabel(user.role),
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted2,
                    )
                }
                LumenPill(
                    text = localizedCloudRoleLabel(user.role),
                    tone = when (user.role) {
                        CloudRole.OWNER -> PillTone.Amber
                        CloudRole.HELPER -> PillTone.Mint
                        CloudRole.USER -> PillTone.Neutral
                    },
                    showDot = true,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LumenButton(
                    text = Localization.tr("cloud.settings.openHelp"),
                    onClick = { state.openHelpScreen(HelpTab.AI) },
                    snowCap = true,
                )
                LumenButton(
                    text = Localization.tr("cloud.signOut"),
                    onClick = state::signOutCloudAccount,
                    primary = false,
                    enabled = !state.cloudAuthBusy,
                )
            }
            if (user.role != CloudRole.OWNER) {
                OwnerBootstrapRow(state)
            }
        } else {
            LumenTextField(
                value = username,
                onValueChange = { username = it },
                placeholder = Localization.tr("cloud.usernamePlaceholder"),
            )
            Spacer(Modifier.height(8.dp))
            LumenTextField(
                value = password,
                onValueChange = { password = it },
                placeholder = Localization.tr("cloud.passwordPlaceholder"),
                visualTransformation = PasswordVisualTransformation(),
                onSubmit = {
                    if (registerMode) {
                        state.registerCloudAccount(username, password) { password = "" }
                    } else {
                        state.signInCloudAccount(username, password) { password = "" }
                    }
                },
            )
            state.cloudAuthError?.let { err ->
                Spacer(Modifier.height(6.dp))
                Text(err, style = LumenType.Caption, color = LumenColors.Rose)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LumenButton(
                    text = if (registerMode) Localization.tr("cloud.register") else Localization.tr("cloud.signIn"),
                    onClick = {
                        if (registerMode) {
                            state.registerCloudAccount(username, password) { password = "" }
                        } else {
                            state.signInCloudAccount(username, password) { password = "" }
                        }
                    },
                    enabled = !state.cloudAuthBusy && state.cloudConfigured,
                    snowCap = true,
                )
                LumenButton(
                    text = if (registerMode) {
                        Localization.tr("cloud.switchToSignIn")
                    } else {
                        Localization.tr("cloud.switchToRegister")
                    },
                    onClick = { registerMode = !registerMode },
                    primary = false,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            Localization.tr("cloud.settings.urlLabel"),
            style = LumenType.Caption,
            color = LumenColors.TextMuted,
        )
        Spacer(Modifier.height(6.dp))
        LumenTextField(
            value = state.cloudUrlText,
            onValueChange = { state.cloudUrlText = it },
            placeholder = Localization.tr("cloud.settings.urlPlaceholder"),
        )
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LumenButton(
                text = Localization.tr("cloud.settings.saveUrl"),
                onClick = state::saveCloudUrl,
                primary = false,
            )
            LumenButton(
                text = Localization.tr("cloud.settings.resetUrl"),
                onClick = state::resetCloudUrl,
                primary = false,
            )
            LumenPill(
                text = when {
                    !state.cloudConfigured -> Localization.tr("cloud.statusNotConfigured")
                    state.cloudOffline -> Localization.tr("cloud.statusOffline")
                    else -> Localization.tr("cloud.statusOnline")
                },
                tone = when {
                    !state.cloudConfigured -> PillTone.Neutral
                    state.cloudOffline -> PillTone.Amber
                    else -> PillTone.Mint
                },
                showDot = true,
            )
        }
    }
}

@Composable
private fun OwnerBootstrapRow(state: AppState) {
    var bootstrapSecret by remember { mutableStateOf("") }
    Spacer(Modifier.height(14.dp))
    Text(
        Localization.tr("cloud.ownerBootstrapTitle"),
        style = LumenType.Caption,
        color = LumenColors.TextMuted,
    )
    Spacer(Modifier.height(6.dp))
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LumenTextField(
            value = bootstrapSecret,
            onValueChange = { bootstrapSecret = it },
            placeholder = Localization.tr("cloud.ownerBootstrapPlaceholder"),
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.weight(1f),
            onSubmit = {
                val secret = bootstrapSecret
                bootstrapSecret = ""
                state.claimCloudOwner(secret)
            },
        )
        LumenButton(
            text = Localization.tr("cloud.ownerBootstrapButton"),
            onClick = {
                val secret = bootstrapSecret
                bootstrapSecret = ""
                state.claimCloudOwner(secret)
            },
            enabled = !state.cloudAuthBusy && bootstrapSecret.isNotBlank(),
            primary = false,
        )
    }
    state.cloudAuthError?.let { err ->
        Spacer(Modifier.height(6.dp))
        Text(err, style = LumenType.Caption, color = LumenColors.Rose)
    }
}

private fun localizedCloudRoleLabel(role: CloudRole): String = when (role) {
    CloudRole.USER -> Localization.tr("cloud.role.user")
    CloudRole.HELPER -> Localization.tr("cloud.role.helper")
    CloudRole.OWNER -> Localization.tr("cloud.role.owner")
}

@Composable
private fun UpdatesSection(state: AppState) {
    val manifest = state.availableUpdate
    val progress = state.updateProgress
    val activeTransfer = progress != null &&
        (progress.stage == UpdateStage.DOWNLOADING || progress.stage == UpdateStage.VERIFYING)

    SectionCard(
        title = Localization.tr("update.cardTitle"),
        subtitle = Localization.tr("update.cardSubtitle"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                Localization.format("update.currentVersion", Version.APP_VERSION),
                style = LumenType.BodyStrong,
                color = LumenColors.Text,
            )
            LumenPill(
                text = if (state.updateIncludePrereleases) {
                    Localization.tr("update.channelBeta")
                } else {
                    Localization.tr("update.channelStable")
                },
                tone = if (state.updateIncludePrereleases) PillTone.Amber else PillTone.Mint,
                showDot = true,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            Localization.format("ui.0335", Version.commit, Version.buildDate, Version.FILE_VERSION),
            style = LumenType.Caption,
            color = LumenColors.TextMuted2,
        )
        Spacer(Modifier.height(12.dp))
        SwitchRow(
            title = Localization.tr("update.includePrereleases"),
            subtitle = Localization.tr("update.includePrereleasesHint"),
            checked = state.updateIncludePrereleases,
            onChange = state::setUpdateIncludePrereleases,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LumenButton(
                text = if (state.updateChecking) {
                    Localization.tr("update.checking")
                } else {
                    Localization.tr("update.checkButton")
                },
                onClick = { state.checkForUpdates(manual = true) },
                enabled = !state.updateChecking && !activeTransfer,
                snowCap = true,
            )
            LumenButton(
                text = Localization.tr("update.downloadBrowser"),
                onClick = state::openUpdateInBrowser,
                primary = false,
            )
        }

        state.updateStatusText?.let { statusText ->
            Spacer(Modifier.height(10.dp))
            Text(
                text = statusText,
                style = LumenType.Caption,
                color = if (state.updateStatusIsError) LumenColors.Rose else LumenColors.Mint,
            )
        }

        if (manifest != null) {
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(LumenColors.MonoBackground)
                    .border(1.dp, LumenColors.Stroke, RoundedCornerShape(12.dp))
                    .padding(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        Localization.format("update.availableTitle", manifest.version),
                        style = LumenType.BodyStrong,
                        color = LumenColors.Text,
                    )
                    if (manifest.sha256.isNotBlank()) {
                        LumenPill(text = Localization.tr("update.sha256Badge"), tone = PillTone.Mint)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = manifest.notes.ifBlank { Localization.tr("update.noNotes") },
                    style = LumenType.BodyText,
                    color = LumenColors.TextMuted,
                )

                if (progress != null) {
                    Spacer(Modifier.height(12.dp))
                    val progressLabel = when (progress.stage) {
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
                        else -> ""
                    }
                    if (progressLabel.isNotEmpty()) {
                        Text(progressLabel, style = LumenType.Caption, color = LumenColors.Mint)
                        Spacer(Modifier.height(6.dp))
                    }
                    when {
                        progress.stage == UpdateStage.DOWNLOADING && progress.total > 0 ->
                            LumenProgressBar(progress.fraction)
                        progress.stage == UpdateStage.DOWNLOADING || progress.stage == UpdateStage.VERIFYING ->
                            LumenIndeterminateBar()
                        else -> Unit
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    }
                }
            }
        }
    }

    SectionCard(
        title = Localization.tr("support.title"),
        subtitle = Localization.tr("support.subtitle"),
    ) {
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
            )
        }
    }
}

private fun localizedKeySourceLabel(source: CurseForgeKeySource): String = when (source) {
    CurseForgeKeySource.ENVIRONMENT -> Localization.tr("cfKey.env")
    CurseForgeKeySource.USER -> Localization.tr("cfKey.user")
    CurseForgeKeySource.BUNDLED -> Localization.tr("cfKey.bundled")
    CurseForgeKeySource.NONE -> Localization.tr("cfKey.none")
}

private fun pickSkinPngFile(): java.nio.file.Path? {
    val dialog = java.awt.FileDialog(
        null as java.awt.Frame?,
        Localization.tr("skin.choosePngDialog"),
        java.awt.FileDialog.LOAD,
    )
    return try {
        dialog.file = "*.png"
        dialog.isVisible = true
        val dir = dialog.directory ?: return null
        val file = dialog.file ?: return null
        java.nio.file.Paths.get(dir, file)
    } finally {
        dialog.dispose()
    }
}

@Composable
fun AboutDialog(state: AppState, onDismiss: () -> Unit) {
    // An inline card, not a separate `androidx.compose.ui.window.Dialog`: on an undecorated
    // window a real dialog is a second OS window with its own caption, which broke the
    // «everything inside one frame» rule the shell follows everywhere else.
    LumenDialog(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(LumenColors.Panel)
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
        ) {
            Text(
                // The generated display name is the exact line a user copies into a bug report.
                Version.displayName,
                style = LumenType.SectionTitle,
                color = LumenColors.Text,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                Localization.format("ui.0335", Version.commit, Version.buildDate, Version.FILE_VERSION),
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                // Escaped backslashes on purpose: Windows paths in a user-facing string.
                Localization.format("ui.0336") +
                    Localization.format("ui.0337"),
                style = LumenType.Caption,
                color = LumenColors.TextMuted,
            )
            Spacer(Modifier.height(16.dp))
            LumenPathRow(
                path = AppPaths.logs.toString(),
                action = Localization.format("ui.0280"),
                onAction = { state.openLogs() },
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LumenButton(
                    text = if (state.updateChecking) {
                        Localization.tr("update.checking")
                    } else {
                        Localization.tr("update.checkButton")
                    },
                    onClick = { state.checkForUpdates(manual = true) },
                    enabled = !state.updateChecking,
                    snowCap = true,
                )
                LumenButton(
                    text = Localization.tr("support.exportBundle"),
                    onClick = state::exportSupportBundle,
                    primary = false,
                    enabled = !state.supportBundleExporting,
                )
                LumenButton(
                    text = Localization.tr("support.reportIssue"),
                    onClick = state::openBugTracker,
                    primary = false,
                )
            }
            if (state.cloudUser != null && state.cloudUser?.role != CloudRole.OWNER) {
                OwnerBootstrapRow(state)
            }
            Spacer(Modifier.height(14.dp))
            LumenButton(text = Localization.format("ui.0166"), onClick = onDismiss, primary = false)
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = LumenType.BodyText, color = LumenColors.Text)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = LumenType.Caption, color = LumenColors.TextMuted2)
        }
        LumenSwitch(checked = checked, onCheckedChange = onChange)
    }
}
