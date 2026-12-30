package com.lumen.launcher.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lumen.launcher.servers.FavouriteServer
import com.lumen.launcher.servers.LanWorld
import com.lumen.launcher.servers.ServerList
import com.lumen.launcher.servers.ServerPing
import com.lumen.launcher.servers.ServerQuery
import com.lumen.launcher.servers.ServerSearchResult
import com.lumen.launcher.servers.ServerSort
import com.lumen.launcher.servers.ServerStatus
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import com.lumen.launcher.ui.AppState
import com.lumen.launcher.ui.TAB_HISTORY
import com.lumen.launcher.ui.TAB_LAN
import com.lumen.launcher.ui.TAB_MINE
import com.lumen.launcher.ui.TAB_PUBLIC
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.components.LumenButton
import com.lumen.launcher.ui.components.LumenCard
import com.lumen.launcher.ui.components.LumenChip
import com.lumen.launcher.ui.components.LumenIndeterminateBar
import com.lumen.launcher.ui.components.LumenPill
import com.lumen.launcher.ui.components.LumenTabs
import com.lumen.launcher.ui.components.PillTone
import com.lumen.launcher.ui.components.TactileTextAction
import com.lumen.launcher.ui.components.pressScale
import com.lumen.launcher.ui.components.pressSpec
import com.lumen.launcher.ui.components.tactileSpec
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenDimens
import com.lumen.launcher.ui.theme.LumenType
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Tab indices, shared between the bar and the body so neither can drift. */
// Tab indices live in `AppState.kt` (`TAB_MINE` …) because the presence publisher reads them.

private const val AUTO_REFRESH_MS = 60_000L
private const val SEARCH_DEBOUNCE_MS = 300L

private enum class CatalogFilter { All, Online }

/**
 * Servers: every way the launcher can reach a multiplayer world.
 *
 * Four tabs over one ping cache:
 * * My servers — entries the user added, or LAN worlds they played;
 * * Public — the live catalog with debounced search, direct address pings and sorting;
 * * LAN — the UDP sweep on `224.0.2.60:4445`, with mDNS as a fallback;
 * * History — everything that has answered a ping, newest first.
 *
 * All four read [AppState.servers] and [AppState.serverStatuses]; the tabs only choose which
 * slice to show, so a refresh is one network pass rather than four. Status is refreshed on entry,
 * every [AUTO_REFRESH_MS] while the screen is open, and on demand.
 */
@Composable
fun ServersScreen(state: AppState, modifier: Modifier = Modifier) {
    LaunchedEffect(state) {
        state.loadServers()
        state.loadServerCatalog()
        state.scanLocalNetwork()
        while (true) {
            delay(AUTO_REFRESH_MS)
            state.refreshServers()
        }
    }

    Column(
        modifier
            .fillMaxSize()
            .padding(
                horizontal = LumenDimens.ScreenPadding,
                vertical = LumenDimens.ScreenPaddingVertical,
            ),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(state.strings.servers, style = LumenType.Crumb, color = LumenColors.TextMuted2)
                Spacer(Modifier.height(4.dp))
                Text(RowTitle(state.serverTab), style = LumenType.ScreenTitle, color = LumenColors.Text)
            }
            when (state.serverTab) {
                TAB_LAN -> LumenButton(
                    text = if (state.lanScanning) Localization.format("ui.0227") else Localization.format("ui.0228"),
                    onClick = state::scanLocalNetwork,
                    primary = false,
                    enabled = !state.lanScanning,
                    snowCap = true,
                )

                else -> LumenButton(
                    text = if (state.serversRefreshing) {
                        Localization.tr("servers.refreshingStatuses")
                    } else {
                        Localization.tr("servers.refreshStatuses")
                    },
                    onClick = state::refreshServers,
                    primary = false,
                    enabled = !state.serversRefreshing,
                    snowCap = true,
                )
            }
            Spacer(Modifier.width(10.dp))
            LumenButton(state.strings.addServer, state::openAddServer, snowCap = true)
        }

        Spacer(Modifier.height(16.dp))

        LumenTabs(
            labels = listOf(Localization.format("ui.0229"), Localization.format("ui.0230"), Localization.format("ui.0108"), Localization.format("ui.0231")),
            selectedIndex = state.serverTab,
            onSelect = { state.serverTab = it },
        )

        Spacer(Modifier.height(16.dp))

        if (state.serversRefreshing && (state.serverTab == TAB_MINE || state.serverTab == TAB_PUBLIC)) {
            LumenIndeterminateBar()
            Spacer(Modifier.height(10.dp))
        }
        if (state.lanScanning && state.serverTab == TAB_LAN) {
            LumenIndeterminateBar()
            Spacer(Modifier.height(10.dp))
        }

        Box(Modifier.weight(1f)) {
            when (state.serverTab) {
                TAB_MINE -> FavouritesTab(state)
                TAB_PUBLIC -> PublicTab(state)
                TAB_LAN -> LanTab(state)
                else -> HistoryTab(state)
            }
        }
    }

    state.editingServer?.let { editing ->
        ServerEditorDialog(state, editing, onDismiss = state::closeServerDialog)
    }
}

