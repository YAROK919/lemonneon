package com.lumen.launcher.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.sun.jna.CallbackReference
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.SwingUtilities
import kotlin.math.roundToInt

/** Which caption button the pointer is over, according to Windows' non-client hit test. */
enum class CaptionHot { MINIMIZE, MAXIMIZE, CLOSE }

/**
 * The native half of the frameless window.
 *
 * Why this exists: the previous implementation sent `WM_NCLBUTTONDOWN`/`HTCAPTION` from a Compose
 * pointer handler. Windows starts a modal move loop from that message and runs it on the UI thread
 * *while* Compose still owns the pointer event, so the drag either did nothing or left the window
 * stuck. Doing the decision in `WM_NCHITTEST` hands the whole problem to the OS: it owns the move
 * loop, the resize loops, double-click maximise, Aero snap, and — because the three caption
 * buttons answer `HTMINBUTTON`/`HTMAXBUTTON`/`HTCLOSE` — the Windows 11 snap-layouts flyout.
 *
 * Compose keeps drawing everything; only the window's non-client decisions are replaced.
 */
object WindowChrome {

    /** Matches `window.minimumSize` in Main and the WM_GETMINMAXINFO floor. */
    const val MIN_WIDTH_DP = 1060
    const val MIN_HEIGHT_DP = 700

    /** Title bar height in dp; must equal `CaptionHeight` in TitleBar.kt. */
    private const val CAPTION_DP = 40

    /** Caption button width in dp; must equal `ButtonSize` in TitleBar.kt. */
    private const val BUTTON_DP = 46

    /** Resize border in dp. Thin enough to keep the caption draggable, wide enough to grab. */
    private const val BORDER_DP = 6

    var installed by mutableStateOf(false)
        private set

    var maximized by mutableStateOf(false)
        private set

    /** Non-snapshot view of the real AWT placement; read by TitleBar's snapshotFlow. */
    internal val awtMaximized: Boolean
        get() = (attachedWindow as? Frame)?.let { it.extendedState and Frame.MAXIMIZED_BOTH != 0 } ?: false

    /** Pointer-over state for the caption buttons, fed by `WM_NCMOUSEMOVE`. */
    var hot by mutableStateOf<CaptionHot?>(null)
        private set

    private var user32: User32Ex? = null
    private var handle: Pointer? = null
    private var previousProc: Pointer? = null
    // JNA keeps only a weak reference to a callback. `callback` is therefore the strong root that
    // keeps the native trampoline installed in GWL_WNDPROC alive for the whole window lifetime.
    private var callback: WndProc? = null
    private var trackingLeave = false
    private var lastNormal: Rectangle? = null
    private var attachedWindow: java.awt.Window? = null

    // `Pointer.NULL` in JNA 5 is literally Java `null`, so passing it through a Kotlin non-null
    // `Pointer` or returning it from a nullable callback fails the generated null check before
    // the Win32 call is marshalled. `createConstant` builds a non-null opaque pointer that JNA
    // marshals to the exact integer value (including 0), which is why Win32 parameters and
    // LRESULT values below use it. The WndProc callback takes wParam/lParam as `long` because
    // opaque pointers cannot back a JNA `Structure`; structure-backed lParams use Pointer(peer).
    private fun ptr(value: Long): Pointer = Pointer.createConstant(value)

    /** Null-safe peer value; never throws when JNA hands back `Pointer.NULL` (`null`). */
    private fun peerOf(value: Pointer?): Long = value?.let { runCatching { Pointer.nativeValue(it) }.getOrDefault(0L) } ?: 0L

    /** Rebuild a real (non-opaque) pointer from an opaque constant so JNA can back a Structure. */
    private fun realPointer(value: Long): Pointer? = if (value == 0L) null else Pointer(value)

