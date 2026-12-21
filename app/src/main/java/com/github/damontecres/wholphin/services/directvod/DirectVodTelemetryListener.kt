package com.github.damontecres.wholphin.services.directvod

import androidx.media3.common.Player
import com.github.damontecres.wholphin.util.WholphinDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Fork-only (GooseFlix #1817 / #1822): lightweight, fire-and-forget playback telemetry listener for
 * Direct TorBox VOD sessions. Emits `start`, throttled periodic `progress`, and `stop` events to
 * Scuffed (`POST /api/gooseflix/direct-vod/telemetry`) alongside Jellyfin's standard playback reporting.
 *
 * Throttling policy (#1822):
 * - Periodic and transient buffering `event=progress` POSTs are throttled to at most once every
 *   [progressThrottleMs] (default 20s) using a monotonic clock ([clockMs], injectable for tests).
 * - Lifecycle & explicit user transitions (`start`, `stop`, explicit play/pause, explicit seek/skip)
 *   emit immediately and reset the periodic throttle window.
 *
 * Intentionally decoupled from Jellyfin SDK types (zero `org.jellyfin.sdk.*` imports).
 * Never blocks playback and suppresses all network errors.
 */
class DirectVodTelemetryListener(
    private val client: GooseFlixDirectVodClient,
    private val config: DirectVodConfig,
    private val itemId: String,
    private val durationTicks: Long,
    private val player: Player,
    private val scope: CoroutineScope,
    private val progressIntervalMs: Long = PROGRESS_INTERVAL_MS,
    private val progressThrottleMs: Long = PROGRESS_THROTTLE_MS,
    private val clockMs: () -> Long = DirectVodStartupMetrics.DEFAULT_MONOTONIC_CLOCK,
    private val startupMetrics: DirectVodStartupMetrics? = null,
) : Player.Listener {
    private val started = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)
    private val firstFrameLogged = AtomicBoolean(false)
    private val lastKnownPlayWhenReady = AtomicBoolean(true)
    private val lastProgressEmitElapsedMs = AtomicLong(Long.MIN_VALUE)
    private val throttleLock = Any()
    private var progressJob: Job? = null

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (stopped.get()) return
        if (isPlaying) {
            if (started.compareAndSet(false, true)) {
                startupMetrics?.markReady()
                lastKnownPlayWhenReady.set(safePlayWhenReady(default = true))
                synchronized(throttleLock) {
                    lastProgressEmitElapsedMs.set(clockMs())
                }
                emit(
                    event = DirectVodTelemetryEvent.START,
                    positionTicks = currentPositionTicks(),
                    reason = startupMetrics?.toTelemetryReason(),
                )
                startProgressLoop()
                return
            }
        }
        if (started.get()) {
            val currentPlayWhenReady = safePlayWhenReady(default = lastKnownPlayWhenReady.get())
            val explicitPlayPause =
                lastKnownPlayWhenReady.getAndSet(currentPlayWhenReady) != currentPlayWhenReady
            emitProgress(
                positionTicks = currentPositionTicks(),
                immediate = explicitPlayPause,
            )
        }
    }

    override fun onPlayWhenReadyChanged(
        playWhenReady: Boolean,
        reason: Int,
    ) {
        if (stopped.get() || !started.get()) return
        val changed = lastKnownPlayWhenReady.getAndSet(playWhenReady) != playWhenReady
        if (changed) {
            emitProgress(
                positionTicks = currentPositionTicks(),
                immediate = true,
            )
        }
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (stopped.get() || !started.get()) return
        if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SKIP) {
            emitProgress(
                positionTicks = newPosition.positionMs.coerceAtLeast(0L) * TICKS_PER_MS,
                immediate = true,
            )
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (stopped.get()) return
        when (playbackState) {
            Player.STATE_READY -> {
                startupMetrics?.markReady()
            }

            Player.STATE_ENDED -> {
                if (started.get()) {
                    release(sendStop = true, positionTicksOverride = currentDurationTicks())
                }
            }
        }
    }

    override fun onRenderedFirstFrame() {
        if (stopped.get()) return
        val metrics = startupMetrics ?: return
        metrics.markFirstFrame()
        if (firstFrameLogged.compareAndSet(false, true)) {
            Timber.i("%s", metrics.toLogSummary(itemId))
        }
    }

    /**
     * Stops periodic progress emission and optionally posts a final `stop` event.
     * Pass `sendStop = false` when handing off to a pre-first-frame fallback (which emits `fallback` instead).
     */
    fun release(
        sendStop: Boolean = true,
        positionTicksOverride: Long? = null,
    ) {
        if (!stopped.compareAndSet(false, true)) return
        progressJob?.cancel()
        progressJob = null
        if (sendStop && started.get()) {
            val pos = positionTicksOverride ?: currentPositionTicks()
            emit(
                event = DirectVodTelemetryEvent.STOP,
                positionTicks = pos,
            )
        }
    }

    /**
     * Emits a `progress` event either immediately (for explicit play/pause/seek transitions) or
     * gated by the monotonic [progressThrottleMs] window (for periodic and buffering ticks).
     */
    internal fun emitProgress(
        positionTicks: Long,
        durationTicksOverride: Long? = null,
        immediate: Boolean = false,
    ): Boolean {
        if (stopped.get()) return false
        synchronized(throttleLock) {
            val now = clockMs()
            val last = lastProgressEmitElapsedMs.get()
            if (!immediate && last != Long.MIN_VALUE && (now - last) < progressThrottleMs) {
                return false
            }
            lastProgressEmitElapsedMs.set(now)
        }
        emit(
            event = DirectVodTelemetryEvent.PROGRESS,
            positionTicks = positionTicks,
            durationTicksOverride = durationTicksOverride,
        )
        return true
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob =
            scope.launch {
                while (isActive && !stopped.get()) {
                    delay(progressIntervalMs)
                    if (stopped.get()) break
                    val pos = withContext(WholphinDispatchers.Main) { currentPositionTicks() }
                    if (pos > 0L) {
                        val dur = withContext(WholphinDispatchers.Main) { currentDurationTicks() }
                        emitProgress(
                            positionTicks = pos,
                            durationTicksOverride = dur,
                            immediate = false,
                        )
                    }
                }
            }
    }

    private fun emit(
        event: DirectVodTelemetryEvent,
        positionTicks: Long,
        durationTicksOverride: Long? = null,
        reason: String? = null,
    ) {
        val dur = durationTicksOverride ?: currentDurationTicks()
        scope.launch {
            client.sendTelemetry(
                config = config,
                payload =
                    DirectVodTelemetryRequest(
                        itemId = itemId,
                        event = event.wireValue,
                        positionTicks = positionTicks.coerceAtLeast(0L),
                        durationTicks = dur.coerceAtLeast(0L),
                        reason = reason,
                        directPlay = true,
                        clientVersion = config.clientVersion.takeIf { it.isNotBlank() },
                    ),
            )
        }
    }

    private fun safePlayWhenReady(default: Boolean): Boolean =
        try {
            player.playWhenReady
        } catch (_: Exception) {
            default
        }

    private fun currentPositionTicks(): Long =
        try {
            player.currentPosition.coerceAtLeast(0L) * TICKS_PER_MS
        } catch (_: Exception) {
            0L
        }

    private fun currentDurationTicks(): Long {
        if (durationTicks > 0L) return durationTicks
        return try {
            val durMs = player.duration
            if (durMs > 0L) durMs * TICKS_PER_MS else 0L
        } catch (_: Exception) {
            0L
        }
    }

    companion object {
        const val PROGRESS_INTERVAL_MS = 20_000L
        const val PROGRESS_THROTTLE_MS = 20_000L
        const val TICKS_PER_MS = 10_000L
    }
}
