package com.lumen.launcher.worlds

import com.lumen.launcher.util.LumenException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path

/**
 * Тест карты чанков.
 *
 * Anvil-регион собирается вручную: 4 КиБ заголовка с длиной/смещением и время, затем
 * минимальное тело чанка. Проверяется чтение координат, фильтр непустых и главное —
 * [ChunkMap.deleteChunks] не удаляет без бэкапа и не портит несвязанные чанки.
 */
class ChunkMapTest {

    @TempDir
    lateinit var tempDir: Path

    /** Собрать регион `r.<rx>.<rz>.mca`, где чанки с индексами `indices` непустые. */
    private fun region(dir: Path, rx: Int, rz: Int, indices: List<Int>): Path {
        Files.createDirectories(dir)
        val header = ByteArray(8192)
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        var sector = 2
        indices.forEach { index ->
            // длину кладём 1 сектор, смещение — куда указывает sector
            val location = (sector shl 8)
            buffer.putInt(index * 4, location)
            buffer.putInt(4096 + index * 4, 1_700_000_000)
            sector++
        }
        val body = ByteArray(maxOf(sector * 4096, 8192))
        System.arraycopy(header, 0, body, 0, 4096)
        val file = dir.resolve("r.$rx.$rz.mca")
        Files.write(file, body)
        return file
    }

    @Test
    fun `карта читает координаты чанков`() {
        val world = tempDir.resolve("world")
        region(world.resolve("region"), 0, 0, listOf(0, 1, 32))
        val chunks = ChunkMap.chunks(world, "overworld")
        // index 0 → x0 z0; index 1 → x1 z0; index 32 → x0 z1
        assertTrue(chunks.any { it.x == 0 && it.z == 0 })
        assertTrue(chunks.any { it.x == 1 && it.z == 0 })
        assertTrue(chunks.any { it.x == 0 && it.z == 1 })
    }

    @Test
    fun `удаление без успешного бэкапа не меняет файл`() {
        val world = tempDir.resolve("world2")
        region(world.resolve("region"), 0, 0, listOf(0, 1))
        val before = Files.readAllBytes(world.resolve("region").resolve("r.0.0.mca"))
        val error = assertThrows(LumenException::class.java) {
            ChunkMap.deleteChunks(world, "overworld", setOf("0,0")) {
                error("Диск заполнен")
            }
        }
        val after = Files.readAllBytes(world.resolve("region").resolve("r.0.0.mca"))
        assertTrue(before.contentEquals(after), "файл не должен меняться без бэкапа")
        assertTrue(error.cause!!.message!!.contains("Диск заполнен"), "первопричина сохраняется для отладки")
    }

    @Test
    fun `удаление после бэкапа обнуляет только нужный чанк`() {
        val world = tempDir.resolve("world3")
        region(world.resolve("region"), 0, 0, listOf(0, 1))
        var backedUp = false
        val removed = ChunkMap.deleteChunks(world, "overworld", setOf("0,0")) { backedUp = true }
        assertEquals(1, removed)
        assertTrue(backedUp)
        val chunks = ChunkMap.chunks(world, "overworld")
        assertEquals(1, chunks.size, "остался только чанк 1,0")
        assertTrue(chunks.any { it.x == 1 && it.z == 0 })
    }

    @Test
    fun `измерения соответствуют каталогам`() {
        val world = tempDir.resolve("world4")
        Files.createDirectories(world.resolve("region"))
        Files.createDirectories(world.resolve("DIM-1").resolve("region"))
        val dims = ChunkMap.dimensions(world)
        assertTrue("overworld" in dims)
        assertTrue("nether" in dims)
        assertTrue("end" !in dims)
    }
}