    /**
     * Subclass the WndProc and opt into a native sizing frame.
     *
     * `WS_THICKFRAME` is the style that makes `HTLEFT`…`HTBOTTOMRIGHT` actually start a resize
     * loop; without it Windows consults the hit test but the drag does nothing. The frame the
     * style paints is removed by `WM_NCCALCSIZE` returning 0, so the window stays pixel-flat.
     *
     * Returns false when the peer does not exist yet; callers retry until the window is realised.
     */
    fun install(window: java.awt.Window): Boolean {
        if (installed) return true
        val windowHandle = runCatching { Native.getComponentPointer(window) }.getOrNull() ?: return false
        if (peerOf(windowHandle) == 0L) return false
        val lib = runCatching { User32Ex.INSTANCE }.getOrNull() ?: return false

        attachedWindow = window
        handle = windowHandle
        user32 = lib

        // Read the style and the previous procedure before mutating either one. Every failure
        // after the first native change then has enough state to roll the window back completely.
        val style = lib.GetWindowLongPtrW(windowHandle, GWL_STYLE)
        if (peerOf(style) == 0L) return false
        val oldProc = lib.GetWindowLongPtrW(windowHandle, GWL_WNDPROC)
        val proc = WndProc()
        callback = proc
        val newProc = runCatching { CallbackReference.getFunctionPointer(proc) }.getOrNull()
            ?: run {
                rollbackInstall(windowHandle, lib, peerOf(style), oldProc)
                return false
            }
        // Keep WS_CAPTION alongside WS_THICKFRAME/WS_MAXIMIZEBOX/WS_MINIMIZEBOX/WS_SYSMENU so
        // Windows DWM keeps native minimize, maximize, close animations, shadow, and Win11 corners.
        // WM_NCCALCSIZE returning 0 removes the painted system title bar completely.
        val wanted = peerOf(style) or
            WS_CAPTION.toLong() or
            WS_THICKFRAME.toLong() or
            WS_MAXIMIZEBOX.toLong() or
            WS_MINIMIZEBOX.toLong() or
            WS_SYSMENU.toLong()
        lib.SetWindowLongPtrW(windowHandle, GWL_STYLE, ptr(wanted))
        runCatching {
            val margins = MARGINS().apply {
                cxLeftWidth = 0
                cxRightWidth = 0
                cyTopHeight = 1
                cyBottomHeight = 0
                write()
            }
            DwmapiEx.INSTANCE.DwmExtendFrameIntoClientArea(windowHandle, margins)
        }
        lib.SetWindowPos(
            windowHandle,
            null,
            0,
            0,
            0,
            0,
            SWP_NOMOVE or SWP_NOSIZE or SWP_NOZORDER or SWP_NOACTIVATE or SWP_FRAMECHANGED,
        )

        // SetWindowLongPtrW returns the previous value on success and zero on failure; comparing
        // against the value read above avoids confusing a genuinely zero procedure with failure.
        val replaced = lib.SetWindowLongPtrW(windowHandle, GWL_WNDPROC, ptr(peerOf(newProc)))
        if (peerOf(replaced) != peerOf(oldProc)) {
            rollbackInstall(windowHandle, lib, peerOf(style), oldProc)
            return false
        }
        previousProc = oldProc

        // The style change above uses SWP_FRAMECHANGED, which can clear WS_VISIBLE when the
        // window was still being shown. Restore the bit explicitly and verify the native state
        // before claiming the hook is installed.
        val visibleStyle = lib.GetWindowLongPtrW(windowHandle, GWL_STYLE)
        if (peerOf(visibleStyle) and WS_VISIBLE.toLong() == 0L) {
            lib.SetWindowLongPtrW(windowHandle, GWL_STYLE, ptr(peerOf(visibleStyle) or WS_VISIBLE.toLong()))
            lib.SetWindowPos(
                windowHandle,
                null,
                0,
                0,
                0,
                0,
                SWP_NOMOVE or SWP_NOSIZE or SWP_NOZORDER or SWP_NOACTIVATE or SWP_FRAMECHANGED,
            )
        }
        val styleAfterShow = lib.GetWindowLongPtrW(windowHandle, GWL_STYLE)
        if (peerOf(styleAfterShow) and WS_VISIBLE.toLong() == 0L) {
            log.error(
                "Refusing native chrome: HWND 0x{} is not visible (style=0x{})",
                java.lang.Long.toHexString(peerOf(windowHandle)),
                java.lang.Long.toHexString(peerOf(styleAfterShow)),
            )
            rollbackInstall(windowHandle, lib, peerOf(style), oldProc)
            return false
        }

        installed = true
        maximized = lib.IsZoomed(windowHandle)
        captureNormalBounds(window)
        log.info(
            "Native chrome installed: HWND=0x{}, style=0x{}",
            java.lang.Long.toHexString(peerOf(windowHandle)),
            java.lang.Long.toHexString(peerOf(styleAfterShow)),
        )
        return true
    }