private fun RowTitle(tab: Int): String = when (tab) {
    TAB_MINE -> Localization.format("ui.0232")
    TAB_PUBLIC -> Localization.format("ui.0233")
    TAB_LAN -> Localization.format("ui.0234")
    else -> Localization.format("ui.0235")
}

// ---------------------------------------------------------------------------
// Tabs
// ---------------------------------------------------------------------------

@Composable
private fun FavouritesTab(state: AppState) {
    val mine = state.servers.filter { it.groupName != ServerList.PUBLIC_GROUP && it.origin != ServerList.ORIGIN_SEEDED }
    if (mine.isEmpty()) {
        EmptyServers(
            title = Localization.format("ui.0236"),
            body = Localization.format("ui.0237"),
            action = Localization.format("ui.0238"),
            onAction = state::openAddServer,
        )
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        items(mine, key = { it.key }) { server ->
            ServerRow(
                state = state,
                server = server,
                status = state.serverStatuses[server.key],
                onEdit = { state.openEditServer(server) },
                onRemove = { state.removeServer(server) },
                onPlay = {
                    state.playServer(server.host, server.port, server.name, server.instanceId)
                    state.serverTab = TAB_MINE
                },
                showSource = false,
            )
        }
    }
}

/**
 * Public catalogue and live search.
 *
 * A debounced query avoids a network pass per keystroke; addresses are classified by
 * [ServerQuery.parseAddress] and get a single immediate status card instead of a catalogue scan.
 * The unfiltered view shows the entire catalog with no 10-row cap, sorted and filtered locally.
 */
