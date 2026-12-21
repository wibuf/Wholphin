package com.github.damontecres.wholphin.services.directvod

import androidx.media3.common.Player
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import timber.log.Timber
import java.util.concurrent.atomic.AtomicLong

@OptIn(ExperimentalCoroutinesApi::class)
class DirectVodTelemetryListenerTest {
    private val testDispatcher = StandardTestDispatcher()
    private val mockClient = mockk<GooseFlixDirectVodClient>()
    private val mockPlayer = mockk<Player>(relaxed = true)
    private val sentPayloads = mutableListOf<DirectVodTelemetryRequest>()
    private val recordedLogs = mutableListOf<String>()

    private val recordingTree =
        object : Timber.Tree() {
            override fun log(
                priority: Int,
                tag: String?,
                message: String,
                t: Throwable?,
            ) {
                recordedLogs += message
            }
        }

    private val config =
        DirectVodConfig(
            enabled = true,
            baseUrl = "https://add.beefmc.com",
            accessToken = "secret-jf-token-xyz",
            clientVersion = "1.1.2-test",
        )

    @Before
    fun setUp() {
        WholphinDispatchers.configure(testDispatcher)
        sentPayloads.clear()
        recordedLogs.clear()
        Timber.plant(recordingTree)

        coEvery { mockClient.sendTelemetry(any(), any()) } answers {
            sentPayloads += secondArg<DirectVodTelemetryRequest>()
            true
        }
        every { mockPlayer.currentPosition } returns 0L
        every { mockPlayer.duration } returns 7_200_000L
        every { mockPlayer.playWhenReady } returns true
    }

    @After
    fun tearDown() {
        Timber.uproot(recordingTree)
        WholphinDispatchers.reset()
    }

    @Test
    fun `start emits immediately with non-sensitive startup timing reason and logs first frame`() =
        runTest(testDispatcher) {
            val clock = AtomicLong(1_000L)
            val metrics = DirectVodStartupMetrics { clock.get() }
            clock.addAndGet(5L) // pre_ms = 5
            metrics.markResolveStart()
            clock.addAndGet(240L) // resolve_ms = 240
            metrics.markResolveEnd(playbackInfoSkipped = true)
            metrics.markPrepareStart()
            clock.addAndGet(610L) // ready_ms = 610

            val listener =
                DirectVodTelemetryListener(
                    client = mockClient,
                    config = config,
                    itemId = "item-start-1",
                    durationTicks = 72_000_000_000L,
                    player = mockPlayer,
                    scope = backgroundScope,
                    clockMs = { clock.get() },
                    startupMetrics = metrics,
                )

            listener.onPlaybackStateChanged(Player.STATE_READY)
            listener.onIsPlayingChanged(true)
            runCurrent()

            Assert.assertEquals(1, sentPayloads.size)
            val startPayload = sentPayloads.single()
            Assert.assertEquals(DirectVodTelemetryEvent.START.wireValue, startPayload.event)
            Assert.assertTrue(startPayload.directPlay)
            val reason = startPayload.reason.orEmpty()
            Assert.assertTrue("Expected pb_info=skipped in '$reason'", reason.contains("pb_info=skipped"))
            Assert.assertTrue("Expected pre_ms=5 in '$reason'", reason.contains("pre_ms=5"))
            Assert.assertTrue("Expected resolve_ms=240 in '$reason'", reason.contains("resolve_ms=240"))
            Assert.assertTrue("Expected ready_ms=610 in '$reason'", reason.contains("ready_ms=610"))
            Assert.assertTrue("Reason must fit Scuffed's 120-char limit", reason.length <= 120)
            Assert.assertFalse(reason.contains("http"))
            Assert.assertFalse(reason.contains("secret-jf-token-xyz"))

            // First rendered frame records ff_ms and logs non-sensitive Timber summary once
            clock.addAndGet(75L) // ff_ms = 685
            listener.onRenderedFirstFrame()
            listener.onRenderedFirstFrame() // idempotent

            Assert.assertEquals(685L, metrics.prepareToFirstFrameMs)
            val timingLogs = recordedLogs.filter { it.contains("DirectVod startup timing:") }
            Assert.assertEquals(1, timingLogs.size)
            Assert.assertTrue(timingLogs.single().contains("prepareToFirstFrameMs=685"))
            Assert.assertFalse(timingLogs.single().contains("secret-jf-token-xyz"))
            Assert.assertFalse(timingLogs.single().contains("http"))

            listener.release(sendStop = false)
        }

