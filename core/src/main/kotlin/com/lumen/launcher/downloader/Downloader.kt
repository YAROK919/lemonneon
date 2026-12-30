package com.lumen.launcher.downloader

import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Hashes
import com.lumen.launcher.util.LumenException
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.Retry
import com.lumen.launcher.util.UrlSafety
import com.lumen.launcher.util.lumenError
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.URI
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext

/**
 * A downloadable artifact: URL, target path, expected SHA-1 (when known).
 *
 * [sha1] is the contract. The downloader never reports a file as complete unless its hash
 * matches — that single rule prevents corrupt `client.jar`s.
 */
data class DownloadRequest(
    val url: String,
    val target: Path,
    val sha1: String? = null,
    val size: Long? = null,
    val label: String = target.fileName.toString(),
)

/** Per-file state for the UI. */
sealed interface DownloadState {
    data class Queued(val request: DownloadRequest) : DownloadState
    data class Running(val request: DownloadRequest, val received: Long, val total: Long?) : DownloadState {
        val fraction: Float? get() = total?.takeIf { it > 0 }?.let { received.toFloat() / it }
    }
    data class Completed(val request: DownloadRequest, val path: Path, val bytes: Long) : DownloadState
    data class Failed(val request: DownloadRequest, val error: String, val cause: Throwable?) : DownloadState
    data class Skipped(val request: DownloadRequest, val reason: String) : DownloadState
}

/**
 * Downloader with bounded-parallel HTTP transfers, per-file progress, retries, resumable
 * byte-range requests, integrity verification, and atomic rename-on-complete.
 *
 * Contract, from the engineering requirements:
 * - retries on transient failure, configurable per request
 * - `Range: bytes=N-` resume when a `.part` file already exists
 * - hash every file; a mismatch throws [ErrorCode.INTEGRITY] and removes the file
 * - write to `.part`, atomic-move on completion, never a half-written target
 */
