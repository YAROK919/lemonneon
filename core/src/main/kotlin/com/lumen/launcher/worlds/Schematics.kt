package com.lumen.launcher.worlds

import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream

/**
 * Схематики мира: `.litematic`, `.schem`, `.schematic`, `.nbt` со списком блоков.
 *
 * Схематика — это NBT-архив с палитрой блоков и их количеством. Полная поддержка каждого
 * формата не нужна; нужно показать размеры, количество блоков и самые частые. Парсер ограничен:
 * только типы, которые встречаются в схематике, и только первые [MAX_BLOCKS] блоков палитры.
 */
object Schematics {

    private val log = Log.get("Schematics")

    private val SCHEMA_EXTENSIONS = listOf(".litematic", ".schem", ".schematic", ".nbt")

    private const val MAX_DECOMPRESSED = 16L * 1024 * 1024
    private const val MAX_BLOCKS = 512

    /** Одна схематика на диске и её сводка. */
    data class Entry(
        val file: Path,
        val name: String,
        val format: String,
        val sizeBytes: Long,
        val dimensions: Triple<Int, Int, Int>?,
        val blocks: List<Pair<String, Long>>,
    ) {
        val totalBlocks: Long get() = blocks.sumOf { it.second }
    }

    /** Все схематики в `schematics/` сборки, крупнейшие первыми. */
    fun list(gameDir: Path): List<Entry> {
        val roots = listOf(
            gameDir.resolve("schematics"),
            gameDir.resolve("config").resolve("schematics"),
        )
        return roots.flatMap { root ->
            if (!Files.isDirectory(root)) return@flatMap emptyList()
            Files2.listDir(root)
                .filter { Files2.isFile(it) && SCHEMA_EXTENSIONS.any { ext -> it.fileName.toString().endsWith(ext, true) } }
                .map { read(it) }
        }.sortedByDescending { it.sizeBytes }
    }

    /** Прочитать одну схематику; повреждённая даёт запись без размеров, но не исключение. */
    fun read(file: Path): Entry {
        val name = file.fileName.toString()
        val format = SCHEMA_EXTENSIONS.firstOrNull { name.endsWith(it, true) }?.removePrefix(".") ?: "nbt"
        val size = runCatching { Files.size(file) }.getOrDefault(0L)
        val parsed = runCatching { parse(file) }
            .onFailure { log.debug("Схематика {} не прочитана: {}", name, it.message) }
            .getOrNull()
        return Entry(
            file = file,
            name = name,
            format = format,
            sizeBytes = size,
            dimensions = parsed?.first,
            blocks = parsed?.second.orEmpty(),
        )
    }

    private fun parse(file: Path): Pair<Triple<Int, Int, Int>?, List<Pair<String, Long>>>? {
        val bytes = readMaybeGzip(Files.readAllBytes(file)) ?: return null
        val root = Nbt(bytes).readRoot() ?: return null
        val palette = findPalette(root)
        val dimensions = findDimensions(root)
        return dimensions to palette
    }

    /**
     * Размеры лежат в разных местах у трёх форматов: `Width/Height/Length` у Sponge `.schem`,
     * `xSize/ySize/zSize` у MCEdit `.schematic`, `Metadata.EnclosingSize` у Litematica.
     */
    private fun findDimensions(root: Map<String, Any>): Triple<Int, Int, Int>? {
        val candidates = listOf(root, root["Schematic"] as? Map<*, *>, root["Metadata"] as? Map<*, *>)
        for (map in candidates) {
            map ?: continue
            val width = map["Width"] ?: map["xSize"] ?: (map["EnclosingSize"] as? Map<*, *>)?.get("x")
            val height = map["Height"] ?: map["ySize"] ?: (map["EnclosingSize"] as? Map<*, *>)?.get("y")
            val length = map["Length"] ?: map["zSize"] ?: (map["EnclosingSize"] as? Map<*, *>)?.get("z")
            if (width is Long && height is Long && length is Long) {
                return Triple(width.toInt(), height.toInt(), length.toInt())
            }
        }
        return null
    }

    /** Палитра блоков и их количество. `Blocks`/`Palette` у Sponge, `Palette` у Litematica. */
    private fun findPalette(root: Map<String, Any>): List<Pair<String, Long>> {
        val paletteSource = (root["Blocks"] as? Map<*, *>)?.get("Palette")
            ?: root["Palette"]
            ?: (root["Schematic"] as? Map<*, *>)?.get("Palette")
            ?: return emptyList()
        if (paletteSource !is List<*>) return emptyList()
        val blocks = ArrayList<Pair<String, Long>>()
        paletteSource.take(MAX_BLOCKS).forEach { item ->
            when (item) {
                is String -> blocks += item to 0L
                is Map<*, *> -> {
                    val name = item["Name"]?.toString() ?: item["name"]?.toString() ?: return@forEach
                    val count = (item["Count"] as? Long) ?: (item["count"] as? Long) ?: 0L
                    blocks += name to count
                }
            }
        }
        return blocks.sortedByDescending { it.second }
    }

    private fun readMaybeGzip(bytes: ByteArray): ByteArray? {
        if (bytes.isEmpty()) return null
        if (bytes[0].toInt() and 0xFF == 0x1F && bytes.size > 1 && bytes[1].toInt() and 0xFF == 0x8B) {
            return runCatching {
                GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_DECOMPRESSED) return@use out.toByteArray()
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
            }.getOrNull()
        }
        return bytes
    }

    /**
     * Минимальный NBT: словари, списки и строки; числовые значения возвращаются как `Long`.
     *
     * Списки сохраняются как `List<Any>`; словари — как `Map<String, Any>`. Этого достаточно
     * для палитры и размеров схематики.
     */
    private class Nbt(bytes: ByteArray) {
        private val input = DataInputStream(ByteArrayInputStream(bytes))

        fun readRoot(): Map<String, Any>? = runCatching {
            val type = input.readUnsignedByte()
            if (type != 10) return null
            input.readUTF()
            readCompound()
        }.getOrNull()

        private fun readCompound(): Map<String, Any> {
            val map = LinkedHashMap<String, Any>()
            var guard = 0
            while (true) {
                if (guard++ > 200_000) return map
                val type = input.readUnsignedByte()
                if (type == 0) return map
                val name = input.readUTF()
                map[name] = readValue(type)
            }
        }

        private fun readValue(type: Int): Any = when (type) {
            1 -> input.readByte().toLong()
            2 -> input.readShort().toLong()
            3 -> input.readInt().toLong()
            4 -> input.readLong()
            5 -> input.readFloat().toLong()
            6 -> input.readDouble().toLong()
            7 -> {
                val length = input.readInt()
                ByteArray(length.coerceIn(0, 1 shl 24)).also { input.readFully(it) }
            }

            8 -> input.readUTF()
            9 -> {
                val itemType = input.readUnsignedByte()
                val length = input.readInt().coerceIn(0, 100_000)
                List(length) { readValue(itemType) }
            }

            10 -> readCompound()
            11 -> {
                val length = input.readInt().coerceIn(0, 1 shl 22)
                IntArray(length).also { array -> repeat(length) { array[it] = input.readInt() } }
            }

            12 -> {
                val length = input.readInt().coerceIn(0, 1 shl 21)
                LongArray(length).also { array -> repeat(length) { array[it] = input.readLong() } }
            }

            else -> 0L
        }
    }
}