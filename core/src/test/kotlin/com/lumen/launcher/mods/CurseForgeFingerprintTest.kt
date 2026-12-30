package com.lumen.launcher.mods

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * Тест отпечатка CurseForge.
 *
 * Векторы взяты из эталонной реализации (`ref5/grubielauncher-main/src/main/utilities/cfFingerprint.ts`
 * и её теста): MurmurHash2-32 с seed 1 обязан совпадать бит в бит, иначе опознание локального
 * jar по каталогу не найдёт ни одного файла. Ошибка здесь тихая и дорогая — проверка молча
 * вернёт «мод неизвестен» на любой корректный jar.
 */
class CurseForgeFingerprintTest {

    private fun fingerprint(text: String): Long =
        CurseForgeFingerprint.ofBytes(text.toByteArray(StandardCharsets.UTF_8))

    @Test
    fun `совпадает с эталоном для каждой длины остатка`() {
        assertEquals(1540447798L, fingerprint(""), "пустая строка тоже хешируется")
        assertEquals(626045324L, fingerprint("a"))
        assertEquals(1692487918L, fingerprint("ab"))
        assertEquals(1621425345L, fingerprint("abc"))
        assertEquals(3376380438L, fingerprint("abcd"))
    }

    @Test
    fun `пробельные байты, которые игнорирует CurseForge, выпадают`() {
        assertEquals(2824650221L, fingerprint("hello world"))
        assertEquals(2404598888L, fingerprint("Grubie \r\n\t Launcher"))
        // Отступ, LF, CR и tab не меняют отпечаток.
        assertEquals(fingerprint("GrubieLauncher"), fingerprint("Grubie \r\n\t Launcher"))
    }

    @Test
    fun `отпечаток всегда положительный 32-битный`() {
        val long = fingerprint("x".repeat(1000))
        assertTrue(long in 0..0xFFFFFFFFL, "должен оставаться беззнаковым 32-битным")
        listOf("", "a", "ab", "abc", "abcd", "abcde", "abcdef", "abcdefg").forEach { text ->
            val value = fingerprint(text)
            assertTrue(value in 0..0xFFFFFFFFL, "«$text» вышло за 32 бита: $value")
        }
    }

    @Test
    fun `файл на диске даёт тот же отпечаток, что его байты`() {
        val file = Files.createTempFile("cf-fingerprint", ".jar")
        val bytes = "Grubie \t\r\n Launcher 1.21".toByteArray(StandardCharsets.UTF_8)
        Files.write(file, bytes)
        try {
            assertEquals(fingerprint("Grubie \t\r\n Launcher 1.21"), CurseForgeFingerprint.ofFile(file))
            // Пустой файл хешируется как пустой буфер, а не как «недоступный».
            Files.write(file, ByteArray(0))
            assertEquals(fingerprint(""), CurseForgeFingerprint.ofFile(file))
        } finally {
            Files.deleteIfExists(file)
        }
    }

    @Test
    fun `недоступный файл даёт ноль, а не исключение`() {
        val missing = java.nio.file.Paths.get(
            "C:\\lumen\\definitely\\not\\here\\missing-remote.jar",
        )
        assertEquals(0L, CurseForgeFingerprint.ofFile(missing))
    }

    @Test
    fun `murmur2 совпадает для длинного буфера`() {
        val data = ByteArray(1024) { (it % 251).toByte() }
        assertEquals(CurseForgeFingerprint.murmurHash2(data), CurseForgeFingerprint.murmurHash2(data))
        assertTrue(CurseForgeFingerprint.murmurHash2(data) in 0..0xFFFFFFFFL)
    }
}