package com.github.damontecres.wholphin.ui.main

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.data.model.ServerUserConfig
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.services.BackdropService
import com.github.damontecres.wholphin.services.DatePlayedService
import com.github.damontecres.wholphin.services.FavoriteWatchManager
import com.github.damontecres.wholphin.services.HomeCacheStore
import com.github.damontecres.wholphin.services.HomeDataService
import com.github.damontecres.wholphin.services.HomePageResolvedSettings
import com.github.damontecres.wholphin.services.HomeRowMerge
import com.github.damontecres.wholphin.services.HomeSettingsService
import com.github.damontecres.wholphin.services.LatestNextUpService
import com.github.damontecres.wholphin.services.MediaManagementService
import com.github.damontecres.wholphin.services.NavDrawerService
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.NewEpisodeSeries
import com.github.damontecres.wholphin.services.ServerReportService
import com.github.damontecres.wholphin.services.UserPreferencesService
import com.github.damontecres.wholphin.services.deleteItem
import com.github.damontecres.wholphin.ui.collectLatestIn
import com.github.damontecres.wholphin.ui.combinePair
import com.github.damontecres.wholphin.ui.data.RowColumn
import com.github.damontecres.wholphin.ui.launchDefault
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.ui.util.EmptyStringProvider
import com.github.damontecres.wholphin.util.ExceptionHandler
import com.github.damontecres.wholphin.util.HomeRowLoadingState
import com.github.damontecres.wholphin.util.LoadingState
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemKind
import timber.log.Timber
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

