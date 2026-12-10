package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.services.hilt.StandardOkHttpClient
import com.github.damontecres.wholphin.util.WholphinDispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import timber.log.Timber
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork-only (GooseFlix #1779): Franchise watch guides from Scuffed's `/api/gooseflix/franchises`.
 *
 * Keeps the list of available franchise packs and per-route watch progress cached in memory,
 * and backs off for [BACKOFF_MS] if Scuffed answers 401/403/404 (not deployed yet, or an account
 * blocked from requests like `playreview`), so the Franchises nav-drawer entry degrades cleanly.
 */
@Singleton
class FranchisesService
    @Inject
    constructor(
        @param:StandardOkHttpClient private val okHttpClient: OkHttpClient,
        private val serverRepository: ServerRepository,
    ) {
        private data class Cached<T>(
            val userId: UUID,
            val atMs: Long,
            val value: T,
        )

        @Volatile
        private var listCache: Cached<FranchisesListResponse>? = null

        private val routeCache = ConcurrentHashMap<String, Cached<FranchiseRouteState>>()

        @Volatile
        private var unavailableUntil: Pair<UUID, Long>? = null

        /** True when Scuffed serves at least one franchise pack for the signed-in user. */
        suspend fun isAvailable(): Boolean {
            if (!BuildConfig.GOOSEFLIX) return false
            val response = listPacks(forceRefresh = false) ?: return false
            return response.packs.isNotEmpty()
        }

        /** Lists all franchise packs and the user's chosen subset. */
        suspend fun listPacks(forceRefresh: Boolean = false): FranchisesListResponse? {
            if (!BuildConfig.GOOSEFLIX) return null
            val user = serverRepository.currentUser ?: return null
            val token = user.accessToken?.takeIf { it.isNotBlank() } ?: return null
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                unavailableUntil
                    ?.takeIf { it.first == user.id && now < it.second }
                    ?.let { return null }
                listCache
                    ?.takeIf { it.userId == user.id && now - it.atMs < LIST_CACHE_MS }
                    ?.let { return it.value }
            }
            val url = FranchisesApi.listUrl(BuildConfig.SEERR_PROXY_URL) ?: return null
            val result =
                withContext(WholphinDispatchers.IO) {
                    try {
                        okHttpClient
                            .newCall(Request.Builder().url(url).header("X-Api-Key", token).build())
                            .execute()
                            .use { response ->
                                when {
                                    response.isSuccessful -> {
                                        unavailableUntil = null
                                        json.decodeFromString<FranchisesListResponse>(response.body.string())
                                    }

                                    response.code in BACKOFF_CODES -> {
                                        unavailableUntil = user.id to (System.currentTimeMillis() + BACKOFF_MS)
                                        Timber.i("Franchises unavailable (HTTP %s); backing off", response.code)
                                        null
                                    }

                                    else -> {
                                        Timber.w("Franchises list failed: HTTP %s", response.code)
                                        null
                                    }
                                }
                            }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.w(ex, "Franchises list request failed")
                        null
                    }
                }
            if (result != null) {
                listCache = Cached(user.id, System.currentTimeMillis(), result)
            }
            return result
        }

        /** Fetches the user's watch progress, chapters, character debuts and finale for one route. */
        suspend fun getRouteState(
            packId: String,
            routeId: String? = null,
            forceRefresh: Boolean = false,
        ): FranchiseRouteState? {
            if (!BuildConfig.GOOSEFLIX) return null
            val user = serverRepository.currentUser ?: return null
            val token = user.accessToken?.takeIf { it.isNotBlank() } ?: return null
            val key = "${user.id}:$packId:${routeId.orEmpty()}"
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                routeCache[key]
                    ?.takeIf { it.userId == user.id && now - it.atMs < ROUTE_CACHE_MS }
                    ?.let { return it.value }
            }
            val url = FranchisesApi.routeUrl(BuildConfig.SEERR_PROXY_URL, packId, routeId) ?: return null
            val result =
                withContext(WholphinDispatchers.IO) {
                    try {
                        okHttpClient
                            .newCall(Request.Builder().url(url).header("X-Api-Key", token).build())
                            .execute()
                            .use { response ->
                                if (response.isSuccessful) {
                                    json.decodeFromString<FranchiseRouteState>(response.body.string())
                                } else {
                                    Timber.w("Franchise route %s/%s failed: HTTP %s", packId, routeId, response.code)
                                    null
                                }
                            }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.w(ex, "Franchise route %s/%s request failed", packId, routeId)
                        null
                    }
                }
            if (result != null) {
                routeCache[key] = Cached(user.id, System.currentTimeMillis(), result)
            }
            return result
        }

        /** Saves which franchises the signed-in user wants visible in their switcher bar. */
        suspend fun saveChoices(packIds: List<String>): List<String>? {
            if (!BuildConfig.GOOSEFLIX || packIds.isEmpty()) return null
            val user = serverRepository.currentUser ?: return null
            val token = user.accessToken?.takeIf { it.isNotBlank() } ?: return null
            val url = FranchisesApi.choicesUrl(BuildConfig.SEERR_PROXY_URL) ?: return null
            val body = json.encodeToString(FranchiseChoicesRequest(packIds)).toRequestBody(JSON_MEDIA_TYPE)
            val ok =
                withContext(WholphinDispatchers.IO) {
                    try {
                        okHttpClient
                            .newCall(
                                Request
                                    .Builder()
                                    .url(url)
                                    .header("X-Api-Key", token)
                                    .put(body)
                                    .build(),
                            ).execute()
                            .use { response -> response.isSuccessful }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.w(ex, "Franchises: saving choices failed")
                        false
                    }
                }
            if (ok) {
                listCache = listCache?.takeIf { it.userId == user.id }?.let {
                    it.copy(value = it.value.copy(chosen = packIds))
                }
                return packIds
            }
            return null
        }

        /** Marks or unmarks a missing title as watched outside Jellyfin. */
        suspend fun setWatchedElsewhere(
            packId: String,
            nodeKey: String,
            watched: Boolean,
        ): Boolean {
            if (!BuildConfig.GOOSEFLIX) return false
            val user = serverRepository.currentUser ?: return false
            val token = user.accessToken?.takeIf { it.isNotBlank() } ?: return false
            val url = FranchisesApi.watchedUrl(BuildConfig.SEERR_PROXY_URL, packId, nodeKey) ?: return false
            val ok =
                withContext(WholphinDispatchers.IO) {
                    try {
                        val reqBuilder = Request.Builder().url(url).header("X-Api-Key", token)
                        val request =
                            if (watched) {
                                reqBuilder.put("".toRequestBody(null)).build()
                            } else {
                                reqBuilder.delete().build()
                            }
                        okHttpClient.newCall(request).execute().use { response -> response.isSuccessful }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.w(ex, "Franchises: setWatchedElsewhere(%s, %s, %s) failed", packId, nodeKey, watched)
                        false
                    }
                }
            if (ok) {
                invalidateRoutes()
                listCache = null
            }
            return ok
        }

        /** Clears cached franchise responses (e.g. after requesting a title or switching user). */
        fun invalidate() {
            listCache = null
            routeCache.clear()
            unavailableUntil = null
        }

        fun invalidateRoutes() {
            routeCache.clear()
        }

        companion object {
            private const val LIST_CACHE_MS = 2 * 60_000L
            private const val ROUTE_CACHE_MS = 60_000L
            private const val BACKOFF_MS = 30 * 60_000L
            private val BACKOFF_CODES = setOf(401, 403, 404)
            private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
            val json = Json { ignoreUnknownKeys = true }
        }
    }

