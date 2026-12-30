package com.lumen.launcher.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumen.launcher.cloud.CloudRole
import com.lumen.launcher.cloud.CloudTicket
import com.lumen.launcher.cloud.CloudTicketDetail
import com.lumen.launcher.cloud.CloudTicketStatus
import com.lumen.launcher.cloud.CloudUser
import com.lumen.launcher.ui.AppState
import com.lumen.launcher.ui.HelpTab
import com.lumen.launcher.ui.UiAiChatMessage
import com.lumen.launcher.ui.components.LumenButton
import com.lumen.launcher.ui.components.LumenCard
import com.lumen.launcher.ui.components.LumenChip
import com.lumen.launcher.ui.components.LumenIndeterminateBar
import com.lumen.launcher.ui.components.LumenPill
import com.lumen.launcher.ui.components.LumenSwitch
import com.lumen.launcher.ui.components.LumenTabs
import com.lumen.launcher.ui.components.PillTone
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenDimens
import com.lumen.launcher.ui.theme.LumenType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TICKET_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault())

/**
 * Help hub backed by Lumen Cloud: built-in AI assistant, support tickets,
 * server-verified helper queue, and owner-only team role management.
 */
@Composable
fun HelpScreen(state: AppState, modifier: Modifier = Modifier) {
    val user = state.cloudUser
    var createTicketOpen by remember { mutableStateOf(false) }

    val tabs = remember(user?.role, state.unreadTicketIds.size) {
        buildList {
            add(HelpTab.AI to Localization.tr("cloud.tab.ai"))
            val unread = state.unreadTicketIds.size
            val ticketsLabel = if (unread > 0) {
                Localization.format("cloud.tab.ticketsUnread", unread)
            } else {
                Localization.tr("cloud.tab.tickets")
            }
            add(HelpTab.TICKETS to ticketsLabel)
            if (user?.role?.isStaff == true) {
                add(HelpTab.STAFF to Localization.tr("cloud.tab.staff"))
            }
            if (user?.role?.isOwner == true) {
                add(HelpTab.TEAM to Localization.tr("cloud.tab.team"))
            }
        }
    }

    val selectedIndex = tabs.indexOfFirst { it.first == state.helpTab }.coerceAtLeast(0)

    LaunchedEffect(user?.role) {
        if (user != null) {
            when (state.helpTab) {
                HelpTab.TICKETS -> state.refreshMyTickets()
                HelpTab.STAFF -> state.refreshStaffTickets()
                HelpTab.TEAM -> state.searchTeamUsers(state.teamSearchQuery)
                HelpTab.AI -> Unit
            }
        }
    }

    Column(
        modifier
            .fillMaxSize()
            .padding(
                horizontal = LumenDimens.ScreenPadding,
                vertical = LumenDimens.ScreenPaddingVertical,
            ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        HelpHeaderRow(state)

        when {
            !state.cloudConfigured -> CloudNotConfiguredCard(state)
            user == null -> CloudAuthCard(state)
            else -> {
                if (state.cloudOffline) {
                    CloudOfflineStrip(state)
                }

                LumenTabs(
                    labels = tabs.map { it.second },
                    selectedIndex = selectedIndex,
                    onSelect = { index -> state.selectHelpTab(tabs[index].first) },
                )

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (tabs[selectedIndex].first) {
                        HelpTab.AI -> AiAssistantTab(state)
                        HelpTab.TICKETS -> TicketsTab(
                            state = state,
                            onCreateClick = { createTicketOpen = true },
                        )
                        HelpTab.STAFF -> StaffPanelTab(state)
                        HelpTab.TEAM -> TeamManagementTab(state)
                    }
                }
            }
        }
    }

    if (createTicketOpen) {
        CreateTicketDialog(
            state = state,
            onDismiss = { createTicketOpen = false },
        )
    }

    state.pendingTeamRoleChange?.let { (target, nextRole) ->
        TeamRoleConfirmDialog(
            target = target,
            nextRole = nextRole,
            onConfirm = state::confirmTeamRoleChange,
            onDismiss = state::cancelTeamRoleChange,
        )
    }
}

