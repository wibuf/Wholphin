package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.data.model.KeyValueEntry
import com.github.damontecres.wholphin.games.model.GameSummary
import com.github.damontecres.wholphin.ui.util.StringStringProvider
import com.github.damontecres.wholphin.util.HomeRowLoadingState
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class HomeRowMergeTest {
    private val moviesLib = UUID.fromString("10000000-0000-0000-0000-000000000001")
    private val tvLib = UUID.fromString("10000000-0000-0000-0000-000000000002")

    private fun item(
        id: UUID = UUID.randomUUID(),
        name: String = "Title",
        played: Boolean = false,
        playedPercentage: Double? = null,
        isFavorite: Boolean = false,
        unplayedCount: Int? = null,
    ): BaseItem =
        BaseItem(
            BaseItemDto(
                id = id,
                type = BaseItemKind.MOVIE,
                name = name,
                userData =
                    UserItemDataDto(
                        played = played,
                        playedPercentage = playedPercentage,
                        playbackPositionTicks = 0L,
                        isFavorite = isFavorite,
                        unplayedItemCount = unplayedCount,
                        playCount = if (played) 1 else 0,
                        key = id.toString(),
                        itemId = id,
                    ),
            ),
        )

    @Test
    fun rowKeysAreDeterministicAndDisambiguateDuplicates() {
        val configs =
            listOf(
                HomeRowConfig.ContinueWatching(),
                HomeRowConfig.RecentlyAdded(moviesLib),
                HomeRowConfig.RecentlyAdded(moviesLib),
                HomeRowConfig.CustomEndpoint(PersonalRows.PREFIX + "mood", "Mood 1", query = listOf(KeyValueEntry("slot", "1"))),
                HomeRowConfig.CustomEndpoint(PersonalRows.PREFIX + "mood", "Mood 2", query = listOf(KeyValueEntry("slot", "2"))),
            )
        val keys = HomeRowMerge.rowKeysFor(configs)
        assertEquals(
            listOf(
                "continue_watching",
                "recently_added:$moviesLib",
                "recently_added:$moviesLib#2",
                "custom:/wholphin/rows/mood:slot=1",
                "custom:/wholphin/rows/mood:slot=2",
            ),
            keys,
        )
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun uniqueItemKeysDisambiguatesDuplicateIdsAndNulls() {
        val idA = UUID.randomUUID()
        val idB = UUID.randomUUID()
        val keys = HomeRowMerge.uniqueItemKeys(listOf(idA, null, idA, idB)) { it }
        assertEquals(listOf<Any>(idA, "placeholder_1", "$idA#2", idB), keys)
    }

    @Test
    fun freshnessTiersAndTtlPoliciesEnforceContinueWatchingFreshness() {
        val now = 1_000_000L
        val cw = HomeRowConfig.ContinueWatching()
        val nextUp = HomeRowConfig.NextUp()
        val myReq = HomeRowConfig.CustomEndpoint(PersonalRows.MY_REQUESTS, "My requests")
        val recent = HomeRowConfig.RecentlyAdded(moviesLib)
        val personal = HomeRowConfig.CustomEndpoint(PersonalRows.PREFIX + "picked-for-you", "Picked for you")

        // Tier 0: always revalidates even 1 ms after last fetch
        assertTrue(HomeRowMerge.shouldRevalidate(cw, now - 1L, now, isColdStart = false, forceRevalidate = false, isDirty = false))
        assertTrue(HomeRowMerge.shouldRevalidate(nextUp, now - 1L, now, isColdStart = false, forceRevalidate = false, isDirty = false))
        assertTrue(HomeRowMerge.shouldRevalidate(myReq, now - 1L, now, isColdStart = false, forceRevalidate = false, isDirty = false))

        // Tier 1: skips on warm resume within 60s, revalidates on cold start or at >= 60s
        assertFalse(HomeRowMerge.shouldRevalidate(recent, now - 30_000L, now, isColdStart = false, forceRevalidate = false, isDirty = false))
        assertTrue(HomeRowMerge.shouldRevalidate(recent, now - 30_000L, now, isColdStart = true, forceRevalidate = false, isDirty = false))
        assertTrue(HomeRowMerge.shouldRevalidate(recent, now - 60_000L, now, isColdStart = false, forceRevalidate = false, isDirty = false))

        // Tier 2: skips within 10 min even on cold start, revalidates at >= 10 min or on force/dirty
        assertFalse(HomeRowMerge.shouldRevalidate(personal, now - 5 * 60_000L, now, isColdStart = true, forceRevalidate = false, isDirty = false))
        assertTrue(HomeRowMerge.shouldRevalidate(personal, now - 10 * 60_000L, now, isColdStart = false, forceRevalidate = false, isDirty = false))
        assertTrue(HomeRowMerge.shouldRevalidate(personal, now - 1_000L, now, isColdStart = false, forceRevalidate = true, isDirty = false))
        assertTrue(HomeRowMerge.shouldRevalidate(personal, now - 1_000L, now, isColdStart = false, forceRevalidate = false, isDirty = true))
        // Backwards clock jump treats entry as stale
        assertTrue(HomeRowMerge.shouldRevalidate(personal, now + 5_000L, now, isColdStart = false, forceRevalidate = false, isDirty = false))
    }

    @Test
    fun mergeItemsNoOpReturnsExactPreviousListInstance() {
        val a = item(name = "A")
        val b = item(name = "B")
        val oldList: List<BaseItem?> = listOf(a, b)
        val freshList: List<BaseItem?> = listOf(a.copy(), b.copy())

        val result = HomeRowMerge.mergeItems(HomeRowConfig.RecentlyAdded(moviesLib), oldList, freshList)
        assertFalse(result.changed)
        assertFalse(result.hasStructuralChange)
        assertEquals(0, result.prependedCount)
        assertSame("No-op merge must preserve previous list identity", oldList, result.items)
    }

    @Test
    fun mergeItemsDetectsMetadataAndNewEpisodeLabelChangesWithoutPrepend() {
        val idA = UUID.randomUUID()
        val oldList: List<BaseItem?> = listOf(item(idA, "Show", played = false, playedPercentage = 10.0))
        val updatedProgress: List<BaseItem?> = listOf(item(idA, "Show", played = false, playedPercentage = 55.0))

        val progressMerge = HomeRowMerge.mergeItems(HomeRowConfig.RecentlyAdded(tvLib), oldList, updatedProgress)
        assertTrue(progressMerge.changed)
        assertFalse(progressMerge.hasStructuralChange)
        assertEquals(0, progressMerge.prependedCount)
        assertNotSame(oldList, progressMerge.items)

        val labelMerge =
            HomeRowMerge.mergeItems(
                config = HomeRowConfig.RecentlyAdded(tvLib),
                oldItems = oldList,
                freshItems = listOf(item(idA, "Show", played = false, playedPercentage = 10.0)),
                oldLabels = mapOf(idA to NewEpisodeSeries.NewLabel("S1 E1", false)),
                freshLabels = mapOf(idA to NewEpisodeSeries.NewLabel("S1 E2", false)),
            )
        assertTrue(labelMerge.changed)
        assertEquals(0, labelMerge.prependedCount)
    }

    @Test
    fun mergeItemsCountsRecentlyAddedPrependsAcrossAllEdgeCases() {
        val a = item(name = "A")
        val b = item(name = "B")
        val c = item(name = "C")
        val x = item(name = "X")
        val y = item(name = "Y")
        val config = HomeRowConfig.RecentlyAdded(moviesLib)

        // 2 brand-new items added at front, capped at limit = 4
        val prepended = HomeRowMerge.mergeItems(config, listOf(a, b, c), listOf(x, y, a, b, c), limit = 4)
        assertTrue(prepended.changed)
        assertTrue(prepended.hasStructuralChange)
        assertEquals(2, prepended.prependedCount)
        assertEquals(listOf(x.id, y.id, a.id, b.id), prepended.items.map { it?.id })

        // Existing series C gets a new episode and moves to front
        val promoted = HomeRowMerge.mergeItems(config, listOf(a, b, c), listOf(c, a, b))
        assertEquals(1, promoted.prependedCount)

        // Old head A deleted/watched-hidden -> 0 prepends
        val deletedHead = HomeRowMerge.mergeItems(config, listOf(a, b, c), listOf(b, c))
        assertEquals(0, deletedHead.prependedCount)

        // Old head A deleted AND 1 new item X added -> 1 prepend
        val deletedAndAdded = HomeRowMerge.mergeItems(config, listOf(a, b, c), listOf(x, b, c))
        assertEquals(1, deletedAndAdded.prependedCount)

        // Non-positive limit (e.g. unset protobuf default 0) never truncates fresh items
        val zeroLimit = HomeRowMerge.mergeItems(config, listOf(a), listOf(x, a), limit = 0)
        assertEquals(listOf(x.id, a.id), zeroLimit.items.map { it?.id })
    }

    @Test
    fun mergeGamesPreservesIdentityWhenUnchangedAndCountsPrepends() {
        val g1 = GameSummary(id = "1", title = "Mario")
        val g2 = GameSummary(id = "2", title = "Zelda")
        val gNew = GameSummary(id = "3", title = "Metroid")
        val old = listOf(g1, g2)

        val same = HomeRowMerge.mergeGames(old, listOf(g1, g2))
        assertFalse(same.changed)
        assertSame(old, same.items)

        val updated = HomeRowMerge.mergeGames(old, listOf(gNew, g1, g2))
        assertTrue(updated.changed)
        assertEquals(1, updated.prependedCount)
    }

    @Test
    fun option1DeferralAppliesOnlyToFocusedPrependRowsWithNewItems() {
        val recent = HomeRowConfig.RecentlyAdded(moviesLib)
        val released = HomeRowConfig.RecentlyReleased(moviesLib)
        val cw = HomeRowConfig.ContinueWatching()

        // Option 1: defer when focused AND prependedCount > 0
        assertTrue(HomeRowMerge.shouldDeferRowUpdate(recent, isRowFocused = true, prependedCount = 2))
        assertTrue(HomeRowMerge.shouldDeferRowUpdate(released, isRowFocused = true, prependedCount = 1))

        // Immediate prepend on unfocused row
        assertFalse(HomeRowMerge.shouldDeferRowUpdate(recent, isRowFocused = false, prependedCount = 2))
        // Immediate metadata-only refresh on focused row (no cards moving)
        assertFalse(HomeRowMerge.shouldDeferRowUpdate(recent, isRowFocused = true, prependedCount = 0))
        // Immediate update on Continue Watching even when focused
        assertFalse(HomeRowMerge.shouldDeferRowUpdate(cw, isRowFocused = true, prependedCount = 2))
    }

    @Test
    fun unfocusedPrependScrollAnchorsProperlyAtStartAndWhenScrolledSideways() {
        // At index 0, offset 0 -> keep at 0 so new items glide into view at the front
        val atStart =
            HomeRowMerge.resolveUnfocusedPrependScroll(
                firstVisibleIndex = 0,
                firstVisibleOffset = 0,
                savedPosition = 0,
                prependedCount = 2,
                newSize = 10,
            )
        assertEquals(0, atStart.firstVisibleIndex)
        assertEquals(0, atStart.firstVisibleOffset)
        assertEquals(0, atStart.savedPosition)
        assertTrue(atStart.shouldScroll)

        // Scrolled sideways -> shift viewport and saved position by prependedCount
        val scrolled =
            HomeRowMerge.resolveUnfocusedPrependScroll(
                firstVisibleIndex = 4,
                firstVisibleOffset = 24,
                savedPosition = 5,
                prependedCount = 2,
                newSize = 12,
            )
        assertEquals(6, scrolled.firstVisibleIndex)
        assertEquals(24, scrolled.firstVisibleOffset)
        assertEquals(7, scrolled.savedPosition)
        assertTrue(scrolled.shouldScroll)
    }

    @Test
    fun focusedItemIndexTracksKeyClampsOnRemovalAndSignalsEmptyRow() {
        val a = UUID.randomUUID()
        val b = UUID.randomUUID()
        val c = UUID.randomUUID()

        // Item B moved from col 1 to col 0 -> tracks B
        assertEquals(0, HomeRowMerge.resolveFocusedItemIndex(b, listOf(b, c), previousColumn = 1))
        // Item B removed -> clamps previous col 2 to last index 1
        assertEquals(1, HomeRowMerge.resolveFocusedItemIndex(b, listOf(a, c), previousColumn = 2))
        // Row emptied -> returns -1
        assertEquals(-1, HomeRowMerge.resolveFocusedItemIndex(a, emptyList(), previousColumn = 0))
    }

    @Test
    fun fallbackRowIndexMovesToNearestNonEmptyRow() {
        val empty = HomeRowLoadingState.Success(StringStringProvider("Empty"), emptyList())
        val filled = HomeRowLoadingState.Success(StringStringProvider("Filled"), listOf(item()))

        assertEquals(1, HomeRowMerge.resolveFallbackRowIndex(listOf(empty, filled), previousRowIndex = 0))
        assertEquals(0, HomeRowMerge.resolveFallbackRowIndex(listOf(filled, empty), previousRowIndex = 1))
        assertEquals(-1, HomeRowMerge.resolveFallbackRowIndex(listOf(empty, empty), previousRowIndex = 0))
    }

    @Test
    fun leftAtStartCommitsPendingOnlyAtColumnZeroWithPendingBadge() {
        assertTrue(HomeRowMerge.shouldCommitPendingOnKey(isLeftKeyDown = true, currentColumn = 0, hasPending = true))
        assertFalse(HomeRowMerge.shouldCommitPendingOnKey(isLeftKeyDown = true, currentColumn = 1, hasPending = true))
        assertFalse(HomeRowMerge.shouldCommitPendingOnKey(isLeftKeyDown = true, currentColumn = 0, hasPending = false))
        assertFalse(HomeRowMerge.shouldCommitPendingOnKey(isLeftKeyDown = false, currentColumn = 0, hasPending = true))
    }
}
