package com.lumen.launcher.loaders

import com.lumen.launcher.downloader.DownloadRequest
import com.lumen.launcher.downloader.DownloadState
import com.lumen.launcher.downloader.Downloader
import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.LumenException
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.SafePaths
import com.lumen.launcher.util.Sanitizers
import com.lumen.launcher.util.UrlSafety
import com.lumen.launcher.util.lumenError
import com.lumen.launcher.versions.MinecraftVersion
import com.lumen.launcher.versions.VersionJsonWriter
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.nio.file.Files
import java.nio.file.Path

/**
 * A loader version JSON written to disk, plus the local state the launch path needs.
 */
data class InstalledLoader(
    val version: MinecraftVersion,
    val librariesRoot: Path,
    val clientJar: Path,
    val extraGameArgs: List<String> = emptyList(),
    val extraJvmArgs: List<String> = emptyList(),
)

/**
 * Installs a mod loader for one game version.
 *
 * Two shapes of installer exist in the wild and both are supported:
 *
 *  - **Fabric / Quilt** publish a complete `inheritsFrom` profile plus a set of libraries
 *    the launcher downloads directly. Nothing is ever executed.
 *  - **Forge / NeoForge** ship a bootstrap `installer.jar` whose *processor* must run once
 *    to produce the same profile and the version JSONs. That is exactly the "downloaded
 *    code" the security rules permit, and it runs in a [ProcessorRunner] sandboxed child
 *    JVM with a restricted temp dir — never inside the launcher.
 */
