package com.github.damontecres.wholphin.ui.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.github.damontecres.wholphin.data.ItemPlaybackDao
import com.github.damontecres.wholphin.data.ItemPlaybackRepository
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.data.model.SeriesTrackChoiceType
import com.github.damontecres.wholphin.data.model.ServerUserConfig
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.PlaybackPreferences
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.preferences.updatePlaybackPreferences
import com.github.damontecres.wholphin.services.DatePlayedService
import com.github.damontecres.wholphin.services.DeviceProfileService
import com.github.damontecres.wholphin.services.ImageUrlService
import com.github.damontecres.wholphin.services.MusicService
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.PlayerCreation
import com.github.damontecres.wholphin.services.PlayerFactory
import com.github.damontecres.wholphin.services.PlaylistCreationResult
import com.github.damontecres.wholphin.services.PlaylistCreator
import com.github.damontecres.wholphin.services.RefreshRateService
import com.github.damontecres.wholphin.services.ScreensaverService
import com.github.damontecres.wholphin.services.StreamChoiceReason
import com.github.damontecres.wholphin.services.StreamChoiceResult
import com.github.damontecres.wholphin.services.StreamChoiceService
import com.github.damontecres.wholphin.services.UserPreferencesService
import com.github.damontecres.wholphin.services.directvod.DirectVodResolveResult
import com.github.damontecres.wholphin.services.directvod.DirectVodTelemetryEvent
import com.github.damontecres.wholphin.services.directvod.DirectVodTelemetryRequest
import com.github.damontecres.wholphin.services.directvod.GooseFlixDirectVodClient
import com.github.damontecres.wholphin.test.TestTracks
import com.github.damontecres.wholphin.test.movie
import okhttp3.OkHttpClient
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.successQueryResult
import com.github.damontecres.wholphin.ui.successResponse
import com.github.damontecres.wholphin.util.LoadingState
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.mediaSegmentApi
import org.jellyfin.sdk.api.client.extensions.videoApi
import org.jellyfin.sdk.api.operations.LibraryApi
import org.jellyfin.sdk.api.operations.MediaInfoApi
import org.jellyfin.sdk.api.operations.MediaSegmentApi
import org.jellyfin.sdk.api.operations.VideoApi
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaSegmentDtoQueryResult
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackInfoResponse
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [30])
class PlaybackViewModelDirectVodTest {
    private val testDispatcher = StandardTestDispatcher()

    private val mockContext = mockk<Context>(relaxed = true)
    private val mockApi = mockk<ApiClient>(relaxed = true)
    private val mockNavigationManager = mockk<NavigationManager>(relaxed = true)
    private val mockPlaylistCreator = mockk<PlaylistCreator>(relaxed = true)
    private val mockItemPlaybackDao = mockk<ItemPlaybackDao>(relaxed = true)
    private val mockServerRepository = mockk<ServerRepository>(relaxed = true)
    private val mockItemPlaybackRepository = mockk<ItemPlaybackRepository>(relaxed = true)
    private val mockPlayerFactory = mockk<PlayerFactory>()
    private val mockDatePlayedService = mockk<DatePlayedService>(relaxed = true)
    private val mockDeviceInfo = mockk<DeviceInfo>(relaxed = true)
    private val mockDeviceProfileService = mockk<DeviceProfileService>(relaxed = true)
    private val mockRefreshRateService = mockk<RefreshRateService>(relaxed = true)
    private val mockStreamChoiceService = mockk<StreamChoiceService>(relaxed = true)
    private val mockUserPreferencesService = mockk<UserPreferencesService>(relaxed = true)
    private val mockImageUrlService = mockk<ImageUrlService>(relaxed = true)
    private val mockScreensaverService = mockk<ScreensaverService>(relaxed = true)
    private val mockMusicService = mockk<MusicService>(relaxed = true)
    private val mockDirectVodClient = mockk<GooseFlixDirectVodClient>(relaxed = true)

    private val mockLibraryApi = mockk<LibraryApi>()
    private val mockMediaInfoApi = mockk<MediaInfoApi>()
    private val mockVideosApi = mockk<VideoApi>()
    private val mockMediaSegmentsApi = mockk<MediaSegmentApi>()
    private val mockPlayer = mockk<Player>(relaxed = true)

