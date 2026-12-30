package com.lumen.launcher.worlds

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.DataOutputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPOutputStream

/**
 * Тест чтения данных мира.
 *
 * Fixture собирается вручную как настоящий NBT: `TAG_Compound` с `Data`, в котором `RandomSeed`,
 * `Time`, `DayTime`, `GameType`, `Difficulty` и вложенный `WorldGenSettings`. Это ровно та форма,
 * которую пишет Minecraft, поэтому парсер проверяется на реальной разметке, а не на догадке.
 */
class WorldDataTest {

    @TempDir
    lateinit var tempDir: Path

    private fun writeNbt(out: DataOutputStream) {
        out.writeByte(10) // root compound
        out.writeUTF("")
        // Data compound
        out.writeByte(10)
        out.writeUTF("Data")
        out.writeByte(4)
        out.writeUTF("RandomSeed")
        out.writeLong(123456789L)
        out.writeByte(4)
        out.writeUTF("Time")
        out.writeLong(48000L)
        out.writeByte(4)
        out.writeUTF("DayTime")
        out.writeLong(6000L)
        out.writeByte(3)
        out.writeUTF("GameType")
        out.writeInt(0)
        out.writeByte(1)
        out.writeUTF("Difficulty")
        out.writeByte(2)
        out.writeByte(1)
        out.writeUTF("DifficultyLocked")
        out.writeByte(0)
        // WorldGenSettings compound with seed
        out.writeByte(10)
        out.writeUTF("WorldGenSettings")
        out.writeByte(4)
        out.writeUTF("seed")
        out.writeLong(987654321L)
        out.writeByte(0) // end WorldGenSettings
        out.writeByte(0) // end Data
        out.writeByte(0) // end root
    }

    private fun makeWorld(): Path {
        val dir = tempDir.resolve("TestWorld")
        Files.createDirectories(dir)
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { gz ->
            DataOutputStream(gz).use { out -> writeNbt(out) }
        }
        Files.write(dir.resolve("level.dat"), bytes.toByteArray())
        Files.createDirectories(dir.resolve("advancements"))
        Files.write(dir.resolve("advancements/story-mine_stone.json"), "{}".toByteArray())
        return dir
    }

    @Test
    fun `данные мира читаются из настоящего NBT`() {
        val info = WorldData.read(makeWorld())
        assertEquals("TestWorld", info.worldName)
        // WorldGenSettings.seed важнее RandomSeed, потому что именно он — текущий сид мира.
        assertEquals(987654321L, info.seed)
        assertEquals(48000L, info.gameTimeTicks)
        assertEquals(6000L, info.dayTimeTicks)
        assertEquals("Выживание", info.gameType)
        assertEquals("Нормальная", info.difficulty)
        assertEquals(false, info.difficultyLocked)
        assertEquals(listOf("story-mine_stone"), info.advancements)
        assertTrue(info.sizeBytes > 0)
    }

    @Test
    fun `отсутствующий level dat не бросает и даёт пустые поля`() {
        val dir = tempDir.resolve("EmptyWorld")
        Files.createDirectories(dir)
        val info = WorldData.read(dir)
        assertEquals(null, info.seed)
        assertEquals(emptyList<String>(), info.advancements)
    }

    @Test
    fun `повреждённый level dat возвращает null, а не исключение`() {
        val dir = tempDir.resolve("BrokenWorld")
        Files.createDirectories(dir)
        Files.write(dir.resolve("level.dat"), byteArrayOf(1, 2, 3, 4))
        val info = WorldData.read(dir)
        assertEquals(null, info.seed)
    }
}