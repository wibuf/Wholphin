package com.github.damontecres.wholphin.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.launchIO
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemLookupApi
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MovieInfo
import org.jellyfin.sdk.model.api.MovieInfoRemoteSearchQuery
import org.jellyfin.sdk.model.api.RemoteSearchResult
import org.jellyfin.sdk.model.api.SeriesInfo
import org.jellyfin.sdk.model.api.SeriesInfoRemoteSearchQuery
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

/**
 * Fork-only (GooseFlix): Identify for a movie or show that Jellyfin matched to the wrong title,
 * like the web dashboard's. Search by name and year, or paste a TMDB or IMDb id for an exact
 * match, then pick the right one; Jellyfin re-matches the item and refreshes its metadata (and
 * images, unless turned off). Admins only: Jellyfin refuses it for anyone else.
 */
@Composable
fun IdentifyDialog(
    item: BaseItem,
    onDismissRequest: () -> Unit,
    onIdentified: () -> Unit,
) {
    val viewModel: IdentifyViewModel = hiltViewModel(key = "identify_${item.id}")
    LaunchedEffect(item.id) { viewModel.start(item) }
    val state by viewModel.state.collectAsState()
    LaunchedEffect(state.applied) {
        if (state.applied) {
            onIdentified()
            onDismissRequest()
        }
    }
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier =
                Modifier
                    .width(760.dp)
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                    .padding(24.dp),
        ) {
            Text(
                text = "Identify: ${item.name.orEmpty()}",
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            state.folder?.let {
                Text(
                    text = "Folder: $it",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "Search by title and year, or paste a TMDB or IMDb id for an exact match.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Field("Title", state.name, viewModel::setName, Modifier.weight(2f))
                Field("Year", state.year, viewModel::setYear, Modifier.weight(1f), KeyboardType.Number)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Field("TMDB id", state.tmdb, viewModel::setTmdb, Modifier.weight(1f), KeyboardType.Number)
                Field("IMDb id (tt…)", state.imdb, viewModel::setImdb, Modifier.weight(1f))
                Button(onClick = viewModel::search, enabled = !state.busy) { Text("Search") }
            }
            ListItem(
                selected = false,
                onClick = viewModel::toggleReplaceImages,
                headlineContent = { Text("Replace all images") },
                trailingContent = { Text(if (state.replaceImages) "On" else "Off") },
            )
            when {
                state.busy -> Text(if (state.results.isEmpty()) "Searching…" else "Applying…")
                state.error != null -> Text(state.error!!, color = MaterialTheme.colorScheme.error)
                state.searched && state.results.isEmpty() -> Text("No matches. Try fewer words, no year, or an id.")
            }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().height(320.dp),
            ) {
                items(state.results) { result ->
                    ListItem(
                        selected = false,
                        enabled = !state.busy,
                        onClick = { viewModel.apply(result) },
                        leadingContent = {
                            AsyncImage(
                                model = result.imageUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(width = 48.dp, height = 72.dp),
                            )
                        },
                        headlineContent = {
                            Text(
                                text = listOfNotNull(result.name, result.productionYear?.let { "($it)" }).joinToString(" "),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        supportingContent = {
                            Text(
                                text =
                                    listOfNotNull(result.searchProviderName, result.overview?.takeIf { it.isNotBlank() })
                                        .joinToString(" · "),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        EditTextBox(
            value = value,
            onValueChange = onValueChange,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

data class IdentifyState(
    val itemId: UUID? = null,
    /** The item's folder on the server, named by Sonarr or Radarr */
    val folder: String? = null,
    val type: BaseItemKind? = null,
    val name: String = "",
    val year: String = "",
    val tmdb: String = "",
    val imdb: String = "",
    val replaceImages: Boolean = true,
    val busy: Boolean = false,
    val searched: Boolean = false,
    val results: List<RemoteSearchResult> = emptyList(),
    val error: String? = null,
    val applied: Boolean = false,
)

@HiltViewModel
class IdentifyViewModel
    @Inject
    constructor(
        private val api: ApiClient,
    ) : ViewModel() {
        private val _state = MutableStateFlow(IdentifyState())
        val state: StateFlow<IdentifyState> = _state

        /**
         * Fills the search from the item's folder, which Sonarr or Radarr named ("Matlock (2024)"),
         * not from the current match, whose year and ids are usually what's wrong; the id fields
         * start empty. Then searches straight away.
         */
        fun start(item: BaseItem) {
            if (_state.value.itemId == item.id) return
            _state.value = IdentifyState(itemId = item.id, type = item.type, name = item.name.orEmpty(), busy = true)
            viewModelScope.launchIO {
                val path =
                    try {
                        api.libraryApi.getItem(itemId = item.id).content.path
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.w(ex, "Identify: couldn't read the item's path")
                        null
                    }
                val folder = folderOf(path, item.type)
                val (title, year) = folder?.let { parseFolder(it.substringAfterLast('/').substringAfterLast('\\')) } ?: (null to null)
                _state.update {
                    it.copy(
                        folder = folder,
                        name = title ?: item.name.orEmpty(),
                        year = year?.toString().orEmpty(),
                        busy = false,
                    )
                }
                search()
            }
        }

        fun setName(value: String) = _state.update { it.copy(name = value) }

        fun setYear(value: String) = _state.update { it.copy(year = value.filter(Char::isDigit).take(4)) }

        fun setTmdb(value: String) = _state.update { it.copy(tmdb = value.filter(Char::isDigit)) }

        fun setImdb(value: String) = _state.update { it.copy(imdb = value.trim()) }

        fun toggleReplaceImages() = _state.update { it.copy(replaceImages = !it.replaceImages) }

        fun search() {
            val s = _state.value
            val itemId = s.itemId ?: return
            _state.update { it.copy(busy = true, error = null, results = emptyList()) }
            viewModelScope.launchIO {
                try {
                    val results =
                        when (s.type) {
                            BaseItemKind.SERIES -> {
                                api.itemLookupApi
                                    .getSeriesRemoteSearchResults(
                                        SeriesInfoRemoteSearchQuery(
                                            searchInfo =
                                                SeriesInfo(
                                                    name = s.name.ifBlank { null },
                                                    year = s.year.toIntOrNull(),
                                                    providerIds = providerIds(s),
                                                    isAutomated = false,
                                                ),
                                            itemId = itemId,
                                            includeDisabledProviders = true,
                                        ),
                                    ).content
                            }

                            else -> {
                                api.itemLookupApi
                                    .getMovieRemoteSearchResults(
                                        MovieInfoRemoteSearchQuery(
                                            searchInfo =
                                                MovieInfo(
                                                    name = s.name.ifBlank { null },
                                                    year = s.year.toIntOrNull(),
                                                    providerIds = providerIds(s),
                                                    isAutomated = false,
                                                ),
                                            itemId = itemId,
                                            includeDisabledProviders = true,
                                        ),
                                    ).content
                            }
                        }
                    _state.update { it.copy(busy = false, searched = true, results = results) }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.w(ex, "Identify: search failed")
                    _state.update { it.copy(busy = false, searched = true, error = "Search failed: ${ex.message ?: ex.javaClass.simpleName}") }
                }
            }
        }

        fun apply(result: RemoteSearchResult) {
            val itemId = _state.value.itemId ?: return
            _state.update { it.copy(busy = true, error = null) }
            viewModelScope.launchIO {
                try {
                    api.itemLookupApi.applySearchCriteria(
                        itemId = itemId,
                        replaceAllImages = _state.value.replaceImages,
                        data = result,
                    )
                    Timber.i("Identify: %s re-matched to %s (%s)", itemId, result.name, result.productionYear)
                    _state.update { it.copy(busy = false, applied = true) }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.w(ex, "Identify: apply failed")
                    _state.update { it.copy(busy = false, error = "Couldn't apply it: ${ex.message ?: ex.javaClass.simpleName}") }
                }
            }
        }

        companion object {
            private val YEAR = Regex("""\s*\((\d{4})\)\s*$""")
            private val TAGS = Regex("""\s*[\[{][^\]}]*[\]}]""")

            /** A movie's path is its file, so its folder is the parent; a show's path is its folder */
            fun folderOf(
                path: String?,
                type: BaseItemKind?,
            ): String? {
                if (path.isNullOrBlank()) return null
                if (type == BaseItemKind.SERIES) return path.trimEnd('/', '\\')
                val cut = maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\'))
                return if (cut > 0) path.substring(0, cut) else path
            }

            /** "Matlock (2024) {tmdb-1234}" to ("Matlock", 2024); tags are dropped */
            fun parseFolder(name: String): Pair<String?, Int?> {
                val plain = name.replace(TAGS, "").trim()
                val year = YEAR.find(plain)?.groupValues?.get(1)?.toIntOrNull()
                val title = plain.replace(YEAR, "").trim().ifBlank { null }
                return title to year
            }

            /** The ids typed in, as Jellyfin's provider names */
            fun providerIds(state: IdentifyState): Map<String, String?> =
                buildMap {
                    state.tmdb.takeIf { it.isNotBlank() }?.let { put("Tmdb", it) }
                    state.imdb.takeIf { it.startsWith("tt") }?.let { put("Imdb", it) }
                }
        }
    }