@Composable
private fun PublicTab(state: AppState) {
    var query by remember { mutableStateOf(state.serverSearchQuery) }
    var filter by remember { mutableStateOf(CatalogFilter.All) }

    LaunchedEffect(query) {
        if (query.isBlank()) {
            state.searchServers("")
            return@LaunchedEffect
        }
        delay(SEARCH_DEBOUNCE_MS)
        if (ServerQuery.isAddress(query)) {
            state.pingDirectAddress(query)
        } else {
            state.searchServers(query, state.serverSort)
        }
    }

    val directQuery = remember(query) { ServerQuery.isAddress(query) }
    val results = state.serverSearchResults
    val catalog = state.serverCatalog
    val displayed: List<ServerSearchResult> = when {
        query.isBlank() -> catalog.map { entry ->
            // Fall back to the directory snapshot's online/player counts until a direct SLP ping caches latency.
            val status = state.serverStatuses[entry.key] ?: if (
                entry.online || entry.playersMax > 0 || entry.playersOnline > 0
            ) {
                ServerStatus(
                    versionName = entry.version,
                    protocol = null,
                    playersOnline = entry.playersOnline,
                    playersMax = entry.playersMax,
                    samplePlayers = emptyList(),
                    motd = entry.description,
                    motdRaw = entry.description,
                    favicon = null,
                    latencyMs = 0L,
                )
            } else {
                null
            }
            ServerSearchResult(
                name = entry.name,
                host = entry.host,
                port = entry.port,
                description = entry.description,
                version = entry.version,
                tags = entry.tags,
                status = status,
                source = state.serverCatalogSource,
                sourceId = entry.sourceId,
                iconUrl = entry.iconUrl,
            )
        }
        else -> results
    }
    val visible = remember(displayed, filter, state.serverSort) {
        val filtered = if (filter == CatalogFilter.Online) displayed.filter { it.online } else displayed
        when (state.serverSort) {
            ServerSort.PLAYERS -> filtered.sortedWith(
                compareByDescending<ServerSearchResult> { it.playersOnline }
                    .thenBy { it.latencyMs }
                    .thenBy { it.name.lowercase() },
            )
            ServerSort.PING -> filtered.sortedWith(
                compareBy<ServerSearchResult> { it.latencyMs }
                    .thenByDescending { it.playersOnline }
                    .thenBy { it.name.lowercase() },
            )
            ServerSort.NAME -> filtered.sortedBy { it.name.lowercase() }
        }
    }

    Column(Modifier.fillMaxSize()) {
        SearchBar(
            value = query,
            onValueChange = { query = it },
            onClear = { query = "" },
        )
        Spacer(Modifier.height(12.dp))

        if (state.serverCatalogLoading || state.serverSearchLoading) {
            LumenIndeterminateBar()
            Spacer(Modifier.height(10.dp))
        }

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LumenChip(
                text = Localization.format("servers.filterAll"),
                selected = filter == CatalogFilter.All,
                onClick = { filter = CatalogFilter.All },
            )
            LumenChip(
                text = Localization.format("servers.filterOnline"),
                selected = filter == CatalogFilter.Online,
                onClick = { filter = CatalogFilter.Online },
            )
            Spacer(Modifier.weight(1f))
            ServerSort.entries.forEach { sort ->
                LumenChip(
                    text = when (sort) {
                        ServerSort.PLAYERS -> Localization.format("servers.sortPlayers")
                        ServerSort.PING -> Localization.format("servers.sortPing")
                        ServerSort.NAME -> Localization.format("servers.sortName")
                    },
                    selected = state.serverSort == sort,
                    onClick = {
                        state.selectServerSort(sort)
                        if (query.isNotBlank() && !directQuery) state.searchServers(query, sort)
                    },
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (query.isBlank()) {
                    Localization.format("servers.catalogCount", catalog.size)
                } else {
                    Localization.format("servers.resultsCount", visible.size)
                },
                style = LumenType.Caption,
                color = LumenColors.TextMuted2,
                modifier = Modifier.weight(1f),
            )
            if (query.isBlank()) {
                TactileTextAction(
                    text = Localization.format("servers.refreshCatalog"),
                    style = LumenType.Caption,
                    color = LumenColors.Mint,
                    hoverColor = LumenColors.MintBright,
                    onClick = { state.loadServerCatalog(forceRefresh = true) },
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        if (directQuery && query.isNotBlank()) {
            DirectAddressCard(
                state = state,
                query = query,
                result = results.firstOrNull(),
                loading = state.serverSearchLoading,
            )
            return@Column
        }

        if (visible.isEmpty()) {
            val loading = state.serverCatalogLoading || state.serverSearchLoading
            if (loading) {
                Text(
                    Localization.format("servers.loadingCatalog"),
                    style = LumenType.BodyText,
                    color = LumenColors.TextMuted,
                    modifier = Modifier.padding(top = 16.dp),
                )
            } else {
                EmptyServers(
                    title = Localization.format("servers.searchEmptyTitle"),
                    body = Localization.format("servers.searchEmptyBody"),
                    action = Localization.format("servers.clearSearch"),
                    onAction = { query = "" },
                )
            }
            return@Column
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            items(visible, key = { it.key }) { server ->
                CatalogRow(state, server)
            }
        }
    }
}

@Composable
private fun SearchBar(value: String, onValueChange: (String) -> Unit, onClear: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val border by animateColorAsState(
        targetValue = if (focused) LumenColors.Mint else LumenColors.Stroke,
        animationSpec = tactileSpec(140),
        label = "search-border",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(LumenDimens.InputRadius))
            .background(LumenColors.MonoBackground)
            .border(1.dp, border, RoundedCornerShape(LumenDimens.InputRadius))
            .onFocusChanged { focused = it.isFocused }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchGlyph()
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(
                    Localization.format("servers.searchPlaceholder"),
                    style = LumenType.BodyText,
                    color = LumenColors.TextMuted2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = LumenType.BodyText.copy(color = LumenColors.Text),
                cursorBrush = SolidColor(LumenColors.Mint),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            TactileTextAction(
                text = "×",
                style = LumenType.BodyStrong,
                color = LumenColors.TextMuted,
                hoverColor = LumenColors.Text,
                onClick = onClear,
            )
        }
    }
}

@Composable
private fun SearchGlyph() {
    Box(
        Modifier.size(14.dp).drawBehind {
            val w = 1.7.dp.toPx()
            drawCircle(
                color = LumenColors.TextMuted2,
                radius = size.minDimension * 0.34f,
                center = Offset(size.width * 0.42f, size.height * 0.42f),
                style = Stroke(width = w),
            )
            drawLine(
                color = LumenColors.TextMuted2,
                start = Offset(size.width * 0.66f, size.height * 0.66f),
                end = Offset(size.width * 0.94f, size.height * 0.94f),
                strokeWidth = w,
                cap = StrokeCap.Round,
            )
        },
    )
}

@Composable
private fun DirectAddressCard(
    state: AppState,
    query: String,
    result: ServerSearchResult?,
    loading: Boolean,
) {
    val address = ServerQuery.parseAddress(query)
    val saved = remember(state.servers, address) {
        address?.let { target -> state.servers.any { it.host == target.host && it.port == target.port } } == true
    }
    LumenCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Localization.format("servers.directTitle"),
                    style = LumenType.Crumb,
                    color = LumenColors.TextMuted2,
                    modifier = Modifier.weight(1f),
                )
                LumenPill(
                    text = when {
                        loading -> Localization.format("ui.0227")
                        result?.online == true -> Localization.format("servers.directOnline")
                        else -> Localization.format("servers.directOffline")
                    },
                    tone = if (result?.online == true) PillTone.Mint else PillTone.Neutral,
                    showDot = true,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ServerFaviconTile(
                    favicon = result?.status?.favicon,
                    title = result?.name ?: address?.host ?: query,
                    online = result?.online == true,
                    size = 44.dp,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        result?.name ?: address?.host ?: query,
                        style = LumenType.BodyStrong.copy(fontWeight = FontWeight.SemiBold),
                        color = LumenColors.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        address?.key ?: query,
                        style = LumenType.Path.copy(color = LumenColors.TextMuted2),
                    )
                }
            }
            val status = result?.status
            if (status != null) {
                Spacer(Modifier.height(6.dp))
                val motd = motdAnnotated(status)
                if (motd.isNotEmpty()) {
                    Text(
                        motd,
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "${status.playersOnline} / ${status.playersMax}",
                        style = LumenType.Caption,
                        color = LumenColors.Text,
                    )
                    Text(
                        Localization.format("ui.0253", status.latencyMs),
                        style = LumenType.Caption,
                        color = latencyColor(status.latencyMs),
                    )
                    status.versionName?.let {
                        Text(it, style = LumenType.Caption, color = LumenColors.TextMuted2)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LumenButton(
                    text = Localization.tr("servers.playOnServer"),
                    onClick = {
                        val host = address?.host ?: return@LumenButton
                        val port = address.port
                        state.playServer(host, port, result?.name ?: host)
                    },
                    enabled = address != null,
                    height = 36.dp,
                    snowCap = true,
                )
                Spacer(Modifier.width(10.dp))
                LumenButton(
                    text = if (saved) Localization.format("servers.addedToMine") else Localization.format("servers.addToMine"),
                    onClick = {
                        if (address != null) {
                            state.addServer(result?.name ?: address.host, address.host, address.port)
                        }
                    },
                    enabled = address != null && !saved,
                    primary = false,
                    height = 36.dp,
                )
            }
        }
    }
}

