package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.games.model.GameSummary
import com.github.damontecres.wholphin.util.HomeRowLoadingState
import java.util.UUID

/**
 * Fork-only: pure row keying, freshness policy, diff/merge engine, and Android TV D-pad focus/scroll
 * helpers for Stale-While-Revalidate main-menu caching and Option 1 Recently Added prepending.
 */
object HomeRowMerge {
    /** Tier 1 (Recently Added / Recently Released / Games): revalidate after 60 s on resume. */
    const val SHORT_TTL_MS = 60_000L

    /** Tier 2 (Personal rows / Suggestions / Favorites / etc.): revalidate after 10 min. */
    const val MEDIUM_TTL_MS = 10 * 60_000L

    enum class RowFreshnessTier {
        /** TTL = 0: always revalidate on open/resume while still showing cached items first. */
        ALWAYS,

        /** Short TTL (60 s) on resume; always revalidate on cold start. */
        SHORT,

        /** Medium TTL (10 min) on both resume and cold start. */
        MEDIUM,
    }

    /**
     * Result of merging fresh items against currently rendered items.
     *
     * When [changed] is false, [items] is the exact previous list instance so Compose can skip
     * recomposition with zero visual flicker.
     */
    data class MergeResult<T>(
        val items: List<T>,
        val prependedCount: Int,
        val hasStructuralChange: Boolean,
        val changed: Boolean,
    )

    /** Target scroll & saved-focus adjustment for an unfocused row whose head gained items. */
    data class ScrollAdjustment(
        val firstVisibleIndex: Int,
        val firstVisibleOffset: Int,
        val savedPosition: Int,
        val shouldScroll: Boolean,
    )

    private data class ItemFingerprint(
        val id: UUID,
        val name: String?,
        val played: Boolean?,
        val playedPercentage: Double?,
        val playbackPositionTicks: Long?,
        val isFavorite: Boolean?,
        val unplayedItemCount: Int?,
        val imageTags: Map<*, *>?,
        val backdropImageTags: List<String>?,
        val newEpisodeLabel: NewEpisodeSeries.NewLabel?,
    )

    /** Deterministic stable key for a single [HomeRowConfig]. */
    fun rowKey(config: HomeRowConfig): String =
        when (config) {
            is HomeRowConfig.ContinueWatching -> "continue_watching"
            is HomeRowConfig.NextUp -> "next_up"
            is HomeRowConfig.ContinueWatchingCombined -> "continue_watching_combined"
            is HomeRowConfig.RecentlyAdded -> "recently_added:${config.parentId}"
            is HomeRowConfig.RecentlyReleased -> "recently_released:${config.parentId}"
            is HomeRowConfig.Genres -> "genres:${config.parentId}"
            is HomeRowConfig.Studios -> "studios:${config.parentId}"
            is HomeRowConfig.Favorite -> "favorite:${config.kind.name}"
            is HomeRowConfig.Recordings -> "recordings"
            is HomeRowConfig.TvPrograms -> "tv_programs"
            is HomeRowConfig.TvChannels -> "tv_channels"
            is HomeRowConfig.Suggestions -> "suggestions:${config.parentId}"
            is HomeRowConfig.ByParent -> {
                "by_parent:${config.parentId}:${config.recursive}:${config.sort?.hashCode() ?: 0}:${config.filter.hashCode()}:${config.title.orEmpty()}"
            }
            is HomeRowConfig.Games -> "games:${config.libraryId}"
            is HomeRowConfig.GetItems -> "get_items:${config.title}:${config.filter.hashCode()}"
            is HomeRowConfig.CustomEndpoint -> {
                val queryPart =
                    config.query
                        .orEmpty()
                        .joinToString("&") { "${it.key}=${it.value}" }
                "custom:${config.endpoint}:$queryPart"
            }
        }

    /**
     * Produces unique deterministic keys matching [configs] 1:1. Duplicate configs get a `#2`, `#3`
     * suffix so `LazyColumn` never throws on duplicate item keys.
     */
    fun rowKeysFor(configs: List<HomeRowConfig>): List<String> {
        val seen = HashMap<String, Int>(configs.size)
        return configs.map { config ->
            val base = rowKey(config)
            val count = (seen[base] ?: 0) + 1
            seen[base] = count
            if (count == 1) base else "$base#$count"
        }
    }

