package com.lumen.launcher.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.lumen.launcher.Version
import com.lumen.launcher.ui.components.LumenButton
import com.lumen.launcher.ui.components.LumenIndeterminateBar
import com.lumen.launcher.ui.components.LumenPill
import com.lumen.launcher.ui.components.PillTone
import com.lumen.launcher.ui.components.SkinHeadAvatar
import com.lumen.launcher.ui.components.haloColor
import com.lumen.launcher.ui.components.lumenFocusRing
import com.lumen.launcher.ui.components.pressScale
import com.lumen.launcher.ui.components.pressSpec
import com.lumen.launcher.ui.components.reduceMotion
import com.lumen.launcher.ui.components.screenTransitionMillis
import com.lumen.launcher.ui.components.tactileSpec
import com.lumen.launcher.ui.effects.ForegroundSnowOverlay
import com.lumen.launcher.ui.effects.SantaHatAvatarBox
import com.lumen.launcher.ui.effects.ShellBackdrop
import com.lumen.launcher.ui.effects.SnowOverlay
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.screens.DiagnosticsScreen
import com.lumen.launcher.ui.screens.CloneInstanceDialog
import com.lumen.launcher.ui.screens.ExternalLauncherImportDialog
import com.lumen.launcher.ui.screens.HelpScreen
import com.lumen.launcher.ui.screens.HomeScreen
import com.lumen.launcher.ui.screens.ImportSharedModpackDialog
import com.lumen.launcher.ui.screens.InstanceEditorDialog
import com.lumen.launcher.ui.screens.LibraryScreen
import com.lumen.launcher.ui.screens.LoginScreen
import com.lumen.launcher.ui.screens.ServersScreen
import com.lumen.launcher.ui.screens.SettingsScreen
import com.lumen.launcher.ui.screens.ShareModpackDialog
import com.lumen.launcher.ui.screens.ShareSyncDialog
import com.lumen.launcher.ui.screens.SplashScreen
import com.lumen.launcher.ui.screens.UpdateDialog
import com.lumen.launcher.ui.theme.LocalLumenTheme
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenDimens
import com.lumen.launcher.ui.theme.LumenThemeState
import com.lumen.launcher.ui.theme.LumenType
import com.lumen.launcher.web.WebContentKind
import java.awt.Frame
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import java.awt.event.WindowStateListener
import kotlin.math.roundToInt

/**
 * Sidebar destinations that expose a hover tooltip pill in the shell overlay.
 *
 * Centralising destinations lets [LumenShell] hold a single `hoveredNavItem` state so at most one
 * tooltip can ever be open at a time, eliminating dual-hover and AWT Popup exit-stealing bugs.
 */
internal enum class NavDestination(
    val screen: Screen,
    val icon: RailIcon,
    val labelKey: String,
) {
    HOME(Screen.Home, RailIcon.Home, "nav.home"),
    LIBRARY(Screen.Library, RailIcon.Library, "nav.library"),
    SERVERS(Screen.Servers, RailIcon.Servers, "nav.servers"),
    MONITORING(Screen.Diagnostics, RailIcon.Diagnostics, "nav.monitoring"),
    HELP(Screen.Help, RailIcon.Help, "nav.help"),
    SETTINGS(Screen.Settings, RailIcon.Settings, "nav.settings"),
}

/**
 * The window contents: a fixed 78 dp rail and the animated screen area.
 *
 * The rail is absent on splash and login — exactly as the mockup does, so the first impression
 * is a full-bleed brand moment and the second is the sign-in card, with navigation only
 * appearing once there is something to navigate to.
 */
