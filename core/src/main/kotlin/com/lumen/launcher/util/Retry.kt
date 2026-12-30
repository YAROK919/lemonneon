package com.lumen.launcher.util

import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.coroutineScope
import kotlin.coroutines.coroutineContext

/**
 * Exponential-backoff-with-jitter retry, used by the HTTP client and the downloader.
 *
 * The requirements demand retries on the network layer; doing it here keeps every call site
 * to a single `retry(attempts = 3) { ... }`.
 */
object Retry {

    private const val DEFAULT_DELAY_MS = 500L
    private const val DEFAULT_MAX_DELAY_MS = 8_000L

    /**
     * Retries [block] until it succeeds or [attempts] is exhausted.
     * Only exceptions matching [shouldRetry] trigger another attempt; anything else rethrows.
     */
    suspend fun <T> retry(
        attempts: Int = 3,
        initialDelayMs: Long = DEFAULT_DELAY_MS,
        maxDelayMs: Long = DEFAULT_MAX_DELAY_MS,
        onError: ((Throwable, Int) -> Unit)? = null,
        shouldRetry: (Throwable) -> Boolean = { true },
        block: suspend () -> T,
    ): T {
        var delayMs = initialDelayMs
        repeat(attempts - 1) { attempt ->
            try {
                return block()
            } catch (t: CanceledException) {
                throw t
            } catch (t: Throwable) {
                if (!shouldRetry(t)) throw t
                onError?.invoke(t, attempt + 1)
                delay(jitter(delayMs))
                delayMs = (delayMs * 2).coerceAtMost(maxDelayMs)
            }
        }
        // Final attempt: let whatever it throws through untouched.
        return block()
    }

    /**
     * Deterministic jitter without `Math.random()` (workflow scripts and reproducible
     * tests both benefit): spreads the delay in `[0, base]` using a cheap hash of the base.
     */
    fun jitter(base: Long): Long = ((base * 2654435761L) ushr 8 and 0x3FF) % (base + 1)

    class CanceledException(message: String) : RuntimeException(message)

    suspend fun checkCancellation() {
        if (!coroutineContext.isActive) throw kotlin.coroutines.cancellation.CancellationException("canceled")
    }
}