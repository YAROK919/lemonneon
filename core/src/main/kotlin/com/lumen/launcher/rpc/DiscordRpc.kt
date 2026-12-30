package com.lumen.launcher.rpc

import com.lumen.launcher.util.Log
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Discord Rich Presence over the local IPC protocol. No SDK, no extra dependency.
 *
 * Discord on Windows exposes a Win32 named pipe for each running client instance at
 * `\\.\pipe\discord-ipc-0` through `\\.\pipe\discord-ipc-9`. The launcher probes them in order,
 * takes the first one it can open, performs the handshake, and from then on speaks a trivial
 * framed protocol:
 *
 * ```
 * +--------+--------+--------+--------+----------------+
 * | op (int32, little-endian)  | length (int32, LE)  | JSON (UTF-8) |
 * +------------------------+------------------------+--------------+
 * ```
 *
 * Opcodes: `0` HANDSHAKE, `1` FRAME, `2` CLOSE, `3` PING, `4` PONG. Discord sends PINGs on an
 * idle pipe; a reader thread answers each with a PONG carrying the same payload, because an
 * unanswered ping makes the client drop the connection after roughly a minute.
 *
 * Failure policy, from the requirements: **Discord being absent is the normal case.** Not one
 * of these methods throws, and not one reports an error to the user. A machine without Discord
 * installed simply gets no presence and a debug line in the log. Nothing here touches the
 * network — the pipe is the whole transport.
 *
 * Threading: [connect] runs on the calling thread but every blocking operation is bounded
 * (2 s per pipe probe, 2 s for the handshake). The reader runs on its own daemon thread and
 * writes are serialised by a lock, so frames never interleave.
 */
class DiscordRpc(private val clientId: String) {

    private val log = Log.get("DiscordRpc")

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    /** Serialises writes so two activities can never interleave on the wire. */
    private val writeLock = Any()

    /** Serialises reads; a blocking read never holds [writeLock], so writers always progress. */
    private val readLock = Any()

    private val running = AtomicBoolean(false)

    private var pipe: RandomAccessFile? = null

    private var reader: Thread? = null

    /**
     * Open the first available Discord pipe and handshake.
     *
     * @return `true` when a pipe was opened and the handshake was written; `false` otherwise.
     *   A `true` result means Discord is listening — it does not mean Discord accepted the
     *   client id, which only a later error frame would reveal.
     */
    fun connect(): Boolean {
        if (clientId.isBlank()) {
            log.debug("Discord RPC skipped: no client id configured.")
            return false
        }
        if (running.get()) return true

        val opened = openPipe() ?: run {
            log.debug("Discord RPC unavailable: no discord-ipc pipe is listening.")
            return false
        }

        return try {
            // `pipe` must be published *before* the handshake: `guardedWrite` writes through
            // that field, so assigning it afterwards made the very first frame throw
            // "Discord pipe is not open" and every connect failed on the spot.
            pipe = opened
            writeWithTimeout(encodeHandshakeFrame(clientId), CONNECT_TIMEOUT_MS)
            running.set(true)
            startReader()
            log.debug("Discord RPC connected.")
            true
        } catch (t: Throwable) {
            log.debug("Discord RPC handshake failed: {}", describe(t))
            pipe = null
            closeQuietly(opened)
            false
        }
    }

    /**
     * Publish an activity.
     *
     * Every parameter is optional: a caller that knows only that Minecraft is running passes
     * [details] and [state] alone. [startTimestamp] is epoch milliseconds and drives Discord's
     * own "elapsed" counter, which is why it is sent as a timestamp rather than a duration.
     *
     * @return `true` when the frame was written to a live pipe.
     */
    fun setActivity(
        state: String?,
        details: String?,
        startTimestamp: Long?,
        largeImageKey: String?,
        largeImageText: String?,
    ): Boolean {
        if (!running.get()) return false

        val startSeconds = startTimestamp?.let { normalizeStartEpochSeconds(it) }
        val payload = encodeActivityFrame(
            pid = currentPid(),
            state = state,
            details = details,
            startTimestamp = startSeconds,
            largeImageKey = largeImageKey,
            largeImageText = largeImageText,
            nonce = newNonce(),
        )
        return try {
            guardedWriteRaw(payload)
            true
        } catch (t: Throwable) {
            log.debug("Discord RPC setActivity failed: {}", describe(t))
            disconnect()
            false
        }
    }