/** Pure URL builders for `/api/gooseflix/franchises`, derived from `SEERR_PROXY_URL`. */
object FranchisesApi {
    private fun rootUrl(seerrProxyUrl: String): HttpUrl? {
        if (!seerrProxyUrl.endsWith("/seerr")) return null
        return "${seerrProxyUrl.removeSuffix("/seerr")}/franchises".toHttpUrlOrNull()
    }

    fun listUrl(seerrProxyUrl: String): HttpUrl? = rootUrl(seerrProxyUrl)

    fun routeUrl(
        seerrProxyUrl: String,
        packId: String,
        routeId: String? = null,
    ): HttpUrl? {
        val base = rootUrl(seerrProxyUrl) ?: return null
        return base
            .newBuilder()
            .addPathSegment(packId)
            .apply { if (!routeId.isNullOrBlank()) addQueryParameter("route", routeId) }
            .build()
    }

    fun choicesUrl(seerrProxyUrl: String): HttpUrl? =
        rootUrl(seerrProxyUrl)
            ?.newBuilder()
            ?.addPathSegment("choices")
            ?.build()

    fun watchedUrl(
        seerrProxyUrl: String,
        packId: String,
        nodeKey: String,
    ): HttpUrl? =
        rootUrl(seerrProxyUrl)
            ?.newBuilder()
            ?.addPathSegment(packId)
            ?.addPathSegment("watched")
            ?.addPathSegment(nodeKey)
            ?.build()
}

