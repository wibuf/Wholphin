package com.github.damontecres.wholphin.services.directvod

import androidx.media3.common.Player
import com.github.damontecres.wholphin.util.WholphinDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fork-only (GooseFlix #1817): lightweight, fire-and-forget playback telemetry listener for
 * Direct TorBox VOD sessions. Emits `start`, periodic `progress`, and `stop` events to Scuffed
 * (`POST /api/gooseflix/direct-vod/telemetry`) alongside Jellyfin's standard playback reporting.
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
) : Player.Listener {
    private val started = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)
    private var progressJob: Job? = null

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (stopped.get()) return
        if (isPlaying) {
            if (started.compareAndSet(false, true)) {
                emit(
                    event = DirectVodTelemetryEvent.START,
                    positionTicks = currentPositionTicks(),
                )
                startProgressLoop()
            } else {
                emit(
                    event = DirectVodTelemetryEvent.PROGRESS,
                    positionTicks = currentPositionTicks(),
                )
            }
        } else if (started.get()) {
            emit(
                event = DirectVodTelemetryEvent.PROGRESS,
                positionTicks = currentPositionTicks(),
            )
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED && started.get()) {
            release(sendStop = true, positionTicksOverride = currentDurationTicks())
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
                        emit(
                            event = DirectVodTelemetryEvent.PROGRESS,
                            positionTicks = pos,
                            durationTicksOverride = dur,
                        )
                    }
                }
            }
    }

    private fun emit(
        event: DirectVodTelemetryEvent,
        positionTicks: Long,
        durationTicksOverride: Long? = null,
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
                        reason = null,
                        directPlay = true,
                        clientVersion = config.clientVersion.takeIf { it.isNotBlank() },
                    ),
            )
        }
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
        const val PROGRESS_INTERVAL_MS = 30_000L
        const val TICKS_PER_MS = 10_000L
    }
}
