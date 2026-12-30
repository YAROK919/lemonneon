package com.lumen.launcher.util

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Single-instance guard backed by an OS-managed file lock and a loopback wakeup socket.
 *
 * Why both a file lock and a socket: `FileChannel.tryLock()` is automatically released by Windows
 * even if the process is killed via Task Manager, so a stale lock file can never strand the user.
 * The ephemeral `127.0.0.1` socket lets a second shortcut click wake the running instance and
 * restore it from the system tray before exiting silently.
 */
class SingleInstanceLock(
    private val lockDir: Path = AppPaths.root,
) : AutoCloseable {

    private val log = Log.get("SingleInstanceLock")
    private val closed = AtomicBoolean(false)

    private var lockChannel: FileChannel? = null
    private var fileLock: FileLock? = null
    private var serverSocket: ServerSocket? = null
    private var listenerThread: Thread? = null

    @Volatile
    private var onActivateCallback: (() -> Unit)? = null

    private val lockFile: Path get() = lockDir.resolve(LOCK_FILE_NAME)
    private val endpointFile: Path get() = lockDir.resolve(ENDPOINT_FILE_NAME)

    /** Update the callback invoked when another launch asks this instance to show itself. */
    fun setOnActivate(callback: () -> Unit) {
        onActivateCallback = callback
    }

    /**
     * Try to become the sole launcher instance in [lockDir].
     *
     * @return `true` if this process acquired the lock, or `false` if another instance is already
     * running (after attempting to signal it to restore its window).
     */
    fun acquire(onActivate: () -> Unit = {}): Boolean {
        onActivateCallback = onActivate
        Files2.ensureDir(lockDir)

        val channel = try {
            FileChannel.open(
                lockFile,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
            )
        } catch (t: Throwable) {
            log.warn("Не удалось открыть файл блокировки {}: {}", lockFile.fileName, t.message)
            // Fail open on unexpected filesystem restrictions rather than locking out the user.
            return true
        }

        val acquired = try {
            channel.tryLock()
        } catch (_: OverlappingFileLockException) {
            null
        } catch (t: Throwable) {
            log.warn("Не удалось захватить блокировку экземпляра: {}", t.message)
            null
        }

        if (acquired == null) {
            runCatching { channel.close() }
            signalPrimaryInstance()
            return false
        }

        lockChannel = channel
        fileLock = acquired
        startWakeupServer()
        return true
    }

    /** Release the socket and OS file lock. Must be called before launching an update installer. */
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { serverSocket?.close() }
        serverSocket = null
        listenerThread?.interrupt()
        listenerThread = null
        runCatching { Files.deleteIfExists(endpointFile) }
        runCatching { fileLock?.release() }
        fileLock = null
        runCatching { lockChannel?.close() }
        lockChannel = null
    }

    private fun startWakeupServer() {
        val nonce = generateNonce()
        val server = try {
            ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        } catch (t: Throwable) {
            log.warn("Не удалось открыть локальный сокет пробуждения: {}", t.message)
            return
        }
        serverSocket = server

        runCatching {
            val part = Files2.partFile(endpointFile)
            Files.writeString(part, "${server.localPort}:$nonce\n", StandardCharsets.UTF_8)
            Files2.atomicMove(part, endpointFile)
        }.onFailure {
            log.warn("Не удалось записать адрес пробуждения экземпляра: {}", it.message)
        }

        val thread = Thread({
            while (!closed.get() && !server.isClosed) {
                val client = try {
                    server.accept()
                } catch (_: Throwable) {
                    if (closed.get() || server.isClosed) break
                    continue
                }
                handleClient(client, nonce)
            }
        }, "lumen-instance-wakeup").apply {
            isDaemon = true
            start()
        }
        listenerThread = thread
    }

    private fun handleClient(client: Socket, expectedNonce: String) {
        runCatching {
            client.use { socket ->
                socket.soTimeout = SOCKET_TIMEOUT_MS
                val line = readBoundedLine(socket.getInputStream(), MAX_WAKE_LINE_BYTES)?.trim() ?: return
                if (Hashes.constantTimeEquals(line, "WAKE $expectedNonce")) {
                    log.info("Получен сигнал активации от повторного запуска — разворачиваем окно.")
                    runCatching { onActivateCallback?.invoke() }
                    OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8).use { writer ->
                        writer.write("OK\n")
                        writer.flush()
                    }
                }
            }
        }
    }

    private fun signalPrimaryInstance(): Boolean {
        val descriptor = runCatching {
            if (Files.isRegularFile(endpointFile) && Files.size(endpointFile) <= MAX_WAKE_LINE_BYTES) {
                Files.readString(endpointFile, StandardCharsets.UTF_8).trim()
            } else {
                null
            }
        }.getOrNull() ?: return false

        val separator = descriptor.indexOf(':')
        if (separator <= 0) return false
        val port = descriptor.substring(0, separator).toIntOrNull()?.takeIf { it in 1..65535 } ?: return false
        val nonce = descriptor.substring(separator + 1).trim()
        if (nonce.isEmpty() || nonce.length > 128) return false

        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = SOCKET_TIMEOUT_MS
                val writer = OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8)
                writer.write("WAKE $nonce\n")
                writer.flush()
                val reply = readBoundedLine(socket.getInputStream(), MAX_WAKE_LINE_BYTES)?.trim()
                reply == "OK"
            }
        }.onFailure {
            log.debug("Не удалось отправить сигнал существующему экземпляру: {}", it.message)
        }.getOrDefault(false)
    }

    /**
     * Read a single newline-terminated UTF-8 line with a hard byte ceiling so a hostile local
     * process cannot exhaust heap by streaming gigabytes without a newline.
     */
    private fun readBoundedLine(input: InputStream, maxBytes: Int): String? {
        val out = ByteArrayOutputStream(minOf(maxBytes, 128))
        while (true) {
            val b = input.read()
            if (b < 0) break
            if (b == '\n'.code) break
            if (b == '\r'.code) continue
            if (out.size() >= maxBytes) return null
            out.write(b)
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }

    private fun generateNonce(): String {
        val bytes = ByteArray(18)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private companion object {
        const val LOCK_FILE_NAME = "lumen.lock"
        const val ENDPOINT_FILE_NAME = "lumen.instance"
        const val CONNECT_TIMEOUT_MS = 1_500
        const val SOCKET_TIMEOUT_MS = 1_500
        const val MAX_WAKE_LINE_BYTES = 256
    }
}
