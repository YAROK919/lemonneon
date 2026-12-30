package com.lumen.launcher.updater

import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.LumenException
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.Retry
import com.lumen.launcher.util.SafePaths
import com.lumen.launcher.util.UrlSafety
import com.lumen.launcher.util.lumenError
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Instant
import kotlin.coroutines.coroutineContext

/**
 * Self-update engine for Lumen Launcher.
 *
 * The launcher never mutates its own install directory. It checks GitHub Releases
 * (`/repos/{owner}/{repo}/releases`), downloads the matching `.msi` or `.exe` atomically into
 * `%APPDATA%\Lumen\cache\updates`, verifies its SHA-256 digest against `checksums.sha256` (and an
 * Ed25519 signature when present in a signed manifest), and hands off execution to Windows once
 * the caller has closed the database, removed the tray icon, and released the single-instance lock.
 *
 * Every public check/download entry point is safe to call from startup or UI handlers: network
 * outages, GitHub rate limits (403/429), 404s, and malformed payloads never throw or block launch.
 */
class LauncherUpdater(
    private val client: HttpClient,
    private val currentVersion: String,
    /** Optional legacy/custom manifest JSON URL (`latest.json`); when null, GitHub Releases API is used. */
    private val feedUrl: String? = null,
    private val downloadDir: Path = AppPaths.cache.resolve("updates"),
    /** GitHub repository slug (`OWNER/REPO`), used to build the Releases API endpoint. */
    private val githubRepo: String = ReleaseConfig.githubRepo(),
    /** Overridable Releases API URL for unit tests against a local HTTP server. */
    private val releasesApiUrlOverride: String? = null,
    /** Allow plain HTTP only in unit tests targeting a local loopback server. */
    internal val allowInsecureHttpForTests: Boolean = false,
) {

    private val log = Log.get("LauncherUpdater")

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    /** The embedded release key. Overridable so a beta channel can ship a different key. */
    var publicKeyBase64: String = SignatureVerifier.EMBEDDED_PUBLIC_KEY

    /**
     * Check whether a newer launcher release exists.
     *
     * Never throws (except coroutine cancellation). Network errors, GitHub rate limits (403/429),
     * 404 responses, and invalid JSON all return [UpdateAvailability.none] with a typed
     * [UpdateCheckStatus] so background startup checks never fail or block the UI.
     */
    suspend fun check(includePrereleases: Boolean = ReleaseConfig.DEFAULT_INCLUDE_PRERELEASES): UpdateAvailability {
        val customFeed = feedUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (customFeed != null) {
            return checkCustomFeed(customFeed, includePrereleases)
        }
        return checkGitHubReleases(includePrereleases)
    }

    private suspend fun checkGitHubReleases(includePrereleases: Boolean): UpdateAvailability {
        val apiUrl = releasesApiUrlOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: ReleaseConfig.releasesApiUrl(githubRepo)

        val releases = try {
            requireTransportUrl(apiUrl, "GitHub Releases API")
            fetchGitHubReleases(apiUrl)
        } catch (c: CancellationException) {
            throw c
        } catch (t: UpdateCheckFailure) {
            log.debug("Update check did not complete ({}): {}", t.status, t.reason)
            return UpdateAvailability.none(t.reason, t.status)
        } catch (t: LumenException) {
            log.debug("Update check failed: {}", t.userMessage)
            return UpdateAvailability.none(t.userMessage, mapErrorCode(t.code))
        } catch (t: Throwable) {
            log.debug("Update check failed: {}", t.message ?: t.javaClass.simpleName)
            return UpdateAvailability.none(
                "Не удалось проверить обновления: проверьте подключение к интернету.",
                UpdateCheckStatus.OFFLINE,
            )
        }

        val chosen = GitHubReleaseSelector.selectLatestRelease(
            releases = releases,
            currentVersion = currentVersion,
            includePrereleases = includePrereleases,
        ) ?: return UpdateAvailability.none("Установлена последняя версия.", UpdateCheckStatus.UP_TO_DATE)

        val installer = GitHubReleaseSelector.selectInstallerAsset(chosen.assets)
            ?: return UpdateAvailability.none(
                "В новом релизе не найден установщик для Windows (.msi / .exe).",
                UpdateCheckStatus.NOT_FOUND,
            )

        val version = VersionOrder.normalize(chosen.tagName)
        val checksumsAsset = GitHubReleaseSelector.selectChecksumsAsset(chosen.assets)
        var sha256 = ""
        val checksumRequired = checksumsAsset != null
        if (checksumsAsset != null) {
            sha256 = fetchExpectedSha256(checksumsAsset, installer.name).orEmpty()
        }

        val publishedMillis = chosen.publishedAt?.let { raw ->
            runCatching { Instant.parse(raw).toEpochMilli() }.getOrDefault(0L)
        } ?: 0L

        val manifest = ReleaseManifest(
            version = version,
            notes = chosen.body?.trim().orEmpty(),
            url = installer.browserDownloadUrl,
            sha256 = sha256,
            size = installer.size,
            signature = "",
            publishedAt = publishedMillis,
            htmlUrl = chosen.htmlUrl.ifBlank { ReleaseConfig.releasesPageUrl(githubRepo) },
            assetName = installer.name,
            prerelease = chosen.prerelease || VersionOrder.isPreRelease(version),
            checksumRequired = checksumRequired,
        )

        log.info(
            "Найдено обновление: {} -> {} (asset={}, sha256={})",
            currentVersion,
            manifest.version,
            manifest.assetName,
            if (manifest.sha256.isNotEmpty()) "present" else "absent",
        )
        return UpdateAvailability.update(manifest)
    }

    private suspend fun checkCustomFeed(feed: String, includePrereleases: Boolean): UpdateAvailability {
        val manifest = try {
            requireTransportUrl(feed, "Канал обновлений", allowCustomHost = true)
            fetchManifest(feed)
        } catch (c: CancellationException) {
            throw c
        } catch (t: UpdateCheckFailure) {
            log.debug("Update check failed ({}): {}", t.status, t.reason)
            return UpdateAvailability.none(t.reason, t.status)
        } catch (t: LumenException) {
            log.debug("Update check failed: {}", t.userMessage)
            return UpdateAvailability.none(t.userMessage, mapErrorCode(t.code))
        } catch (t: Throwable) {
            log.debug("Update check failed: {}", t.message)
            return UpdateAvailability.none(
                "Не удалось проверить обновления: проверьте подключение к интернету.",
                UpdateCheckStatus.OFFLINE,
            )
        }

        if (manifest.version.isBlank()) {
            return UpdateAvailability.none(
                "Сервер обновлений прислал некорректные данные.",
                UpdateCheckStatus.PARSE_ERROR,
            )
        }
        if (!includePrereleases && (manifest.prerelease || VersionOrder.isPreRelease(manifest.version))) {
            return UpdateAvailability.none("Установлена последняя версия.", UpdateCheckStatus.UP_TO_DATE)
        }

        val tooOld = manifest.minLauncherVersion
        if (!tooOld.isNullOrBlank() && semanticNewer(tooOld, currentVersion)) {
            log.info("Release {} requires launcher {} or newer; running {}.", manifest.version, tooOld, currentVersion)
            return UpdateAvailability.none(
                "Для версии ${manifest.version} требуется лаунчер $tooOld или новее. " +
                    "Скачайте установщик вручную в браузере.",
                UpdateCheckStatus.TOO_OLD,
            )
        }

        if (VersionOrder.sameRelease(manifest.version, currentVersion) || !semanticNewer(manifest.version, currentVersion)) {
            return UpdateAvailability.none("Установлена последняя версия.", UpdateCheckStatus.UP_TO_DATE)
        }

        if (manifest.url.isBlank()) {
            return UpdateAvailability.none(
                "Сервер обновлений не указал адрес установщика.",
                UpdateCheckStatus.PARSE_ERROR,
            )
        }

        val enriched = manifest.copy(
            htmlUrl = manifest.htmlUrl.ifBlank { ReleaseConfig.releasesPageUrl(githubRepo) },
            assetName = manifest.assetName.ifBlank { manifest.url.substringAfterLast('/').substringBefore('?') },
        )
        log.info("Найдено обновление: {} -> {}", currentVersion, enriched.version)
        return UpdateAvailability.update(enriched)
    }

    /**
     * Download, verify, and atomically stage the installer, emitting progress as a cold flow.
     *
     * Writes to `<name>.part` with HTTP `Range` resume. When a SHA-256 checksum is available (from
     * `checksums.sha256` or a signed manifest), the file is verified before atomic rename; any
     * mismatch immediately deletes the `.part` file and emits [UpdateStage.FAILED]. Cancellation
     * stops the transfer cleanly without leaving a corrupt final installer.
     */
    fun download(manifest: ReleaseManifest): Flow<UpdateProgress> = channelFlow {
        val target = installerPath(manifest)
        val part = Files2.partFile(target)
        val customFeedConfigured = !feedUrl.isNullOrBlank()

        try {
            requireTransportUrl(manifest.url, "Загрузка обновления", allowCustomHost = customFeedConfigured)
            if (manifest.checksumRequired && manifest.sha256.isBlank()) {
                runCatching { Files.deleteIfExists(part) }
                throw lumenError(
                    ErrorCode.INTEGRITY,
                    "Файл checksums.sha256 не содержит корректную контрольную сумму для ${manifest.assetName.ifBlank { "установщика" }}.",
                )
            }
            if (manifest.size > 0) {
                val free = Files2.freeSpace(downloadDir.parent ?: downloadDir)
                if (free in 1 until manifest.size) {
                    throw lumenError(
                        ErrorCode.DISK_FULL,
                        "Недостаточно места для загрузки обновления: нужно ${formatSize(manifest.size)}.",
                        RecoveryAction.None,
                    )
                }
            }

            withContext(Dispatchers.IO) {
                Retry.retry(attempts = 3) { transfer(manifest, part) }
            }

            send(UpdateProgress.verifying())

            val verified = withContext(Dispatchers.IO) {
                when {
                    manifest.signature.isNotBlank() && manifest.sha256.isNotBlank() ->
                        SignatureVerifier.verifySignedFile(
                            path = part,
                            sha256 = manifest.sha256,
                            signatureBase64 = manifest.signature,
                            publicKeyBase64 = publicKeyBase64,
                        )

                    manifest.sha256.isNotBlank() ->
                        SignatureVerifier.verifyFile(part, manifest.sha256)

                    manifest.checksumRequired -> false

                    else -> {
                        log.warn(
                            "checksums.sha256 отсутствует в релизе {}; пропускается проверка SHA-256.",
                            manifest.version,
                        )
                        Files.isRegularFile(part) && Files.size(part) > 0
                    }
                }
            }

            if (!verified) {
                withContext(Dispatchers.IO) {
                    runCatching { Files.deleteIfExists(part) }
                    runCatching { Files.deleteIfExists(target) }
                }
                send(
                    UpdateProgress.failed(
                        "Проверка целостности (SHA-256) не пройдена — скачанный файл удалён. " +
                            "Попробуйте ещё раз или скачайте установщик вручную в браузере.",
                    ),
                )
                return@channelFlow
            }

            withContext(Dispatchers.IO) { Files2.atomicMove(part, target) }
            log.info("Обновление {} загружено и проверено ({}).", manifest.version, target.fileName)
            send(UpdateProgress.ready())
        } catch (c: CancellationException) {
            // Remove partial bytes on explicit cancel so a subsequent attempt starts clean.
            runCatching { Files.deleteIfExists(part) }
            throw c
        } catch (t: LumenException) {
            if (t.code == ErrorCode.INTEGRITY) {
                runCatching { Files.deleteIfExists(part) }
            }
            log.debug("Update download failed: {}", t.userMessage)
            send(UpdateProgress.failed(t.userMessage))
        } catch (t: Throwable) {
            log.debug("Update download failed: {}", t.message)
            send(
                UpdateProgress.failed(
                    "Не удалось скачать обновление: ${t.message?.takeIf { it.isNotBlank() } ?: "ошибка сети"}",
                ),
            )
        }
    }

    /**
     * Start the verified installer and return its [Process], leaving process termination to the
     * caller.
     *
     * Callers MUST close SQLite, remove the system tray icon, and release the single-instance lock
     * right before (or immediately around) calling this, then call `exitProcess(0)` so Windows
     * Installer does not hit locked files.
     */
    fun handOff(installer: Path): Process {
        val normalized = installer.toAbsolutePath().normalize()
        val fileName = normalized.fileName?.toString().orEmpty()
        val validExt = fileName.endsWith(".msi", ignoreCase = true) || fileName.endsWith(".exe", ignoreCase = true)
        if (!validExt || fileName.contains('\u0000') || !Files.isRegularFile(normalized)) {
            throw lumenError(
                ErrorCode.NOT_FOUND,
                "Установщик обновления не найден: ${installer.fileName}.",
                RecoveryAction.Retry,
            )
        }
        val command = buildCommand(normalized)
        log.info("Запуск установщика обновления: {}", normalized.fileName)
        return try {
            ProcessBuilder(command)
                .directory(normalized.parent?.toFile() ?: downloadDir.toFile())
                // Discard stdio so the detached installer can never block on an unread parent pipe.
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        } catch (t: IOException) {
            throw lumenError(
                ErrorCode.PROCESS_FAILED,
                "Не удалось запустить установщик обновления. Попробуйте запустить его вручную.",
                RecoveryAction.OpenPath((normalized.parent ?: downloadDir).toString()),
                t,
            )
        }
    }

    /** Final path of the staged installer for [manifest], preserving `.msi` vs `.exe`. */
    fun installerPath(manifest: ReleaseManifest): Path {
        val ext = detectInstallerExtension(manifest)
        return SafePaths.resolveLeafFile(downloadDir, "Lumen-${safeVersion(manifest.version)}$ext")
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private suspend fun fetchGitHubReleases(apiUrl: String): List<GitHubRelease> {
        val response = client.get(apiUrl) {
            header("Accept", "application/vnd.github+json")
            header("X-GitHub-Api-Version", "2022-11-28")
            header("User-Agent", "LumenLauncher/$currentVersion")
        }
        requireTransportUrl(response.call.request.url.toString(), "GitHub Releases API (redirect)")
        val status = response.status.value
        val remaining = response.headers["X-RateLimit-Remaining"]
        when {
            status == 429 || (status == 403 && (remaining == "0" || response.headers["Retry-After"] != null)) -> {
                throw UpdateCheckFailure(
                    UpdateCheckStatus.RATE_LIMITED,
                    "Превышен лимит запросов GitHub API (HTTP $status). Попробуйте позже или скачайте вручную.",
                )
            }

            status == 403 -> {
                throw UpdateCheckFailure(
                    UpdateCheckStatus.RATE_LIMITED,
                    "GitHub API временно ограничил запросы (HTTP 403). Попробуйте позже.",
                )
            }

            status == 404 -> {
                throw UpdateCheckFailure(
                    UpdateCheckStatus.NOT_FOUND,
                    "Релизы не найдены (HTTP 404).",
                )
            }

            status >= 400 -> {
                throw UpdateCheckFailure(
                    UpdateCheckStatus.ERROR,
                    "Сервер обновлений ответил кодом $status.",
                )
            }
        }
        val body = response.bodyAsText()
        if (body.isBlank()) {
            throw UpdateCheckFailure(
                UpdateCheckStatus.PARSE_ERROR,
                "Сервер обновлений прислал пустой ответ.",
            )
        }
        return try {
            json.decodeFromString(ListSerializer(GitHubRelease.serializer()), body)
        } catch (t: Throwable) {
            log.debug("Не удалось разобрать список релизов GitHub: {}", t.message)
            throw UpdateCheckFailure(
                UpdateCheckStatus.PARSE_ERROR,
                "Не удалось распознать ответ GitHub Releases.",
            )
        }
    }

    private suspend fun fetchExpectedSha256(asset: GitHubAsset, installerFileName: String): String? {
        return try {
            requireTransportUrl(asset.browserDownloadUrl, "Файл контрольных сумм")
            val response = client.get(asset.browserDownloadUrl) {
                header("User-Agent", "LumenLauncher/$currentVersion")
            }
            requireTransportUrl(response.call.request.url.toString(), "Файл контрольных сумм (redirect)")
            if (response.status.value !in 200..299) {
                log.warn("Не удалось загрузить {} (HTTP {})", asset.name, response.status.value)
                return null
            }
            val text = response.bodyAsText()
            ChecksumsParser.findHash(text, installerFileName)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            log.warn("Не удалось прочитать {}: {}", asset.name, t.message ?: t.javaClass.simpleName)
            null
        }
    }

    private suspend fun fetchManifest(feed: String): ReleaseManifest {
        val response = client.get(feed) {
            header("User-Agent", "LumenLauncher/$currentVersion")
        }
        requireTransportUrl(response.call.request.url.toString(), "Канал обновлений (redirect)", allowCustomHost = true)
        val status = response.status.value
        if (status == 403 || status == 429) {
            throw UpdateCheckFailure(
                UpdateCheckStatus.RATE_LIMITED,
                "Сервер обновлений ограничил запросы (HTTP $status).",
            )
        }
        if (status == 404) {
            throw UpdateCheckFailure(
                UpdateCheckStatus.NOT_FOUND,
                "Файл обновлений не найден (HTTP 404).",
            )
        }
        if (status >= 400) {
            throw UpdateCheckFailure(
                UpdateCheckStatus.ERROR,
                "Сервер обновлений ответил кодом $status.",
            )
        }
        val body = response.bodyAsText()
        if (body.isBlank()) {
            throw UpdateCheckFailure(
                UpdateCheckStatus.PARSE_ERROR,
                "Сервер обновлений прислал пустой ответ.",
            )
        }
        return try {
            json.decodeFromString(ReleaseManifest.serializer(), body)
        } catch (_: Throwable) {
            throw UpdateCheckFailure(
                UpdateCheckStatus.PARSE_ERROR,
                "Формат описания обновления не распознан.",
            )
        }
    }

    /**
     * One transfer attempt. Appends when the server honours the range request, truncates when it
     * does not (a 200 to a ranged request means the whole body is being sent again).
     */
    private suspend fun ProducerScope<UpdateProgress>.transfer(manifest: ReleaseManifest, part: Path) {
        Files2.ensureParent(part)
        val existing = if (Files2.isFile(part)) Files.size(part) else 0L

        val response = client.get(manifest.url) {
            header("User-Agent", "LumenLauncher/$currentVersion")
            if (existing > 0) headers.append("Range", "bytes=$existing-")
        }
        requireTransportUrl(
            response.call.request.url.toString(),
            "Загрузка обновления (redirect)",
            allowCustomHost = !feedUrl.isNullOrBlank(),
        )

        val status = response.status.value
        if (status == 416 && existing > 0) {
            // Stale partial file larger than remote size: wipe and let Retry restart cleanly.
            runCatching { Files.deleteIfExists(part) }
            throw lumenError(
                ErrorCode.NETWORK,
                "Частичный файл обновления устарел — перезапуск загрузки.",
                RecoveryAction.Retry,
            )
        }
        if (status >= 400) {
            throw lumenError(
                ErrorCode.NETWORK,
                "Сервер ответил кодом $status при загрузке обновления.",
                RecoveryAction.Retry,
            )
        }

        val contentLength = response.headers["Content-Length"]?.toLongOrNull()
        val isPartial = status == 206
        val startAt = if (isPartial) existing else 0L
        val total = when {
            contentLength != null -> contentLength + startAt
            manifest.size > 0 -> manifest.size
            else -> 0L
        }

        val openOptions = if (isPartial) {
            arrayOf(StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND)
        } else {
            arrayOf(StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)
        }

        var received = startAt
        FileChannel.open(part, *openOptions).use { channel ->
            val body = response.bodyAsChannel()
            val buffer = ByteBuffer.allocate(64 * 1024)
            trySend(UpdateProgress.downloading(received, total, "Загрузка обновления…"))
            var lastBucket = -1
            while (coroutineContext[Job]?.isActive ?: false) {
                val read = body.readAvailable(buffer)
                if (read <= 0) break
                buffer.flip()
                while (buffer.hasRemaining()) channel.write(buffer)
                buffer.clear()
                received += read
                val bucket = if (total > 0) ((received * 100) / total).toInt() else -1
                if (bucket != lastBucket || total == 0L) {
                    lastBucket = bucket
                    trySend(UpdateProgress.downloading(received, total, "Загрузка обновления…"))
                }
            }
        }

        if (!(coroutineContext[Job]?.isActive ?: false)) {
            throw CancellationException("Update download cancelled")
        }

        if (manifest.size > 0 && received < manifest.size) {
            throw lumenError(
                ErrorCode.NETWORK,
                "Загрузка обновления прервалась на ${formatSize(received)} из ${formatSize(manifest.size)}.",
                RecoveryAction.Retry,
            )
        }
    }

    internal fun buildCommand(installer: Path): List<String> {
        val path = installer.toAbsolutePath().toString()
        val isMsi = installer.fileName.toString().endsWith(".msi", ignoreCase = true)
        return if (isMsi) {
            listOf("msiexec.exe", "/i", path, "/qb", "/norestart")
        } else {
            listOf(path)
        }
    }

    private fun detectInstallerExtension(manifest: ReleaseManifest): String {
        val hint = manifest.assetName.ifBlank { manifest.url.substringBefore('?') }.trim()
        return when {
            hint.endsWith(".msi", ignoreCase = true) -> ".msi"
            hint.endsWith(".exe", ignoreCase = true) -> ".exe"
            else -> ".msi"
        }
    }

    private fun requireTransportUrl(url: String, what: String, allowCustomHost: Boolean = false) {
        val allowed = if (allowCustomHost) {
            UrlSafety.isSafePublicHttpsUrl(url) ||
                (allowInsecureHttpForTests && UrlSafety.isTrustedGitHubUpdateUrl(url, allowLoopbackHttp = true))
        } else {
            UrlSafety.isTrustedGitHubUpdateUrl(url, allowLoopbackHttp = allowInsecureHttpForTests)
        }
        if (allowed) return
        log.warn("{} отклонён: недоверенный или незащищённый адрес ({})", what, url.take(80))
        throw lumenError(
            ErrorCode.PLATFORM,
            "Обновления загружаются только по HTTPS с доверенных доменов GitHub.",
        )
    }

    private fun mapErrorCode(code: ErrorCode): UpdateCheckStatus = when (code) {
        ErrorCode.NETWORK -> UpdateCheckStatus.OFFLINE
        ErrorCode.CORRUPT_MANIFEST -> UpdateCheckStatus.PARSE_ERROR
        ErrorCode.NOT_FOUND -> UpdateCheckStatus.NOT_FOUND
        else -> UpdateCheckStatus.ERROR
    }

    /** Keep the staged name filesystem-safe and predictable for the installer. */
    private fun safeVersion(version: String): String =
        VersionOrder.normalize(version)
            .map { if (it.isLetterOrDigit() || it == '.' || it == '-' || it == '_') it else '_' }
            .joinToString("")
            .trimEnd('.')
            .ifEmpty { "update" }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(java.util.Locale.US, "%.1f ГБ", bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> String.format(java.util.Locale.US, "%.1f МБ", bytes / (1L shl 20).toDouble())
        bytes >= 1L shl 10 -> String.format(java.util.Locale.US, "%.1f КБ", bytes / (1L shl 10).toDouble())
        else -> "$bytes Б"
    }

    private class UpdateCheckFailure(
        val status: UpdateCheckStatus,
        val reason: String,
    ) : RuntimeException(reason)
}
