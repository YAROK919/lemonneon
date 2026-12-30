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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumen.launcher.cloud.CloudAnnouncement
import com.lumen.launcher.content.ContentType
import com.lumen.launcher.instances.Instance
import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.ui.AppState
import com.lumen.launcher.util.UrlSafety
import com.lumen.launcher.ui.components.LumenButton
import com.lumen.launcher.ui.components.LumenCard
import com.lumen.launcher.ui.components.LumenChip
import com.lumen.launcher.ui.components.LumenIndeterminateBar
import com.lumen.launcher.ui.components.LumenPill
import com.lumen.launcher.ui.components.PillTone
import com.lumen.launcher.ui.components.TactileTextAction
import com.lumen.launcher.ui.components.pressScale
import com.lumen.launcher.ui.components.pressSpec
import com.lumen.launcher.ui.components.tactileSpec
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenDimens
import com.lumen.launcher.ui.theme.LumenType

/**
 * Home: the "one instance, one button" hero plus the right-hand column the mockup shows.
 *
 * The hero is deliberately the only place with a 70 dp primary button: the whole product's
 * ergonomics depend on "open the launcher, press the big button".
 */
@Composable
fun HomeScreen(state: AppState, modifier: Modifier = Modifier) {
    val instance = state.selectedInstance
    var showCreate by remember { mutableStateOf(false) }
    var showVersionPicker by remember { mutableStateOf(false) }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = LumenDimens.ScreenPadding,
                vertical = LumenDimens.ScreenPaddingVertical,
            ),
    ) {
        TopLine(
            crumb = state.strings.home,
            title = greeting(state),
            trailing = {
                LumenPill(
                    text = if (state.servers.isEmpty()) state.strings.noServersAdded else
                        Localization.format(
                            "home.serverCount",
                            state.servers.count { state.serverStatuses[key(it)] != null },
                        ),
                    tone = PillTone.Mint,
                    showDot = true,
                )
                Spacer(Modifier.width(10.dp))
                LumenButton(
                    text = state.strings.newInstance,
                    onClick = { showCreate = true },
                    primary = false,
                    snowCap = true,
                )
                if (instance != null) {
                    Spacer(Modifier.width(10.dp))
                    LumenButton(
                        text = Localization.tr("clone.button"),
                        onClick = { state.openCloneInstanceDialog(instance.id) },
                        primary = false,
                        snowCap = true,
                    )
                    Spacer(Modifier.width(10.dp))
                    LumenButton(
                        text = state.strings.edit,
                        onClick = { state.openInstanceEditor(instance.id) },
                        primary = false,
                        snowCap = true,
                    )
                }
            },
        )

        Spacer(Modifier.height(LumenDimens.SectionGap))

        state.visibleAnnouncement?.let { announcement ->
            AnnouncementBannerCard(
                announcement = announcement,
                onOpenLink = { state.openAnnouncementUrl(announcement.ctaUrl) },
                onDismiss = state::dismissActiveAnnouncement,
            )
            Spacer(Modifier.height(14.dp))
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                HeroCard(
                    state = state,
                    instance = instance,
                    onOpenVersions = { showVersionPicker = true },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (instance != null) {
                    InstanceContentCard(state = state)
                }
            }

            Column(
                Modifier.weight(0.62f),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                UpdatesPanel(state)
                TodayPanel(state)
            }
        }
    }

    if (showCreate) {
        CreateInstanceDialog(
            state = state,
            onDismiss = { showCreate = false },
        )
    }

    if (showVersionPicker && instance != null) {
        PlayModeDialog(
            state = state,
            instance = instance,
            onDismiss = { showVersionPicker = false },
        )
    }
}

private fun key(server: com.lumen.launcher.servers.FavouriteServer) =
    "${server.host}:${server.port}"

private fun greeting(state: AppState): String {
    val name = state.accountName
    val base = when (java.time.LocalTime.now().hour) {
        in 5..11 -> state.strings.goodMorning
        in 12..17 -> state.strings.goodAfternoon
        in 18..22 -> state.strings.goodEvening
        else -> state.strings.goodNight
    }
    return if (name.isNullOrBlank()) base else "$base, $name"
}

