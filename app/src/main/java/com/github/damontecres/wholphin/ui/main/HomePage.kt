package com.github.damontecres.wholphin.ui.main

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.lifecycleScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.data.model.HomeRowViewOptions
import com.github.damontecres.wholphin.data.model.QuickDetailsData
import com.github.damontecres.wholphin.games.ui.GameHomeHeader
import com.github.damontecres.wholphin.games.ui.GamesHomeRow
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.services.HomeRowMerge
import com.github.damontecres.wholphin.services.ResolvedPill
import com.github.damontecres.wholphin.services.NewEpisodeSeries
import com.github.damontecres.wholphin.ui.Cards
import com.github.damontecres.wholphin.ui.cards.BannerCard
import com.github.damontecres.wholphin.ui.cards.BannerCardWithTitle
import com.github.damontecres.wholphin.ui.cards.GenreCard
import com.github.damontecres.wholphin.ui.cards.ItemRow
import com.github.damontecres.wholphin.ui.cards.StudioCard
import com.github.damontecres.wholphin.ui.cards.ViewMoreCard
import com.github.damontecres.wholphin.ui.components.CircularProgress
import com.github.damontecres.wholphin.ui.components.ContextMenu
import com.github.damontecres.wholphin.ui.components.ContextMenuActions
import com.github.damontecres.wholphin.ui.components.ContextMenuDialog
import com.github.damontecres.wholphin.ui.components.EpisodeName
import com.github.damontecres.wholphin.ui.components.ErrorMessage
import com.github.damontecres.wholphin.ui.components.FocusableItemRow
import com.github.damontecres.wholphin.ui.components.HeaderUtils
import com.github.damontecres.wholphin.ui.components.LoadingPage
import com.github.damontecres.wholphin.ui.components.QuickDetails
import com.github.damontecres.wholphin.ui.components.TitleOrLogo
import com.github.damontecres.wholphin.ui.components.rememberLogoUrl
import com.github.damontecres.wholphin.ui.data.ItemDetailsDialog
import com.github.damontecres.wholphin.ui.data.ItemDetailsDialogInfo
import com.github.damontecres.wholphin.ui.data.RowColumn
import com.github.damontecres.wholphin.ui.data.rememberAddToPlaylistDialog
import com.github.damontecres.wholphin.ui.indexOfFirstOrNull
import com.github.damontecres.wholphin.ui.isNotNullOrBlank
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.playback.isPlayKeyUp
import com.github.damontecres.wholphin.ui.playback.playable
import com.github.damontecres.wholphin.ui.playback.scale
import com.github.damontecres.wholphin.ui.rememberPosition
import com.github.damontecres.wholphin.ui.tryRequestFocus
import com.github.damontecres.wholphin.ui.util.ScrollToTopBringIntoViewSpec
import com.github.damontecres.wholphin.util.HomeRowLoadingState
import com.github.damontecres.wholphin.util.LoadingState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.DateTime
import org.jellyfin.sdk.model.api.BaseItemKind
import timber.log.Timber
import java.util.UUID
import kotlin.time.Duration

