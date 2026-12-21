package com.github.damontecres.wholphin.ui.cards

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.services.HomeRowMerge
import com.github.damontecres.wholphin.ui.rememberInt
import com.github.damontecres.wholphin.ui.tryRequestFocus
import kotlinx.coroutines.launch

@Composable
fun <T> ItemRow(
    title: String,
    items: List<T?>,
    onClickItem: (Int, T) -> Unit,
    onLongClickItem: (Int, T) -> Unit,
    cardContent: @Composable (
        index: Int,
        item: T?,
        modifier: Modifier,
        onClick: () -> Unit,
        onLongClick: () -> Unit,
    ) -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 16.dp,
    showViewMore: Boolean = false,
    viewMoreCardContent: @Composable (Modifier) -> Unit = {},
    itemKey: ((T) -> Any)? = null,
    animateItems: Boolean = false,
    titleBadge: String? = null,
    isRowFocused: Boolean = false,
    onLeftAtStart: (() -> Unit)? = null,
) {
    val state = rememberLazyListState()
    val firstFocus = remember { FocusRequester() }
    val focusRequester = remember { FocusRequester() }
    var position by rememberInt()
    val scope = rememberCoroutineScope()

    val currentOnClickItem by rememberUpdatedState(onClickItem)
    val currentOnLongClickItem by rememberUpdatedState(onLongClickItem)
    val currentIsRowFocused by rememberUpdatedState(isRowFocused)
    val currentTitleBadge by rememberUpdatedState(titleBadge)
    val currentOnLeftAtStart by rememberUpdatedState(onLeftAtStart)

    val itemKeys =
        remember(items, itemKey) {
            if (itemKey == null) {
                null
            } else {
                HomeRowMerge.uniqueItemKeys(items, itemKey)
            }
        }
    var focusedKey by remember { mutableStateOf<Any?>(null) }
    var previousKeys by remember { mutableStateOf<List<Any>?>(null) }

    // Fork: preserve scroll anchor & saved focus position when items prepend or change
    LaunchedEffect(itemKeys) {
        val currentKeys = itemKeys ?: return@LaunchedEffect
        val oldKeys = previousKeys
        previousKeys = currentKeys
        if (oldKeys == null || oldKeys == currentKeys || currentKeys.isEmpty()) return@LaunchedEffect

        val prepended = HomeRowMerge.countPrependedKeys(oldKeys, currentKeys)
        if (!currentIsRowFocused) {
            val adj =
                HomeRowMerge.resolveUnfocusedPrependScroll(
                    firstVisibleIndex = state.firstVisibleItemIndex,
                    firstVisibleOffset = state.firstVisibleItemScrollOffset,
                    savedPosition = position,
                    prependedCount = prepended,
                    newSize = currentKeys.size,
                )
            if (adj.shouldScroll) {
                state.scrollToItem(adj.firstVisibleIndex, adj.firstVisibleOffset)
            }
            position =
                if (prepended > 0 && adj.savedPosition == 0) {
                    focusedKey = currentKeys.firstOrNull()
                    0
                } else {
                    val resolved =
                        HomeRowMerge.resolveFocusedItemIndex(
                            focusedItemKey = focusedKey,
                            newItemKeys = currentKeys,
                            previousColumn = adj.savedPosition,
                        )
                    resolved.coerceAtLeast(0)
                }
        } else {
            val resolved =
                HomeRowMerge.resolveFocusedItemIndex(
                    focusedItemKey = focusedKey,
                    newItemKeys = currentKeys,
                    previousColumn = position,
                )
            if (resolved >= 0) {
                position = resolved
            }
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier =
            modifier.focusProperties {
                onEnter = {
                    focusRequester.tryRequestFocus()
                }
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ItemRowTitle(title)
            if (!titleBadge.isNullOrBlank()) {
                Text(
                    text = titleBadge,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f))
                            .padding(horizontal = 10.dp, vertical = 2.dp),
                )
            }
        }

        LazyRow(
            state = state,
            horizontalArrangement = Arrangement.spacedBy(horizontalPadding),
            contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 8.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .focusGroup()
                    .focusRestorer(firstFocus)
                    .focusRequester(focusRequester),
        ) {
            itemsIndexed(
                items = items,
                key = itemKeys?.let { keys -> { index, _ -> keys[index] } },
            ) { index, item ->
                val baseModifier =
                    if (animateItems) {
                        Modifier.animateItem(
                            placementSpec = spring<IntOffset>(stiffness = Spring.StiffnessMediumLow),
                        )
                    } else {
                        Modifier
                    }

                val keyForIndex = itemKeys?.getOrNull(index)
                val focusTrackedModifier =
                    remember(index, position, keyForIndex, onLeftAtStart != null) {
                        var m: Modifier =
                            if (index == position) {
                                Modifier.focusRequester(firstFocus)
                            } else {
                                Modifier
                            }
                        m =
                            m.onFocusChanged { focusState ->
                                if (focusState.hasFocus) {
                                    position = index
                                    if (keyForIndex != null) {
                                        focusedKey = keyForIndex
                                    }
                                }
                            }
                        if (index == 0 && onLeftAtStart != null) {
                            m =
                                m.onPreviewKeyEvent { event ->
                                    val isLeftDown =
                                        event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft
                                    if (HomeRowMerge.shouldCommitPendingOnKey(
                                            isLeftKeyDown = isLeftDown,
                                            currentColumn = index,
                                            hasPending = !currentTitleBadge.isNullOrBlank(),
                                        )
                                    ) {
                                        currentOnLeftAtStart?.invoke()
                                        scope.launch {
                                            state.scrollToItem(0, 0)
                                            position = 0
                                            focusedKey = null
                                            firstFocus.tryRequestFocus()
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                }
                        }
                        m
                    }

                val cardModifier = baseModifier.then(focusTrackedModifier)

                val onClick =
                    remember(index, item) {
                        {
                            position = index
                            if (item != null) currentOnClickItem(index, item)
                        }
                    }

                val onLongClick =
                    remember(index, item) {
                        {
                            position = index
                            if (item != null) currentOnLongClickItem(index, item)
                        }
                    }

                cardContent.invoke(
                    index,
                    item,
                    cardModifier,
                    onClick,
                    onLongClick,
                )
            }
            if (showViewMore) {
                item(key = "view_more") {
                    val cardModifier =
                        remember(items.size, position) {
                            if (position == items.size) {
                                Modifier.focusRequester(firstFocus)
                            } else {
                                Modifier
                            }
                        }
                    viewMoreCardContent.invoke(cardModifier)
                }
            }
        }
    }
}

@Composable
@NonRestartableComposable
fun ItemRowTitle(
    title: String,
    modifier: Modifier = Modifier,
) = Text(
    text = title,
    style = MaterialTheme.typography.titleLarge,
    color = MaterialTheme.colorScheme.onBackground,
    modifier = modifier.padding(start = 8.dp),
)
