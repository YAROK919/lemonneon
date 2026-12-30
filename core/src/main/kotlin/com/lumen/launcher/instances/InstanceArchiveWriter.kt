package com.lumen.launcher.instances

import com.lumen.launcher.db.Db
import com.lumen.launcher.db.Queries
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.lumenError
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.RecoveryAction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.BufferedOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Экспорт сборки в ZIP.
 *
 * Собственный формат Lumen — это ZIP с `lumen.instance.json` (версия, лоадер, настройки) и
 * каталогами `mods/`, `config/`, `saves/`. `.mrpack` собирается по спецификации Modrinth:
 * `modrinth.index.json` со списком известных каталогу файлов, всё остальное — в `overrides/`.
 *
 * Все записи пишутся через `*.part` и атомарный перенос — тот же инвариант, что у скачивания:
 * прерванный экспорт не оставляет половину файла на месте готового архива.
 */
class InstanceArchiveWriter(private val db: Db? = null) {

    private val log = Log.get("InstanceArchiveWriter")

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    /**
     * Записать инстанс в собственный ZIP.
     *
     * [includeSaves] и [includeConfig] — явный выбор пользователя: миры могут весить гигабайты,
     * и «экспорт сборки» по умолчанию означает конфиги и моды, а не бэкап мира.
     */
    fun exportLumen(
        instance: Instance,
        target: Path,
        includeSaves: Boolean = false,
        includeConfig: Boolean = true,
    ): Path {
        val part = Files2.partFile(target)
        Files2.ensureParent(part)
        Files.deleteIfExists(part)
        ZipOutputStream(BufferedOutputStream(Files.newOutputStream(part))).use { zip ->
            writeManifest(zip, instance)
            addDirectory(zip, instance.gameDir.resolve("mods"), "mods")
            if (includeConfig) addDirectory(zip, instance.gameDir.resolve("config"), "config")
            addDirectory(zip, instance.gameDir.resolve("resourcepacks"), "resourcepacks")
            addDirectory(zip, instance.gameDir.resolve("shaderpacks"), "shaderpacks")
            if (includeSaves) addDirectory(zip, instance.gameDir.resolve("saves"), "saves")
        }
        Files2.atomicMove(part, target)
        return target
    }

    /**
     * Записать инстанс в `.mrpack`.
     *
     * Файлы, у которых в базе есть `project_id` и источник каталога, попадают в
     * `modrinth.index.json` (как спецификация), все остальные — в `overrides/`. Это честное
     * поведение: Modrinth-клиент сам докачает каталоговые моды, а ручные попадут в архив
     * как есть.
     */
    fun exportMrpack(instance: Instance, target: Path): Path {
        val part = Files2.partFile(target)
        Files2.ensureParent(part)
        Files.deleteIfExists(part)
        val rows = db?.let { Queries.loadInstalledContent(it, instance.id) }.orEmpty()
        ZipOutputStream(BufferedOutputStream(Files.newOutputStream(part))).use { zip ->
            val modsDir = instance.gameDir.resolve("mods")
            val catalogued = rows.filter {
                it.contentType == "mod" && it.projectId != null && it.source != null &&
                    !it.source.equals("LOCAL", ignoreCase = true)
            }
            val indexFiles = catalogued.mapNotNull { row ->
                val file = modsDir.resolve(row.fileName)
                if (!Files2.isFile(file)) return@mapNotNull null
                buildJsonObject {
                    put("path", "mods/${row.fileName}")
                    put("fileSize", Files.size(file))
                    put(
                        "hashes",
                        buildJsonObject { put("sha1", Files2.sha1(file)) },
                    )
                    put("downloads", buildJsonArray { })
                }
            }
            val index = buildJsonObject {
                put("formatVersion", 1)
                put("game", "minecraft")
                put("versionId", instance.versionId)
                put("name", instance.name)
                put(
                    "dependencies",
                    buildJsonObject {
                        put("minecraft", instance.versionId.substringBefore('-'))
                        instance.loaderKind?.let { loader ->
                            put(
                                when (loader) {
                                    com.lumen.launcher.mods.LoaderKind.FABRIC -> "fabric-loader"
                                    com.lumen.launcher.mods.LoaderKind.QUILT -> "quilt-loader"
                                    com.lumen.launcher.mods.LoaderKind.NEOFORGE -> "neoforge"
                                    com.lumen.launcher.mods.LoaderKind.FORGE -> "forge"
                                },
                                instance.loaderVersion.orEmpty(),
                            )
                        }
                    },
                )
                put("files", buildJsonArray { indexFiles.forEach { add(it) } })
            }
            zip.putNextEntry(ZipEntry("modrinth.index.json"))
            zip.write(json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), index).toByteArray())
            zip.closeEntry()
            // оставшиеся моды и конфиги — в overrides, чтобы клиент их просто распаковал.
            val cataloguedNames = catalogued.map { it.fileName }.toSet()
            addDirectory(zip, modsDir, "overrides/mods", skip = cataloguedNames)
            addDirectory(zip, instance.gameDir.resolve("config"), "overrides/config")
        }
        Files2.atomicMove(part, target)
        return target
    }

    private fun writeManifest(zip: ZipOutputStream, instance: Instance) {
        val manifest = buildJsonObject {
            put("format", "lumen-instance")
            put("formatVersion", 1)
            put("name", instance.name)
            put("gameVersion", instance.versionId.substringBefore('-'))
            put("versionId", instance.versionId)
            put("loader", instance.loaderKind?.name ?: "")
            put("loaderVersion", instance.loaderVersion ?: "")
            put("memoryMb", instance.memoryMb)
            put("jvmArgs", buildJsonArray { instance.jvmArgs.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
        }
        zip.putNextEntry(ZipEntry("lumen.instance.json"))
        zip.write(json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), manifest).toByteArray())
        zip.closeEntry()
    }

    /** Добавить каталог в архив рекурсивно, сохраняя относительные пути. */
    private fun addDirectory(zip: ZipOutputStream, root: Path, prefix: String, skip: Set<String> = emptySet()) {
        if (!Files2.isDir(root)) return
        Files.walk(root).use { stream ->
            stream.filter { Files2.isFile(it) }.forEach { file ->
                val relative = root.relativize(file).toString().replace('\\', '/')
                if (relative in skip) return@forEach
                val entry = "$prefix/$relative"
                try {
                    zip.putNextEntry(ZipEntry(entry))
                    Files.newInputStream(file).use { it.copyTo(zip) }
                    zip.closeEntry()
                } catch (t: Throwable) {
                    log.warn("Файл {} не попал в архив: {}", entry, t.message)
                }
            }
        }
    }
}