package com.lumen.launcher.web

import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.SafePaths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.nio.file.ClosedWatchServiceException
import java.nio.file.FileSystems
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.WatchEvent
import java.util.concurrent.ConcurrentHashMap

/**
 * Background `WatchService` over the system Downloads folder.
 *
 * Browser downloads first appear as `.crdownload` / `.part` / `.tmp` and are renamed to their
 * final name only when the transfer finishes. Ignoring temporary suffixes and stabilising the
 * file size before classifying avoids offering the user a half-written archive. The watcher
 * itself never installs anything: it emits [PendingDownloadedContent] to the caller, which
 * decides whether to show the one-click banner.
 */
class DownloadsWatcher(
    private val downloadsDir: Path = defaultDownloadsDir(),
    private val onDetected: (PendingDownloadedContent) -> Unit,
    private val settleDelayMillis: Long = 800L,
) : AutoCloseable {

    private val log = Log.get("DownloadsWatcher")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val emitted = ConcurrentHashMap<String, Long>()
    @Volatile
    private var running = false

    /** Start watching; a second call is a no-op. */
    fun start() {
        if (running) return
        if (!Files2.isDir(downloadsDir)) {
            log.debug("Папка загрузок не найдена: {}", downloadsDir)
            return
        }
        running = true
        scope.launch {
            val watcher = runCatching { FileSystems.getDefault().newWatchService() }.getOrElse {
                log.warn("Не удалось запустить WatchService для загрузок: {}", it.message)
                running = false
                return@launch
            }
            try {
                downloadsDir.register(
                    watcher,
                    ENTRY_CREATE,
                    ENTRY_MODIFY,
                )
                // A file already complete before the watcher started should be discoverable too.
                scanExisting()
                while (running) {
                    val key = watcher.take() ?: break
                    for (event in key.pollEvents()) {
                        val name = (event.context() as? Path)?.fileName?.toString() ?: continue
                        consider(name)
                    }
                    if (!key.reset()) break
                }
            } catch (_: ClosedWatchServiceException) {
                // Expected on close().
            } catch (t: Throwable) {
                log.warn("Наблюдение за загрузками прервано: {}", t.message)
            } finally {
                runCatching { watcher.close() }
                running = false
            }
        }
    }

    fun stop() {
        running = false
    }

    override fun close() {
        stop()
        scope.cancel()
    }

    /** Testable hook: decide whether [fileName] is a finished Minecraft download. */
    fun consider(fileName: String) {
        if (!running) return
        if (WebContentClassifier.isTemporaryDownload(fileName)) return
        if (!WebContentClassifier.hasInstallableExtension(fileName)) return
        val path = runCatching { SafePaths.resolveLeafFile(downloadsDir, fileName) }.getOrNull() ?: return
        if (!Files2.isFile(path)) return
        // Emit at most once per file path; a browser can generate several MODIFY events.
        val key = path.toAbsolutePath().normalize().toString()
        if (emitted.putIfAbsent(key, System.currentTimeMillis()) != null) return
        scope.launch {
            if (!waitUntilSettled(path)) {
                emitted.remove(key)
                return@launch
            }
            val kind = WebContentClassifier.classify(path)
            if (kind == null) {
                emitted.remove(key)
                return@launch
            }
            runCatching { onDetected(PendingDownloadedContent(fileName, path, kind)) }
                .onFailure { log.warn("Обработчик загрузки завершился ошибкой: {}", it.message) }
        }
    }

    private fun scanExisting() {
        Files2.listDir(downloadsDir).forEach { path ->
            consider(path.fileName.toString())
        }
    }

    /** Wait until the file size stops changing, up to [settleDelayMillis]. */
    private suspend fun waitUntilSettled(path: Path): Boolean {
        var lastSize = -1L
        val deadline = System.currentTimeMillis() + settleDelayMillis
        while (System.currentTimeMillis() < deadline) {
            if (!Files2.isFile(path)) return false
            val size = runCatching { java.nio.file.Files.size(path) }.getOrDefault(-1L)
            if (size <= 0L) return false
            if (size == lastSize) return true
            lastSize = size
            kotlinx.coroutines.delay(minOf(200L, settleDelayMillis))
        }
        return Files2.isFile(path)
    }

    companion object {
        /** `%USERPROFILE%\Downloads` on Windows, `~/Downloads` elsewhere. */
        fun defaultDownloadsDir(): Path {
            val profile = System.getenv("USERPROFILE")
            if (!profile.isNullOrBlank()) return Path.of(profile, "Downloads")
            return Path.of(System.getProperty("user.home").orEmpty(), "Downloads")
        }
    }
}
