package com.lumen.launcher.web

import com.lumen.launcher.content.ContentArchive
import com.lumen.launcher.content.ContentType
import com.lumen.launcher.downloader.DownloadRequest
import com.lumen.launcher.downloader.DownloadState
import com.lumen.launcher.downloader.Downloader
import com.lumen.launcher.instances.Instance
import com.lumen.launcher.instances.InstanceArchiveReader
import com.lumen.launcher.mods.CompatibilityChecker
import com.lumen.launcher.util.LumenException
import com.lumen.launcher.mods.ModFileName
import com.lumen.launcher.mods.ModService
import com.lumen.launcher.mods.ModSource
import com.lumen.launcher.mods.ModProjectType
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.UrlSafety
import io.ktor.client.HttpClient
import io.ktor.client.request.head
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Installs Minecraft content from a browser URL or a local file into an active instance.
 *
 * Everything downloaded is untrusted: every file lands in a `.part` sibling first and is moved
 * atomically only after its content has been classified and (when known) its checksum verified.
 * The single [HttpClient] from [com.lumen.launcher.ServiceRegistry] is shared with the catalogues
 * and the downloader, so no second HTTP stack is created.
 */
class WebContentInstaller(
    private val client: HttpClient,
    private val mods: ModService,
    private val downloader: Downloader,
    private val allowLoopbackHttpForTests: Boolean = false,
) {
    private val log = Log.get("WebContentInstaller")

    /** Install a Modrinth/CurseForge project page or a direct file link into [instance]. */
    suspend fun installFromUrl(url: String, instance: Instance): WebInstallResult =
        withContext(Dispatchers.IO) {
            when (val parsed = WebContentUrlParser.parse(url, allowLoopbackHttp = allowLoopbackHttpForTests)) {
                is WebContentUrl.ModrinthProject -> installProject(
                    source = ModSource.MODRINTH,
                    slugOrId = parsed.slugOrId,
                    expectedType = parsed.type,
                    instance = instance,
                )

                is WebContentUrl.CurseForgeProject -> installProject(
                    source = ModSource.CURSEFORGE,
                    slugOrId = parsed.slugOrId,
                    expectedType = parsed.type,
                    instance = instance,
                )

                is WebContentUrl.DirectFile -> installDirectUrl(parsed, instance, redirectDepth = 0)
            }
        }

    /** Install a local `.jar` / `.zip` / `.mrpack` into the correct folder of [instance]. */
    suspend fun installFromLocalFile(path: Path, instance: Instance): WebInstallResult =
        withContext(Dispatchers.IO) { installLocal(path, instance, importedInstanceName = null) }

    // -- project pages -------------------------------------------------------

    private suspend fun installProject(
        source: ModSource,
        slugOrId: String,
        expectedType: ModProjectType,
        instance: Instance,
    ): WebInstallResult {
        val project = mods.project(source, slugOrId)
            ?: throw WebInstallException(
                WebInstallErrorCode.NOT_FOUND,
                "Проект $slugOrId не найден в ${source.name.lowercase()}.",
            )
        // Modrinth's `/modpack/<slug>` page resolves to a `mod` project; every other URL must
        // agree with the catalogue project type, or installing it would land in the wrong folder.
        if (expectedType != ModProjectType.MOD && project.projectType != expectedType) {
            throw WebInstallException(
                WebInstallErrorCode.UNSUPPORTED_FILE,
                "Ссылка ведёт на проект другого типа (${project.projectType.name}).",
            )
        }
        val type = project.projectType
        val gameVersion = instance.gameVersion.ifBlank { instance.versionId.substringBefore('-') }
        val loader = instance.loaderKind.takeIf { type == ModProjectType.MOD }

        // Passing the loader filter only for mods keeps shaders and resource packs discoverable,
        // matching the catalogue search facets.
        val candidates = mods.versions(project, gameVersion, loader)
        val selected = mods.pickVersion(candidates, gameVersion, loader)
            ?: throw WebInstallException(
                WebInstallErrorCode.INCOMPATIBLE_VERSION,
                "Для ${project.title} нет версии под Minecraft $gameVersion" +
                    (loader?.let { " · ${it.displayName}" } ?: "") + ".",
            )
        val compatibility = CompatibilityChecker.check(selected, gameVersion, loader)
        if (!compatibility.compatible) {
            val code = when {
                compatibility.reason.orEmpty().contains("Minecraft", ignoreCase = true) ->
                    WebInstallErrorCode.INCOMPATIBLE_VERSION
                compatibility.reason.orEmpty().contains("поддерживает", ignoreCase = true) ->
                    WebInstallErrorCode.INCOMPATIBLE_LOADER
                else -> WebInstallErrorCode.INCOMPATIBLE_VERSION
            }
            throw WebInstallException(code, compatibility.reason.orEmpty())
        }
        if (selected.downloadUrl.isBlank()) {
            throw WebInstallException(
                WebInstallErrorCode.DISTRIBUTION_FORBIDDEN,
                "Автор запретил скачивание ${project.title} через лаунчеры. " +
                    "Откройте страницу проекта в браузере.",
            )
        }
        if (!UrlSafety.isTrustedContentUrl(selected.downloadUrl, allowLoopbackHttp = allowLoopbackHttpForTests)) {
            throw WebInstallException(
                WebInstallErrorCode.BAD_URL,
                "Адрес скачивания ${project.title} ведёт на недоверенный хост.",
            )
        }

        // The catalogue install path also resolves required dependencies and verifies SHA-1 while
        // writing atomically; delegating keeps one implementation of that contract.
        val installed = mutableListOf<String>()
        try {
            mods.install(selected, instance, worldName = targetWorldName(instance, type)).collect { event ->
                when (event) {
                    is com.lumen.launcher.mods.ModProgress.Installing -> installed += event.fileName
                    is com.lumen.launcher.mods.ModProgress.Failed ->
                        throw WebInstallException(WebInstallErrorCode.NETWORK, event.message)
                    else -> Unit
                }
            }
        } catch (e: LumenException) {
            throw translateLumenError(e)
        }

        val rootName = installed.firstOrNull() ?: selected.fileName.ifBlank { "${project.slug}.jar" }
        val rootPath = instance.gameDir.resolve(targetDirectory(type)).resolve(rootName)
        val kind = kindOf(type)
        return WebInstallResult(
            fileName = rootName,
            kind = kind,
            target = rootPath,
            instanceId = instance.id,
            source = source,
            projectTitle = project.title,
            dependenciesInstalled = installed.drop(1),
        )
    }

    // -- direct links --------------------------------------------------------

    private suspend fun installDirectUrl(
        parsed: WebContentUrl.DirectFile,
        instance: Instance,
        redirectDepth: Int = 0,
    ): WebInstallResult {
        if (redirectDepth > MAX_REDIRECTS) {
            throw WebInstallException(
                WebInstallErrorCode.BAD_URL,
                "Слишком много перенаправлений по ссылке.",
            )
        }
        val url = parsed.url
        if (!UrlSafety.isTrustedContentUrl(url, allowLoopbackHttp = allowLoopbackHttpForTests)) {
            throw WebInstallException(
                WebInstallErrorCode.BAD_URL,
                "Недоверенный или небезопасный адрес загрузки.",
            )
        }
        val head = runCatching { client.head(url) }.getOrNull()
        val finalHeadUrl = head?.call?.request?.url?.toString()
        if (finalHeadUrl != null &&
            !UrlSafety.isTrustedContentUrl(finalHeadUrl, allowLoopbackHttp = allowLoopbackHttpForTests)
        ) {
            throw WebInstallException(
                WebInstallErrorCode.BAD_URL,
                "Перенаправление на недоверенный или внутренний адрес заблокировано.",
            )
        }
        val redirect = head?.headers?.get(HttpHeaders.Location)
        if (redirect != null && !redirect.equals(url, ignoreCase = true)) {
            val resolved = resolveRelative(url, redirect)
            if (!UrlSafety.isTrustedContentUrl(resolved, allowLoopbackHttp = allowLoopbackHttpForTests)) {
                throw WebInstallException(
                    WebInstallErrorCode.BAD_URL,
                    "Перенаправление на недоверенный или внутренний адрес заблокировано.",
                )
            }
            // A redirect to a project page is still a project page.
            runCatching { WebContentUrlParser.parse(resolved, allowLoopbackHttp = allowLoopbackHttpForTests) }
                .getOrNull()?.let { target ->
                    if (target !is WebContentUrl.DirectFile) return installFromUrl(resolved, instance)
                }
            return installDirectUrl(
                WebContentUrl.DirectFile(resolved, WebContentUrlParser.fileNameOf(resolved)),
                instance,
                redirectDepth = redirectDepth + 1,
            )
        }
        if (head != null && head.status.value in 400..599) {
            throw WebInstallException(
                WebInstallErrorCode.NOT_FOUND,
                "Ссылка недоступна (HTTP ${head.status.value}).",
            )
        }

        val fileName = parsed.fileName ?: WebContentUrlParser.fileNameOf(url)
        if (fileName == null || !WebContentUrlParser.hasDirectExtension(fileName)) {
            throw WebInstallException(
                WebInstallErrorCode.UNSUPPORTED_FILE,
                "Прямая ссылка должна указывать на файл .jar, .zip или .mrpack.",
            )
        }
        val contentType = head?.headers?.get(HttpHeaders.ContentType)?.substringBefore(';')?.trim().orEmpty()
        if (contentType.isNotBlank() && isHtmlOrJson(contentType)) {
            throw WebInstallException(
                WebInstallErrorCode.UNSUPPORTED_FILE,
                "Ссылка ведёт на веб-страницу, а не на файл мода или ресурспака.",
            )
        }
        val declaredSize = head?.headers?.get(HttpHeaders.ContentLength)?.toLongOrNull()
        if (declaredSize != null && declaredSize > WebContentClassifier.MAX_FILE_BYTES) {
            throw WebInstallException(
                WebInstallErrorCode.SIZE_LIMIT,
                "Файл слишком большой (${declaredSize / (1024 * 1024)} МБ) — ограничение " +
                    "${WebContentClassifier.MAX_FILE_BYTES / (1024 * 1024)} МБ.",
            )
        }

        val safeName = ModFileName.sanitize(fileName)
        val stagingDir = Files2.ensureDir(instance.gameDir.resolve("download-staging"))
        val staging = Files2.partFile(stagingDir.resolve(safeName))
        try {
            downloadAtomically(DownloadRequest(url = url, target = staging, size = declaredSize, label = safeName))
            return installLocal(staging, instance, importedInstanceName = safeName)
        } finally {
            // The final file was moved out of `staging`; this only cleans up a failed download.
            runCatching { Files.deleteIfExists(staging) }
        }
    }

    private suspend fun downloadAtomically(request: DownloadRequest) {
        var failure: String? = null
        downloader.download(request).collect { state ->
            if (state is DownloadState.Failed) failure = state.error
        }
        if (failure != null) {
            throw WebInstallException(WebInstallErrorCode.NETWORK, failure.orEmpty())
        }
        if (!Files2.isFile(request.target)) {
            throw WebInstallException(WebInstallErrorCode.NETWORK, "Файл не был загружен.")
        }
    }

    // -- local files ---------------------------------------------------------

    private suspend fun installLocal(
        file: Path,
        instance: Instance,
        importedInstanceName: String?,
    ): WebInstallResult {
        val kind = WebContentClassifier.requireClassified(file)
        if (kind == WebContentKind.MRPACK) {
            // An .mrpack describes a whole modpack, not one file in an existing instance.
            // Staging it under the instance lets the caller import it as a new instance.
            val target = instance.gameDir.resolve("modpacks").let { dir ->
                Files2.ensureDir(dir)
                ModFileName.resolveIn(dir, ModFileName.sanitize(file.fileName.toString()))
            }
            copyAtomically(file, target)
            return WebInstallResult(
                fileName = target.fileName.toString(),
                kind = kind,
                target = target,
                instanceId = instance.id,
                importedInstanceName = importedInstanceName
                    ?: runCatching { InstanceArchiveReader.read(target).name }.getOrNull(),
            )
        }

        val type = kind.contentType ?: throw WebInstallException(
            WebInstallErrorCode.UNSUPPORTED_FILE,
            "Неизвестный тип файла.",
        )
        val dir = kind.directoryName ?: throw WebInstallException(
            WebInstallErrorCode.UNSUPPORTED_FILE,
            "Неизвестный тип файла.",
        )
        val target = ModFileName.resolveIn(Files2.ensureDir(instance.gameDir.resolve(dir)), file.fileName.toString())
        val inspectFailure = ContentArchive.inspect(file, type)
        if (inspectFailure != null) {
            throw WebInstallException(WebInstallErrorCode.UNSUPPORTED_FILE, inspectFailure)
        }
        copyAtomically(file, target)
        return WebInstallResult(
            fileName = target.fileName.toString(),
            kind = kind,
            target = target,
            instanceId = instance.id,
        )
    }

    /** `*.part` + atomic move, so an interrupted copy leaves the target untouched. */
    private fun copyAtomically(source: Path, target: Path) {
        Files2.ensureParent(target)
        val part = Files2.partFile(target)
        try {
            Files.copy(source, part, StandardCopyOption.REPLACE_EXISTING)
            Files2.atomicMove(part, target)
        } finally {
            runCatching { Files.deleteIfExists(part) }
        }
    }

    private fun translateLumenError(error: LumenException): WebInstallException {
        val code = when (error.code) {
            ErrorCode.INCOMPATIBLE -> WebInstallErrorCode.INCOMPATIBLE_VERSION
            ErrorCode.NOT_FOUND -> WebInstallErrorCode.DISTRIBUTION_FORBIDDEN
            ErrorCode.AUTH -> WebInstallErrorCode.NETWORK
            ErrorCode.PERMISSION_DENIED -> WebInstallErrorCode.IO
            else -> WebInstallErrorCode.NETWORK
        }
        return WebInstallException(code, error.userMessage, error)
    }

    private fun targetDirectory(type: ModProjectType): String = when (type) {
        ModProjectType.MOD -> ContentArchive.directoryName(ContentType.MOD)
        ModProjectType.SHADER -> ContentArchive.directoryName(ContentType.SHADER)
        ModProjectType.RESOURCEPACK -> ContentArchive.directoryName(ContentType.RESOURCEPACK)
        ModProjectType.DATAPACK -> ContentArchive.directoryName(ContentType.DATAPACK)
    }

    private fun targetWorldName(instance: Instance, type: ModProjectType): String? =
        if (type == ModProjectType.DATAPACK) {
            runCatching {
                Files2.listDir(instance.gameDir.resolve("saves"))
                    .firstOrNull { Files.isDirectory(it) }?.fileName?.toString()
            }.getOrNull()
        } else null

    private fun kindOf(type: ModProjectType): WebContentKind = when (type) {
        ModProjectType.MOD -> WebContentKind.MOD_JAR
        ModProjectType.SHADER -> WebContentKind.SHADER_ZIP
        ModProjectType.RESOURCEPACK -> WebContentKind.RESOURCEPACK_ZIP
        ModProjectType.DATAPACK -> WebContentKind.DATAPACK_ZIP
    }

    private fun isHtmlOrJson(contentType: String): Boolean =
        contentType.contains("text/html") || contentType.contains("application/json") ||
            contentType.contains("text/plain")

    private fun resolveRelative(base: String, location: String): String = runCatching {
        URI(base).resolve(location).toString()
    }.getOrDefault(location)

    private companion object {
        const val MAX_REDIRECTS = 5
    }
}
