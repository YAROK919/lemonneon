package com.lumen.launcher.rpc

import com.lumen.launcher.util.Log

/**
 * Lightweight, non-blocking facade over [DiscordRpc] for Windows Named Pipe IPC.
 *
 * Manages client-ID changes, applies a short backoff after failed pipe probes so tab navigation
 * stays instantaneous when Discord is not running, and swallows every error silently.
 */
class DiscordRpcService(
    private val clientIdProvider: () -> String,
    private val rpcFactory: (String) -> DiscordRpc = { id -> DiscordRpc(id) },
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val retryBackoffMs: Long = DEFAULT_RETRY_BACKOFF_MS,
) : AutoCloseable {
    private val log = Log.get("DiscordRpcService")
    private val lock = Any()

    private var activeClientId: String = ""
    private var activeRpc: DiscordRpc? = null
    private var nextProbeAllowedAtMs: Long = 0L

    /** Clear the probe backoff after the user changes the Client ID or toggles presence on. */
    fun resetBackoff() {
        synchronized(lock) {
            nextProbeAllowedAtMs = 0L
        }
    }

    /** Publish menu/navigation presence while the launcher is idle. */
    fun updateMenuPresence(
        details: String,
        state: String? = null,
        largeImageText: String = "Lumen Launcher",
    ): Boolean = sendActivity(
        details = details,
        state = state,
        startTimestampMs = null,
        largeImageText = largeImageText,
    )

    /** Publish active game session presence with an elapsed session timer. */
    fun updateGamePresence(
        details: String,
        state: String?,
        startedAtEpochMs: Long,
        largeImageText: String = "Lumen Launcher",
    ): Boolean = sendActivity(
        details = details,
        state = state,
        startTimestampMs = startedAtEpochMs,
        largeImageText = largeImageText,
    )

    /** Clear presence when disabled or exiting a game. */
    fun clear() {
        synchronized(lock) {
            runCatching { activeRpc?.clearActivity() }
        }
    }

    /** Close the named pipe and release the reader thread. */
    override fun close() {
        synchronized(lock) {
            runCatching { activeRpc?.clearActivity() }
            runCatching { activeRpc?.close() }
            activeRpc = null
            activeClientId = ""
            nextProbeAllowedAtMs = 0L
        }
    }

    private fun sendActivity(
        details: String,
        state: String?,
        startTimestampMs: Long?,
        largeImageText: String,
    ): Boolean {
        val rpc = ensureConnected() ?: return false
        return runCatching {
            rpc.setActivity(
                state = state,
                details = details,
                startTimestamp = startTimestampMs,
                largeImageKey = null,
                largeImageText = largeImageText,
            )
        }.onFailure { err ->
            log.debug("Discord RPC activity send skipped: {}", err.message)
        }.getOrDefault(false)
    }

    private fun ensureConnected(): DiscordRpc? = synchronized(lock) {
        val clientId = clientIdProvider().trim()
        if (!isDiscordApplicationId(clientId)) {
            if (activeRpc != null) {
                runCatching { activeRpc?.close() }
                activeRpc = null
                activeClientId = ""
            }
            return@synchronized null
        }

        if (clientId != activeClientId) {
            runCatching { activeRpc?.close() }
            activeRpc = null
            activeClientId = clientId
            nextProbeAllowedAtMs = 0L
        }

        val now = clockMs()
        if (activeRpc == null && now < nextProbeAllowedAtMs) {
            return@synchronized null
        }

        val rpc = activeRpc ?: rpcFactory(clientId).also { activeRpc = it }
        val connected = runCatching { rpc.connect() }.getOrDefault(false)
        if (!connected) {
            runCatching { rpc.close() }
            activeRpc = null
            nextProbeAllowedAtMs = now + retryBackoffMs
            return@synchronized null
        }
        nextProbeAllowedAtMs = 0L
        rpc
    }

    companion object {
        const val DEFAULT_RETRY_BACKOFF_MS: Long = 15_000L
    }
}