@Composable
fun LumenShell(state: AppState, window: Window, onCloseRequest: () -> Unit) {
    // Discord Rich Presence has to follow the user around the whole shell, not just the moment
    // the game launches. This watches the three things the card reports — the screen, and the
    // active tab of the two screens that have tabs — and republishes whenever any of them
    // changes. Without it, a user who switched to the shaders tab kept a presence frozen on
    // whatever screen launched the game, which reads as a stale/lying card.
    //
    // The playing card is deliberately excluded: `publishPresence` owns that one, because it
    // also carries the session's start timestamp for Discord's elapsed counter.
    val presenceScreen = state.screen
    val presenceTab = state.selectedTab
    val presenceServerTab = state.serverTab
    LaunchedEffect(presenceScreen, presenceTab, presenceServerTab) {
        state.publishPresenceForCurrentActivity()
    }

    // Single shared sidebar tooltip state: at most one nav pill can be visible, rendered in the
    // shell's top overlay without any AWT Popup or pointer interception.
    var hoveredNavItem by remember { mutableStateOf<NavDestination?>(null) }
    val navItemCenterY = remember { mutableStateMapOf<NavDestination, Float>() }
    var shellRootTopY by remember { mutableFloatStateOf(0f) }

    // Track minimized / hidden-to-tray and focus state so GIFs, animations, and ticket polling pause automatically.
    var windowMinimized by remember(window) {
        mutableStateOf(
            !window.isVisible || ((window as? Frame)?.extendedState?.and(Frame.ICONIFIED) ?: 0) != 0,
        )
    }
    var windowFocused by remember(window) {
        mutableStateOf(window.isFocused)
    }

    LaunchedEffect(windowMinimized, windowFocused) {
        state.windowActive = !windowMinimized && windowFocused
    }

    DisposableEffect(window) {
        val focusListener = object : WindowFocusListener {
            override fun windowGainedFocus(e: WindowEvent?) {
                windowFocused = true
            }
            override fun windowLostFocus(e: WindowEvent?) {
                hoveredNavItem = null
                windowFocused = false
            }
        }
        val windowListener = object : WindowAdapter() {
            override fun windowActivated(e: WindowEvent?) {
                windowFocused = true
            }

            override fun windowDeactivated(e: WindowEvent?) {
                hoveredNavItem = null
                windowFocused = false
            }

            override fun windowIconified(e: WindowEvent?) {
                hoveredNavItem = null
                windowMinimized = true
            }

            override fun windowDeiconified(e: WindowEvent?) {
                windowMinimized = false
            }
        }
        val stateListener = WindowStateListener { e ->
            val iconified = (e.newState and Frame.ICONIFIED) != 0
            windowMinimized = iconified || !window.isVisible
            if (iconified) hoveredNavItem = null
        }
        val componentListener = object : ComponentAdapter() {
            override fun componentHidden(e: ComponentEvent?) {
                hoveredNavItem = null
                windowMinimized = true
            }

            override fun componentShown(e: ComponentEvent?) {
                val iconified = ((window as? Frame)?.extendedState?.and(Frame.ICONIFIED) ?: 0) != 0
                windowMinimized = iconified
            }
        }

        window.addWindowFocusListener(focusListener)
        window.addWindowListener(windowListener)
        window.addWindowStateListener(stateListener)
        window.addComponentListener(componentListener)
        onDispose {
            window.removeWindowFocusListener(focusListener)
            window.removeWindowListener(windowListener)
            window.removeWindowStateListener(stateListener)
            window.removeComponentListener(componentListener)
        }
    }

    val overlayBlocksTooltips = state.screen == Screen.Splash ||
        state.screen == Screen.Login ||
        state.launching ||
        state.gameRunning ||
        state.instanceEditor != null ||
        state.cloneDialogTarget != null ||
        state.externalImportDialogOpen ||
        state.shareSyncDialogOpen ||
        state.shaderLoaderPrompt != null ||
        state.updateDialogOpen

    LaunchedEffect(state.screen, overlayBlocksTooltips) {
        hoveredNavItem = null
    }

    val themeConfig = state.themeConfig
    val themePalette = state.themePalette
    CompositionLocalProvider(LocalLumenTheme provides LumenThemeState(themeConfig, themePalette)) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    shellRootTopY = coords.positionInWindow().y
                },
        ) {
            ShellBackdrop(
                config = themeConfig,
                modifier = Modifier.matchParentSize(),
                paused = windowMinimized,
                onImageLoadFailed = state::reportBackgroundImageFailed,
            )
            SnowOverlay(
                config = themeConfig,
                modifier = Modifier.matchParentSize(),
                paused = windowMinimized,
            )

            Column(Modifier.fillMaxSize()) {
                // The caption lives above *every* screen, including splash and login. The window is
                // `undecorated`, so omitting it on those screens would leave a window that cannot be
                // moved, minimised or closed at all during the first seconds of the app's life.
                LumenTitleBar(
                    window = window,
                    title = Version.displayName,
                    subtitle = state.screenTitle(),
                    onCloseRequest = onCloseRequest,
                    updateVersion = state.titleBarUpdateVersion,
                    onUpdateClick = state::openUpdateDialog,
                )

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (state.screen) {
                        Screen.Splash -> SplashContent(state)
                        Screen.Login -> LoginContent(state)
                        else -> SignedInShell(
                            state = state,
                            hoveredNavItem = hoveredNavItem,
                            onHoverNav = { dest ->
                                if (!overlayBlocksTooltips) hoveredNavItem = dest
                            },
                            onExitNav = { dest ->
                                if (hoveredNavItem == dest) hoveredNavItem = null
                            },
                            onClearHover = { hoveredNavItem = null },
                            onNavCenterY = { dest, centerY -> navItemCenterY[dest] = centerY },
                        )
                    }
                }
            }

            // Light semi-transparent foreground snowfall over cards, rail, and title bar so winter
            // weather reads across the whole window without intercepting any pointer input.
            ForegroundSnowOverlay(
                config = themeConfig,
                modifier = Modifier.matchParentSize().zIndex(10f),
                paused = windowMinimized,
            )

            // Non-interactive overlay layer for the single active sidebar tooltip pill.
            RailTooltipOverlay(
                hoveredNavItem = if (overlayBlocksTooltips) null else hoveredNavItem,
                activeScreen = state.screen,
                navItemCenterY = navItemCenterY,
                shellRootTopY = shellRootTopY,
                modifier = Modifier.matchParentSize().zIndex(20f),
            )

            AnimatedVisibility(
                visible = state.isFileDropHovering && state.loggedIn,
                enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(140)),
                exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(120)),
                modifier = Modifier.matchParentSize().zIndex(30f),
            ) {
                FileDropOverlay(Modifier.fillMaxSize())
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Splash / login — no rail
// ---------------------------------------------------------------------------

@Composable
private fun SplashContent(state: AppState) {
    AnimatedContent(
        targetState = state.screen,
        transitionSpec = { shellTransition() },
        label = "splash-content",
    ) {
        SplashScreen(
            progress = state.launchProgress,
            caption = state.launchStage ?: state.strings.loading,
            hint = state.strings.splashHint,
        )
    }
}

@Composable
private fun LoginContent(state: AppState) {
    LoginScreen(
        deviceCode = state.deviceCode,
        verificationUri = state.verificationUri,
        onSignIn = state::signInWithMicrosoft,
        onOffline = state::signInOffline,
        signInError = state.authError,
    )
}

// ---------------------------------------------------------------------------
// Signed-in shell
// ---------------------------------------------------------------------------

@Composable
private fun SignedInShell(
    state: AppState,
    hoveredNavItem: NavDestination?,
    onHoverNav: (NavDestination) -> Unit,
    onExitNav: (NavDestination) -> Unit,
    onClearHover: () -> Unit,
    onNavCenterY: (NavDestination, Float) -> Unit,
) {
    Row(Modifier.fillMaxSize()) {
        Rail(
            state = state,
            hoveredNavItem = hoveredNavItem,
            onHoverNav = onHoverNav,
            onExitNav = onExitNav,
            onClearHover = onClearHover,
            onNavCenterY = onNavCenterY,
        )
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                // Entering the main content area guarantees any rail tooltip clears immediately
                // even if a fast pointer sweep skips an intermediate exit event.
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.type == PointerEventType.Enter) {
                                onClearHover()
                            }
                        }
                    }
                },
        ) {
            Column(Modifier.fillMaxSize()) {
                BannerStrip(state)
                Crossfade(
                    targetState = state.screen,
                    animationSpec = tween(screenTransitionMillis),
                    modifier = Modifier.weight(1f),
                    label = "screen-content",
                ) { screen ->
                    when (screen) {
                        Screen.Home -> HomeScreen(state)
                        Screen.Library -> LibraryScreen(state)
                        Screen.Servers -> ServersScreen(state)
                        Screen.Settings -> SettingsScreen(state)
                        Screen.Diagnostics -> DiagnosticsScreen(state)
                        Screen.Help -> HelpScreen(state)
                        else -> HomeScreen(state)
                    }
                }
            }
            PendingDownloadBanner(
                state = state,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            if (state.launching || state.gameRunning) LaunchOverlay(state)
            if (state.instanceEditor != null) InstanceEditorDialog(state)
            if (state.updateDialogOpen && state.availableUpdate != null) {
                UpdateDialog(state = state, onDismiss = state::dismissUpdateDialog)
            }
            if (state.shareDialogOpen) {
                ShareModpackDialog(state = state, onDismiss = state::closeShareModpackDialog)
            }
            if (state.importShareDialogOpen) {
                ImportSharedModpackDialog(state = state, onDismiss = state::closeImportShareDialog)
            }
            if (state.shareSyncDialogOpen) {
                ShareSyncDialog(state = state, onDismiss = state::closeShareSyncDialog)
            }
            if (state.cloneDialogTarget != null) {
                CloneInstanceDialog(state = state, onDismiss = state::closeCloneInstanceDialog)
            }
            if (state.externalImportDialogOpen) {
                ExternalLauncherImportDialog(state = state, onDismiss = state::closeExternalImportDialog)
            }
        }
    }
}