class Downloader(
    private val client: HttpClient,
    private val concurrency: Int = 4,
    private val attempts: Int = 3,
) {

    /**
     * Download a single artifact, emitting progress, skipping the transfer when the target
     * already exists and matches its checksum (that is what makes the second launch instant).
     */
    fun download(request: DownloadRequest): Flow<DownloadState> = channelFlow {
        send(DownloadState.Queued(request))

        if (isAlreadyValid(request)) {
            send(DownloadState.Skipped(request, "уже загружен"))
            return@channelFlow
        }

        // Throttle progress to percentage buckets: a 500 MB asset download must not post
        // thousands of events into the UI.
        var lastBucket = -1
        val onProgress: suspend (Long, Long?) -> Unit = { received, total ->
            val bucket = if (total == null || total <= 0) 0 else ((received * 100) / total).toInt()
            if (bucket != lastBucket) {
                lastBucket = bucket
                send(DownloadState.Running(request, received, total))
            }
        }

        try {
            withContext(Dispatchers.IO) {
                Retry.retry(attempts = attempts) {
                    performDownload(request, onProgress)
                    verify(request)
                }
            }
            send(
                DownloadState.Completed(
                    request,
                    request.target,
                    request.size ?: Files2.dirSize(request.target),
                ),
            )
        } catch (_: CancellationException) {
            throw CancellationException("Загрузка ${request.label} отменена")
        } catch (t: LumenException) {
            send(DownloadState.Failed(request, t.userMessage, t))
        } catch (t: Throwable) {
            send(DownloadState.Failed(request, t.message ?: "Не удалось скачать ${request.label}", t))
        }
    }

    /**
     * Download many artifacts with bounded parallelism, emitting every per-file event.
     * Total wall-clock is bounded by `concurrency`, not by the number of files.
     */
    fun downloadAll(requests: List<DownloadRequest>): Flow<DownloadState> = channelFlow {
        if (requests.isEmpty()) return@channelFlow
        val gate = Semaphore(concurrency)
        requests.forEach { request ->
            launch {
                gate.withPermit {
                    download(request).collect { send(it) }
                }
            }
        }
    }

    // -----------------------------------------------------------------------

    private fun isAlreadyValid(request: DownloadRequest): Boolean {
        if (!Files2.isFile(request.target)) return false
        val expected = request.sha1
        if (expected != null) {
            return Hashes.sha1OrNull(request.target).equals(expected, ignoreCase = true)
        }
        // Offline launches need already-downloaded libraries that carry no SHA-1 in their loader
        // manifest to be accepted instead of failing with a network error.
        val actualSize = runCatching { java.nio.file.Files.size(request.target) }.getOrDefault(0L)
        if (actualSize <= 0L) return false
        val expectedSize = request.size
        return expectedSize == null || expectedSize <= 0L || actualSize == expectedSize
    }

    private suspend fun performDownload(
        request: DownloadRequest,
        onProgress: suspend (Long, Long?) -> Unit,
    ) {
        validateDownloadUrl(request.url)
        Files2.ensureParent(request.target)
        val part = Files2.partFile(request.target)
        Files2.ensureFile(part)

        val existing = Files2.dirSize(part)

        val response = client.get(request.url) {
            if (existing > 0) headers.append("Range", "bytes=$existing-")
        }

        val finalUrl = response.call.request.url.toString()
        validateDownloadUrl(finalUrl)

        if (response.status.value == 416 && existing > 0) {
            runCatching { Files.deleteIfExists(part) }
            throw lumenError(
                ErrorCode.NETWORK,
                "Частичный файл ${request.label} устарел — перезапуск загрузки.",
                RecoveryAction.Retry,
            )
        }

        if (response.status.value >= 400) {
            throw lumenError(
                ErrorCode.NETWORK,
                "Сервер вернул ${response.status.value} для ${request.label}.",
                RecoveryAction.Retry,
            )
        }

        val contentLength = response.headers["Content-Length"]?.toLongOrNull()
        val isPartial = response.status.value == 206

        val startAt = if (isPartial) existing else 0L
        var received = startAt
        val total = when {
            contentLength != null -> contentLength + startAt
            request.size != null -> request.size
            else -> null
        }

        val openOptions = if (isPartial) {
            arrayOf(StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND)
        } else {
            arrayOf(StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)
        }

        FileChannel.open(part, *openOptions).use { fileChannel ->
            val channel = response.bodyAsChannel()
            val buffer = ByteBuffer.allocate(64 * 1024)
            onProgress(received, total)
            while (true) {
                if (!(coroutineContext[Job]?.isActive ?: false)) break
                val read = channel.readAvailable(buffer)
                if (read <= 0) break
                buffer.flip()
                while (buffer.hasRemaining()) fileChannel.write(buffer)
                buffer.clear()
                received += read
                onProgress(received, total)
            }
        }

        // Never promote a truncated `.part` file into the final target when the coroutine was cancelled.
        if (!(coroutineContext[Job]?.isActive ?: false)) {
            runCatching { Files.deleteIfExists(part) }
            throw CancellationException("Download cancelled for ${request.label}")
        }

        // Verify expected SHA-1 on the staging `.part` file before replacing the target atomically.
        val expected = request.sha1
        if (expected != null) {
            val actual = Hashes.sha1(part)
            if (!actual.equals(expected, ignoreCase = true)) {
                runCatching { Files.deleteIfExists(part) }
                throw lumenError(
                    ErrorCode.INTEGRITY,
                    "Контрольная сумма ${request.label} не совпала — файл удалён.",
                    RecoveryAction.Retry,
                )
            }
        }

        Files2.atomicMove(part, request.target)
    }

    private fun validateDownloadUrl(url: String) {
        val uri = runCatching { URI(url.trim()) }.getOrNull()
            ?: throw lumenError(ErrorCode.PLATFORM, "Некорректный адрес загрузки.")
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase().orEmpty()
        val isLoopbackHttp = scheme == "http" && UrlSafety.isLoopbackHost(host)
        if (scheme == "https" && !UrlSafety.isBlockedHost(host) && uri.rawUserInfo == null) return
        if (isLoopbackHttp && uri.rawUserInfo == null) return
        throw lumenError(
            ErrorCode.PLATFORM,
            "Небезопасный адрес загрузки отклонён (требуется HTTPS на публичный хост).",
        )
    }

    private fun verify(request: DownloadRequest) {
        val expected = request.sha1 ?: return
        if (!Files2.isFile(request.target)) {
            throw lumenError(ErrorCode.NOT_FOUND, "Файл ${request.label} не был записан.", RecoveryAction.Retry)
        }
        val actual = Hashes.sha1(request.target)
        if (!actual.equals(expected, ignoreCase = true)) {
            Files2.deleteRecursively(request.target)
            throw lumenError(
                ErrorCode.INTEGRITY,
                "Контрольная сумма ${request.label} не совпала — файл удалён.",
                RecoveryAction.Retry,
            )
        }
    }
}