package com.lumen.launcher.worlds

import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.lumenError
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater

/**
 * Карта чанков мира по измерениям, с фильтрами и удалением чанков только после бэкапа.
 *
 * Anvil-формат (.mca) устроен как 32×32 таблица: 4 КиБ заголовка с длиной и смещением каждого
 * чанка, затем сжатые NBT-чанки. Здесь читается только заголовок региона (для карты) и, когда
 * удаляем, переписывается таблица без нужного чанка — сами данные не декомпрессируются.
 *
 * Удаление чанка — необратимая операция, поэтому [deleteChunks] требует [BackupFn]: без
 * успешной копии (мира или региона) ни один байт не меняется. Это главный инвариант раздела:
 * лаунчер не должен позволять стереть чанк, не оставив возможности откатить.
 */
object ChunkMap {

    private val log = Log.get("ChunkMap")

    /** Один загруженный чанк в карте. */
    data class Chunk(
        val region: String,
        val x: Int,
        val z: Int,
        val hasData: Boolean,
        val lastModified: Long,
    ) {
        val key: String get() = "$x,$z"
    }

    /** Измерения, которые есть в мире, и их каталоги. */
    fun dimensions(worldDir: Path): List<String> {
        val standard = worldDir.resolve("region")
        val result = mutableListOf<String>()
        if (Files.isDirectory(standard)) result += "overworld"
        listOf("DIM-1" to "nether", "DIM1" to "end").forEach { (dir, name) ->
            if (Files.isDirectory(worldDir.resolve(dir).resolve("region"))) result += name
        }
        listOf("dimensions").forEach { _ ->
            val custom = worldDir.resolve("dimensions")
            if (Files.isDirectory(custom)) {
                Files2.listDir(custom).filter { Files.isDirectory(it) }.forEach { namespace ->
                    Files2.listDir(namespace).filter { Files.isDirectory(it) }.forEach { dim ->
                        result += "${namespace.fileName}:${dim.fileName}"
                    }
                }
            }
        }
        return result
    }

    /** Каталог региона для измерения. */
    fun regionDirectory(worldDir: Path, dimension: String): Path? = when (dimension) {
        "overworld" -> worldDir.resolve("region")
        "nether" -> worldDir.resolve("DIM-1").resolve("region")
        "end" -> worldDir.resolve("DIM1").resolve("region")
        else -> {
            val parts = dimension.split(':')
            if (parts.size == 2) worldDir.resolve("dimensions").resolve(parts[0]).resolve(parts[1]).resolve("region")
            else null
        }
    }

    /**
     * Чанки измерения.
     *
     * [filterHasData] при `true` возвращает только непустые чанки; при `false` — все ячейки
     * региона, включая пустые, как карта «где что есть».
     */
    fun chunks(worldDir: Path, dimension: String, filterHasData: Boolean = true): List<Chunk> {
        val dir = regionDirectory(worldDir, dimension) ?: return emptyList()
        if (!Files.isDirectory(dir)) return emptyList()
        return Files2.listDir(dir)
            .filter { it.fileName.toString().endsWith(".mca", true) }
            .flatMap { region -> readRegionHeader(region) }
            .filter { !filterHasData || it.hasData }
            .sortedWith(compareBy({ it.z }, { it.x }))
    }

    /**
     * Удалить чанки из регионов, предварительно потребовав бэкап.
     *
     * [backup] вызывается один раз перед любой записью; если он бросает, файлы остаются
     * нетронутыми. Затем каждый регион переписывается атомарно: таблица заголовка обнуляет
     * нужные ячейки, а тела пропускаются — регион остаётся читаемым, просто без этих чанков.
     */
    fun deleteChunks(
        worldDir: Path,
        dimension: String,
        chunksToDelete: Set<String>,
        backup: () -> Unit,
    ): Int {
        if (chunksToDelete.isEmpty()) return 0
        val dir = regionDirectory(worldDir, dimension)
            ?: throw lumenError(ErrorCode.NOT_FOUND, "Измерение «$dimension» не найдено в мире.")
        // Бэкап обязан пройти до первой записи: иначе удаление необратимо.
        runCatching { backup() }.getOrElse { cause ->
            throw lumenError(
                ErrorCode.UNEXPECTED,
                "Резервная копия не удалась — чанки не тронуты.",
                RecoveryAction.Retry,
                cause,
            )
        }

        var removed = 0
        Files2.listDir(dir)
            .filter { it.fileName.toString().endsWith(".mca", true) }
            .forEach { region ->
                val removedHere = removeFromRegion(region, chunksToDelete, dimension)
                removed += removedHere
            }
        log.info("Удалено чанков: {} в измерении {}", removed, dimension)
        return removed
    }