/** Section shown in the caption next to the brand name ("Lumen · Library"). */
private fun AppState.screenTitle(): String =
    when (screen) {
        Screen.Home -> strings.home
        Screen.Library -> strings.library
        Screen.Servers -> strings.servers
        Screen.Settings -> strings.settings
        Screen.Diagnostics -> strings.diagnostics
        Screen.Help -> strings.help
        else -> ""
    }

private fun shellTransition(): ContentTransform =
    (fadeIn(tween(screenTransitionMillis)) + slideInVertically(tween(screenTransitionMillis)) { height -> (height / 90).coerceAtLeast(1) })
        .togetherWith(fadeOut(tween((screenTransitionMillis * 0.8f).toInt())))

// ---------------------------------------------------------------------------
// Rail
// ---------------------------------------------------------------------------

@Composable
private fun Rail(
    state: AppState,
    hoveredNavItem: NavDestination?,
    onHoverNav: (NavDestination) -> Unit,
    onExitNav: (NavDestination) -> Unit,
    onClearHover: () -> Unit,
    onNavCenterY: (NavDestination, Float) -> Unit,
) {
    Column(
        Modifier
            .width(LumenDimens.RailWidth)
            .fillMaxHeight()
            .background(LumenColors.Bg.copy(alpha = 0.7f))
            .drawBehind {
                val x = size.width - 1f
                drawLine(LumenColors.Stroke, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            }
            // Clear the shared tooltip state whenever the pointer exits the sidebar bounds.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        when (event.type) {
                            PointerEventType.Exit -> onClearHover()
                            PointerEventType.Move -> {
                                val pos = event.changes.firstOrNull()?.position
                                if (pos != null &&
                                    (pos.x < 0f || pos.x > size.width || pos.y < 0f || pos.y > size.height)
                                ) {
                                    onClearHover()
                                }
                            }

                            else -> Unit
                        }
                    }
                }
            }
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BrandTile()
        Spacer(Modifier.height(28.dp))

        NavDestination.entries.forEachIndexed { index, destination ->
            if (index > 0) Spacer(Modifier.height(LumenDimens.RailButtonGap))
            RailButton(
                state = state,
                destination = destination,
                hovered = hoveredNavItem == destination,
                onHover = { onHoverNav(destination) },
                onExit = { onExitNav(destination) },
                onClearHover = onClearHover,
                onCenterY = { y -> onNavCenterY(destination, y) },
            )
        }

        Spacer(Modifier.weight(1f))
        Avatar(state)
    }
}

