package com.github.damontecres.wholphin.services.directvod

import java.util.concurrent.TimeUnit

/**
 * Fork-only (GooseFlix #1822 / #1813 Phase 1 polish): non-sensitive monotonic startup timing
 * recorder for Direct TorBox VOD sessions.
 *
 * Intentionally decoupled from Jellyfin SDK types (zero `org.jellyfin.sdk.*` imports) and uses a
 * monotonic clock (`System.nanoTime()` by default, injectable for deterministic unit tests) so
 * timings are unaffected by wall-clock shifts and work cleanly on both Android and JVM tests.
 *
 * Security invariant: records strictly numeric durations and booleans — never URLs, tokens, or keys.
 */
class DirectVodStartupMetrics(
    private val clockMs: () -> Long = DEFAULT_MONOTONIC_CLOCK,
) {
    private val lock = Any()
    private val playStartMs: Long = clockMs()
    private var resolveStartMs: Long? = null
    private var prepareStartMs: Long? = null

    @Volatile
    var playbackInfoSkipped: Boolean = false
        private set

    @Volatile
    var preResolveMs: Long = 0L
        private set

    @Volatile
    var resolveMs: Long = 0L
        private set

    @Volatile
    var prepareToReadyMs: Long? = null
        private set

    @Volatile
    var prepareToFirstFrameMs: Long? = null
        private set

    @Volatile
    var totalToReadyMs: Long? = null
        private set

    @Volatile
    var totalToFirstFrameMs: Long? = null
        private set

    fun markResolveStart() {
        synchronized(lock) {
            val now = clockMs()
            preResolveMs = (now - playStartMs).coerceAtLeast(0L)
            resolveStartMs = now
        }
    }

    fun markResolveEnd(playbackInfoSkipped: Boolean) {
        synchronized(lock) {
            val now = clockMs()
            this.playbackInfoSkipped = playbackInfoSkipped
            val started = resolveStartMs ?: playStartMs
            resolveMs = (now - started).coerceAtLeast(0L)
        }
    }

    fun markPrepareStart() {
        synchronized(lock) {
            if (prepareStartMs == null) {
                prepareStartMs = clockMs()
            }
        }
    }

    /**
     * Records Media3 reaching `STATE_READY` (first call wins). Returns `prepareToReadyMs` if recorded.
     */
    fun markReady(): Long? =
        synchronized(lock) {
            if (prepareToReadyMs != null) return@synchronized prepareToReadyMs
            val now = clockMs()
            val prep = prepareStartMs ?: playStartMs
            val delta = (now - prep).coerceAtLeast(0L)
            prepareToReadyMs = delta
            totalToReadyMs = (now - playStartMs).coerceAtLeast(0L)
            delta
        }

    /**
     * Records the first rendered video frame (first call wins). Returns `prepareToFirstFrameMs` if recorded.
     */
    fun markFirstFrame(): Long? =
        synchronized(lock) {
            if (prepareToFirstFrameMs != null) return@synchronized prepareToFirstFrameMs
            val now = clockMs()
            val prep = prepareStartMs ?: playStartMs
            val delta = (now - prep).coerceAtLeast(0L)
            prepareToFirstFrameMs = delta
            totalToFirstFrameMs = (now - playStartMs).coerceAtLeast(0L)
            delta
        }

    /**
     * Compact, strictly non-sensitive timing summary safe for `DirectVodTelemetryRequest.reason`
     * (guaranteed <= 120 chars, zero URLs/tokens/keys).
     */
    fun toTelemetryReason(): String =
        synchronized(lock) {
            buildString {
                append("pb_info=")
                append(if (playbackInfoSkipped) "skipped" else "fetched")
                append(" pre_ms=").append(preResolveMs)
                append(" resolve_ms=").append(resolveMs)
                prepareToReadyMs?.let { append(" ready_ms=").append(it) }
                prepareToFirstFrameMs?.let { append(" ff_ms=").append(it) }
            }
        }

    /**
     * Non-sensitive Timber/PlaybackTimeline log line (zero URLs/tokens/keys).
     */
    fun toLogSummary(itemId: String): String =
        synchronized(lock) {
            "DirectVod startup timing: itemId=$itemId playbackInfoSkipped=$playbackInfoSkipped " +
                "preResolveMs=$preResolveMs resolveMs=$resolveMs " +
                "prepareToReadyMs=${prepareToReadyMs ?: -1L} " +
                "prepareToFirstFrameMs=${prepareToFirstFrameMs ?: -1L} " +
                "totalToReadyMs=${totalToReadyMs ?: -1L} " +
                "totalToFirstFrameMs=${totalToFirstFrameMs ?: -1L}"
        }

    override fun toString(): String = toTelemetryReason()

    companion object {
        val DEFAULT_MONOTONIC_CLOCK: () -> Long = {
            TimeUnit.NANOSECONDS.toMillis(System.nanoTime())
        }
    }
}
