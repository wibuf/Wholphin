package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.DiscoverItem
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.data.model.HomeRowViewOptions
import com.github.damontecres.wholphin.data.model.SeerrAvailability
import com.github.damontecres.wholphin.data.model.SeerrItemType
import com.github.damontecres.wholphin.data.model.createGenreDestination
import com.github.damontecres.wholphin.games.model.GameSummary
import com.github.damontecres.wholphin.ui.util.StringStringProvider
import com.github.damontecres.wholphin.util.HomeRowLoadingState
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.GZIPOutputStream

class HomeCacheStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val serverA = UUID.fromString("11111111-1111-1111-1111-111111111111")
    private val serverB = UUID.fromString("22222222-2222-2222-2222-222222222222")
    private val user1 = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa")
    private val user2 = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb")
    private val moviesLib = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc")

    private var nowMs = 1_700_000_000_000L

    private fun createStore(): HomeCacheStore =
        HomeCacheStore(
            cacheDirProvider = { File(tempFolder.root, HomeCacheStore.CACHE_DIR_NAME) },
            clockMs = { nowMs },
        )

    private fun movie(
        id: UUID = UUID.randomUUID(),
        name: String = "Movie",
        played: Boolean = false,
        playedPercentage: Double? = null,
        isFavorite: Boolean = false,
    ): BaseItem =
        BaseItem(
            BaseItemDto(
                id = id,
                type = BaseItemKind.MOVIE,
                name = name,
                productionYear = 2025,
                userData =
                    UserItemDataDto(
                        played = played,
                        playedPercentage = playedPercentage,
                        playbackPositionTicks = 0L,
                        isFavorite = isFavorite,
                        playCount = if (played) 1 else 0,
                        key = id.toString(),
                        itemId = id,
                    ),
            ),
        )

    @After
    fun tearDown() {
        NewEpisodeSeries.clear()
    }

    @Test
    fun cacheMissReturnsNull() {
        val store = createStore()
        assertNull(store.read(serverA, user1))
    }

    @Test
    fun roundTripDiskSerializationPreservesAllRowTypesAndNewEpisodeLabels() {
        val store = createStore()
        val movieId = UUID.randomUUID()
        val seriesId = UUID.randomUUID()
        val genreId = UUID.randomUUID()

        val genreItem =
            BaseItem(
                data = BaseItemDto(id = genreId, type = BaseItemKind.GENRE, name = "Sci-Fi"),
                useSeriesForPrimary = false,
                imageUrlOverride = "https://jelly.grit.bot/img/genre.jpg",
                destinationOverride =
                    createGenreDestination(
                        genreId = genreId,
                        genreName = "Sci-Fi",
                        parentId = moviesLib,
                        parentName = "Movies",
                        includeItemTypes = listOf(BaseItemKind.MOVIE),
                        collectionType = CollectionType.MOVIES,
                    ),
            )
        val game = GameSummary(id = "snes-1", title = "Super Metroid", system = "SNES", core = "snes9x", fileName = "sm.sfc")
        val request =
            MyRequests.Entry(
                requestId = 42,
                item =
                    DiscoverItem(
                        id = 999,
                        type = SeerrItemType.MOVIE,
                        title = "Dune: Messiah",
                        subtitle = null,
                        overview = "Coming soon",
                        availability = SeerrAvailability.PROCESSING,
                        releaseDate = null,
                        posterUrl = "https://image.tmdb.org/poster.jpg",
                        backDropUrl = null,
                        logoUrl = null,
                        jellyfinItemId = null,
                    ),
                label = "Downloading",
                progress = 64.5,
            )

        val snapshot =
            HomeCacheSnapshot(
                savedAtEpochMs = nowMs,
                serverId = serverA,
                userId = user1,
                settingsSource = HomePageSettingsSource.LOCAL,
                rows =
                    listOf(
                        CachedHomeRow(
                            rowKey = "recently_added:$moviesLib",
                            config = HomeRowConfig.RecentlyAdded(moviesLib),
                            title = "Recently added in Movies",
                            fetchedAtEpochMs = nowMs,
                            viewOptions = HomeRowViewOptions(),
                            showViewMore = true,
                            payload = CachedHomeRowPayload.Items(listOf(movie(movieId, "Arrival", played = true, playedPercentage = 100.0, isFavorite = true))),
                        ),
                        CachedHomeRow(
                            rowKey = "genres:$moviesLib",
                            config = HomeRowConfig.Genres(moviesLib),
                            title = "Genres in Movies",
                            fetchedAtEpochMs = nowMs,
                            viewOptions = HomeRowViewOptions.genreDefault,
                            showViewMore = false,
                            payload = CachedHomeRowPayload.Items(listOf(genreItem)),
                        ),
                        CachedHomeRow(
                            rowKey = "games:lib1",
                            config = HomeRowConfig.Games("lib1", "Retro Games"),
                            title = "Recently added in Retro Games",
                            fetchedAtEpochMs = nowMs,
                            viewOptions = HomeRowViewOptions(),
                            showViewMore = true,
                            payload = CachedHomeRowPayload.Games("lib1", listOf(game)),
                        ),
                        CachedHomeRow(
                            rowKey = "custom:${PersonalRows.MY_REQUESTS}:",
                            config = HomeRowConfig.CustomEndpoint(PersonalRows.MY_REQUESTS, "My requests"),
                            title = "My requests",
                            fetchedAtEpochMs = nowMs,
                            viewOptions = HomeRowViewOptions(),
                            showViewMore = false,
                            payload = CachedHomeRowPayload.Requests(listOf(request)),
                        ),
                    ),
                newEpisodeLabels = mapOf(seriesId to NewEpisodeSeries.NewLabel("S2 E3 · Signal", season = false)),
            )

        assertTrue(store.write(snapshot))
        // Force a cold read from gzipped disk file
        store.clearMemory()

        val loaded = store.read(serverA, user1)
        assertNotNull(loaded)
        loaded!!
        assertEquals(HomeCacheStore.SCHEMA_VERSION, loaded.schemaVersion)
        assertEquals(4, loaded.rows.size)
        assertEquals(NewEpisodeSeries.NewLabel("S2 E3 · Signal", season = false), loaded.newEpisodeLabels[seriesId])

        val rows = store.toHomeRowLoadingStates(loaded)
        val moviesRow = rows[0] as HomeRowLoadingState.Success
        assertEquals(StringStringProvider("Recently added in Movies"), moviesRow.title)
        assertEquals(movieId, moviesRow.items.first()?.id)
        assertEquals(true, moviesRow.items.first()?.played)
        assertEquals(true, moviesRow.items.first()?.favorite)

        val genreRow = rows[1] as HomeRowLoadingState.Success
        assertEquals(genreItem.destinationOverride, genreRow.items.first()?.destinationOverride)

        val gamesRow = rows[2] as HomeRowLoadingState.Games
        assertEquals("lib1", gamesRow.libraryId)
        assertEquals(listOf(game), gamesRow.games)

        val requestsRow = rows[3] as HomeRowLoadingState.Requests
        assertEquals(listOf(request), requestsRow.entries)

        val resolvedSettings = store.toResolvedSettings(loaded)
        assertEquals(user1, resolvedSettings.userId)
        assertEquals(4, resolvedSettings.rows.size)
        assertEquals(StringStringProvider("Recently added in Movies"), resolvedSettings.rows[0].title)
    }

    @Test
    fun isolatesSnapshotsByServerAndUser() {
        val store = createStore()
        val snapA1 =
            HomeCacheSnapshot(
                savedAtEpochMs = nowMs,
                serverId = serverA,
                userId = user1,
                settingsSource = HomePageSettingsSource.DEFAULT,
                rows =
                    listOf(
                        CachedHomeRow(
                            rowKey = "continue_watching",
                            config = HomeRowConfig.ContinueWatching(),
                            title = "Continue Watching A1",
                            fetchedAtEpochMs = nowMs,
                            viewOptions = HomeRowViewOptions(),
                            payload = CachedHomeRowPayload.Items(listOf(movie(name = "A1 Movie"))),
                        ),
                    ),
            )
        val snapA2 =
            snapA1.copy(
                userId = user2,
                rows = listOf(snapA1.rows.first().copy(title = "Continue Watching A2")),
            )
        val snapB1 =
            snapA1.copy(
                serverId = serverB,
                rows = listOf(snapA1.rows.first().copy(title = "Continue Watching Backup")),
            )

        assertTrue(store.write(snapA1))
        assertTrue(store.write(snapA2))
        assertTrue(store.write(snapB1))
        store.clearMemory()

        assertEquals("Continue Watching A1", store.read(serverA, user1)?.rows?.first()?.title)
        assertEquals("Continue Watching A2", store.read(serverA, user2)?.rows?.first()?.title)
        assertEquals("Continue Watching Backup", store.read(serverB, user1)?.rows?.first()?.title)
        assertNull(store.read(serverB, user2))

        // Clearing one user leaves sibling user and backup server untouched
        store.clear(serverA, user1)
        assertNull(store.read(serverA, user1))
        assertNotNull(store.read(serverA, user2))
        assertNotNull(store.read(serverB, user1))

        // Clearing serverA leaves serverB untouched
        store.clearServer(serverA)
        assertNull(store.read(serverA, user2))
        assertNotNull(store.read(serverB, user1))
    }

    @Test
    fun corruptGzipFileIsDeletedAndReturnsNull() {
        val store = createStore()
        val dir = File(tempFolder.root, HomeCacheStore.CACHE_DIR_NAME).apply { mkdirs() }
        val file = File(dir, "${serverA}_${user1}.json.gz")
        file.writeBytes("not a valid gzip stream".toByteArray())

        assertNull(store.read(serverA, user1))
        assertFalse("Corrupt file should be removed", file.exists())
    }

    @Test
    fun truncatedJsonInsideValidGzipIsDeletedAndReturnsNull() {
        val store = createStore()
        val dir = File(tempFolder.root, HomeCacheStore.CACHE_DIR_NAME).apply { mkdirs() }
        val file = File(dir, "${serverA}_${user1}.json.gz")
        FileOutputStream(file).use { fos ->
            GZIPOutputStream(fos).bufferedWriter().use { it.write("{\"schemaVersion\":1,\"rows\":[") }
        }

        assertNull(store.read(serverA, user1))
        assertFalse("Truncated cache file should be removed", file.exists())
    }

    @Test
    fun schemaVersionMismatchIsRejectedAndDeleted() {
        val store = createStore()
        val dir = File(tempFolder.root, HomeCacheStore.CACHE_DIR_NAME).apply { mkdirs() }
        val file = File(dir, "${serverA}_${user1}.json.gz")
        val futureJson =
            """{"schemaVersion":99,"savedAtEpochMs":$nowMs,"serverId":"$serverA","userId":"$user1","settingsSource":"LOCAL","rows":[]}"""
        FileOutputStream(file).use { fos ->
            GZIPOutputStream(fos).bufferedWriter().use { it.write(futureJson) }
        }

        assertNull(store.read(serverA, user1))
        assertFalse("Schema-mismatched file should be removed", file.exists())
    }

    @Test
    fun identityMismatchInsideFileIsRejectedAndDeleted() {
        val store = createStore()
        val validForUser2 =
            HomeCacheSnapshot(
                savedAtEpochMs = nowMs,
                serverId = serverA,
                userId = user2,
                settingsSource = HomePageSettingsSource.LOCAL,
                rows =
                    listOf(
                        CachedHomeRow(
                            rowKey = "continue_watching",
                            config = HomeRowConfig.ContinueWatching(),
                            title = "CW",
                            fetchedAtEpochMs = nowMs,
                            viewOptions = HomeRowViewOptions(),
                            payload = CachedHomeRowPayload.Items(emptyList()),
                        ),
                    ),
            )
        val dir = File(tempFolder.root, HomeCacheStore.CACHE_DIR_NAME).apply { mkdirs() }
        // Deliberately write user2's payload into user1's filename
        val target = File(dir, "${serverA}_${user1}.json.gz")
        FileOutputStream(target).use { fos ->
            GZIPOutputStream(fos).bufferedWriter().use {
                it.write(HomeCacheStore.json.encodeToString(HomeCacheSnapshot.serializer(), validForUser2))
            }
        }

        assertNull(store.read(serverA, user1))
        assertFalse(target.exists())
    }

    @Test
    fun snapshotOlderThanSevenDaysExpiresAndIsDeleted() {
        val store = createStore()
        val snap =
            HomeCacheSnapshot(
                savedAtEpochMs = nowMs,
                serverId = serverA,
                userId = user1,
                settingsSource = HomePageSettingsSource.LOCAL,
                rows =
                    listOf(
                        CachedHomeRow(
                            rowKey = "continue_watching",
                            config = HomeRowConfig.ContinueWatching(),
                            title = "CW",
                            fetchedAtEpochMs = nowMs,
                            viewOptions = HomeRowViewOptions(),
                            payload = CachedHomeRowPayload.Items(listOf(movie())),
                        ),
                    ),
            )
        assertTrue(store.write(snap))

        // 6 days later: still valid
        nowMs += 6L * 24L * 60L * 60L * 1000L
        assertNotNull(store.read(serverA, user1))

        // 8 days later: expired and removed
        nowMs += 2L * 24L * 60L * 60L * 1000L
        assertNull(store.read(serverA, user1))
        val file = File(File(tempFolder.root, HomeCacheStore.CACHE_DIR_NAME), "${serverA}_${user1}.json.gz")
        assertFalse(file.exists())
    }

    @Test
    fun buildSnapshotSkipsErrorAndPendingRowsAndPreservesFallback() {
        val store = createStore()
        val cwConfig = HomeRowConfig.ContinueWatching()
        val recentConfig = HomeRowConfig.RecentlyAdded(moviesLib)
        val settings =
            HomePageResolvedSettings(
                userId = user1,
                source = HomePageSettingsSource.LOCAL,
                rows =
                    listOf(
                        HomeRowConfigDisplay(0, StringStringProvider("Continue Watching"), cwConfig),
                        HomeRowConfigDisplay(1, StringStringProvider("Recently added"), recentConfig),
                    ),
            )
        val keys = HomeRowMerge.rowKeysFor(settings.rows.map { it.config })
        val fallbackRecent =
            CachedHomeRow(
                rowKey = keys[1],
                config = recentConfig,
                title = "Recently added",
                fetchedAtEpochMs = nowMs - 10_000L,
                viewOptions = HomeRowViewOptions(),
                payload = CachedHomeRowPayload.Items(listOf(movie(name = "Cached Movie"))),
            )

        // Row 0 is authoritative empty Success; Row 1 errored during refresh
        val snapshot =
            store.buildSnapshot(
                serverId = serverA,
                userId = user1,
                settings = settings,
                rowKeys = keys,
                homeRows =
                    listOf(
                        HomeRowLoadingState.Success(StringStringProvider("Continue Watching"), emptyList(), rowType = cwConfig),
                        HomeRowLoadingState.Error(StringStringProvider("Recently added"), message = "timeout"),
                    ),
                rowFetchedAt = mapOf(keys[0] to nowMs),
                titleResolver = { HomeCacheStore.resolveTitle(null, it) },
                fallbackByKey = mapOf(keys[1] to fallbackRecent),
            )

        assertNotNull(snapshot)
        assertEquals(2, snapshot!!.rows.size)
        // Row 0 persisted authoritative empty list
        val row0Payload = snapshot.rows[0].payload as CachedHomeRowPayload.Items
        assertTrue(row0Payload.items.isEmpty())
        // Row 1 preserved previously cached row instead of writing an error
        val row1Payload = snapshot.rows[1].payload as CachedHomeRowPayload.Items
        assertEquals("Cached Movie", row1Payload.items.single().name)
    }
}