@Composable
private fun HelpHeaderRow(state: AppState) {
    val user = state.cloudUser
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(state.strings.help, style = LumenType.Crumb, color = LumenColors.TextMuted2)
            Spacer(Modifier.height(4.dp))
            Text(
                Localization.tr("cloud.screenTitle"),
                style = LumenType.ScreenTitle,
                color = LumenColors.Text,
            )
        }
        if (user != null) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(LumenColors.Panel.copy(alpha = 0.78f))
                    .border(1.dp, LumenColors.Stroke, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("@${user.username}", style = LumenType.BodyStrong, color = LumenColors.Text)
                RolePill(user.role)
                LumenButton(
                    text = state.strings.refresh,
                    onClick = { state.refreshCloudSession(manual = true) },
                    primary = false,
                    height = 30.dp,
                    textStyle = LumenType.Caption,
                    enabled = !state.cloudAuthBusy,
                )
                LumenButton(
                    text = Localization.tr("cloud.signOut"),
                    onClick = state::signOutCloudAccount,
                    primary = false,
                    height = 30.dp,
                    textStyle = LumenType.Caption,
                    enabled = !state.cloudAuthBusy,
                )
            }
        }
    }
}

@Composable
private fun CloudNotConfiguredCard(state: AppState) {
    LumenCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LumenPill(text = Localization.tr("cloud.statusNotConfigured"), tone = PillTone.Neutral, showDot = true)
            Text(Localization.tr("cloud.notConfigured"), style = LumenType.SectionTitle, color = LumenColors.Text)
            Text(Localization.tr("cloud.notConfiguredHint"), style = LumenType.BodyText, color = LumenColors.TextMuted)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LumenButton(
                    text = Localization.tr("cloud.settings.resetUrl"),
                    onClick = state::resetCloudUrl,
                    snowCap = true,
                )
                LumenButton(
                    text = Localization.tr("cloud.openSettings"),
                    onClick = { state.screen = com.lumen.launcher.ui.Screen.Settings },
                    primary = false,
                )
            }
        }
    }
}

@Composable
private fun CloudOfflineStrip(state: AppState) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(LumenColors.Amber.copy(alpha = 0.14f))
            .border(1.dp, LumenColors.Amber.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LumenPill(text = Localization.tr("cloud.statusOffline"), tone = PillTone.Amber, showDot = true)
        Text(
            Localization.tr("cloud.errorOffline"),
            style = LumenType.Caption,
            color = LumenColors.Text,
            modifier = Modifier.weight(1f),
        )
        LumenButton(
            text = state.strings.retry,
            onClick = { state.refreshCloudSession(manual = true) },
            primary = false,
            height = 28.dp,
            textStyle = LumenType.Caption,
        )
    }
}

