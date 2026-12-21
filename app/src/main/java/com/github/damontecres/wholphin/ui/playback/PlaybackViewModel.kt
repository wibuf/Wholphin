package com.github.damontecres.wholphin.ui.playback

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.unit.Density
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.session.MediaSession
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.size.Size
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ItemPlaybackDao
import com.github.damontecres.wholphin.data.ItemPlaybackRepository
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.Chapter
import com.github.damontecres.wholphin.data.model.Playlist
import com.github.damontecres.wholphin.data.model.PlaylistItem
import com.github.damontecres.wholphin.data.model.SeriesTrackChoiceType
import com.github.damontecres.wholphin.data.model.TrackIndex
import com.github.damontecres.wholphin.mpv.MpvPlayer
import com.github.damontecres.wholphin.preferences.AppPreference
import com.github.damontecres.wholphin.preferences.PassOutScope
import com.github.damontecres.wholphin.preferences.PlaybackPreferences
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.preferences.ShowNextUpWhen
import com.github.damontecres.wholphin.preferences.SkipSegmentBehavior
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.preferences.enabled
import com.github.damontecres.wholphin.services.DatePlayedService
import com.github.damontecres.wholphin.services.DeviceProfileService
import com.github.damontecres.wholphin.services.ImageUrlService
import com.github.damontecres.wholphin.services.MusicService
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.failover.NowPlayingSnapshot
import com.github.damontecres.wholphin.services.PlayerFactory
import com.github.damontecres.wholphin.services.PlaylistCreationResult
import com.github.damontecres.wholphin.services.PlaylistCreator
import com.github.damontecres.wholphin.services.RefreshRateService
import com.github.damontecres.wholphin.services.ScreensaverService
import com.github.damontecres.wholphin.services.StreamChoiceService
import com.github.damontecres.wholphin.services.UserPreferencesService
import com.github.damontecres.wholphin.services.directvod.DirectVodConfig
import com.github.damontecres.wholphin.services.directvod.DirectVodResolveResult
import com.github.damontecres.wholphin.services.directvod.DirectVodStartupMetrics
import com.github.damontecres.wholphin.services.directvod.DirectVodTelemetryEvent
import com.github.damontecres.wholphin.services.directvod.DirectVodTelemetryListener
import com.github.damontecres.wholphin.services.directvod.DirectVodTelemetryRequest
import com.github.damontecres.wholphin.services.directvod.GooseFlixDirectVodClient
import com.github.damontecres.wholphin.ui.formatBitrate
import com.github.damontecres.wholphin.ui.gt
import com.github.damontecres.wholphin.ui.isNotNullOrBlank
import com.github.damontecres.wholphin.ui.launchDefault
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.onMain
import com.github.damontecres.wholphin.ui.preferences.subtitle.SubtitleSettings.applyToMpv
import com.github.damontecres.wholphin.ui.seekBack
import com.github.damontecres.wholphin.ui.seekForward
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.util.ExceptionHandler
import com.github.damontecres.wholphin.util.LoadingState
import com.github.damontecres.wholphin.util.PlaybackItemState
import com.github.damontecres.wholphin.util.TrackActivityPlaybackListener
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.checkForSupport
import com.github.damontecres.wholphin.util.mpv.applyAudioFiltersToMpv
import com.github.damontecres.wholphin.util.mpv.mpvDeviceProfile
import com.github.damontecres.wholphin.util.profile.Codec
import com.github.damontecres.wholphin.util.subtitleMimeTypes
import com.github.damontecres.wholphin.util.supportItemKinds
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.mediaSegmentApi
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import org.jellyfin.sdk.api.client.extensions.trickPlayApi
import org.jellyfin.sdk.api.client.extensions.videoApi
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.PlaystateMessage
import org.jellyfin.sdk.model.api.PlaystateRequest
import org.jellyfin.sdk.model.api.TrickplayInfoDto
import org.jellyfin.sdk.model.api.VideoRange
import org.jellyfin.sdk.model.api.VideoRangeType
import org.jellyfin.sdk.model.extensions.inWholeTicks
import org.jellyfin.sdk.model.extensions.ticks
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber
import java.util.Date
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * This [ViewModel] is responsible for playing media including moving through playlists (including next up episodes)
 */
