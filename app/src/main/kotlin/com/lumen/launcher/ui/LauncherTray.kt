package com.lumen.launcher.ui

import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.util.Log
import java.awt.CheckboxMenuItem
import java.awt.Image
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.event.ActionListener
import java.awt.event.ItemListener
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.net.URL
import javax.swing.SwingUtilities

/**
 * Windows system tray adapter.
 *
 * Why AWT rather than a Compose window: `SystemTray` is the only supported way to keep a JVM
 * launcher reachable after the visible window is hidden, and it stays available while the
 * Compose window is disposed. All tray mutations run on the AWT event thread so callbacks and
 * window restoration never race with Swing's own event queue.
 */
class LauncherTray(
    private val onOpen: () -> Unit,
    private val onExit: () -> Unit,
    private val onMinimizeToTrayChanged: (Boolean) -> Boolean,
) {
    private val log = Log.get("LauncherTray")
    private var trayIcon: TrayIcon? = null
    private var systemTray: SystemTray? = null
    private val minimizeItem = CheckboxMenuItem()

    val supported: Boolean get() = SystemTray.isSupported()
    val active: Boolean get() = trayIcon != null

    fun install(minimizeToTrayOnClose: Boolean) {
        if (!supported || trayIcon != null) return
        if (SwingUtilities.isEventDispatchThread()) {
            installOnEventThread(minimizeToTrayOnClose)
        } else {
            SwingUtilities.invokeAndWait { installOnEventThread(minimizeToTrayOnClose) }
        }
    }

    private fun installOnEventThread(minimizeToTrayOnClose: Boolean) {
        runCatching {
            val tray = SystemTray.getSystemTray()
            val icon = TrayIcon(loadImage(), VersionTooltip, buildMenu(minimizeToTrayOnClose))
            icon.isImageAutoSize = true
            icon.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(event: MouseEvent) {
                    if (event.button == MouseEvent.BUTTON1 && event.clickCount >= 1) onOpen()
                }
            })
            tray.add(icon)
            systemTray = tray
            trayIcon = icon
        }.onFailure {
            log.warn("Не удалось установить иконку в системный трей: {}", it.message)
        }
    }

    /** Remove the icon on the same AWT thread that created it, so no native tray entry leaks. */
    fun dispose() {
        val icon = trayIcon ?: return
        if (SwingUtilities.isEventDispatchThread()) {
            removeFromEventThread(icon)
        } else {
            SwingUtilities.invokeAndWait { removeFromEventThread(icon) }
        }
        trayIcon = null
        systemTray = null
    }

    private fun removeFromEventThread(icon: TrayIcon) {
        runCatching { systemTray?.remove(icon) }
            .onFailure { log.warn("Не удалось удалить иконку из трея: {}", it.message) }
    }

    fun setMinimizeToTrayOnClose(enabled: Boolean) {
        SwingUtilities.invokeLater { minimizeItem.state = enabled }
    }

    private fun buildMenu(minimizeToTrayOnClose: Boolean): PopupMenu = PopupMenu().apply {
        add(MenuItem(Localization.tr("ui.0280")).also { item ->
            item.addActionListener(ActionListener { onOpen() })
        })
        minimizeItem.label = MinimizeToTrayLabel()
        minimizeItem.state = minimizeToTrayOnClose
        minimizeItem.addItemListener(ItemListener { onMinimizeToTrayChanged(minimizeItem.state) })
        add(minimizeItem)
        add(MenuItem(ExitLabel()).also { item ->
            item.addActionListener(ActionListener { onExit() })
        })
    }

    private fun loadImage(): Image = runCatching {
        val loader = LauncherTray::class.java.classLoader
        val stream = loader.getResourceAsStream("lumen-tray.png")
            ?: loader.getResourceAsStream("lumen-icon.png")
        stream?.use { javax.imageio.ImageIO.read(it) } ?: GeneratedIcon()
    }.getOrElse { GeneratedIcon() }

    /** A 16×16 fallback keeps the tray usable when the branded asset is not on the classpath. */
    private fun GeneratedIcon(): Image {
        val image = java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val graphics = image.createGraphics()
        graphics.color = java.awt.Color(0x30, 0xD7, 0xC0)
        graphics.fillRoundRect(1, 1, 14, 14, 5, 5)
        graphics.color = java.awt.Color.WHITE
        graphics.drawString("L", 5, 12)
        graphics.dispose()
        return image
    }

    private companion object {
        const val VersionTooltip = "Lumen Launcher"
        fun MinimizeToTrayLabel(): String = Localization.format("tray.minimizeToTray")
        fun ExitLabel(): String = Localization.format("tray.exit")
    }
}