@Composable
private fun CatalogRow(state: AppState, server: ServerSearchResult) {
    val status = server.status
    val online = server.online
    LumenCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ServerFaviconTile(
                favicon = status?.favicon,
                title = server.name,
                online = online,
                size = 44.dp,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        server.name,
                        style = LumenType.BodyStrong.copy(fontWeight = FontWeight.SemiBold),
                        color = LumenColors.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(10.dp))
                    LumenPill(
                        text = if (online) Localization.format("ui.0250") else Localization.format("ui.0254"),
                        tone = if (online) PillTone.Mint else PillTone.Neutral,
                        showDot = true,
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    server.key,
                    style = LumenType.Path.copy(color = LumenColors.TextMuted2),
                    maxLines = 1,
                )
                val description = listOfNotNull(server.description, server.version).joinToString(" · ")
                    .ifBlank { null }
                if (description != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        description,
                        style = LumenType.Caption,
                        color = LumenColors.TextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (status != null) {
                Spacer(Modifier.width(16.dp))
                Column(horizontalAlignment = Alignment.End) {
                    if (server.playersMax > 0 || server.playersOnline > 0) {
                        Text(
                            "${server.playersOnline} / ${server.playersMax}",
                            style = LumenType.BodyStrong,
                            color = LumenColors.Text,
                        )
                    }
                    if (status.latencyMs > 0L) {
                        Text(
                            Localization.format("ui.0253", status.latencyMs),
                            style = LumenType.Caption,
                            color = latencyColor(status.latencyMs),
                        )
                    }
                }
            }
            Spacer(Modifier.width(16.dp))
            LumenButton(
                text = Localization.tr("servers.playOnServer"),
                onClick = { state.playServer(server.host, server.port, server.name) },
                height = 36.dp,
                snowCap = true,
            )
        }
    }
}