/** 44 dp mint-gradient brand tile with the Lumen diamond mark. */
@Composable
private fun BrandTile() {
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(listOf(LumenColors.MintBright, LumenColors.MintDeep)),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(18.dp)
                .drawBehind {
                    // An original four-point "lumen" spark: two crossing lens shapes.
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(size.width / 2f, 0f)
                        cubicTo(size.width, size.height * 0.32f, size.width, size.height * 0.68f, size.width / 2f, size.height)
                        cubicTo(0f, size.height * 0.68f, 0f, size.height * 0.32f, size.width / 2f, 0f)
                        close()
                    }
                    drawPath(path, LumenColors.OnMint)
                },
        )
    }
}

@Composable
private fun RailButton(
    state: AppState,
    destination: NavDestination,
    hovered: Boolean,
    onHover: () -> Unit,
    onExit: () -> Unit,
    onClearHover: () -> Unit,
    onCenterY: (Float) -> Unit,
) {
    val active = state.screen == destination.screen
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = pressSpec(),
        label = "rail-press",
    )
    val highlight by animateColorAsState(
        targetValue = when {
            active -> LumenColors.Mint.copy(alpha = 0.14f)
            hovered || focused -> LumenColors.Mint.copy(alpha = 0.10f)
            else -> Color.Transparent
        },
        animationSpec = tactileSpec(150),
        label = "rail-highlight",
    )
    val glyph by animateColorAsState(
        targetValue = when {
            active -> LumenColors.MintBright
            hovered || focused -> LumenColors.Text
            else -> LumenColors.TextMuted
        },
        animationSpec = tactileSpec(150),
        label = "rail-glyph",
    )

    val borderColor by animateColorAsState(
        targetValue = when {
            active -> LumenColors.Mint.copy(alpha = 0.7f)
            hovered -> LumenColors.Stroke2
            else -> Color.Transparent
        },
        animationSpec = tactileSpec(150),
        label = "rail-border",
    )

    Box(
        Modifier
            .width(LumenDimens.RailWidth)
            .height(LumenDimens.RailButtonSize)
            .onGloballyPositioned { coords ->
                onCenterY(coords.positionInWindow().y + coords.size.height / 2f)
            },
        contentAlignment = Alignment.Center,
    ) {
        if (active) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .width(LumenDimens.RailIndicatorWidth)
                    .height(LumenDimens.RailIndicatorHeight)
                    .background(LumenColors.Mint, RoundedCornerShape(999.dp))
                    .drawBehind {
                        drawRoundRect(
                            brush = SolidColor(LumenColors.MintGlow),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width),
                            style = Stroke(width = 6f),
                        )
                    },
            )
        }
        Box(
            Modifier
                .align(Alignment.Center)
                .size(LumenDimens.RailButtonSize)
                .pressScale(scale)
                .focusRequester(focus)
                .focusable()
                .onFocusChanged { focused = it.hasFocus }
                .lumenFocusRing(focused, RoundedCornerShape(13.dp))
                .clip(RoundedCornerShape(13.dp))
                .background(highlight)
                .border(1.25.dp, borderColor, RoundedCornerShape(13.dp))
                // Observe Enter/Exit on the Initial pass without consuming events so click
                // handling stays intact and the single shell tooltip state updates reliably.
                .pointerInput(destination) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            when (event.type) {
                                PointerEventType.Enter -> onHover()
                                PointerEventType.Exit -> onExit()
                                else -> Unit
                            }
                        }
                    }
                }
                .clickable(
                    indication = null,
                    interactionSource = interactionSource,
                    onClick = {
                        onClearHover()
                        state.screen = destination.screen
                    },
                )
                .drawBehind {
                    val iconSize = LumenDimens.RailIconBox.toPx()
                    translate(
                        (size.width - iconSize) / 2f,
                        (size.height - iconSize) / 2f,
                    ) {
                        drawRailIcon(destination.icon, glyph, iconSize)
                    }
                },
        )
        if (destination == NavDestination.HELP && state.hasUnreadTickets) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-14).dp, y = 4.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(LumenColors.MintBright)
                    .border(1.5.dp, LumenColors.Bg, CircleShape),
            )
        }
    }
}