    /**
     * Produces unique keys matching [items] 1:1 for `LazyRow`. Duplicate IDs get a `#2` suffix and
     * nulls get `"placeholder_<index>"` so Compose never crashes on duplicate keys.
     */
    fun <T> uniqueItemKeys(
        items: List<T?>,
        itemKey: (T) -> Any,
    ): List<Any> {
        val seen = HashMap<Any, Int>(items.size)
        return items.mapIndexed { index, item ->
            if (item == null) {
                "placeholder_$index"
            } else {
                val base = itemKey(item)
                val count = (seen[base] ?: 0) + 1
                seen[base] = count
                if (count == 1) base else "$base#$count"
            }
        }
    }

    /** Freshness tier for [config]. */
    fun freshnessTier(config: HomeRowConfig): RowFreshnessTier =
        when (config) {
            is HomeRowConfig.ContinueWatching,
            is HomeRowConfig.NextUp,
            is HomeRowConfig.ContinueWatchingCombined,
            is HomeRowConfig.Recordings,
            is HomeRowConfig.TvPrograms,
            -> RowFreshnessTier.ALWAYS

            is HomeRowConfig.CustomEndpoint -> {
                if (config.endpoint == PersonalRows.MY_REQUESTS) {
                    RowFreshnessTier.ALWAYS
                } else {
                    RowFreshnessTier.MEDIUM
                }
            }

            is HomeRowConfig.RecentlyAdded,
            is HomeRowConfig.RecentlyReleased,
            is HomeRowConfig.Games,
            -> RowFreshnessTier.SHORT

            is HomeRowConfig.Genres,
            is HomeRowConfig.Studios,
            is HomeRowConfig.Favorite,
            is HomeRowConfig.TvChannels,
            is HomeRowConfig.Suggestions,
            is HomeRowConfig.ByParent,
            is HomeRowConfig.GetItems,
            -> RowFreshnessTier.MEDIUM
        }

    /** Whether [config] is a watching-progress row that must stay immediately fresh. */
    fun isWatchingRow(config: HomeRowConfig?): Boolean =
        config is HomeRowConfig.ContinueWatching ||
            config is HomeRowConfig.NextUp ||
            config is HomeRowConfig.ContinueWatchingCombined

    /** Whether [config] supports Option 1 focus-safe Recently Added prepending. */
    fun isPrependRow(config: HomeRowConfig?): Boolean =
        config is HomeRowConfig.RecentlyAdded || config is HomeRowConfig.RecentlyReleased

    /**
     * Decides whether a row should be revalidated from the network on this pass.
     */
    fun shouldRevalidate(
        config: HomeRowConfig,
        lastFetchedAtMs: Long?,
        nowMs: Long,
        isColdStart: Boolean,
        forceRevalidate: Boolean,
        isDirty: Boolean,
    ): Boolean {
        if (forceRevalidate || isDirty || lastFetchedAtMs == null) return true
        val ageMs = nowMs - lastFetchedAtMs
        // Clock moved backwards: treat as stale so we never wedge on a future timestamp
        if (ageMs < 0L) return true
        return when (freshnessTier(config)) {
            RowFreshnessTier.ALWAYS -> true
            RowFreshnessTier.SHORT -> isColdStart || ageMs >= SHORT_TTL_MS
            RowFreshnessTier.MEDIUM -> ageMs >= MEDIUM_TTL_MS
        }
    }

    /**
     * Option 1 policy: defer a Recently Added / Recently Released prepend while that specific row
     * currently holds D-pad focus (and show a subtle `"N new"` badge), committing automatically when
     * focus leaves the row or the user presses Left on the first tile. Unfocused rows, metadata-only
     * updates (`prependedCount == 0`), and Continue Watching / Next Up rows commit immediately.
     */
    fun shouldDeferRowUpdate(
        config: HomeRowConfig?,
        isRowFocused: Boolean,
        prependedCount: Int,
    ): Boolean = isPrependRow(config) && isRowFocused && prependedCount > 0