@Composable
private fun LanTab(state: AppState) {
    var manualHost by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf("25565") }

    Column(Modifier.fillMaxSize()) {
        LumenCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text(
                    Localization.format("ui.0241"),
                    style = LumenType.BodyStrong.copy(fontWeight = FontWeight.SemiBold),
                    color = LumenColors.Text,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    Localization.format("ui.0242"),
                    style = LumenType.Caption,
                    color = LumenColors.TextMuted,
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        LumenTextField(manualHost, { manualHost = it }, "192.168.1.10")
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.widthIn(min = 96.dp, max = 120.dp)) {
                        LumenTextField(
                            manualPort,
                            { value -> manualPort = value.filter(Char::isDigit).take(5) },
                            "25565",
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    val valid = manualHost.isNotBlank() &&
                        (manualPort.toIntOrNull()?.let { it in 1..65535 } ?: false)
                    LumenButton(
                        text = Localization.format("ui.0243"),
                        onClick = {
                            state.playServer(manualHost.trim(), manualPort.toIntOrNull() ?: 25565)
                        },
                        enabled = valid,
                        snowCap = true,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        when {
            state.lanScanning -> Text(
                Localization.format("ui.0244"),
                style = LumenType.BodyText,
                color = LumenColors.TextMuted,
                modifier = Modifier.padding(top = 8.dp),
            )

            state.lanWorlds.isEmpty() -> Text(
                state.lanError ?: Localization.format("ui.0245") +
                    Localization.format("ui.0246"),
                style = LumenType.BodyText,
                color = LumenColors.TextMuted,
                modifier = Modifier.padding(top = 8.dp),
            )

            else -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(state.lanWorlds, key = { "${it.host}:${it.port}" }) { world ->
                    LanRow(state, world)
                }
            }
        }
    }
}

@Composable
private fun HistoryTab(state: AppState) {
    // Recomputed on each entry; the underlying query is a table scan of a small table.
    val history = remember(state.servers) { state.serverHistory() }
    if (history.isEmpty()) {
        EmptyServers(
            title = Localization.format("ui.0247"),
            body = Localization.format("ui.0248"),
            action = Localization.format("ui.0249"),
            onAction = state::refreshServers,
        )
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        items(history, key = { it.key }) { server ->
            ServerRow(
                state = state,
                server = server,
                status = state.serverStatuses[server.key],
                onEdit = { state.openEditServer(server) },
                onRemove = { state.removeServer(server) },
                onPlay = { state.playServer(server.host, server.port, server.name, server.instanceId) },
                showSource = true,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Rows
// ---------------------------------------------------------------------------

/**
 * One saved server.
 *
 * The MOTD is drawn from [ServerStatus.motdRaw] so the author's `§` colours survive; the plain
 * `motd` is the fallback when the server sent no codes at all.
 */
@Composable
private fun ServerRow(
    state: AppState,
    server: FavouriteServer,
    status: ServerStatus?,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    onPlay: () -> Unit,
    showSource: Boolean,
) {
    val online = status != null
    val boundInstance = remember(state.instances, server.instanceId) {
        server.instanceId?.let { id -> state.instances.firstOrNull { it.id == id } }
    }
    LumenCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ServerFaviconTile(
                favicon = status?.favicon,
                title = server.name,
                online = online,
                size = 48.dp,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        server.name,
                        style = LumenType.BodyStrong.copy(fontWeight = FontWeight.SemiBold),
                        color = LumenColors.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(10.dp))
                    LumenPill(
                        text = if (online) Localization.format("ui.0250") else Localization.format("ui.0251"),
                        tone = if (online) PillTone.Mint else PillTone.Neutral,
                        showDot = true,
                    )
                    if (boundInstance != null) {
                        Spacer(Modifier.width(8.dp))
                        LumenPill(
                            text = Localization.format("servers.boundInstanceTag", boundInstance.name),
                            tone = PillTone.Lavender,
                        )
                    }
                    if (showSource) {
                        Spacer(Modifier.width(8.dp))
                        LumenPill(
                            text = sourceLabel(server.origin),
                            tone = if (server.origin == ServerList.ORIGIN_LAN) PillTone.Lavender else PillTone.Neutral,
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        server.key,
                        style = LumenType.Path.copy(color = LumenColors.TextMuted2),
                        maxLines = 1,
                    )
                    val seen = server.lastSeenAt
                    if (showSource && seen != null) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            Localization.format("ui.0252", formatSeen(seen)),
                            style = LumenType.Caption,
                            color = LumenColors.TextMuted2,
                        )
                    }
                }
                if (status != null) {
                    val motd = motdAnnotated(status)
                    if (motd.isNotEmpty()) {
                        Spacer(Modifier.height(5.dp))
                        Text(
                            motd,
                            style = LumenType.Caption,
                            color = LumenColors.TextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (status != null) {
                Spacer(Modifier.width(16.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "${status.playersOnline} / ${status.playersMax}",
                        style = LumenType.BodyStrong,
                        color = LumenColors.Text,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(latencyColor(status.latencyMs)),
                        )
                        Text(
                            Localization.format("ui.0253", status.latencyMs),
                            style = LumenType.Caption,
                            color = latencyColor(status.latencyMs),
                        )
                    }
                    status.versionName?.let {
                        Text(it, style = LumenType.Caption, color = LumenColors.TextMuted2, maxLines = 1)
                    }
                }
                Spacer(Modifier.width(14.dp))
                Sparkline(
                    samples = state.pingHistory[server.key].orEmpty(),
                    color = latencyColor(status.latencyMs),
                )
            }

            Spacer(Modifier.width(16.dp))
            LumenButton(
                text = Localization.tr("servers.playOnServer"),
                onClick = onPlay,
                height = 36.dp,
                snowCap = true,
            )
            Spacer(Modifier.width(8.dp))
            IconAction(Localization.format("ui.0199"), onEdit)
            Spacer(Modifier.width(4.dp))
            IconAction(Localization.format("ui.0216"), onRemove, tone = LumenColors.Rose)
        }
    }
}

/**
 * Decodes and renders a validated SLP PNG server favicon (or a monogram fallback) with a live
 * online/offline status dot.
 */
@Composable
private fun ServerFaviconTile(
    favicon: String?,
    title: String,
    online: Boolean,
    size: Dp = 46.dp,
) {
    val bitmap: ImageBitmap? = remember(favicon) {
        val bytes = ServerPing.decodeFaviconPng(favicon) ?: return@remember null
        runCatching {
            ImageIO.read(ByteArrayInputStream(bytes))?.toComposeImageBitmap()
        }.getOrNull()
    }
    val initial = title.trim().firstOrNull()?.uppercase() ?: "S"
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.size(size)) {
        Box(
            Modifier
                .matchParentSize()
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            if (online) LumenColors.Mint.copy(alpha = 0.22f) else LumenColors.FillMid,
                            LumenColors.Panel2,
                        ),
                    ),
                )
                .border(
                    width = 1.dp,
                    color = if (online) LumenColors.Mint.copy(alpha = 0.42f) else LumenColors.Stroke,
                    shape = shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = initial,
                    style = LumenType.SectionTitle.copy(fontWeight = FontWeight.SemiBold),
                    color = if (online) LumenColors.MintBright else LumenColors.TextMuted,
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .size(11.dp)
                .clip(CircleShape)
                .background(if (online) LumenColors.Mint else LumenColors.TextMuted2)
                .border(2.dp, LumenColors.Panel, CircleShape),
        )
    }
}