/**
 * Top overlay layer inside [LumenShell] rendering at most one slide-out tooltip pill.
 *
 * Carries zero pointer modifiers so mouse events pass straight through to underlying controls and
 * can never swallow a sidebar button's [PointerEventType.Exit].
 */
@Composable
private fun RailTooltipOverlay(
    hoveredNavItem: NavDestination?,
    activeScreen: Screen,
    navItemCenterY: Map<NavDestination, Float>,
    shellRootTopY: Float,
    modifier: Modifier = Modifier,
) {
    // Keep the last hovered destination while animating out so the pill fades cleanly in place.
    var displayed by remember { mutableStateOf<NavDestination?>(null) }
    var wasVisible by remember { mutableStateOf(false) }
    var pillHeightPx by remember { mutableIntStateOf(0) }
    val animatedCenterY = remember { Animatable(0f) }

    val targetCenterY = hoveredNavItem?.let { navItemCenterY[it] }?.minus(shellRootTopY)
    LaunchedEffect(hoveredNavItem, targetCenterY) {
        if (hoveredNavItem != null && targetCenterY != null) {
            displayed = hoveredNavItem
            if (!wasVisible || reduceMotion) {
                animatedCenterY.snapTo(targetCenterY)
            } else {
                animatedCenterY.animateTo(targetCenterY, tween(145))
            }
            wasVisible = true
        } else {
            wasVisible = false
        }
    }

    val visible = hoveredNavItem != null && targetCenterY != null
    val shown = displayed ?: return
    val density = LocalDensity.current
    val offsetX = with(density) { (LumenDimens.RailWidth + 8.dp).roundToPx() }
    val offsetY = (animatedCenterY.value - pillHeightPx / 2f).roundToInt().coerceAtLeast(0)

    val enter = if (reduceMotion) {
        EnterTransition.None
    } else {
        slideInHorizontally(tween(155)) { -it / 3 } + fadeIn(tween(155))
    }
    val exit = if (reduceMotion) {
        ExitTransition.None
    } else {
        slideOutHorizontally(tween(145)) { -it / 3 } + fadeOut(tween(145))
    }

    Box(modifier) {
        Box(
            Modifier
                .offset { IntOffset(offsetX, offsetY) }
                .onSizeChanged { pillHeightPx = it.height },
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = enter,
                exit = exit,
            ) {
                RailTooltipPill(
                    label = Localization.tr(shown.labelKey),
                    active = activeScreen == shown.screen,
                )
            }
        }
    }
}

/** Glassmorphism slide-out pill showing the localized name of a sidebar tab on hover. */
@Composable
private fun RailTooltipPill(label: String, active: Boolean) {
    val shape = RoundedCornerShape(11.dp)
    Box(
        Modifier
            .padding(vertical = 2.dp, horizontal = 2.dp)
            .shadow(elevation = 10.dp, shape = shape, clip = false)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        LumenColors.Panel2.copy(alpha = 0.96f),
                        LumenColors.Panel.copy(alpha = 0.90f),
                    ),
                ),
            )
            .border(
                width = 1.dp,
                color = if (active) LumenColors.Mint.copy(alpha = 0.55f) else LumenColors.Stroke2,
                shape = shape,
            )
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = LumenType.BodyStrong.copy(fontWeight = FontWeight.Medium),
            color = if (active) LumenColors.MintBright else LumenColors.Text,
            maxLines = 1,
        )
    }
}

