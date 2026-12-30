package com.lumen.launcher.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/**
 * Тест режимов показа.
 *
 * Главное поведение, которое тихо ломается: в обычном режиме текст показывается как есть, а в
 * режиме стрима — замазан, и *ни один* вызов не должен вернуть настоящее значение. Портативный
 * режим проверяется по маркерному файлу, потому что иначе пользователь получает данные в
 * `%APPDATA%` вместо папки, которую скопировал.
 */
class DisplayModeTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `обычный режим не меняет текст`() {
        DisplayMode.setStreamer(false)
        assertEquals("C:\\instances\\world", DisplayMode.redact("C:\\instances\\world"))
        assertEquals("", DisplayMode.redact(null))
    }

    @Test
    fun `режим стрима скрывает значение`() {
        DisplayMode.setStreamer(true)
        try {
            assertEquals("••••••", DisplayMode.redact("C:\\instances\\world"))
            assertEquals("••••••", DisplayMode.redact("127.0.0.1:25565"))
            assertEquals("", DisplayMode.redact(null))
            assertEquals("", DisplayMode.redact(""))
        } finally {
            DisplayMode.setStreamer(false)
        }
    }

    @Test
    fun `режим стрима снова выключается`() {
        DisplayMode.setStreamer(true)
        DisplayMode.setStreamer(false)
        assertEquals("plain", DisplayMode.redact("plain"))
        assertFalse(DisplayMode.isStreamer)
    }

    @Test
    fun `маркер включает портативный режим`() {
        val dir = tempDir.resolve("portable")
        Files.createDirectories(dir)
        assertFalse(DisplayMode.detectPortable(dir), "без маркера режим выключен")
        assertEquals(DisplayMode.dataRoot(tempDir.resolve("appdata"), dir), tempDir.resolve("appdata"))
        Files.createFile(dir.resolve("portable.flag"))
        assertTrue(DisplayMode.detectPortable(dir))
        assertEquals(DisplayMode.dataRoot(tempDir.resolve("appdata"), dir), dir.resolve("data"))
    }

    @Test
    fun `без каталога режим просто выключен`() {
        val missing = tempDir.resolve("no/such/dir")
        assertFalse(DisplayMode.detectPortable(missing))
    }
}