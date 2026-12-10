package com.github.damontecres.wholphin.ui.franchises

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.api.seerr.model.RequestPostRequest
import com.github.damontecres.wholphin.data.model.DiscoverItem
import com.github.damontecres.wholphin.data.model.SeerrAvailability
import com.github.damontecres.wholphin.data.model.SeerrItemType
import com.github.damontecres.wholphin.services.FranchiseNode
import com.github.damontecres.wholphin.services.FranchisePackSummary
import com.github.damontecres.wholphin.services.FranchiseRouteState
import com.github.damontecres.wholphin.services.FranchisesService
import com.github.damontecres.wholphin.services.ImageUrlService
import com.github.damontecres.wholphin.services.MyRequests
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.SeerrService
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.showApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import timber.log.Timber
import java.time.LocalDate
import javax.inject.Inject

/**
 * Fork-only (GooseFlix #1779): State and actions for the native Franchises watch-guide screen.
 */
@HiltViewModel
class FranchisesViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val franchisesService: FranchisesService,
        private val seerrService: SeerrService,
        private val navigationManager: NavigationManager,
        private val imageUrlService: ImageUrlService,
        private val api: ApiClient,
    ) : ViewModel() {
        private val _state = MutableStateFlow(FranchisesUiState())
        val state: StateFlow<FranchisesUiState> = _state

        private val rememberedRoutes = mutableMapOf<String, String>()
        private var routeLoadJob: Job? = null

        init {
            loadInitial()
        }

        fun loadInitial(forceRefresh: Boolean = false) {
            viewModelScope.launchIO {
                _state.update { it.copy(loading = it.routeState == null, error = null) }
                val list = franchisesService.listPacks(forceRefresh = forceRefresh)
                if (list == null || list.packs.isEmpty()) {
                    _state.update {
                        it.copy(
                            loading = false,
                            error = "Franchises are not available right now.",
                        )
                    }
                    return@launchIO
                }
                val visible = list.visiblePacks()
                val chosenIds = (list.chosen ?: visible.map { it.id }).toSet()
                val currentPackId =
                    _state.value.selectedPackId?.takeIf { id -> visible.any { it.id == id } }
                        ?: visible.firstOrNull()?.id
                val pack = visible.firstOrNull { it.id == currentPackId } ?: list.packs.first()
                val routeId = rememberedRoutes[pack.id] ?: pack.resolvedDefaultRoute

                _state.update {
                    it.copy(
                        allPacks = list.packs.sortedByDescending { p -> p.popularity },
                        visiblePacks = visible,
                        chosenIds = chosenIds,
                        selectedPackId = pack.id,
                        selectedRouteId = routeId,
                    )
                }
                loadRoute(pack.id, routeId, forceRefresh = forceRefresh)
            }
        }

        fun selectPack(packId: String) {
            if (_state.value.selectedPackId == packId && _state.value.routeState != null) return
            val pack =
                _state.value.visiblePacks.firstOrNull { it.id == packId }
                    ?: _state.value.allPacks.firstOrNull { it.id == packId }
                    ?: return
            val routeId = rememberedRoutes[packId] ?: pack.resolvedDefaultRoute
            _state.update { it.copy(selectedPackId = packId, selectedRouteId = routeId) }
            loadRoute(packId, routeId, forceRefresh = false)
        }

        fun selectRoute(routeId: String) {
            val packId = _state.value.selectedPackId ?: return
            if (_state.value.selectedRouteId == routeId && _state.value.routeState?.route?.id == routeId) return
            rememberedRoutes[packId] = routeId
            _state.update { it.copy(selectedRouteId = routeId) }
            loadRoute(packId, routeId, forceRefresh = false)
        }

        /** Forces a fresh route fetch when returning to Franchises (e.g. after watching or requesting). */
        fun refreshCurrent() {
            val s = _state.value
            val packId = s.selectedPackId ?: return
            if (s.loading || s.routeState == null) return
            loadRoute(packId, s.selectedRouteId, forceRefresh = true)
        }

        private fun loadRoute(
            packId: String,
            routeId: String?,
            forceRefresh: Boolean,
        ) {
            routeLoadJob?.cancel()
            routeLoadJob =
                viewModelScope.launchIO {
                    _state.update { it.copy(routeLoading = true, error = null) }
                    val routeState = franchisesService.getRouteState(packId, routeId, forceRefresh = forceRefresh)
                    if (routeState == null) {
                        _state.update {
                            it.copy(
                                loading = false,
                                routeLoading = false,
                                error = "Could not load franchise guide.",
                            )
                        }
                    } else {
                        rememberedRoutes[packId] = routeState.route.id
                        _state.update {
                            it.copy(
                                loading = false,
                                routeLoading = false,
                                selectedPackId = packId,
                                selectedRouteId = routeState.route.id,
                                routeState = routeState,
                                error = null,
                            )
                        }
                    }
                }
        }

        /** Plays/resumes an owned movie directly, or resumes Next Up for an owned TV show. */
        fun playOrResume(node: FranchiseNode) {
            val uuid = node.itemUuid ?: return
            viewModelScope.launchIO {
                try {
                    if (node.isTv) {
                        val nextUp by api.showApi.getNextUp(seriesId = uuid)
                        val episode =
                            nextUp.items.firstOrNull()
                                ?: api.showApi
                                    .getEpisodes(
                                        seriesId = uuid,
                                        season = node.seasons?.firstOrNull(),
                                        limit = 1,
                                    ).content.items
                                    .firstOrNull()
                        if (episode != null) {
                            val resumeMs = (episode.userData?.playbackPositionTicks ?: 0L) / 10_000L
                            withContext(WholphinDispatchers.Main) {
                                navigationManager.navigateTo(Destination.Playback(episode.id, resumeMs))
                            }
                        } else {
                            withContext(WholphinDispatchers.Main) {
                                navigationManager.navigateTo(Destination.MediaItem(uuid, BaseItemKind.SERIES))
                            }
                        }
                    } else {
                        val dto by api.libraryApi.getItem(uuid)
                        val resumeMs = (dto.userData?.playbackPositionTicks ?: 0L) / 10_000L
                        withContext(WholphinDispatchers.Main) {
                            navigationManager.navigateTo(Destination.Playback(uuid, resumeMs))
                        }
                    }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.w(ex, "Franchises: direct playback lookup failed for %s, opening details", node.title)
                    withContext(WholphinDispatchers.Main) {
                        openDetails(node)
                    }
                }
            }
        }

        /** Opens the native Jellyfin details screen for owned items, or Discover details for missing ones. */
        fun openDetails(node: FranchiseNode) {
            val uuid = node.itemUuid
            if (node.isOwned && uuid != null) {
                navigationManager.navigateTo(
                    Destination.MediaItem(
                        itemId = uuid,
                        type = if (node.isTv) BaseItemKind.SERIES else BaseItemKind.MOVIE,
                    ),
                )
            } else {
                val releaseDate = node.year?.let { runCatching { LocalDate.of(it, 1, 1) }.getOrNull() }
                val discoverItem =
                    DiscoverItem(
                        id = node.tmdb,
                        type = if (node.isTv) SeerrItemType.TV else SeerrItemType.MOVIE,
                        title = node.title,
                        subtitle = node.group,
                        overview = null,
                        availability = SeerrAvailability.UNKNOWN,
                        releaseDate = releaseDate,
                        posterUrl = node.posterUrl,
                        backDropUrl = node.backdropUrl,
                        logoUrl = null,
                        jellyfinItemId = null,
                    )
                navigationManager.navigateTo(Destination.DiscoveredItem(discoverItem))
            }
        }

        /** Requests a missing title through Scuffed's Media Adder endpoint. */
        fun requestMissing(node: FranchiseNode) {
            val packId = _state.value.selectedPackId ?: return
            val routeId = _state.value.selectedRouteId
            viewModelScope.launchIO {
                _state.update { it.copy(busyNodeKey = node.key) }
                try {
                    val req =
                        RequestPostRequest(
                            is4k = false,
                            mediaId = node.tmdb,
                            mediaType =
                                if (node.isTv) {
                                    RequestPostRequest.MediaType.TV
                                } else {
                                    RequestPostRequest.MediaType.MOVIE
                                },
                            seasons = if (node.isTv) node.seasons else null,
                            tags = emptyList(),
                        )
                    seerrService.api.requestApi.requestPost(req)
                    if (BuildConfig.GOOSEFLIX) MyRequests.invalidate()
                    franchisesService.invalidateRoutes()
                    showToast(context, "Requested ${node.title}")
                    loadRoute(packId, routeId, forceRefresh = true)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.e(ex, "Franchises: request failed for %s (tmdb=%s)", node.title, node.tmdb)
                    showToast(context, "Could not request ${node.title}")
                } finally {
                    _state.update { it.copy(busyNodeKey = null) }
                }
            }
        }

        /** Toggles the user's "watched elsewhere" mark on a missing title. */
        fun toggleWatchedElsewhere(node: FranchiseNode) {
            val packId = _state.value.selectedPackId ?: return
            val routeId = _state.value.selectedRouteId
            val targetWatched = !node.markedWatched
            viewModelScope.launchIO {
                _state.update { it.copy(busyNodeKey = node.key) }
                val ok = franchisesService.setWatchedElsewhere(packId, node.key, targetWatched)
                if (ok) {
                    loadRoute(packId, routeId, forceRefresh = true)
                } else {
                    showToast(context, "Could not update watched status")
                }
                _state.update { it.copy(busyNodeKey = null) }
            }
        }

        fun saveChoices(packIds: List<String>) {
            if (packIds.isEmpty()) return
            viewModelScope.launchIO {
                _state.update { it.copy(savingChoices = true) }
                val saved = franchisesService.saveChoices(packIds)
                if (saved != null) {
                    val byId = _state.value.allPacks.associateBy { it.id }
                    val newVisible = saved.mapNotNull { byId[it] }
                    val keepSelected = _state.value.selectedPackId?.takeIf { id -> newVisible.any { it.id == id } }
                    val nextPack = newVisible.firstOrNull { it.id == keepSelected } ?: newVisible.firstOrNull()
                    _state.update {
                        it.copy(
                            visiblePacks = newVisible,
                            chosenIds = saved.toSet(),
                            savingChoices = false,
                        )
                    }
                    if (nextPack != null && nextPack.id != _state.value.selectedPackId) {
                        selectPack(nextPack.id)
                    }
                } else {
                    showToast(context, "Could not save franchise selection")
                    _state.update { it.copy(savingChoices = false) }
                }
            }
        }

        fun posterUrlFor(node: FranchiseNode): String? {
            val uuid = node.itemUuid
            return if (node.isOwned && uuid != null) {
                imageUrlService.getItemImageUrl(
                    itemId = uuid,
                    imageType = ImageType.PRIMARY,
                    maxWidth = 420,
                ) ?: node.posterUrl
            } else {
                node.posterUrl
            }
        }

        fun backdropUrlFor(node: FranchiseNode): String? {
            val uuid = node.itemUuid
            return if (node.isOwned && node.hasBackdrop && uuid != null) {
                imageUrlService.getItemImageUrl(
                    itemId = uuid,
                    imageType = ImageType.BACKDROP,
                    maxWidth = 1920,
                ) ?: node.backdropUrl
            } else {
                node.backdropUrl
            }
        }

        fun logoUrlFor(node: FranchiseNode): String? {
            val uuid = node.itemUuid
            return if (node.isOwned && node.hasLogo && uuid != null) {
                imageUrlService.getItemImageUrl(
                    itemId = uuid,
                    imageType = ImageType.LOGO,
                    maxWidth = 800,
                )
            } else {
                null
            }
        }
    }

data class FranchisesUiState(
    val loading: Boolean = true,
    val routeLoading: Boolean = false,
    val error: String? = null,
    val allPacks: List<FranchisePackSummary> = emptyList(),
    val visiblePacks: List<FranchisePackSummary> = emptyList(),
    val chosenIds: Set<String> = emptySet(),
    val selectedPackId: String? = null,
    val selectedRouteId: String? = null,
    val routeState: FranchiseRouteState? = null,
    val busyNodeKey: String? = null,
    val savingChoices: Boolean = false,
)