@HiltViewModel
class HomeViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        val navigationManager: NavigationManager,
        val serverRepository: ServerRepository,
        val serverReportService: ServerReportService,
        private val navDrawerService: NavDrawerService,
        private val homeSettingsService: HomeSettingsService,
        private val homeDataService: HomeDataService,
        private val favoriteWatchManager: FavoriteWatchManager,
        private val datePlayedService: DatePlayedService,
        private val backdropService: BackdropService,
        private val userPreferencesService: UserPreferencesService,
        private val mediaManagementService: MediaManagementService,
        private val latestNextUpService: LatestNextUpService,
        private val homeCacheStore: HomeCacheStore,
    ) : ViewModel() {
        private val _state = MutableStateFlow(HomeState.EMPTY)
        val state: StateFlow<HomeState> = _state

        private var dataLoadingJob: Job? = null

        // Fork: SWR cache lifecycle & Option 1 focus-safe Recently Added prepend tracking
        @VisibleForTesting
        internal var clockMs: () -> Long = System::currentTimeMillis

        private val rowFetchedAt = ConcurrentHashMap<String, Long>()
        private val dirtyRowKeys = ConcurrentHashMap.newKeySet<String>()

        @Volatile private var dirtyWatchingRows = false

        @Volatile private var forceRevalidateNext = false

        @Volatile private var isColdStartLoad = true

        @Volatile private var lastActiveServerUser: Pair<UUID, UUID>? = null

        @Volatile private var focusedRowKey: String? = null

        @Volatile private var lastLoadCompletedAtMs: Long = 0L

        init {
            datePlayedService.invalidateAll()
            if (BuildConfig.GOOSEFLIX) {
                // Fork: immediately hydrate disk-cached rows on cold start / user or server switch
                // without waiting for serverPluginApi.checkInstalled() or remote HomeSettingsService
                serverRepository.current.collectLatestIn(viewModelScope) { current ->
                    val targetKey = current?.let { it.server.id to it.user.id }
                    if (targetKey == null) {
                        if (lastActiveServerUser != null) {
                            Timber.d("SWR: session cleared; resetting home state")
                            resetSessionState()
                        }
                        return@collectLatestIn
                    }
                    if (targetKey != lastActiveServerUser) {
                        Timber.d("SWR: active session changed to %s/%s", targetKey.first, targetKey.second)
                        resetSessionState()
                        lastActiveServerUser = targetKey
                        hydrateFromCache(targetKey.first, targetKey.second)
                    }
                }
            }
            serverRepository.currentUserDtoFlow
                .combinePair(homeSettingsService.currentSettings)
                .collectLatestIn(viewModelScope) { (userDto, settings) ->
                    Timber.v(
                        "Got new userDto & settings, userId=%s, settings?=%s",
                        userDto?.id,
                        settings != HomePageResolvedSettings.EMPTY,
                    )
//                    Timber.v("userDto=%s", userDto)
                    dataLoadingJob?.cancel()
                    if (userDto == null) {
                        Timber.d("UserDto is null")
                        _state.update { HomeState.EMPTY }
                        return@collectLatestIn
                    }
                    if (settings == HomePageResolvedSettings.EMPTY) {
                        Timber.d("Home settings are empty")
                        // Fork: keep cached snapshot rendered while UserSwitchListener /
                        // HomeSettingsService resolves authoritative settings in the background
                        if (!isHoldingValidCacheFor(userDto.id)) {
                            _state.update { HomeState.EMPTY }
                        }
                        return@collectLatestIn
                    }
                    if (userDto.id != settings.userId) {
                        Timber.d("User IDs don't match: %s vs %s", userDto?.id, settings.userId)
                        if (!isHoldingValidCacheFor(userDto.id)) {
                            _state.update { HomeState.EMPTY }
                        }
                        return@collectLatestIn
                    }
                    if (state.value.settings.userId != settings.userId) {
                        Timber.d("User changed")
                        if (BuildConfig.GOOSEFLIX) {
                            NewEpisodeSeries.clear()
                            rowFetchedAt.clear()
                            dirtyRowKeys.clear()
                            focusedRowKey = null
                            isColdStartLoad = true
                        }
                        _state.update { HomeState.EMPTY }
                    }
                    dataLoadingJob =
                        viewModelScope.launchIO {
                            loadHomeRows(userDto, settings)
                        }
                }
        }

        private fun isHoldingValidCacheFor(userId: UUID): Boolean =
            BuildConfig.GOOSEFLIX &&
                _state.value.isCachedSnapshot &&
                _state.value.loadingState == LoadingState.Success &&
                _state.value.settings.userId == userId

        private fun resetSessionState() {
            dataLoadingJob?.cancel()
            lastActiveServerUser = null
            focusedRowKey = null
            rowFetchedAt.clear()
            dirtyRowKeys.clear()
            dirtyWatchingRows = false
            isColdStartLoad = true
            lastLoadCompletedAtMs = 0L
            NewEpisodeSeries.clear()
            _state.update { HomeState.EMPTY }
        }

        private suspend fun hydrateFromCache(
            serverId: UUID,
            userId: UUID,
        ) {
            val snapshot =
                withContext(WholphinDispatchers.IO) {
                    homeCacheStore.read(serverId, userId)
                } ?: return
            if (lastActiveServerUser != (serverId to userId)) return
            val current = _state.value
            if (current.loadingState == LoadingState.Success && !current.isCachedSnapshot && current.settings.userId == userId) {
                return
            }
            NewEpisodeSeries.hydrate(snapshot.newEpisodeLabels)
            rowFetchedAt.clear()
            snapshot.rows.forEach { row ->
                rowFetchedAt[row.rowKey] = row.fetchedAtEpochMs
            }
            val cachedSettings = homeCacheStore.toResolvedSettings(snapshot)
            val cachedRows = homeCacheStore.toHomeRowLoadingStates(snapshot)
            val cachedKeys = snapshot.rows.map { it.rowKey }
            Timber.tag("GooseFlixHome").i("cache hit (%d rows) for %s/%s", cachedRows.size, serverId, userId)
            _state.update {
                HomeState(
                    loadingState = LoadingState.Success,
                    refreshState = LoadingState.Loading,
                    homeRows = cachedRows,
                    settings = cachedSettings,
                    rowKeys = cachedKeys,
                    isCachedSnapshot = true,
                    pendingUpdates = emptyMap(),
                )
            }
        }

        fun init() {
            viewModelScope.launchIO {
                Timber.d("init HomeViewModel")
                serverRepository.currentUserDto?.let { userDto ->
                    val hasDirtyOrForce =
                        BuildConfig.GOOSEFLIX && (dirtyWatchingRows || dirtyRowKeys.isNotEmpty() || forceRevalidateNext)
                    if (BuildConfig.GOOSEFLIX && !hasDirtyOrForce && lastLoadCompletedAtMs > 0L) {
                        val sinceLast = clockMs() - lastLoadCompletedAtMs
                        if (sinceLast in 0L until INIT_DEBOUNCE_MS) {
                            Timber.v("init debounced (%dms since last load)", sinceLast)
                            return@launchIO
                        }
                    }
                    if (dataLoadingJob?.isActive == false) {
                        val settings =
                            homeSettingsService.currentSettings.first { it != HomePageResolvedSettings.EMPTY }
                        if (userDto.id == settings.userId) {
                            dataLoadingJob =
                                viewModelScope.launchIO {
                                    loadHomeRows(userDto, settings)
                                }
                        } else {
                            Timber.d(
                                "Init user IDs don't match: %s vs %s",
                                userDto.id,
                                settings.userId,
                            )
                        }
                    } else {
                        Timber.v("Data loading job is active")
                    }
                }
            }
        }

        /**
         * Fork (Option 1): tracks which row currently holds D-pad focus. Leaving a row that has a
         * staged Recently Added prepend commits it automatically so the user never sees a focus jump.
         */
        fun onRowFocusChanged(rowKey: String?) {
            val previous = focusedRowKey
            focusedRowKey = rowKey
            if (previous != null && previous != rowKey && _state.value.pendingUpdates.containsKey(previous)) {
                commitPendingRow(previous)
            }
        }

        /**
         * Fork (Option 1): commits a staged Recently Added / Recently Released prepend for [rowKey]
         * (triggered on row blur or pressing Left on tile 0) and updates the persisted cache.
         */
        fun commitPendingRow(rowKey: String) {
            var committed = false
            _state.update { state ->
                val pending = state.pendingUpdates[rowKey] ?: return@update state
                val index = state.rowKeys.indexOf(rowKey)
                val nextPending = state.pendingUpdates - rowKey
                if (index < 0 || index >= state.homeRows.size) {
                    return@update state.copy(pendingUpdates = nextPending)
                }
                committed = true
                rowFetchedAt[rowKey] = pending.fetchedAtEpochMs
                val updatedRows =
                    state.homeRows.toMutableList().apply {
                        set(index, pending.rowState)
                    }
                state.copy(
                    homeRows = updatedRows,
                    pendingUpdates = nextPending,
                )
            }
            if (committed) {
                viewModelScope.launchIO {
                    persistCurrentSnapshot()
                }
            }
        }

        /** Fork: marks watching rows (Continue Watching / Next Up) dirty for immediate revalidation. */
        fun markWatchingRowsDirty() {
            dirtyWatchingRows = true
        }

        /** Fork: forces the next revalidation to bypass all row TTLs (e.g. Hold Back for Home). */
        fun forceRefresh() {
            forceRevalidateNext = true
            init()
        }

        suspend fun loadHomeRows(
            userDto: ServerUserConfig,
            settings: HomePageResolvedSettings,
            targetedDirtyOnly: Boolean = false,
        ) {
            Timber.i("Starting loadHomeRows")
            // Fork: home load timing, `adb logcat -s GooseFlixHome` (milliseconds since this load began)
            val loadStartedAt = System.nanoTime() / 1_000_000L
            fun timing(message: String) {
                if (BuildConfig.GOOSEFLIX) {
                    Timber.tag("GooseFlixHome").i("+%dms %s", (System.nanoTime() / 1_000_000L) - loadStartedAt, message)
                }
            }
            timing("load started, ${settings.rows.size} rows")
            try {
                val serverId = serverRepository.current.value?.server?.id
                // Fork: if loadHomeRows runs before the current-session collector hydrated cache,
                // read disk cache now so cold start still renders immediately
                if (BuildConfig.GOOSEFLIX &&
                    serverId != null &&
                    _state.value.loadingState != LoadingState.Success
                ) {
                    val snapshot = homeCacheStore.read(serverId, userDto.id)
                    if (snapshot != null) {
                        NewEpisodeSeries.hydrate(snapshot.newEpisodeLabels)
                        snapshot.rows.forEach { row ->
                            rowFetchedAt.putIfAbsent(row.rowKey, row.fetchedAtEpochMs)
                        }
                        val cachedRows = homeCacheStore.toHomeRowLoadingStates(snapshot)
                        val cachedKeys = snapshot.rows.map { it.rowKey }
                        val cachedSettings = homeCacheStore.toResolvedSettings(snapshot)
                        timing("cache hit (${cachedRows.size} rows)")
                        _state.update {
                            HomeState(
                                loadingState = LoadingState.Success,
                                refreshState = LoadingState.Loading,
                                homeRows = cachedRows,
                                settings = cachedSettings,
                                rowKeys = cachedKeys,
                                isCachedSnapshot = true,
                                pendingUpdates = emptyMap(),
                            )
                        }
                    }
                }

                val preferences = userPreferencesService.getCurrent()
                val prefs = preferences.appPreferences.homePagePreferences
                val newRowKeys = HomeRowMerge.rowKeysFor(settings.rows.map { it.config })

                val forceFromSignal = if (BuildConfig.GOOSEFLIX) HomeCacheStore.consumeForceRevalidate() else false
                val forceRevalidate = forceRevalidateNext || forceFromSignal
                forceRevalidateNext = false
                val coldStart = isColdStartLoad
                isColdStartLoad = false
                val watchingDirty = dirtyWatchingRows
                dirtyWatchingRows = false
                val specificDirty = dirtyRowKeys.toSet()
                dirtyRowKeys.clear()

                val currentState = state.value
                val canReconcile =
                    currentState.loadingState == LoadingState.Success &&
                        currentState.settings.userId == settings.userId

                val existingByKey =
                    if (canReconcile && currentState.rowKeys.size == currentState.homeRows.size) {
                        currentState.rowKeys.zip(currentState.homeRows).toMap()
                    } else if (canReconcile && currentState.settings == settings) {
                        newRowKeys.zip(currentState.homeRows).toMap()
                    } else {
                        emptyMap()
                    }

                val reconciledRows =
                    if (canReconcile && existingByKey.isNotEmpty()) {
                        settings.rows.mapIndexed { index, display ->
                            existingByKey[newRowKeys[index]]
                                ?.takeIf { HomeRowMerge.hasRenderableData(it) }
                                ?: HomeRowLoadingState.Pending(display.title)
                        }
                    } else {
                        List(settings.rows.size) {
                            HomeRowLoadingState.Pending(EmptyStringProvider)
                        }
                    }

                val hasCachedBase = BuildConfig.GOOSEFLIX && reconciledRows.any { HomeRowMerge.hasRenderableData(it) }
                // Refreshing if a load has already occurred and rows can be reconciled/reused
                val refresh =
                    (currentState.loadingState == LoadingState.Success && currentState.settings == settings) ||
                        hasCachedBase

                val now = clockMs()
                val indicesToFetch =
                    settings.rows.indices.filter { index ->
                        if (!BuildConfig.GOOSEFLIX) {
                            true
                        } else {
                            val key = newRowKeys[index]
                            val config = settings.rows[index].config
                            val hasData = HomeRowMerge.hasRenderableData(reconciledRows[index])
                            if (targetedDirtyOnly) {
                                key in specificDirty ||
                                    (watchingDirty && HomeRowMerge.isWatchingRow(config)) ||
                                    !hasData
                            } else {
                                val isDirty =
                                    key in specificDirty ||
                                        (watchingDirty && HomeRowMerge.isWatchingRow(config)) ||
                                        !hasData
                                HomeRowMerge.shouldRevalidate(
                                    config = config,
                                    lastFetchedAtMs = rowFetchedAt[key],
                                    nowMs = now,
                                    isColdStart = coldStart,
                                    forceRevalidate = forceRevalidate,
                                    isDirty = isDirty,
                                )
                            }
                        }
                    }

                Timber.v(
                    "refresh=%s, state.loadingState=%s, %s rows, fetching=%s",
                    refresh,
                    currentState.loadingState,
                    settings.rows.size,
                    indicesToFetch.size,
                )

                val retainedPending = currentState.pendingUpdates.filterKeys { it in newRowKeys }

                _state.update {
                    it.copy(
                        loadingState = if (refresh) LoadingState.Success else LoadingState.Loading,
                        refreshState = if (indicesToFetch.isEmpty()) LoadingState.Success else LoadingState.Loading,
                        settings = settings,
                        rowKeys = newRowKeys,
                        homeRows =
                            if (refresh) {
                                reconciledRows
                            } else {
                                List(settings.rows.size) {
                                    HomeRowLoadingState.Pending(EmptyStringProvider)
                                }
                            },
                        isCachedSnapshot = if (indicesToFetch.isEmpty()) false else (it.isCachedSnapshot && hasCachedBase),
                        pendingUpdates = retainedPending,
                    )
                }

                if (indicesToFetch.isEmpty()) {
                    timing("all rows fresh from cache")
                    lastLoadCompletedAtMs = clockMs()
                    if (BuildConfig.GOOSEFLIX && serverId != null) {
                        persistCurrentSnapshot(serverId, userDto.id)
                    }
                    return
                }

                val libraries =
                    navDrawerService.getAllUserLibraries(userDto.id, userDto.tvAccess)

                val preFetchLabels = if (BuildConfig.GOOSEFLIX) NewEpisodeSeries.snapshot() else emptyMap()
                val semaphore = Semaphore(if (BuildConfig.GOOSEFLIX) HomeFirstLoad.CONCURRENT_ROWS else 4)

                coroutineScope {
                    val deferred =
                        indicesToFetch.map { rowIndex ->
                            val row = settings.rows[rowIndex]
                            rowIndex to
                                async(WholphinDispatchers.IO) {
                                    semaphore.withPermit {
                                        Timber.v("Fetching row: %s", row)
                                        try {
                                            homeDataService.fetchDataForRow(
                                                row = row.config,
                                                scope = viewModelScope,
                                                prefs = prefs,
                                                userDto = userDto,
                                                libraries = libraries,
                                                limit = prefs.maxItemsPerRow,
                                                isRefresh = refresh,
                                            )
                                        } catch (ex: CancellationException) {
                                            throw ex
                                        } catch (ex: InvalidStatusException) {
                                            if (ex.status == 404) {
                                                Timber.w(ex, "404 on row %s", row)
                                                HomeRowLoadingState.Success(
                                                    row.title,
                                                    emptyList(),
                                                    viewOptions = row.config.viewOptions,
                                                    rowType = row.config,
                                                )
                                            } else {
                                                Timber.e(
                                                    ex,
                                                    "Error %s on row %s",
                                                    ex.status,
                                                    row,
                                                )
                                                HomeRowLoadingState.Error(
                                                    row.title,
                                                    exception = ex,
                                                )
                                            }
                                        } catch (ex: Exception) {
                                            Timber.e(ex, "Error on row %s", row)
                                            HomeRowLoadingState.Error(
                                                row.title,
                                                exception = ex,
                                            )
                                        }
                                    }
                                }
                        }

                    // Fork: the first load fills rows in as they finish too, showing the page as soon as
                    // the top row is ready instead of waiting for every row (slow with many libraries)
                    if (refresh || BuildConfig.GOOSEFLIX) {
                        // Replace rows as they complete
                        val remaining = deferred.toMutableList()
                        val done =
                            settings.rows.indices
                                .filter { it !in indicesToFetch }
                                .toMutableSet()
                        while (remaining.isNotEmpty()) {
                            val (rowIndex, rowData) =
                                select {
                                    // "Return" the first remaining that is completed
                                    remaining
                                        .forEach { (rowIndex, job) ->
                                            job.onAwait { rowIndex to it }
                                        }
                                }
                            Timber.v("Got row data index=%s", rowIndex)
                            timing("row $rowIndex ${timingLabel(rowData)}")
                            remaining.removeIf { it.first == rowIndex }
                            done += rowIndex
                            val rowKey = newRowKeys[rowIndex]
                            val rowConfig = settings.rows[rowIndex].config
                            val fetchedNow = clockMs()
                            val postLabels = if (BuildConfig.GOOSEFLIX) NewEpisodeSeries.snapshot() else emptyMap()
                            _state.update { state ->
                                applyFetchedRow(
                                    state = state,
                                    rowIndex = rowIndex,
                                    rowKey = rowKey,
                                    rowConfig = rowConfig,
                                    rowData = rowData,
                                    limit = prefs.maxItemsPerRow,
                                    fetchedNow = fetchedNow,
                                    preLabels = preFetchLabels,
                                    postLabels = postLabels,
                                    done = done,
                                    timing = ::timing,
                                )
                            }
                        }
                        timing("all rows done")
                        _state.update {
                            it.copy(
                                loadingState = LoadingState.Success,
                                refreshState = LoadingState.Success,
                                isCachedSnapshot = false,
                            )
                        }
                    } else {
                        val rows = deferred.map { it.second }.awaitAll()
                        Timber.v("Got all rows")
                        _state.update {
                            it.copy(
                                loadingState = LoadingState.Success,
                                refreshState = LoadingState.Success,
                                homeRows = rows,
                                isCachedSnapshot = false,
                            )
                        }
                    }
                }
                lastLoadCompletedAtMs = clockMs()
                if (BuildConfig.GOOSEFLIX && serverId != null) {
                    persistCurrentSnapshot(serverId, userDto.id)
                }
                Timber.d("Home page load complete")
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.e(ex, "Exception during home page loading")
                val current = state.value
                if (current.loadingState == LoadingState.Success) {
                    // Fork: never clobber cached/rendered content with an error page on offline refresh
                    if (!BuildConfig.GOOSEFLIX || !current.homeRows.any { HomeRowMerge.hasRenderableData(it) }) {
                        showToast(context, "Error refreshing home: ${ex.localizedMessage}")
                    }
                    _state.update {
                        it.copy(
                            refreshState = LoadingState.Error(ex),
                            isCachedSnapshot = false,
                        )
                    }
                } else {
                    _state.update {
                        it.copy(loadingState = LoadingState.Error(ex))
                    }
                }
            }
        }

        private fun applyFetchedRow(
            state: HomeState,
            rowIndex: Int,
            rowKey: String,
            rowConfig: HomeRowConfig,
            rowData: HomeRowLoadingState,
            limit: Int,
            fetchedNow: Long,
            preLabels: Map<UUID, NewEpisodeSeries.NewLabel>,
            postLabels: Map<UUID, NewEpisodeSeries.NewLabel>,
            done: Set<Int>,
            timing: (String) -> Unit,
        ): HomeState {
            if (rowIndex !in state.homeRows.indices) return state
            val currentRow = state.homeRows[rowIndex]

            if (!BuildConfig.GOOSEFLIX) {
                val newRows =
                    state.homeRows.toMutableList().apply {
                        set(rowIndex, rowData)
                    }
                return state.copy(
                    homeRows = newRows,
                    loadingState =
                        if (HomeFirstLoad.showPage(state.loadingState, newRows)) {
                            LoadingState.Success
                        } else {
                            state.loadingState
                        },
                )
            }

            // Offline/error fallback: never clobber an already-cached/rendered row with an error
            if (rowData is HomeRowLoadingState.Error && HomeRowMerge.hasRenderableData(currentRow)) {
                Timber.w(rowData.exception, "Keeping cached row %s after refresh error", rowKey)
                return state.copy(
                    refreshState = nextRefreshState(state, done, state.homeRows.size, timing),
                )
            }

            var updatedRow: HomeRowLoadingState = rowData
            var nextPending = state.pendingUpdates
            var staged = false

            when {
                currentRow is HomeRowLoadingState.Success && rowData is HomeRowLoadingState.Success -> {
                    val merge =
                        HomeRowMerge.mergeItems(
                            config = rowConfig,
                            oldItems = currentRow.items,
                            freshItems = rowData.items,
                            limit = limit,
                            oldLabels = preLabels,
                            freshLabels = postLabels,
                        )
                    val mergedState =
                        if (!merge.changed &&
                            currentRow.title == rowData.title &&
                            currentRow.viewOptions == rowData.viewOptions &&
                            currentRow.showViewMore == rowData.showViewMore
                        ) {
                            currentRow
                        } else {
                            rowData.copy(items = merge.items)
                        }
                    if (HomeRowMerge.shouldDeferRowUpdate(
                            config = rowConfig,
                            isRowFocused = focusedRowKey == rowKey,
                            prependedCount = merge.prependedCount,
                        )
                    ) {
                        staged = true
                        updatedRow = currentRow
                        nextPending =
                            nextPending + (
                                rowKey to
                                    PendingRowUpdate(
                                        rowKey = rowKey,
                                        rowState = mergedState,
                                        prependedCount = merge.prependedCount,
                                        fetchedAtEpochMs = fetchedNow,
                                    )
                            )
                    } else {
                        updatedRow = mergedState
                        nextPending = nextPending - rowKey
                        rowFetchedAt[rowKey] = fetchedNow
                    }
                }

                currentRow is HomeRowLoadingState.Games && rowData is HomeRowLoadingState.Games -> {
                    val merge = HomeRowMerge.mergeGames(currentRow.games, rowData.games, limit = limit)
                    updatedRow =
                        if (!merge.changed &&
                            currentRow.title == rowData.title &&
                            currentRow.viewOptions == rowData.viewOptions &&
                            currentRow.showViewMore == rowData.showViewMore
                        ) {
                            currentRow
                        } else {
                            rowData.copy(games = merge.items)
                        }
                    nextPending = nextPending - rowKey
                    rowFetchedAt[rowKey] = fetchedNow
                }

                currentRow is HomeRowLoadingState.Requests && rowData is HomeRowLoadingState.Requests -> {
                    val merge = HomeRowMerge.mergeRequests(currentRow.entries, rowData.entries)
                    updatedRow =
                        if (!merge.changed &&
                            currentRow.title == rowData.title &&
                            currentRow.viewOptions == rowData.viewOptions
                        ) {
                            currentRow
                        } else {
                            rowData.copy(entries = merge.items)
                        }
                    nextPending = nextPending - rowKey
                    rowFetchedAt[rowKey] = fetchedNow
                }

                HomeRowMerge.hasRenderableData(rowData) -> {
                    nextPending = nextPending - rowKey
                    rowFetchedAt[rowKey] = fetchedNow
                }
            }

            val newRows =
                if (staged || updatedRow === currentRow) {
                    state.homeRows
                } else {
                    state.homeRows.toMutableList().apply {
                        set(rowIndex, updatedRow)
                    }
                }

            return state.copy(
                homeRows = newRows,
                pendingUpdates = nextPending,
                loadingState =
                    if (HomeFirstLoad.showPage(state.loadingState, newRows)) {
                        if (state.loadingState != LoadingState.Success) timing("page shown")
                        LoadingState.Success
                    } else {
                        state.loadingState
                    },
                refreshState = nextRefreshState(state, done, newRows.size, timing),
            )
        }

        private fun nextRefreshState(
            state: HomeState,
            done: Set<Int>,
            rowCount: Int,
            timing: (String) -> Unit,
        ): LoadingState =
            if (BuildConfig.GOOSEFLIX &&
                state.refreshState == LoadingState.Loading &&
                HomeFirstLoad.spinnerDone(done, rowCount)
            ) {
                timing("spinner hidden")
                LoadingState.Success
            } else {
                state.refreshState
            }

        private fun persistCurrentSnapshot(
            serverId: UUID? = serverRepository.current.value?.server?.id,
            userId: UUID? = serverRepository.currentUserDto?.id ?: _state.value.settings.userId,
        ) {
            if (!BuildConfig.GOOSEFLIX || serverId == null || userId == null) return
            val current = _state.value
            if (current.settings == HomePageResolvedSettings.EMPTY || current.settings.userId != userId) return
            val existingByKey =
                homeCacheStore
                    .read(serverId, userId)
                    ?.rows
                    ?.associateBy { it.rowKey }
                    .orEmpty()
            val pendingOverrides = current.pendingUpdates.mapValues { it.value.rowState }
            val snapshot =
                homeCacheStore.buildSnapshot(
                    serverId = serverId,
                    userId = userId,
                    settings = current.settings,
                    rowKeys = current.rowKeys,
                    homeRows = current.homeRows,
                    rowFetchedAt = rowFetchedAt,
                    titleResolver = { provider -> HomeCacheStore.resolveTitle(context, provider) },
                    newEpisodeLabels = NewEpisodeSeries.snapshot(),
                    fallbackByKey = existingByKey,
                    pendingOverrides = pendingOverrides,
                ) ?: return
            homeCacheStore.write(snapshot)
        }

        private fun revalidateDirtyRows() {
            if (!BuildConfig.GOOSEFLIX) {
                init()
                return
            }
            viewModelScope.launchIO {
                val userDto = serverRepository.currentUserDto ?: return@launchIO
                val settings =
                    homeSettingsService.currentSettings.value
                        .takeIf { it != HomePageResolvedSettings.EMPTY && it.userId == userDto.id }
                        ?: _state.value.settings.takeIf { it != HomePageResolvedSettings.EMPTY && it.userId == userDto.id }
                        ?: return@launchIO
                dataLoadingJob?.cancel()
                dataLoadingJob =
                    viewModelScope.launchIO {
                        loadHomeRows(userDto, settings, targetedDirtyOnly = true)
                    }
            }
        }

        private fun optimisticUpdateBaseItem(
            itemId: UUID,
            transform: (BaseItem) -> BaseItem,
        ) {
            _state.update { state ->
                var changedAny = false
                val updatedRows =
                    state.homeRows.map { row ->
                        if (row is HomeRowLoadingState.Success) {
                            var rowChanged = false
                            val updatedItems =
                                row.items.map { item ->
                                    if (item != null && item.id == itemId) {
                                        rowChanged = true
                                        transform(item)
                                    } else {
                                        item
                                    }
                                }
                            if (rowChanged) {
                                changedAny = true
                                row.copy(items = updatedItems)
                            } else {
                                row
                            }
                        } else {
                            row
                        }
                    }
                if (changedAny) state.copy(homeRows = updatedRows) else state
            }
        }

        fun setWatched(
            itemId: UUID,
            played: Boolean,
        ) = viewModelScope.launch(ExceptionHandler() + WholphinDispatchers.IO) {
            favoriteWatchManager.setWatched(itemId, played)
            if (BuildConfig.GOOSEFLIX) {
                optimisticUpdateBaseItem(itemId) { item ->
                    val updatedUserData =
                        item.data.userData?.copy(
                            played = played,
                            playedPercentage = if (played) 100.0 else 0.0,
                            playbackPositionTicks = 0L,
                        )
                    if (updatedUserData != null) item.copy(data = item.data.copy(userData = updatedUserData)) else item
                }
                persistCurrentSnapshot()
                dirtyWatchingRows = true
                revalidateDirtyRows()
            } else {
                withContext(WholphinDispatchers.Main) {
                    init()
                }
            }
        }

        fun setFavorite(
            itemId: UUID,
            favorite: Boolean,
        ) = viewModelScope.launch(ExceptionHandler() + WholphinDispatchers.IO) {
            favoriteWatchManager.setFavorite(itemId, favorite)
            if (BuildConfig.GOOSEFLIX) {
                optimisticUpdateBaseItem(itemId) { item ->
                    val updatedUserData = item.data.userData?.copy(isFavorite = favorite)
                    if (updatedUserData != null) item.copy(data = item.data.copy(userData = updatedUserData)) else item
                }
                persistCurrentSnapshot()
                val favoriteKeys =
                    _state.value.settings.rows.mapIndexedNotNull { idx, display ->
                        if (display.config is HomeRowConfig.Favorite) _state.value.rowKeys.getOrNull(idx) else null
                    }
                if (favoriteKeys.isNotEmpty()) {
                    dirtyRowKeys.addAll(favoriteKeys)
                    revalidateDirtyRows()
                }
            } else {
                withContext(WholphinDispatchers.Main) {
                    init()
                }
            }
        }

        fun updateBackdrop(item: BaseItem) {
            viewModelScope.launchIO {
                backdropService.submit(item)
            }
        }

        fun deleteItem(
            position: RowColumn,
            item: BaseItem,
        ) {
            deleteItem(context, mediaManagementService, item) {
                viewModelScope.launchDefault {
                    val row = state.value.homeRows.getOrNull(position.row)
                    if (row is HomeRowLoadingState.Success) {
                        _state.update {
                            val newRow =
                                row.items.toMutableList().apply {
                                    if (position.column in indices) removeAt(position.column)
                                }
                            it.copy(
                                homeRows =
                                    it.homeRows.toMutableList().apply {
                                        set(position.row, row.copy(items = newRow))
                                    },
                            )
                        }
                        if (BuildConfig.GOOSEFLIX) {
                            withContext(WholphinDispatchers.IO) {
                                persistCurrentSnapshot()
                            }
                            dirtyWatchingRows = true
                        }
                    }
                }
            }
        }

        fun canDelete(
            item: BaseItem,
            appPreferences: AppPreferences,
        ): Boolean = mediaManagementService.canDelete(item, appPreferences)

        /**
         * Fork (GooseFlix #1636): "Don't recommend" on a personal row: dislikes the title for this
         * user and takes it out of every personal row on the page now.
         */
        fun dontRecommend(item: BaseItem) {
            viewModelScope.launchIO {
                try {
                    homeDataService.dontRecommend(item.id)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.w(ex, "Could not dislike %s", item.id)
                    return@launchIO
                }
                _state.update { state ->
                    state.copy(
                        homeRows =
                            state.homeRows.map { row ->
                                val type = (row as? HomeRowLoadingState.Success)?.rowType as? HomeRowConfig.CustomEndpoint
                                if (row is HomeRowLoadingState.Success && type != null &&
                                    com.github.damontecres.wholphin.services.PersonalRows.isPersonal(type)
                                ) {
                                    row.copy(items = row.items.filterNot { it?.id == item.id })
                                } else {
                                    row
                                }
                            },
                    )
                }
                if (BuildConfig.GOOSEFLIX) {
                    persistCurrentSnapshot()
                }
            }
        }

        fun removeFromNextUp(item: BaseItem) {
            if (item.type == BaseItemKind.EPISODE) {
                viewModelScope.launchDefault {
                    serverRepository.currentUser?.id?.let { userId ->
                        latestNextUpService.removeFromNextUp(userId, item)
                        if (BuildConfig.GOOSEFLIX) {
                            _state.update { state ->
                                state.copy(
                                    homeRows =
                                        state.homeRows.map { row ->
                                            if (row is HomeRowLoadingState.Success &&
                                                (row.rowType is HomeRowConfig.NextUp || row.rowType is HomeRowConfig.ContinueWatchingCombined)
                                            ) {
                                                row.copy(items = row.items.filterNot { it?.id == item.id })
                                            } else {
                                                row
                                            }
                                        },
                                )
                            }
                            withContext(WholphinDispatchers.IO) {
                                persistCurrentSnapshot()
                            }
                            dirtyWatchingRows = true
                            revalidateDirtyRows()
                        } else {
                            init()
                        }
                    }
                }
            } else {
                Timber.w("Item is not an episode %s", item.id)
            }
        }

        companion object {
            /** Coalesces rapid back-to-back init() calls when no dirty or force flag is set. */
            const val INIT_DEBOUNCE_MS = 1_500L
        }
    }

