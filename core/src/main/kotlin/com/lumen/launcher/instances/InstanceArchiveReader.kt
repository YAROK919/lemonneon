package com.lumen.launcher.instances

import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.SafePaths
import com.lumen.launcher.util.UrlSafety
import com.lumen.launcher.util.lumenError
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile

/**
 * Читатель архивов инстансов.
 *
 * ZIP-файл открывается как ZIP: никакого выполнения, никакого разархивирования в память
 * целиком. Для каждого поддерживаемого формата по-своему: `.mrpack` несёт `modrinth.index.json`
 * со списком файлов и адресов, CurseForge несёт `manifest.json` без адресов (их собирает
 * вызывающий код через каталог) плюс папку `overrides/`, собственный формат — свой манифест.
 *
 * Записи архива не проверяются на traversal при чтении: читаются только три манифеста в корне,
 * а все пути из манифеста санируются перед использованием (см. [InstanceImportService]).
 */
object InstanceArchiveReader {

    private val log = Log.get("InstanceArchiveReader")

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    /** Прочитать архив и понять, что в нём. Формат определяется по содержимому, не по расширению. */
    fun read(archive: Path, allowLoopbackHttpForTests: Boolean = false): ImportedInstance {
        if (!Files.isRegularFile(archive)) {
            throw lumenError(
                ErrorCode.NOT_FOUND,
                "Файл сборки не найден: ${archive.fileName}",
                RecoveryAction.Retry,
            )
        }
        ZipFile(archive.toFile()).use { zip ->
            val names = zip.entries().asSequence()
                .filter { !it.isDirectory }
                .map { it.name.replace('\\', '/').removePrefix("/") }
                .toList()

            val mrpackName = names.firstOrNull { it.equals("modrinth.index.json", true) }
            if (mrpackName != null) return readMrpack(zip, mrpackName, allowLoopbackHttpForTests)

            val manifestName = names.firstOrNull { it.equals("manifest.json", true) }
            if (manifestName != null) return readCurseForge(zip, names, manifestName)

            throw lumenError(
                ErrorCode.INCOMPATIBLE,
                "В архиве не найдено ни modrinth.index.json, ни manifest.json — " +
                    "это не сборка Modrinth и не сборка CurseForge.",
                RecoveryAction.Retry,
            )
        }
    }

    private fun readMrpack(zip: ZipFile, entryName: String, allowLoopbackHttpForTests: Boolean): ImportedInstance {
        val index = decode(zip, entryName, MrpackIndex.serializer())
        val loaderToken = index.dependencies.keys.firstOrNull { key ->
            key.equals("fabric-loader", true) ||
                key.equals("quilt-loader", true) ||
                key.equals("neoforge", true) ||
                key.equals("neo-forge", true) ||
                key.equals("forge", true)
        }
        val loader = when (loaderToken?.lowercase()) {
            "fabric-loader" -> LoaderKind.FABRIC
            "quilt-loader" -> LoaderKind.QUILT
            "neoforge", "neo-forge" -> LoaderKind.NEOFORGE
            "forge" -> LoaderKind.FORGE
            else -> null
        }
        val gameVersion = index.dependencies["minecraft"].orEmpty()
        if (gameVersion.isBlank()) {
            throw lumenError(
                ErrorCode.INCOMPATIBLE,
                "В манифесте сборки не указана версия Minecraft — файл повреждён.",
                RecoveryAction.Retry,
            )
        }
        val files = index.files.mapNotNull { file ->
            // Reject Zip Slip, absolute paths, and Windows reserved device names inside .mrpack manifests.
            try {
                SafePaths.validateRelativePath(file.path, allowTrailingSlash = false)
            } catch (_: SecurityException) {
                throw lumenError(
                    ErrorCode.INCOMPATIBLE,
                    "Архив сборки содержит небезопасный путь файла: ${file.path}",
                    RecoveryAction.Retry,
                )
            }
            val nonBlankUrls = file.downloads.filter { it.isNotBlank() }
            if (nonBlankUrls.isEmpty()) return@mapNotNull null
            val trustedUrl = nonBlankUrls.firstOrNull {
                UrlSafety.isTrustedContentUrl(it, allowLoopbackHttp = allowLoopbackHttpForTests)
            }
                ?: throw lumenError(
                    ErrorCode.INCOMPATIBLE,
                    "Архив сборки содержит недоверенный или небезопасный адрес загрузки для ${file.path}.",
                    RecoveryAction.Retry,
                )
            ImportedFile(
                path = file.path.replace('\\', '/'),
                url = trustedUrl,
                sha1 = file.hashes["sha1"],
                size = file.fileSize.takeIf { it > 0 },
            )
        }
        return ImportedInstance(
            name = index.name.ifBlank { "Импортированная сборка" },
            gameVersion = gameVersion,
            loader = loader,
            loaderVersion = index.dependencies[loaderToken.orEmpty()]?.takeIf { it.isNotBlank() },
            files = files,
            overridePrefix = "overrides",
            format = InstanceFormat.MODRINTH_MRPACK,
        )
    }

