package com.lumen.launcher.launch

/** Hours and minutes breakdown for playtime badges and summary cards. */
data class PlaytimeParts(
    val hours: Long,
    val minutes: Long,
)

/** Pure session-duration and cumulative playtime math used by both launch recording and UI. */
object PlaytimeCalculator {

    private const val MILLIS_PER_MINUTE = 60_000L
    private const val MINUTES_PER_HOUR = 60L

    /** Clamp negative durations (e.g. wall-clock adjustments) to zero. */
    fun sessionDurationMs(startedAtMs: Long, finishedAtMs: Long): Long =
        (finishedAtMs - startedAtMs).coerceAtLeast(0L)

    /**
     * Convert milliseconds into whole hours and minutes.
     *
     * Any non-zero session shorter than a minute rounds up to `1m` so a real quick launch does
     * not look indistinguishable from zero recorded playtime.
     */
    fun toHoursAndMinutes(totalMs: Long): PlaytimeParts {
        val clamped = totalMs.coerceAtLeast(0L)
        if (clamped == 0L) return PlaytimeParts(0L, 0L)
        val totalMinutes = if (clamped < MILLIS_PER_MINUTE) 1L else clamped / MILLIS_PER_MINUTE
        return PlaytimeParts(
            hours = totalMinutes / MINUTES_PER_HOUR,
            minutes = totalMinutes % MINUTES_PER_HOUR,
        )
    }

    /** Sum persisted durations while ignoring negative values, optionally adding an active run. */
    fun sumDurationsMs(
        durationsMs: Iterable<Long>,
        activeStartedAtMs: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Long {
        var total = 0L
        for (duration in durationsMs) {
            if (duration > 0L) total += duration
        }
        if (activeStartedAtMs != null && activeStartedAtMs > 0L) {
            total += sessionDurationMs(activeStartedAtMs, nowMs)
        }
        return total
    }
}