@Composable
private fun TopLine(
    crumb: String,
    title: String,
    trailing: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(crumb, style = LumenType.Crumb, color = LumenColors.TextMuted2)
            Spacer(Modifier.height(4.dp))
            Text(title, style = LumenType.ScreenTitle, color = LumenColors.Text)
        }
        Row(verticalAlignment = Alignment.CenterVertically) { trailing() }
    }
}

@Composable
private fun AnnouncementBannerCard(
    announcement: CloudAnnouncement,
    onOpenLink: () -> Unit,
    onDismiss: () -> Unit,
) {
    val safeUrl = announcement.ctaUrl?.trim()?.takeIf {
        it.isNotEmpty() && UrlSafety.isSafeBrowserUrl(it) && UrlSafety.isSafePublicHttpsUrl(it)
    }
    val dismissInteraction = remember { MutableInteractionSource() }
    val dismissHovered by dismissInteraction.collectIsHoveredAsState()
    val dismissBg by animateColorAsState(
        targetValue = if (dismissHovered) LumenColors.FillHigh else Color.Transparent,
        animationSpec = tactileSpec(140),
        label = "announcement-dismiss-bg",
    )

    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(LumenColors.Panel.copy(alpha = 0.78f))
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(LumenColors.MintGlow.copy(alpha = 0.30f), Color.Transparent),
                        center = Offset(size.width * 0.06f, size.height * 0.1f),
                        radius = size.maxDimension * 0.65f,
                    ),
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(LumenColors.LavenderGlow.copy(alpha = 0.18f), Color.Transparent),
                        center = Offset(size.width * 0.94f, size.height * 0.95f),
                        radius = size.maxDimension * 0.55f,
                    ),
                )
            }
            .border(1.dp, LumenColors.Mint.copy(alpha = 0.38f), RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LumenPill(
                        text = Localization.tr("announcement.badge"),
                        tone = PillTone.Mint,
                        showDot = true,
                    )
                    Text(
                        text = announcement.title,
                        style = LumenType.BodyStrong,
                        color = LumenColors.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = announcement.body,
                    style = LumenType.BodyText,
                    color = LumenColors.TextMuted,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (safeUrl != null) {
                LumenButton(
                    text = announcement.ctaLabel?.takeIf { it.isNotBlank() }
                        ?: Localization.tr("announcement.openLink"),
                    onClick = onOpenLink,
                    height = 34.dp,
                    textStyle = LumenType.Caption,
                    snowCap = true,
                )
            }

            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(dismissBg)
                    .hoverable(interactionSource = dismissInteraction)
                    .clickable(
                        interactionSource = dismissInteraction,
                        indication = null,
                        onClick = onDismiss,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "×",
                    style = LumenType.BodyStrong,
                    color = if (dismissHovered) LumenColors.Text else LumenColors.TextMuted,
                )
            }
        }
    }
}