@Serializable
data class FranchiseChoicesRequest(
    val packs: List<String>,
)

@Serializable
data class FranchiseTheme(
    val accent: String = "#e62429",
    val emblem: String = "mask",
)

@Serializable
data class FranchiseRouteSummary(
    val id: String,
    val name: String,
    val description: String? = null,
    val nodeCount: Int = 0,
)

@Serializable
data class FranchisePackSummary(
    val id: String,
    val name: String,
    val shortName: String? = null,
    val category: String = "other",
    val popularity: Int = 0,
    val theme: FranchiseTheme = FranchiseTheme(),
    val routes: List<FranchiseRouteSummary> = emptyList(),
    val defaultRoute: String? = null,
    val totalNodes: Int = 0,
    val ownedCount: Int = 0,
    val watchedCount: Int = 0,
    val hasFinale: Boolean = false,
) {
    val displayShortName: String
        get() = shortName?.takeIf { it.isNotBlank() } ?: name

    val resolvedDefaultRoute: String?
        get() = defaultRoute?.takeIf { it.isNotBlank() } ?: routes.firstOrNull()?.id
}

@Serializable
data class FranchisesListResponse(
    val chosen: List<String>? = null,
    val packs: List<FranchisePackSummary> = emptyList(),
) {
    /**
     * Packs shown in the top switcher bar: the user's explicit picks if saved, else any pack
     * with owned items (or all packs if none are owned yet), ordered by popularity.
     */
    fun visiblePacks(): List<FranchisePackSummary> {
        if (packs.isEmpty()) return emptyList()
        val chosenIds = chosen?.filter { it.isNotBlank() }.orEmpty()
        if (chosenIds.isNotEmpty()) {
            val byId = packs.associateBy { it.id }
            val matched = chosenIds.mapNotNull { byId[it] }
            if (matched.isNotEmpty()) return matched
        }
        val sorted = packs.sortedByDescending { it.popularity }
        val owned = sorted.filter { it.ownedCount > 0 }
        return owned.ifEmpty { sorted }
    }
}

@Serializable
data class FranchisePackInfo(
    val id: String,
    val name: String,
    val shortName: String? = null,
    val theme: FranchiseTheme = FranchiseTheme(),
    val routes: List<FranchiseRouteSummary> = emptyList(),
)

@Serializable
data class FranchiseRouteInfo(
    val id: String,
    val name: String,
    val description: String? = null,
)

@Serializable
data class FranchiseProgress(
    val watched: Int = 0,
    val owned: Int = 0,
    val total: Int = 0,
) {
    val percent: Int
        get() = if (total > 0) ((watched.toDouble() / total) * 100.0).toInt().coerceIn(0, 100) else 0
}

@Serializable
data class FranchiseCharacters(
    val met: Int = 0,
    val total: Int = 0,
)