@Composable
private fun Avatar(state: AppState) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = pressSpec(),
        label = "avatar-press",
    )
    val border by animateColorAsState(
        targetValue = if (hovered) LumenColors.MintBright else LumenColors.Stroke2,
        animationSpec = tactileSpec(140),
        label = "avatar-border",
    )
    val glow by animateColorAsState(
        targetValue = haloColor(hovered, false),
        animationSpec = tactileSpec(140),
        label = "avatar-glow",
    )
    // Draw the Santa hat on an unclipped wrapper around the circular avatar so the conical cap
    // and pom-pom sit cleanly above the circle rather than being cut by CircleShape.
    SantaHatAvatarBox(modifier = Modifier.pressScale(scale)) {
        Box(
            Modifier
                .size(38.dp)
                .background(glow, CircleShape)
                .padding(2.dp)
                .clip(CircleShape)
                .border(1.dp, border, CircleShape)
                .hoverable(interactionSource = interactionSource)
                .clickable(
                    indication = null,
                    interactionSource = interactionSource,
                    onClick = { state.screen = Screen.Settings },
                ),
            contentAlignment = Alignment.Center,
        ) {
            SkinHeadAvatar(
                skin = state.skinBitmap,
                fallbackInitial = state.accountInitial,
                size = 34.dp,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Banner strip
// ---------------------------------------------------------------------------

@Composable
private fun BannerStrip(state: AppState) {
    val banner = state.banner ?: return
    val accent = when (banner.tone) {
        BannerTone.Error -> LumenColors.Rose
        BannerTone.Warning -> LumenColors.Amber
        BannerTone.Info -> LumenColors.Lavender
        BannerTone.Success -> LumenColors.Mint
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = LumenDimens.ScreenPadding, vertical = 10.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.08f))
            .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).background(accent, CircleShape))
        Spacer(Modifier.width(10.dp))
        Text(
            text = banner.text,
            style = LumenType.BodyText,
            color = LumenColors.Text,
            modifier = Modifier.weight(1f),
        )
        if (banner.actionLabel != null) {
            Spacer(Modifier.width(12.dp))
            BannerAction(
                text = banner.actionLabel,
                color = accent,
                onClick = { state.handleAction(banner.action) },
            )
        }
        Spacer(Modifier.width(12.dp))
        BannerAction(
            text = "×",
            color = LumenColors.TextMuted,
            onClick = state::dismissBanner,
        )
    }
}

@Composable
private fun BannerAction(text: String, color: Color, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = pressSpec(),
        label = "banner-press",
    )
    val labelColor by animateColorAsState(
        targetValue = if (hovered) LumenColors.Text else color,
        animationSpec = tactileSpec(140),
        label = "banner-label",
    )
    Text(
        text = text,
        style = LumenType.BodyStrong.copy(color = labelColor),
        modifier = Modifier
            .pressScale(scale)
            .hoverable(interactionSource = interactionSource)
            .clickable(
                indication = null,
                interactionSource = interactionSource,
                onClick = onClick,
            ),
    )
}

// ---------------------------------------------------------------------------
// Pending Downloads watcher banner & Drag-and-Drop overlay
// ---------------------------------------------------------------------------

/**
 * Floating suggestion card shown whenever the Downloads folder watcher detects a new
 * Minecraft mod, shader, resource pack, datapack or modpack archive.
 */
@Composable
private fun PendingDownloadBanner(state: AppState, modifier: Modifier = Modifier) {
    // Keep the last pending item during exit animation so the card slides out smoothly instead of snapping empty.
    var displayed by remember { mutableStateOf(state.pendingDownloadedContent) }
    state.pendingDownloadedContent?.let { displayed = it }
    val visible = state.pendingDownloadedContent != null
    val enter = if (reduceMotion) {
        EnterTransition.None
    } else {
        slideInVertically(tween(180)) { it / 2 } + fadeIn(tween(180))
    }
    val exit = if (reduceMotion) {
        ExitTransition.None
    } else {
        slideOutVertically(tween(150)) { it / 2 } + fadeOut(tween(150))
    }

    AnimatedVisibility(
        visible = visible,
        enter = enter,
        exit = exit,
        modifier = modifier,
    ) {
        val pending = displayed ?: return@AnimatedVisibility
        val instanceName = state.selectedInstance?.name ?: state.strings.noInstance
        val shape = RoundedCornerShape(14.dp)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LumenDimens.ScreenPadding, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .shadow(elevation = 14.dp, shape = shape, clip = false)
                    .clip(shape)
                    .background(LumenColors.Panel2.copy(alpha = 0.96f))
                    .border(1.dp, LumenColors.Mint.copy(alpha = 0.45f), shape)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(8.dp).background(LumenColors.Mint, CircleShape))
                LumenPill(
                    text = pendingKindLabel(pending.kind),
                    tone = pendingKindTone(pending.kind),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = Localization.format("webInstall.pendingTitle", pending.fileName),
                        style = LumenType.BodyStrong,
                        color = LumenColors.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                LumenButton(
                    text = Localization.format("webInstall.installInto", instanceName),
                    onClick = { state.installPendingDownload(pending) },
                    enabled = state.selectedInstance != null && !state.webInstallInFlight,
                    height = 34.dp,
                    textStyle = LumenType.Caption,
                    snowCap = true,
                )
                LumenButton(
                    text = Localization.tr("webInstall.hide"),
                    onClick = { state.dismissPendingDownload(pending) },
                    primary = false,
                    height = 34.dp,
                    textStyle = LumenType.Caption,
                )
            }
        }
    }
}

