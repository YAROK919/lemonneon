package com.lumen.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.lumen.launcher.ui.components.pressScale
import com.lumen.launcher.ui.components.pressSpec
import com.lumen.launcher.ui.components.tactileSpec
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenDimens
import com.lumen.launcher.ui.theme.LumenType
import java.awt.Frame
import java.awt.Window

/**
 * The application's own caption.
 *
 * `main` opens the Compose `Window` with `undecorated = true`, so the launcher has to supply
 * what the Windows frame used to give: a title, a drag surface, and minimise / maximise /
 * close controls. Everything here is drawn in the app's own palette.
 *
 * With [WindowChrome] installed, Windows owns the caption buttons and resize borders through
 * `WM_NCHITTEST`. Empty caption area still needs the Compose drag below: AWT's hidden child
 * canvas captures the press before the frame's `WndProc` sees `WM_NCLBUTTONDOWN`, so a native
 * caption hit alone cannot start the OS move loop. The Compose handler releases that capture
 * and hands the drag to Windows, preserving multi-monitor moves and snap layouts.
 */

private val CaptionHeight = 40.dp
private val ButtonSize = 46.dp

@Composable
fun LumenTitleBar(
    window: Window,
    title: String,
    subtitle: String?,
    onCloseRequest: () -> Unit,
    updateVersion: String? = null,
    onUpdateClick: (() -> Unit)? = null,
) {
    // Only the fallback path needs this: once `WindowChrome` has subclassed the WndProc, the
    // native hit test reports the real maximised state for the button glyphs.
    var localMaximised by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        snapshotFlow { WindowChrome.awtMaximized }.collect { localMaximised = it }
    }
    val maximised = if (WindowChrome.installed) WindowChrome.maximized else localMaximised

    fun toggleMaximised() {
        WindowChrome.toggleMaximize(window)
        if (!WindowChrome.installed) {
            // The fallback drives AWT state, which Win+↑/↓ can also change. Read it back
            // instead of flipping a local copy, otherwise the button glyph diverges from the
            // actual window after any external maximize/restore.
            val frame = window as? Frame
            localMaximised = frame != null && frame.extendedState and Frame.MAXIMIZED_BOTH != 0
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .height(CaptionHeight)
            // Keep the title bar subtly translucent so the animated backdrop and full-window
            // snow flow seamlessly beneath the window chrome while text stays high-contrast.
            .background(LumenColors.Bg2.copy(alpha = 0.82f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Always attach the Compose drag to the empty caption area: it releases AWT's canvas
        // capture before starting the OS move loop, and it is also the fallback if the native
        // hook is unavailable. The caption buttons stay outside this row, so the native
        // WM_NCHITTEST button zones are never contested by Compose pointer input.
        Row(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .draggableWindowArea(window, onDoubleClick = ::toggleMaximised),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(LumenDimens.RailWidth))
            Spacer(Modifier.width(16.dp))

            // A 14 dp brand diamond keeps the caption recognisably Lumen without an image asset.
            Box(
                Modifier
                    .width(14.dp)
                    .height(14.dp)
                    .drawBehind {
                        val path = androidx.compose.ui.graphics.Path().apply {
                            moveTo(size.width / 2f, 0f)
                            lineTo(size.width, size.height / 2f)
                            lineTo(size.width / 2f, size.height)
                            lineTo(0f, size.height / 2f)
                            close()
                        }
                        drawPath(path, LumenColors.Mint)
                    },
            )
            Spacer(Modifier.width(12.dp))

            Text(title, style = LumenType.BodyStrong, color = LumenColors.Text)
            if (subtitle != null) {
                Spacer(Modifier.width(10.dp))
                Text("·", style = LumenType.BodyText, color = LumenColors.TextMuted)
                Spacer(Modifier.width(10.dp))
                Text(subtitle, style = LumenType.BodyText, color = LumenColors.TextMuted)
            }
        }

        if (!updateVersion.isNullOrBlank() && onUpdateClick != null) {
            // Kept outside the draggable row so PointerEventPass.Initial cannot swallow clicks,
            // and vertically centered (24 dp inside 40 dp) so it clears the 6 dp top resize edge.
            TitleBarUpdatePill(version = updateVersion, onClick = onUpdateClick)
            Spacer(Modifier.width(8.dp))
        }

        CaptionButton(
            kind = CaptionHot.MINIMIZE,
            glyph = Glyph.MINIMISE,
            contentDescription = Localization.tr("window.minimize"),
            onClick = { WindowChrome.minimize(window) },
        )
        CaptionButton(
            kind = CaptionHot.MAXIMIZE,
            glyph = if (maximised) Glyph.RESTORE else Glyph.MAXIMISE,
            contentDescription = if (maximised) Localization.tr("window.restore") else Localization.tr("window.maximize"),
            onClick = ::toggleMaximised,
        )
        CaptionButton(
            kind = CaptionHot.CLOSE,
            glyph = Glyph.CLOSE,
            contentDescription = Localization.tr("window.close"),
            danger = true,
            onClick = onCloseRequest,
        )
    }
}

private enum class Glyph { MINIMISE, MAXIMISE, RESTORE, CLOSE }

@Composable
private fun TitleBarUpdatePill(version: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = pressSpec(),
        label = "titlebar-update-scale",
    )
    val fill by animateColorAsState(
        targetValue = if (hovered) LumenColors.Mint.copy(alpha = 0.24f) else LumenColors.MintDim.copy(alpha = 0.42f),
        animationSpec = tactileSpec(140),
        label = "titlebar-update-fill",
    )
    val border by animateColorAsState(
        targetValue = if (hovered) LumenColors.MintBright.copy(alpha = 0.85f) else LumenColors.Mint.copy(alpha = 0.45f),
        animationSpec = tactileSpec(140),
        label = "titlebar-update-border",
    )
    val shape = RoundedCornerShape(999.dp)
    Row(
        Modifier
            .height(24.dp)
            .pressScale(scale)
            .clip(shape)
            .background(fill)
            .border(1.dp, border, shape)
            .hoverable(interactionSource = interaction)
            .clickable(
                indication = null,
                interactionSource = interaction,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).background(LumenColors.Mint, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(
            text = Localization.format("update.titleBarPill", version),
            style = LumenType.PillText,
            color = if (hovered) LumenColors.MintBright else LumenColors.Mint,
            maxLines = 1,
        )
    }
}

/**
 * Make [this] a reliable multi-monitor drag surface for [window].
 *
 * Tracks the global pointer position via [java.awt.MouseInfo] in AWT's virtual screen coordinate
 * space so the window drags smoothly across monitors (including negative X/Y coordinates) without
 * conflicting with AWT's undecorated peer or Win32 modal move loops.
 */
private fun Modifier.draggableWindowArea(
    window: Window,
    onDoubleClick: () -> Unit,
): Modifier = pointerInput(window) {
    var lastDownAt = 0L
    var dragging = false
    var dragStartedMaximized = false
    var startPointerX = 0
    var startPointerY = 0
    var startWindowX = 0
    var startWindowY = 0

    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull() ?: continue

            if (change.pressed && !change.previousPressed && event.buttons.isPrimaryPressed) {
                change.consume()
                val now = System.currentTimeMillis()
                if (now - lastDownAt < 350L) {
                    dragging = false
                    onDoubleClick()
                    lastDownAt = 0L
                    continue
                }
                lastDownAt = now
                val pointer = runCatching { java.awt.MouseInfo.getPointerInfo()?.location }.getOrNull()
                if (pointer != null) {
                    dragging = true
                    dragStartedMaximized = WindowChrome.maximized || WindowChrome.awtMaximized
                    startPointerX = pointer.x
                    startPointerY = pointer.y
                    startWindowX = window.x
                    startWindowY = window.y
                }
            } else if (dragging && change.pressed) {
                change.consume()
                val pointer = runCatching { java.awt.MouseInfo.getPointerInfo()?.location }.getOrNull() ?: continue
                val dx = pointer.x - startPointerX
                val dy = pointer.y - startPointerY
                if (dragStartedMaximized) {
                    if (kotlin.math.abs(dx) > 6 || kotlin.math.abs(dy) > 6) {
                        dragStartedMaximized = false
                        WindowChrome.toggleMaximize(window)
                        val restoredWidth = window.width.coerceAtLeast(WindowChrome.MIN_WIDTH_DP)
                        startWindowX = pointer.x - restoredWidth / 2
                        startWindowY = (pointer.y - 20).coerceAtLeast(0)
                        startPointerX = pointer.x
                        startPointerY = pointer.y
                        window.setLocation(startWindowX, startWindowY)
                    }
                } else if (dx != 0 || dy != 0) {
                    window.setLocation(startWindowX + dx, startWindowY + dy)
                }
            } else if (dragging && !change.pressed) {
                dragging = false
                dragStartedMaximized = false
                WindowChrome.saveGeometry(window)
            }
        }
    }
}