    /** Clear the presence. Best effort; a dead pipe is not an error. */
    fun clearActivity() {
        if (!running.get()) return
        val payload = ActivityFrame(
            cmd = "SET_ACTIVITY",
            args = ActivityArgs(pid = currentPid(), activity = null),
            nonce = newNonce(),
        )
        val body = runCatching { json.encodeToString(ActivityFrame.serializer(), payload) }.getOrNull() ?: return
        try {
            guardedWrite(opFrame, body)
        } catch (t: Throwable) {
            log.debug("Discord RPC clearActivity failed: {}", describe(t))
            disconnect()
        }
    }

    /** Close the pipe and stop the reader. Idempotent. */
    fun close() {
        disconnect()
    }

    // ------------------------------------------------------------------
    // Pipe plumbing
    // ------------------------------------------------------------------

    /**
     * Probe `discord-ipc-0` .. `discord-ipc-9` in order.
     *
     * Opening is attempted for read/write; a pipe that does not exist throws immediately on
     * Windows, which is what makes the absent case cheap. Some Discord builds hold a stale
     * pipe open without answering, so the whole probe is bounded by a watchdog thread: if the
     * open hangs, we abandon it rather than stall the caller.
     */
    private fun openPipe(): RandomAccessFile? {
        for (index in 0..9) {
            val path = "\\\\.\\pipe\\discord-ipc-$index"
            val handle = tryOpen(path)
            if (handle != null) return handle
        }
        return null
    }