@Composable
private fun LanRow(state: AppState, world: LanWorld) {
    val key = "${world.host}:${world.port}"
    val status = state.serverStatuses[key]
    LumenCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        world.motd,
                        style = LumenType.BodyStrong.copy(fontWeight = FontWeight.SemiBold),
                        color = LumenColors.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (status != null) {
                        Spacer(Modifier.width(10.dp))
                        LumenPill(text = Localization.format("ui.0250"), tone = PillTone.Mint, showDot = true)
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(key, style = LumenType.Path.copy(color = LumenColors.TextMuted2))
            }
            if (status != null) {
                Spacer(Modifier.width(16.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "${status.playersOnline} / ${status.playersMax}",
                        style = LumenType.BodyStrong,
                        color = LumenColors.Text,
                    )
                    Text(
                        Localization.format("ui.0253", status.latencyMs),
                        style = LumenType.Caption,
                        color = latencyColor(status.latencyMs),
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            LumenButton(
                text = Localization.format("ui.0243"),
                onClick = { state.playServer(world.host, world.port, world.motd) },
                height = 36.dp,
                snowCap = true,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Bits
// ---------------------------------------------------------------------------

/**
 * Last-30-samples latency chart.
 *
 * Drawn with [Canvas] rather than a chart library: the series is 30 ints, and a dependency for
 * that would be the heaviest thing in the launcher. The baseline is the series maximum, so a
 * server that fluctuates between 30 and 40 ms still shows a shape instead of a flat line; a series
 * that is entirely flat is drawn as a flat line at the vertical centre, which is honest.
 */
@Composable
private fun Sparkline(samples: List<Long>, color: Color) {
    val width = 64.dp
    val height = 22.dp
    Box(
        Modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(6.dp))
            .background(LumenColors.MonoBackground)
            .padding(horizontal = 4.dp, vertical = 3.dp),
    ) {
        if (samples.isEmpty()) return@Box
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val max = samples.max().coerceAtLeast(1L)
            val min = samples.min().coerceAtMost(max)
            val span = (max - min).coerceAtLeast(1L)
            val stepX = if (samples.size > 1) w / (samples.size - 1) else w
            fun y(value: Long): Float = h - ((value - min).toFloat() / span) * h

            if (samples.size == 1) {
                drawCircle(color, radius = 1.6f, center = Offset(w / 2f, h / 2f))
                return@Canvas
            }
            val path = Path()
            samples.forEachIndexed { index, sample ->
                val x = index * stepX
                val py = y(sample)
                if (index == 0) path.moveTo(x, py) else path.lineTo(x, py)
            }
            drawPath(path, color, style = Stroke(width = 1.6f, cap = StrokeCap.Round))
            drawCircle(color, radius = 2f, center = Offset(w, y(samples.last())))
        }
    }
}

/** A small text action; buttons would dominate a row that already has a play button. */
@Composable
private fun IconAction(label: String, onClick: () -> Unit, tone: Color = LumenColors.TextMuted) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = pressSpec(),
        label = "icon-action-press",
    )
    val fill by animateColorAsState(
        targetValue = if (hovered) LumenColors.FillHigh else Color.Transparent,
        animationSpec = tactileSpec(140),
        label = "icon-action-fill",
    )
    val labelColor by animateColorAsState(
        targetValue = if (hovered) LumenColors.Text else tone,
        animationSpec = tactileSpec(140),
        label = "icon-action-color",
    )
    Text(
        label,
        style = LumenType.Caption.copy(color = labelColor),
        modifier = Modifier
            .pressScale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(fill)
            .hoverable(interactionSource = interactionSource)
            .clickable(
                indication = null,
                interactionSource = interactionSource,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        maxLines = 1,
    )
}

@Composable
private fun EmptyServers(
    title: String,
    body: String,
    action: String,
    onAction: () -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.widthIn(max = 420.dp),
        ) {
            Text(title, style = LumenType.ScreenTitle, color = LumenColors.Text)
            Spacer(Modifier.height(8.dp))
            Text(
                body,
                style = LumenType.BodyText,
                color = LumenColors.TextMuted,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            LumenButton(action, onAction, primary = false)
        }
    }
}

private fun latencyColor(ms: Long): Color = when {
    ms <= 80L -> LumenColors.Mint
    ms <= 200L -> LumenColors.Amber
    else -> LumenColors.Rose
}

private fun sourceLabel(origin: String): String = when (origin) {
    ServerList.ORIGIN_LAN -> "LAN"
    ServerList.ORIGIN_SEEDED -> Localization.format("ui.0255")
    else -> Localization.format("ui.0256")
}

private fun formatSeen(timestamp: Long): String = runCatching {
    val locale = if (Localization.isRussian) {
        java.util.Locale.forLanguageTag("ru-RU")
    } else {
        java.util.Locale.ENGLISH
    }
    DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
        .withLocale(locale)
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(timestamp))
}.getOrDefault("—")