@Composable
private fun HeroCard(
    state: AppState,
    instance: Instance?,
    onOpenVersions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val memoryGb = instance?.let { it.memoryMb / 1024.0 } ?: (state.memoryMb / 1024.0)
    val loaderLabel = instance?.loaderKind?.displayName
    val loaderVersion = instance?.loaderVersion
    val lastPlayed = instance?.let { state.formatLastPlayed(it.id) }

    LumenCard(
        modifier = modifier,
        content = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawRect(
                            Brush.radialGradient(
                                colors = listOf(LumenColors.MintGlow, Color.Transparent),
                                center = Offset(size.width * 0.08f, -size.height * 0.15f),
                                radius = size.maxDimension,
                            ),
                        )
                        drawRect(
                            Brush.radialGradient(
                                colors = listOf(LumenColors.LavenderGlow.copy(alpha = 0.16f), Color.Transparent),
                                center = Offset(size.width * 0.95f, size.height * 1.05f),
                                radius = size.maxDimension * 0.8f,
                            ),
                        )
                    },
            ) {
                Column(Modifier.padding(26.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        val versionInteraction = remember { MutableInteractionSource() }
                        val versionHovered by versionInteraction.collectIsHoveredAsState()
                        val versionPressed by versionInteraction.collectIsPressedAsState()
                        val versionScale by animateFloatAsState(
                            targetValue = if (versionPressed) 0.97f else 1f,
                            animationSpec = pressSpec(),
                            label = "hero-version-scale",
                        )
                        val versionFill by animateColorAsState(
                            targetValue = if (versionHovered) LumenColors.FillHigh else LumenColors.FillLow,
                            animationSpec = tactileSpec(140),
                            label = "hero-version-fill",
                        )
                        val versionBorder by animateColorAsState(
                            targetValue = if (versionHovered) LumenColors.Mint.copy(alpha = 0.40f) else LumenColors.Stroke,
                            animationSpec = tactileSpec(140),
                            label = "hero-version-border",
                        )
                        Row(
                            Modifier
                                .pressScale(versionScale)
                                .clip(RoundedCornerShape(12.dp))
                                .background(versionFill)
                                .border(1.dp, versionBorder, RoundedCornerShape(12.dp))
                                .hoverable(interactionSource = versionInteraction)
                                .clickable(
                                    indication = null,
                                    interactionSource = versionInteraction,
                                    onClick = onOpenVersions,
                                )
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = instance?.versionId ?: state.strings.selectVersion,
                                style = LumenType.BodyStrong.copy(
                                    fontSize = LumenType.BodyStrong.fontSize,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = LumenColors.Text,
                            )
                            if (loaderLabel != null) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = listOfNotNull(loaderLabel, loaderVersion).joinToString(" "),
                                    style = LumenType.BodyText,
                                    color = LumenColors.TextMuted2,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Chevron()
                        }
                        LumenPill(
                            text = when {
                                instance == null -> state.strings.noInstance
                                state.gameRunning -> state.strings.gameInProgress
                                else -> state.strings.instanceReady
                            },
                            tone = if (instance == null) PillTone.Neutral else PillTone.Mint,
                            showDot = true,
                        )
                    }

                    Spacer(Modifier.height(22.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LumenChip(state.strings.autoMods, selected = true, onClick = {})
                        LumenChip(state.strings.optimizationOnly, selected = false, onClick = {})
                        LumenChip("Vanilla", selected = false, onClick = {})
                        LumenChip(state.strings.withShaders, selected = false, onClick = {})
                    }

                    Spacer(Modifier.height(30.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LumenButton(
                            text = when {
                                state.launching -> state.strings.launching
                                state.gameRunning -> state.strings.gameRunning
                                else -> state.strings.play
                            },
                            onClick = { instance?.let(state::play) },
                            enabled = instance != null && !state.launching && !state.gameRunning,
                            height = 70.dp,
                            modifier = Modifier.width(232.dp),
                            textStyle = LumenType.Button.copy(
                                fontSize = LumenType.ScreenTitle.fontSize,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            leadingIcon = { PlayGlyph() },
                            snowCap = true,
                        )
                        Spacer(Modifier.width(18.dp))
                        Column {
                            Text(
                                text = lastPlayed?.let { Localization.formatTemplate(state.strings.lastPlayedColon, it) }
                                    ?: state.strings.neverPlayed,
                                style = LumenType.Caption,
                                color = LumenColors.TextMuted,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = Localization.formatTemplate(state.strings.memoryLine, memoryGb),
                                style = LumenType.Caption,
                                color = LumenColors.TextMuted2,
                            )
                        }
                    }

                    Spacer(Modifier.height(26.dp))

                    if (state.launching) {
                        LumenIndeterminateBar(Modifier.width(232.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(
                            state.launchStage ?: state.strings.launching,
                            style = LumenType.Caption,
                            color = LumenColors.TextMuted,
                        )
                        Spacer(Modifier.height(20.dp))
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MiniStat(LumenColors.Mint, state.installedMods.size.toString(), state.strings.modsCount)
                        Spacer(Modifier.width(20.dp))
                        MiniStat(LumenColors.Lavender, shaderCount(state).toString(), state.strings.shadersCount)
                        Spacer(Modifier.width(20.dp))
                        MiniStat(
                            LumenColors.MintBright,
                            state.installedOf(ContentType.RESOURCEPACK).size.toString(),
                            state.strings.resourcePacks,
                        )
                        Spacer(Modifier.width(20.dp))
                        MiniStat(LumenColors.Amber, state.modUpdates.size.toString(), state.strings.updatesCount)
                        Spacer(Modifier.weight(1f))
                        if (instance != null) {
                            TactileTextAction(
                                text = Localization.tr("share.shareButton"),
                                style = LumenType.Caption,
                                color = LumenColors.TextMuted,
                                hoverColor = LumenColors.MintBright,
                                onClick = state::openShareModpackDialog,
                            )
                            Spacer(Modifier.width(14.dp))
                        }
                        TactileTextAction(
                            text = Localization.tr("share.importButton"),
                            style = LumenType.Caption,
                            color = LumenColors.TextMuted,
                            hoverColor = LumenColors.MintBright,
                            onClick = state::openImportShareDialog,
                        )
                        Spacer(Modifier.width(14.dp))
                        TactileTextAction(
                            text = state.strings.checkAgain,
                            style = LumenType.BodyStrong,
                            color = LumenColors.Mint,
                            hoverColor = LumenColors.MintBright,
                            onClick = {
                                state.refreshInstalledMods()
                                state.refreshInstalledContent()
                            },
                        )
                    }
                }
            }
        },
    )
}

private fun shaderCount(state: AppState): Int =
    state.installedOf(ContentType.SHADER).size

/**
 * Instance card sub-panel showing installed shaders (`shaderpacks/`) and resource packs
 * (`resourcepacks/`) with one-click removal and folder opening.
 */
@Composable
private fun InstanceContentCard(state: AppState) {
    var activeTab by remember { mutableStateOf(0) }
    val shaders = state.installedOf(ContentType.SHADER)
    val resourcePacks = state.installedOf(ContentType.RESOURCEPACK)
    val shown = if (activeTab == 0) shaders else resourcePacks
    val activeType = if (activeTab == 0) ContentType.SHADER else ContentType.RESOURCEPACK

    LumenCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = Localization.tr("instanceContent.cardTitle"),
                    style = LumenType.SectionTitle,
                    color = LumenColors.Text,
                    modifier = Modifier.weight(1f),
                )
                LumenButton(
                    text = if (activeTab == 0) {
                        Localization.tr("instanceContent.openShadersFolder")
                    } else {
                        Localization.tr("instanceContent.openResourcepacksFolder")
                    },
                    onClick = { state.openContentFolder(activeType) },
                    primary = false,
                    height = 30.dp,
                    textStyle = LumenType.Caption,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LumenChip(
                    text = Localization.format("instanceContent.shadersTab", shaders.size),
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                )
                LumenChip(
                    text = Localization.format("instanceContent.resourcepacksTab", resourcePacks.size),
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                )
            }
            Spacer(Modifier.height(12.dp))
            if (shown.isEmpty()) {
                Text(
                    text = if (activeTab == 0) {
                        Localization.tr("instanceContent.emptyShaders")
                    } else {
                        Localization.tr("instanceContent.emptyResourcepacks")
                    },
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    shown.forEach { entry ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(LumenColors.FillLow)
                                .border(1.dp, LumenColors.Stroke, RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = entry.title,
                                    style = LumenType.BodyText,
                                    color = LumenColors.Text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = entry.fileName,
                                    style = LumenType.Caption,
                                    color = LumenColors.TextMuted2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            TactileTextAction(
                                text = state.strings.delete,
                                style = LumenType.Caption,
                                color = LumenColors.Rose,
                                hoverColor = LumenColors.Text,
                                onClick = { state.removeContent(entry) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniStat(color: Color, value: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).background(color, CircleShape))
        Spacer(Modifier.width(7.dp))
        Text(value, style = LumenType.BodyStrong.copy(fontWeight = FontWeight.SemiBold), color = LumenColors.Text)
        Spacer(Modifier.width(5.dp))
        Text(label, style = LumenType.Caption, color = LumenColors.TextMuted)
    }
}

@Composable
private fun Chevron() {
    Box(
        Modifier
            .size(14.dp)
            .drawBehind {
                val w = 1.8.dp.toPx()
                drawLine(
                    LumenColors.TextMuted,
                    Offset(size.width * 0.25f, size.height * 0.38f),
                    Offset(size.width * 0.5f, size.height * 0.62f),
                    strokeWidth = w,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                )
                drawLine(
                    LumenColors.TextMuted,
                    Offset(size.width * 0.5f, size.height * 0.62f),
                    Offset(size.width * 0.75f, size.height * 0.38f),
                    strokeWidth = w,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                )
            },
    )
}

@Composable
private fun PlayGlyph() {
    Box(
        Modifier
            .width(20.dp)
            .height(22.dp)
            .drawBehind {
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(2f, 2f)
                    lineTo(size.width - 1f, size.height / 2f)
                    lineTo(2f, size.height - 2f)
                    close()
                }
                drawPath(path, LumenColors.OnMint)
            },
    )
}

@Composable
private fun UpdatesPanel(state: AppState) {
    LumenCard(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Column(Modifier.padding(20.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(state.strings.updates, style = LumenType.SectionTitle, color = LumenColors.Text)
                    TactileTextAction(
                        text = state.strings.all,
                        style = LumenType.BodyStrong,
                        color = LumenColors.Mint,
                        hoverColor = LumenColors.MintBright,
                        onClick = { state.screen = com.lumen.launcher.ui.Screen.Library },
                    )
                }
                Spacer(Modifier.height(14.dp))

                val items = listOf(
                    Triple("S", state.strings.sodiumUpdate, state.strings.optimizationTag),
                    Triple("I", state.strings.irisUpdate, state.strings.shadersTag),
                    Triple("L", state.strings.lithiumUpdate, state.strings.stabilityTag),
                )
                items.forEachIndexed { index, (letter, title, meta) ->
                    NewsItem(letter, title, meta, index)
                    if (index != items.lastIndex) Spacer(Modifier.height(14.dp))
                }
            }
        },
    )
}

@Composable
private fun NewsItem(letter: String, title: String, meta: String, index: Int) {
    val tint = when (index % 3) {
        0 -> LumenColors.Mint
        1 -> LumenColors.Lavender
        else -> LumenColors.Amber
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.12f))
                .border(1.dp, tint.copy(alpha = 0.22f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(letter, style = LumenType.BodyStrong.copy(fontWeight = FontWeight.SemiBold), color = tint)
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = LumenType.BodyText, color = LumenColors.Text, maxLines = 1)
            Spacer(Modifier.height(2.dp))
            Text(meta, style = LumenType.Caption, color = LumenColors.TextMuted2)
        }
    }
}

@Composable
private fun TodayPanel(state: AppState) {
    LumenCard(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Column(Modifier.padding(20.dp)) {
                Text(state.strings.today, style = LumenType.SectionTitle, color = LumenColors.Text)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatBox(state.formattedPlaytime, state.strings.gameTime, Modifier.weight(1f))
                    StatBox("—", state.strings.averageFps, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatBox(state.installedMods.size.toString(), state.strings.mods, Modifier.weight(1f))
                    StatBox(state.servers.size.toString(), state.strings.serversLabel, Modifier.weight(1f))
                }
            }
        },
    )
}

@Composable
private fun StatBox(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(LumenDimens.StatRadius))
            .background(LumenColors.FillLow)
            .border(1.dp, LumenColors.Stroke, RoundedCornerShape(LumenDimens.StatRadius))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            value,
            style = LumenType.BodyStrong.copy(fontSize = LumenType.SectionTitle.fontSize, fontWeight = FontWeight.SemiBold),
            color = LumenColors.Text,
        )
        Spacer(Modifier.height(2.dp))
        Text(label, style = LumenType.Caption, color = LumenColors.TextMuted2)
    }
}