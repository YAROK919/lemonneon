package com.lumen.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.lumen.launcher.ui.AppState
import com.lumen.launcher.ui.LauncherTray
import com.lumen.launcher.ui.LumenShell
import com.lumen.launcher.ui.WindowChrome
import com.lumen.launcher.ui.WindowGeometryStore
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.Version
import com.lumen.launcher.ui.theme.LumenColors
import com.lumen.launcher.ui.theme.LumenTheme
import com.lumen.launcher.ui.theme.LumenType
import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.Platform
import com.lumen.launcher.util.SingleInstanceLock
import kotlinx.coroutines.delay
import java.awt.Frame
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.awt.dnd.DropTargetEvent
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

/**
 * Launcher entry point.
 *
 * There is exactly one Windows check in the product, and this is it: [Platform.requireWindowsOrNull]
 * refuses the host before any HTTP client, database or JVM download is created, so a
 * non-Windows run cannot write a single byte under a half-supported path scheme.
 */
fun main() {
    // Logback resolves `lumen.logs` when the first logger is created, so the directory has to
    // be known before anything logs — including the Windows refusal below.
    System.setProperty("lumen.logs", AppPaths.logs.toString())

    val log = Log.get("Main")

    val refusal = Platform.requireWindowsOrNull()
    if (refusal != null) {
        log.error("Запуск отклонён: {}", refusal)
        runRefusalWindow(refusal)
        return
    }

    // Prevent parallel launcher instances from fighting over SQLite and duplicating tray icons.
    val instanceLock = SingleInstanceLock(AppPaths.root)
    if (!instanceLock.acquire()) {
        log.info("Lumen Launcher уже запущен; окно активировано, повторный процесс завершается.")
        exitProcess(0)
    }

    application {
        // Read before the window exists: the geometry decides the window's initial size, and the
        // file must not need the database (the window is created first).
        val savedGeometry = remember { WindowGeometryStore.load() }
        var exiting = false
        val tray = remember { mutableStateOf<LauncherTray?>(null) }

        fun releaseResources(state: AppState?) {
            runCatching { WindowChrome.saveGeometry() }
            runCatching { tray.value?.dispose() }
            runCatching { state?.dispose() }
            runCatching { LauncherServices.shutdown() }
            runCatching { instanceLock.close() }
        }

        fun exitLauncher(state: AppState? = AppStateHolder.state) {
            if (exiting) return
            exiting = true
            releaseResources(state)
            // AWT's system tray can keep a non-daemon event thread alive after exitApplication().
            exitProcess(0)
        }

        fun exitForUpdate(installer: Path, state: AppState? = AppStateHolder.state) {
            if (exiting) return
            val normalized = installer.toAbsolutePath().normalize()
            val fileName = normalized.fileName?.toString().orEmpty()
            val validExt = fileName.endsWith(".msi", ignoreCase = true) || fileName.endsWith(".exe", ignoreCase = true)
            if (!validExt || fileName.contains('\u0000') || !Files.isRegularFile(normalized)) {
                log.warn("Установщик обновления отсутствует или имеет недопустимое расширение: {}", fileName)
                return
            }
            exiting = true
            // Capture the updater reference before shutting down ServiceRegistry so handOff runs
            // strictly after SQLite, the tray icon, and the single-instance lock are released.
            val updater = runCatching { LauncherServices.get().updater }.getOrNull()
            releaseResources(state)
            runCatching {
                if (updater != null) {
                    updater.handOff(normalized)
                } else {
                    val path = normalized.toString()
                    val cmd = if (path.endsWith(".msi", ignoreCase = true)) {
                        listOf("msiexec.exe", "/i", path, "/qb", "/norestart")
                    } else {
                        listOf(path)
                    }
                    ProcessBuilder(cmd)
                        .directory(normalized.parent?.toFile())
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start()
                }
            }.onFailure {
                log.error("Не удалось передать управление установщику обновления: {}", it.message)
            }
            exitProcess(0)
        }

        fun restoreFromTray() {
            val target = AppStateHolder.window ?: return
            SwingUtilities.invokeLater {
                target.isVisible = true
                (target as? Frame)?.extendedState = Frame.NORMAL
                target.toFront()
                target.requestFocus()
                // Win32 refuses SetForegroundWindow from a background tray click; sending the
                // system restore command lets Windows activate the unminimised window itself.
                if (WindowChrome.installed) WindowChrome.sendSysCommand(WindowChrome.SC_RESTORE)
                WindowChrome.bringToFront(target)
            }
        }

        LaunchedEffect(Unit) {
            instanceLock.setOnActivate { restoreFromTray() }
        }

        // The saved bounds are AWT pixels (see WindowGeometryStore). Compose's `dp` is the same
        // physical pixel when AWT is DPI-unaware, but at per-monitor DPI awareness a 150% saved
        // width of 1590 px would become 1590 dp = 2385 px. Keep the initial Compose state in AWT
        // pixels; WindowChrome.restore applies the sanitized bounds to the AWT window afterwards.
        val windowState = rememberWindowState(
            size = savedGeometry?.let {
                DpSize(
                    it.width.coerceAtLeast(WindowChrome.MIN_WIDTH_DP).toFloat().dp,
                    it.height.coerceAtLeast(WindowChrome.MIN_HEIGHT_DP).toFloat().dp,
                )
            } ?: DpSize(1280.dp, 820.dp),
            position = savedGeometry?.let { WindowPosition(it.x.dp, it.y.dp) }
                ?: WindowPosition(Alignment.Center),
        )

        val windowIcon = remember {
            runCatching {
                Thread.currentThread().contextClassLoader
                    ?.getResourceAsStream("lumen-icon.png")
                    ?.use { BitmapPainter(loadImageBitmap(it)) }
            }.getOrNull()
        }

        // `undecorated = true` removes the Windows caption: the app draws its own title bar
        // (see `LumenTitleBar`) in the launcher palette. Drag, resize, snap, double-click and the
        // caption-button hit zones are restored by the `WindowChrome` WndProc hook.
        Window(
            onCloseRequest = {
                val state = AppStateHolder.state
                if (state?.minimizeToTrayOnClose == true && tray.value?.active == true) {
                    val current = AppStateHolder.window
                    if (current != null) {
                        WindowChrome.hideToTray(current)
                    }
                } else {
                    exitLauncher(state)
                }
            },
            state = windowState,
            title = Version.displayName,
            icon = windowIcon,
            undecorated = true,
            transparent = false,
            resizable = true,
        ) {
            window.minimumSize = java.awt.Dimension(
                WindowChrome.MIN_WIDTH_DP,
                WindowChrome.MIN_HEIGHT_DP,
            )
            AppStateHolder.window = window

            // The AWT peer does not exist until the window is realised, and `getComponentPointer`
            // returns 0 before that. Retrying for a couple of seconds covers slow first frames;
            // after that the Compose fallback keeps the bar usable.
            LaunchedEffect(window) {
                var attempts = 0
                while (!WindowChrome.install(window) && attempts < 60) {
                    delay(50)
                    attempts++
                }
                WindowChrome.restore(window, savedGeometry)
            }
            DisposableEffect(window) {
                onDispose {
                    AppStateHolder.window = null
                    runCatching { WindowChrome.uninstall(window) }
                }
            }

            LumenTheme {
                val state = remember {
                    AppState(LauncherServices.get()).also {
                        it.onExitForUpdate = { installer -> exitForUpdate(installer, it) }
                        AppStateHolder.state = it
                        it.bootstrap()
                    }
                }
                LaunchedEffect(state) {
                    val launcherTray = LauncherTray(
                        onOpen = { restoreFromTray() },
                        onExit = { exitLauncher(state) },
                        onMinimizeToTrayChanged = { enabled ->
                            state.setMinimizeToTrayOnClose(enabled)
                            tray.value?.setMinimizeToTrayOnClose(enabled)
                            true
                        },
                    )
                    if (launcherTray.supported) {
                        launcherTray.install(state.minimizeToTrayOnClose)
                        tray.value = launcherTray
                    }
                }
                LaunchedEffect(state.minimizeToTrayOnClose, tray.value) {
                    // Keep the tray menu checkbox synchronized when the user flips the switch in Settings.
                    tray.value?.setMinimizeToTrayOnClose(state.minimizeToTrayOnClose)
                }
                DisposableEffect(Unit) {
                    onDispose { runCatching { tray.value?.dispose() } }
                }
                DisposableEffect(window, state) {
                    // Accept dragged .jar / .zip / .mrpack files directly onto the launcher window.
                    val dropTarget = DropTarget(
                        window,
                        DnDConstants.ACTION_COPY,
                        object : DropTargetAdapter() {
                            override fun dragEnter(dtde: DropTargetDragEvent) {
                                if (state.loggedIn && dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                                    dtde.acceptDrag(DnDConstants.ACTION_COPY)
                                    state.isFileDropHovering = true
                                } else {
                                    dtde.rejectDrag()
                                }
                            }

                            override fun dragOver(dtde: DropTargetDragEvent) {
                                if (state.loggedIn && dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                                    dtde.acceptDrag(DnDConstants.ACTION_COPY)
                                    state.isFileDropHovering = true
                                } else {
                                    dtde.rejectDrag()
                                }
                            }

                            override fun dragExit(dte: DropTargetEvent) {
                                state.isFileDropHovering = false
                            }

                            override fun drop(dtde: DropTargetDropEvent) {
                                state.isFileDropHovering = false
                                if (!state.loggedIn || !dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                                    dtde.rejectDrop()
                                    return
                                }
                                dtde.acceptDrop(DnDConstants.ACTION_COPY)
                                val dropped = runCatching {
                                    @Suppress("UNCHECKED_CAST")
                                    dtde.transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<File>
                                }.getOrNull().orEmpty()
                                val candidate = dropped.firstOrNull { file ->
                                    val lower = file.name.lowercase()
                                    lower.endsWith(".jar") || lower.endsWith(".zip") || lower.endsWith(".mrpack")
                                } ?: dropped.firstOrNull()
                                if (candidate != null) {
                                    state.installFromLocalFile(candidate.toPath())
                                }
                                dtde.dropComplete(candidate != null)
                            }
                        },
                        true,
                    )
                    onDispose {
                        state.isFileDropHovering = false
                        runCatching {
                            dropTarget.isActive = false
                            window.dropTarget = null
                        }
                    }
                }
                LaunchedEffect(state) { state.loadServers() }
                LaunchedEffect(state) { state.loadServerCatalog() }
                LumenShell(
                    state,
                    window = window,
                    onCloseRequest = {
                        if (state.minimizeToTrayOnClose && tray.value?.active == true) {
                            WindowChrome.hideToTray(window)
                        } else {
                            exitLauncher(state)
                        }
                    },
                )
            }
        }
    }
}

/** Holds the composition-root-backed state so the close handler can dispose it. */
private object AppStateHolder {
    @Volatile
    var state: AppState? = null
    @Volatile
    var window: java.awt.Window? = null
}

/**
 * The refusal screen for a non-Windows host.
 *
 * It is a bare [application] window on purpose: the launcher's theme, services and file
 * layout are all Windows-shaped, and none of them may be initialised to show this message.
 */
private fun runRefusalWindow(message: String) {
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = Localization.tr("window.unsupportedTitle"),
            state = rememberWindowState(size = DpSize(560.dp, 260.dp)),
        ) {
            LumenTheme {
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(message, style = LumenType.ScreenTitle, color = LumenColors.Text)
                }
            }
        }
    }
}