@HiltViewModel(assistedFactory = PlaybackViewModel.Factory::class)
@OptIn(markerClass = [UnstableApi::class])
class PlaybackViewModel
    @AssistedInject
    constructor(
        @param:ApplicationContext internal val context: Context,
        internal val api: ApiClient,
        val navigationManager: NavigationManager,
        private val playlistCreator: PlaylistCreator,
        private val itemPlaybackDao: ItemPlaybackDao,
        internal val serverRepository: ServerRepository,
        internal val itemPlaybackRepository: ItemPlaybackRepository,
        private val playerFactory: PlayerFactory,
        private val datePlayedService: DatePlayedService,
        private val deviceInfo: DeviceInfo,
        private val deviceProfileService: DeviceProfileService,
        private val refreshRateService: RefreshRateService,
        val streamChoiceService: StreamChoiceService,
        private val userPreferencesService: UserPreferencesService,
        private val imageUrlService: ImageUrlService,
        private val screensaverService: ScreensaverService,
        private val musicService: MusicService,
        private val nextEpisodePreload: NextEpisodePreload,
        private val skipOverridesService: com.github.damontecres.wholphin.services.SkipOverridesService,
        private val directVodClient: GooseFlixDirectVodClient,
        @Assisted private val destination: Destination,
    ) : ViewModel(),
        Player.Listener,
        AnalyticsListener {
        @AssistedFactory
        interface Factory {
            fun create(destination: Destination): PlaybackViewModel
        }

        val currentPlayer = MutableStateFlow<PlayerInstance?>(null)

        internal lateinit var player: Player

        private var mediaSession: MediaSession? = null

        // Mutex & Job for changing playlist index
        private val playlistMutex = Mutex()
        private var playlistJob: Job? = null

        val controllerViewState =
            ControllerViewState(
                AppPreference.ControllerTimeout.defaultValue,
                true,
            )

        private val _state = MutableStateFlow(PlaybackState())
        val state: StateFlow<PlaybackState> = _state

        internal lateinit var preferences: UserPreferences
        internal lateinit var itemId: UUID
        internal lateinit var currentItem: PlaylistItem
        internal var forceTranscoding: Boolean = false
        private var activityListener: TrackActivityPlaybackListener? = null
        private var trackChangeListener: TracksChangedListener? = null
        private var directVodTelemetryListener: DirectVodTelemetryListener? = null
        private var directVodSession: DirectVodPlaybackSession? = null
        private var prefetchedDirectVodResolve: PrefetchedDirectVodResolve? = null
        private var loadedExternalSubtitleIndex: Int? = null
        private var pendingTrickplayPrefetch: (() -> Unit)? = null
        private val jobs = mutableListOf<Job>()
        private var subscribeJob: Job? = null

        private val liveTvRetryPolicy = LiveTvRetryPolicy()
        private var liveTvRetryJob: Job? = null
        private var liveTvStallJob: Job? = null

        // Whether the current live stream got as far as playing. A failure before that is a
        // startup problem, fixed by changing how it is played; one after is a dropout, fixed by
        // reconnecting the same way.
        private var liveTvStarted = false

        private val isPlaylist = destination is Destination.PlaybackList

        val subtitleSearchState = MutableStateFlow(SubtitleSearchState())

        val currentUserDto = serverRepository.currentUserDtoFlow

        @VisibleForTesting
        val initJob: Job

        init {
            initJob =
                viewModelScope.launchIO {
                    addCloseable {
                        screensaverService.keepScreenOn(false)
                        disconnectPlayer()
                    }
                    init()
                }
        }

        /** Seconds left on the live TV "Still watching?" prompt, or null when it isn't showing */
        val stillWatchingSeconds = MutableStateFlow<Int?>(null)

        private var passOutJob: Job? = null

        /**
         * Fork: runs the live TV passout check only while a channel is actually playing, so it
         * isn't left running for anything else (or waiting forever in tests)
         */
        private fun updateLiveTvPassout(isPlaying: Boolean) {
            val live = this::currentItem.isInitialized && currentItem.item.type.isLiveTvStream
            val coversLiveTv =
                !this::preferences.isInitialized ||
                    preferences.appPreferences.playbackPreferences.passOutScope != PassOutScope.PASS_OUT_MEDIA
            if (isPlaying && live && coversLiveTv) {
                if (passOutJob?.isActive != true) passOutJob = viewModelScope.launch { watchLiveTvPassout() }
            } else if (stillWatchingSeconds.value == null) {
                passOutJob?.cancel()
                passOutJob = null
            }
        }

        /**
         * Fork: passout protection for live TV, see [LiveTvPassout]. Checks while a channel is
         * playing; once due, counts down the prompt and stops unless a button is pressed.
         */
        private suspend fun watchLiveTvPassout() {
            while (true) {
                delay(LiveTvPassout.CHECK_INTERVAL_MS)
                if (!this::preferences.isInitialized || !this::player.isInitialized) continue
                val passOutMs = preferences.appPreferences.playbackPreferences.passOutProtectionMs
                if (!LiveTvPassout.isDue(Date().time, lastInteractionDate.time, passOutMs)) continue
                Timber.i("Live TV passout: no input for %s ms, asking", passOutMs)
                val asked = lastInteractionDate
                var secondsLeft = LiveTvPassout.PROMPT_SECONDS
                while (secondsLeft > 0 && lastInteractionDate == asked) {
                    stillWatchingSeconds.value = secondsLeft
                    delay(1000)
                    secondsLeft--
                }
                stillWatchingSeconds.value = null
                if (lastInteractionDate == asked) {
                    Timber.i("Live TV passout: no answer, stopping")
                    // Leave first: stopping ends playback, which ends this check
                    navigationManager.goBack()
                    player.stop()
                    return
                }
            }
        }

        private fun disconnectPlayer() {
            if (this@PlaybackViewModel::player.isInitialized) {
                player.removeListener(this@PlaybackViewModel)
                (player as? ExoPlayer)?.removeAnalyticsListener(this@PlaybackViewModel)
                player.removeListener(stalls)
                player.removeListener(timeline)
                (player as? ExoPlayer)?.removeAnalyticsListener(timeline)

                releaseDirectVodTelemetry(sendStop = true)
                cancelPrefetchedDirectVodResolve()
                directVodSession = null
                loadedExternalSubtitleIndex = null
                pendingTrickplayPrefetch = null

                this@PlaybackViewModel.activityListener?.let {
                    it.release()
                    player.removeListener(it)
                }
                this@PlaybackViewModel.trackChangeListener?.let {
                    player.removeListener(it)
                }
                player.release()
                mediaSession?.release()
            }
            jobs.forEach { it.cancel() }
        }

        private suspend fun createPlayer(
            isHdr: Boolean,
            is4k: Boolean,
        ) {
            val softwareDecoding =
                !preferences.appPreferences.playbackPreferences.mpvOptions.enableHardwareDecoding
            val requestBackend =
                (destination as? Destination.Playback)?.backend
                    ?: preferences.appPreferences.playbackPreferences.playerBackend
            val playerBackend =
                when (requestBackend) {
                    PlayerBackend.UNRECOGNIZED,
                    PlayerBackend.EXO_PLAYER,
                    -> PlayerBackend.EXO_PLAYER

                    PlayerBackend.MPV -> PlayerBackend.MPV

                    PlayerBackend.PREFER_MPV -> if (isHdr || (is4k && softwareDecoding)) PlayerBackend.EXO_PLAYER else PlayerBackend.MPV

                    PlayerBackend.EXTERNAL_PLAYER -> throw IllegalStateException("Cannot use this for external playback")
                }

            Timber.d("Selected backend: %s", playerBackend)
            if (currentPlayer.value?.backend != playerBackend) {
                Timber.i("Switching player backend to %s", playerBackend)
                withContext(WholphinDispatchers.Main) {
                    disconnectPlayer()
                }

                val playerCreation =
                    playerFactory.createVideoPlayer(
                        playerBackend,
                        preferences.appPreferences,
                    )
                this.player = playerCreation.player
                currentPlayer.update {
                    PlayerInstance(playerCreation.player, playerBackend, playerCreation.assHandler)
                }
                configurePlayer()
            }
        }

        /** Fork: step-by-step log of starting playback, see [PlaybackTimeline] */
        private val timeline =
            PlaybackTimeline {
                // The player may only be read on its own thread, and marks also come from background work
                if (this::player.isInitialized && android.os.Looper.myLooper() == player.applicationLooper) {
                    "pos=${player.currentPosition} buf=${player.bufferedPosition}"
                } else {
                    "-"
                }
            }

        /** Fork: stalls for the debug overlay, see [StallTracker] */
        private val stalls = StallTracker()

        /** Fork: what the debug overlay shows about stalls and buffering. Call on the main thread. */
        fun debugStalls(): StallDebugInfo? {
            if (!this::player.isInitialized) return null
            val liveOffset =
                if (player.isCurrentMediaItemLive) {
                    player.currentLiveOffset.takeIf { it != androidx.media3.common.C.TIME_UNSET }
                } else {
                    null
                }
            return StallDebugInfo(stalls.snapshot(), player.totalBufferedDuration, liveOffset)
        }

        private fun configurePlayer() {
            player.addListener(this)
            (player as? ExoPlayer)?.addAnalyticsListener(this)
            player.addListener(stalls)
            player.addListener(timeline)
            (player as? ExoPlayer)?.addAnalyticsListener(timeline)
            subscribeToWebSocket()
            jobs.add(listenForTranscodeReason())
            val sessionPlayer =
                MediaSessionPlayer(
                    player,
                    preferences.appPreferences.playbackPreferences,
                )
            mediaSession = playerFactory.createMediaSession(sessionPlayer)
        }

        /**
         * Initialize from the UI to start playback
         */
        private suspend fun init() {
            musicService.stop()
            this.preferences = userPreferencesService.getCurrent()
            val maxBitrate =
                preferences.appPreferences.playbackPreferences.maxBitrate
                    .takeIf { it > 0 } ?: AppPreference.DEFAULT_BITRATE
            _state.update {
                it.copy(
                    nextUp = null,
                    maxBitrate = maxBitrate,
                )
            }
            if (preferences.appPreferences.playbackPreferences.refreshRateSwitching) {
                addCloseable { refreshRateService.resetRefreshRate() }
            }
            controllerViewState.hideMilliseconds =
                preferences.appPreferences.playbackPreferences.controllerTimeoutMs
            this.forceTranscoding =
                (destination as? Destination.Playback)?.forceTranscoding ?: false
            val positionMs: Long
            val forceTranscoding: Boolean

            val itemId =
                when (val d = destination) {
                    is Destination.Playback -> {
                        positionMs = d.positionMs
                        forceTranscoding = d.forceTranscoding
                        d.itemId
                    }

                    is Destination.PlaybackList -> {
                        positionMs = 0
                        forceTranscoding = false
                        d.itemId
                    }

                    else -> {
                        throw IllegalArgumentException("Destination not supported: $destination")
                    }
                }
            this.itemId = itemId
            // Fork (GooseFlix #1825): overlap Direct VOD resolve with Jellyfin getItem() so
            // resolver latency runs concurrently instead of sequentially after item metadata.
            cancelPrefetchedDirectVodResolve()
            val initialDirectVodConfig = buildDirectVodConfig()
            val requestedBackend =
                (destination as? Destination.Playback)?.backend
                    ?: preferences.appPreferences.playbackPreferences.playerBackend
            val shouldPrefetchDirectVod =
                destination is Destination.Playback &&
                    initialDirectVodConfig.enabled &&
                    !forceTranscoding &&
                    requestedBackend != PlayerBackend.MPV &&
                    requestedBackend != PlayerBackend.EXTERNAL_PLAYER
            if (shouldPrefetchDirectVod) {
                val metrics = DirectVodStartupMetrics()
                metrics.markResolveStart()
                val deferred =
                    viewModelScope.async(WholphinDispatchers.IO) {
                        val result =
                            directVodClient.resolve(
                                config = initialDirectVodConfig,
                                itemId = itemId.toString(),
                                mediaSourceId = null,
                            )
                        metrics.markResolveEnd(playbackInfoSkipped = true)
                        result
                    }
                prefetchedDirectVodResolve = PrefetchedDirectVodResolve(itemId, deferred, metrics)
            }
            val queriedItem = api.libraryApi.getItem(itemId).content
            if (!queriedItem.type.playable || queriedItem.type.isLiveTvStream) {
                cancelPrefetchedDirectVodResolve()
            }
            val playlistItem =
                if (queriedItem.type.playable) {
                    PlaylistItem.Media(BaseItem(queriedItem, false))
                } else {
                    val playlistResult =
                        if (destination is Destination.PlaybackList) {
                            playlistCreator.createFrom(
                                item = queriedItem,
                                startIndex = destination.startIndex ?: 0,
                                sortAndDirection = destination.sortAndDirection,
                                shuffled = destination.shuffle,
                                recursive = destination.recursive,
                                filter = destination.filter,
                            )
                        } else {
                            val shuffled =
                                if (destination is Destination.Playback) {
                                    destination.shuffle
                                } else {
                                    false
                                }
                            // Try to create a playlist
                            playlistCreator.createFrom(
                                item = queriedItem,
                                recursive = true,
                                shuffled = shuffled,
                            )
                        }
                    when (val r = playlistResult) {
                        is PlaylistCreationResult.Error -> {
                            _state.update { it.copy(loading = LoadingState.Error(r.message, r.ex)) }
                            return
                        }

                        is PlaylistCreationResult.Success -> {
                            if (r.playlist.items.isEmpty()) {
                                showToast(context, "Playlist is empty", Toast.LENGTH_SHORT)
                                navigationManager.goBack()
                                return
                            }
                            _state.update {
                                it.copy(playlist = r.playlist)
                            }
                            r.playlist.items.first()
                        }
                    }
                }

            viewModelScope.launch(ExceptionHandler()) { controllerViewState.observe() }

            val intros =
                // If not resuming playback & cinema mode is enabled, get potential intros
                if (positionMs == 0L && preferences.appPreferences.playbackPreferences.cinemaMode) {
                    api.libraryApi
                        .getIntros(
                            itemId = playlistItem.id,
                            userId = serverRepository.currentUser?.id,
                        ).content.items
                        .map {
                            PlaylistItem.Intro(BaseItem(it))
                        }
                } else {
                    emptyList()
                }
            val firstItem =
                if (intros.isNotEmpty()) {
                    Timber.v("Got %s intros", intros.size)
                    _state.update {
                        it.copy(playlist = Playlist(intros + it.playlist.items))
                    }
                    intros.first()
                } else {
                    playlistItem
                }
            if (firstItem.id != itemId) {
                cancelPrefetchedDirectVodResolve()
            }

            val played =
                play(
                    firstItem,
                    positionMs,
                    forceTranscoding,
                )
            if (!played) {
                playNextUp()
            }

            if (!isPlaylist) {
                val result = playlistCreator.createFrom(queriedItem)
                if (result is PlaylistCreationResult.Success && result.playlist.items.isNotEmpty()) {
                    _state.update {
                        it.copy(
                            playlist = Playlist(it.playlist.items + result.playlist.items),
                        )
                    }
                }
            }
        }

        internal fun updateCurrentPlayback(block: (CurrentPlayback?) -> CurrentPlayback?) {
            _state.update {
                it.copy(currentPlayback = block.invoke(it.currentPlayback))
            }
        }

        /**
         * Play an item
         *
         * @param currentItem the item to play
         * @param positionMs the starting playback position in milliseconds
         * @param itemPlayback the parameters for playback such chosen subtitle or audio streams
         * @param forceTranscoding whether the user has requested to force playback via transcoding
         */
        private suspend fun play(
            playlistItem: PlaylistItem,
            positionMs: Long,
            forceTranscoding: Boolean = this.forceTranscoding,
        ): Boolean =
            withContext(WholphinDispatchers.IO) {
                val item =
                    when (playlistItem) {
                        is PlaylistItem.Intro -> playlistItem.item
                        is PlaylistItem.Media -> playlistItem.item
                    }

                Timber.i("Playing ${item.id}")
                timeline.start("'${item.name}' (${item.type}, ${item.id}) from ${positionMs}ms, transcodeOnly=$forceTranscoding")
                withContext(WholphinDispatchers.Main) { stalls.newItem(item.id) }

                // New item, so we can clear the media segment tracker & subtitle cues
                resetSegmentState()
                _state.update { it.copy(subtitleCues = emptyList()) }

                viewModelScope.launchIO {
                    // Starting playback, so want to invalidate the last played timestamp for this item
                    datePlayedService.invalidate(item)
                }

                if (item.type !in supportItemKinds) {
                    showToast(
                        context,
                        "Unsupported type '${item.type}', skipping...",
                        Toast.LENGTH_SHORT,
                    )
                    return@withContext false
                }
                // Switching to a different item starts its own set of live TV retries. Restarts of
                // the same stream keep their counter so a dead channel still gives up.
                if (!this@PlaybackViewModel::itemId.isInitialized ||
                    this@PlaybackViewModel.itemId != item.id
                ) {
                    liveTvRetryPolicy.reset()
                    cancelLiveTvStallWatchdog()
                }
                this@PlaybackViewModel.currentItem = playlistItem
                this@PlaybackViewModel.itemId = item.id

                // Same predicate as the retry logic, so the two cannot disagree about whether an
                // item is a live stream and leave it selecting sources it does not have
                val isLiveTv = item.type.isLiveTvStream
                val base = item.data
                // Fork: what to resume if the server fails over (GooseFlix #1733)
                if (BuildConfig.GOOSEFLIX) NowPlayingSnapshot.started(base)
                liveTvStarted = false
                // A channel that has already failed to play directly goes straight to the
                // transcode it ended up needing, rather than failing the same way first
                val transcodeOnly =
                    forceTranscoding || (isLiveTv && LiveTvTranscodeMemory.needsTranscode(item.id))

                // Use the provided playback parameters or else check if the database has some
                val itemPlayback =
                    serverRepository.currentUser?.let { user ->
                        itemPlaybackDao.getItem(user, base.id)?.let {
                            Timber.v("Fetched itemPlayback from DB: %s", it)
                            if (it.sourceId != null) {
                                it
                            } else {
                                null
                            }
                        }
                    }
                val mediaSource =
                    if (!isLiveTv) {
                        streamChoiceService.chooseSource(base, itemPlayback)
                    } else {
                        null
                    }

                val audioStc =
                    streamChoiceService.getSeriesTrackChoices(
                        base,
                        SeriesTrackChoiceType.AUDIO,
                    )
                val subtitleStc =
                    streamChoiceService.getSeriesTrackChoices(
                        base,
                        SeriesTrackChoiceType.SUBTITLE,
                    )

                if (mediaSource == null && !isLiveTv) {
                    showToast(
                        context,
                        "Item has no media sources, skipping...",
                        Toast.LENGTH_SHORT,
                    )
                    return@withContext false
                }

                val videoStream =
                    mediaSource
                        ?.mediaStreams
                        ?.firstOrNull { it.type == MediaStreamType.VIDEO }
                        ?.let {
                            val isHdr =
                                it.videoRange == VideoRange.HDR ||
                                    (it.videoRangeType != VideoRangeType.SDR && it.videoRangeType != VideoRangeType.UNKNOWN)
                            // Often times 4k movies have a wider aspect ratio so the height is lower even though the width is still 3840
                            val is4k = (it.width ?: 0) > 2560 || (it.height ?: 0) > 1440
                            SimpleVideoStream(it.index, isHdr, is4k)
                        }

                // Create the correct player for the media
                createPlayer(videoStream?.hdr == true, videoStream?.is4k == true)

                val subtitleStreams = mediaSource?.let { getSubtitleStreams(mediaSource) }.orEmpty()
                val audioStreams = mediaSource?.let { getAudioStreams(mediaSource) }.orEmpty()
                val audioResult =
                    mediaSource?.let {
                        streamChoiceService
                            .chooseAudioStream(
                                source = mediaSource,
                                item = base,
                                itemPlayback = itemPlayback,
                                stc = audioStc,
                                prefs = preferences,
                            )
                    }
                val audioIndex = audioResult?.stream?.index

                val subtitleIndex =
                    mediaSource?.let {
                        streamChoiceService
                            .chooseSubtitleStream(
                                item = base,
                                source = mediaSource,
                                audioStream = audioResult?.stream,
                                itemPlayback = itemPlayback,
                                stc = subtitleStc,
                                prefs = preferences,
                            )?.stream
                            ?.index
                    }
                Timber.d(
                    "Selected mediaSource=%s, audioIndex=%s, subtitleIndex=%s",
                    mediaSource?.id,
                    audioIndex,
                    subtitleIndex,
                )

                val trickPlayInfo =
                    mediaSource?.id?.let { sourceId ->
                        item.data.trickplay
                            ?.get(sourceId)
                            ?.values
                            ?.firstOrNull()
                    }

                pendingTrickplayPrefetch = null
                trickPlayInfo?.let { trickplayInfo ->
                    mediaSource.runTimeTicks?.ticks?.let { duration ->
                        val startPrefetch: () -> Unit = {
                            viewModelScope.launchIO {
                                prefetchTrickplay(
                                    duration,
                                    trickplayInfo,
                                    mediaSource.id?.toUUIDOrNull(),
                                )
                            }
                        }
                        if (BuildConfig.GOOSEFLIX && preferences.appPreferences.playbackPreferences.directTorboxVodEnabled) {
                            // Fork (GooseFlix #1822): defer trickplay tile downloads until after
                            // first frame so startup bandwidth goes entirely to Direct VOD MKV data.
                            pendingTrickplayPrefetch = startPrefetch
                        } else {
                            startPrefetch()
                        }
                    }
                }

                val chapters = Chapter.fromDto(base)
                _state.update {
                    it.copy(
                        currentItemPlayback = itemPlayback,
                        currentPlayback = null,
                    )
                }
                updateCurrentMedia {
                    CurrentMediaInfo(
                        sourceId = mediaSource?.id,
                        videoStream = videoStream,
                        audioStreams = audioStreams,
                        subtitleStreams = subtitleStreams,
                        chapters = chapters,
                        trickPlayInfo = trickPlayInfo,
                    )
                }
                withContext(WholphinDispatchers.Main) {
                    changeStreams(
                        item = item,
                        audioIndex = audioIndex,
                        subtitleIndex = subtitleIndex,
                        positionMs = if (positionMs > 0) positionMs else C.TIME_UNSET,
                        sourceId = mediaSource?.id,
                        enableDirectPlay = !transcodeOnly,
                        enableDirectStream = !transcodeOnly,
                        cachedSource = mediaSource,
                    )
                    player.prepare()
                    player.play()
                }
                listenForSegments(item.id)
                if (BuildConfig.GOOSEFLIX) {
                    watchForPreload(item)
                    loadSkipOverrides(item)
                }
                return@withContext true
            }

        /**
         * Change which streams (ie audio or subtitle) are active.
         *
         * @return true if a media reload (`player.setMediaItem`) occurred and the caller should
         * prepare/resume playback; false if handled in-place or aborted due to an error.
         */
        @OptIn(UnstableApi::class)
        internal suspend fun changeStreams(
            item: BaseItem,
            sourceId: String?,
            audioIndex: Int?,
            subtitleIndex: Int?,
            positionMs: Long = 0,
            enableDirectPlay: Boolean = !this.forceTranscoding,
            enableDirectStream: Boolean = !this.forceTranscoding,
            maxBitrate: Long = this.state.value.maxBitrate,
            allowDirectVod: Boolean = true,
            forceReload: Boolean = false,
            cachedSource: MediaSourceInfo? = null,
        ): Boolean =
            withContext(WholphinDispatchers.IO) {
                val itemId = item.id

                trackChangeListener?.let { onMain { player.removeListener(it) } }
                trackChangeListener = null

                state.value.currentPlayback?.let { currentPlayback ->
                    if (!forceReload &&
                        currentPlayback.item.id == item.id &&
                        currentPlayback.playMethod == PlayMethod.DIRECT_PLAY &&
                        enableDirectPlay &&
                        state.value.maxBitrate == maxBitrate
                    ) {
                        val wasSuccessful =
                            changeStreamsDirectPlay(
                                currentPlayback = currentPlayback,
                                audioIndex = audioIndex,
                                subtitleIndex = subtitleIndex,
                            )
                        if (wasSuccessful) return@withContext false
                    }
                }

                Timber.i(
                    "changeStreams (%s): audioIndex=%s, subtitleIndex=%s, enableDirectPlay=%s, enableDirectStream=%s, positionMs=%s, maxBitrate=%s",
                    itemId,
                    audioIndex,
                    subtitleIndex,
                    enableDirectPlay,
                    enableDirectStream,
                    positionMs,
                    maxBitrate,
                )
                _state.update { it.copy(maxBitrate = maxBitrate) }

                val directVodConfig = buildDirectVodConfig()
                val shouldAttemptDirectVod =
                    allowDirectVod &&
                        directVodConfig.enabled &&
                        !item.type.isLiveTvStream &&
                        enableDirectPlay &&
                        !forceTranscoding &&
                        currentPlayer.value?.backend == PlayerBackend.EXO_PLAYER
                val startPositionMs = positionMs.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
                val preFetchedSource =
                    cachedSource
                        ?: item.data.mediaSources?.let { sources ->
                            if (sourceId != null) {
                                sources.firstOrNull { it.id == sourceId } ?: sources.firstOrNull()
                            } else {
                                sources.firstOrNull()
                            }
                        }
                // Fork (GooseFlix #1825): external subtitle URLs are synthesized directly via
                // api.subtitleApi.getSubtitleUrl(...) when deliveryUrl is null/blank, so
                // Direct VOD always bypasses Jellyfin /PlaybackInfo when MediaSourceInfo is cached.
                val canBypassPlaybackInfo = preFetchedSource != null
                val prefetched =
                    prefetchedDirectVodResolve?.takeIf { it.itemId == itemId }?.also {
                        prefetchedDirectVodResolve = null
                    }
                if (prefetched != null && (!shouldAttemptDirectVod || !canBypassPlaybackInfo)) {
                    prefetched.deferred.cancel()
                }
                val startupMetrics =
                    if (shouldAttemptDirectVod) {
                        prefetched?.metrics ?: DirectVodStartupMetrics()
                    } else {
                        null
                    }

                var directVodEligible: DirectVodResolveResult.Eligible? = null
                var directVodAttempted = false
                var resolvedSource: MediaSourceInfo? = null
                var playSessionId: String? = null

                // Fork (GooseFlix #1822 / #1825): resolve Direct TorBox VOD *before* Jellyfin
                // /PlaybackInfo (and reuse any overlapped resolve started in init()) so eligible
                // TorBox .strm items never wait on server-side ffprobe.
                if (shouldAttemptDirectVod && preFetchedSource != null) {
                    directVodAttempted = true
                    val preDurationTicks = preFetchedSource.runTimeTicks ?: item.data.runTimeTicks ?: 0L
                    val resolveResult =
                        if (prefetched != null) {
                            prefetched.deferred.await()
                        } else {
                            startupMetrics?.markResolveStart()
                            val result =
                                directVodClient.resolve(
                                    config = directVodConfig,
                                    itemId = itemId.toString(),
                                    mediaSourceId = preFetchedSource.id ?: sourceId,
                                )
                            startupMetrics?.markResolveEnd(playbackInfoSkipped = true)
                            result
                        }
                    when (resolveResult) {
                        is DirectVodResolveResult.Eligible -> {
                            directVodEligible = resolveResult
                            resolvedSource = preFetchedSource
                            playSessionId = UUID.randomUUID().toString().replace("-", "")
                            timeline.mark(
                                "direct-vod eligible (playbackInfo skipped): container=${resolveResult.container} " +
                                    "expiresIn=${resolveResult.expiresInSeconds}s resolveMs=${startupMetrics?.resolveMs}",
                            )
                        }

                        is DirectVodResolveResult.Fallback -> {
                            timeline.mark(
                                "direct-vod fallback (${resolveResult.reason}, resolveMs=${startupMetrics?.resolveMs}), " +
                                    "using stock Jellyfin",
                            )
                            viewModelScope.launchIO {
                                directVodClient.sendTelemetry(
                                    config = directVodConfig,
                                    payload =
                                        DirectVodTelemetryRequest(
                                            itemId = itemId.toString(),
                                            event = DirectVodTelemetryEvent.FALLBACK.wireValue,
                                            positionTicks = startPositionMs.milliseconds.inWholeTicks,
                                            durationTicks = preDurationTicks,
                                            reason = resolveResult.reason,
                                            directPlay = false,
                                            clientVersion =
                                                directVodConfig.clientVersion.takeIf { it.isNotBlank() },
                                        ),
                                )
                            }
                        }
                    }
                }

                if (resolvedSource == null) {
                    timeline.mark(
                        "requesting playback info: audioIndex=$audioIndex subtitleIndex=$subtitleIndex " +
                            "directPlay=$enableDirectPlay directStream=$enableDirectStream position=${positionMs}ms",
                    )
                    val response by
                        api.mediaInfoApi
                            .getPostedPlaybackInfo(
                                itemId,
                                PlaybackInfoDto(
                                    startTimeTicks = null,
                                    deviceProfile =
                                        if (currentPlayer.value!!.backend == PlayerBackend.EXO_PLAYER) {
                                            deviceProfileService.getOrCreateDeviceProfile(
                                                preferences.appPreferences,
                                                serverRepository.currentServer?.serverVersion,
                                            )
                                        } else {
                                            mpvDeviceProfile(
                                                supportsAVCHigh10 =
                                                    !BuildConfig.GOOSEFLIX || deviceProfileService.supportsAVCHigh10,
                                            )
                                        },
                                    maxAudioChannels = null,
                                    audioStreamIndex = audioIndex,
                                    subtitleStreamIndex = subtitleIndex,
                                    mediaSourceId = sourceId,
                                    alwaysBurnInSubtitleWhenTranscoding = false,
                                    maxStreamingBitrate = maxBitrate.toInt(),
                                    enableDirectPlay = enableDirectPlay,
                                    enableDirectStream = enableDirectStream,
                                    allowVideoStreamCopy = enableDirectStream,
                                    allowAudioStreamCopy = enableDirectStream,
                                    enableTranscoding = true,
                                    autoOpenLiveStream = true,
                                ),
                            )
                    if (response.errorCode != null) {
                        Timber.e("Error in PostedPlaybackInfo: %s", response.errorCode)
                        _state.update { it.copy(loading = LoadingState.Error(response.errorCode?.serialName)) }
                        return@withContext false
                    }
                    resolvedSource = response.mediaSources.firstOrNull()
                    playSessionId = response.playSessionId
                }

                var reloaded = false
                resolvedSource?.let { source ->
                    val durationTicks = source.runTimeTicks ?: item.data.runTimeTicks ?: 0L
                    if (shouldAttemptDirectVod && !directVodAttempted) {
                        startupMetrics?.markResolveStart()
                        val resolveResult =
                            directVodClient.resolve(
                                config = directVodConfig,
                                itemId = itemId.toString(),
                                mediaSourceId = source.id ?: sourceId,
                            )
                        startupMetrics?.markResolveEnd(playbackInfoSkipped = false)
                        directVodEligible =
                            when (resolveResult) {
                                is DirectVodResolveResult.Eligible -> {
                                    timeline.mark(
                                        "direct-vod eligible: container=${resolveResult.container} " +
                                            "expiresIn=${resolveResult.expiresInSeconds}s " +
                                            "preResolveMs=${startupMetrics?.preResolveMs} resolveMs=${startupMetrics?.resolveMs}",
                                    )
                                    resolveResult
                                }

                                is DirectVodResolveResult.Fallback -> {
                                    timeline.mark(
                                        "direct-vod fallback (${resolveResult.reason}, resolveMs=${startupMetrics?.resolveMs}), " +
                                            "using stock Jellyfin",
                                    )
                                    viewModelScope.launchIO {
                                        directVodClient.sendTelemetry(
                                            config = directVodConfig,
                                            payload =
                                                DirectVodTelemetryRequest(
                                                    itemId = itemId.toString(),
                                                    event = DirectVodTelemetryEvent.FALLBACK.wireValue,
                                                    positionTicks = startPositionMs.milliseconds.inWholeTicks,
                                                    durationTicks = durationTicks,
                                                    reason = resolveResult.reason,
                                                    directPlay = false,
                                                    clientVersion =
                                                        directVodConfig.clientVersion.takeIf { it.isNotBlank() },
                                                ),
                                        )
                                    }
                                    null
                                }
                            }
                    }

                    val mediaUrl =
                        directVodEligible?.streamUrl
                            ?: if (source.supportsDirectPlay) {
                                if (source.isRemote && source.path.isNotNullOrBlank()) {
                                    Timber.i("Playback is remote for source: %s", source.id)
                                    source.path
                                } else {
                                    api.videoApi.getVideoStreamUrl(
                                        itemId = itemId,
                                        mediaSourceId = source.id,
                                        static = true,
                                        tag = source.eTag,
                                        playSessionId = playSessionId,
                                        // For live TV the playback info request above has already
                                        // opened the stream. Without its id the server cannot find
                                        // it, so it resolves the channel's raw source all over again
                                        // instead, which fails or opens a second upstream connection.
                                        // The web client sends it for the same reason.
                                        liveStreamId = source.liveStreamId,
                                    )
                                }
                            } else if (source.supportsDirectStream) {
                                source.transcodingUrl?.let(api::createUrl)
                            } else {
                                source.transcodingUrl?.let(api::createUrl)
                            }
                    if (mediaUrl.isNullOrBlank()) {
                        _state.update {
                            it.copy(
                                loading =
                                    LoadingState.Error(
                                        "Unable to get media URL from the server. Do you have permission to view and/or transcode?",
                                    ),
                            )
                        }
                        return@withContext false
                    }
                    val transcodeType =
                        when {
//                        playerBackend == PlayerBackend.MPV -> PlayMethod.DIRECT_PLAY
                            directVodEligible != null -> PlayMethod.DIRECT_PLAY

                            source.supportsDirectPlay -> PlayMethod.DIRECT_PLAY

                            source.supportsDirectStream -> PlayMethod.DIRECT_STREAM

                            source.supportsTranscoding -> PlayMethod.TRANSCODE

                            else -> throw Exception("No supported playback method")
                        }
                    Timber.i("Playback decision for $itemId: $transcodeType")
                    timeline.mark(
                        "decision $transcodeType (directPlay=$enableDirectPlay, directStream=$enableDirectStream asked) " +
                            "container=${source.container} bitrate=${source.bitrate} audioIndex=$audioIndex subtitleIndex=$subtitleIndex " +
                            "position=${positionMs}ms reasons=${source.transcodingUrl?.substringAfter(
                                "TranscodeReasons=",
                                "",
                            )?.substringBefore('&')}",
                    )

                    val externalSubtitleCount = source.externalSubtitlesCount

                    val externalSubtitle =
                        source.findExternalSubtitle(subtitleIndex)?.let { stream ->
                            Timber.v("Using externally delivered subtitle tracks %s", subtitleIndex)
                            resolveExternalSubtitleUrl(
                                itemId = itemId,
                                source = source,
                                fallbackSourceId = sourceId,
                                stream = stream,
                            )?.let { subtitleUrl ->
                                val format = resolveExternalSubtitleFormat(stream)
                                val mimeType =
                                    subtitleMimeTypes[stream.codec]
                                        ?: subtitleMimeTypes[stream.codec?.lowercase()]
                                        ?: subtitleMimeTypes[format]
                                var flags = 0
                                if (stream.isForced) flags = flags.or(C.SELECTION_FLAG_FORCED)
                                if (stream.isDefault) flags = flags.or(C.SELECTION_FLAG_DEFAULT)
                                MediaItem.SubtitleConfiguration
                                    .Builder(subtitleUrl.toUri())
                                    .setId("e:${stream.index}")
                                    .setMimeType(mimeType)
                                    .setLanguage(stream.language)
                                    .setLabel(stream.title)
                                    .setSelectionFlags(flags)
                                    .build()
                            }
                        }

                    Timber.v(
                        "subtitleIndex=$subtitleIndex, externalSubtitleCount=$externalSubtitleCount, externalSubtitle=$externalSubtitle",
                    )

                    val mediaItem =
                        MediaItem
                            .Builder()
                            .setMediaId(itemId.toString())
                            .setMediaMetadata(
                                item.toMediaMetadata(
                                    imageUrlService.getItemImageUrl(
                                        item,
                                        ImageType.PRIMARY,
                                        useSeriesForPrimary = true,
                                    ),
                                ),
                            ).setUri(mediaUrl.toUri())
                            .setSubtitleConfigurations(listOfNotNull(externalSubtitle))
                            .apply {
                                val effectiveContainer = directVodEligible?.container ?: source.container
                                when (effectiveContainer?.lowercase()) {
                                    Codec.Container.HLS, "m3u8" -> setMimeType(MimeTypes.APPLICATION_M3U8)
                                    Codec.Container.DASH, "mpd" -> setMimeType(MimeTypes.APPLICATION_MPD)
                                }
                            }.build()

                    val playback =
                        CurrentPlayback(
                            item = item,
                            tracks = listOf(),
                            backend = currentPlayer.value!!.backend,
                            playMethod = transcodeType,
                            playSessionId = playSessionId,
                            liveStreamId = source.liveStreamId,
                            mediaSourceInfo = source,
                            audioIndex = audioIndex ?: TrackIndex.DISABLED,
                            subtitleIndex = subtitleIndex ?: TrackIndex.DISABLED,
                        )

                    preferences.appPreferences.playbackPreferences.let { prefs ->
                        source.mediaStreams
                            ?.firstOrNull { it.type == MediaStreamType.VIDEO }
                            ?.let { stream ->
                                refreshRateService.changeRefreshRate(
                                    stream = stream,
                                    switchRefreshRate = prefs.refreshRateSwitching,
                                    switchResolution = prefs.resolutionSwitching,
                                )
                            }
                    }
                    withContext(WholphinDispatchers.Main) {
                        // TODO, don't need to release & recreate when switching streams
                        this@PlaybackViewModel.activityListener?.let {
                            it.release()
                            player.removeListener(it)
                        }

                        val playbackItemState = PlaybackItemState(playback)
                        val activityListener =
                            TrackActivityPlaybackListener(
                                api = api,
                                player = player,
                                getState = { playbackItemState },
                            )
                        player.addListener(activityListener)
                        this@PlaybackViewModel.activityListener = activityListener

                        releaseDirectVodTelemetry(sendStop = true)
                        if (directVodEligible != null) {
                            directVodSession =
                                DirectVodPlaybackSession(
                                    itemId = itemId,
                                    sourceId = source.id ?: sourceId,
                                    audioIndex = audioIndex,
                                    subtitleIndex = subtitleIndex,
                                    startPositionMs = startPositionMs,
                                    durationTicks = durationTicks,
                                    config = directVodConfig,
                                    startupMetrics = startupMetrics,
                                )
                            val listener =
                                DirectVodTelemetryListener(
                                    client = directVodClient,
                                    config = directVodConfig,
                                    itemId = itemId.toString(),
                                    durationTicks = durationTicks,
                                    player = player,
                                    scope = viewModelScope,
                                    startupMetrics = startupMetrics,
                                )
                            player.addListener(listener)
                            directVodTelemetryListener = listener
                        } else {
                            directVodSession = null
                        }

                        _state.update {
                            it.copy(
                                loading = LoadingState.Success,
                                currentPlayback = playback,
                            )
                        }
                        loadedExternalSubtitleIndex = if (externalSubtitle != null) subtitleIndex else null
                        startupMetrics?.markPrepareStart()
                        timeline.mark("setMediaItem from ${positionMs}ms")
                        player.setMediaItem(
                            mediaItem,
                            positionMs,
                        )
                        reloaded = true
                        val onFailure: () -> Unit = {
                            if (player is MpvPlayer && externalSubtitle != null) {
                                // MpvPlayer may change tracks more than once to add external subtitles
                                trackChangeListener?.let { player.addListener(it) }
                            } else {
                                val shouldPlay = player.playWhenReady
                                val activeDirectVod = directVodSession
                                if (activeDirectVod != null &&
                                    !activeDirectVod.firstFrameRendered &&
                                    !activeDirectVod.fallbackTriggered
                                ) {
                                    activeDirectVod.fallbackTriggered = true
                                    directVodSession = null
                                    releaseDirectVodTelemetry(sendStop = false)
                                    timeline.mark(
                                        "RELOAD: direct-vod track-selection fallback (track_selection_reload), " +
                                            "falling back to Jellyfin direct stream",
                                    )
                                    viewModelScope.launchIO {
                                        directVodClient.sendTelemetry(
                                            config = activeDirectVod.config,
                                            payload =
                                                DirectVodTelemetryRequest(
                                                    itemId = activeDirectVod.itemId.toString(),
                                                    event = DirectVodTelemetryEvent.FALLBACK.wireValue,
                                                    positionTicks =
                                                        activeDirectVod.startPositionMs.milliseconds.inWholeTicks,
                                                    durationTicks = activeDirectVod.durationTicks,
                                                    reason = REASON_TRACK_SELECTION_RELOAD,
                                                    directPlay = false,
                                                    clientVersion =
                                                        activeDirectVod.config.clientVersion.takeIf { it.isNotBlank() },
                                                ),
                                        )
                                    }
                                }
                                timeline.mark(
                                    "RELOAD: the file's tracks didn't match audioIndex=$audioIndex subtitleIndex=$subtitleIndex, " +
                                        "asking for a direct stream from ${positionMs}ms (player was at ${player.currentPosition}ms)",
                                )
                                viewModelScope.launchIO {
                                    val fallbackReloaded =
                                        changeStreams(
                                            item = item,
                                            sourceId = source.id ?: sourceId,
                                            audioIndex = audioIndex,
                                            subtitleIndex = subtitleIndex,
                                            positionMs = positionMs,
                                            enableDirectPlay = false,
                                            enableDirectStream = true,
                                            allowDirectVod = false,
                                            forceReload = true,
                                            cachedSource = source,
                                        )
                                    if (fallbackReloaded) {
                                        prepareAndResumeAfterReload(shouldPlay)
                                    }
                                }
                            }
                        }
                        val onTracksChangedListener =
                            if (transcodeType == PlayMethod.DIRECT_PLAY && (audioIndex != null || subtitleIndex != null)) {
                                TracksChangedListener(
                                    player = player,
                                    audioIndex = audioIndex,
                                    subtitleIndex = subtitleIndex,
                                    source = source,
                                    onFailure = onFailure,
                                )
                            } else if (externalSubtitle != null) {
                                TracksChangedListener(
                                    player = player,
                                    audioIndex = null, // Do not manually activate audio
                                    subtitleIndex = subtitleIndex,
                                    source = source,
                                    onFailure = onFailure,
                                )
                            } else {
                                null
                            }
                        onTracksChangedListener?.let {
                            player.addListener(it)
                            this@PlaybackViewModel.trackChangeListener = it
                        }

                        if (subtitleIndex != null) {
                            viewModelScope.launchIO { loadSubtitleDelay() }
                        }
                    }
                }
                return@withContext reloaded
            }

        /**
         * If direct playing, can try to switch tracks without playback restarting
         * (including when an external subtitle is already loaded and unchanged).
         */
        @OptIn(UnstableApi::class)
        private suspend fun changeStreamsDirectPlay(
            currentPlayback: CurrentPlayback,
            audioIndex: Int?,
            subtitleIndex: Int?,
        ): Boolean =
            withContext(WholphinDispatchers.IO) {
                Timber.v("changeStreams direct play")
                timeline.mark("switching tracks within the direct play, no reload")

                // TODO Better way to handle unsupported types in general is needed
                // This is a workaround for switching to a non AC3 track when the user wants audio transcoded to AC3
                if (preferences.appPreferences.experimentalPreferences.enabled { preferAc3Surround } && audioIndex != null) {
                    currentPlayback.mediaSourceInfo.mediaStreams
                        .orEmpty()
                        .firstOrNull { it.index == audioIndex }
                        ?.let {
                            if (it.channels.gt(2) && it.codec != Codec.Audio.AC3) {
                                // User wants to transcode audio into AC3
                                return@withContext false
                            }
                        }
                }

                val source = currentPlayback.mediaSourceInfo
                val externalSubtitle = source.findExternalSubtitle(subtitleIndex)
                val externalSubtitleUnchanged =
                    externalSubtitle != null &&
                        subtitleIndex == currentPlayback.subtitleIndex &&
                        loadedExternalSubtitleIndex == subtitleIndex

                if (externalSubtitle == null || externalSubtitleUnchanged) {
                    val result =
                        withContext(WholphinDispatchers.Main) {
                            TrackSelectionUtils.createTrackSelections(
                                onMain { player.trackSelectionParameters },
                                onMain { player.currentTracks },
                                audioIndex,
                                subtitleIndex,
                                source,
                            )
                        }
                    if (result.bothSelected) {
                        onMain { player.trackSelectionParameters = result.trackSelectionParameters }
                        Timber.d("Changes tracks audio=$audioIndex, subtitle=$subtitleIndex")
                        _state.update {
                            it.copy(
                                currentPlayback =
                                    (it.currentPlayback ?: currentPlayback).copy(
                                        audioIndex = audioIndex ?: TrackIndex.DISABLED,
                                        subtitleIndex = subtitleIndex ?: TrackIndex.DISABLED,
                                        tracks = checkForSupport(onMain { player.currentTracks }),
                                    ),
                            )
                        }
                        loadSubtitleDelay()
                        return@withContext true
                    }
                } else {
                    Timber.v("changeStreams direct play, different external subtitle was requested")
                }
                return@withContext false
            }

        private suspend fun prepareAndResumeAfterReload(shouldPlay: Boolean) {
            withContext(WholphinDispatchers.Main) {
                player.prepare()
                if (shouldPlay) {
                    player.play()
                }
            }
        }

        internal fun resolveExternalSubtitleFormat(stream: MediaStream): String {
            val fileName = stream.path?.substringAfterLast('/')?.substringAfterLast('\\')
            val pathExt =
                fileName
                    ?.substringAfterLast('.', "")
                    ?.takeIf { it.isNotBlank() }
                    ?.lowercase()
            if (pathExt != null) return pathExt
            return when (val codec = stream.codec?.trim()?.lowercase()) {
                "subrip" -> "srt"
                "webvtt" -> "vtt"
                null, "" -> "srt"
                else -> codec
            }
        }

        internal fun resolveExternalSubtitleUrl(
            itemId: UUID,
            source: MediaSourceInfo,
            fallbackSourceId: String?,
            stream: MediaStream,
        ): String? {
            val deliveryUrl = stream.deliveryUrl?.takeIf { it.isNotBlank() }
            if (deliveryUrl != null) {
                return api.createUrl(deliveryUrl)
            }
            val effectiveSourceId =
                source.id?.takeIf { it.isNotBlank() }
                    ?: fallbackSourceId?.takeIf { it.isNotBlank() }
                    ?: itemId.toString()
            val format = resolveExternalSubtitleFormat(stream)
            return api.subtitleApi.getSubtitleUrl(
                routeItemId = itemId,
                routeMediaSourceId = effectiveSourceId,
                routeIndex = stream.index,
                routeFormat = format,
            )
        }

        fun changeAudioStream(index: Int) {
            viewModelScope.launchIO {
                val currentPlayback = state.value.currentPlayback
                if (currentPlayback != null) {
                    Timber.d("Changing audio track to %s", index)
                    saveTrackSelection(index, MediaStreamType.AUDIO)
                    val (positionMs, shouldPlay) = onMain { player.currentPosition to player.playWhenReady }

                    // Resolve ONLY_FORCED to actual track based on new audio language
                    val resolvedSubtitleIndex =
                        streamChoiceService.resolveSubtitleIndex(
                            source = currentPlayback.mediaSourceInfo,
                            audioStreamIndex = index,
                            item = currentItem.item.data,
                            subtitleIndex = currentPlayback.subtitleIndex,
                            prefs = preferences,
                        )

                    val reloaded =
                        changeStreams(
                            item = currentItem.item,
                            sourceId = currentPlayback.mediaSourceInfo.id,
                            audioIndex = index,
                            subtitleIndex = resolvedSubtitleIndex,
                            positionMs = positionMs,
                            enableDirectPlay = true,
                            cachedSource = currentPlayback.mediaSourceInfo,
                        )
                    if (reloaded) {
                        prepareAndResumeAfterReload(shouldPlay)
                    } else if (currentPlayback.subtitleIndex == TrackIndex.ONLY_FORCED) {
                        _state.update {
                            it.copy(
                                currentPlayback =
                                    it.currentPlayback?.copy(
                                        audioIndex = index,
                                        subtitleIndex = TrackIndex.ONLY_FORCED,
                                    ),
                            )
                        }
                    }
                } else {
                    Timber.w("Trying to change audio, but currentPlayback is null")
                }
            }
        }

        fun changeSubtitleStream(index: Int): Job =
            viewModelScope.launchIO {
                val currentPlayback = state.value.currentPlayback
                if (currentPlayback != null) {
                    Timber.d("Changing subtitle track to %s", index)
                    saveTrackSelection(index, MediaStreamType.SUBTITLE)
                    val (positionMs, shouldPlay) = onMain { player.currentPosition to player.playWhenReady }

                    // Resolve ONLY_FORCED to actual track index for playback
                    val resolvedIndex =
                        streamChoiceService.resolveSubtitleIndex(
                            source = currentPlayback.mediaSourceInfo,
                            audioStreamIndex = currentPlayback.audioIndex,
                            item = currentItem.item.data,
                            subtitleIndex = index,
                            prefs = preferences,
                        )

                    val reloaded =
                        changeStreams(
                            item = currentItem.item,
                            sourceId = currentPlayback.mediaSourceInfo.id,
                            audioIndex = currentPlayback.audioIndex,
                            subtitleIndex = resolvedIndex,
                            positionMs = positionMs,
                            enableDirectPlay = true,
                            cachedSource = currentPlayback.mediaSourceInfo,
                        )
                    if (reloaded) {
                        prepareAndResumeAfterReload(shouldPlay)
                    } else if (index == TrackIndex.ONLY_FORCED) {
                        _state.update {
                            it.copy(
                                currentPlayback = it.currentPlayback?.copy(subtitleIndex = index),
                            )
                        }
                    }
                } else {
                    Timber.w("Trying to change subtitle, but currentPlayback is null")
                }
            }

        fun changeMaxBitrate(newMaxBitrate: Long) {
            viewModelScope.launchIO {
                val currentPlayback = state.value.currentPlayback
                if (currentPlayback != null) {
                    Timber.d("Changing bitrate to %s", newMaxBitrate)
                    val (positionMs, shouldPlay) = onMain { player.currentPosition to player.playWhenReady }
                    val reloaded =
                        changeStreams(
                            item = currentItem.item,
                            sourceId = currentPlayback.mediaSourceInfo.id,
                            audioIndex = currentPlayback.audioIndex,
                            subtitleIndex = currentPlayback.subtitleIndex,
                            positionMs = positionMs,
                            enableDirectPlay = true,
                            maxBitrate = newMaxBitrate,
                            cachedSource = currentPlayback.mediaSourceInfo,
                        )
                    if (reloaded) {
                        prepareAndResumeAfterReload(shouldPlay)
                    }
                } else {
                    Timber.w("Trying to change bitrate, but currentPlayback is null")
                }
            }
        }

        internal suspend fun saveTrackSelection(
            trackIndex: Int,
            type: MediaStreamType,
        ) {
            val itemPlayback =
                itemPlaybackRepository.saveTrackSelection(
                    item = currentItem.item,
                    itemPlayback = state.value.currentItemPlayback,
                    trackIndex = trackIndex,
                    type = type,
                )
            _state.update {
                it.copy(
                    currentItemPlayback = itemPlayback,
                )
            }
        }

        private suspend fun prefetchTrickplay(
            duration: Duration,
            trickplayInfo: TrickplayInfoDto,
            mediaSourceId: UUID?,
        ) {
            val tilesPerImage = trickplayInfo.tileWidth * trickplayInfo.tileHeight
            val totalCount =
                (duration.inWholeMilliseconds / trickplayInfo.interval).toInt() / tilesPerImage + 1
            (0..<totalCount).forEach {
                val url = getTrickplayUrl(it, trickplayInfo, mediaSourceId)
                context.imageLoader.enqueue(
                    ImageRequest
                        .Builder(context)
                        .data(url)
                        .size(Size.ORIGINAL)
                        .build(),
                )
            }
        }

        fun getTrickplayUrl(
            index: Int,
            trickPlayInfo: TrickplayInfoDto? = state.value.currentMediaInfo.trickPlayInfo,
            mediaSourceId: UUID? =
                state.value.currentPlayback
                    ?.mediaSourceInfo
                    ?.id
                    ?.toUUIDOrNull(),
        ): String? =
            trickPlayInfo?.let {
                val itemId = currentItem.id
                return api.trickPlayApi.getTrickplayTileImageUrl(
                    itemId,
                    trickPlayInfo.width,
                    index,
                    mediaSourceId,
                )
            }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                // A live stream that stops feeding does not necessarily report an error, so a
                // buffer that never ends is the only sign that anything is wrong
                Player.STATE_BUFFERING -> {
                    armLiveTvStallWatchdog()
                }

                Player.STATE_READY -> {
                    liveTvStarted = true
                    cancelLiveTvStallWatchdog()
                    directVodSession?.startupMetrics?.markReady()
                }

                Player.STATE_IDLE -> {
                    cancelLiveTvStallWatchdog()
                }
            }
            if (playbackState == Player.STATE_ENDED) {
                Timber.v("Playback state is STATE_ENDED")
                viewModelScope.launchDefault {
                    when (val nextItem = state.value.nextItem()) {
                        is PlaylistItem.Intro -> {
                            Timber.v("Next item is intro, so playing immediately")
                            playNextUp()
                        }

                        is PlaylistItem.Media -> {
                            val prefs = preferences.appPreferences.playbackPreferences
                            when {
                                currentItem is PlaylistItem.Intro -> {
                                    Timber.v("Current item is intro, so playing next up immediately")
                                    playNextUp()
                                }

                                prefs.showNextUpWhen == ShowNextUpWhen.NEXT_UP_NEVER && !prefs.autoPlayNext -> {
                                    Timber.v("Never show or auto play next up, returning")
                                    navigationManager.goBack()
                                }

                                prefs.showNextUpWhen != ShowNextUpWhen.NEXT_UP_NEVER -> {
                                    Timber.v("Setting next up to ${nextItem.id}")
                                    _state.update { it.copy(nextUp = nextItem.item) }
                                }

                                else -> {
                                    controllerViewState.showControls()
                                }
                            }
                        }

                        null -> {
                            Timber.v("No next up")
                            navigationManager.goBack()
                        }
                    }
                }
            }
        }

        // Variables for tracking segment state
        @VisibleForTesting
        internal var segmentJob: Job? = null
        private val autoSkippedSegments = mutableSetOf<UUID>()
        private val outroShownSegments = mutableSetOf<UUID>()

        /**
         * Cancels listening for segments and clears current segment state
         */
        private fun resetSegmentState() {
            segmentJob?.cancel()
            autoSkippedSegments.clear()
            outroShownSegments.clear()
            _state.update { it.copy(currentSegment = null, mediaSegments = emptyList()) }
        }

        /**
         * This sets up a coroutine to periodically check whether the current playback progress is within a media segment (intro, outro, etc)
         */
        private fun listenForSegments(itemId: UUID) {
            segmentJob?.cancel()
            segmentJob =
                viewModelScope.launchIO {
                    val prefs = preferences.appPreferences.playbackPreferences
                    val segments by api.mediaSegmentApi.getItemSegments(itemId)
                    if (BuildConfig.GOOSEFLIX) _state.update { it.copy(mediaSegments = segments.items) }
                    if (segments.items.isNotEmpty()) {
                        while (isActive) {
                            delay(500L)
                            val currentTicks =
                                onMain { player.currentPosition.milliseconds.inWholeTicks }
                            val currentSegment =
                                segments.items
                                    .firstOrNull {
                                        it.type != MediaSegmentType.UNKNOWN && currentTicks >= it.startTicks && currentTicks < it.endTicks
                                    }
                            if (currentSegment != null &&
                                currentSegment.itemId == this@PlaybackViewModel.itemId
                            ) {
                                if (currentSegment.id !=
                                    state.value.currentSegment
                                        ?.segment
                                        ?.id
                                ) {
                                    Timber.d(
                                        "Found media segment for %s: %s, %s",
                                        currentSegment.itemId,
                                        currentSegment.id,
                                        currentSegment.type,
                                    )
                                }
                                val state = state.value

                                if (currentSegment.type == MediaSegmentType.OUTRO &&
                                    prefs.showNextUpWhen == ShowNextUpWhen.DURING_CREDITS &&
                                    state.hasNext &&
                                    outroShownSegments.add(currentSegment.id)
                                ) {
                                    val nextItem = state.nextItem()
                                    if (nextItem is PlaylistItem.Media) {
                                        Timber.v("Setting next up during outro to ${nextItem?.id}")
                                        _state.update { it.copy(nextUp = nextItem.item) }
                                    }
                                } else {
                                    val behavior =
                                        if (BuildConfig.GOOSEFLIX) {
                                            // Fork: this show's own choice first (Settings → Skipping)
                                            effectiveSkip(prefs, currentSegment.type)
                                        } else {
                                            when (currentSegment.type) {
                                                MediaSegmentType.COMMERCIAL -> prefs.skipCommercials
                                                MediaSegmentType.PREVIEW -> prefs.skipPreviews
                                                MediaSegmentType.RECAP -> prefs.skipRecaps
                                                MediaSegmentType.OUTRO -> prefs.skipOutros
                                                MediaSegmentType.INTRO -> prefs.skipIntros
                                                MediaSegmentType.UNKNOWN -> SkipSegmentBehavior.IGNORE
                                            }
                                        }
                                    withContext(WholphinDispatchers.Main) {
                                        val newSegment =
                                            when (behavior) {
                                                SkipSegmentBehavior.AUTO_SKIP -> {
                                                    if (autoSkippedSegments.add(currentSegment.id)) {
                                                        onMain {
                                                            timeline.mark(
                                                                "auto-skipping ${currentSegment.type} to ${currentSegment.endTicks.ticks.inWholeMilliseconds}ms",
                                                            )
                                                            player.seekTo(skipTargetMs(currentSegment))
                                                        }
                                                    }
                                                    MediaSegmentState(currentSegment, true)
                                                }

                                                SkipSegmentBehavior.ASK_TO_SKIP -> {
                                                    MediaSegmentState(
                                                        currentSegment,
                                                        autoSkippedSegments.contains(currentSegment.id),
                                                    )
                                                }

                                                else -> {
                                                    null
                                                }
                                            }
                                        _state.update { it.copy(currentSegment = newSegment) }
                                    }
                                }
                            } else if (currentSegment == null) {
                                _state.update { it.copy(currentSegment = null) }
                            }
                        }
                    }
                }
        }

        fun updateSegment(
            segmentId: UUID?,
            dismissed: Boolean,
        ) {
            viewModelScope.launchDefault {
                val segment = state.value.currentSegment?.segment
                if (segment != null && segment.id == segmentId) {
                    autoSkippedSegments.add(segment.id)
                    if (dismissed) {
                        _state.update { it.copy(currentSegment = it.currentSegment?.copy(interacted = true)) }
                    } else {
                        _state.update { it.copy(currentSegment = null) }
                        onMain {
                            timeline.mark("skipping ${segment.type} to ${segment.endTicks.ticks.inWholeMilliseconds}ms")
                            player.seekTo(skipTargetMs(segment))
                        }
                    }
                }
            }
        }

        /**
         * Fork (GooseFlix): where skipping [segment] lands. Upstream: just past its end. GooseFlix:
         * also past the segments right after it that the user auto-skips, and the end of the episode
         * when only a few seconds would be left, so the next episode starts at once.
         * Must be called on the main thread (reads the player).
         */
        fun skipTargetMs(segment: MediaSegmentDto): Long {
            val end = segment.endTicks.ticks.inWholeMilliseconds + 1
            if (!BuildConfig.GOOSEFLIX) return end
            val prefs = preferences.appPreferences.playbackPreferences
            val autoSkipped =
                state.value.mediaSegments
                    .filter { it.id != segment.id && effectiveSkip(prefs, it.type) == SkipSegmentBehavior.AUTO_SKIP }
                    .map { it.startTicks.ticks.inWholeMilliseconds to it.endTicks.ticks.inWholeMilliseconds }
            return NextEpisodePreload.skipTargetMs(end, player.duration, autoSkipped)
        }

        // Fork (GooseFlix): this show's own skip choices (player Settings → Skipping), by segment type
        private var skipKey: String? = null
        private val _skipOverrides = MutableStateFlow<Map<MediaSegmentType, SkipSegmentBehavior>>(emptyMap())
        val skipOverrides: StateFlow<Map<MediaSegmentType, SkipSegmentBehavior>> = _skipOverrides

        /** The show's choice for [type], else the global Skip setting */
        private fun effectiveSkip(
            prefs: PlaybackPreferences,
            type: MediaSegmentType,
        ): SkipSegmentBehavior = _skipOverrides.value[type] ?: segmentBehavior(prefs, type)

        /** The global Skip settings by segment type, for the Skipping menu */
        fun skipDefaults(): Map<MediaSegmentType, SkipSegmentBehavior> {
            val prefs = preferences.appPreferences.playbackPreferences
            return SKIPPABLE_TYPES.associateWith { segmentBehavior(prefs, it) }
        }

        /** An episode's choices are its show's; a movie's its own */
        private fun skipKeyFor(item: BaseItem): String = (item.data.seriesId ?: item.id).toString()

        private fun loadSkipOverrides(item: BaseItem) {
            val key = skipKeyFor(item)
            if (key == skipKey) return
            skipKey = key
            _skipOverrides.value = emptyMap()
            viewModelScope.launchIO {
                val overrides = skipOverridesService.load(key)
                if (skipKey == key) _skipOverrides.value = overrides
            }
        }

        /** Sets (or with null clears) this show's choice for a segment type, for the rest of the episode too */
        fun setSkipOverride(
            type: MediaSegmentType,
            behavior: SkipSegmentBehavior?,
        ) {
            val key = skipKey ?: return
            val updated = _skipOverrides.value.toMutableMap().apply { if (behavior == null) remove(type) else put(type, behavior) }
            _skipOverrides.value = updated
            // A segment already offered or skipped under the old choice is judged again
            autoSkippedSegments.clear()
            viewModelScope.launchIO(ExceptionHandler(autoToast = true)) {
                skipOverridesService.save(key, updated)
            }
        }

        private fun segmentBehavior(
            prefs: PlaybackPreferences,
            type: MediaSegmentType,
        ): SkipSegmentBehavior =
            when (type) {
                MediaSegmentType.COMMERCIAL -> prefs.skipCommercials
                MediaSegmentType.PREVIEW -> prefs.skipPreviews
                MediaSegmentType.RECAP -> prefs.skipRecaps
                MediaSegmentType.OUTRO -> prefs.skipOutros
                MediaSegmentType.INTRO -> prefs.skipIntros
                MediaSegmentType.UNKNOWN -> SkipSegmentBehavior.IGNORE
            }

        // Fork (GooseFlix): "Preload next episode" (experimental), see NextEpisodePreload
        private var preloadJob: Job? = null

        /**
         * Watches the current item's position and, at [NextEpisodePreload.triggerAtMs], warms up the
         * next episode once: Jellyfin's playback decision for it, and the start of its file. Only
         * when the next item would play (auto-play or Next Up), never for live TV.
         */
        private fun watchForPreload(item: BaseItem) {
            preloadJob?.cancel()
            if (!preferences.appPreferences.experimentalPreferences.enabled { preloadNextEpisode }) return
            if (item.type.isLiveTvStream) return
            val playbackPrefs = preferences.appPreferences.playbackPreferences
            if (!playbackPrefs.autoPlayNext && playbackPrefs.showNextUpWhen == ShowNextUpWhen.NEXT_UP_NEVER) return
            preloadJob =
                viewModelScope.launchIO {
                    while (isActive) {
                        delay(2.seconds)
                        if (this@PlaybackViewModel.itemId != item.id) return@launchIO
                        val (position, duration) = onMain { player.currentPosition to player.duration }
                        val outroStart =
                            state.value.mediaSegments
                                .filter { it.type == MediaSegmentType.OUTRO }
                                .minOfOrNull { it.startTicks.ticks.inWholeMilliseconds }
                        val trigger = NextEpisodePreload.triggerAtMs(duration, outroStart) ?: continue
                        if (position < trigger) continue
                        val next = (state.value.nextItem() as? PlaylistItem.Media)?.item ?: return@launchIO
                        warmUp(next)
                        return@launchIO
                    }
                }
        }

        private suspend fun warmUp(next: BaseItem) {
            val started = android.os.SystemClock.elapsedRealtime()
            timeline.mark("preloading next episode '${next.name}' (${next.id})")
            try {
                val itemPlayback =
                    serverRepository.currentUser?.let { user ->
                        itemPlaybackDao.getItem(user, next.data.id)?.takeIf { it.sourceId != null }
                    }
                val chosen = streamChoiceService.chooseSource(next.data, itemPlayback)
                val response by
                    api.mediaInfoApi.getPostedPlaybackInfo(
                        next.id,
                        PlaybackInfoDto(
                            startTimeTicks = null,
                            deviceProfile =
                                if (currentPlayer.value?.backend == PlayerBackend.MPV) {
                                    mpvDeviceProfile(supportsAVCHigh10 = deviceProfileService.supportsAVCHigh10)
                                } else {
                                    deviceProfileService.getOrCreateDeviceProfile(
                                        preferences.appPreferences,
                                        serverRepository.currentServer?.serverVersion,
                                    )
                                },
                            mediaSourceId = chosen?.id,
                            maxStreamingBitrate = state.value.maxBitrate.toInt(),
                            enableDirectPlay = !forceTranscoding,
                            enableDirectStream = !forceTranscoding,
                            allowVideoStreamCopy = !forceTranscoding,
                            allowAudioStreamCopy = !forceTranscoding,
                            enableTranscoding = true,
                            // Don't open anything: this is only a look ahead
                            autoOpenLiveStream = false,
                        ),
                    )
                val source = response.mediaSources.firstOrNull()
                // Only a file that plays as it is is read ahead; starting a transcode early would
                // load the server for an episode that may never be played
                val read =
                    if (source?.supportsDirectPlay == true) {
                        val remote = source.isRemote && !source.path.isNullOrBlank()
                        val url =
                            if (remote) {
                                source.path!!
                            } else {
                                api.videoApi.getVideoStreamUrl(
                                    itemId = next.id,
                                    mediaSourceId = source.id,
                                    static = true,
                                    tag = source.eTag,
                                )
                            }
                        nextEpisodePreload.readAhead(url, jellyfin = !remote)
                    } else {
                        -1L
                    }
                timeline.mark(
                    "next episode warmed in ${android.os.SystemClock.elapsedRealtime() - started}ms " +
                        "(directPlay=${source?.supportsDirectPlay}, read ${if (read >= 0) read / 1024 else -1}KB)",
                )
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "Preload of the next episode failed")
                timeline.mark("next episode preload failed: ${ex.javaClass.simpleName}")
            }
        }

        private fun listenForTranscodeReason(): Job =
            viewModelScope.launchIO {
                state.map { it.currentPlayback }.collectLatest {
                    if (it != null && it.playMethod == PlayMethod.TRANSCODE && it.transcodeInfo == null) {
                        try {
                            var transcodeInfo = it.transcodeInfo
                            while (isActive && transcodeInfo == null) {
                                delay(2.seconds)
                                transcodeInfo =
                                    api.sessionApi
                                        .getSessions(deviceId = deviceInfo.id)
                                        .content
                                        .firstOrNull()
                                        ?.transcodingInfo
                                if (transcodeInfo == null) delay(3.seconds)
                            }
                            Timber.v("transcodeInfo=$transcodeInfo")
                            updateCurrentPlayback { current ->
                                current?.copy(transcodeInfo = transcodeInfo)
                            }
                        } catch (ex: Exception) {
                            if (ex !is CancellationException) {
                                Timber.w(ex, "Exception trying to get session info")
                                updateCurrentPlayback { current ->
                                    current?.copy(transcodeInfo = null)
                                }
                            }
                        }
                    }
                }
            }

        private var lastInteractionDate: Date = Date()

        /**
         * Tracks interactions with the UI for passout protection
         */
        fun reportInteraction() {
//            Timber.v("reportInteraction")
            lastInteractionDate = Date()
            stillWatchingSeconds.value = null
        }

        fun shouldAutoPlayNextUp(): Boolean =
            preferences.appPreferences.playbackPreferences.let {
                it.autoPlayNext &&
                    // Fork: unless passout protection is set to cover live TV only
                    if (it.passOutProtectionMs > 0 && it.passOutScope != PassOutScope.PASS_OUT_LIVE_TV) {
                        (Date().time - lastInteractionDate.time) < it.passOutProtectionMs
                    } else {
                        true
                    }
            }

        fun playNextUp() {
            viewModelScope.launchDefault {
                playlistMutex.withLock {
                    val state = state.value
                    if (state.hasNext) {
                        cancelUpNextEpisode()
                        val nextIndex = state.playlistIndex + 1
                        val item = state.playlist.items[nextIndex]
                        _state.update { it.copy(playlistIndex = nextIndex) }
                        playlistJob?.cancel()
                        playlistJob =
                            viewModelScope.launchDefault {
                                val played = play(item, 0)
                                if (!played) {
                                    playNextUp()
                                }
                            }
                    } else {
                        Timber.w("Attempting to play next, but there are no more items")
                        return@launchDefault
                    }
                }
            }
        }

        fun playPrevious() {
            viewModelScope.launchDefault {
                playlistMutex.withLock {
                    val state = state.value
                    if (state.hasPrevious) {
                        cancelUpNextEpisode()
                        val previousIndex = state.playlistIndex - 1
                        val item = state.playlist.items[previousIndex]
                        _state.update { it.copy(playlistIndex = previousIndex) }
                        playlistJob?.cancel()
                        playlistJob =
                            viewModelScope.launchDefault {
                                val played = play(item, 0)
                                if (!played) {
                                    playPrevious()
                                }
                            }
                    } else {
                        Timber.w("Attempting to play previous, but there is none")
                        return@launchDefault
                    }
                }
            }
        }

        suspend fun cancelUpNextEpisode() {
            _state.update { it.copy(nextUp = null) }
        }

        fun playItemInPlaylist(item: BaseItem) {
            viewModelScope.launchDefault {
                playlistMutex.withLock {
                    val state = state.value
                    val index = state.playlist.items.indexOfFirst { it.id == item.id }
                    if (index in state.playlist.items.indices) {
                        val toPlay = state.playlist.items[index]
                        _state.update { it.copy(playlistIndex = index) }
                        playlistJob?.cancel()
                        playlistJob =
                            viewModelScope.launchDefault {
                                val played = play(toPlay, 0)
                                if (!played) {
                                    playNextUp()
                                }
                            }
                    } else {
                        Timber.w("Item not found in playlist %s", item.id)
                        return@launchDefault
                    }
                }
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            updateCurrentPlayback {
                it?.copy(
                    tracks = checkForSupport(tracks),
                )
            }
        }

        override fun onCues(cueGroup: CueGroup) {
            _state.update { it.copy(subtitleCues = cueGroup.cues) }
        }

        override fun onRenderedFirstFrame() {
            pendingTrickplayPrefetch?.let { prefetch ->
                pendingTrickplayPrefetch = null
                prefetch()
            }
            directVodSession?.let { session ->
                session.firstFrameRendered = true
                session.startupMetrics?.let { metrics ->
                    metrics.markFirstFrame()
                    timeline.mark(metrics.toLogSummary(session.itemId.toString()))
                }
            }
        }

        private fun buildDirectVodConfig(): DirectVodConfig {
            val playbackPrefs = preferences.appPreferences.playbackPreferences
            val defaultBaseUrl =
                BuildConfig.SCUFFED_BASE_URL.ifBlank { GooseFlixDirectVodClient.DEFAULT_SCUFFED_BASE_URL }
            val baseUrl =
                GooseFlixDirectVodClient.normalizeBaseUrl(
                    configuredUrl = playbackPrefs.directTorboxVodScuffedUrl,
                    fallbackUrl = defaultBaseUrl,
                )
            return DirectVodConfig(
                enabled = BuildConfig.GOOSEFLIX && playbackPrefs.directTorboxVodEnabled,
                baseUrl = baseUrl,
                accessToken = serverRepository.currentUser?.accessToken.orEmpty(),
                clientVersion = BuildConfig.VERSION_NAME,
            )
        }

        private fun releaseDirectVodTelemetry(sendStop: Boolean) {
            directVodTelemetryListener?.let { listener ->
                listener.release(sendStop = sendStop)
                if (this@PlaybackViewModel::player.isInitialized) {
                    player.removeListener(listener)
                }
            }
            directVodTelemetryListener = null
        }

        private fun cancelPrefetchedDirectVodResolve() {
            prefetchedDirectVodResolve?.deferred?.cancel()
            prefetchedDirectVodResolve = null
        }

        override fun onPlayerError(error: PlaybackException) {
            val activeDirectVod = directVodSession
            if (activeDirectVod != null) {
                // Never pass the raw exception to Timber during Direct VOD playback: Media3
                // HttpDataSourceException messages can embed the signed CDN stream_url.
                Timber.w("DirectVod playback error: code=%d (%s)", error.errorCode, error.errorCodeName)
            } else {
                Timber.e(error, "Playback error")
            }
            viewModelScope.launch(WholphinDispatchers.Main + ExceptionHandler()) {
                // Live TV gets its own recovery: straight to a transcode if it never started,
                // reconnecting if it was playing. See recoverLiveTvStream.
                if (recoverLiveTvStream()) {
                    return@launch
                }
                if (activeDirectVod != null && !activeDirectVod.firstFrameRendered && !activeDirectVod.fallbackTriggered) {
                    activeDirectVod.fallbackTriggered = true
                    directVodSession = null
                    releaseDirectVodTelemetry(sendStop = false)
                    val reason = "player_error_${error.errorCodeName}"
                    Timber.w(
                        "DirectVod pre-first-frame error (%s) for %s; silently falling back to stock Jellyfin",
                        reason,
                        activeDirectVod.itemId,
                    )
                    timeline.mark(
                        "RELOAD: direct-vod pre-first-frame error ($reason), silently falling back to stock Jellyfin",
                    )
                    viewModelScope.launchIO {
                        directVodClient.sendTelemetry(
                            config = activeDirectVod.config,
                            payload =
                                DirectVodTelemetryRequest(
                                    itemId = activeDirectVod.itemId.toString(),
                                    event = DirectVodTelemetryEvent.FALLBACK.wireValue,
                                    positionTicks = activeDirectVod.startPositionMs.milliseconds.inWholeTicks,
                                    durationTicks = activeDirectVod.durationTicks,
                                    reason = reason,
                                    directPlay = false,
                                    clientVersion =
                                        activeDirectVod.config.clientVersion.takeIf { it.isNotBlank() },
                                ),
                        )
                    }
                    changeStreams(
                        item = currentItem.item,
                        sourceId = activeDirectVod.sourceId,
                        audioIndex = activeDirectVod.audioIndex,
                        subtitleIndex = activeDirectVod.subtitleIndex,
                        positionMs =
                            if (activeDirectVod.startPositionMs > 0L) {
                                activeDirectVod.startPositionMs
                            } else {
                                C.TIME_UNSET
                            },
                        enableDirectPlay = !forceTranscoding,
                        enableDirectStream = !forceTranscoding,
                        allowDirectVod = false,
                        forceReload = true,
                    )
                    withContext(WholphinDispatchers.Main) {
                        player.prepare()
                        player.play()
                    }
                    return@launch
                }
                state.value.currentPlayback?.let {
                    when (it.playMethod) {
                        PlayMethod.TRANSCODE -> {
                            _state.update {
                                it.copy(
                                    loading =
                                        LoadingState.Error(
                                            "Error during playback",
                                            error,
                                        ),
                                )
                            }
                        }

                        PlayMethod.DIRECT_STREAM, PlayMethod.DIRECT_PLAY -> {
                            Timber.w("Playback error during ${it.playMethod}, falling back to transcoding")
                            timeline.mark("RELOAD: error during ${it.playMethod} at ${player.currentPosition}ms, asking for a transcode")
                            val currentPlayback = state.value.currentPlayback
                            if (currentPlayback == null) {
                                Timber.w("Playback error, currentPlayback is null")
                            }
                            changeStreams(
                                item = currentItem.item,
                                sourceId = currentPlayback?.mediaSourceInfo?.id,
                                audioIndex = currentPlayback?.audioIndex,
                                subtitleIndex = currentPlayback?.subtitleIndex,
                                // A position within a live stream means nothing to the new one,
                                // so live TV starts at the live edge instead
                                positionMs =
                                    if (currentItem.item.type.isLiveTvStream) {
                                        C.TIME_UNSET
                                    } else {
                                        player.currentPosition
                                    },
                                enableDirectPlay = false,
                                enableDirectStream = false,
                            )
                            withContext(WholphinDispatchers.Main) {
                                player.prepare()
                                player.play()
                            }
                        }
                    }
                }
            }
        }

        /**
         * Recover a failed live TV stream, if it is live TV and there is anything left to try
         *
         * A channel that failed before it ever played while playing directly goes straight to a
         * server transcode. That failure is almost always a format or URL problem, so asking for
         * the same thing again only fails the same way, more slowly, which is what used to make a
         * channel sit through every reconnect before it finally played. A stream that was already
         * playing and then dropped is reconnected the same way, a few times with a growing wait.
         *
         * Playback is restarted through [play] rather than [Player.prepare] because the server
         * opens a new live stream for each playback request, so the URL the player is holding is
         * dead once the tuner has dropped it. [changeStreams] re-requests playback info too, but
         * it short circuits into [changeStreamsDirectPlay] when the current stream is direct
         * playing, which only swaps track selections on the media item that has already failed.
         *
         * @return true if a restart was scheduled, false if the caller should show the error
         */
        private fun recoverLiveTvStream(): Boolean {
            if (!this::currentItem.isInitialized || !currentItem.item.type.isLiveTvStream) {
                return false
            }
            val channelId = currentItem.item.id
            val playMethod = state.value.currentPlayback?.playMethod
            // An unknown method counts as transcoding, so an unexpected state can only ever
            // reconnect and never loop on the fallback
            val transcoding =
                playMethod == null ||
                    playMethod == PlayMethod.TRANSCODE ||
                    LiveTvTranscodeMemory.needsTranscode(channelId)
            val recovery =
                liveTvRetryPolicy.decide(
                    nowMs = SystemClock.elapsedRealtime(),
                    started = liveTvStarted,
                    transcoding = transcoding,
                )
            when (recovery) {
                LiveTvRecovery.GiveUp -> {
                    Timber.w("Live TV stream failed too many times, giving up")
                    return false
                }

                LiveTvRecovery.FallBackToTranscode -> {
                    Timber.w("Live TV failed to start with %s, falling back to transcoding", playMethod)
                    LiveTvTranscodeMemory.markNeedsTranscode(channelId)
                    stalls.onReconnect()
                    restartLiveTvStream(Duration.ZERO, toast = null)
                }

                is LiveTvRecovery.Reconnect -> {
                    stalls.onReconnect()
                    Timber.i(
                        "Live TV stream failed, restarting in %s (attempt %d of %d)",
                        recovery.delay,
                        recovery.attempt,
                        LIVE_TV_MAX_RETRIES,
                    )
                    restartLiveTvStream(
                        recovery.delay,
                        toast =
                            context.getString(
                                R.string.live_tv_reconnecting,
                                recovery.attempt,
                                LIVE_TV_MAX_RETRIES,
                            ),
                    )
                }
            }
            return true
        }

        /**
         * Close the failed live stream, then play the channel again after [wait]
         *
         * @param toast shown while reconnecting, or null to restart quietly
         */
        private fun restartLiveTvStream(
            wait: Duration,
            toast: String?,
        ) {
            cancelLiveTvStallWatchdog()
            // Show the loading spinner instead of the error page while restarting
            _state.update { it.copy(loading = LoadingState.Loading) }
            liveTvRetryJob?.cancel()
            // Deliberately not registered in [jobs]: play() below can rebuild the player, and
            // disconnectPlayer() cancels everything in [jobs], which would cancel this restart
            // part way through. It is cancelled by release() and by viewModelScope instead.
            liveTvRetryJob =
                viewModelScope.launch(WholphinDispatchers.Main + ExceptionHandler()) {
                    toast?.let { showToast(context, it, Toast.LENGTH_SHORT) }
                    endFailedLiveTvStream()
                    delay(wait)
                    if (!play(currentItem, 0L)) {
                        _state.update {
                            it.copy(loading = LoadingState.Error("Error during playback"))
                        }
                    }
                }
        }

        /**
         * Tell the server the failed live stream is finished, and wait for it to act
         *
         * The stop report is what makes the server close the live stream and kill its transcode.
         * Sending it here, before the next playback request, means the tuner and any upstream
         * connection are free again before that request asks for them. Left to the activity
         * listener, it would only go out after the next stream had already been opened, so for a
         * moment both would be held, which a connection limited source can refuse.
         */
        private suspend fun endFailedLiveTvStream() {
            val playback = state.value.currentPlayback
            withContext(WholphinDispatchers.Main) {
                if (this@PlaybackViewModel::player.isInitialized) {
                    player.stop()
                    activityListener?.let {
                        it.release(reportStopped = false)
                        player.removeListener(it)
                    }
                }
                activityListener = null
            }
            if (playback == null) return
            try {
                withContext(WholphinDispatchers.IO) {
                    api.sessionApi.reportPlaybackStopped(
                        PlaybackStopInfo(
                            itemId = playback.item.id,
                            failed = true,
                            playSessionId = playback.playSessionId,
                            liveStreamId = playback.liveStreamId,
                        ),
                    )
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                // Carry on regardless: the server also expires abandoned streams on its own
                Timber.w(ex, "Could not report the failed live stream as stopped")
            }
        }

        /**
         * Start watching for a live stream that is buffering and never recovers
         *
         * [onPlayerError] only fires when the player actually reports a failure. A live stream can
         * instead just stop being fed while the connection stays open, which leaves the player
         * buffering indefinitely with no error to react to. Treating a long enough buffer as a
         * failure routes it into the same recovery. A channel that has not played yet is still
         * tuning in, which can take a while, so it gets the longer [LIVE_TV_START_TIMEOUT].
         */
        private fun armLiveTvStallWatchdog() {
            if (!this::currentItem.isInitialized || !currentItem.item.type.isLiveTvStream) {
                return
            }
            if (liveTvStallJob?.isActive == true) {
                // Already watching this buffer, do not restart the clock
                return
            }
            val timeout = if (liveTvStarted) LIVE_TV_STALL_TIMEOUT else LIVE_TV_START_TIMEOUT
            liveTvStallJob =
                viewModelScope.launch(WholphinDispatchers.Main + ExceptionHandler()) {
                    delay(timeout)
                    // This watch is spent. Clear it before recovering, or the restart's own buffer
                    // would see a still-running job and decline to arm a fresh watchdog.
                    liveTvStallJob = null
                    Timber.w("Live TV stream buffered for %s without recovering, treating as failed", timeout)
                    if (!recoverLiveTvStream()) {
                        _state.update {
                            it.copy(
                                loading = LoadingState.Error("Live TV stream stopped responding"),
                            )
                        }
                    }
                }
        }

        /** Playback recovered or stopped, so stop waiting for it to */
        private fun cancelLiveTvStallWatchdog() {
            liveTvStallJob?.cancel()
            liveTvStallJob = null
        }

        fun release() {
            Timber.v("release")
            cancelLiveTvStallWatchdog()
            liveTvRetryJob?.cancel()
            liveTvRetryJob = null
            disconnectPlayer()
            activityListener = null
        }

        fun subscribeToWebSocket() {
            subscribeJob?.cancel()
            try {
                subscribeJob =
                    viewModelScope.launch {
                        coroutineScope {
                            api.webSocket
                                .subscribe<PlaystateMessage>()
                                .onEach { message ->
                                    message.data?.let { request ->
                                        Timber.v("Received playstate request: %s", request)
                                        withContext(WholphinDispatchers.Main) {
                                            handlePlaystateRequest(request)
                                        }
                                    }
                                }.catch { ex ->
                                    Timber.e(ex, "Error in websocket subscription")
                                }.launchIn(this)
                        }
                    }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.e(ex, "Error in playback websocket subscription")
                if (viewModelScope.isActive) {
                    subscribeToWebSocket()
                }
            }
        }

        private suspend fun handlePlaystateRequest(request: PlaystateRequest) =
            withContext(WholphinDispatchers.Main) {
                when (request.command) {
                    PlaystateCommand.STOP -> {
                        release()
                        navigationManager.goBack()
                    }

                    PlaystateCommand.PAUSE -> {
                        player.pause()
                    }

                    PlaystateCommand.UNPAUSE -> {
                        player.play()
                    }

                    PlaystateCommand.NEXT_TRACK -> {
                        playNextUp()
                    }

                    PlaystateCommand.PREVIOUS_TRACK -> {
                        playPrevious()
                    }

                    PlaystateCommand.SEEK -> {
                        timeline.mark(
                            "remote SEEK command from the server to ${request.seekPositionTicks?.ticks?.inWholeMilliseconds}ms",
                        )
                        request.seekPositionTicks?.ticks?.let {
                            player.seekTo(it.inWholeMilliseconds)
                        }
                    }

                    PlaystateCommand.REWIND -> {
                        player.seekBack(
                            preferences.appPreferences.playbackPreferences.skipBackMs.milliseconds,
                        )
                    }

                    PlaystateCommand.FAST_FORWARD -> {
                        player.seekForward(
                            preferences.appPreferences.playbackPreferences.skipForwardMs.milliseconds,
                        )
                    }

                    PlaystateCommand.PLAY_PAUSE -> {
                        Util.handlePlayPauseButtonAction(player)
                    }
                }
            }

        /**
         * Atomically update [currentMediaInfo]
         */
        internal suspend fun updateCurrentMedia(block: (CurrentMediaInfo) -> CurrentMediaInfo) =
            withContext(WholphinDispatchers.Default) {
                _state.update {
                    it.copy(currentMediaInfo = block.invoke(it.currentMediaInfo))
                }
            }

        private fun updateDecoder(
            decoderName: String,
            type: MediaType,
        ) {
            viewModelScope.launchDefault {
                val codecInfo =
                    MediaCodecList(MediaCodecList.ALL_CODECS)
                        .codecInfos
                        .firstOrNull { !it.isEncoder && it.name == decoderName }
                val decoderString =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        if (codecInfo?.isHardwareAccelerated == true) {
                            "$decoderName (HW)"
                        } else {
                            decoderName
                        }
                    } else {
                        decoderName
                    }
                updateCurrentPlayback {
                    when (type) {
                        MediaType.VIDEO -> it?.copy(videoDecoder = decoderString)
                        MediaType.AUDIO -> it?.copy(audioDecoder = decoderString)
                        else -> throw IllegalArgumentException("Unsupported type: $type")
                    }
                }
            }
        }

        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            Timber.v("onVideoDecoderInitialized: decoder=$decoderName")
            updateDecoder(decoderName, MediaType.VIDEO)
        }

        override fun onVideoDisabled(
            eventTime: AnalyticsListener.EventTime,
            decoderCounters: DecoderCounters,
        ) {
            Timber.d("onVideoDisabled")
            updateCurrentPlayback { it?.copy(videoDecoder = null) }
        }

        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            decoderReuseEvaluation?.let { decoder ->
                if (decoder.result != DecoderReuseEvaluation.REUSE_RESULT_NO) {
                    Timber.d("onVideoInputFormatChanged: decoder=${decoder.decoderName}")
                    updateDecoder(decoder.decoderName, MediaType.VIDEO)
                }
            }
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            Timber.d("decoder: onAudioDecoderInitialized: decoder=$decoderName")
            updateDecoder(decoderName, MediaType.AUDIO)
        }

        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            decoderReuseEvaluation?.let { decoder ->
                if (decoder.result != DecoderReuseEvaluation.REUSE_RESULT_NO) {
                    Timber.d("decoder: onAudioInputFormatChanged: decoder=${decoder.decoderName}")
                    updateDecoder(decoder.decoderName, MediaType.AUDIO)
                }
            }
        }

        override fun onAudioDisabled(
            eventTime: AnalyticsListener.EventTime,
            decoderCounters: DecoderCounters,
        ) {
            Timber.d("decoder: onAudioDisabled")
            updateCurrentPlayback { it?.copy(audioDecoder = null) }
        }

        private var subtitleDelaySaveJob: Job? = null

        fun updateSubtitleDelay(delta: Duration) {
            subtitleDelaySaveJob?.cancel()
            updateCurrentPlayback {
                it?.let {
                    val newDelay = it.subtitleDelay + delta
                    val result = it.copy(subtitleDelay = it.subtitleDelay + delta)
                    subtitleDelaySaveJob =
                        viewModelScope.launchIO {
                            // Debounce & save
                            state.value.currentItemPlayback?.let { item ->
                                delay(1500)
                                itemPlaybackRepository.saveTrackModifications(
                                    item.itemId,
                                    item.subtitleIndex,
                                    newDelay,
                                )
                            }
                        }
                    result
                }
            }
        }

        suspend fun loadSubtitleDelay() {
            state.value.currentPlayback?.let {
                if (it.subtitleIndexEnabled) {
                    val result =
                        itemPlaybackRepository.getTrackModifications(it.item.id, it.subtitleIndex)
                    if (result != null) {
                        Timber.v(
                            "Loading subtitle delay %s for track=%s, itemId=%s",
                            result.delayMs,
                            it.subtitleIndex,
                            it.item.id,
                        )
                        updateCurrentPlayback { it?.copy(subtitleDelay = result.delayMs.milliseconds) }
                    }
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            screensaverService.keepScreenOn(isPlaying)
            updateLiveTvPassout(isPlaying)
        }

        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
            val player = this@PlaybackViewModel.player
            if (availableCommands.contains(Player.COMMAND_PREPARE) && player is MpvPlayer) {
                // MpvPlayer is initialized, so configure subtitles
                Timber.i("Applying subtitle config to MPV")
                viewModelScope.launchDefault {
                    val configuration = context.resources.configuration
                    val density = Density(context.resources.displayMetrics.density)
                    preferences.appPreferences.interfacePreferences.subtitlesPreferences.applyToMpv(
                        configuration,
                        density,
                    )
                    preferences.appPreferences.playbackPreferences.mpvOptions
                        .applyAudioFiltersToMpv()
                }
            }
        }

        fun updateDensity(density: Density) {
            Timber.d("Density changed")
            viewModelScope.launchDefault {
                val availableCommands = onMain { player.availableCommands }
                if (availableCommands.contains(Player.COMMAND_PREPARE) && player is MpvPlayer) {
                    Timber.i("Applying density change for subtitle config to MPV")
                    val configuration = context.resources.configuration
                    preferences.appPreferences.interfacePreferences.subtitlesPreferences.applyToMpv(
                        configuration,
                        density,
                    )
                }
            }
        }

        override fun onBandwidthEstimate(
            eventTime: AnalyticsListener.EventTime,
            totalLoadTimeMs: Int,
            totalBytesLoaded: Long,
            bitrateEstimate: Long,
        ) {
            Timber.v(
                "onBandwidthEstimate: totalLoadTimeMs=%s, totalBytesLoaded=%s, bitrateEstimate=%s",
                totalLoadTimeMs,
                totalBytesLoaded,
                bitrateEstimate,
            )
            if (totalLoadTimeMs > 0 && totalBytesLoaded > 0) {
                _state.update {
                    it.copy(
                        analyticsState =
                            it.analyticsState.copy(
                                bitrate = formatBitrate((totalBytesLoaded.toDouble() / (totalLoadTimeMs / 1000.0) * 8).roundToInt()),
                                bitrateEstimate = formatBitrate(bitrateEstimate.toInt()),
                            ),
                    )
                }
            }
        }

        override fun onDroppedVideoFrames(
            eventTime: AnalyticsListener.EventTime,
            droppedFrames: Int,
            elapsedMs: Long,
        ) {
            _state.update {
                it.copy(
                    analyticsState =
                        it.analyticsState.copy(
                            droppedFrames = it.analyticsState.droppedFrames + droppedFrames,
                        ),
                )
            }
        }

        private data class PrefetchedDirectVodResolve(
            val itemId: UUID,
            val deferred: Deferred<DirectVodResolveResult>,
            val metrics: DirectVodStartupMetrics,
        )

        private data class DirectVodPlaybackSession(
            val itemId: UUID,
            val sourceId: String?,
            val audioIndex: Int?,
            val subtitleIndex: Int?,
            val startPositionMs: Long,
            val durationTicks: Long,
            val config: DirectVodConfig,
            val startupMetrics: DirectVodStartupMetrics? = null,
            var firstFrameRendered: Boolean = false,
            var fallbackTriggered: Boolean = false,
        )

        companion object {
            const val REASON_TRACK_SELECTION_RELOAD = "track_selection_reload"
        }
    }