    private val serverId = UUID.randomUUID()
    private val userId = UUID.randomUUID()
    private val user =
        JellyfinUser(
            rowId = 1,
            id = userId,
            serverId = serverId,
            name = "sti",
            accessToken = "test-jf-token",
            pin = null,
        )
    private val userDto = ServerUserConfig(id = userId, name = "sti")
    private val mediaSource =
        TestTracks
            .Builder()
            .addVideo()
            .addAudio()
            .addSubtitle()
            .buildMediaSourceInfo()
    private val playSessionId = "session-direct-vod-1"
    private val jellyfinStreamUrl = "http://localhost:8096/Videos/stream.mkv"

    @Before
    fun setUp() {
        WholphinDispatchers.configure(testDispatcher)
        every { mockApi.libraryApi } returns mockLibraryApi
        every { mockApi.mediaInfoApi } returns mockMediaInfoApi
        every { mockApi.videoApi } returns mockVideosApi
        every { mockApi.mediaSegmentApi } returns mockMediaSegmentsApi

        coEvery { mockMediaInfoApi.getPostedPlaybackInfo(any(), any()) } returns
            successResponse(
                PlaybackInfoResponse(
                    mediaSources = listOf(mediaSource),
                    playSessionId = playSessionId,
                ),
            )
        every {
            mockVideosApi.getVideoStreamUrl(
                itemId = any(),
                mediaSourceId = mediaSource.id,
                static = true,
                tag = mediaSource.eTag,
                playSessionId = playSessionId,
            )
        } returns jellyfinStreamUrl
        coEvery { mockMediaSegmentsApi.getItemSegments(any(), any()) } returns
            successResponse(MediaSegmentDtoQueryResult(items = emptyList(), totalRecordCount = 0, startIndex = 0))
        coEvery { mockPlaylistCreator.createFrom(any<BaseItemDto>()) } returns
            PlaylistCreationResult.Error(ex = null, message = "none")

        coEvery { mockServerRepository.currentUser } returns user
        coEvery { mockServerRepository.currentUserDto } returns userDto
        every { mockServerRepository.currentServer } returns
            JellyfinServer(serverId, "prod", "http://localhost:8096", "10.11.11")
        coEvery { mockItemPlaybackDao.getItem(user, any()) } returns null
        coEvery { mockStreamChoiceService.chooseSource(any(), any()) } returns mediaSource
        coEvery {
            mockStreamChoiceService.getSeriesTrackChoices(any<BaseItemDto>(), any<SeriesTrackChoiceType>())
        } returns emptyList()
        coEvery { mockPlayerFactory.createVideoPlayer(any(), any()) } returns PlayerCreation(mockPlayer)
        every { mockPlayerFactory.createMediaSession(any()) } returns mockk(relaxed = true)
        coEvery {
            mockStreamChoiceService.chooseAudioStream(source = mediaSource, any(), any(), any(), any())
        } returns
            StreamChoiceResult(
                mediaSource.mediaStreams!!.first { it.type == MediaStreamType.AUDIO },
                StreamChoiceReason.Unknown,
            )
        coEvery {
            mockStreamChoiceService.chooseSubtitleStream(any(), source = mediaSource, any(), any(), any(), any())
        } returns null
        coEvery { mockDirectVodClient.sendTelemetry(any(), any()) } returns true
    }

    @After
    fun tearDown() {
        WholphinDispatchers.reset()
    }

    private fun setupPreferences(block: PlaybackPreferences.Builder.() -> Unit) {
        val appPrefs = AppPreferences.getDefaultInstance().updatePlaybackPreferences(block)
        coEvery { mockUserPreferencesService.getCurrent() } returns UserPreferences(appPrefs, null)
    }