class LoaderInstaller(
    private val client: HttpClient,
    private val downloader: Downloader,
    private val javaExecutable: suspend () -> Path,
    private val processorSandbox: Path = AppPaths.cache.resolve("processors"),
) {

    companion object {
        const val USER_AGENT = "LumenLauncher/1.0"
    }

    private val json = com.lumen.launcher.loaders.LoaderWire.json

    /** True for the two families whose installer must be executed rather than downloaded. */
    private fun needsProcessor(kind: LoaderKind): Boolean =
        kind == LoaderKind.FORGE || kind == LoaderKind.NEOFORGE

    /**
     * Install [build], returning its profile. Emits [LoaderInstallProgress] so the UI can
     * show a determinate bar per stage; the flow throws a typed [LumenException] on failure.
     */
    fun install(build: LoaderVersion, loaderJarHint: Path? = null): Flow<LoaderInstallProgress> = flow {
        emit(LoaderInstallProgress(LoaderStage.RESOLVING))

        val version = when {
            needsProcessor(build.kind) -> installWithProcessor(build, loaderJarHint)
            else -> installProfileOnly(build)
        }

        emit(LoaderInstallProgress(LoaderStage.WRITING_VERSION, 0, 1))
        writeVersionJson(version)
        emit(LoaderInstallProgress(LoaderStage.DONE, 1, 1))
    }.flowOn(Dispatchers.IO)

    // -----------------------------------------------------------------------
    // Fabric / Quilt: download the profile, never execute anything
    // -----------------------------------------------------------------------

    private suspend fun installProfileOnly(build: LoaderVersion): MinecraftVersion {
        val url = when (build.kind) {
            LoaderKind.FABRIC -> FabricMetadataProvider(client).profileJsonUrl(build)
            LoaderKind.QUILT -> QuiltMetadataProvider(client).profileJsonUrl(build)
            else -> throw lumenError(
                ErrorCode.INCOMPATIBLE,
                "Загрузчик ${build.kind.displayName} не поддерживается.",
            )
        }
        val response = fetchWithRetry(url, "список версий ${build.kind.displayName}")
        val parsed = runCatching {
            json.decodeFromString(MinecraftVersion.serializer(), response)
        }.getOrNull() ?: throw lumenError(
            ErrorCode.CORRUPT_MANIFEST,
            "Профиль ${build.kind.displayName} ${build.loaderVersion} повреждён.",
        )
        return parsed.copy(id = build.versionId)
    }

    // -----------------------------------------------------------------------
    // Forge / NeoForge: execute the installer's processor in a sandboxed child JVM
    // -----------------------------------------------------------------------

    private suspend fun installWithProcessor(build: LoaderVersion, loaderJarHint: Path?): MinecraftVersion {
        val installerJar = loaderJarHint ?: downloadInstallerJar(build)
        if (!Files2.isFile(installerJar)) {
            throw lumenError(
                ErrorCode.NOT_FOUND,
                "Установщик ${build.kind.displayName} не найден.",
                RecoveryAction.Retry,
            )
        }

        val safeVersionId = requireVersionId(build.versionId)
        val java = javaExecutable()
        val runner = ProcessorRunner(ensureDir(processorSandbox))

        // The official installers take --installClient plus an output tree for the
        // generated version JSONs and libraries.
        val invocation = ProcessorRunner.Invocation(
            mainClass = "com.installer.Main",
            classpath = listOf(installerJar),
            arguments = buildList {
                add("--installClient")
                add(AppPaths.versions.toString())
                add("--mc-dir")
                add(SafePaths.resolveLeafFile(AppPaths.meta, "install-$safeVersionId").toString())
                add("--version")
                add(build.gameVersion)
                if (build.kind == LoaderKind.FORGE) add("--forge-version") else add("--neoforge-version")
                add(build.loaderVersion)
            },
            label = "${build.kind.displayName} ${build.loaderVersion}",
        )

        val output = runner.run(java, invocation)

        val installed = readInstalledProfile(build)
            ?: throw LumenException(
                code = ErrorCode.PROCESS_FAILED,
                userMessage = "Установщик ${build.kind.displayName} не создал профиль версии.",
                action = RecoveryAction.Retry,
                technicalDetail = output.output,
            )
        return installed.copy(id = build.versionId)
    }

    /** Download the loader's bootstrap installer jar into `%APPDATA%\Lumen\meta\installers`. */
    private suspend fun downloadInstallerJar(build: LoaderVersion): Path {
        val url = when (build.kind) {
            LoaderKind.NEOFORGE ->
                "https://maven.neoforged.net/net/neoforged/neoforge/${build.loaderVersion}/" +
                    "neoforge-${build.loaderVersion}-installer.jar"
            else ->
                "https://maven.minecraftforge.net/net/minecraftforge/forge/" +
                    "${build.gameVersion}-${build.loaderVersion}/" +
                    "forge-${build.gameVersion}-${build.loaderVersion}-installer.jar"
        }
        val safeVersionId = requireVersionId(build.versionId)
        val target = SafePaths.resolveLeafFile(
            ensureDir(AppPaths.meta.resolve("installers")),
            "$safeVersionId-installer.jar",
        )

        var downloaded: Path? = null
        var failureMessage: String? = null
        downloader.download(
            DownloadRequest(
                url = url,
                target = target,
                sha1 = null,
                label = "установщик ${build.kind.displayName} ${build.loaderVersion}",
            ),
        ).collect { state ->
            when (state) {
                is DownloadState.Completed -> downloaded = state.path
                is DownloadState.Failed -> failureMessage = state.error
                else -> {}
            }
        }
        return downloaded ?: throw lumenError(
            ErrorCode.NETWORK,
            failureMessage ?: "Не удалось скачать установщик ${build.kind.displayName}.",
            RecoveryAction.Retry,
        )
    }

    /** Reads back whichever version JSON the installer wrote. */
    private fun readInstalledProfile(build: LoaderVersion): MinecraftVersion? {
        val safeVersionId = requireVersionId(build.versionId)
        val versionDir = SafePaths.resolveLeafFile(AppPaths.versions, safeVersionId)
        val candidates = listOf(
            SafePaths.resolveLeafFile(versionDir, "$safeVersionId.json"),
            SafePaths.resolveLeafFile(versionDir, "version.json"),
        )
        for (path in candidates) {
            if (!Files2.isFile(path)) continue
            val parsed = runCatching {
                json.decodeFromString(MinecraftVersion.serializer(), path.toFile().readText())
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    // -----------------------------------------------------------------------

    private fun writeVersionJson(version: MinecraftVersion) {
        val safeVersionId = requireVersionId(version.id)
        val dir = ensureDir(SafePaths.resolveLeafFile(AppPaths.versions, safeVersionId))
        val file = SafePaths.resolveLeafFile(dir, "$safeVersionId.json")
        val part = Files2.partFile(file)
        Files2.ensureParent(file)
        Files.write(part, VersionJsonWriter.write(version).toByteArray(Charsets.UTF_8))
        Files2.atomicMove(part, file)
    }

    private fun requireVersionId(id: String): String =
        Sanitizers.versionId(id)
            ?: throw lumenError(ErrorCode.CORRUPT_MANIFEST, "Некорректный идентификатор версии загрузчика.")

    /** HTTPS-only fetch with the same retry/typing the metadata providers use. */
    private suspend fun fetchWithRetry(url: String, label: String): String {
        if (!UrlSafety.isSafePublicHttpsUrl(url)) {
            throw lumenError(
                ErrorCode.PLATFORM,
                "Загрузчик запрашивает небезопасный адрес. Соединение отклонено.",
            )
        }
        var last: Throwable? = null
        repeat(3) { attempt ->
            try {
                val response = client.get(url) { header("User-Agent", USER_AGENT) }
                val status = response.status.value
                if (status in 200..299) return response.bodyAsText()
                last = lumenError(
                    ErrorCode.NETWORK,
                    "Сервер вернул код $status при запросе $label.",
                    RecoveryAction.Retry,
                )
            } catch (t: Throwable) {
                last = t
            }
            kotlinx.coroutines.delay(800L * (attempt + 1))
        }
        throw last ?: lumenError(ErrorCode.NETWORK, "Не удалось получить $label.", RecoveryAction.Retry)
    }

    private fun ensureDir(path: Path): Path {
        Files2.ensureDir(path)
        return path
    }
}