    private fun readCurseForge(
        zip: ZipFile,
        names: List<String>,
        entryName: String,
    ): ImportedInstance {
        val manifest = decode(zip, entryName, CurseForgeManifest.serializer())
        val loaderId = manifest.minecraft.modLoaders.firstOrNull { it.primary }?.id
            ?: manifest.minecraft.modLoaders.firstOrNull()?.id.orEmpty()
        val (loader, loaderVersion) = curseForgeLoader(loaderId)
        val gameVersion = manifest.minecraft.version
        if (gameVersion.isBlank()) {
            throw lumenError(
                ErrorCode.INCOMPATIBLE,
                "В manifest.json не указана версия Minecraft — файл повреждён.",
                RecoveryAction.Retry,
            )
        }
        // Адресов в manifest.json нет: CurseForge отдаёт только идентификаторы. Загрузка файлов
        // идёт через каталог (projectID + fileID), поэтому здесь файлы помечены как требующие
        // разрешения — пустой `url` сигнализирует вызывающему коду об этом.
        val files = manifest.files.map { entry ->
            ImportedFile(
                path = "",
                url = "",
                size = null,
                required = entry.required,
            )
        }
        val rawOverride = manifest.overrides.trim()
        val overridePrefix = if (rawOverride.isBlank()) {
            "overrides"
        } else {
            val cleaned = rawOverride.replace('\\', '/').trimEnd('/')
            try {
                SafePaths.validateRelativePath(cleaned, allowTrailingSlash = true).joinToString("/")
            } catch (_: SecurityException) {
                throw lumenError(
                    ErrorCode.INCOMPATIBLE,
                    "Манифест сборки содержит небезопасный путь overrides: $rawOverride",
                    RecoveryAction.Retry,
                )
            }
        }
        return ImportedInstance(
            name = manifest.name.ifBlank { "Импортированная сборка" },
            gameVersion = gameVersion,
            loader = loader,
            loaderVersion = loaderVersion,
            files = files,
            overridePrefix = overridePrefix,
            format = InstanceFormat.CURSEFORGE_ZIP,
        )
    }

    /** `forge-47.3.0` / `fabric-0.16.5` / `neoforge-21.0.10` → загрузчик и версия. */
    internal fun curseForgeLoader(rawId: String): Pair<LoaderKind?, String?> {
        val id = rawId.trim()
        if (id.isEmpty()) return null to null
        val parts = id.split('-', limit = 2)
        if (parts.size < 2) return null to id
        val loader = when (parts[0].lowercase()) {
            "forge" -> LoaderKind.FORGE
            "fabric" -> LoaderKind.FABRIC
            "neoforge" -> LoaderKind.NEOFORGE
            "quilt" -> LoaderKind.QUILT
            else -> null
        }
        return loader to parts[1]
    }

    private const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024

    private fun <T> decode(zip: ZipFile, entryName: String, serializer: kotlinx.serialization.KSerializer<T>): T {
        val entry = zip.getEntry(entryName)
            ?: throw lumenError(
                ErrorCode.INCOMPATIBLE,
                "Манифест $entryName не найден в архиве.",
                RecoveryAction.Retry,
            )
        val text = zip.getInputStream(entry).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > MAX_MANIFEST_BYTES) {
                    throw lumenError(
                        ErrorCode.CORRUPT_MANIFEST,
                        "Манифест $entryName превышает допустимый размер.",
                        RecoveryAction.Retry,
                    )
                }
                out.write(buf, 0, read)
            }
            out.toString(Charsets.UTF_8)
        }
        return runCatching { json.decodeFromString(serializer, text) }
            .onFailure { log.warn("Манифест {} не распознан: {}", entryName, it.message) }
            .getOrNull()
            ?: throw lumenError(
                ErrorCode.CORRUPT_MANIFEST,
                "Манифест $entryName не читается — архив повреждён.",
                RecoveryAction.Retry,
            )
    }
}