package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.api.seerr.model.MovieDetails
import com.github.damontecres.wholphin.api.seerr.model.TvDetails
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.services.hilt.StandardOkHttpClient
import com.github.damontecres.wholphin.util.WholphinDispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork-only (GooseFlix #1773): reviews for a title's details page, from Scuffed's
 * `GET /api/gooseflix/reviews`. Scuffed asks Trakt first, falls back to TMDB, and adds AniList
 * for anime, and keeps the API keys; the app only sends what it knows about the title. No
 * reviews, an error or no such endpoint all give null, and the page shows no reviews row.
 */
@Singleton
class ReviewsService
    @Inject
    constructor(
        @param:StandardOkHttpClient private val okHttpClient: OkHttpClient,
        private val serverRepository: ServerRepository,
        private val api: ApiClient,
    ) {
        private val cache = ConcurrentHashMap<String, Pair<Long, Reviews?>>()

        /** A library movie, show or episode */
        suspend fun forItem(item: BaseItemDto): Reviews? {
            if (!BuildConfig.GOOSEFLIX) return null
            val series =
                if (item.type == BaseItemKind.EPISODE) {
                    item.seriesId?.let { id -> safely { api.libraryApi.getItem(id).content } } ?: return null
                } else {
                    null
                }
            val library =
                safely {
                    api.libraryApi
                        .getAncestors(itemId = item.id, userId = serverRepository.currentUser?.id)
                        .content
                        .firstOrNull { it.type == BaseItemKind.COLLECTION_FOLDER }
                        ?.name
                }
            return fetch(query(item, series, library) ?: return null)
        }

        /** A Discover (Seerr) movie */
        suspend fun forDiscover(movie: MovieDetails): Reviews? =
            fetch(
                ReviewQuery(
                    type = "movie",
                    tmdb = movie.id?.toString(),
                    imdb = movie.imdbId,
                    anime = looksLikeAnime(movie.originalLanguage, movie.genres?.mapNotNull { it.id }),
                    title = movie.title,
                    year = movie.releaseDate?.take(4)?.toIntOrNull(),
                ),
            )

        /** A Discover (Seerr) show */
        suspend fun forDiscover(tv: TvDetails): Reviews? =
            fetch(
                ReviewQuery(
                    type = "show",
                    tmdb = tv.id?.toString(),
                    anime = looksLikeAnime(tv.originalLanguage, tv.genres?.mapNotNull { it.id }),
                    title = tv.name,
                    year = tv.firstAirDate?.take(4)?.toIntOrNull(),
                ),
            )

        private suspend fun fetch(query: ReviewQuery): Reviews? {
            val key = query.toString()
            cache[key]?.takeIf { System.currentTimeMillis() - it.first < CACHE_MS }?.let { return it.second }
            val token = serverRepository.currentUser?.accessToken ?: return null
            val url = query.url(BuildConfig.SEERR_PROXY_URL) ?: return null
            val result =
                withContext(WholphinDispatchers.IO) {
                    try {
                        okHttpClient
                            .newCall(Request.Builder().url(url).header("X-Api-Key", token).build())
                            .execute()
                            .use { response ->
                                if (response.isSuccessful) json.decodeFromString<Reviews>(response.body.string()) else null
                            }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.w(ex, "Reviews: couldn't fetch for %s", query.title)
                        null
                    }
                }?.takeIf { it.items.isNotEmpty() }
            cache[key] = System.currentTimeMillis() to result
            return result
        }

        private suspend fun <T> safely(block: suspend () -> T): T? =
            try {
                block()
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "Reviews: lookup failed")
                null
            }

        companion object {
            private const val CACHE_MS = 60 * 60_000L
            private const val ANIMATION_GENRE = 16
            private val json = Json { ignoreUnknownKeys = true }

            /** What to ask Scuffed about a library item; [series] is the show of an episode */
            fun query(
                item: BaseItemDto,
                series: BaseItemDto?,
                libraryName: String?,
            ): ReviewQuery? {
                val type =
                    when (item.type) {
                        BaseItemKind.MOVIE -> "movie"
                        BaseItemKind.SERIES, BaseItemKind.EPISODE -> "show"
                        else -> return null
                    }
                val title = series ?: item
                val ids = title.providerIds.orEmpty().mapKeys { it.key.lowercase() }
                return ReviewQuery(
                    type = type,
                    tmdb = ids["tmdb"],
                    imdb = ids["imdb"],
                    tvdb = ids["tvdb"],
                    mal = ids["myanimelist"] ?: ids["mal"],
                    anilist = ids["anilist"],
                    season = if (item.type == BaseItemKind.EPISODE) item.parentIndexNumber else null,
                    episode = if (item.type == BaseItemKind.EPISODE) item.indexNumber else null,
                    anime = libraryName?.contains("anime", ignoreCase = true) == true,
                    title = title.name,
                    year = title.productionYear,
                )
            }

            /** A Discover title counts as anime when it's Japanese and animated */
            fun looksLikeAnime(
                originalLanguage: String?,
                genreIds: List<Int>?,
            ): Boolean = originalLanguage == "ja" && genreIds.orEmpty().contains(ANIMATION_GENRE)
        }
    }

/** What the app sends `GET /api/gooseflix/reviews` (see GooseFlix #1773) */
data class ReviewQuery(
    val type: String,
    val tmdb: String? = null,
    val imdb: String? = null,
    val tvdb: String? = null,
    val mal: String? = null,
    val anilist: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val anime: Boolean = false,
    val title: String? = null,
    val year: Int? = null,
) {
    /** Scuffed's address is the Seerr proxy's without `/seerr` */
    fun url(seerrProxyUrl: String): HttpUrl? {
        if (!seerrProxyUrl.endsWith("/seerr")) return null
        if (tmdb == null && imdb == null && tvdb == null && mal == null && anilist == null && title == null) return null
        val builder = ("${seerrProxyUrl.removeSuffix("/seerr")}/reviews").toHttpUrlOrNull()?.newBuilder() ?: return null
        builder.addQueryParameter("type", type)
        tmdb?.let { builder.addQueryParameter("tmdb", it) }
        imdb?.let { builder.addQueryParameter("imdb", it) }
        tvdb?.let { builder.addQueryParameter("tvdb", it) }
        mal?.let { builder.addQueryParameter("mal", it) }
        anilist?.let { builder.addQueryParameter("anilist", it) }
        season?.let { builder.addQueryParameter("season", it.toString()) }
        episode?.let { builder.addQueryParameter("episode", it.toString()) }
        if (anime) builder.addQueryParameter("anime", "1")
        title?.let { builder.addQueryParameter("title", it) }
        year?.let { builder.addQueryParameter("year", it.toString()) }
        return builder.build()
    }
}

@Serializable
data class Reviews(
    val total: Int = 0,
    val items: List<Review> = emptyList(),
)

@Serializable
data class Review(
    val source: String,
    val author: String? = null,
    /** Out of 10 */
    val rating: Double? = null,
    val date: String? = null,
    val summary: String? = null,
    val text: String? = null,
    val spoiler: Boolean = false,
    val likes: Int? = null,
    /** episode, season, show or movie */
    val scope: String? = null,
    val url: String? = null,
) {
    val sourceName: String
        get() =
            when (source.lowercase()) {
                "trakt" -> "Trakt"
                "tmdb" -> "TMDB"
                "anilist" -> "AniList"
                else -> source
            }
}