    private fun createVm(itemId: UUID): PlaybackViewModel =
        PlaybackViewModel(
            context = mockContext,
            api = mockApi,
            navigationManager = mockNavigationManager,
            playlistCreator = mockPlaylistCreator,
            itemPlaybackDao = mockItemPlaybackDao,
            serverRepository = mockServerRepository,
            itemPlaybackRepository = mockItemPlaybackRepository,
            playerFactory = mockPlayerFactory,
            datePlayedService = mockDatePlayedService,
            deviceInfo = mockDeviceInfo,
            deviceProfileService = mockDeviceProfileService,
            refreshRateService = mockRefreshRateService,
            streamChoiceService = mockStreamChoiceService,
            userPreferencesService = mockUserPreferencesService,
            imageUrlService = mockImageUrlService,
            screensaverService = mockScreensaverService,
            musicService = mockMusicService,
            nextEpisodePreload = mockk(relaxed = true),
            skipOverridesService = mockk(relaxed = true),
            directVodClient = mockDirectVodClient,
            destination = Destination.Playback(itemId = itemId, positionMs = 0L),
        )

    @Test
    fun `toggle off skips direct vod resolver and plays stock jellyfin stream`() =
        runTest(testDispatcher) {
            val item = movie()
            coEvery { mockLibraryApi.getItem(item.id) } returns successResponse(item)
            setupPreferences {
                directTorboxVodEnabled = false
                directTorboxVodScuffedUrl = "https://add.beefmc.com"
            }

            val mediaItemSlot = slot<MediaItem>()
            every { mockPlayer.setMediaItem(capture(mediaItemSlot), any<Long>()) } returns Unit

            val vm = createVm(item.id)
            vm.initJob.join()
            advanceUntilIdle()

            coVerify(exactly = 0) { mockDirectVodClient.resolve(any(), any(), any()) }
            Assert.assertEquals(jellyfinStreamUrl, mediaItemSlot.captured.localConfiguration?.uri.toString())
        }

    @Test
    fun `toggle on eligible plays direct torbox stream and falls back silently on pre-first-frame error`() =
        runTest(testDispatcher) {
            val item = movie()
            val directCdnUrl = "https://cdn.torbox.app/dl/signed-token/movie.mkv"
            coEvery { mockLibraryApi.getItem(item.id) } returns successResponse(item)
            setupPreferences {
                directTorboxVodEnabled = true
                directTorboxVodScuffedUrl = "https://add.beefmc.com"
            }
            coEvery { mockDirectVodClient.resolve(any(), item.id.toString(), any()) } returns
                DirectVodResolveResult.Eligible(
                    streamUrl = directCdnUrl,
                    expiresInSeconds = 3600L,
                    container = "mkv",
                    filename = "movie.mkv",
                    itemId = item.id.toString(),
                )

            val capturedMediaItems = mutableListOf<MediaItem>()
            every { mockPlayer.setMediaItem(capture(capturedMediaItems), any<Long>()) } returns Unit

            val vm = createVm(item.id)
            vm.initJob.join()
            advanceUntilIdle()

            // First playback attempt hands the TorBox stream directly to Media3 with DIRECT_PLAY
            // and skips Jellyfin /PlaybackInfo completely on the fast path (zero .strm ffprobe delay).
            coVerify(exactly = 1) { mockDirectVodClient.resolve(any(), item.id.toString(), any()) }
            coVerify(exactly = 0) { mockMediaInfoApi.getPostedPlaybackInfo(any(), any()) }
            Assert.assertEquals(1, capturedMediaItems.size)
            Assert.assertEquals(directCdnUrl, capturedMediaItems[0].localConfiguration?.uri.toString())
            Assert.assertEquals(PlayMethod.DIRECT_PLAY, vm.state.value.currentPlayback?.playMethod)
            Assert.assertFalse(vm.state.value.currentPlayback?.playSessionId.isNullOrBlank())
            Assert.assertEquals(LoadingState.Success, vm.state.value.loading)

            // Simulate a pre-first-frame Media3 player error -> silent fallback to stock Jellyfin
            val telemetrySlot = slot<DirectVodTelemetryRequest>()
            coEvery { mockDirectVodClient.sendTelemetry(any(), capture(telemetrySlot)) } returns true

            val error =
                PlaybackException(
                    "HTTP 403",
                    null,
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                )
            vm.onPlayerError(error)
            advanceUntilIdle()

            // Zero error state popup, seamless reload onto stock Jellyfin stream URL, fallback telemetry emitted
            Assert.assertEquals(LoadingState.Success, vm.state.value.loading)
            Assert.assertEquals(2, capturedMediaItems.size)
            Assert.assertEquals(jellyfinStreamUrl, capturedMediaItems[1].localConfiguration?.uri.toString())
            Assert.assertEquals(DirectVodTelemetryEvent.FALLBACK.wireValue, telemetrySlot.captured.event)
            Assert.assertFalse(telemetrySlot.captured.directPlay)
            Assert.assertTrue(telemetrySlot.captured.reason.orEmpty().startsWith("player_error_"))
            // Resolver is NOT re-called during fallback; stock Jellyfin /PlaybackInfo IS called once
            coVerify(exactly = 1) { mockDirectVodClient.resolve(any(), item.id.toString(), any()) }
            coVerify(exactly = 1) { mockMediaInfoApi.getPostedPlaybackInfo(any(), any()) }
            verify(atLeast = 2) { mockPlayer.prepare() }
        }