@Composable
private fun CloudAuthCard(state: AppState) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var registerMode by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        LumenCard(Modifier.widthIn(max = 460.dp).fillMaxWidth()) {
            Column(Modifier.padding(26.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (registerMode) Localization.tr("cloud.registerTitle") else Localization.tr("cloud.signInTitle"),
                        style = LumenType.SectionTitle,
                        color = LumenColors.Text,
                    )
                    Spacer(Modifier.weight(1f))
                    if (state.cloudOffline) {
                        LumenPill(text = Localization.tr("cloud.statusOffline"), tone = PillTone.Amber, showDot = true)
                    }
                }
                Text(
                    Localization.tr("cloud.authSubtitle"),
                    style = LumenType.BodyText,
                    color = LumenColors.TextMuted,
                )
                if (state.pendingCrashAnalysisSnippet != null) {
                    Text(
                        Localization.tr("cloud.ai.signInForCrash"),
                        style = LumenType.Caption,
                        color = LumenColors.Mint,
                    )
                }
                LumenTextField(
                    value = username,
                    onValueChange = { username = it },
                    placeholder = Localization.tr("cloud.usernamePlaceholder"),
                )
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
                    Text(err, style = LumenType.Caption, color = LumenColors.Rose)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LumenButton(
                        text = if (registerMode) Localization.tr("cloud.register") else Localization.tr("cloud.signIn"),
                        onClick = {
                            if (registerMode) {
                                state.registerCloudAccount(username, password) { password = "" }
                            } else {
                                state.signInCloudAccount(username, password) { password = "" }
                            }
                        },
                        enabled = !state.cloudAuthBusy,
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
                Text(
                    Localization.tr("cloud.privacyNotice"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// AI Assistant tab
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiAssistantTab(state: AppState) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val instance = state.selectedInstance

    LaunchedEffect(state.aiMessages.size, state.aiBusy) {
        val total = state.aiMessages.size + if (state.aiBusy) 1 else 0
        if (total > 0) listState.animateScrollToItem(total - 1)
    }

    LumenCard(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (instance != null) {
                    val loaderText = instance.loaderKind?.displayName ?: "Vanilla"
                    LumenPill(
                        text = Localization.format(
                            "cloud.ai.contextPill",
                            instance.gameVersion,
                            loaderText,
                            state.installedMods.count { it.enabled },
                        ),
                        tone = PillTone.Neutral,
                    )
                }
                state.aiRemainingToday?.let { remaining ->
                    LumenPill(
                        text = Localization.format("cloud.ai.remainingToday", remaining),
                        tone = if (remaining > 0) PillTone.Mint else PillTone.Amber,
                        showDot = true,
                    )
                }
                Spacer(Modifier.weight(1f))
                LumenButton(
                    text = Localization.tr("cloud.ai.clearChat"),
                    onClick = state::clearAiChat,
                    primary = false,
                    height = 30.dp,
                    textStyle = LumenType.Caption,
                    enabled = state.aiMessages.isNotEmpty() && !state.aiBusy,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickPromptChip(Localization.tr("cloud.ai.quickCrash"), !state.aiBusy) {
                    state.sendAiPrompt(Localization.tr("cloud.ai.quickCrash"))
                }
                QuickPromptChip(Localization.tr("cloud.ai.quickFps"), !state.aiBusy) {
                    state.sendAiPrompt(Localization.tr("cloud.ai.quickFps"))
                }
                QuickPromptChip(Localization.tr("cloud.ai.quickMods"), !state.aiBusy) {
                    state.sendAiPrompt(Localization.tr("cloud.ai.quickMods"))
                }
            }

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(LumenColors.MonoBackground.copy(alpha = 0.65f))
                    .border(1.dp, LumenColors.Stroke, RoundedCornerShape(14.dp)),
            ) {
                if (state.aiMessages.isEmpty() && !state.aiBusy) {
                    Column(
                        Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(Localization.tr("cloud.ai.emptyTitle"), style = LumenType.SectionTitle, color = LumenColors.Text)
                        Text(Localization.tr("cloud.ai.emptyHint"), style = LumenType.BodyText, color = LumenColors.TextMuted)
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(state.aiMessages, key = { it.id }) { msg ->
                            AiChatBubble(msg)
                        }
                        if (state.aiBusy) {
                            item(key = "ai-thinking") {
                                Column(
                                    Modifier
                                        .widthIn(max = 260.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(LumenColors.Panel2.copy(alpha = 0.85f))
                                        .border(1.dp, LumenColors.Stroke, RoundedCornerShape(14.dp))
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        Localization.tr("cloud.ai.thinking"),
                                        style = LumenType.Caption,
                                        color = LumenColors.TextMuted,
                                    )
                                    LumenIndeterminateBar()
                                }
                            }
                        }
                    }
                }
            }

            state.aiError?.let { err ->
                Text(err, style = LumenType.Caption, color = LumenColors.Rose)
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LumenTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = Localization.tr("cloud.ai.inputPlaceholder"),
                    modifier = Modifier.weight(1f),
                    onSubmit = {
                        val text = draft
                        if (text.isNotBlank() && !state.aiBusy) {
                            draft = ""
                            state.sendAiPrompt(text)
                        }
                    },
                )
                LumenButton(
                    text = Localization.tr("cloud.ai.send"),
                    onClick = {
                        val text = draft
                        draft = ""
                        state.sendAiPrompt(text)
                    },
                    enabled = draft.isNotBlank() && !state.aiBusy,
                    snowCap = true,
                )
            }
        }
    }
}

