package com.github.damontecres.wholphin.ui.main

import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.data.CurrentUser
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.data.model.HomeRowViewOptions
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.data.model.ServerUserConfig
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.services.CachedHomeRow
import com.github.damontecres.wholphin.services.CachedHomeRowPayload
import com.github.damontecres.wholphin.services.FavoriteWatchManager
import com.github.damontecres.wholphin.services.HomeCacheSnapshot
import com.github.damontecres.wholphin.services.HomeCacheStore
import com.github.damontecres.wholphin.services.HomeDataService
import com.github.damontecres.wholphin.services.HomePageResolvedSettings
import com.github.damontecres.wholphin.services.HomePageSettingsSource
import com.github.damontecres.wholphin.services.HomeRowConfigDisplay
import com.github.damontecres.wholphin.services.HomeRowMerge
import com.github.damontecres.wholphin.services.HomeSettingsService
import com.github.damontecres.wholphin.services.NavDrawerService
import com.github.damontecres.wholphin.services.NewEpisodeSeries
import com.github.damontecres.wholphin.services.PersonalRows
import com.github.damontecres.wholphin.services.UserPreferencesService
import com.github.damontecres.wholphin.ui.util.StringStringProvider
import com.github.damontecres.wholphin.util.HomeRowLoadingState
import com.github.damontecres.wholphin.util.LoadingState
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelSwrTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private val serverA = JellyfinServer(UUID.fromString("11111111-1111-1111-1111-111111111111"), "Main", "https://jelly.grit.bot", "10.11")
    private val serverB = JellyfinServer(UUID.fromString("22222222-2222-2222-2222-222222222222"), "Backup", "https://jellybean.grit.bot", "10.11")
    private val user1 =
        JellyfinUser(
            id = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"),
            name = "Alice",
            serverId = serverA.id,
            accessToken = "tok1",
        )
    private val user2 =
        JellyfinUser(
            id = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"),
            name = "Bob",
            serverId = serverA.id,
            accessToken = "tok2",
        )
    private val moviesLib = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc")

    private val cwConfig = HomeRowConfig.ContinueWatching()
    private val recentConfig = HomeRowConfig.RecentlyAdded(moviesLib)
    private val personalConfig = HomeRowConfig.CustomEndpoint(PersonalRows.PREFIX + "picked-for-you", "Picked for you")

    private val currentFlow = MutableStateFlow<CurrentUser?>(null)
    private val userDtoFlow = MutableStateFlow<ServerUserConfig?>(null)
    private val settingsFlow = MutableStateFlow(HomePageResolvedSettings.EMPTY)

    private val repository = mockk<ServerRepository>()
    private val settingsService = mockk<HomeSettingsService>()
    private val dataService = mockk<HomeDataService>()
    private val navService = mockk<NavDrawerService>()
    private val preferences = mockk<UserPreferencesService>()
    private val favoriteWatchManager = mockk<FavoriteWatchManager>(relaxed = true)

    private var nowMs = 1_700_000_000_000L
    private lateinit var cacheStore: HomeCacheStore
    private lateinit var viewModel: HomeViewModel

    private fun item(
        id: UUID = UUID.randomUUID(),
        name: String = "Movie",
        type: BaseItemKind = BaseItemKind.MOVIE,
        played: Boolean = false,
        playedPercentage: Double? = null,
    ): BaseItem =
        BaseItem(
            BaseItemDto(
                id = id,
                type = type,
                name = name,
                userData =
                    UserItemDataDto(
                        played = played,
                        playedPercentage = playedPercentage,
                        playbackPositionTicks = 0L,
                        isFavorite = false,
                        playCount = if (played) 1 else 0,
                        key = id.toString(),
                        itemId = id,
                    ),
            ),
        )

    private fun settingsFor(userId: UUID): HomePageResolvedSettings =
        HomePageResolvedSettings(
            userId = userId,
            source = HomePageSettingsSource.LOCAL,
            rows =
                listOf(
                    HomeRowConfigDisplay(0, StringStringProvider("Continue Watching"), cwConfig),
                    HomeRowConfigDisplay(1, StringStringProvider("Recently added in Movies"), recentConfig),
                    HomeRowConfigDisplay(2, StringStringProvider("Picked for you"), personalConfig),
                ),
        )

    @Before
    fun setUp() {
        WholphinDispatchers.configure(dispatcher)
        NewEpisodeSeries.clear()
        HomeCacheStore.consumeForceRevalidate()
        cacheStore =
            HomeCacheStore(
                cacheDirProvider = { File(tempFolder.root, HomeCacheStore.CACHE_DIR_NAME) },
                clockMs = { nowMs },
            )
        every { repository.current } returns currentFlow
        every { repository.currentUserDtoFlow } returns userDtoFlow
        every { repository.currentUserDto } answers { userDtoFlow.value }
        every { repository.currentUser } answers { currentFlow.value?.user }
        every { settingsService.currentSettings } returns settingsFlow
        coEvery { preferences.getCurrent() } returns UserPreferences(AppPreferences.getDefaultInstance(), null)
        coEvery { navService.getAllUserLibraries(any(), any()) } returns emptyList()
    }

    @After
    fun tearDown() {
        if (::viewModel.isInitialized) {
            viewModel.viewModelScope.cancel()
        }
        NewEpisodeSeries.clear()
        HomeCacheStore.consumeForceRevalidate()
        WholphinDispatchers.reset()
    }

    private fun createViewModel(): HomeViewModel =
        HomeViewModel(
            context = mockk(relaxed = true),
            navigationManager = mockk(relaxed = true),
            serverRepository = repository,
            serverReportService = mockk(relaxed = true),
            navDrawerService = navService,
            homeSettingsService = settingsService,
            homeDataService = dataService,
            favoriteWatchManager = favoriteWatchManager,
            datePlayedService = mockk(relaxed = true),
            backdropService = mockk(relaxed = true),
            userPreferencesService = preferences,
            mediaManagementService = mockk(relaxed = true),
            latestNextUpService = mockk(relaxed = true),
            homeCacheStore = cacheStore,
        ).also {
            it.clockMs = { nowMs }
            viewModel = it
        }

    private fun seedCache(
        serverId: UUID,
        userId: UUID,
        cwItems: List<BaseItem>,
        recentItems: List<BaseItem>,
        personalItems: List<BaseItem>,
        fetchedAtMs: Long = nowMs - 30_000L,
        labels: Map<UUID, NewEpisodeSeries.NewLabel> = emptyMap(),
    ) {
        val snapshot =
            HomeCacheSnapshot(
                savedAtEpochMs = fetchedAtMs,
                serverId = serverId,
                userId = userId,
                settingsSource = HomePageSettingsSource.LOCAL,
                rows =
                    listOf(
                        CachedHomeRow(
                            rowKey = HomeRowMerge.rowKey(cwConfig),
                            config = cwConfig,
                            title = "Continue Watching",
                            fetchedAtEpochMs = fetchedAtMs,
                            viewOptions = HomeRowViewOptions(),
                            payload = CachedHomeRowPayload.Items(cwItems),
                        ),
                        CachedHomeRow(
                            rowKey = HomeRowMerge.rowKey(recentConfig),
                            config = recentConfig,
                            title = "Recently added in Movies",
                            fetchedAtEpochMs = fetchedAtMs,
                            viewOptions = HomeRowViewOptions(),
                            payload = CachedHomeRowPayload.Items(recentItems),
                        ),
                        CachedHomeRow(
                            rowKey = HomeRowMerge.rowKey(personalConfig),
                            config = personalConfig,
                            title = "Picked for you",
                            fetchedAtEpochMs = fetchedAtMs,
                            viewOptions = HomeRowViewOptions(),
                            payload = CachedHomeRowPayload.Items(personalItems),
                        ),
                    ),
                newEpisodeLabels = labels,
            )
        assertTrue(cacheStore.write(snapshot))
        cacheStore.clearMemory()
    }

    @Test
    fun coldStartRendersCachedRowsBeforeSettingsArriveThenRevalidatesByTier() =
        runTest(dispatcher) {
            val cachedCw = item(name = "Cached CW", playedPercentage = 20.0)
            val liveCw = item(name = "Live CW", playedPercentage = 60.0)
            val cachedRecent = item(name = "Old Movie")
            val newRecent = item(name = "Brand New Movie")
            val cachedPersonal = item(name = "Cached Pick")
            val showSeries = item(name = "Severance", type = BaseItemKind.SERIES)

            seedCache(
                serverId = serverA.id,
                userId = user1.id,
                cwItems = listOf(cachedCw),
                recentItems = listOf(cachedRecent),
                personalItems = listOf(cachedPersonal),
                fetchedAtMs = nowMs - 30_000L, // 30s old: Tier 2 (10m) stays fresh; Tier 0 & Tier 1 (cold start) revalidate
                labels = mapOf(showSeries.id to NewEpisodeSeries.NewLabel("S2 E1 · Hello", false)),
            )

            coEvery { dataService.fetchDataForRow(cwConfig, any(), any(), any(), any(), any(), any(), any()) } returns
                HomeRowLoadingState.Success(StringStringProvider("Continue Watching"), listOf(liveCw), rowType = cwConfig)
            coEvery { dataService.fetchDataForRow(recentConfig, any(), any(), any(), any(), any(), any(), any()) } returns
                HomeRowLoadingState.Success(StringStringProvider("Recently added in Movies"), listOf(newRecent, cachedRecent), rowType = recentConfig)
            coEvery { dataService.fetchDataForRow(personalConfig, any(), any(), any(), any(), any(), any(), any()) } returns
                HomeRowLoadingState.Success(StringStringProvider("Picked for you"), listOf(item(name = "Should Not Fetch")), rowType = personalConfig)

            createViewModel()
            // Emit session BEFORE settings arrive (simulating UserSwitchListener still calling network)
            currentFlow.value = CurrentUser(serverA, user1)
            userDtoFlow.value = ServerUserConfig(user1.id)
            advanceUntilIdle()

            // Immediately rendered from cache with zero LoadingPage spinner
            val cachedState = viewModel.state.value
            assertEquals(LoadingState.Success, cachedState.loadingState)
            assertTrue(cachedState.isCachedSnapshot)
            assertEquals(3, cachedState.homeRows.size)
            assertEquals("Cached CW", (cachedState.homeRows[0] as HomeRowLoadingState.Success).items.single()?.name)
            assertEquals("S2 E1 · Hello", NewEpisodeSeries.label(showSeries)?.text)

            // Authoritative settings arrive -> background revalidation runs
            settingsFlow.value = settingsFor(user1.id)
            advanceUntilIdle()

            val liveState = viewModel.state.value
            assertEquals(LoadingState.Success, liveState.loadingState)
            assertEquals(LoadingState.Success, liveState.refreshState)
            assertFalse(liveState.isCachedSnapshot)
            assertEquals("Live CW", (liveState.homeRows[0] as HomeRowLoadingState.Success).items.single()?.name)
            // Unfocused Recently Added prepended immediately
            assertEquals(
                listOf(newRecent.id, cachedRecent.id),
                (liveState.homeRows[1] as HomeRowLoadingState.Success).items.map { it?.id },
            )
            // Tier-2 personal row stayed cached (within 10 min TTL)
            assertEquals("Cached Pick", (liveState.homeRows[2] as HomeRowLoadingState.Success).items.single()?.name)
            coVerify(exactly = 1) { dataService.fetchDataForRow(cwConfig, any(), any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 1) { dataService.fetchDataForRow(recentConfig, any(), any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { dataService.fetchDataForRow(personalConfig, any(), any(), any(), any(), any(), any(), any()) }

            // Persisted disk cache now reflects live CW and prepended Recently Added
            cacheStore.clearMemory()
            val persisted = cacheStore.read(serverA.id, user1.id)
            assertNotNull(persisted)
            assertEquals("Live CW", (persisted!!.rows[0].payload as CachedHomeRowPayload.Items).items.single().name)
        }

    @Test
    fun option1DefersPrependOnFocusedRecentlyAddedRowAndCommitsOnBlurOrLeftAtStart() =
        runTest(dispatcher) {
            val oldA = item(name = "Old A")
            val oldB = item(name = "Old B")
            val new1 = item(name = "New 1")
            val new2 = item(name = "New 2")
            val cwItem = item(name = "CW")
            val recentKey = HomeRowMerge.rowKey(recentConfig)
            val cwKey = HomeRowMerge.rowKey(cwConfig)

            seedCache(
                serverId = serverA.id,
                userId = user1.id,
                cwItems = listOf(cwItem),
                recentItems = listOf(oldA, oldB),
                personalItems = listOf(item(name = "Pick")),
                fetchedAtMs = nowMs - 30_000L,
            )

            coEvery { dataService.fetchDataForRow(cwConfig, any(), any(), any(), any(), any(), any(), any()) } returns
                HomeRowLoadingState.Success(StringStringProvider("Continue Watching"), listOf(cwItem), rowType = cwConfig)
            coEvery { dataService.fetchDataForRow(recentConfig, any(), any(), any(), any(), any(), any(), any()) } returns
                HomeRowLoadingState.Success(StringStringProvider("Recently added in Movies"), listOf(new1, new2, oldA, oldB), rowType = recentConfig)

            createViewModel()
            currentFlow.value = CurrentUser(serverA, user1)
            userDtoFlow.value = ServerUserConfig(user1.id)
            advanceUntilIdle()

            // User focuses the Recently Added row before background revalidation lands
            viewModel.onRowFocusChanged(recentKey)
            settingsFlow.value = settingsFor(user1.id)
            advanceUntilIdle()

            // Row MUST NOT jump while focused; 2 new items staged in pendingUpdates
            val deferredState = viewModel.state.value
            assertEquals(
                listOf(oldA.id, oldB.id),
                (deferredState.homeRows[1] as HomeRowLoadingState.Success).items.map { it?.id },
            )
            assertEquals(2, deferredState.pendingUpdates[recentKey]?.prependedCount)

            // Leaving the row auto-commits the pending prepend!
            viewModel.onRowFocusChanged(cwKey)
            advanceUntilIdle()

            val committedState = viewModel.state.value
            assertNull(committedState.pendingUpdates[recentKey])
            assertEquals(
                listOf(new1.id, new2.id, oldA.id, oldB.id),
                (committedState.homeRows[1] as HomeRowLoadingState.Success).items.map { it?.id },
            )

            // Now test explicit Left-at-0 commit (`commitPendingRow`) after 65s TTL expires
            val new3 = item(name = "New 3")
            coEvery { dataService.fetchDataForRow(recentConfig, any(), any(), any(), any(), any(), any(), any()) } returns
                HomeRowLoadingState.Success(StringStringProvider("Recently added in Movies"), listOf(new3, new1, new2, oldA, oldB), rowType = recentConfig)

            nowMs += 65_000L
            viewModel.onRowFocusChanged(recentKey)
            viewModel.init()
            advanceUntilIdle()

            assertEquals(1, viewModel.state.value.pendingUpdates[recentKey]?.prependedCount)
            viewModel.commitPendingRow(recentKey)
            advanceUntilIdle()
            assertNull(viewModel.state.value.pendingUpdates[recentKey])
            assertEquals(new3.id, (viewModel.state.value.homeRows[1] as HomeRowLoadingState.Success).items.first()?.id)
        }

    @Test
    fun warmResumeAlwaysRevalidatesContinueWatchingWhileSkippingFreshRecentlyAdded() =
        runTest(dispatcher) {
            val cw1 = item(name = "Episode 1", playedPercentage = 15.0)
            val cw2 = item(name = "Episode 2", playedPercentage = 40.0)
            val recent1 = item(name = "Movie 1")

            var cwCall = 0
            coEvery { dataService.fetchDataForRow(cwConfig, any(), any(), any(), any(), any(), any(), any()) } answers {
                cwCall++
                val items = if (cwCall == 1) listOf(cw1) else listOf(cw2)
                HomeRowLoadingState.Success(StringStringProvider("Continue Watching"), items, rowType = cwConfig)
            }
            coEvery { dataService.fetchDataForRow(recentConfig, any(), any(), any(), any(), any(), any(), any()) } returns
                HomeRowLoadingState.Success(StringStringProvider("Recently added in Movies"), listOf(recent1), rowType = recentConfig)
            coEvery { dataService.fetchDataForRow(personalConfig, any(), any(), any(), any(), any(), any(), any()) } returns
                HomeRowLoadingState.Success(StringStringProvider("Picked for you"), listOf(item(name = "Pick")), rowType = personalConfig)

            createViewModel()
            currentFlow.value = CurrentUser(serverA, user1)
            userDtoFlow.value = ServerUserConfig(user1.id)
            settingsFlow.value = settingsFor(user1.id)
            advanceUntilIdle()

            assertEquals("Episode 1", (viewModel.state.value.homeRows[0] as HomeRowLoadingState.Success).items.single()?.name)

            // Resume 15 seconds later: Tier 0 (Continue Watching) MUST revalidate; Tier 1 (60s) & Tier 2 (10m) stay cached
            nowMs += 15_000L
            viewModel.init()
            advanceUntilIdle()

            assertEquals("Episode 2", (viewModel.state.value.homeRows[0] as HomeRowLoadingState.Success).items.single()?.name)
            coVerify(exactly = 2) { dataService.fetchDataForRow(cwConfig, any(), any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 1) { dataService.fetchDataForRow(recentConfig, any(), any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 1) { dataService.fetchDataForRow(personalConfig, any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun setWatchedOptimisticallyUpdatesAndRevalidatesOnlyWatchingRows() =
        runTest(dispatcher) {
            val movieId = UUID.randomUUID()
            val cwMovie = item(id = movieId, name = "In Progress", played = false, playedPercentage = 45.0)
            val recentMovie = item(id = movieId, name = "In Progress", played = false, playedPercentage = 45.0)

            var cwLoads = 0
            coEvery { dataService.fetchDataForRow(cwConfig, any(), any(), any(), any(), any(), any(), any()) } answers {
                cwLoads++
                val items = if (cwLoads == 1) listOf(cwMovie) else emptyList()
                HomeRowLoadingState.Success(StringStringProvider("Continue Watching"), items, rowType = cwConfig)
            }
            coEvery { dataService.fetchDataForRow(recentConfig, any(), any(), any(), any(), any(), any(), any()) } returns
                HomeRowLoadingState.Success(StringStringProvider("Recently added in Movies"), listOf(recentMovie), rowType = recentConfig)
            coEvery { dataService.fetchDataForRow(personalConfig, any(), any(), any(), any(), any(), any(), any()) } returns
                HomeRowLoadingState.Success(StringStringProvider("Picked for you"), listOf(item(name = "Pick")), rowType = personalConfig)

            createViewModel()
            currentFlow.value = CurrentUser(serverA, user1)
            userDtoFlow.value = ServerUserConfig(user1.id)
            settingsFlow.value = settingsFor(user1.id)
            advanceUntilIdle()

            viewModel.setWatched(movieId, played = true)
            advanceUntilIdle()

            // Recently Added kept optimistic played=true without refetching Recently Added or Personal rows
            val recentRow = viewModel.state.value.homeRows[1] as HomeRowLoadingState.Success
            assertTrue(recentRow.items.single()!!.played)
            // Continue Watching revalidated to empty
            val cwRow = viewModel.state.value.homeRows[0] as HomeRowLoadingState.Success
            assertTrue(cwRow.items.isEmpty())
            coVerify(exactly = 2) { dataService.fetchDataForRow(cwConfig, any(), any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 1) { dataService.fetchDataForRow(recentConfig, any(), any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 1) { dataService.fetchDataForRow(personalConfig, any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun offlineErrorsKeepCachedRowsRenderedAndNeverOverwriteDiskCache() =
        runTest(dispatcher) {
            val cachedCw = item(name = "Cached CW")
            val cachedRecent = item(name = "Cached Movie")
            val cachedPersonal = item(name = "Cached Pick")

            seedCache(
                serverId = serverA.id,
                userId = user1.id,
                cwItems = listOf(cachedCw),
                recentItems = listOf(cachedRecent),
                personalItems = listOf(cachedPersonal),
            )

            // Every network fetch fails (offline)
            coEvery { dataService.fetchDataForRow(any(), any(), any(), any(), any(), any(), any(), any()) } throws IOException("Offline")

            createViewModel()
            currentFlow.value = CurrentUser(serverA, user1)
            userDtoFlow.value = ServerUserConfig(user1.id)
            settingsFlow.value = settingsFor(user1.id)
            advanceUntilIdle()

            val state = viewModel.state.value
            assertEquals(LoadingState.Success, state.loadingState)
            assertEquals(LoadingState.Success, state.refreshState)
            assertEquals("Cached CW", (state.homeRows[0] as HomeRowLoadingState.Success).items.single()?.name)
            assertEquals("Cached Movie", (state.homeRows[1] as HomeRowLoadingState.Success).items.single()?.name)
            assertEquals("Cached Pick", (state.homeRows[2] as HomeRowLoadingState.Success).items.single()?.name)

            // Disk cache still has all 3 healthy rows intact
            cacheStore.clearMemory()
            val disk = cacheStore.read(serverA.id, user1.id)
            assertNotNull(disk)
            assertEquals(3, disk!!.rows.size)
        }

    @Test
    fun userAndServerSwitchIsolateCachedRowsAndClearState() =
        runTest(dispatcher) {
            val aliceMovie = item(name = "Alice Movie")
            val bobMovie = item(name = "Bob Movie")
            val backupMovie = item(name = "Backup Movie")

            seedCache(serverA.id, user1.id, listOf(aliceMovie), listOf(aliceMovie), listOf(aliceMovie))
            seedCache(serverA.id, user2.id, listOf(bobMovie), listOf(bobMovie), listOf(bobMovie))
            seedCache(serverB.id, user1.id, listOf(backupMovie), listOf(backupMovie), listOf(backupMovie))

            createViewModel()
            // Start as Alice on Main
            currentFlow.value = CurrentUser(serverA, user1)
            userDtoFlow.value = ServerUserConfig(user1.id)
            advanceUntilIdle()
            assertEquals("Alice Movie", (viewModel.state.value.homeRows[0] as HomeRowLoadingState.Success).items.single()?.name)

            // Switch to Bob on Main -> immediately hydrates Bob's cache, never Alice's
            currentFlow.value = CurrentUser(serverA, user2)
            userDtoFlow.value = ServerUserConfig(user2.id)
            advanceUntilIdle()
            assertEquals("Bob Movie", (viewModel.state.value.homeRows[0] as HomeRowLoadingState.Success).items.single()?.name)

            // Failover to Backup server for Alice -> immediately hydrates Backup server's cache
            val aliceOnBackup = user1.copy(serverId = serverB.id)
            currentFlow.value = CurrentUser(serverB, aliceOnBackup)
            userDtoFlow.value = ServerUserConfig(aliceOnBackup.id)
            advanceUntilIdle()
            assertEquals("Backup Movie", (viewModel.state.value.homeRows[0] as HomeRowLoadingState.Success).items.single()?.name)

            // Logout -> clean empty state
            currentFlow.value = null
            userDtoFlow.value = null
            advanceUntilIdle()
            assertEquals(HomeState.EMPTY, viewModel.state.value)
        }

    @Test
    fun forceRevalidateSignalBypassesAllTtlsWhileKeepingCachedRowsVisible() =
        runTest(dispatcher) {
            val cachedPersonal = item(name = "Old Pick")
            val freshPersonal = item(name = "Fresh Pick")

            seedCache(
                serverId = serverA.id,
                userId = user1.id,
                cwItems = listOf(item(name = "CW")),
                recentItems = listOf(item(name = "Recent")),
                personalItems = listOf(cachedPersonal),
                fetchedAtMs = nowMs - 5_000L, // Only 5s old
            )

            coEvery { dataService.fetchDataForRow(cwConfig, any(), any(), any(), any(), any(), any(), any()) } returns
                HomeRowLoadingState.Success(StringStringProvider("Continue Watching"), listOf(item(name = "CW")), rowType = cwConfig)
            coEvery { dataService.fetchDataForRow(recentConfig, any(), any(), any(), any(), any(), any(), any()) } returns
                HomeRowLoadingState.Success(StringStringProvider("Recently added in Movies"), listOf(item(name = "Recent")), rowType = recentConfig)
            coEvery { dataService.fetchDataForRow(personalConfig, any(), any(), any(), any(), any(), any(), any()) } returns
                HomeRowLoadingState.Success(StringStringProvider("Picked for you"), listOf(freshPersonal), rowType = personalConfig)

            HomeCacheStore.requestForceRevalidate()

            createViewModel()
            currentFlow.value = CurrentUser(serverA, user1)
            userDtoFlow.value = ServerUserConfig(user1.id)
            settingsFlow.value = settingsFor(user1.id)
            advanceUntilIdle()

            // Tier-2 personal row WAS revalidated because forceRevalidate was requested
            assertEquals("Fresh Pick", (viewModel.state.value.homeRows[2] as HomeRowLoadingState.Success).items.single()?.name)
            coVerify(exactly = 1) { dataService.fetchDataForRow(personalConfig, any(), any(), any(), any(), any(), any(), any()) }
        }
}
