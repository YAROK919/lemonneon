package com.lumen.launcher.content

import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile

/**
 * Result of inspecting a datapack archive without launching the game.
 *
 * [errors] block installation (broken zip, missing/invalid `pack.mcmeta`, zip-slip, missing
 * `data/`). [warnings] are advisory (format mismatch against the selected Minecraft version,
 * 1.20/1.21 `functions` vs `function` layout mismatch, dangling function tag references).
 */
data class DatapackReport(
    val valid: Boolean,
    val packFormat: Int?,
    val supportedFormats: IntRange?,
    val errors: List<String>,
    val warnings: List<String>,
)

/**
 * Datapack inspection, `pack_format` probing from the client JAR, and starter template generator.
 *
 * Instead of hardcoding a version-to-`pack_format` table that goes stale on every Minecraft
 * release, [expectedDataPackFormat] reads `version.json` directly from the instance's client JAR
 * (`pack_version.data` or `pack_version.data_major`).
 */
object DatapackInspector {

    private val log = Log.get("DatapackInspector")

    /** Minecraft 1.21+ renamed plural datapack folders (`functions`, `tags/functions`) to singular. */
    const val SINGULAR_LAYOUT_FORMAT = 48

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * Read the expected datapack `pack_format` from `version.json` inside a Minecraft client JAR.
     *
     * Returns `null` if the JAR does not exist or predates `version.json` / `pack_version.data`.
     */
    fun expectedDataPackFormat(clientJar: Path): Int? = runCatching {
        if (!Files2.isFile(clientJar)) return@runCatching null
        ZipFile(clientJar.toFile()).use { zip ->
            val entry = zip.getEntry("version.json") ?: return@use null
            val bytes = zip.getInputStream(entry).use { it.readNBytes(MAX_JSON_BYTES) }
            val root = json.parseToJsonElement(String(bytes, Charsets.UTF_8)).jsonObject
            val packVersion = root["pack_version"]?.jsonObject ?: return@use null
            packVersion["data"]?.jsonPrimitive?.intOrNull
                ?: packVersion["data_major"]?.jsonPrimitive?.intOrNull
        }
    }.getOrNull()