/**
 * Turn a MOTD into styled text, honouring the legacy `§` codes.
 *
 * Lives in the app module, not in core: `AnnotatedString` is a Compose type and the core module
 * must stay drawable-free. Codes with no styling (`§k`, unknown letters) are dropped so they never
 * appear as glyphs; `§r` resets every style, exactly as the game client does.
 */
private fun motdAnnotated(status: ServerStatus): AnnotatedString {
    val raw = status.motdRaw.ifBlank { status.motd }
    if (!raw.contains('§')) return AnnotatedString(raw)

    var color: Color? = null
    var bold = false
    var italic = false
    var underline = false
    var strike = false

    fun currentStyle() = SpanStyle(
        color = color ?: LumenColors.TextMuted,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
        textDecoration = when {
            underline && strike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
            underline -> TextDecoration.Underline
            strike -> TextDecoration.LineThrough
            else -> null
        },
    )

    return buildAnnotatedString {
        val run = StringBuilder()
        fun flush() {
            if (run.isEmpty()) return
            pushStyle(currentStyle())
            append(run.toString())
            pop()
            run.clear()
        }
        var index = 0
        while (index < raw.length) {
            val ch = raw[index]
            if (ch == '§' && index + 1 < raw.length) {
                flush()
                when (raw[index + 1].lowercaseChar()) {
                    '0' -> color = Color(0xFF000000)
                    '1' -> color = Color(0xFF0000AA)
                    '2' -> color = Color(0xFF00AA00)
                    '3' -> color = Color(0xFF00AAAA)
                    '4' -> color = Color(0xFFAA0000)
                    '5' -> color = Color(0xFFAA00AA)
                    '6' -> color = Color(0xFFFFAA00)
                    '7' -> color = Color(0xFFAAAAAA)
                    '8' -> color = Color(0xFF555555)
                    '9' -> color = Color(0xFF5555FF)
                    'a' -> color = Color(0xFFC9F0C1)
                    'b' -> color = Color(0xFF75ECEC)
                    'c' -> color = Color(0xFFF59898)
                    'd' -> color = LumenColors.Lavender
                    'e' -> color = LumenColors.Amber
                    'f' -> color = LumenColors.Text
                    'l' -> bold = true
                    'm' -> strike = true
                    'n' -> underline = true
                    'o' -> italic = true
                    'r' -> {
                        color = null; bold = false; italic = false; underline = false; strike = false
                    }
                    else -> Unit // §k (obfuscated) and unknown letters: drop the code
                }
                index += 2
            } else {
                run.append(ch)
                index++
            }
        }
        flush()
    }
}