    /** Undo every native change made by [install] and drop the callback only after unhooking. */
    private fun rollbackInstall(hwnd: Pointer, lib: User32Ex, originalStyle: Long, previous: Pointer?) {
        lib.SetWindowLongPtrW(hwnd, GWL_STYLE, ptr(originalStyle))
        lib.SetWindowPos(
            hwnd,
            null,
            0,
            0,
            0,
            0,
            SWP_NOMOVE or SWP_NOSIZE or SWP_NOZORDER or SWP_NOACTIVATE or SWP_FRAMECHANGED,
        )
        lib.SetWindowLongPtrW(hwnd, GWL_WNDPROC, ptr(peerOf(previous)))
        previousProc = null
        callback = null
        handle = null
        user32 = null
        attachedWindow = null
    }

    fun uninstall(window: java.awt.Window) {
        val hwnd = handle ?: return
        val lib = user32 ?: return
        previousProc?.let { runCatching { lib.SetWindowLongPtrW(hwnd, GWL_WNDPROC, it) } }
        installed = false
        hot = null
        handle = null
        previousProc = null
        callback = null
        attachedWindow = null
        lastNormal = null
    }

    /** Called from Main's close handler before the state is disposed. */
    fun saveGeometry(window: java.awt.Window) {
        captureNormalBounds(window)
        persistGeometry()
    }

    /** Same, for call sites that only have the singleton and not the AWT window. */
    fun saveGeometry() {
        val window = attachedWindow ?: return
        captureNormalBounds(window)
        persistGeometry()
    }

    fun minimize(window: java.awt.Window) {
        if (installed) sendSysCommand(SC_MINIMIZE)
        else (window as? Frame)?.extendedState = Frame.ICONIFIED
    }

    fun toggleMaximize(window: java.awt.Window) {
        val hwnd = handle
        val lib = user32
        if (installed && hwnd != null && lib != null) {
            if (lib.IsZoomed(hwnd)) sendSysCommand(SC_RESTORE) else sendSysCommand(SC_MAXIMIZE)
        } else {
            val frame = window as? Frame ?: return
            frame.extendedState =
                if (frame.extendedState and Frame.MAXIMIZED_BOTH != 0) Frame.NORMAL
                else frame.extendedState or Frame.MAXIMIZED_BOTH
        }
    }

    internal fun sendSysCommand(command: Int) {
        val hwnd = handle ?: return
        val lib = user32 ?: return
        lib.SendMessageW(hwnd, WM_SYSCOMMAND, (command and 0xFFF0).toLong(), 0L)
    }

    /**
     * Hand a caption drag from Compose to Windows' native move loop.
     *
     * Uses `PostMessageW` so the current AWT `MOUSE_PRESSED` event finishes cleanly instead of
     * deadlocking inside a modal move loop, and resolves the HWND lazily in case the drag area
     * composed before the AWT peer existed.
     */
    fun hideToTray(window: java.awt.Window) {
        runCatching { saveGeometry(window) }
        val hwnd = handle?.takeIf { peerOf(it) != 0L }
            ?: runCatching { Native.getComponentPointer(window) }.getOrNull()?.takeIf { peerOf(it) != 0L }
        val lib = user32 ?: runCatching { User32Ex.INSTANCE }.getOrNull()
        if (hwnd != null && lib != null) {
            runCatching { lib.AnimateWindow(hwnd, 130, AW_HIDE or AW_BLEND) }
        }
        window.isVisible = false
    }

    /** Restore a hidden or iconified window and request foreground activation via Win32. */
    fun bringToFront(window: java.awt.Window) {
        val hwnd = handle?.takeIf { peerOf(it) != 0L }
            ?: runCatching { Native.getComponentPointer(window) }.getOrNull()?.takeIf { peerOf(it) != 0L }
        val lib = user32 ?: runCatching { User32Ex.INSTANCE }.getOrNull()
        if (hwnd != null && lib != null) {
            runCatching {
                lib.ShowWindow(hwnd, SW_RESTORE)
                lib.SetForegroundWindow(hwnd)
            }
        }
    }