@Serializable
data class FranchiseFinale(
    val title: String,
    val type: String = "movie",
    val tmdb: Int? = null,
    val releaseDate: String,
    val streaming: Boolean = false,
    val backdropUrl: String? = null,
    val introduces: List<FranchiseDebut> = emptyList(),
)

@Serializable
data class FranchiseDebut(
    val name: String,
    val actor: String = "",
    val nodeKey: String,
    val nodeTitle: String = "",
    val nodeYear: Int? = null,
    val met: Boolean = false,
    val locked: Boolean = false,
    val photoUrl: String? = null,
) {
    val initials: String
        get() =
            name
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .take(2)
                .joinToString("") { it.first().uppercase() }
                .ifEmpty { "?" }
}

@Serializable
data class FranchiseEpisodeProgress(
    val watched: Int = 0,
    val owned: Int = 0,
) {
    val fraction: Float
        get() = if (owned > 0) (watched.toFloat() / owned.toFloat()).coerceIn(0f, 1f) else 0f
}

@Serializable
data class FranchiseRequestStatus(
    val state: String = "unknown",
    val label: String = "",
    val progress: Double? = null,
) {
    val isActiveRequest: Boolean
        get() = state in setOf("searching", "queued", "downloading", "processing", "redownloading", "unreleased", "in_theaters")

    val displayBadge: String
        get() {
            val base = label.ifBlank { state.replace('_', ' ').replaceFirstChar { it.uppercase() } }
            val pct = progress?.toInt()?.takeIf { it in 1..99 && state == "downloading" }
            return if (pct != null) "$base $pct%" else base
        }
}

@Serializable
data class FranchiseNode(
    val key: String,
    val tmdb: Int,
    val imdb: String? = null,
    val tvdb: Int? = null,
    val type: String = "movie",
    val title: String,
    val year: Int? = null,
    val group: String? = null,
    val seasons: List<Int>? = null,
    val status: String = "missing",
    val markedWatched: Boolean = false,
    val itemId: String? = null,
    val hasLogo: Boolean = false,
    val hasBackdrop: Boolean = false,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val episodes: FranchiseEpisodeProgress? = null,
    val requestStatus: FranchiseRequestStatus? = null,
) {
    val isTv: Boolean get() = type.equals("tv", ignoreCase = true)
    val isOwned: Boolean get() = !itemId.isNullOrBlank() && status != "missing"
    val isWatched: Boolean get() = status == "watched"
    val isInProgress: Boolean get() = status == "inProgress"
    val isMissing: Boolean get() = status == "missing"

    val itemUuid: UUID?
        get() = parseJellyfinUuid(itemId)

    val seasonLabel: String?
        get() =
            seasons
                ?.takeIf { it.isNotEmpty() }
                ?.let { list ->
                    if (list.size == 1) "Season ${list.first()}" else "Seasons ${list.joinToString(", ")}"
                }

    val metaLine: String
        get() =
            listOfNotNull(
                year?.toString(),
                group?.takeIf { it.isNotBlank() },
                seasonLabel,
            ).joinToString("  ·  ")

    val statusLabel: String
        get() =
            when {
                isWatched && markedWatched -> "Watched elsewhere"
                isWatched -> "Watched"
                isInProgress && episodes != null -> "${episodes.watched} of ${episodes.owned} episodes watched"
                isInProgress -> "In progress"
                isOwned && episodes != null -> "${episodes.owned} episodes ready"
                isOwned -> "Ready to watch"
                requestStatus != null && requestStatus.isActiveRequest -> requestStatus.displayBadge
                else -> "Not in your library yet"
            }
}

@Serializable
data class FranchiseChapter(
    val index: Int = 0,
    val title: String,
    val years: String = "",
    val backdropUrl: String? = null,
    val watchedCount: Int = 0,
    val ownedCount: Int = 0,
    val totalCount: Int = 0,
    val debuts: List<FranchiseDebut> = emptyList(),
    val nodes: List<FranchiseNode> = emptyList(),
)

