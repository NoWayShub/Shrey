package com.shrey.downloader.core.engine

import com.shrey.downloader.core.utilities.Formatters
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks active host-side HTTP 429 rate-limit cooldown windows in memory so Shrey respects
 * host Retry-After hints / bounded exponential backoff and prevents retry storms across
 * extraction, collection pagination, downloads, and best-effort audio subtitle lookups.
 */
object HostRateLimitTracker {

    private const val MIN_BACKOFF_SECONDS = 30L
    private const val MAX_BACKOFF_SECONDS = 300L
    private const val MAX_RETRY_AFTER_SECONDS = 600L
    private const val CONSECUTIVE_WINDOW_MS = 15L * 60L * 1000L

    private data class HostState(
        val blockedUntilMillis: Long,
        val consecutiveHits: Int
    )

    private val hostStates = ConcurrentHashMap<String, HostState>()

    @Volatile
    internal var clockMillis: () -> Long = { System.currentTimeMillis() }

    fun normalizeHostKey(urlOrHost: String?): String {
        val raw = urlOrHost?.trim().orEmpty()
        if (raw.isBlank()) return "unknown"
        val host = if (raw.contains("://")) {
            Formatters.extractSafeHost(raw)
        } else {
            raw.lowercase(Locale.ROOT)
        }
        return when {
            host == "youtu.be" ||
                host == "youtube.com" ||
                host.endsWith(".youtube.com") ||
                host == "googlevideo.com" ||
                host.endsWith(".googlevideo.com") -> "youtube.com"
            else -> host.removePrefix("www.").removePrefix("m.")
        }
    }

    fun remainingCooldownSeconds(urlOrHost: String?): Long {
        val key = normalizeHostKey(urlOrHost)
        val state = hostStates[key] ?: return 0L
        val remainingMs = state.blockedUntilMillis - clockMillis()
        if (remainingMs <= 0L) return 0L
        return ((remainingMs + 999L) / 1000L).coerceAtLeast(1L)
    }

    fun recordRateLimit(urlOrHost: String?, retryAfterSeconds: Long? = null): Long {
        val key = normalizeHostKey(urlOrHost)
        val now = clockMillis()
        var appliedSeconds = MIN_BACKOFF_SECONDS
        hostStates.compute(key) { _, existing ->
            val priorHits = if (existing != null && now - existing.blockedUntilMillis < CONSECUTIVE_WINDOW_MS) {
                existing.consecutiveHits
            } else {
                0
            }
            val nextHits = (priorHits + 1).coerceAtMost(5)
            val exponential = (MIN_BACKOFF_SECONDS shl (nextHits - 1).coerceAtMost(4))
                .coerceAtMost(MAX_BACKOFF_SECONDS)
            appliedSeconds = retryAfterSeconds
                ?.coerceIn(5L, MAX_RETRY_AFTER_SECONDS)
                ?: exponential
            HostState(
                blockedUntilMillis = now + appliedSeconds * 1000L,
                consecutiveHits = nextHits
            )
        }
        return appliedSeconds
    }

    fun recordSuccess(urlOrHost: String?) {
        val key = normalizeHostKey(urlOrHost)
        hostStates.remove(key)
    }

    internal fun clearAllForTest() {
        hostStates.clear()
    }
}
