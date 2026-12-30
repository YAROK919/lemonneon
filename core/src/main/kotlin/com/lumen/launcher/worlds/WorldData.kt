package com.lumen.launcher.worlds

import com.lumen.launcher.util.Log
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * Данные мира: сид, время игры, достижения, размер.
 *
 * `level.dat` и файлы достижений читаются, но никогда не исполняются и не пишутся обратно:
 * это данные пользователя, и лаунчер их только показывает. Сид лежит в NBT-сжатом gzip, поэтому
 * здесь минимальный распознающий парсер NBT: только те типы, которые встречаются в `level.dat`,
 * и только те теги, что нужны. Полноценная библиотека NBT не требуется и не тянется.
 *
 * Всё чтение ограничено: максимум [MAX_DECOMPRESSED] байт и [MAX_ENTRIES] тегов, чтобы
 * повреждённый файл не съел память.
 */
object WorldData {

    private val log = Log.get("WorldData")

    private const val MAX_DECOMPRESSED = 8L * 1024 * 1024
    private const val MAX_ENTRIES = 20_000

    /** Что показывается в карточке мира. */
    data class Info(
        val worldName: String,
        val seed: Long?,
        val gameTimeTicks: Long?,
        val dayTimeTicks: Long?,
        val gameType: String?,
        val difficulty: String?,
        val difficultyLocked: Boolean?,
        val advancements: List<String>,
        val sizeBytes: Long,
        val hasPlayerData: Boolean,
    )

    /** Прочитать карточку мира: `level.dat` плюс достижения плюс размер. */
    fun read(worldDir: Path): Info {
        val level = readLevel(worldDir)
        val advancements = listAdvancements(worldDir)
        return Info(
            worldName = worldDir.fileName.toString(),
            seed = level?.first,
            gameTimeTicks = level?.second?.get("Time"),
            dayTimeTicks = level?.second?.get("DayTime"),
            gameType = gameTypeName(level?.second?.get("GameType")),
            difficulty = difficultyName(level?.second?.get("Difficulty")),
            difficultyLocked = level?.second?.get("DifficultyLocked")?.let { it != 0L },
            advancements = advancements,
            sizeBytes = com.lumen.launcher.util.Files2.dirSize(worldDir),
            hasPlayerData = Files.isDirectory(worldDir.resolve("playerdata")),
        )
    }

    /** Сид и корневой набор тегов `level.dat`. */
    private fun readLevel(worldDir: Path): Pair<Long, Map<String, Long>>? {
        val file = worldDir.resolve("level.dat")
        if (!Files.isRegularFile(file)) {
            // Новые версии кладут мир в `level.dat` всё так же, но у Bedrock-режимов встречается
            // `level.dat_old`; его тоже пробуем, чтобы не показывать пустую карточку.
            val legacy = worldDir.resolve("level.dat_old")
            if (!Files.isRegularFile(legacy)) return null
            return readLevelFile(legacy)
        }
        return readLevelFile(file)
    }

    private fun readLevelFile(file: Path): Pair<Long, Map<String, Long>>? = runCatching {
        val bytes = decompressBounded(Files.readAllBytes(file)) ?: return@runCatching null
        val root = NbtReader(bytes).readRoot()
        val data = root.second["Data"] as? Map<*, *> ?: return@runCatching null
        val seed = (data["WorldGenSettings"] as? Map<*, *>)?.get("seed")
            ?: data["RandomSeed"]
        // Сид хранится как long; в NBT .dat это TAG_Long. Возвращаем null, если не число.
        val seedLong = when (seed) {
            is Long -> seed
            is Int -> seed.toLong()
            else -> null
        }
        // Оставляем только число числовых тегированных значений: остальное в карточке не нужно,
        // а держать в памяти весь уровень незачем.
        val numeric = buildMap {
            fun collect(prefix: String, map: Map<*, *>) {
                map.forEach { (key, value) ->
                    val name = if (prefix.isEmpty()) key.toString() else "$prefix.${key}"
                    when (value) {
                        is Long -> put(name, value)
                        is Int -> put(name, value.toLong())
                        is Map<*, *> -> if (depth(name) < 3) collect(name, value)
                    }
                }
            }
            collect("", data)
        }
        seedLong?.let { seed -> seed to numeric }
    }.onFailure { log.debug("level.dat {} не прочитан: {}", file, it.message) }.getOrNull()

    private fun depth(name: String): Int = name.count { it == '.' }