@Serializable
data class FranchiseRouteState(
    val pack: FranchisePackInfo,
    val route: FranchiseRouteInfo,
    val nextUpKey: String? = null,
    val progress: FranchiseProgress = FranchiseProgress(),
    val characters: FranchiseCharacters = FranchiseCharacters(),
    val finale: FranchiseFinale? = null,
    val chapters: List<FranchiseChapter> = emptyList(),
) {
    val allNodes: List<FranchiseNode>
        get() = chapters.flatMap { it.nodes }

    val nextUpNode: FranchiseNode?
        get() = nextUpKey?.let { key -> allNodes.firstOrNull { it.key == key } }

    /** Feature Next Up; if caught up, the most recent owned title; else the first node on the route. */
    val featuredNode: FranchiseNode?
        get() = nextUpNode ?: allNodes.lastOrNull { it.isOwned } ?: allNodes.firstOrNull()
}

/** Parses standard UUIDs as well as Jellyfin's dashless 32-char hex IDs. */
fun parseJellyfinUuid(raw: String?): UUID? {
    val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return try {
        if (s.length == 32 && !s.contains('-')) {
            val dashed = "${s.substring(0, 8)}-${s.substring(8, 12)}-${s.substring(12, 16)}-${s.substring(16, 20)}-${s.substring(20)}"
            UUID.fromString(dashed)
        } else {
            UUID.fromString(s)
        }
    } catch (_: IllegalArgumentException) {
        null
    }
}

data class CountdownParts(
    val days: Long,
    val hours: Long,
    val minutes: Long,
    val seconds: Long,
    val released: Boolean,
)

/** Counts down to local midnight on [releaseDate] (ISO `YYYY-MM-DD`). */
fun computeCountdown(
    releaseDate: String,
    nowEpochMs: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): CountdownParts? {
    val date =
        try {
            LocalDate.parse(releaseDate.trim())
        } catch (_: Exception) {
            return null
        }
    val targetMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
    val diff = (targetMs - nowEpochMs).coerceAtLeast(0L)
    if (diff == 0L) {
        return CountdownParts(0, 0, 0, 0, released = true)
    }
    val days = diff / 86_400_000L
    val hours = (diff / 3_600_000L) % 24L
    val minutes = (diff / 60_000L) % 60L
    val seconds = (diff / 1_000L) % 60L
    return CountdownParts(days, hours, minutes, seconds, released = false)
}

/** Parses `#RRGGBB` to ARGB int, defaulting to Marvel red (`0xFFE62429`). */
fun parseAccentArgb(
    hex: String?,
    fallback: Int = 0xFFE62429.toInt(),
): Int {
    val clean = hex?.trim()?.removePrefix("#") ?: return fallback
    if (clean.length != 6) return fallback
    val rgb = clean.toIntOrNull(16) ?: return fallback
    return (0xFF shl 24) or rgb
}

/** True when light foreground text (`#FFFFFF`) has better contrast over [argb] than dark ink. */
fun needsLightForeground(argb: Int): Boolean {
    val r = ((argb shr 16) and 0xFF) / 255.0
    val g = ((argb shr 8) and 0xFF) / 255.0
    val b = (argb and 0xFF) / 255.0
    val luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b
    return luminance < 0.6
}

/**
 * Horizontal wave offset in `[-1f, 1f]` for stop [globalIndex] along the winding Doomsday road,
 * matching `Math.sin(i * 0.78)` in `PathMap.svelte`.
 */
fun roadWaveOffset(globalIndex: Int): Float = kotlin.math.sin(globalIndex * 0.78).toFloat()

/** Poster tilt in degrees for stop [globalIndex] along the road (`±2.5°`). */
fun roadPosterTilt(globalIndex: Int): Float = if (globalIndex % 2 != 0) 2.5f else -2.5f

/** True when the title caption sits to the left of the poster (because the poster swung right). */
fun roadLabelOnLeft(globalIndex: Int): Boolean = roadWaveOffset(globalIndex) > 0f