    @Test
    fun `rapid buffering and periodic progress ticks emit at most once per 20s monotonic window`() =
        runTest(testDispatcher) {
            val clock = AtomicLong(10_000L)
            var currentPosMs = 1_000L
            every { mockPlayer.currentPosition } answers { currentPosMs }
            every { mockPlayer.playWhenReady } returns true

            val listener =
                DirectVodTelemetryListener(
                    client = mockClient,
                    config = config,
                    itemId = "item-throttle-1",
                    durationTicks = 72_000_000_000L,
                    player = mockPlayer,
                    scope = backgroundScope,
                    progressIntervalMs = DirectVodTelemetryListener.PROGRESS_INTERVAL_MS,
                    progressThrottleMs = DirectVodTelemetryListener.PROGRESS_THROTTLE_MS,
                    clockMs = { clock.get() },
                )

            // Start playback at t=10_000ms
            listener.onIsPlayingChanged(true)
            runCurrent()
            Assert.assertEquals(1, sentPayloads.size)
            Assert.assertEquals(DirectVodTelemetryEvent.START.wireValue, sentPayloads[0].event)

            // Simulate 38 rapid buffering/ready oscillations within 19.5s (playWhenReady stays true!)
            repeat(19) { idx ->
                clock.addAndGet(500L)
                currentPosMs += 500L
                listener.onIsPlayingChanged(false)
                clock.addAndGet(500L)
                currentPosMs += 500L
                listener.onIsPlayingChanged(true)
                runCurrent()
            }
            // Still only 19s elapsed since START -> zero throttled progress POSTs
            Assert.assertEquals(
                "Rapid buffering oscillations within <20s must be suppressed",
                1,
                sentPayloads.size,
            )

            // Cross the 20s boundary (t=30_000ms) -> next tick emits exactly 1 progress POST
            clock.addAndGet(1_000L) // total elapsed = 20_000ms
            currentPosMs = 20_000L
            listener.onIsPlayingChanged(false)
            listener.onIsPlayingChanged(true) // immediate bounce at same timestamp must be suppressed
            runCurrent()
            Assert.assertEquals(2, sentPayloads.size)
            Assert.assertEquals(DirectVodTelemetryEvent.PROGRESS.wireValue, sentPayloads[1].event)
            Assert.assertEquals(20_000L * DirectVodTelemetryListener.TICKS_PER_MS, sentPayloads[1].positionTicks)

            // Periodic coroutine ticks at t+20s and t+40s -> 1 POST per 20s window
            clock.addAndGet(20_000L)
            currentPosMs = 40_000L
            advanceTimeBy(DirectVodTelemetryListener.PROGRESS_INTERVAL_MS)
            runCurrent()
            Assert.assertEquals(3, sentPayloads.size)
            Assert.assertEquals(40_000L * DirectVodTelemetryListener.TICKS_PER_MS, sentPayloads[2].positionTicks)

            listener.release(sendStop = false)
        }