    private fun listAdvancements(worldDir: Path): List<String> {
        val dir = worldDir.resolve("advancements")
        if (!Files.isDirectory(dir)) return emptyList()
        return runCatching {
            Files.newDirectoryStream(dir).use { stream ->
                stream.asSequence()
                    .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".json") }
                    .map { it.fileName.toString().removeSuffix(".json") }
                    .sorted()
                    .toList()
            }
        }.getOrDefault(emptyList())
    }

    private fun gameTypeName(code: Long?): String? = when (code) {
        0L -> "Выживание"
        1L -> "Хардкор"
        2L -> "Приключение"
        3L -> "Наблюдатель"
        else -> null
    }

    private fun difficultyName(code: Long?): String? = when (code) {
        0L -> "Мирная"
        1L -> "Лёгкая"
        2L -> "Нормальная"
        3L -> "Сложная"
        else -> null
    }

    private fun decompressBounded(bytes: ByteArray): ByteArray? {
        // Некоторые сборки хранят level.dat несжатым, поэтому сначала пробуем NBT напрямую,
        // и только потом — распаковку. Ошибку распаковки это делает не смертельной.
        val direct = bytes.takeIf { it.isNotEmpty() && it[0] == 0x0A.toByte() }
        if (direct != null) return direct
        val out = ByteArrayOutputStream()
        val inflater = try {
            if (bytes.size >= 2 && bytes[0] == 0x1F.toByte() && (bytes[1].toInt() and 0xFF) == 0x8B) {
                GZIPInputStream(ByteArrayInputStream(bytes))
            } else {
                InflaterInputStream(ByteArrayInputStream(bytes), Inflater(false))
            }
        } catch (_: Exception) {
            return null
        }
        inflater.use { input ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_DECOMPRESSED) return null
                out.write(buffer, 0, read)
            }
        }
        return out.toByteArray()
    }

    /**
     * Минимальный читатель NBT: корень `TAG_Compound`, внутри числовые теги и словари.
     *
     * Достаточно `level.dat`; незнакомые типы пропускаются с переходом на следующий тег, поэтому
     * неизвестные форматы не роняют чтение — они просто игнорируются.
     */
    private class NbtReader(private val bytes: ByteArray) {
        private var cursor = 0

        fun readRoot(): Pair<String, Map<String, Any>> {
            DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                val type = readByte(input)
                if (type != 10) error("Корень level.dat не TAG_Compound")
                val name = readString(input)
                val compound = readCompound(input, 0)
                return name to compound
            }
        }

        private fun readCompound(input: DataInputStream, depth: Int): Map<String, Any> {
            val map = LinkedHashMap<String, Any>()
            var entries = 0
            while (true) {
                if (entries++ > MAX_ENTRIES) break
                val type = readByte(input)
                if (type == 0) return map
                val name = readString(input)
                map[name] = readValue(input, type, depth + 1)
            }
            return map
        }

        private fun readValue(input: DataInputStream, type: Int, depth: Int): Any = when (type) {
            1 -> input.readByte().toLong()
            2 -> input.readShort().toLong()
            3 -> input.readInt().toLong()
            4 -> input.readLong()
            5 -> input.readFloat().toLong()
            6 -> input.readDouble().toLong()
            7, 8, 11, 12 -> {
                // Строка и массивы: длину читаем и пропускаем.
                val length = readInt(input)
                if (length <= 0) 0L
                else {
                    val size = when (type) {
                        7 -> 1
                        8 -> 1
                        11 -> 4
                        else -> 8
                    }
                    skip(input, length * size)
                    0L
                }
            }

            10 -> readCompound(input, depth)
            9 -> {
                val itemType = readByte(input)
                val length = readInt(input)
                repeat(length) { readValue(input, itemType, depth) }
                0L
            }

            else -> 0L
        }

        private fun readByte(input: DataInputStream): Int = input.readUnsignedByte()

        private fun readInt(input: DataInputStream): Int = input.readInt()

        private fun readString(input: DataInputStream): String {
            val length = input.readUnsignedShort()
            if (length == 0) return ""
            val bytes = ByteArray(length)
            input.readFully(bytes)
            return String(bytes, java.nio.charset.StandardCharsets.UTF_8)
        }

        private fun readLong(input: DataInputStream): Long = input.readLong()

        private fun skip(input: DataInputStream, count: Int) {
            var remaining = count.toLong()
            while (remaining > 0) {
                val skipped = input.skip(remaining)
                if (skipped <= 0) return
                remaining -= skipped
            }
        }
    }
}