@Composable
private fun CaptionButton(
    kind: CaptionHot,
    glyph: Glyph,
    contentDescription: String,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    var composeHovered by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    LaunchedEffect(interaction) {
        interaction.interactions.collect { composeHovered = it is HoverInteraction.Enter }
    }
    // When the window is native, mouse input over a caption button is non-client input: Compose
    // never sees the pointer, so hover has to come from `WM_NCMOUSEMOVE` instead. Both sources are
    // read as snapshot state, so installing the hook mid-session swaps them without a hitch.
    val nativeHot = WindowChrome.installed && WindowChrome.hot == kind
    val hovered = nativeHot || composeHovered

    Box(
        Modifier
            .size(width = ButtonSize, height = CaptionHeight)
            .background(
                if (hovered && danger) LumenColors.Rose.copy(alpha = 0.16f) else Color.Transparent,
            )
            .hoverable(interaction)
            .clickable(
                indication = null,
                interactionSource = interaction,
                onClickLabel = contentDescription,
                onClick = onClick,
            )
            .drawBehind {
                val color = if (hovered) {
                    if (danger) LumenColors.Rose else LumenColors.Text
                } else {
                    LumenColors.TextMuted
                }
                drawGlyph(glyph, color)
            },
    )
}

private fun DrawScope.drawGlyph(glyph: Glyph, color: Color) {
    val c = Offset(size.width / 2f, size.height / 2f)
    val d = 5.5f.dp.toPx()
    when (glyph) {
        Glyph.MINIMISE ->
            drawLine(color, Offset(c.x - d, c.y), Offset(c.x + d, c.y), strokeWidth = 1f)

        Glyph.MAXIMISE ->
            drawRect(
                color = color,
                topLeft = Offset(c.x - d, c.y - d),
                size = Size(d * 2f, d * 2f),
                style = Stroke(width = 1f),
            )

        // Two offset squares: the lead-in and the window itself.
        Glyph.RESTORE -> {
            drawRect(
                color = color,
                topLeft = Offset(c.x - d * 0.9f, c.y - d),
                size = Size(d * 1.8f, d * 1.8f),
                style = Stroke(width = 1f),
            )
            drawRect(
                color = color,
                topLeft = Offset(c.x - d * 0.9f + d * 0.45f, c.y - d + d * 0.45f),
                size = Size(d * 1.8f, d * 1.8f),
                style = Stroke(width = 1f),
            )
        }

        Glyph.CLOSE -> {
            drawLine(color, Offset(c.x - d, c.y - d), Offset(c.x + d, c.y + d), strokeWidth = 1f)
            drawLine(color, Offset(c.x + d, c.y - d), Offset(c.x - d, c.y + d), strokeWidth = 1f)
        }
    }
}