@Composable
private fun QuickPromptChip(label: String, enabled: Boolean, onClick: () -> Unit) {
    LumenChip(
        text = label,
        selected = false,
        onClick = { if (enabled) onClick() },
    )
}

@Composable
private fun AiChatBubble(msg: UiAiChatMessage) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start,
    ) {
        val bg = when {
            msg.isError -> LumenColors.Rose.copy(alpha = 0.14f)
            msg.isUser -> LumenColors.Mint.copy(alpha = 0.16f)
            else -> LumenColors.Panel2.copy(alpha = 0.90f)
        }
        val stroke = when {
            msg.isError -> LumenColors.Rose.copy(alpha = 0.50f)
            msg.isUser -> LumenColors.Mint.copy(alpha = 0.48f)
            else -> LumenColors.Stroke
        }
        Column(
            Modifier
                .widthIn(max = 680.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(bg)
                .border(1.dp, stroke, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (msg.isUser) Localization.tr("cloud.ai.you") else Localization.tr("cloud.ai.assistantName"),
                style = LumenType.Caption.copy(fontWeight = FontWeight.Medium),
                color = if (msg.isError) LumenColors.Rose else if (msg.isUser) LumenColors.MintBright else LumenColors.TextMuted2,
            )
            SelectionContainer {
                Text(
                    text = msg.text,
                    style = LumenType.BodyText,
                    color = if (msg.isError) LumenColors.Rose else LumenColors.Text,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// User Tickets tab
// ---------------------------------------------------------------------------

@Composable
private fun TicketsTab(state: AppState, onCreateClick: () -> Unit) {
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        LumenCard(Modifier.width(300.dp).fillMaxHeight()) {
            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LumenButton(
                        text = Localization.tr("cloud.tickets.create"),
                        onClick = onCreateClick,
                        modifier = Modifier.weight(1f),
                        snowCap = true,
                    )
                    LumenButton(
                        text = state.strings.refresh,
                        onClick = state::refreshMyTickets,
                        primary = false,
                        height = 36.dp,
                        textStyle = LumenType.Caption,
                        enabled = !state.ticketsLoading,
                    )
                }
                if (state.ticketsLoading && state.myTickets.isEmpty()) {
                    LumenIndeterminateBar()
                }
                if (state.myTickets.isEmpty() && !state.ticketsLoading) {
                    Text(
                        Localization.tr("cloud.tickets.empty"),
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted2,
                        modifier = Modifier.padding(8.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(state.myTickets, key = { it.id }) { ticket ->
                            TicketListRow(
                                ticket = ticket,
                                selected = state.selectedTicketDetail?.ticket?.id == ticket.id,
                                unread = ticket.id in state.unreadTicketIds,
                                showAuthor = false,
                                onClick = { state.openTicketDetail(ticket.id) },
                            )
                        }
                    }
                }
            }
        }

        TicketDetailPane(
            state = state,
            detail = state.selectedTicketDetail,
            isStaffView = false,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
    }
}

// ---------------------------------------------------------------------------
// Staff / Helper Panel tab
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StaffPanelTab(state: AppState) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LumenChip(
                text = state.strings.all,
                selected = state.staffStatusFilter == null,
                onClick = { state.setStaffStatusFilter(null) },
            )
            LumenChip(
                text = Localization.tr("cloud.ticketStatus.open"),
                selected = state.staffStatusFilter == CloudTicketStatus.OPEN,
                onClick = { state.setStaffStatusFilter(CloudTicketStatus.OPEN) },
            )
            LumenChip(
                text = Localization.tr("cloud.ticketStatus.in_progress"),
                selected = state.staffStatusFilter == CloudTicketStatus.IN_PROGRESS,
                onClick = { state.setStaffStatusFilter(CloudTicketStatus.IN_PROGRESS) },
            )
            LumenChip(
                text = Localization.tr("cloud.ticketStatus.closed"),
                selected = state.staffStatusFilter == CloudTicketStatus.CLOSED,
                onClick = { state.setStaffStatusFilter(CloudTicketStatus.CLOSED) },
            )
            LumenButton(
                text = state.strings.refresh,
                onClick = state::refreshStaffTickets,
                primary = false,
                height = 30.dp,
                textStyle = LumenType.Caption,
                enabled = !state.staffLoading,
            )
        }

        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LumenCard(Modifier.width(320.dp).fillMaxHeight()) {
                Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.staffLoading && state.staffTickets.isEmpty()) {
                        LumenIndeterminateBar()
                    }
                    if (state.staffTickets.isEmpty() && !state.staffLoading) {
                        Text(
                            Localization.tr("cloud.staff.empty"),
                            style = LumenType.Caption,
                            color = LumenColors.TextMuted2,
                            modifier = Modifier.padding(8.dp),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(state.staffTickets, key = { it.id }) { ticket ->
                                TicketListRow(
                                    ticket = ticket,
                                    selected = state.selectedTicketDetail?.ticket?.id == ticket.id,
                                    unread = false,
                                    showAuthor = true,
                                    onClick = { state.openTicketDetail(ticket.id) },
                                )
                            }
                        }
                    }
                }
            }

            TicketDetailPane(
                state = state,
                detail = state.selectedTicketDetail,
                isStaffView = true,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun TicketListRow(
    ticket: CloudTicket,
    selected: Boolean,
    unread: Boolean,
    showAuthor: Boolean,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) LumenColors.Mint.copy(alpha = 0.14f) else LumenColors.MonoBackground.copy(alpha = 0.65f))
            .border(
                1.dp,
                if (selected) LumenColors.Mint.copy(alpha = 0.55f) else LumenColors.Stroke,
                RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (unread) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(LumenColors.MintBright))
            }
            Text(
                "#${ticket.id} · ${ticket.subject}",
                style = LumenType.BodyStrong,
                color = LumenColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TicketStatusPill(ticket.status)
            Spacer(Modifier.weight(1f))
            Text(
                formatTimestamp(ticket.updatedAt),
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
            )
        }
        if (showAuthor) {
            val author = ticket.authorUsername ?: "#${ticket.userId}"
            val helper = ticket.assignedHelperUsername
            Text(
                if (helper != null) {
                    Localization.format("cloud.staff.authorAndHelper", author, helper)
                } else {
                    Localization.format("cloud.staff.authorOnly", author)
                },
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TicketDetailPane(
    state: AppState,
    detail: CloudTicketDetail?,
    isStaffView: Boolean,
    modifier: Modifier = Modifier,
) {
    LumenCard(modifier) {
        if (state.ticketDetailLoading && detail == null) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                LumenIndeterminateBar()
            }
            return@LumenCard
        }
        if (detail == null) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    Localization.tr("cloud.tickets.selectHint"),
                    style = LumenType.BodyText,
                    color = LumenColors.TextMuted2,
                )
            }
            return@LumenCard
        }

        val ticket = detail.ticket
        var replyText by remember(ticket.id) { mutableStateOf("") }
        var attachmentExpanded by remember(ticket.id) { mutableStateOf(false) }

        Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "#${ticket.id} · ${ticket.subject}",
                        style = LumenType.SectionTitle,
                        color = LumenColors.Text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TicketStatusPill(ticket.status)
                        ticket.assignedHelperUsername?.let { helper ->
                            Text(
                                Localization.format("cloud.staff.assignedTo", helper),
                                style = LumenType.Caption,
                                color = LumenColors.TextMuted2,
                            )
                        }
                    }
                }
                if (isStaffView && ticket.status != CloudTicketStatus.CLOSED && ticket.assignedHelperId != state.cloudUser?.id) {
                    LumenButton(
                        text = Localization.tr("cloud.staff.claim"),
                        onClick = { state.claimSupportTicket(ticket.id) },
                        snowCap = true,
                    )
                }
                if (ticket.status == CloudTicketStatus.CLOSED) {
                    LumenButton(
                        text = Localization.tr("cloud.tickets.reopen"),
                        onClick = { state.reopenSupportTicket(ticket.id) },
                        primary = false,
                    )
                } else {
                    LumenButton(
                        text = Localization.tr("cloud.tickets.close"),
                        onClick = { state.closeSupportTicket(ticket.id) },
                        primary = false,
                    )
                }
            }

            if (detail.attachments.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(LumenColors.MonoBackground)
                        .border(1.dp, LumenColors.Stroke, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().clickable { attachmentExpanded = !attachmentExpanded },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            Localization.format(
                                "cloud.tickets.attachmentHeader",
                                detail.attachments.first().filename,
                            ),
                            style = LumenType.BodyStrong,
                            color = LumenColors.Text,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (attachmentExpanded) {
                                Localization.tr("cloud.tickets.hideAttachment")
                            } else {
                                Localization.tr("cloud.tickets.showAttachment")
                            },
                            style = LumenType.Caption,
                            color = LumenColors.Mint,
                        )
                    }
                    AnimatedVisibility(visible = attachmentExpanded, enter = fadeIn(), exit = fadeOut()) {
                        SelectionContainer {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                                    .heightIn(max = 180.dp)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                detail.attachments.forEach { att ->
                                    Text(
                                        att.contentText,
                                        style = LumenType.Path,
                                        color = LumenColors.TextMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(LumenColors.MonoBackground.copy(alpha = 0.55f))
                    .border(1.dp, LumenColors.Stroke, RoundedCornerShape(12.dp)),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(detail.messages, key = { it.id }) { msg ->
                    val staffMsg = msg.senderRole.isStaff
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (staffMsg) LumenColors.Mint.copy(alpha = 0.12f) else LumenColors.Panel2.copy(alpha = 0.8f))
                            .border(
                                1.dp,
                                if (staffMsg) LumenColors.Mint.copy(alpha = 0.4f) else LumenColors.Stroke,
                                RoundedCornerShape(12.dp),
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "@${msg.senderUsername ?: msg.senderId}",
                                style = LumenType.BodyStrong,
                                color = LumenColors.Text,
                            )
                            RolePill(msg.senderRole)
                            Spacer(Modifier.weight(1f))
                            Text(formatTimestamp(msg.createdAt), style = LumenType.Caption, color = LumenColors.TextMuted2)
                        }
                        SelectionContainer {
                            Text(msg.body, style = LumenType.BodyText, color = LumenColors.Text)
                        }
                    }
                }
            }

            if (ticket.status != CloudTicketStatus.CLOSED) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LumenTextField(
                        value = replyText,
                        onValueChange = { replyText = it },
                        placeholder = Localization.tr("cloud.tickets.replyPlaceholder"),
                        modifier = Modifier.weight(1f),
                        onSubmit = {
                            val text = replyText
                            if (text.isNotBlank() && !state.ticketSubmitting) {
                                state.sendTicketReply(ticket.id, text) { replyText = "" }
                            }
                        },
                    )
                    LumenButton(
                        text = Localization.tr("cloud.tickets.sendReply"),
                        onClick = {
                            val text = replyText
                            state.sendTicketReply(ticket.id, text) { replyText = "" }
                        },
                        enabled = replyText.isNotBlank() && !state.ticketSubmitting,
                        snowCap = true,
                    )
                }
            } else {
                Text(
                    Localization.tr("cloud.tickets.closedNotice"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            }
        }
    }
}

