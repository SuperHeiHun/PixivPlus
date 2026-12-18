package com.heihun.pixivplus.core.net

/** User-configured minimum spacing for automatic continuation requests. */
internal object SearchSupplementRate {
    const val SECONDS = "seconds"
    /** Legacy persisted value; no longer offered in settings. Converted to seconds in the editor. */
    const val LEGACY_MINUTES = "minutes"
    const val PER_SECOND = "per_second"

    fun normalizeUnit(unit: String): String = when (unit) {
        LEGACY_MINUTES -> LEGACY_MINUTES
        PER_SECOND -> PER_SECOND
        else -> SECONDS
    }

    fun normalizeAmount(value: String, unit: String): String {
        val max = when (normalizeUnit(unit)) {
            LEGACY_MINUTES -> 60L
            PER_SECOND -> 10L
            else -> 3600L
        }
        return (value.trim().toLongOrNull() ?: 1L).coerceIn(1L, max).toString()
    }

    fun editorUnit(unit: String): String = if (normalizeUnit(unit) == PER_SECOND) PER_SECOND else SECONDS

    fun editorAmount(value: String, unit: String): String = if (normalizeUnit(unit) == LEGACY_MINUTES)
        (intervalMillis(value, unit) / 1_000L).toString() else normalizeAmount(value, unit)

    fun intervalMillis(value: String, unit: String): Long {
        val normalizedUnit = normalizeUnit(unit)
        val amount = normalizeAmount(value, normalizedUnit).toLong()
        return when (normalizedUnit) {
            LEGACY_MINUTES -> amount * 60_000L
            PER_SECOND -> (1_000L + amount - 1L) / amount
            else -> amount * 1_000L
        }
    }

}

/** Process-wide limiter; simultaneous searches share the same minimum interval. */
internal object SearchSupplementRateLimiter {
    @Volatile var intervalMillis: Long = 1_000L
    private val lock = Any()
    private var lastStartedNanos = 0L

    fun acquirePermit(): Boolean {
        while (true) {
            val waitMillis = synchronized(lock) {
                val now = System.nanoTime()
                val waitNanos = intervalMillis * 1_000_000L - (now - lastStartedNanos)
                if (waitNanos <= 0L) {
                    lastStartedNanos = now
                    return@synchronized 0L
                }
                (waitNanos + 999_999L) / 1_000_000L
            }
            if (waitMillis == 0L) return true
            try {
                Thread.sleep(waitMillis)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
    }
}