/**
 * Fork (Option 1): a Recently Added / Recently Released prepend staged while that row holds D-pad
 * focus, ready to commit on blur or pressing Left at column 0.
 */
data class PendingRowUpdate(
    val rowKey: String,
    val rowState: HomeRowLoadingState,
    val prependedCount: Int,
    val fetchedAtEpochMs: Long,
)

data class HomeState(
    val loadingState: LoadingState,
    val refreshState: LoadingState,
    val homeRows: List<HomeRowLoadingState>,
    val settings: HomePageResolvedSettings,
    val rowKeys: List<String> = emptyList(),
    val isCachedSnapshot: Boolean = false,
    val pendingUpdates: Map<String, PendingRowUpdate> = emptyMap(),
) {
    companion object {
        val EMPTY =
            HomeState(
                LoadingState.Pending,
                LoadingState.Pending,
                emptyList(),
                HomePageResolvedSettings.EMPTY,
            )
    }
}

/**
 * Whether a row is a "is watching" type
 */
private fun isWatchingRow(row: HomeRowConfig) =
    row is HomeRowConfig.ContinueWatching ||
        row is HomeRowConfig.NextUp ||
        row is HomeRowConfig.ContinueWatchingCombined

/** Fork: a row's state for the GooseFlixHome timing log, readable in release builds (R8 renames classes) */
private fun timingLabel(row: HomeRowLoadingState): String =
    when (row) {
        is HomeRowLoadingState.Success -> "ok ${row.items.size}"
        is HomeRowLoadingState.Requests -> "requests ${row.entries.size}"
        is HomeRowLoadingState.Games -> "games"
        is HomeRowLoadingState.Error -> "error ${row.exception?.javaClass?.name.orEmpty()}"
        is HomeRowLoadingState.Loading -> "loading"
        is HomeRowLoadingState.Pending -> "pending"
    }
