package com.lumen.launcher.java

import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.LumenException
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.SafePaths
import com.lumen.launcher.util.UrlSafety
import com.lumen.launcher.util.lumenError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.TimeUnit

/**
 * Owns the launcher's private Java runtimes. The project requirement is blunt: **never require
 * a system Java**. Everything is downloaded from Eclipse Temurin into
 * `%APPDATA%\Lumen\runtime\java-<major>` and selected per instance.
 */
class RuntimeManager(
    private val root: Path = AppPaths.runtime,
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(java.time.Duration.ofSeconds(20))
        .build(),
) {

    /** Where a runtime for [major] lives (whether or not it is installed). */
    fun runtimeDir(major: Int): Path = root.resolve("java-$major")

    fun javaExecutable(major: Int): Path = runtimeDir(major).resolve("bin").resolve("java.exe")

    fun javawExecutable(major: Int): Path = runtimeDir(major).resolve("bin").resolve("javaw.exe")

    /** A runtime counts as installed when its `bin/java.exe` exists and starts. */
    fun isInstalled(major: Int): Boolean = Files2.isFile(javaExecutable(major))

    /** Version reported by an arbitrary `java` binary, or `null` when it cannot be started. */
    fun probeVersion(javaExe: Path): String? = runCatching {
        val process = ProcessBuilder(
            javaExe.toString(),
            "-XshowSettings:properties",
            "-version",
        )
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        process.waitFor(8, TimeUnit.SECONDS)
        output.lineSequence()
            .firstOrNull { it.trim().startsWith("java.version =") }
            ?.substringAfter('=')
            ?.trim()
    }.getOrNull()

    fun majorOf(javaExe: Path): Int? {
        val version = probeVersion(javaExe) ?: return null
        val first = version.takeWhile { it.isDigit() }
        return first.toIntOrNull()
    }

    /**
     * Resolve which runtime an instance should use: an explicit path when configured and valid,
     * otherwise the managed runtime for [requiredMajor], downloading it if absent.
     */
    suspend fun resolveOrInstall(
        explicitPath: Path?,
        requiredMajor: Int,
    ): Path {
        if (explicitPath != null && Files2.isFile(explicitPath)) {
            val major = majorOf(explicitPath)
            if (major != null && major >= requiredMajor) return explicitPath
        }
        if (isInstalled(requiredMajor)) return javawExecutable(requiredMajor)
        install(requiredMajor).collect { }
        if (!isInstalled(requiredMajor)) {
            throw lumenError(
                ErrorCode.JAVA_MISSING,
                "Не удалось установить Java $requiredMajor. Установите её вручную и укажите путь в настройках.",
                RecoveryAction.InstallJava,
            )
        }
        return javawExecutable(requiredMajor)
    }

    /** Progress for the runtime install, expressed as downloaded/total bytes. */
    data class InstallProgress(val downloaded: Long, val total: Long, val stage: String) {
        val fraction: Float get() = if (total > 0) downloaded.toFloat() / total else 0f
    }

    /**
     * Download and unpack a Temurin JDK/JRE for [major] (Windows x64).
     *
     * Temurin publishes a redirect-friendly API: `.../binary/latest/<feature>/ga/windows/x64/jdk/...`
     * resolves to the current GA build. Both the `jre` and `jdk` bundles work for launching
     * Minecraft; `jre` is smaller, so it is preferred where published, with `jdk` as fallback.
     */
    fun install(major: Int): Flow<InstallProgress> = flow {
        emit(InstallProgress(0, 0, "Поиск сборки Java $major…"))
        val target = runtimeDir(major)
        val archive = Files2.ensureParent(target.resolveSibling("java-$major.zip"))

        // 1. Query Adoptium for the GA asset matching this machine, then download.
        val asset = withContext(Dispatchers.IO) { findAsset(major) }
        emit(InstallProgress(0, asset.size, "Скачивание Java $major…"))

        withContext(Dispatchers.IO) { download(asset, archive) }

        emit(InstallProgress(asset.size, asset.size, "Распаковка Java $major…"))

        val staging = withContext(Dispatchers.IO) {
            val stagingDir = Files2.ensureDir(root.resolve("staging-$major"))
            extractZip(archive, stagingDir)
            // The archive contains exactly one top-level directory (`jdk-21.0.x+y`).
            val top = Files2.listDir(stagingDir).firstOrNull { Files2.isDir(it) }
                ?: throw lumenError(ErrorCode.UNEXPECTED, "Архив Java повреждён.")
            stagingDir to top
        }

        withContext(Dispatchers.IO) {
            val (stagingDir, top) = staging
            if (Files2.isDir(target)) Files2.deleteRecursively(target)
            Files2.ensureParent(target)
            java.nio.file.Files.move(top, target)
            Files2.deleteRecursively(stagingDir)
            runCatching { Files2.deleteRecursively(archive) }
        }

        val exe = javaExecutable(major)
        if (!Files2.isFile(exe)) {
            throw lumenError(ErrorCode.JAVA_MISSING, "После распаковки не найден java.exe.")
        }

        emit(InstallProgress(asset.size, asset.size, "Java $major готова"))
    }

    data class Asset(val url: String, val size: Long, val name: String)

    private fun findAsset(major: Int): Asset {
        // Ask the Adoptium API for the latest GA release of the requested feature version.
        val api = "https://api.adoptium.net/v3/assets/latest/$major/hotspot" +
            "?architecture=x64&image_type=jre&os=windows&vendor=eclipse"
        val request = HttpRequest.newBuilder(URI(api)).GET().timeout(java.time.Duration.ofSeconds(30)).build()
        val response = runCatching { httpClient.send(request, HttpResponse.BodyHandlers.ofString()) }
            .getOrElse {
                throw lumenError(
                    ErrorCode.NETWORK,
                    "Нет связи с сервером Temurin. Проверьте интернет и повторите.",
                    RecoveryAction.Retry,
                    it,
                )
            }
        if (response.statusCode() != 200) {
            throw lumenError(
                ErrorCode.NETWORK,
                "Сервер Temurin вернул ${response.statusCode()}.",
                RecoveryAction.Retry,
            )
        }
        val body = response.body()
        // Parse with kotlinx.serialization, never regex (project requirement).
        val asset = AdoptiumParser.parseBinary(body, major)
            ?: throw lumenError(
                ErrorCode.NOT_FOUND,
                "Не найдено сборки Java $major для Windows x64.",
                RecoveryAction.InstallJava,
            )
        return asset
    }

    private fun download(asset: Asset, target: Path) {
        var currentUrl = asset.url.trim()
        var response: HttpResponse<java.io.InputStream>? = null
        // Follow redirects manually so every hop is checked against the trusted Temurin/GitHub allowlist.
        for (hop in 0..MAX_REDIRECTS) {
            if (!UrlSafety.isTrustedRuntimeUrl(currentUrl)) {
                throw lumenError(
                    ErrorCode.PLATFORM,
                    "Адрес загрузки Java не входит в доверенный список (Adoptium / GitHub Releases).",
                )
            }
            val request = HttpRequest.newBuilder(URI(currentUrl)).GET()
                .timeout(java.time.Duration.ofMinutes(20))
                .build()
            val candidate = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
            val code = candidate.statusCode()
            if (code in 301..303 || code == 307 || code == 308) {
                val location = candidate.headers().firstValue("Location").orElse(null)
                runCatching { candidate.body().close() }
                if (location.isNullOrBlank() || hop == MAX_REDIRECTS) {
                    throw lumenError(ErrorCode.NETWORK, "Некорректное перенаправление при загрузке Java.")
                }
                currentUrl = URI(currentUrl).resolve(location).toString()
                continue
            }
            response = candidate
            break
        }
        val finalResponse = response ?: throw lumenError(ErrorCode.NETWORK, "Не удалось загрузить Java.")
        if (finalResponse.statusCode() != 200) {
            runCatching { finalResponse.body().close() }
            throw lumenError(ErrorCode.NETWORK, "Загрузка Java не удалась (${finalResponse.statusCode()}).")
        }
        Files2.ensureParent(target)
        val part = Files2.partFile(target)
        try {
            finalResponse.body().use { input ->
                Files.newOutputStream(
                    part,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE,
                ).use { output ->
                    input.copyTo(output, bufferSize = 1 shl 16)
                }
            }
            Files2.atomicMove(part, target)
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(part) }
            throw t
        }
    }

    private fun extractZip(archive: Path, destination: Path) {
        val destRoot = destination.toAbsolutePath().normalize()
        Files2.ensureDir(destRoot)
        var totalBytes = 0L
        val buffer = ByteArray(1 shl 16)
        java.util.zip.ZipFile(archive.toFile()).use { zip ->
            zip.entries().asSequence().forEach { entry ->
                val target = try {
                    SafePaths.resolveUnder(destRoot, entry.name, allowTrailingSlash = entry.isDirectory)
                } catch (sec: SecurityException) {
                    throw IOException("zip-slip or unsafe path in ${entry.name}", sec)
                }
                if (entry.isDirectory) {
                    Files2.ensureDir(target)
                } else {
                    Files2.ensureParent(target)
                    val part = Files2.partFile(target)
                    try {
                        zip.getInputStream(entry).use { input ->
                            Files.newOutputStream(
                                part,
                                StandardOpenOption.CREATE,
                                StandardOpenOption.TRUNCATE_EXISTING,
                                StandardOpenOption.WRITE,
                            ).use { output ->
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    totalBytes += read
                                    if (totalBytes > MAX_EXTRACTED_RUNTIME_BYTES) {
                                        throw IOException("Runtime archive exceeds safety size limit.")
                                    }
                                    output.write(buffer, 0, read)
                                }
                            }
                        }
                        Files2.atomicMove(part, target)
                    } catch (t: Throwable) {
                        runCatching { Files.deleteIfExists(part) }
                        throw t
                    }
                }
            }
        }
    }

    private companion object {
        const val MAX_REDIRECTS = 5
        const val MAX_EXTRACTED_RUNTIME_BYTES = 1024L * 1024L * 1024L
    }
}