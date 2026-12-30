package com.lumen.launcher.ui.effects

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import java.awt.FileDialog
import java.awt.Frame
import java.awt.KeyboardFocusManager
import java.awt.Window
import javax.swing.SwingUtilities

/**
 * Native Windows file picker backed by `comdlg32.GetOpenFileNameW` so extension filters
 * (`*.png;*.jpg;*.jpeg;*.webp;*.gif`) work reliably on Windows 10/11, where AWT's
 * `FileDialog.setFilenameFilter` is silently ignored.
 *
 * Falls back to AWT `FileDialog` if native interop is unavailable.
 */
internal object BackgroundFilePicker {

    private const val OFN_NOCHANGEDIR = 0x00000008
    private const val OFN_PATHMUSTEXIST = 0x00000800
    private const val OFN_FILEMUSTEXIST = 0x00001000
    private const val OFN_EXPLORER = 0x00080000
    private const val COINIT_APARTMENTTHREADED = 0x2
    private const val MAX_PATH_CHARS = 32_768

    /**
     * Open a modal system file picker for background images and animated GIFs.
     *
     * Must be called off the Compose / Swing UI thread so the main window stays responsive while
     * the OS dialog runs its modal loop.
     */
    fun pickImageOrGif(
        title: String,
        imageFilterLabel: String,
        allFilesFilterLabel: String,
    ): String? {
        val nativeResult = runCatching {
            pickWithWin32(title, imageFilterLabel, allFilesFilterLabel)
        }
        if (nativeResult.isSuccess) {
            return nativeResult.getOrNull()
        }
        return pickWithAwtFallback(title)
    }

    private fun pickWithWin32(
        title: String,
        imageFilterLabel: String,
        allFilesFilterLabel: String,
    ): String? {
        // Initialize COM STA on this worker thread so Windows renders the modern Explorer open dialog.
        val comHr = runCatching { Ole32.INSTANCE.CoInitializeEx(null, COINIT_APARTMENTTHREADED) }.getOrNull()
        val shouldUninit = comHr == 0 || comHr == 1
        try {
            val ownerWindow = resolveOwnerWindow()
            val ownerHwnd = ownerWindow?.let { win ->
                runCatching { Native.getComponentPointer(win) }.getOrNull()
            }

            // Double-NUL terminated UTF-16 filter specification required by OPENFILENAMEW.
            val filterText = "$imageFilterLabel\u0000*.png;*.jpg;*.jpeg;*.webp;*.gif\u0000$allFilesFilterLabel\u0000*.*\u0000\u0000"
            val filterBuf = toWideMemory(filterText)
            val titleBuf = toWideMemory("$title\u0000")
            val fileBuf = Memory(MAX_PATH_CHARS * 2L).apply { clear() }

            val ofn = OPENFILENAMEW().apply {
                lStructSize = size()
                hwndOwner = ownerHwnd
                lpstrFilter = filterBuf
                nFilterIndex = 1
                lpstrFile = fileBuf
                nMaxFile = MAX_PATH_CHARS
                lpstrTitle = titleBuf
                // OFN_NOCHANGEDIR prevents Windows from mutating the JVM working directory.
                Flags = OFN_PATHMUSTEXIST or OFN_FILEMUSTEXIST or OFN_NOCHANGEDIR or OFN_EXPLORER
            }
            val ok = Comdlg32.INSTANCE.GetOpenFileNameW(ofn)
            // Keep references alive across the native call before reading back the selected path.
            val selected = if (ok) fileBuf.getWideString(0).takeIf { it.isNotBlank() } else null
            return if (filterBuf.size() > 0 && titleBuf.size() > 0) selected else selected
        } finally {
            if (shouldUninit) {
                runCatching { Ole32.INSTANCE.CoUninitialize() }
            }
        }
    }

    private fun pickWithAwtFallback(title: String): String? {
        var picked: String? = null
        val run = {
            val owner = resolveOwnerWindow() as? Frame
            val dialog = FileDialog(owner, title, FileDialog.LOAD)
            dialog.file = "*.png;*.jpg;*.jpeg;*.webp;*.gif"
            dialog.isVisible = true
            val dir = dialog.directory
            val file = dialog.file
            dialog.dispose()
            picked = if (!dir.isNullOrBlank() && !file.isNullOrBlank()) "$dir$file" else null
        }
        runCatching {
            if (SwingUtilities.isEventDispatchThread()) run() else SwingUtilities.invokeAndWait(run)
        }
        return picked
    }

    private fun resolveOwnerWindow(): Window? =
        KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
            ?: Window.getWindows().firstOrNull { it.isDisplayable && it.isVisible }

    private fun toWideMemory(text: String): Memory {
        val chars = text.toCharArray()
        return Memory((chars.size * 2L).coerceAtLeast(2L)).apply {
            write(0L, chars, 0, chars.size)
        }
    }

    @Structure.FieldOrder(
        "lStructSize",
        "hwndOwner",
        "hInstance",
        "lpstrFilter",
        "lpstrCustomFilter",
        "nMaxCustFilter",
        "nFilterIndex",
        "lpstrFile",
        "nMaxFile",
        "lpstrFileTitle",
        "nMaxFileTitle",
        "lpstrInitialDir",
        "lpstrTitle",
        "Flags",
        "nFileOffset",
        "nFileExtension",
        "lpstrDefExt",
        "lCustData",
        "lpfnHook",
        "lpTemplateName",
        "pvReserved",
        "dwReserved",
        "FlagsEx",
    )
    class OPENFILENAMEW : Structure() {
        @JvmField var lStructSize: Int = 0
        @JvmField var hwndOwner: Pointer? = null
        @JvmField var hInstance: Pointer? = null
        @JvmField var lpstrFilter: Pointer? = null
        @JvmField var lpstrCustomFilter: Pointer? = null
        @JvmField var nMaxCustFilter: Int = 0
        @JvmField var nFilterIndex: Int = 0
        @JvmField var lpstrFile: Pointer? = null
        @JvmField var nMaxFile: Int = 0
        @JvmField var lpstrFileTitle: Pointer? = null
        @JvmField var nMaxFileTitle: Int = 0
        @JvmField var lpstrInitialDir: Pointer? = null
        @JvmField var lpstrTitle: Pointer? = null
        @JvmField var Flags: Int = 0
        @JvmField var nFileOffset: Short = 0
        @JvmField var nFileExtension: Short = 0
        @JvmField var lpstrDefExt: Pointer? = null
        @JvmField var lCustData: Pointer? = null
        @JvmField var lpfnHook: Pointer? = null
        @JvmField var lpTemplateName: Pointer? = null
        @JvmField var pvReserved: Pointer? = null
        @JvmField var dwReserved: Int = 0
        @JvmField var FlagsEx: Int = 0
    }

    private interface Comdlg32 : StdCallLibrary {
        fun GetOpenFileNameW(ofn: OPENFILENAMEW): Boolean

        companion object {
            val INSTANCE: Comdlg32 =
                Native.load("comdlg32", Comdlg32::class.java, W32APIOptions.DEFAULT_OPTIONS)
        }
    }

    private interface Ole32 : StdCallLibrary {
        fun CoInitializeEx(reserved: Pointer?, coInit: Int): Int
        fun CoUninitialize()

        companion object {
            val INSTANCE: Ole32 =
                Native.load("ole32", Ole32::class.java, W32APIOptions.DEFAULT_OPTIONS)
        }
    }
}