@Composable
fun HomePage(
    preferences: UserPreferences,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    LifecycleStartEffect(Unit) {
        viewModel.init()
        onStopOrDispose { }
    }
    val state by viewModel.state.collectAsState()
    val loading = state.loadingState
    val refreshing = state.refreshState
    val homeRows = state.homeRows
    val rowKeys = state.rowKeys
    val pendingUpdates = state.pendingUpdates
    val isCachedSnapshot = state.isCachedSnapshot

    when (val state = loading) {
        is LoadingState.Error -> {
            ErrorMessage(state, modifier)
        }

        LoadingState.Loading,
        LoadingState.Pending,
        -> {
            LoadingPage(modifier)
        }

        LoadingState.Success -> {
            var showContextMenu by remember { mutableStateOf<ContextMenu?>(null) }
            var showPlaylistDialog = rememberAddToPlaylistDialog()
            var overviewDialog by remember { mutableStateOf<ItemDetailsDialogInfo?>(null) }
            var position by rememberPosition()

            val onFocusPosition = remember { { it: RowColumn -> position = it } }
            val currentHomePrefs by rememberUpdatedState(preferences.appPreferences.homePagePreferences)
            val onClickItem =
                remember {
                    { clickedPosition: RowColumn, item: BaseItem ->
                        position = clickedPosition
                        if (currentHomePrefs.clickToPlay &&
                            homeRows.getOrNull(clickedPosition.row)?.isContinueWatchingNextUp == true
                        ) {
                            if (BuildConfig.GOOSEFLIX) viewModel.markWatchingRowsDirty()
                            viewModel.navigationManager.navigateTo(Destination.Playback(item))
                        } else {
                            viewModel.navigationManager.navigateTo(item.destination())
                        }
                    }
                }
            val onLongClickItem =
                remember {
                    { clickedPosition: RowColumn, item: BaseItem ->
                        position = clickedPosition
                        val row =
                            (homeRows.getOrNull(clickedPosition.row) as? HomeRowLoadingState.Success)
                        val canRemoveContinueWatching =
                            row?.rowType is HomeRowConfig.ContinueWatching || row?.rowType is HomeRowConfig.ContinueWatchingCombined
                        val canRemoveNextUp =
                            row?.rowType is HomeRowConfig.NextUp || row?.rowType is HomeRowConfig.ContinueWatchingCombined
                        showContextMenu =
                            ContextMenu.ForBaseItem(
                                fromLongClick = true,
                                item = item,
                                chosenStreams = null,
                                showGoTo = true,
                                showStreamChoices = false,
                                canDelete =
                                    viewModel.canDelete(
                                        item,
                                        preferences.appPreferences,
                                    ),
                                canRemoveContinueWatching = canRemoveContinueWatching,
                                canRemoveNextUp = canRemoveNextUp,
                                canDontRecommend =
                                    BuildConfig.GOOSEFLIX &&
                                        (row?.rowType as? HomeRowConfig.CustomEndpoint)
                                            ?.let(com.github.damontecres.wholphin.services.PersonalRows::isPersonal) == true,
                                actions =
                                    ContextMenuActions(
                                        navigateTo = viewModel.navigationManager::navigateTo,
                                        onClickWatch = viewModel::setWatched,
                                        onClickFavorite = viewModel::setFavorite,
                                        onClickAddPlaylist = showPlaylistDialog::showFor,
                                        onSendMediaInfo = viewModel.serverReportService::sendMediaReportFor,
                                        onDeleteItem = {
                                            viewModel.deleteItem(position, it)
                                        },
                                        onChooseVersion = { _, _ ->
                                            // Not supported on this page
                                        },
                                        onChooseTracks = {
                                            // Not supported on this page
                                        },
                                        onShowOverview = {
                                            overviewDialog = ItemDetailsDialogInfo(it)
                                        },
                                        onClearChosenStreams = {},
                                        onClickRemoveFromNextUp = viewModel::removeFromNextUp,
                                        onClickDontRecommend = viewModel::dontRecommend,
                                    ),
                            )
                    }
                }
            val onClickPlay =
                remember {
                    { _: RowColumn, item: BaseItem ->
                        if (BuildConfig.GOOSEFLIX) viewModel.markWatchingRowsDirty()
                        viewModel.navigationManager.navigateTo(Destination.Playback(item))
                    }
                }
            val onClickViewMore =
                remember {
                    { _: RowColumn, row: HomeRowLoadingState.Success ->
                        viewModel.navigationManager.navigateTo(
                            Destination.MoreHomeRow(row.title, row.rowType!!, row.items.size),
                        )
                    }
                }

            HomePageContent(
                homeRows = homeRows,
                position = position,
                onFocusPosition = onFocusPosition,
                onClickItem = onClickItem,
                onLongClickItem = onLongClickItem,
                onClickPlay = onClickPlay,
                loadingState = refreshing,
                showClock = preferences.appPreferences.interfacePreferences.showClock,
                onUpdateBackdrop = viewModel::updateBackdrop,
                showLogo = preferences.appPreferences.interfacePreferences.showLogos,
                showViewMore = true,
                onClickViewMore = onClickViewMore,
                showQuickPills = true,
                navLogEnabled = preferences.appPreferences.debugLogging,
                rowKeys = rowKeys,
                pendingUpdates = pendingUpdates,
                isCachedSnapshot = isCachedSnapshot,
                onRowFocusChanged = viewModel::onRowFocusChanged,
                onCommitPendingRow = viewModel::commitPendingRow,
                modifier = modifier,
            )
            overviewDialog?.let { info ->
                ItemDetailsDialog(
                    info = info,
                    showFilePath = false,
                    onDismissRequest = { overviewDialog = null },
                )
            }
            showContextMenu?.let { contextMenu ->
                ContextMenuDialog(
                    onDismissRequest = { showContextMenu = null },
                    getMediaSource = null,
                    contextMenu = contextMenu,
                    preferredSubtitleLanguage = null,
                )
            }
            showPlaylistDialog.Compose()
        }
    }
}