    /**
     * Validate a datapack `.zip` archive offline.
     *
     * Checks:
     * 1. Zip readability, entry bounds, and zip-slip path safety.
     * 2. `pack.mcmeta` at the archive root: valid JSON, integer `pack.pack_format`, optional
     *    `pack.supported_formats`, and optional match against [expectedFormat].
     * 3. `data/<namespace>/...` structure, `.mcfunction` extensions inside function folders,
     *    and 1.20.x (`functions`) vs 1.21+ (`function`) layout consistency.
     * 4. Function tag JSON files referencing existing `.mcfunction` entries.
     */
    fun inspect(archive: Path, expectedFormat: Int? = null): DatapackReport {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (!Files2.isFile(archive)) {
            return DatapackReport(false, null, null, listOf("Файл датапака не найден."), emptyList())
        }
        val size = runCatching { Files.size(archive) }.getOrDefault(0L)
        if (size <= 0L) {
            return DatapackReport(false, null, null, listOf("Архив датапака пуст."), emptyList())
        }
        if (size > ContentArchive.MAX_ARCHIVE_BYTES) {
            return DatapackReport(false, null, null, listOf("Архив датапака слишком большой."), emptyList())
        }

        var packFormat: Int? = null
        var supportedFormats: IntRange? = null

        val opened = runCatching {
            ZipFile(archive.toFile()).use { zip ->
                val files = LinkedHashMap<String, java.util.zip.ZipEntry>()
                var seen = 0
                for (entry in zip.entries()) {
                    seen++
                    if (seen > ContentArchive.MAX_ENTRIES) {
                        warnings += "В архиве слишком много файлов; проверена только часть."
                        break
                    }
                    val raw = entry.name.replace('\\', '/')
                    if (raw.startsWith("/") || raw.split('/').any { it == ".." }) {
                        errors += "Архив содержит небезопасный путь: ${entry.name}"
                        return@use
                    }
                    if (!entry.isDirectory) {
                        files[raw] = entry
                    }
                }

                if (files.isEmpty()) {
                    errors += "Архив датапака пуст."
                    return@use
                }

                val mcmetaEntry = files.entries.firstOrNull { it.key.equals("pack.mcmeta", ignoreCase = true) }?.value
                if (mcmetaEntry == null) {
                    errors += "В корне архива нет pack.mcmeta — это не датапак."
                    return@use
                }

                val mcmetaText = runCatching {
                    zip.getInputStream(mcmetaEntry).use { String(it.readNBytes(MAX_JSON_BYTES), Charsets.UTF_8) }
                }.getOrNull()
                val mcmetaRoot = mcmetaText?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
                val packObj = mcmetaRoot?.get("pack") as? JsonObject
                if (packObj == null) {
                    errors += "pack.mcmeta повреждён или не содержит объект \"pack\"."
                    return@use
                }

                packFormat = packObj["pack_format"]?.jsonPrimitive?.intOrNull
                if (packFormat == null) {
                    errors += "В pack.mcmeta отсутствует числовое поле pack.pack_format."
                }
                supportedFormats = parseSupportedFormats(packObj["supported_formats"])

                if (expectedFormat != null && packFormat != null) {
                    val compatible = supportedFormats?.let { expectedFormat in it } ?: (packFormat == expectedFormat)
                    if (!compatible) {
                        warnings += "Формат датапака ($packFormat) не совпадает с версией игры ($expectedFormat)."
                    }
                }

                val hasData = files.keys.any { it.startsWith("data/", ignoreCase = true) }
                if (!hasData) {
                    errors += "В архиве нет папки data/ — датапак ничего не добавляет."
                    return@use
                }

                val targetFormat = expectedFormat ?: packFormat
                val functions = HashSet<String>()
                var hasPluralFunctions = false
                var hasSingularFunction = false

                for (path in files.keys) {
                    val segments = path.split('/')
                    if (segments.size < 4 || !segments[0].equals("data", ignoreCase = true)) continue
                    val namespace = segments[1]
                    val kind = segments[2]
                    if (kind == "function" || kind == "functions") {
                        if (kind == "functions") hasPluralFunctions = true else hasSingularFunction = true
                        val rel = segments.drop(3).joinToString("/")
                        if (!rel.endsWith(".mcfunction", ignoreCase = true)) {
                            warnings += "Файл в папке функций без расширения .mcfunction: $path"
                        } else {
                            functions += "$namespace:${rel.removeSuffix(".mcfunction")}"
                        }
                    }
                }

                if (targetFormat != null) {
                    if (targetFormat >= SINGULAR_LAYOUT_FORMAT && hasPluralFunctions && !hasSingularFunction) {
                        warnings += "Для Minecraft 1.21+ (pack_format >= 48) папка должна называться data/<ns>/function, а не functions."
                    } else if (targetFormat < SINGULAR_LAYOUT_FORMAT && hasSingularFunction && !hasPluralFunctions) {
                        warnings += "Для Minecraft 1.20.x и ниже (pack_format < 48) папка должна называться data/<ns>/functions, а не function."
                    }
                }

                // Validate function tag references (e.g. data/minecraft/tags/function/tick.json).
                for ((path, entry) in files) {
                    val segments = path.split('/')
                    if (segments.size < 5) continue
                    if (!segments[0].equals("data", ignoreCase = true)) continue
                    if (segments[2] != "tags") continue
                    if (segments[3] != "function" && segments[3] != "functions") continue
                    if (!path.endsWith(".json", ignoreCase = true)) continue

                    val tagText = runCatching {
                        zip.getInputStream(entry).use { String(it.readNBytes(MAX_JSON_BYTES), Charsets.UTF_8) }
                    }.getOrNull() ?: continue
                    val tagObj = runCatching { json.parseToJsonElement(tagText) as? JsonObject }.getOrNull()
                    if (tagObj == null) {
                        warnings += "Невалидный JSON тега функций: $path"
                        continue
                    }
                    val values = tagObj["values"] as? JsonArray ?: continue
                    for (item in values) {
                        val ref = extractRequiredFunctionRef(item) ?: continue
                        if (ref.startsWith("#")) continue // Tag reference to another tag.
                        val normalized = if (':' in ref) ref else "minecraft:$ref"
                        if (normalized !in functions) {
                            warnings += "Тег $path ссылается на отсутствующую функцию $normalized."
                        }
                    }
                }
            }
        }

        if (opened.isFailure) {
            log.debug("Датапак {} не прочитан: {}", archive.fileName, opened.exceptionOrNull()?.message)
            errors += "Файл датапака не читается как ZIP-архив."
        }

        return DatapackReport(
            valid = errors.isEmpty(),
            packFormat = packFormat,
            supportedFormats = supportedFormats,
            errors = errors,
            warnings = warnings,
        )
    }