    @Test
    fun `resolver fallback seamlessly falls through to jellyfin playback info and stock stream`() =
        runTest(testDispatcher) {
            val item = movie()
            coEvery { mockLibraryApi.getItem(item.id) } returns successResponse(item)
            setupPreferences {
                directTorboxVodEnabled = true
                directTorboxVodScuffedUrl = "https://add.beefmc.com"
            }
            coEvery { mockDirectVodClient.resolve(any(), item.id.toString(), any()) } returns
                DirectVodResolveResult.Fallback(reason = "not_torbox", httpCode = 200)

            val telemetrySlot = slot<DirectVodTelemetryRequest>()
            coEvery { mockDirectVodClient.sendTelemetry(any(), capture(telemetrySlot)) } returns true

            val mediaItemSlot = slot<MediaItem>()
            every { mockPlayer.setMediaItem(capture(mediaItemSlot), any<Long>()) } returns Unit

            val vm = createVm(item.id)
            vm.initJob.join()
            advanceUntilIdle()

            coVerify(exactly = 1) { mockDirectVodClient.resolve(any(), item.id.toString(), any()) }
            coVerify(exactly = 1) { mockMediaInfoApi.getPostedPlaybackInfo(any(), any()) }
            Assert.assertEquals(jellyfinStreamUrl, mediaItemSlot.captured.localConfiguration?.uri.toString())
            Assert.assertEquals(DirectVodTelemetryEvent.FALLBACK.wireValue, telemetrySlot.captured.event)
            Assert.assertEquals("not_torbox", telemetrySlot.captured.reason)
            Assert.assertFalse(telemetrySlot.captured.directPlay)
        }

    @Test
    fun `player factory video okhttp client and load control configure redirects timeouts and fast startup buffers`() {
        val base = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
        val videoClient = PlayerFactory.buildVideoOkHttpClient(base)

        Assert.assertTrue("Cross-protocol CDN redirects must be enabled", videoClient.followRedirects)
        Assert.assertTrue("SSL redirects must be enabled", videoClient.followSslRedirects)
        Assert.assertEquals(PlayerFactory.VIDEO_CONNECT_TIMEOUT_SECONDS * 1_000, videoClient.connectTimeoutMillis.toLong())
        Assert.assertEquals(PlayerFactory.VIDEO_READ_TIMEOUT_SECONDS * 1_000, videoClient.readTimeoutMillis.toLong())
        Assert.assertEquals(PlayerFactory.VIDEO_WRITE_TIMEOUT_SECONDS * 1_000, videoClient.writeTimeoutMillis.toLong())
        Assert.assertEquals("Streaming video client must not impose a finite callTimeout", 0, videoClient.callTimeoutMillis)

        val dataSourceFactory = PlayerFactory.createVideoDataSourceFactory(mockContext, videoClient)
        Assert.assertNotNull(dataSourceFactory)

        val loadControl = PlayerFactory.createVideoLoadControl()
        Assert.assertNotNull(loadControl)
        Assert.assertTrue(PlayerFactory.VIDEO_BUFFER_FOR_PLAYBACK_MS < 1_000)
        Assert.assertTrue(PlayerFactory.VIDEO_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS < 2_000)
        Assert.assertTrue(PlayerFactory.VIDEO_MIN_BUFFER_MS >= 30_000)
        Assert.assertTrue(PlayerFactory.VIDEO_MAX_BUFFER_MS >= PlayerFactory.VIDEO_MIN_BUFFER_MS)
    }
}
