package com.lumen.launcher.instances

import com.lumen.launcher.mods.LoaderKind
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Форматы обмена сборками: Modrinth `.mrpack`, архив CurseForge (`manifest.json` + `overrides`)
 * и собственный ZIP Lumen.
 *
 * Цель — прочитать чужой архив *как спецификацию* и собрать из него [ImportedInstance], не
 * трогая ни аккаунты, ни токены: импорт описывает только версию, лоадер и список файлов.
 * JSON парсится через kotlinx.serialization; никаких регулярных выражений по разметке.
 */

/** Что удалось понять об архиве до скачивания файлов. */
data class ImportedInstance(
    val name: String,
    val gameVersion: String,
    val loader: LoaderKind?,
    val loaderVersion: String?,
    val files: List<ImportedFile>,
    /** Каталог, откуда берутся overrides (`overrides/` у mrpack, `overrides/` у CurseForge). */
    val overridePrefix: String,
    val format: InstanceFormat,
)

/** Один файл сборки: адрес загрузки и куда его положить внутри инстанса. */
data class ImportedFile(
    val path: String,
    val url: String,
    val sha1: String? = null,
    val size: Long? = null,
    val required: Boolean = true,
)

enum class InstanceFormat(val extension: String) {
    MODRINTH_MRPACK(".mrpack"),
    CURSEFORGE_ZIP(".zip"),
    LUMEN_ZIP(".zip"),
    ;

    companion object {
        fun fromFileName(fileName: String): InstanceFormat? = when {
            fileName.lowercase().endsWith(".mrpack") -> MODRINTH_MRPACK
            else -> null
        }
    }
}

// -- Modrinth .mrpack -------------------------------------------------------

/** `modrinth.index.json` внутри `.mrpack`. */
@Serializable
internal data class MrpackIndex(
    val name: String = "",
    val versionId: String = "",
    val dependencies: Map<String, String> = emptyMap(),
    val files: List<MrpackFile> = emptyList(),
)

@Serializable
internal data class MrpackFile(
    val path: String = "",
    val hashes: Map<String, String> = emptyMap(),
    @SerialName("env") val env: Map<String, String> = emptyMap(),
    val downloads: List<String> = emptyList(),
    @SerialName("fileSize") val fileSize: Long = 0,
)

// -- CurseForge manifest.json -----------------------------------------------

/** `manifest.json` в корне архива CurseForge. */
@Serializable
internal data class CurseForgeManifest(
    @SerialName("minecraft") val minecraft: CurseForgeMinecraft = CurseForgeMinecraft(),
    val name: String = "",
    @SerialName("version") val version: String = "",
    val files: List<CurseForgeManifestFile> = emptyList(),
    @SerialName("overrides") val overrides: String = "overrides",
)

@Serializable
internal data class CurseForgeMinecraft(
    val version: String = "",
    @SerialName("modLoaders") val modLoaders: List<CurseForgeLoader> = emptyList(),
)

@Serializable
internal data class CurseForgeLoader(
    val id: String = "",
    val primary: Boolean = false,
)

@Serializable
internal data class CurseForgeManifestFile(
    @SerialName("projectID") val projectId: Int = 0,
    @SerialName("fileID") val fileId: Int = 0,
    val required: Boolean = true,
)