    /**
     * Generate a minimal valid starter datapack directory inside [targetDir].
     *
     * Automatically picks `function` + `tags/function` for `packFormat >= 48` (Minecraft 1.21+)
     * and `functions` + `tags/functions` for older formats.
     */
    fun generateStarterTemplate(
        targetDir: Path,
        namespace: String,
        description: String,
        packFormat: Int,
    ): Path {
        val cleanNs = namespace.lowercase().replace(Regex("[^a-z0-9_.-]"), "_").ifBlank { "lumen_pack" }
        val funcDirName = if (packFormat >= SINGULAR_LAYOUT_FORMAT) "function" else "functions"
        val packRoot = Files2.ensureDir(targetDir.resolve(cleanNs))

        val escapedDesc = description.replace("\\", "\\\\").replace("\"", "\\\"")
        writeTextAtomic(
            packRoot.resolve("pack.mcmeta"),
            """
            {
              "pack": {
                "pack_format": $packFormat,
                "description": "$escapedDesc"
              }
            }
            """.trimIndent() + "\n",
        )
        writeTextAtomic(
            packRoot.resolve("data/$cleanNs/$funcDirName/load.mcfunction"),
            "say Datapack $cleanNs loaded\n",
        )
        writeTextAtomic(
            packRoot.resolve("data/minecraft/tags/$funcDirName/load.json"),
            """
            {
              "values": [
                "$cleanNs:load"
              ]
            }
            """.trimIndent() + "\n",
        )
        return packRoot
    }

    private fun writeTextAtomic(target: Path, text: String) {
        val part = Files2.partFile(target)
        Files2.ensureParent(part)
        Files.writeString(part, text, Charsets.UTF_8)
        Files2.atomicMove(part, target)
    }

    private fun parseSupportedFormats(element: JsonElement?): IntRange? = when (element) {
        is JsonPrimitive -> element.intOrNull?.let { it..it }
        is JsonArray -> {
            val min = element.getOrNull(0)?.jsonPrimitive?.intOrNull
            val max = element.getOrNull(1)?.jsonPrimitive?.intOrNull
            if (min != null && max != null && min <= max) min..max else null
        }
        is JsonObject -> {
            val min = element["min_inclusive"]?.jsonPrimitive?.intOrNull
            val max = element["max_inclusive"]?.jsonPrimitive?.intOrNull
            if (min != null && max != null && min <= max) min..max else null
        }
        else -> null
    }

    private fun extractRequiredFunctionRef(element: JsonElement): String? = when (element) {
        is JsonPrimitive -> element.content.takeIf { it.isNotBlank() }
        is JsonObject -> {
            val required = element["required"]?.jsonPrimitive?.booleanOrNull ?: true
            if (!required) null else element["id"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        }
        else -> null
    }

    private const val MAX_JSON_BYTES = 256 * 1024
}