// ---------------------------------------------------------------------------
// Add / edit dialog
// ---------------------------------------------------------------------------

/**
 * Add or edit a server.
 *
 * Validation is per field and worded for the user: an empty host, a host with a scheme in it, a
 * port out of 1–65535. The Save button stays disabled until both are acceptable, and the reason is
 * printed under the field, so the dialog never rejects a press without saying why.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ServerEditorDialog(state: AppState, editing: FavouriteServer, onDismiss: () -> Unit) {
    val creating = editing.id <= 0L
    var name by remember(editing.id, editing.host) { mutableStateOf(if (creating) "" else editing.name) }
    var address by remember(editing.id, editing.host) { mutableStateOf(editing.host) }
    var portText by remember(editing.id, editing.host) { mutableStateOf(editing.port.toString()) }
    var group by remember(editing.id, editing.host) { mutableStateOf(editing.groupName) }
    var boundInstanceId by remember(editing.id, editing.host, editing.instanceId) {
        mutableStateOf(editing.instanceId)
    }

    val cleanHost = address.trim()
        .removePrefix("minecraft://")
        .removeSuffix("/")
        .substringBefore(':')

    val hostError = when {
        cleanHost.isBlank() -> null // not an error yet: the user has not typed anything
        cleanHost.contains(' ') -> Localization.format("ui.0257")
        cleanHost.startsWith("http") -> Localization.format("ui.0258")
        else -> null
    }
    val portValue = portText.toIntOrNull()
    val portError = when {
        portText.isBlank() -> null
        portValue == null -> Localization.format("ui.0259")
        portValue !in 1..65535 -> Localization.format("ui.0260")
        else -> null
    }
    val valid = cleanHost.isNotBlank() && hostError == null && portValue != null && portError == null

    LumenDialog(onDismiss = onDismiss, width = 500.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .verticalScroll(rememberScrollState())
                .padding(26.dp),
        ) {
            Text(
                if (creating) Localization.format("ui.0261") else Localization.format("ui.0262"),
                style = LumenType.ScreenTitle,
                color = LumenColors.Text,
            )
            Spacer(Modifier.height(18.dp))

            FieldLabel(Localization.format("ui.0263"))
            LumenTextField(name, { name = it }, Localization.format("ui.0264"))
            Spacer(Modifier.height(14.dp))

            FieldLabel(Localization.format("ui.0265"))
            LumenTextField(
                address,
                { value -> address = value.trim().take(120) },
                "play.example.com",
            )
            if (hostError != null) {
                Spacer(Modifier.height(6.dp))
                Text(hostError, style = LumenType.Caption, color = LumenColors.Rose)
            }
            Spacer(Modifier.height(14.dp))

            FieldLabel(Localization.format("ui.0266"))
            LumenTextField(
                portText,
                { value -> portText = value.filter(Char::isDigit).take(5) },
                "25565",
            )
            if (portError != null) {
                Spacer(Modifier.height(6.dp))
                Text(portError, style = LumenType.Caption, color = LumenColors.Rose)
            }
            Spacer(Modifier.height(14.dp))

            FieldLabel(Localization.format("ui.0267"))
            LumenTextField(group, { group = it.take(48) }, Localization.format("ui.0229"))

            Spacer(Modifier.height(14.dp))
            FieldLabel(Localization.tr("servers.boundInstanceLabel"))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LumenChip(
                    text = Localization.tr("servers.boundInstanceActive"),
                    selected = boundInstanceId == null,
                    onClick = { boundInstanceId = null },
                )
                for (inst in state.instances) {
                    LumenChip(
                        text = inst.name,
                        selected = boundInstanceId == inst.id,
                        onClick = { boundInstanceId = inst.id },
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (!creating) {
                    LumenButton(
                        text = Localization.format("ui.0216"),
                        onClick = {
                            state.removeServer(editing)
                            onDismiss()
                        },
                        primary = false,
                    )
                    Spacer(Modifier.width(10.dp))
                }
                LumenButton(state.strings.cancel, onDismiss, primary = false)
                Spacer(Modifier.width(10.dp))
                LumenButton(
                    text = if (creating) state.strings.addServer else Localization.format("ui.0268"),
                    onClick = {
                        state.saveServer(
                            editing.copy(
                                name = name.trim().ifEmpty { cleanHost },
                                host = cleanHost,
                                port = portValue ?: 25565,
                                groupName = group.trim().ifEmpty { Localization.format("ui.0229") },
                                instanceId = boundInstanceId,
                            ),
                        )
                        onDismiss()
                    },
                    enabled = valid,
                )
            }
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, style = LumenType.Crumb, color = LumenColors.TextMuted2)
    Spacer(Modifier.height(7.dp))
}