    private fun removeFromRegion(region: Path, chunksToDelete: Set<String>, dimension: String): Int {
        val bytes = Files.readAllBytes(region)
        if (bytes.size < HEADER_BYTES) return 0
        val regionName = region.fileName.toString().removeSuffix(".mca")
        val coordinates = regionName.removePrefix("r.").split('.')
        val regionX = coordinates.getOrNull(0)?.toIntOrNull() ?: return 0
        val regionZ = coordinates.getOrNull(1)?.toIntOrNull() ?: 0
        val header = bytes.copyOf(HEADER_BYTES)
        var removed = 0
        for (index in 0 until CHUNKS_PER_REGION) {
            val chunkX = regionX * REGION_SIZE + (index % REGION_SIZE)
            val chunkZ = regionZ * REGION_SIZE + (index / REGION_SIZE)
            if ("$chunkX,$chunkZ" !in chunksToDelete) continue
            // Обнуляем длину и смещение — чанк исчезает из таблицы, тело остаётся мусором.
            for (offset in 0 until 4) header[index * 4 + offset] = 0
            removed++
        }
        if (removed == 0) return 0
        // Собираем новый файл: обновлённый заголовок + тела уцелевших чанков.
        val out = ByteArrayOutputStreamWithSize(bytes.size)
        out.write(header)
        val surviving = ByteArray(bytes.size)
        System.arraycopy(bytes, 0, surviving, 0, bytes.size)
        // Тела не перемещаются: заголовок ссылается на исходные смещения, а удалённые ячейки
        // просто больше не указывают на них. Поэтому файл = новый заголовок + исходный хвост.
        out.write(surviving, HEADER_BYTES, surviving.size - HEADER_BYTES)
        val part = Files2.partFile(region)
        Files.write(part, out.toByteArray())
        Files2.atomicMove(part, region)
        return removed
    }

    /** Прочитать 4 КиБ заголовка и вернуть непустые/все чанки. */
    private fun readRegionHeader(region: Path): List<Chunk> {
        val regionName = region.fileName.toString().removeSuffix(".mca")
        // Регион называется `r.<regionX>.<regionZ>.mca`: префикс `r.` обязателен, координаты —
        // первые два числа после него.
        val coordinates = regionName.removePrefix("r.").split('.')
        val regionX = coordinates.getOrNull(0)?.toIntOrNull()
        val regionZ = coordinates.getOrNull(1)?.toIntOrNull() ?: 0
        if (regionX == null) return emptyList()
        val header = runCatching {
            Files.newInputStream(region).use { input ->
                val buffer = ByteArray(HEADER_BYTES * 2)
                var read = 0
                while (read < HEADER_BYTES * 2) {
                    val n = input.read(buffer, read, HEADER_BYTES * 2 - read)
                    if (n < 0) break
                    read += n
                }
                buffer
            }
        }.getOrNull()?.takeIf { it.size >= HEADER_BYTES } ?: return emptyList()

        val chunks = runCatching {
            val buffer = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
            buildList {
                for (index in 0 until CHUNKS_PER_REGION) {
                    val location = buffer.getInt(index * 4)
                    val sectorOffset = (location ushr 8) and 0xFFFFFF
                    if (sectorOffset == 0) continue
                    val chunkX = regionX * REGION_SIZE + (index % REGION_SIZE)
                    val chunkZ = regionZ * REGION_SIZE + (index / REGION_SIZE)
                    val timestamp = buffer.getInt(HEADER_BYTES + index * 4).toLong() and 0xFFFFFFFFL
                    add(
                        Chunk(
                            region = regionName,
                            x = chunkX,
                            z = chunkZ,
                            hasData = true,
                            lastModified = timestamp * 1000L,
                        ),
                    )
                }
            }
        }.onFailure { log.debug("Регион {} не прочитан: {}", region.fileName, it.message) }
            .getOrNull().orEmpty()
        return chunks
    }

    /** 4 КиБ: 1024 записи по 4 байта смещения + 1024 по 4 байта времени. */
    private const val HEADER_BYTES = 4096

    /** Регион Anvil — 32×32 чанка. */
    private const val REGION_SIZE = 32
    private const val CHUNKS_PER_REGION = REGION_SIZE * REGION_SIZE

    /** Простое расширяемое хранилище без лишних копий на каждую запись. */
    private class ByteArrayOutputStreamWithSize(initial: Int) {
        private val buffer = java.io.ByteArrayOutputStream(maxOf(initial, 4096))
        fun write(bytes: ByteArray) = buffer.write(bytes)
        fun write(bytes: ByteArray, offset: Int, length: Int) = buffer.write(bytes, offset, length)
        fun toByteArray(): ByteArray = buffer.toByteArray()
    }
}