    /**
     * Pure diff & merge for [BaseItem] rows.
     *
     * Preserves the exact [oldItems] reference when fingerprints (including watch state, favorites,
     * unwatched counts, image tags, and [NewEpisodeSeries.NewLabel]) are unchanged.
     */
    fun mergeItems(
        config: HomeRowConfig?,
        oldItems: List<BaseItem?>,
        freshItems: List<BaseItem?>,
        limit: Int = Int.MAX_VALUE,
        oldLabels: Map<UUID, NewEpisodeSeries.NewLabel> = emptyMap(),
        freshLabels: Map<UUID, NewEpisodeSeries.NewLabel> = oldLabels,
    ): MergeResult<BaseItem?> {
        val cappedFresh = if (limit > 0 && freshItems.size > limit) freshItems.take(limit) else freshItems
        if (oldItems.size == cappedFresh.size) {
            var identical = true
            for (i in oldItems.indices) {
                val oldFp = oldItems[i]?.let { fingerprint(it, oldLabels[it.id]) }
                val newFp = cappedFresh[i]?.let { fingerprint(it, freshLabels[it.id]) }
                if (oldFp != newFp) {
                    identical = false
                    break
                }
            }
            if (identical) {
                return MergeResult(
                    items = oldItems,
                    prependedCount = 0,
                    hasStructuralChange = false,
                    changed = false,
                )
            }
        }

        val oldIds = oldItems.map { it?.id }
        val newIds = cappedFresh.map { it?.id }
        val hasStructuralChange = oldIds != newIds

        val prependedCount =
            if (isPrependRow(config) && oldItems.isNotEmpty() && cappedFresh.isNotEmpty()) {
                countPrependedKeys(oldIds.filterNotNull(), newIds.filterNotNull())
            } else {
                0
            }

        return MergeResult(
            items = cappedFresh,
            prependedCount = prependedCount,
            hasStructuralChange = hasStructuralChange,
            changed = true,
        )
    }

    /** Pure diff & merge for Moonbase [GameSummary] rows. */
    fun mergeGames(
        oldGames: List<GameSummary>,
        freshGames: List<GameSummary>,
        limit: Int = Int.MAX_VALUE,
    ): MergeResult<GameSummary> {
        val cappedFresh = if (limit > 0 && freshGames.size > limit) freshGames.take(limit) else freshGames
        if (oldGames == cappedFresh) {
            return MergeResult(
                items = oldGames,
                prependedCount = 0,
                hasStructuralChange = false,
                changed = false,
            )
        }
        val oldIds = oldGames.map { it.id }
        val newIds = cappedFresh.map { it.id }
        return MergeResult(
            items = cappedFresh,
            prependedCount = countPrependedKeys(oldIds, newIds),
            hasStructuralChange = oldIds != newIds,
            changed = true,
        )
    }

    /** Pure diff & merge for [MyRequests.Entry] rows. */
    fun mergeRequests(
        oldEntries: List<MyRequests.Entry>,
        freshEntries: List<MyRequests.Entry>,
    ): MergeResult<MyRequests.Entry> {
        if (oldEntries == freshEntries) {
            return MergeResult(
                items = oldEntries,
                prependedCount = 0,
                hasStructuralChange = false,
                changed = false,
            )
        }
        val oldIds = oldEntries.map { it.requestId }
        val newIds = freshEntries.map { it.requestId }
        return MergeResult(
            items = freshEntries,
            prependedCount = countPrependedKeys(oldIds, newIds),
            hasStructuralChange = oldIds != newIds,
            changed = true,
        )
    }

    /**
     * Counts how many items were newly prepended ahead of the previous head in [newKeys].
     *
     * Handles:
     * - Brand-new items added at the head (`[A, B]` -> `[X, Y, A, B]` => 2)
     * - An existing series promoted to front for a new episode (`[A, B, C]` -> `[C, A, B]` => 1)
     * - Old head deleted/hidden (`[A, B, C]` -> `[B, C, D]` => 0)
     * - Old head deleted AND a new item added (`[A, B, C]` -> `[X, B, C]` => 1)
     */
    fun countPrependedKeys(
        oldKeys: List<Any>,
        newKeys: List<Any>,
    ): Int {
        if (oldKeys.isEmpty() || newKeys.isEmpty()) return 0
        val oldFirst = oldKeys.first()
        val anchorIdx = newKeys.indexOf(oldFirst)
        if (anchorIdx >= 0) {
            return anchorIdx
        }
        val oldSet = oldKeys.toHashSet()
        var count = 0
        for (key in newKeys) {
            if (key in oldSet) break
            count++
        }
        return count
    }

