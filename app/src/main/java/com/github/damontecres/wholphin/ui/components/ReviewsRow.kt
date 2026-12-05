package com.github.damontecres.wholphin.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Card
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.services.Review
import com.github.damontecres.wholphin.services.Reviews
import com.github.damontecres.wholphin.services.ReviewsService
import com.github.damontecres.wholphin.ui.data.ItemDetailsDialog
import com.github.damontecres.wholphin.ui.data.ItemDetailsDialogInfo
import com.github.damontecres.wholphin.ui.launchIO
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject

/**
 * Fork-only (GooseFlix #1773): what people thought, at the bottom of a details page. Trakt
 * comments, TMDB reviews when Trakt has none, and AniList reviews for anime, all through Scuffed
 * ([ReviewsService]). A spoiler stays hidden until selected; selecting a review opens it in full.
 * Shows nothing when there are no reviews.
 */
@Composable
fun ReviewsRow(
    key: String,
    load: suspend ReviewsService.() -> Reviews?,
    modifier: Modifier = Modifier,
) {
    val viewModel: ReviewsViewModel = hiltViewModel(key = "reviews_$key")
    LaunchedEffect(key) { viewModel.load(key, load) }
    val reviews by viewModel.reviews.collectAsState()
    val items = reviews?.items.orEmpty()
    if (items.isEmpty()) return
    val revealed = remember(key) { mutableStateMapOf<Int, Boolean>() }
    var open by remember(key) { mutableStateOf<Review?>(null) }
    val total = maxOf(reviews?.total ?: 0, items.size)

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(
            text = if (total > items.size) "Reviews ($total)" else "Reviews",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 16.dp),
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        ) {
            itemsIndexed(items) { index, review ->
                val hidden = review.spoiler && revealed[index] != true
                ReviewCard(
                    review = review,
                    hidden = hidden,
                    onClick = { if (hidden) revealed[index] = true else open = review },
                )
            }
        }
    }
    open?.let { review ->
        ItemDetailsDialog(
            info =
                ItemDetailsDialogInfo(
                    title = header(review),
                    overview = review.text ?: review.summary,
                    genres = emptyList(),
                    files = emptyList(),
                ),
            showFilePath = false,
            onDismissRequest = { open = null },
        )
    }
}

@Composable
private fun ReviewCard(
    review: Review,
    hidden: Boolean,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.width(380.dp).height(176.dp),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxSize().padding(14.dp),
        ) {
            Text(
                text = header(review),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (hidden) "⚠ Spoilers. Select to show" else (review.summary ?: review.text).orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            footer(review)?.let {
                Spacer(Modifier.height(2.dp))
                Text(text = it, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}

/** "★ 9/10 · Trakt · sandwalker" */
private fun header(review: Review): String =
    listOfNotNull(
        review.rating?.let { "★ ${formatRating(it)}/10" },
        review.sourceName,
        review.author?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

/** "Episode · 20 Nov 2026 · ♥ 412" */
private fun footer(review: Review): String? =
    listOfNotNull(
        when (review.scope) {
            "episode" -> "Episode"
            "season" -> "Season"
            else -> null
        },
        review.date?.let(::formatDate),
        review.likes?.takeIf { it > 0 }?.let { "♥ $it" },
    ).joinToString(" · ").ifBlank { null }

internal fun formatRating(rating: Double): String = if (rating % 1.0 == 0.0) rating.toInt().toString() else "%.1f".format(rating)

private fun formatDate(date: String): String? =
    try {
        OffsetDateTime.parse(date).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    } catch (ex: Exception) {
        null
    }

@HiltViewModel
class ReviewsViewModel
    @Inject
    constructor(
        private val reviewsService: ReviewsService,
    ) : ViewModel() {
        private val _reviews = MutableStateFlow<Reviews?>(null)
        val reviews: StateFlow<Reviews?> = _reviews
        private var key: String? = null

        fun load(
            key: String,
            block: suspend ReviewsService.() -> Reviews?,
        ) {
            if (this.key == key) return
            this.key = key
            viewModelScope.launchIO { _reviews.value = reviewsService.block() }
        }
    }