    @Test
    fun `explicit pause resume seek and stop fire immediately while resetting periodic throttle`() =
        runTest(testDispatcher) {
            val clock = AtomicLong(0L)
            var currentPosMs = 5_000L
            var playWhenReady = true
            every { mockPlayer.currentPosition } answers { currentPosMs }
            every { mockPlayer.playWhenReady } answers { playWhenReady }

            val listener =
                DirectVodTelemetryListener(
                    client = mockClient,
                    config = config,
                    itemId = "item-transitions-1",
                    durationTicks = 72_000_000_000L,
                    player = mockPlayer,
                    scope = backgroundScope,
                    clockMs = { clock.get() },
                )

            // t=0: START fires immediately
            listener.onIsPlayingChanged(true)
            runCurrent()
            Assert.assertEquals(listOf("start"), sentPayloads.map { it.event })

            // t=3s: explicit pause fires immediately despite <20s window
            clock.set(3_000L)
            currentPosMs = 8_000L
            playWhenReady = false
            listener.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            listener.onIsPlayingChanged(false) // matching isPlaying=false must NOT double-fire
            runCurrent()
            Assert.assertEquals(listOf("start", "progress"), sentPayloads.map { it.event })
            Assert.assertEquals(8_000L * DirectVodTelemetryListener.TICKS_PER_MS, sentPayloads.last().positionTicks)

            // t=6s: explicit resume fires immediately
            clock.set(6_000L)
            playWhenReady = true
            listener.onPlayWhenReadyChanged(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            listener.onIsPlayingChanged(true) // matching isPlaying=true must NOT double-fire
            runCurrent()
            Assert.assertEquals(listOf("start", "progress", "progress"), sentPayloads.map { it.event })

            // t=8s: explicit seek fires immediately with newPosition.positionMs
            clock.set(8_000L)
            val oldPos =
                Player.PositionInfo(null, 0, null, null, 0, 8_000L, 8_000L, -1, -1)
            val newPos =
                Player.PositionInfo(null, 0, null, null, 0, 120_000L, 120_000L, -1, -1)
            listener.onPositionDiscontinuity(oldPos, newPos, Player.DISCONTINUITY_REASON_SEEK)
            runCurrent()
            Assert.assertEquals(4, sentPayloads.size)
            Assert.assertEquals(DirectVodTelemetryEvent.PROGRESS.wireValue, sentPayloads.last().event)
            Assert.assertEquals(120_000L * DirectVodTelemetryListener.TICKS_PER_MS, sentPayloads.last().positionTicks)

            // t=20s (only 12s after seek at t=8s): periodic loop tick is suppressed because seek reset throttle!
            clock.set(20_000L)
            currentPosMs = 132_000L
            advanceTimeBy(DirectVodTelemetryListener.PROGRESS_INTERVAL_MS)
            runCurrent()
            Assert.assertEquals(
                "Periodic tick 12s after explicit seek must be suppressed by 20s throttle",
                4,
                sentPayloads.size,
            )

            // t=22s: explicit STOP via release fires immediately regardless of throttle window
            clock.set(22_000L)
            currentPosMs = 134_000L
            listener.release(sendStop = true)
            runCurrent()
            Assert.assertEquals(5, sentPayloads.size)
            Assert.assertEquals(DirectVodTelemetryEvent.STOP.wireValue, sentPayloads.last().event)
            Assert.assertEquals(134_000L * DirectVodTelemetryListener.TICKS_PER_MS, sentPayloads.last().positionTicks)
        }

    @Test
    fun `state ended emits stop immediately with full duration`() =
        runTest(testDispatcher) {
            val clock = AtomicLong(0L)
            val listener =
                DirectVodTelemetryListener(
                    client = mockClient,
                    config = config,
                    itemId = "item-ended-stop",
                    durationTicks = 50_000_000_000L,
                    player = mockPlayer,
                    scope = backgroundScope,
                    clockMs = { clock.get() },
                )

            listener.onIsPlayingChanged(true)
            runCurrent()
            clock.set(5_000L) // well inside 20s throttle window
            listener.onPlaybackStateChanged(Player.STATE_ENDED)
            runCurrent()

            Assert.assertEquals(listOf("start", "stop"), sentPayloads.map { it.event })
            Assert.assertEquals(50_000_000_000L, sentPayloads.last().positionTicks)
        }

    @Test
    fun `release with sendStop false suppresses stop event on pre-first-frame fallback`() =
        runTest(testDispatcher) {
            val clock = AtomicLong(0L)
            val listener =
                DirectVodTelemetryListener(
                    client = mockClient,
                    config = config,
                    itemId = "item-fallback-stop",
                    durationTicks = 10_000_000L,
                    player = mockPlayer,
                    scope = backgroundScope,
                    clockMs = { clock.get() },
                )

            listener.onIsPlayingChanged(true)
            runCurrent()
            listener.release(sendStop = false)
            runCurrent()

            Assert.assertEquals(listOf("start"), sentPayloads.map { it.event })
        }
}