private fun pendingKindLabel(kind: WebContentKind): String = when (kind) {
    WebContentKind.MOD_JAR -> Localization.tr("webInstall.kindMod")
    WebContentKind.SHADER_ZIP -> Localization.tr("webInstall.kindShader")
    WebContentKind.RESOURCEPACK_ZIP -> Localization.tr("webInstall.kindResourcepack")
    WebContentKind.DATAPACK_ZIP -> Localization.tr("webInstall.kindDatapack")
    WebContentKind.MRPACK -> Localization.tr("webInstall.kindModpack")
}

private fun pendingKindTone(kind: WebContentKind): PillTone = when (kind) {
    WebContentKind.MOD_JAR -> PillTone.Mint
    WebContentKind.SHADER_ZIP -> PillTone.Lavender
    WebContentKind.RESOURCEPACK_ZIP -> PillTone.Amber
    WebContentKind.DATAPACK_ZIP -> PillTone.Mint
    WebContentKind.MRPACK -> PillTone.Lavender
}

/**
 * Full-window drop hint shown while a supported `.jar` / `.zip` / `.mrpack` file is dragged over the launcher.
 */
@Composable
private fun FileDropOverlay(modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .background(LumenColors.Bg.copy(alpha = 0.72f))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(shape)
                .background(LumenColors.Mint.copy(alpha = 0.08f))
                .border(2.dp, LumenColors.Mint.copy(alpha = 0.75f), shape),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = Localization.tr("webInstall.dropTitle"),
                    style = LumenType.ScreenTitle,
                    color = LumenColors.Text,
                )
                Text(
                    text = Localization.tr("webInstall.dropHint"),
                    style = LumenType.BodyText,
                    color = LumenColors.TextMuted,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Launch overlay
// ---------------------------------------------------------------------------

@Composable
private fun LaunchOverlay(state: AppState) {
    Box(
        Modifier
            .fillMaxSize()
            .background(LumenColors.Bg.copy(alpha = 0.82f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(420.dp)
                .clip(LumenDimens.CardShape)
                .background(LumenColors.Panel)
                .border(1.dp, LumenColors.Stroke2, LumenDimens.CardShape)
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LumenPill(
                text = if (state.gameRunning) state.strings.gameRunning else state.strings.preparing,
                tone = if (state.gameRunning) PillTone.Mint else PillTone.Lavender,
                showDot = true,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = state.launchStage ?: state.strings.launching,
                style = LumenType.BodyText,
                color = LumenColors.TextMuted,
            )
            Spacer(Modifier.height(18.dp))
            val progress = state.launchProgress
            if (progress != null) {
                com.lumen.launcher.ui.components.LumenProgressBar(progress)
            } else {
                LumenIndeterminateBar()
            }
            Spacer(Modifier.height(20.dp))
            if (!state.gameRunning) {
                LumenButton(
                    text = state.strings.cancel,
                    onClick = state::cancelLaunch,
                    primary = false,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Icons drawn from paths so no external asset is copied from anywhere.
// Each icon draws itself inside a 24×24 box scaled to 19 dp.
// ---------------------------------------------------------------------------

internal enum class RailIcon { Home, Library, Servers, Settings, Diagnostics, Help }

/**
 * Draw one rail icon.
 *
 * [boxPx] is the side of the square the icon occupies, in pixels. It is passed explicitly
 * because `translate` changes the origin but not [DrawScope.size], so a caller that offsets
 * the draw into a smaller box still has to say how big that box is — deriving it from `size`
 * scaled the 24-unit grid by the whole 44 dp button and then clipped it, which chopped the
 * outlines in half.
 */
private fun DrawScope.drawRailIcon(
    icon: RailIcon,
    color: Color,
    boxPx: Float,
) {
    val s = boxPx / 24f
    val strokeWidth = 1.8f * s
    fun g(x: Float, y: Float) = Offset(x * s, y * s)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(color, g(x1, y1), g(x2, y2), strokeWidth = strokeWidth, cap = StrokeCap.Round)

    when (icon) {
        // Every glyph below is authored so its ink occupies the same 15×15 unit box centred on
        // (12, 12): x from 4.5 to 19.5 and y from 4.5 to 19.5. Shared bounds are what make the
        // four icons read as one family instead of five unrelated shapes, and they are the
        // reason the grid no longer sits high-and-left next to its neighbours.

        RailIcon.Home -> {
            // Roof apex at the top of the box, eaves and base at its sides and floor.
            drawPath(
                androidx.compose.ui.graphics.Path().apply {
                    moveTo(4.5f * s, 11.5f * s)
                    lineTo(12f * s, 4.5f * s)
                    lineTo(19.5f * s, 11.5f * s)
                    lineTo(19.5f * s, 19.5f * s)
                    lineTo(4.5f * s, 19.5f * s)
                    close()
                },
                color,
                style = Stroke(width = strokeWidth, join = StrokeJoin.Round),
            )
        }

        RailIcon.Library -> {
            // Four equal squares centred mathematically on (12, 12): 4.5 units of ink plus 1.5
            // units of gap on each side, so the block is symmetric about both axes.
            val side = 4.5f
            val gap = 1.5f
            val left = 12f - (side + gap / 2f)
            val top = 12f - (side + gap / 2f)
            val corners = listOf(
                left to top,
                left + side + gap to top,
                left to top + side + gap,
                left + side + gap to top + side + gap,
            )
            corners.forEach { (x, y) ->
                drawRoundRect(
                    color = color,
                    topLeft = g(x, y),
                    size = androidx.compose.ui.geometry.Size(side * s, side * s),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(1f * s),
                    style = Stroke(width = strokeWidth),
                )
            }
        }

        RailIcon.Servers -> {
            // Three bars, each centred vertically about y = 12: 3.5 units tall with 2 units of
            // gap, spanning y from 4.5 to 19.5.
            val barHeight = 3.5f
            val span = 3 * barHeight + 2 * 2f
            val top = 12f - span / 2f
            List(3) { index -> top + index * (barHeight + 2f) }.forEach { y ->
                drawRoundRect(
                    color = color,
                    topLeft = g(4.5f, y),
                    size = androidx.compose.ui.geometry.Size(15f * s, barHeight * s),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.4f * s),
                    style = Stroke(width = strokeWidth),
                )
            }
        }

        RailIcon.Settings -> {
            // Ring plus spoke ends, all inside the shared 15 unit box.
            drawCircle(
                color = color,
                radius = 7.5f * s,
                center = g(12f, 12f),
                style = Stroke(width = strokeWidth),
            )
            drawCircle(color = color, radius = 2.4f * s, center = g(12f, 12f))
            line(12f, 4.5f, 12f, 8.2f)
            line(12f, 15.8f, 12f, 19.5f)
            line(4.5f, 12f, 8.2f, 12f)
            line(15.8f, 12f, 19.5f, 12f)
        }

        RailIcon.Diagnostics -> {
            // A heartbeat trace inside the same 15-unit box: a flat lead-in, a spike, a dip,
            // and a flat tail. It reads as "what happened" without borrowing a medical glyph.
            drawPath(
                androidx.compose.ui.graphics.Path().apply {
                    moveTo(4.5f * s, 12f * s)
                    lineTo(8.5f * s, 12f * s)
                    lineTo(10f * s, 6.5f * s)
                    lineTo(12f * s, 17.5f * s)
                    lineTo(14f * s, 9.5f * s)
                    lineTo(19.5f * s, 9.5f * s)
                },
                color,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        RailIcon.Help -> {
            // Speech bubble with a centered spark dot matching the shared 15x15 icon bounds.
            drawPath(
                androidx.compose.ui.graphics.Path().apply {
                    moveTo(6.5f * s, 5.2f * s)
                    lineTo(17.5f * s, 5.2f * s)
                    quadraticTo(19.5f * s, 5.2f * s, 19.5f * s, 7.2f * s)
                    lineTo(19.5f * s, 14.2f * s)
                    quadraticTo(19.5f * s, 16.2f * s, 17.5f * s, 16.2f * s)
                    lineTo(11.2f * s, 16.2f * s)
                    lineTo(7.2f * s, 19.2f * s)
                    lineTo(7.2f * s, 16.2f * s)
                    lineTo(6.5f * s, 16.2f * s)
                    quadraticTo(4.5f * s, 16.2f * s, 4.5f * s, 14.2f * s)
                    lineTo(4.5f * s, 7.2f * s)
                    quadraticTo(4.5f * s, 5.2f * s, 6.5f * s, 5.2f * s)
                    close()
                },
                color,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            // Small four-point AI/support dot inside the bubble.
            drawCircle(color = color, radius = 1.15f * s, center = g(9.2f, 10.7f))
            drawCircle(color = color, radius = 1.15f * s, center = g(12.0f, 10.7f))
            drawCircle(color = color, radius = 1.15f * s, center = g(14.8f, 10.7f))
        }
    }
}