    private fun clampMaximizedClientRect(lib: User32Ex, hwnd: Pointer, lParam: Long) {
        if (!lib.IsZoomed(hwnd)) return
        val rectPtr = realPointer(lParam) ?: return
        val monitor = lib.MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST) ?: return
        if (peerOf(monitor) == 0L) return
        val mi = MONITORINFO().apply {
            cbSize = size()
            write()
        }
        if (!lib.GetMonitorInfoW(monitor, mi)) return
        mi.read()
        val rect = RECT(rectPtr)
        rect.left = mi.rcWork.left
        rect.top = mi.rcWork.top
        rect.right = mi.rcWork.right
        rect.bottom = mi.rcWork.bottom
        rect.write()
    }

    fun startDrag(window: java.awt.Window): Boolean {
        val hwnd = handle?.takeIf { peerOf(it) != 0L }
            ?: runCatching { Native.getComponentPointer(window) }.getOrNull()?.takeIf { peerOf(it) != 0L }
            ?: return false
        val lib = user32 ?: runCatching { User32Ex.INSTANCE }.getOrNull() ?: return false
        return runCatching {
            lib.SetForegroundWindow(hwnd)
            lib.ReleaseCapture()
            lib.PostMessageW(hwnd, WM_NCLBUTTONDOWN, HTCAPTION.toLong(), 0L)
        }.getOrDefault(false)
    }

    /**
     * Apply a stored geometry, if it still makes sense on today's monitor layout.
     *
     * A laptop undocked from a 4K monitor leaves a saved Y of −1200. Restoring that blindly puts
     * the caption above every visible area, and a frameless window with no caption on screen is
     * effectively gone. Off-screen geometries are therefore re-centred on the nearest screen
     * instead of dropped — the user's size is still worth keeping.
     */
    fun restore(window: java.awt.Window, saved: WindowGeometry?) {
        val geometry = saved ?: return
        val target = Rectangle(
            geometry.x,
            geometry.y,
            geometry.width.coerceAtLeast(MIN_WIDTH_DP),
            geometry.height.coerceAtLeast(MIN_HEIGHT_DP),
        )
        val usable = sanitize(target) ?: return
        window.bounds = usable
        lastNormal = usable
        if (geometry.maximized) {
            SwingUtilities.invokeLater {
                val frame = window as? Frame ?: return@invokeLater
                frame.extendedState =
                    Frame.MAXIMIZED_BOTH or (frame.extendedState and Frame.ICONIFIED)
            }
        }
    }

    private fun sanitize(rect: Rectangle): Rectangle? {
        val screens = runCatching {
            GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
                .map { it.defaultConfiguration.bounds }
        }.getOrDefault(emptyList())
        if (screens.isEmpty()) return rect

        val reachable = screens.any { screen ->
            val visible = rect.intersection(screen)
            !visible.isEmpty &&
                visible.width >= 240 &&
                visible.height >= 120 &&
                // At least the caption strip has to be on-screen, not just any sliver.
                rect.y >= screen.y - 8 &&
                rect.y < screen.y + screen.height - 80
        }
        if (reachable) return rect

        val screen = screens.maxByOrNull { candidate ->
            val visible = rect.intersection(candidate)
            if (visible.isEmpty) 0L else visible.width.toLong() * visible.height
        } ?: screens.first()

        val width = rect.width.coerceIn(MIN_WIDTH_DP, screen.width.coerceAtLeast(MIN_WIDTH_DP))
        val height = rect.height.coerceIn(MIN_HEIGHT_DP, screen.height.coerceAtLeast(MIN_HEIGHT_DP))
        return Rectangle(
            screen.x + (screen.width - width) / 2,
            screen.y + (screen.height - height) / 2,
            width,
            height,
        )
    }

    private fun captureNormalBounds(window: java.awt.Window) {
        val hwnd = handle
        val lib = user32
        if (hwnd == null || lib == null || !lib.IsZoomed(hwnd)) {
            lastNormal = window.bounds
            return
        }
        if (lastNormal != null) return
        // Closing while maximised: the restored rectangle only exists in the placement data.
        val placement = WINDOWPLACEMENT()
        placement.length = placement.size()
        placement.write()
        val read = runCatching { lib.GetWindowPlacement(hwnd, placement) }.getOrDefault(false)
        if (read) {
            placement.read()
            val scale = dpiScale(hwnd)
            val r = placement.rcNormalPosition
            lastNormal = Rectangle(
                (r.left / scale).roundToInt(),
                (r.top / scale).roundToInt(),
                ((r.right - r.left) / scale).roundToInt(),
                ((r.bottom - r.top) / scale).roundToInt(),
            )
        } else {
            lastNormal = window.bounds
        }
    }

    internal fun persistGeometry() {
        val normal = lastNormal ?: return
        WindowGeometryStore.save(
            WindowGeometry(
                x = normal.x,
                y = normal.y,
                width = normal.width,
                height = normal.height,
                maximized = maximized,
            ),
        )
    }

    private fun dpiScale(hwnd: Pointer): Float {
        val dpi = runCatching { user32?.GetDpiForWindow(hwnd) ?: 96 }.getOrDefault(96)
        return if (dpi <= 0) 1f else dpi / 96f
    }

    internal fun onExitSizeMove() {
        val window = attachedWindow ?: return
        SwingUtilities.invokeLater {
            captureNormalBounds(window)
            persistGeometry()
        }
    }

    internal fun onSize() {
        val hwnd = handle ?: return
        val lib = user32 ?: return
        maximized = lib.IsZoomed(hwnd)
    }

    internal fun ensureLeaveTracking(hwnd: Pointer) {
        if (trackingLeave) return
        trackingLeave = true
        runCatching {
            val track = TRACKMOUSEEVENT()
            track.cbSize = track.size()
            track.dwFlags = TME_LEAVE or TME_NONCLIENT
            track.hwndTrack = hwnd
            track.write()
            user32?.TrackMouseEvent(track)
        }
    }

    internal fun onNcMouseLeave() {
        trackingLeave = false
        hot = null
    }

    internal fun hotFor(hitCode: Int): CaptionHot? = when (hitCode) {
        HTMINBUTTON -> CaptionHot.MINIMIZE
        HTMAXBUTTON -> CaptionHot.MAXIMIZE
        HTCLOSE -> CaptionHot.CLOSE
        else -> null
    }

    // JNA invokes the callback reflectively, so the class and its single callback method have to
    // be public in bytecode. `StdCallCallback` is only a marker interface, which is why the
    // signature is declared here — a Kotlin class cannot override a method that does not exist.
    internal interface WndProcCallback : StdCallLibrary.StdCallCallback {
        // Win32 passes 0 for many messages, so the callback must accept and return a nullable pointer.
        // wParam/lParam stay pointer-sized integers: JNA structures need a real peer, not an opaque pointer.
        fun callback(hwnd: Pointer?, msg: Int, wParam: Long, lParam: Long): Pointer?
    }

    internal class WndProc : WndProcCallback {
        // An exception thrown here escapes through JNA's native trampoline and leaves the message
        // unanswered, which freezes the AWT event loop. Forward once first, then isolate observers.
        override fun callback(hwnd: Pointer?, msg: Int, wParam: Long, lParam: Long): Pointer? {
            val target = hwnd?.takeIf { peerOf(it) != 0L } ?: return null
            // A TRUE wParam asks for the post-sizing client rect. Returning 0 claims the whole
            // window, so the WS_THICKFRAME sizing frame is not painted over the Compose content.
            // For FALSE, DefWindowProc must compute the rect and its result must be returned.
            if (msg == WM_NCCALCSIZE && wParam != 0L) {
                runCatching { clampMaximizedClientRect(user32 ?: User32Ex.INSTANCE, target, lParam) }
                return null
            }
            // Forward exactly once, before any observer can throw. A WndProc that returns without
            // calling the previous procedure leaves AWT without the message; dispatching again in
            // a catch block would duplicate WM_CLOSE/WM_NCDESTROY actions.
            val lib = user32 ?: User32Ex.INSTANCE
            val previous = previousProc
            val result = runCatching {
                if (previous != null) lib.CallWindowProcW(ptr(peerOf(previous)), target, msg, wParam, lParam)
                else lib.DefWindowProcW(target, msg, wParam, lParam)
            }.getOrElse {
                logCallbackFailure(msg, it)
                return null
            }
            val override = runCatching { observeMessage(target, msg, wParam, lParam) }
                .onFailure { logCallbackFailure(msg, it) }
                .getOrNull()
            // WM_NCHITTEST is a query: returning the old procedure's value would discard our
            // hit test, so only a failure may fall back to the forwarded result.
            return override ?: if (msg == WM_NCHITTEST) ptr(HTCLIENT.toLong()) else result
        }
    }

    private val log = Log.get("WindowChrome")

    @Volatile
    private var callbackFailureLogged = false

    private fun logCallbackFailure(msg: Int, failure: Throwable) {
        if (callbackFailureLogged) return
        callbackFailureLogged = true
        log.error("WndProc failed for WM 0x{}; default handling was used", Integer.toHexString(msg), failure)
    }

    /** [applyMinMax] only fills in MINMAXINFO; Windows itself answers the message as usual. */
    private fun observeMinMax(hwnd: Pointer, lParam: Long) {
        runCatching { applyMinMax(user32 ?: User32Ex.INSTANCE, hwnd, lParam) }
            .onFailure { logCallbackFailure(WM_GETMINMAXINFO, it) }
    }

    /** [hitTest] lets Windows own the move/resize loops and the Win11 snap-layout flyout. */
    private fun observeHitTest(hwnd: Pointer, lParam: Long): Pointer? {
        val fallback = ptr(HTCLIENT.toLong())
        return runCatching { hitTest(user32 ?: User32Ex.INSTANCE, hwnd, lParam) }
            .onFailure { logCallbackFailure(WM_NCHITTEST, it) }
            .getOrDefault(fallback)
    }

    /** Observers run after the single native dispatch; failures here cannot swallow a message. */
    private fun observeMessage(hwnd: Pointer, msg: Int, wParam: Long, lParam: Long): Pointer? {
        when (msg) {
            WM_SIZE -> onSize()
            WM_EXITSIZEMOVE -> onExitSizeMove()
            WM_GETMINMAXINFO -> observeMinMax(hwnd, lParam)
            WM_NCHITTEST -> return observeHitTest(hwnd, lParam)
            WM_NCMOUSEMOVE -> {
                ensureLeaveTracking(hwnd)
                hot = hotFor((wParam and 0xFFFFL).toInt())
            }
            WM_NCMOUSELEAVE -> onNcMouseLeave()
            WM_MOUSEMOVE -> if (hot != null) hot = null
        }
        return null
    }

    /**
     * Maximised bounds must be given relative to the monitor origin. Without this a frameless
     * window maximises to the full monitor rather than its work area and covers the taskbar.
     */
    private fun applyMinMax(lib: User32Ex, hwnd: Pointer, lParam: Long) {
        val info = MINMAXINFO(realPointer(lParam))
        info.read()
        info.ptReserved.read()
        info.ptMaxSize.read()
        info.ptMaxPosition.read()
        info.ptMinTrackSize.read()
        info.ptMaxTrackSize.read()
        val scale = dpiScale(hwnd)
        info.ptMinTrackSize.x = (MIN_WIDTH_DP * scale).roundToInt()
        info.ptMinTrackSize.y = (MIN_HEIGHT_DP * scale).roundToInt()

        val monitor = lib.MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST)
        if (monitor != null && peerOf(monitor) != 0L) {
            val mi = MONITORINFO()
            mi.cbSize = mi.size()
            mi.write()
            if (lib.GetMonitorInfoW(monitor, mi)) {
                mi.read()
                val work = mi.rcWork
                val full = mi.rcMonitor
                info.ptMaxPosition.x = work.left - full.left
                info.ptMaxPosition.y = work.top - full.top
                info.ptMaxSize.x = work.right - work.left
                info.ptMaxSize.y = work.bottom - work.top
            }
        }
        info.write()
    }

    private fun hitTest(lib: User32Ex, hwnd: Pointer, lParam: Long): Pointer? {
        val x = lParam.toShort().toInt()
        val y = (lParam shr 16).toShort().toInt()

        val rect = RECT()
        if (!lib.GetWindowRect(hwnd, rect)) return ptr(HTCLIENT.toLong())

        val scale = dpiScale(hwnd)
        val caption = (CAPTION_DP * scale).roundToInt()
        val button = (BUTTON_DP * scale).roundToInt()
        val border = (BORDER_DP * scale).roundToInt().coerceAtLeast(4)
        val zoomed = lib.IsZoomed(hwnd)

        val inCaption = y >= rect.top && y < rect.top + caption
        val fromRight = rect.right - x
        val overButtons = inCaption && fromRight in 0 until button * 3

        // Caption buttons win over the top/right sizing border, otherwise the upper 6 dp of
        // Close/Maximize/Minimize becomes a resize hit and the first click misses the button.
        if (overButtons) {
            return ptr(
                when {
                    fromRight < button -> HTCLOSE
                    fromRight < button * 2 -> HTMAXBUTTON
                    else -> HTMINBUTTON
                }.toLong(),
            )
        }

        // Resize borders are only 6 dp wide: the rest of the 40 dp caption strip stays
        // draggable, while the very edge still resizes like a normal Windows frame.
        if (!zoomed) {
            val left = x < rect.left + border
            val right = x >= rect.right - border
            val top = y < rect.top + border
            val bottom = y >= rect.bottom - border
            if (left || right || top || bottom) {
                val code = when {
                    top && left -> HTTOPLEFT
                    top && right -> HTOPRIGHT
                    bottom && left -> HTBOTTOMLEFT
                    bottom && right -> HTBOTTOMRIGHT
                    left -> HTLEFT
                    right -> HTRIGHT
                    top -> HTTOP
                    else -> HTBOTTOM
                }
                return ptr(code.toLong())
            }
        }

        // Return HTCLIENT for the caption strip so Compose's draggableWindowArea always receives
        // pointer events (AWT's undecorated peer swallows WM_NCLBUTTONDOWN/HTCAPTION).
        return ptr(HTCLIENT.toLong())
    }

    // ---- Win32 constants ---------------------------------------------------

    private const val GWL_STYLE = -16
    private const val GWL_WNDPROC = -4
    private const val WS_VISIBLE = 0x10000000
    private const val WS_CAPTION = 0x00C00000
    private const val WS_THICKFRAME = 0x00040000
    private const val WS_MAXIMIZEBOX = 0x00010000
    private const val WS_MINIMIZEBOX = 0x00020000
    private const val WS_SYSMENU = 0x00080000

    private const val SWP_NOSIZE = 0x0001
    private const val SWP_NOMOVE = 0x0002
    private const val SWP_NOZORDER = 0x0004
    private const val SWP_NOACTIVATE = 0x0010
    private const val SWP_FRAMECHANGED = 0x0020

    private const val WM_SIZE = 0x0005
    private const val WM_SYSCOMMAND = 0x0112
    private const val WM_GETMINMAXINFO = 0x0024
    private const val WM_NCCALCSIZE = 0x0083
    private const val WM_NCHITTEST = 0x0084
    private const val WM_NCMOUSEMOVE = 0x00A0
    private const val WM_NCLBUTTONDOWN = 0x00A1
    private const val WM_MOUSEMOVE = 0x0200
    private const val WM_EXITSIZEMOVE = 0x0232
    private const val WM_NCMOUSELEAVE = 0x02A2

    private const val SC_MINIMIZE = 0xF020
    private const val SC_MAXIMIZE = 0xF030
    internal const val SC_RESTORE = 0xF120

    private const val HTCLIENT = 1
    private const val HTCAPTION = 2
    private const val HTMINBUTTON = 8
    private const val HTMAXBUTTON = 9
    private const val HTLEFT = 10
    private const val HTRIGHT = 11
    private const val HTTOP = 12
    private const val HTTOPLEFT = 13
    private const val HTOPRIGHT = 14
    private const val HTBOTTOM = 15
    private const val HTBOTTOMLEFT = 16
    private const val HTBOTTOMRIGHT = 17
    private const val HTCLOSE = 20

    private const val MONITOR_DEFAULTTONEAREST = 2
    private const val TME_LEAVE = 0x00000002
    private const val TME_NONCLIENT = 0x00000010
    private const val AW_HIDE = 0x00010000
    private const val AW_BLEND = 0x00080000
    private const val SW_RESTORE = 9

    // ---- Win32 types -------------------------------------------------------

    @Structure.FieldOrder("left", "top", "right", "bottom")
    class RECT : Structure {
        @JvmField var left: Int = 0
        @JvmField var top: Int = 0
        @JvmField var right: Int = 0
        @JvmField var bottom: Int = 0

        constructor() : super()
        constructor(peer: Pointer?) : super(peer)
    }

    @Structure.FieldOrder("x", "y")
    class POINT : Structure {
        @JvmField var x: Int = 0
        @JvmField var y: Int = 0

        constructor() : super()
    }

    /** Nested structures need a read/write from their peer before their fields are usable. */
    @Structure.FieldOrder("ptReserved", "ptMaxSize", "ptMaxPosition", "ptMinTrackSize", "ptMaxTrackSize")
    class MINMAXINFO(peer: Pointer?) : Structure(peer) {
        @JvmField var ptReserved: POINT = POINT()
        @JvmField var ptMaxSize: POINT = POINT()
        @JvmField var ptMaxPosition: POINT = POINT()
        @JvmField var ptMinTrackSize: POINT = POINT()
        @JvmField var ptMaxTrackSize: POINT = POINT()
    }

    @Structure.FieldOrder("cbSize", "rcMonitor", "rcWork", "dwFlags")
    class MONITORINFO : Structure {
        @JvmField var cbSize: Int = 0
        @JvmField var rcMonitor: RECT = RECT()
        @JvmField var rcWork: RECT = RECT()
        @JvmField var dwFlags: Int = 0

        constructor() : super()
    }

    @Structure.FieldOrder("length", "flags", "showCmd", "ptMinPosition", "ptMaxPosition", "rcNormalPosition")
    class WINDOWPLACEMENT : Structure {
        @JvmField var length: Int = 0
        @JvmField var flags: Int = 0
        @JvmField var showCmd: Int = 0
        @JvmField var ptMinPosition: POINT = POINT()
        @JvmField var ptMaxPosition: POINT = POINT()
        @JvmField var rcNormalPosition: RECT = RECT()

        constructor() : super()
    }

    @Structure.FieldOrder("cbSize", "dwFlags", "hwndTrack", "dwHoverTime")
    class TRACKMOUSEEVENT : Structure {
        @JvmField var cbSize: Int = 0
        @JvmField var dwFlags: Int = 0
        @JvmField var hwndTrack: Pointer? = null
        @JvmField var dwHoverTime: Int = 0

        constructor() : super()
    }

    @Structure.FieldOrder("cxLeftWidth", "cxRightWidth", "cyTopHeight", "cyBottomHeight")
    class MARGINS : Structure {
        @JvmField var cxLeftWidth: Int = 0
        @JvmField var cxRightWidth: Int = 0
        @JvmField var cyTopHeight: Int = 0
        @JvmField var cyBottomHeight: Int = 0

        constructor() : super()
    }

    internal interface DwmapiEx : StdCallLibrary {
        fun DwmExtendFrameIntoClientArea(hwnd: Pointer?, margins: MARGINS): Int

        companion object {
            val INSTANCE: DwmapiEx = Native.load("dwmapi", DwmapiEx::class.java, W32APIOptions.DEFAULT_OPTIONS)
        }
    }

    internal interface User32Ex : StdCallLibrary {
        // Win32 returns a single pointer-sized integer for these, including 0 for failure.
        // All pointer returns/parameters are nullable because JNA's `Pointer.NULL` is Java null.
        fun GetWindowLongPtrW(hwnd: Pointer?, index: Int): Pointer?
        fun SetWindowLongPtrW(hwnd: Pointer?, index: Int, value: Pointer?): Pointer?
        fun CallWindowProcW(previous: Pointer?, hwnd: Pointer?, msg: Int, wParam: Long, lParam: Long): Pointer?
        fun DefWindowProcW(hwnd: Pointer?, msg: Int, wParam: Long, lParam: Long): Pointer?
        fun SetWindowPos(hwnd: Pointer?, after: Pointer?, x: Int, y: Int, cx: Int, cy: Int, flags: Int): Boolean
        fun IsZoomed(hwnd: Pointer?): Boolean
        fun GetWindowRect(hwnd: Pointer?, rect: RECT): Boolean
        fun GetWindowPlacement(hwnd: Pointer?, placement: WINDOWPLACEMENT): Boolean
        fun SendMessageW(hwnd: Pointer?, msg: Int, wParam: Long, lParam: Long): Pointer?
        fun PostMessageW(hwnd: Pointer?, msg: Int, wParam: Long, lParam: Long): Boolean
        fun ReleaseCapture(): Boolean
        fun SetForegroundWindow(hwnd: Pointer?): Boolean
        fun ShowWindow(hwnd: Pointer?, nCmdShow: Int): Boolean
        fun AnimateWindow(hwnd: Pointer?, timeMs: Int, flags: Int): Boolean
        fun MonitorFromWindow(hwnd: Pointer?, flags: Int): Pointer?
        fun GetMonitorInfoW(monitor: Pointer?, info: MONITORINFO): Boolean
        fun GetDpiForWindow(hwnd: Pointer?): Int
        fun TrackMouseEvent(track: TRACKMOUSEEVENT): Boolean

        companion object {
            val INSTANCE: User32Ex = Native.load("user32", User32Ex::class.java, W32APIOptions.DEFAULT_OPTIONS)
        }
    }
}

/**
 * Persisted window placement.
 *
 * JSON in `%APPDATA%\Lumen\window.json` rather than a database row: the window is created before
 * any service is up, so this has to be readable without the DB; it is one small value with no
 * query surface; and a corrupt file degrading to «default size, centred» is the right failure.
 */
@Serializable
data class WindowGeometry(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val maximized: Boolean = false,
)

object WindowGeometryStore {

    private val log = Log.get("WindowGeometryStore")

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        prettyPrint = true
    }

    val file: Path get() = AppPaths.root.resolve("window.json")

    fun load(): WindowGeometry? {
        if (!Files.exists(file)) return null
        return runCatching {
            json.decodeFromString(WindowGeometry.serializer(), Files.readString(file))
        }.onFailure {
            log.warn("Не удалось прочитать геометрию окна, используется стандартная: {}", it.message)
        }.getOrNull()
    }

    fun save(geometry: WindowGeometry) {
        runCatching {
            Files2.ensureParent(file)
            val part = Files2.partFile(file)
            Files.writeString(part, json.encodeToString(WindowGeometry.serializer(), geometry))
            Files2.atomicMove(part, file)
        }.onFailure {
            log.warn("Не удалось сохранить геометрию окна: {}", it.message)
        }
    }
}