val HomeRowLoadingState?.isContinueWatchingNextUp: Boolean
    get() =
        (this as? HomeRowLoadingState.Success).let { row ->
            row?.rowType is HomeRowConfig.ContinueWatching ||
                row?.rowType is HomeRowConfig.NextUp ||
                row?.rowType is HomeRowConfig.ContinueWatchingCombined
        }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomePageContent(
    homeRows: List<HomeRowLoadingState>,
    position: RowColumn,
    onFocusPosition: (RowColumn) -> Unit,
    onClickItem: (RowColumn, BaseItem) -> Unit,
    onLongClickItem: (RowColumn, BaseItem) -> Unit,
    onClickPlay: (RowColumn, BaseItem) -> Unit,
    showClock: Boolean,
    onUpdateBackdrop: (BaseItem) -> Unit,
    showLogo: Boolean,
    showViewMore: Boolean,
    modifier: Modifier = Modifier,
    loadingState: LoadingState? = null,
    listState: LazyListState = rememberLazyListState(),
    takeFocus: Boolean = true,
    showEmptyRows: Boolean = false,
    headerComposable: @Composable (focusedItem: BaseItem?) -> Unit = { focusedItem ->
        HomePageHeader(
            item = focusedItem,
            showLogo = showLogo,
            modifier = HeaderUtils.modifier,
            newEpisode =
                NewEpisodeSeries.label(focusedItem)?.let {
                    stringResource(if (it.season) R.string.new_season_line else R.string.new_episode_line, it.text)
                },
        )
    },
    onClickViewMore: (RowColumn, HomeRowLoadingState.Success) -> Unit = { _, _ -> },
    showQuickPills: Boolean = false,
    navLogEnabled: Boolean = false,
    rowKeys: List<String> = emptyList(),
    pendingUpdates: Map<String, PendingRowUpdate> = emptyMap(),
    isCachedSnapshot: Boolean = false,
    onRowFocusChanged: (String?) -> Unit = {},
    onCommitPendingRow: (String) -> Unit = {},
) {
    // Fork (GooseFlix #1421): an optional first row of one-press pills, for accounts that have them
    val pillsViewModel: QuickPillsViewModel? = if (showQuickPills) hiltViewModel() else null
    val noPills = remember { MutableStateFlow<List<ResolvedPill>>(emptyList()) }
    val pills by (pillsViewModel?.pills ?: noPills).collectAsState()
    if (pillsViewModel != null) {
        LifecycleStartEffect(pillsViewModel) {
            pillsViewModel.load()
            onStopOrDispose { }
        }
    }
    if (pillsViewModel != null) {
        // Live game pills come and go with the game, so look again every minute while home is up
        LifecycleResumeEffect(pillsViewModel) {
            val job =
                lifecycleScope.launch {
                    while (true) {
                        delay(LIVE_PILLS_INTERVAL_MS)
                        pillsViewModel.refreshLive()
                    }
                }
            onPauseOrDispose { job.cancel() }
        }
    }
    var focusedPill by remember { mutableStateOf<ResolvedPill?>(null) }
    val pillsFocusRequester = remember { FocusRequester() }
    val pillsReady by (pillsViewModel?.ready ?: remember { MutableStateFlow(true) }).collectAsState()
    // Where focus goes when the page (re)appears: the pills on first open, and again after
    // coming back from something opened with a pill (Guide, a channel)
    var lastFocusOnPills by rememberSaveable { mutableStateOf(true) }
    val pillsOffset = if (pills.isNotEmpty()) 1 else 0

    val focusedItem =
        remember(homeRows, position) {
            (homeRows.getOrNull(position.row) as? HomeRowLoadingState.Success)?.items?.getOrNull(
                position.column,
            )
        }

    val effectiveRowKeys =
        remember(homeRows.size, rowKeys) {
            if (rowKeys.size == homeRows.size) {
                rowKeys
            } else {
                List(homeRows.size) { "row_$it" }
            }
        }
    val focusRequesterCache = remember { mutableMapOf<String, FocusRequester>() }
    val rowFocusRequesters =
        remember(effectiveRowKeys) {
            effectiveRowKeys.map { key ->
                focusRequesterCache.getOrPut(key) { FocusRequester() }
            }
        }
    var focusedRowKey by remember { mutableStateOf<String?>(null) }
    var focusedItemKey by remember { mutableStateOf<Any?>(null) }
    var firstFocused by remember { mutableStateOf(false) }

    val currentPosition by rememberUpdatedState(position)
    val currentOnFocusPosition by rememberUpdatedState(onFocusPosition)
    val currentOnClickPlay by rememberUpdatedState(onClickPlay)
    val currentOnRowFocusChanged by rememberUpdatedState(onRowFocusChanged)
    val currentOnCommitPendingRow by rememberUpdatedState(onCommitPendingRow)
    val removedRequests by com.github.damontecres.wholphin.services.MyRequests.removed.collectAsState()

    // Fork: when a focused row updates (e.g. Continue Watching shrinks or empties after playback),
    // keep focus on the same item key or cleanly step to the nearest non-empty row / Quick Pills
    LaunchedEffect(homeRows, effectiveRowKeys, removedRequests) {
        val activeRowKey = focusedRowKey ?: return@LaunchedEffect
        val rowIndex = effectiveRowKeys.indexOf(activeRowKey)
        val row = homeRows.getOrNull(rowIndex)
        if (rowIndex < 0 || !HomeRowMerge.hasFocusableItems(row, removedRequests)) {
            val fallbackIndex = HomeRowMerge.resolveFallbackRowIndex(homeRows, currentPosition.row, removedRequests)
            if (fallbackIndex >= 0) {
                val fallbackKey = effectiveRowKeys.getOrNull(fallbackIndex)
                focusedRowKey = fallbackKey
                focusedItemKey = null
                currentOnFocusPosition(RowColumn(fallbackIndex, 0))
                currentOnRowFocusChanged(fallbackKey)
                rowFocusRequesters.getOrNull(fallbackIndex)?.tryRequestFocus()
            } else if (pills.isNotEmpty()) {
                focusedRowKey = null
                focusedItemKey = null
                currentOnRowFocusChanged(null)
                pillsFocusRequester.tryRequestFocus()
            }
        } else if (row is HomeRowLoadingState.Success) {
            val itemIds = row.items.map { it?.id }
            val resolvedCol =
                HomeRowMerge.resolveFocusedItemIndex(
                    focusedItemKey = focusedItemKey,
                    newItemKeys = itemIds,
                    previousColumn = currentPosition.column,
                )
            if (resolvedCol >= 0 && (rowIndex != currentPosition.row || resolvedCol != currentPosition.column)) {
                currentOnFocusPosition(RowColumn(rowIndex, resolvedCol))
            }
        }
    }

    if (takeFocus) {
        LaunchedEffect(homeRows, pillsReady, pills.isNotEmpty()) {
            // Wait to learn whether there are pills, or rows would take focus first and keep it
            if (!pillsReady) return@LaunchedEffect
            if (!firstFocused && pills.isNotEmpty() && lastFocusOnPills) {
                listState.scrollToItem(0)
                // The pills row may not be laid out yet on the frame it first appears, and a
                // request then fails, leaving focus on the nav drawer: keep trying for a moment
                repeat(PILL_FOCUS_ATTEMPTS) {
                    if (!firstFocused) {
                        firstFocused = pillsFocusRequester.tryRequestFocus()
                        if (!firstFocused) delay(50)
                    }
                }
                if (firstFocused) return@LaunchedEffect
            }
            if (!firstFocused && homeRows.isNotEmpty()) {
                if (position.row >= 0) {
                    val index = position.row.coerceIn(0, rowFocusRequesters.lastIndex)
                    rowFocusRequesters.getOrNull(index)?.tryRequestFocus()
                    firstFocused = true
                } else {
                    // Waiting for the first home row to load, then focus on it
                    homeRows
                        .indexOfFirstOrNull { it is HomeRowLoadingState.Success && it.items.isNotEmpty() }
                        ?.let {
                            rowFocusRequesters[it].tryRequestFocus()
                            firstFocused = true
                            delay(50)
                            listState.scrollToItem(it + pillsOffset)
                        }
                }
            }
        }
    }
    LaunchedEffect(onUpdateBackdrop, focusedItem, focusedPill == null) {
        // Also on leaving the pills, whose backdrop would otherwise stay up behind the row item
        if (focusedPill == null) focusedItem?.let { onUpdateBackdrop.invoke(it) }
    }
    // Fork: a held up/down moves one row at a time at a steady pace, see HoldThrottle
    val holdThrottle = remember { HoldThrottle() }
    val navLog = remember(navLogEnabled) { HomeNavLog(navLogEnabled) }
    Box(modifier = modifier) {
        Column(
            modifier =
                Modifier
                    .onPreviewKeyEvent { event ->
                        holdThrottle.consumes(event, navLog::log.takeIf { navLog.enabled }).also { dropped ->
                            if (navLog.enabled && !dropped && event.type == KeyEventType.KeyDown) {
                                val visible = listState.layoutInfo.visibleItemsInfo.map { it.index }
                                navLog.log(
                                    "  at row=${currentPosition.row} col=${currentPosition.column} " +
                                        "pill=${focusedPill != null} first=${listState.firstVisibleItemIndex} " +
                                        "visible=$visible scrolling=${listState.isScrollInProgress}",
                                )
                            }
                        }
                    }
                    .focusProperties {
                        onEnter = {
                            rowFocusRequesters.getOrNull(currentPosition.row)?.tryRequestFocus()
                        }
                    }.fillMaxSize(),
        ) {
            // Fork: a focused game gets its own header; games aren't Jellyfin items
            val focusedGame =
                remember(homeRows, position) {
                    (homeRows.getOrNull(position.row) as? HomeRowLoadingState.Games)?.let { row ->
                        row.games.getOrNull(position.column)?.let { row.libraryId to it }
                    }
                }
            // Fork (GooseFlix #1636): a focused request gets its own header; requests aren't Jellyfin items
            val focusedRequest =
                remember(homeRows, position, removedRequests) {
                    (homeRows.getOrNull(position.row) as? HomeRowLoadingState.Requests)
                        ?.visible(removedRequests)
                        ?.getOrNull(position.column)
                }
            // The row's current copy of the focused pill, which the minute-by-minute check updates
            val pill = focusedPill?.let { focused -> pills.firstOrNull { it.key == focused.key } ?: focused }
            if (pill != null) {
                QuickPillHeader(pill, pills, showLogo, HeaderUtils.modifier)
            } else if (focusedGame != null) {
                GameHomeHeader(focusedGame.first, focusedGame.second, HeaderUtils.modifier)
            } else if (focusedRequest != null) {
                RequestHomeHeader(focusedRequest, HeaderUtils.modifier)
            } else {
                headerComposable.invoke(focusedItem)
            }

            val density = LocalDensity.current
            val spaceAbovePx =
                remember(density) {
                    with(density) {
                        // The size of the row titles & spacing
                        50.dp.toPx()
                    }
                }
            val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
            CompositionLocalProvider(
                LocalBringIntoViewSpec provides ScrollToTopBringIntoViewSpec(spaceAbovePx),
            ) {
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                    contentPadding =
                        PaddingValues(
                            bottom = Cards.height2x3,
                        ),
                    modifier =
                        Modifier
                            .focusRestorer()
                            .onFocusChanged {
                                // Fork: focus leaving the list entirely is the stuck state
                                navLog.log("list hasFocus=${it.hasFocus} isFocused=${it.isFocused}")
                            },
                ) {
                    if (pills.isNotEmpty()) {
                        item(key = "quick_pills") {
                            QuickPillsRow(
                                pills = pills,
                                onFocusPill = {
                                    focusedPill = it
                                    lastFocusOnPills = true
                                    focusedRowKey = null
                                    focusedItemKey = null
                                    currentOnRowFocusChanged(null)
                                    pillsViewModel?.onFocus(it)
                                },
                                onClickPill = { pillsViewModel?.onClick(it) },
                                focusRequester = pillsFocusRequester,
                                modifier =
                                    Modifier
                                        .padding(bottom = 8.dp)
                                        .onFocusChanged { if (!it.hasFocus) focusedPill = null },
                            )
                        }
                    }
                    itemsIndexed(
                        items = homeRows,
                        key = { index, _ -> effectiveRowKeys[index] },
                    ) { rowIndex, row ->
                        val rowKey = effectiveRowKeys[rowIndex]
                        val rowModifier =
                            Modifier
                                .animateItem(placementSpec = null)
                                .padding(bottom = 8.dp)
                                .onFocusChanged {
                                    if (it.hasFocus) {
                                        lastFocusOnPills = false
                                        focusedRowKey = rowKey
                                        currentOnRowFocusChanged(rowKey)
                                    }
                                    navLog.log("row $rowIndex hasFocus=${it.hasFocus}")
                                }
                        CompositionLocalProvider(
                            LocalBringIntoViewSpec provides defaultBringIntoViewSpec,
                        ) {
                            when (val r = row) {
                                is HomeRowLoadingState.Loading,
                                is HomeRowLoadingState.Pending,
                                -> {
                                    FocusableItemRow(
                                        title = r.title.getString(),
                                        subtitle = stringResource(R.string.loading),
                                        modifier = rowModifier,
                                    )
                                }

                                is HomeRowLoadingState.Error -> {
                                    FocusableItemRow(
                                        title = r.title.getString(),
                                        subtitle = r.localizedMessage,
                                        isError = true,
                                        modifier = rowModifier,
                                    )
                                }

                                is HomeRowLoadingState.Games -> {
                                    if (r.games.isNotEmpty()) {
                                        GamesHomeRow(
                                            row = r,
                                            onFocusPosition = { column -> currentOnFocusPosition(RowColumn(rowIndex, column)) },
                                            modifier =
                                                rowModifier
                                                    .fillMaxWidth()
                                                    .focusGroup()
                                                    .focusRequester(rowFocusRequesters[rowIndex]),
                                        )
                                    } else if (showEmptyRows) {
                                        FocusableItemRow(
                                            title = r.title.getString(),
                                            subtitle = stringResource(R.string.no_results),
                                            modifier = rowModifier,
                                        )
                                    }
                                }

                                is HomeRowLoadingState.Requests -> {
                                    // Fork (GooseFlix #1636): shown only when there are requests
                                    val removedNow by com.github.damontecres.wholphin.services.MyRequests.removed.collectAsState()
                                    if (r.visible(removedNow).isNotEmpty()) {
                                        RequestsHomeRow(
                                            row = r,
                                            onFocusPosition = { column -> currentOnFocusPosition(RowColumn(rowIndex, column)) },
                                            modifier =
                                                rowModifier
                                                    .fillMaxWidth()
                                                    .focusGroup()
                                                    .focusRequester(rowFocusRequesters[rowIndex]),
                                        )
                                    }
                                }

                                is HomeRowLoadingState.Success -> {
                                    if (row.items.isNotEmpty()) {
                                        val viewOptions = row.viewOptions
                                        val pendingBadge =
                                            pendingUpdates[rowKey]?.let { pending ->
                                                stringResource(R.string.home_row_new_items, pending.prependedCount)
                                            }
                                        ItemRow(
                                            title = row.title.getString(),
                                            items = row.items,
                                            itemKey = { it.id },
                                            animateItems = BuildConfig.GOOSEFLIX && !isCachedSnapshot,
                                            titleBadge = pendingBadge,
                                            isRowFocused = focusedRowKey == rowKey,
                                            onLeftAtStart =
                                                if (BuildConfig.GOOSEFLIX) {
                                                    { currentOnCommitPendingRow(rowKey) }
                                                } else {
                                                    null
                                                },
                                            onClickItem =
                                                remember(rowIndex, onClickItem) {
                                                    { index, item ->
                                                        onClickItem.invoke(
                                                            RowColumn(
                                                                rowIndex,
                                                                index,
                                                            ),
                                                            item,
                                                        )
                                                    }
                                                },
                                            onLongClickItem =
                                                remember(rowIndex, onLongClickItem) {
                                                    { index, item ->
                                                        onLongClickItem.invoke(
                                                            RowColumn(rowIndex, index),
                                                            item,
                                                        )
                                                    }
                                                },
                                            modifier =
                                                rowModifier
                                                    .fillMaxWidth()
                                                    .focusGroup()
                                                    .focusRequester(rowFocusRequesters[rowIndex]),
                                            horizontalPadding = viewOptions.spacing.dp,
                                            cardContent = { index, item, cardModifier, onClick, onLongClick ->
                                                val onFocus =
                                                    remember(rowIndex, index, rowKey, item?.id) {
                                                        { isFocused: Boolean ->
                                                            if (isFocused) navLog.log("card row=$rowIndex col=$index focused")
                                                            if (isFocused) {
                                                                focusedRowKey = rowKey
                                                                focusedItemKey = item?.id
                                                                currentOnFocusPosition(
                                                                    RowColumn(
                                                                        rowIndex,
                                                                        index,
                                                                    ),
                                                                )
                                                            }
                                                        }
                                                    }
                                                val onKey =
                                                    remember(item) {
                                                        { event: KeyEvent ->
                                                            if (isPlayKeyUp(event) && item?.type?.playable == true) {
                                                                Timber.v("Clicked play on ${item.id}")
                                                                currentOnClickPlay(
                                                                    currentPosition,
                                                                    item,
                                                                )
                                                                true
                                                            } else {
                                                                false
                                                            }
                                                        }
                                                    }
                                                HomePageCardContent(
                                                    index = index,
                                                    item = item,
                                                    onClick = onClick,
                                                    onLongClick = onLongClick,
                                                    viewOptions = viewOptions,
                                                    modifier =
                                                        cardModifier
                                                            .onFocusChanged { onFocus(it.isFocused) }
                                                            .onKeyEvent { onKey(it) },
                                                )
                                            },
                                            showViewMore = showViewMore && row.showViewMore,
                                            viewMoreCardContent = { mod ->
                                                HomePageViewMoreCard(
                                                    isEpisode = row.items.last()?.type == BaseItemKind.EPISODE,
                                                    onClick = {
                                                        onClickViewMore.invoke(
                                                            RowColumn(
                                                                rowIndex,
                                                                r.items.size,
                                                            ),
                                                            r,
                                                        )
                                                    },
                                                    onLongClick = {},
                                                    viewOptions = viewOptions,
                                                    modifier =
                                                        mod.onFocusChanged {
                                                            if (it.isFocused) {
                                                                currentOnFocusPosition.invoke(
                                                                    RowColumn(
                                                                        rowIndex,
                                                                        r.items.size,
                                                                    ),
                                                                )
                                                            }
                                                        },
                                                )
                                            },
                                        )
                                    } else if (showEmptyRows) {
                                        FocusableItemRow(
                                            title = r.title.getString(),
                                            subtitle = stringResource(R.string.no_results),
                                            modifier = rowModifier,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        when (loadingState) {
            LoadingState.Pending,
            LoadingState.Loading,
            -> {
                Box(
                    modifier =
                        Modifier
                            .padding(if (showClock) 40.dp else 20.dp)
                            .size(40.dp)
                            .align(Alignment.TopEnd),
                ) {
                    CircularProgress(Modifier.fillMaxSize())
                }
            }

            else -> {}
        }
    }
}

@Composable
fun HomePageHeader(
    item: BaseItem?,
    showLogo: Boolean,
    modifier: Modifier = Modifier,
    newEpisode: String? = null,
) {
    val isEpisode = item?.type == BaseItemKind.EPISODE
    val title =
        remember(item?.id) {
            when (item?.type) {
                BaseItemKind.EPISODE,
                BaseItemKind.SEASON,
                -> item.data.seriesName

                else -> item?.title
            }
        }
    val subtitle =
        remember(item?.id) {
            when (item?.type) {
                BaseItemKind.SEASON,
                BaseItemKind.EPISODE,
                -> item.name

                else -> null
            }
        }
    HomePageHeader(
        title = title,
        // Fork: a show standing in for a new episode says which one, see NewEpisodeSeries
        subtitle = subtitle ?: newEpisode,
        overview = item?.data?.overview,
        overviewTwoLines = isEpisode,
        quickDetails = item?.ui?.quickDetails,
        timeRemaining = item?.timeRemainingOrRuntime,
        endsAt = item?.data?.endDate,
        showLogo = showLogo,
        logoImageUrl = rememberLogoUrl(item),
        modifier = modifier,
        // Fork: the header shows one item, so look its MDBList ratings up like the details page
        ratingsItemId = item?.id?.takeIf { BuildConfig.GOOSEFLIX },
    )
}

@Composable
fun HomePageHeader(
    title: String?,
    subtitle: String?,
    overview: String?,
    overviewTwoLines: Boolean,
    quickDetails: QuickDetailsData?,
    timeRemaining: Duration?,
    endsAt: DateTime?,
    showLogo: Boolean,
    logoImageUrl: String?,
    modifier: Modifier = Modifier,
    ratingsItemId: UUID? = null,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier,
    ) {
        TitleOrLogo(
            title = title,
            logoImageUrl = logoImageUrl,
            showLogo = showLogo,
            modifier = Modifier.fillMaxWidth(.75f),
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier =
                Modifier
                    .fillMaxWidth(.6f),
        ) {
            if (subtitle != null) {
                EpisodeName(subtitle)
            }
            QuickDetails(quickDetails, timeRemaining, endsAt = endsAt, itemId = ratingsItemId)
            val overviewModifier =
                Modifier
                    .padding(0.dp)
                    .height(48.dp + if (!overviewTwoLines) 12.dp else 0.dp)
                    .width(400.dp)
            if (overview.isNotNullOrBlank()) {
                Text(
                    text = overview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (overviewTwoLines) 2 else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = overviewModifier,
                )
            } else {
                Spacer(overviewModifier)
            }
        }
    }
}

@Composable
fun HomePageCardContent(
    index: Int,
    item: BaseItem?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    viewOptions: HomeRowViewOptions,
    modifier: Modifier,
) {
    when (item?.type) {
        BaseItemKind.GENRE -> {
            GenreCard(
                genreId = item.id,
                name = item.name,
                imageUrl = item.imageUrlOverride,
                onClick = onClick,
                onLongClick = onLongClick,
                modifier = modifier.height(viewOptions.heightDp.dp),
            )
        }

        BaseItemKind.STUDIO -> {
            StudioCard(
                studioId = item.id,
                name = item.name,
                imageUrl = item.imageUrlOverride,
                onClick = onClick,
                onLongClick = onLongClick,
                modifier = modifier.height(viewOptions.heightDp.dp),
            )
        }

        else -> {
            val imageType =
                remember(item, viewOptions) {
                    if (item?.type == BaseItemKind.EPISODE) {
                        viewOptions.episodeImageType.imageType
                    } else {
                        viewOptions.imageType.imageType
                    }
                }
            val ratio =
                remember(item, viewOptions) {
                    if (item?.type == BaseItemKind.EPISODE) {
                        viewOptions.episodeAspectRatio.ratio
                    } else {
                        viewOptions.aspectRatio.ratio
                    }
                }
            val scale =
                remember(item, viewOptions) {
                    if (item?.type == BaseItemKind.EPISODE) {
                        viewOptions.episodeContentScale.scale
                    } else {
                        viewOptions.contentScale.scale
                    }
                }
            if (viewOptions.showTitles) {
                BannerCardWithTitle(
                    title = item?.title,
                    subtitle = item?.subtitle,
                    item = item,
                    aspectRatio = ratio,
                    imageType = imageType,
                    imageContentScale = scale,
                    cornerText = item?.ui?.episodeUnplayedCornerText,
                    cornerTextAlt = item?.ui?.seasonText,
                    played = item?.data?.userData?.played ?: false,
                    favorite = item?.favorite ?: false,
                    playPercent =
                        item?.data?.userData?.playedPercentage
                            ?: 0.0,
                    onClick = onClick,
                    onLongClick = onLongClick,
                    modifier = modifier,
                    cardHeight = viewOptions.heightDp.dp,
                    useSeriesForPrimary = viewOptions.useSeries,
                )
            } else {
                BannerCard(
                    name = item?.data?.seriesName ?: item?.name,
                    item = item,
                    aspectRatio = ratio,
                    imageType = imageType,
                    imageContentScale = scale,
                    cornerText = item?.ui?.episodeUnplayedCornerText,
                    cornerTextAlt = item?.ui?.seasonText,
                    played = item?.data?.userData?.played ?: false,
                    favorite = item?.favorite ?: false,
                    playPercent =
                        item?.data?.userData?.playedPercentage
                            ?: 0.0,
                    onClick = onClick,
                    onLongClick = onLongClick,
                    modifier = modifier,
                    interactionSource = null,
                    cardHeight = viewOptions.heightDp.dp,
                    useSeriesForPrimary = viewOptions.useSeries,
                )
            }
        }
    }
}

@Composable
fun HomePageViewMoreCard(
    isEpisode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    viewOptions: HomeRowViewOptions,
    modifier: Modifier,
) {
    val aspectRatio =
        remember(isEpisode, viewOptions) {
            if (isEpisode) {
                viewOptions.episodeAspectRatio
            } else {
                viewOptions.aspectRatio
            }
        }
    ViewMoreCard(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        aspectRatio = aspectRatio,
        size = DpSize(height = viewOptions.heightDp.dp, width = Dp.Unspecified),
        showTitle = viewOptions.showTitles,
    )
}

/** How many frames-ish to retry focusing the quick pills before giving up (50 ms apart) */
private const val PILL_FOCUS_ATTEMPTS = 20
private const val LIVE_PILLS_INTERVAL_MS = 60_000L