@Composable
private fun CreateTicketDialog(state: AppState, onDismiss: () -> Unit) {
    var subject by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var attachBundle by remember { mutableStateOf(true) }

    LumenTitledDialog(
        title = Localization.tr("cloud.tickets.createTitle"),
        onDismiss = onDismiss,
        width = 580.dp,
        actions = {
            LumenButton(
                text = if (state.ticketSubmitting) {
                    Localization.tr("cloud.tickets.submitting")
                } else {
                    Localization.tr("cloud.tickets.submit")
                },
                onClick = {
                    state.createSupportTicket(subject, message, attachBundle) {
                        onDismiss()
                    }
                },
                enabled = !state.ticketSubmitting && subject.trim().length >= 3 && message.isNotBlank(),
                snowCap = true,
            )
            LumenButton(
                text = state.strings.cancel,
                onClick = onDismiss,
                primary = false,
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LumenTextField(
                value = subject,
                onValueChange = { subject = it },
                placeholder = Localization.tr("cloud.tickets.subjectPlaceholder"),
            )
            LumenTextField(
                value = message,
                onValueChange = { message = it },
                placeholder = Localization.tr("cloud.tickets.messagePlaceholder"),
                singleLine = false,
                minHeight = 130.dp,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LumenSwitch(checked = attachBundle, onCheckedChange = { attachBundle = it })
                Text(
                    Localization.tr("cloud.tickets.attachBundle"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Team Management tab (owner only)
// ---------------------------------------------------------------------------

@Composable
private fun TeamManagementTab(state: AppState) {
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        LumenCard(Modifier.weight(1f).fillMaxHeight()) {
            Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(Localization.tr("cloud.team.title"), style = LumenType.SectionTitle, color = LumenColors.Text)
                Text(Localization.tr("cloud.team.subtitle"), style = LumenType.Caption, color = LumenColors.TextMuted)
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LumenTextField(
                        value = state.teamSearchQuery,
                        onValueChange = { state.teamSearchQuery = it },
                        placeholder = Localization.tr("cloud.team.searchPlaceholder"),
                        modifier = Modifier.weight(1f),
                        onSubmit = { state.searchTeamUsers(state.teamSearchQuery) },
                    )
                    LumenButton(
                        text = state.strings.search,
                        onClick = { state.searchTeamUsers(state.teamSearchQuery) },
                        enabled = !state.teamLoading,
                        snowCap = true,
                    )
                }

                if (state.teamLoading) {
                    LumenIndeterminateBar()
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.teamUsers, key = { it.id }) { member ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(LumenColors.MonoBackground.copy(alpha = 0.65f))
                                .border(1.dp, LumenColors.Stroke, RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("@${member.username}", style = LumenType.BodyStrong, color = LumenColors.Text)
                                Text("ID #${member.id}", style = LumenType.Caption, color = LumenColors.TextMuted2)
                            }
                            RolePill(member.role)
                            when (member.role) {
                                CloudRole.USER -> LumenButton(
                                    text = Localization.tr("cloud.team.promoteHelper"),
                                    onClick = { state.requestTeamRoleChange(member, CloudRole.HELPER) },
                                    enabled = state.teamBusyUserId == null,
                                    snowCap = true,
                                )
                                CloudRole.HELPER -> LumenButton(
                                    text = Localization.tr("cloud.team.revokeHelper"),
                                    onClick = { state.requestTeamRoleChange(member, CloudRole.USER) },
                                    primary = false,
                                    enabled = state.teamBusyUserId == null,
                                )
                                CloudRole.OWNER -> Unit
                            }
                        }
                    }
                    if (state.teamUsers.isEmpty() && !state.teamLoading) {
                        item(key = "team-empty") {
                            Text(
                                Localization.tr("cloud.team.empty"),
                                style = LumenType.Caption,
                                color = LumenColors.TextMuted2,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                    }
                }
            }
        }

        OwnerAnnouncementCard(
            state = state,
            modifier = Modifier.width(400.dp).fillMaxHeight(),
        )
    }
}

@Composable
private fun OwnerAnnouncementCard(
    state: AppState,
    modifier: Modifier = Modifier,
) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var ctaLabel by remember { mutableStateOf("") }
    var ctaUrl by remember { mutableStateOf("") }
    val active = state.activeAnnouncement

    LumenCard(modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                Localization.tr("announcement.cardTitle"),
                style = LumenType.SectionTitle,
                color = LumenColors.Text,
            )
            Text(
                Localization.tr("announcement.cardSubtitle"),
                style = LumenType.Caption,
                color = LumenColors.TextMuted,
            )

            if (active != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(LumenColors.Mint.copy(alpha = 0.10f))
                        .border(1.dp, LumenColors.Mint.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        Localization.tr("announcement.activeLabel"),
                        style = LumenType.Caption,
                        color = LumenColors.Mint,
                    )
                    Text(
                        active.title,
                        style = LumenType.BodyStrong,
                        color = LumenColors.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        active.body,
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    Localization.tr("announcement.noneActive"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted2,
                )
            }

            LumenTextField(
                value = title,
                onValueChange = { if (it.length <= 80) title = it },
                placeholder = Localization.tr("announcement.titlePlaceholder"),
            )
            LumenTextField(
                value = body,
                onValueChange = { if (it.length <= 280) body = it },
                placeholder = Localization.tr("announcement.bodyPlaceholder"),
                singleLine = false,
                minHeight = 84.dp,
            )
            LumenTextField(
                value = ctaLabel,
                onValueChange = { if (it.length <= 32) ctaLabel = it },
                placeholder = Localization.tr("announcement.ctaLabelPlaceholder"),
            )
            LumenTextField(
                value = ctaUrl,
                onValueChange = { if (it.length <= 512) ctaUrl = it },
                placeholder = Localization.tr("announcement.ctaUrlPlaceholder"),
            )

            if (state.announcementSubmitting) {
                LumenIndeterminateBar()
            }
            state.announcementError?.let { err ->
                Text(err, style = LumenType.Caption, color = LumenColors.Rose)
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LumenButton(
                    text = if (state.announcementSubmitting) {
                        Localization.tr("announcement.publishing")
                    } else {
                        Localization.tr("announcement.publish")
                    },
                    onClick = {
                        state.publishAnnouncement(title, body, ctaLabel, ctaUrl) {
                            title = ""
                            body = ""
                            ctaLabel = ""
                            ctaUrl = ""
                        }
                    },
                    enabled = !state.announcementSubmitting && title.isNotBlank() && body.isNotBlank(),
                    height = 36.dp,
                    textStyle = LumenType.Caption,
                    snowCap = true,
                )
                LumenButton(
                    text = Localization.tr("announcement.clearActive"),
                    onClick = state::clearActiveAnnouncement,
                    primary = false,
                    enabled = active != null && !state.announcementSubmitting,
                    height = 36.dp,
                    textStyle = LumenType.Caption,
                )
            }
        }
    }
}

@Composable
private fun TeamRoleConfirmDialog(
    target: CloudUser,
    nextRole: CloudRole,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val bodyKey = if (nextRole == CloudRole.HELPER) {
        "cloud.team.confirmPromoteBody"
    } else {
        "cloud.team.confirmDemoteBody"
    }
    LumenTitledDialog(
        title = Localization.tr("cloud.team.confirmTitle"),
        onDismiss = onDismiss,
        width = 460.dp,
        actions = {
            LumenButton(
                text = if (nextRole == CloudRole.HELPER) {
                    Localization.tr("cloud.team.promoteHelper")
                } else {
                    Localization.tr("cloud.team.revokeHelper")
                },
                onClick = onConfirm,
                snowCap = true,
            )
            LumenButton(
                text = Localization.tr("cloud.tickets.cancel"),
                onClick = onDismiss,
                primary = false,
            )
        },
    ) {
        Text(
            Localization.format(bodyKey, target.username),
            style = LumenType.BodyText,
            color = LumenColors.TextMuted,
        )
    }
}

@Composable
private fun RolePill(role: CloudRole) {
    val (key, tone) = when (role) {
        CloudRole.OWNER -> "cloud.role.owner" to PillTone.Amber
        CloudRole.HELPER -> "cloud.role.helper" to PillTone.Mint
        CloudRole.USER -> "cloud.role.user" to PillTone.Neutral
    }
    LumenPill(text = Localization.tr(key), tone = tone, showDot = role.isStaff)
}

@Composable
private fun TicketStatusPill(status: CloudTicketStatus) {
    val (key, tone) = when (status) {
        CloudTicketStatus.OPEN -> "cloud.ticketStatus.open" to PillTone.Mint
        CloudTicketStatus.IN_PROGRESS -> "cloud.ticketStatus.in_progress" to PillTone.Amber
        CloudTicketStatus.CLOSED -> "cloud.ticketStatus.closed" to PillTone.Neutral
    }
    LumenPill(text = Localization.tr(key), tone = tone, showDot = true)
}

private fun formatTimestamp(epochMs: Long): String =
    if (epochMs <= 0L) "—" else TICKET_TIME_FORMATTER.format(Instant.ofEpochMilli(epochMs))
