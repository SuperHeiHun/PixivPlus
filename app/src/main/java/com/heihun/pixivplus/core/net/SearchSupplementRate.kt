package com.heihun.pixivplus.core.net

/** User-configured minimum spacing for automatic continuation requests. */
internal object SearchSupplementRate {
    const val SECONDS = "seconds"
    const val MINUTES = "minutes"
    const val PER_SECOND = "per_second"

    fun normalizeUnit(unit: String): String = when (unit) {
        MINUTES -> MINUTES
        PER_SECOND -> PER_SECOND
        else -> SECONDS
    }

    fun normalizeAmount(value: String, unit: String): String {
        val max = when (normalizeUnit(unit)) {
            MINUTES -> 60L
            PER_SECOND -> 10L
            else -> 3600L
        }
        return (value.trim().toLongOrNull() ?: 1L).coerceIn(1L, max).toString()
    }

    fun intervalMillis(value: String, unit: String): Long {
        val normalizedUnit = normalizeUnit(unit)
        val amount = normalizeAmount(value, normalizedUnit).toLong()
        return when (normalizedUnit) {
            MINUTES -> amount * 60_000L
            PER_SECOND -> (1_000L + amount - 1L) / amount
            else -> amount * 1_000L
        }
    }

    fun mayWaitForPermit(remainingMillis: Long, maximumWaitMillis: Long = 1_500L): Boolean =
        remainingMillis in 1..maximumWaitMillis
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
                val remainingMillis = (waitNanos + 999_999L) / 1_000_000L
                if (!SearchSupplementRate.mayWaitForPermit(remainingMillis)) return@synchronized -1L
                remainingMillis
            }
            if (waitMillis < 0L) return false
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