    /**
     * Computes scroll and saved-position updates for an unfocused row after [prependedCount] items
     * were prepended at index 0.
     *
     * - If the row was at index 0, offset 0: keeps scroll at 0 and resets saved position to 0 so
     *   new titles slide in cleanly at the front awaiting the user.
     * - If the user had scrolled sideways (`firstVisibleIndex > 0` or `firstVisibleOffset > 0`):
     *   advances both the scroll anchor and saved position by [prependedCount] so the viewport
     *   stays pinned to the same item.
     */
    fun resolveUnfocusedPrependScroll(
        firstVisibleIndex: Int,
        firstVisibleOffset: Int,
        savedPosition: Int,
        prependedCount: Int,
        newSize: Int,
    ): ScrollAdjustment {
        if (newSize <= 0) {
            return ScrollAdjustment(0, 0, 0, shouldScroll = false)
        }
        if (prependedCount <= 0) {
            return ScrollAdjustment(
                firstVisibleIndex = firstVisibleIndex.coerceIn(0, newSize - 1),
                firstVisibleOffset = firstVisibleOffset.coerceAtLeast(0),
                savedPosition = savedPosition.coerceIn(0, newSize - 1),
                shouldScroll = false,
            )
        }
        return if (firstVisibleIndex == 0 && firstVisibleOffset == 0) {
            ScrollAdjustment(
                firstVisibleIndex = 0,
                firstVisibleOffset = 0,
                savedPosition = 0,
                shouldScroll = true,
            )
        } else {
            ScrollAdjustment(
                firstVisibleIndex = (firstVisibleIndex + prependedCount).coerceIn(0, newSize - 1),
                firstVisibleOffset = firstVisibleOffset.coerceAtLeast(0),
                savedPosition = (savedPosition + prependedCount).coerceIn(0, newSize - 1),
                shouldScroll = true,
            )
        }
    }

    /**
     * Resolves the focused column index after a focused row's items change (e.g. Continue Watching /
     * Next Up after returning from playback).
     *
     * Returns `-1` when [newItemKeys] is empty so the caller can move focus cleanly to another row
     * or Quick Pills instead of dropping focus to the nav drawer.
     */
    fun resolveFocusedItemIndex(
        focusedItemKey: Any?,
        newItemKeys: List<Any?>,
        previousColumn: Int,
    ): Int {
        if (newItemKeys.isEmpty()) return -1
        if (focusedItemKey != null) {
            val found = newItemKeys.indexOf(focusedItemKey)
            if (found >= 0) return found
        }
        return previousColumn.coerceIn(0, newItemKeys.lastIndex)
    }

    /**
     * Finds the nearest non-empty row index when a previously focused row becomes empty, preferring
     * the next row downward and falling back upward. Returns `-1` when no row has focusable items.
     */
    fun resolveFallbackRowIndex(
        rows: List<HomeRowLoadingState>,
        previousRowIndex: Int,
        removedRequests: Set<Int> = emptySet(),
    ): Int {
        if (rows.isEmpty()) return -1
        val start = previousRowIndex.coerceIn(0, rows.lastIndex)
        for (i in start until rows.size) {
            if (hasFocusableItems(rows[i], removedRequests)) return i
        }
        for (i in (start - 1) downTo 0) {
            if (hasFocusableItems(rows[i], removedRequests)) return i
        }
        return -1
    }

    /** Whether [row] currently renders at least one focusable card. */
    fun hasFocusableItems(
        row: HomeRowLoadingState?,
        removedRequests: Set<Int> = emptySet(),
    ): Boolean =
        when (row) {
            is HomeRowLoadingState.Success -> row.items.isNotEmpty()
            is HomeRowLoadingState.Games -> row.games.isNotEmpty()
            is HomeRowLoadingState.Requests -> row.visible(removedRequests).isNotEmpty()
            else -> false
        }

    /** Whether [row] carries renderable cached or live data (including an authoritative empty list). */
    fun hasRenderableData(row: HomeRowLoadingState?): Boolean =
        row is HomeRowLoadingState.Success ||
            row is HomeRowLoadingState.Games ||
            row is HomeRowLoadingState.Requests

    /** Option 1: pressing Left on tile 0 of a focused row with staged prepends commits them. */
    fun shouldCommitPendingOnKey(
        isLeftKeyDown: Boolean,
        currentColumn: Int,
        hasPending: Boolean,
    ): Boolean = isLeftKeyDown && currentColumn == 0 && hasPending

    private fun fingerprint(
        item: BaseItem,
        newEpisodeLabel: NewEpisodeSeries.NewLabel?,
    ): ItemFingerprint {
        val dto = item.data
        val userData = dto.userData
        return ItemFingerprint(
            id = dto.id,
            name = dto.name,
            played = userData?.played,
            playedPercentage = userData?.playedPercentage,
            playbackPositionTicks = userData?.playbackPositionTicks,
            isFavorite = userData?.isFavorite,
            unplayedItemCount = userData?.unplayedItemCount,
            imageTags = dto.imageTags,
            backdropImageTags = dto.backdropImageTags,
            newEpisodeLabel = newEpisodeLabel,
        )
    }
}