    private fun tryOpen(path: String): RandomAccessFile? {
        var result: RandomAccessFile? = null
        val abandoned = AtomicBoolean(false)
        // `thread(start = true)` starts immediately; calling `.start()` again threw IllegalThreadStateException.
        val opener = thread(start = true, isDaemon = true, name = "lumen-discord-open") {
            val handle = try {
                RandomAccessFile(path, "rw")
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
            if (abandoned.get()) {
                closeQuietly(handle)
            } else {
                result = handle
            }
        }
        opener.join(CONNECT_TIMEOUT_MS)
        if (opener.isAlive) {
            // The open is wedged on a broken or foreign pipe; mark abandoned so it closes if it ever unblocks.
            abandoned.set(true)
            log.debug("Discord pipe {} did not open within {} ms.", path, CONNECT_TIMEOUT_MS)
            return null
        }
        return result
    }

    /**
     * Write a frame on a watchdog thread so a broken or non-Discord named pipe cannot freeze
     * the caller indefinitely during handshake.
     */
    private fun writeWithTimeout(frame: ByteArray, timeoutMs: Long) {
        var failure: Throwable? = null
        val writer = thread(start = true, isDaemon = true, name = "lumen-discord-handshake") {
            try {
                guardedWriteRaw(frame)
            } catch (t: Throwable) {
                failure = t
            }
        }
        writer.join(timeoutMs)
        if (writer.isAlive) {
            closeQuietly(pipe)
            throw IOException("Discord RPC write timed out after $timeoutMs ms.")
        }
        failure?.let { throw it }
    }

    /**
     * Write one frame, flushing so Discord sees it immediately.
     *
     * Takes only [writeLock]: the reader may be parked inside `read()` holding [readLock] for
     * as long as the pipe is idle, and a shared lock would block every activity update behind
     * it. `RandomAccessFile` keeps separate file pointers for reads and writes, so concurrent
     * access is safe.
     */
    private fun guardedWrite(op: Int, body: String) {
        guardedWriteRaw(encodeFrame(op, body))
    }

    private fun guardedWriteRaw(frame: ByteArray) {
        val stream = pipe ?: throw IOException("Discord pipe is not open")
        synchronized(writeLock) {
            stream.write(frame)
        }
    }

    private fun startReader() {
        val thread = thread(isDaemon = true, name = "lumen-discord-reader") { readLoop() }
        reader = thread
    }

    /**
     * Read frames until the pipe closes. PINGs are answered, ERROR frames are logged, and
     * everything else is ignored — the launcher never needs a response body.
     */
    private fun readLoop() {
        try {
            while (running.get()) {
                val (op, payload) = readFrame() ?: break
                when (op) {
                    opPing -> runCatching { guardedWrite(opPong, payload) }
                    opClose -> {
                        log.debug("Discord closed the RPC connection.")
                        break
                    }
                    opFrame -> handleFrame(payload)
                    else -> Unit
                }
            }
        } catch (t: Throwable) {
            if (running.get()) log.debug("Discord RPC reader stopped: {}", describe(t))
        } finally {
            running.set(false)
        }
    }

    /**
     * Discord reports failures (bad client id, unknown command) as an error frame.
     *
     * Logged at `warn`, not `debug`: this is the only signal that explains why presence never
     * appears, and an invalid application id produces exactly one such frame.
     */
    private fun handleFrame(payload: String) {
        if (!payload.contains("\"ev\":\"ERROR\"")) return
        log.warn(
            "Discord RPC отклонил запрос (проверьте Application ID): {}",
            payload.take(240),
        )
    }

    /** Read exactly one frame, blocking. Returns `null` on a clean EOF or malformed header. */
    private fun readFrame(): Pair<Int, String>? {
        val stream = pipe ?: return null
        val header = ByteArray(HEADER_SIZE)
        synchronized(readLock) {
            var offset = 0
            while (offset < HEADER_SIZE) {
                val read = stream.read(header, offset, HEADER_SIZE - offset)
                if (read <= 0) return null
                offset += read
            }
        }

        val op = decodeOp(header)
        val length = decodeLength(header)
        if (length < 0 || length > MAX_FRAME) {
            log.debug("Discord RPC frame with unusable length {} ignored.", length)
            return null
        }

        val payload = ByteArray(length)
        synchronized(readLock) {
            var offset = 0
            while (offset < length) {
                val read = stream.read(payload, offset, length - offset)
                if (read <= 0) return null
                offset += read
            }
        }
        return op to String(payload, StandardCharsets.UTF_8)
    }

    private fun disconnect() {
        running.set(false)
        val stream = pipe
        pipe = null
        closeQuietly(stream)
        reader = null
    }

    private fun closeQuietly(stream: RandomAccessFile?) {
        if (stream == null) return
        // Closing the handle makes a reader parked in read() throw, which is how the reader
        // thread is unblocked on shutdown.
        runCatching { stream.close() }
    }

    private fun currentPid(): Long = ProcessHandle.current().pid()

    private fun newNonce(): String = "lumen-${currentPid()}-${System.nanoTime()}"

    private fun escape(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun describe(t: Throwable): String =
        t.message?.takeIf { it.isNotBlank() } ?: t::class.java.simpleName

    // ------------------------------------------------------------------
    // Frame codec
    // ------------------------------------------------------------------

    companion object {

        const val opHandshake = 0
        const val opFrame = 1
        const val opClose = 2
        const val opPing = 3
        const val opPong = 4

        /** 4-byte opcode + 4-byte length. */
        const val HEADER_SIZE = 8

        /** Sanity bound on an incoming frame; Discord's real payloads are a few hundred bytes. */
        const val MAX_FRAME = 256 * 1024

        /** Per-pipe probe budget. Nine dead pipes cost at most nine seconds once, never again. */
        const val CONNECT_TIMEOUT_MS = 2_000L

        internal val wireJson = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

        /** Normalize epoch milliseconds to epoch seconds expected by Discord's IPC client. */
        internal fun normalizeStartEpochSeconds(raw: Long): Long =
            if (raw > 100_000_000_000L) raw / 1000L else raw

        /** Encode an `op=0` HANDSHAKE binary frame. */
        fun encodeHandshakeFrame(clientId: String): ByteArray {
            val escaped = clientId.replace("\\", "\\\\").replace("\"", "\\\"")
            return encodeFrame(opHandshake, """{"v":1,"client_id":"$escaped"}""")
        }

        /** Encode an `op=1` `SET_ACTIVITY` binary frame. */
        fun encodeActivityFrame(
            pid: Long,
            state: String?,
            details: String?,
            startTimestamp: Long?,
            largeImageKey: String? = null,
            largeImageText: String? = null,
            nonce: String = "nonce-1",
        ): ByteArray {
            val activity = Activity(
                state = state?.takeIf { it.isNotBlank() },
                details = details?.takeIf { it.isNotBlank() },
                timestamps = startTimestamp?.let { Timestamps(start = normalizeStartEpochSeconds(it)) },
                assets = if (largeImageKey.isNullOrBlank() && largeImageText.isNullOrBlank()) {
                    null
                } else {
                    Assets(
                        largeImage = largeImageKey?.takeIf { it.isNotBlank() },
                        largeText = largeImageText?.takeIf { it.isNotBlank() },
                    )
                },
            )
            val payload = ActivityFrame(
                cmd = "SET_ACTIVITY",
                args = ActivityArgs(pid = pid, activity = activity),
                nonce = nonce,
            )
            val body = wireJson.encodeToString(ActivityFrame.serializer(), payload)
            return encodeFrame(opFrame, body)
        }

        /**
         * Encode a frame: little-endian int32 opcode, little-endian int32 payload length, then
         * the UTF-8 payload. Exposed as `internal` so the byte order is pinned by a unit test
         * rather than by inspection.
         */
        internal fun encodeFrame(op: Int, payload: String): ByteArray {
            val bytes = payload.toByteArray(StandardCharsets.UTF_8)
            val buffer = ByteBuffer.allocate(HEADER_SIZE + bytes.size).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(op)
            buffer.putInt(bytes.size)
            buffer.put(bytes)
            return buffer.array()
        }

        /** Decode a complete frame into `(opcode, jsonPayload)`. */
        fun decodeFrame(frame: ByteArray): Pair<Int, String> {
            require(frame.size >= HEADER_SIZE) { "Frame shorter than 8-byte header." }
            val op = decodeOp(frame)
            val length = decodeLength(frame)
            require(length in 0..MAX_FRAME && HEADER_SIZE + length <= frame.size) {
                "Frame length out of bounds."
            }
            return op to String(frame, HEADER_SIZE, length, StandardCharsets.UTF_8)
        }

        /** Decode the 8-byte header a reader would see; used by tests and the read loop. */
        internal fun decodeOp(header: ByteArray): Int =
            ByteBuffer.wrap(header, 0, HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN).int

        internal fun decodeLength(header: ByteArray): Int =
            ByteBuffer.wrap(header, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
    }
}

// ---------------------------------------------------------------------------
// Wire payloads
// ---------------------------------------------------------------------------

/**
 * `SET_ACTIVITY` command frame. `nonce` is required by current Discord clients; a duplicate
 * nonce silently drops the update.
 */
@Serializable
private data class ActivityFrame(
    val cmd: String,
    val args: ActivityArgs,
    val nonce: String,
)

@Serializable
private data class ActivityArgs(
    val pid: Long,
    val activity: Activity? = null,
)

@Serializable
private data class Activity(
    val state: String? = null,
    val details: String? = null,
    val timestamps: Timestamps? = null,
    val assets: Assets? = null,
)

@Serializable
private data class Timestamps(val start: Long)

@Serializable
private data class Assets(
    @SerialName("large_image") val largeImage: String? = null,
    @SerialName("large_text") val largeText: String? = null,
)

// ---------------------------------------------------------------------------
// Presence text
// ---------------------------------------------------------------------------

/**
 * Builds the two lines Discord shows under the Lumen entry.
 *
 * Discord renders `details` as the bold first line and `state` as the second. Both are Russian,
 * because the launcher's entire interface is Russian and a half-translated presence reads worse
 * than no presence at all.
 */
/**
 * A Discord application id is a snowflake: 17 to 20 decimal digits, nothing else.
 *
 * This lives in `:core` rather than beside the settings field so it can be unit-tested, and it
 * is applied on the *read* path for a reason: the field saves on every keystroke, so typing an
 * id by hand stores `1`, `15`, `157` … along the way. Without this guard the next launch would
 * read a truncated value and offer it to Discord, silently discarding what the user typed.
 * Anything that is not a whole snowflake falls through to the built-in id.
 *
 * @return `true` when [value] is a plausible application id.
 */
fun isDiscordApplicationId(value: String): Boolean {
    val trimmed = value.trim()
    return trimmed.length in 17..20 && trimmed.all { it.isDigit() }
}

object DiscordPresence {

    /**
     * Format in-game Rich Presence lines. Preserves the historical Russian defaults expected by
     * existing tests while letting callers pass localized overrides.
     */
    fun describe(
        instanceName: String?,
        gameVersion: String?,
        loader: String?,
        detailsOverride: String? = null,
        stateOverride: String? = null,
    ): Pair<String, String> {
        val details = detailsOverride?.takeIf { it.isNotBlank() } ?: "Играет в Minecraft"
        val state = stateOverride?.takeIf { it.isNotBlank() } ?: run {
            val base = when {
                instanceName.isNullOrBlank() -> "В лаунчере"
                else -> "Сборка: ${instanceName.trim()}"
            }
            val versionLine = buildString {
                val version = gameVersion?.trim().orEmpty()
                val loaderName = loader?.trim().orEmpty()
                if (version.isNotEmpty()) append(version)
                if (loaderName.isNotEmpty()) {
                    if (isNotEmpty()) append(" · ")
                    append(loaderName)
                }
            }
            if (versionLine.isEmpty()) base else "$base · $versionLine"
        }
        return details to state
    }

    /** Idle presence while browsing the launcher menu. */
    fun idle(
        activity: String? = null,
        detailsOverride: String? = null,
    ): Pair<String, String> {
        val details = detailsOverride?.takeIf { it.isNotBlank() } ?: "Lumen Launcher"
        val state = activity?.trim()?.takeIf { it.isNotEmpty() } ?: "Выбирает сборку"
        return details to state
    }
}