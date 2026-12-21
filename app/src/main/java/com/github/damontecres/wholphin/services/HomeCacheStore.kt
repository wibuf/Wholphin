@file:UseSerializers(UUIDSerializer::class)

package com.github.damontecres.wholphin.services

import android.content.Context
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.data.model.HomeRowViewOptions
import com.github.damontecres.wholphin.games.model.GameSummary
import com.github.damontecres.wholphin.ui.util.ConcatStringProvider
import com.github.damontecres.wholphin.ui.util.EmptyStringProvider
import com.github.damontecres.wholphin.ui.util.ResArgStringProvider
import com.github.damontecres.wholphin.ui.util.ResProviderStringProvider
import com.github.damontecres.wholphin.ui.util.ResStringProvider
import com.github.damontecres.wholphin.ui.util.StringProvider
import com.github.damontecres.wholphin.ui.util.StringStringProvider
import com.github.damontecres.wholphin.util.HomeRowLoadingState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.serializer.UUIDSerializer
import timber.log.Timber
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork-only: atomic gzipped JSON disk cache + L1 in-memory cache for Home rows, scoped strictly
 * by `(serverId, userId)` so user switches and backup-server failovers never leak rows across
 * accounts or servers.
 *
 * Stored in `context.cacheDir/home_cache/<serverId>_<userId>.json.gz` (never in Room, avoiding
 * upstream schema/migration conflicts). Corrupt, schema-mismatched, or expired (> 7 day) files
 * are deleted and return `null` so Home always falls back cleanly to live network loading.
 */
@Singleton
class HomeCacheStore internal constructor(
    private val cacheDirProvider: () -> File,
    private val clockMs: () -> Long = System::currentTimeMillis,
    registerActive: Boolean = false,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        cacheDirProvider = { File(context.cacheDir, CACHE_DIR_NAME) },
        registerActive = true,
    )

    private data class CacheKey(
        val serverId: UUID,
        val userId: UUID,
    )

    private val memoryCache = ConcurrentHashMap<CacheKey, HomeCacheSnapshot>()
    private val locks = ConcurrentHashMap<CacheKey, Any>()

    init {
        if (registerActive) {
            activeStore = this
        }
    }

    /**
     * Reads the cached snapshot for `(serverId, userId)` from L1 memory or disk.
     *
     * Returns `null` on miss, corruption, schema mismatch, identity mismatch, or expiry (> 7 days),
     * cleaning up any invalid file on disk so subsequent launches stay clean.
     */
    fun read(
        serverId: UUID,
        userId: UUID,
    ): HomeCacheSnapshot? {
        val key = CacheKey(serverId, userId)
        val now = clockMs()
        memoryCache[key]?.let { cached ->
            if (isValid(cached, serverId, userId, now)) {
                return cached
            }
            memoryCache.remove(key)
        }

        val lock = lockFor(key)
        synchronized(lock) {
            memoryCache[key]?.let { cached ->
                if (isValid(cached, serverId, userId, now)) {
                    return cached
                }
                memoryCache.remove(key)
            }
            val file = fileFor(serverId, userId)
            if (!file.exists()) return null
            val decoded =
                try {
                    FileInputStream(file).use { fis ->
                        GZIPInputStream(fis).bufferedReader(Charsets.UTF_8).use { reader ->
                            json.decodeFromString<HomeCacheSnapshot>(reader.readText())
                        }
                    }
                } catch (ex: Throwable) {
                    Timber.w(ex, "Home cache unreadable for %s/%s; removing", serverId, userId)
                    safeDelete(file)
                    return null
                }
            if (!isValid(decoded, serverId, userId, now)) {
                Timber.i("Home cache invalid/expired for %s/%s (v=%s); removing", serverId, userId, decoded.schemaVersion)
                safeDelete(file)
                return null
            }
            memoryCache[key] = decoded
            return decoded
        }
    }

    /**
     * Atomically writes [snapshot] for `(snapshot.serverId, snapshot.userId)` to disk (gzipped
     * JSON via temp file + atomic replace) and updates the L1 cache. Never throws on I/O errors.
     */
    fun write(snapshot: HomeCacheSnapshot): Boolean {
        val key = CacheKey(snapshot.serverId, snapshot.userId)
        val normalized = snapshot.copy(schemaVersion = SCHEMA_VERSION)
        val lock = lockFor(key)
        return synchronized(lock) {
            try {
                val dir = cacheDirProvider()
                if (!dir.exists()) {
                    dir.mkdirs()
                }
                val target = fileFor(snapshot.serverId, snapshot.userId)
                val tmp = File(dir, "${target.name}.${Thread.currentThread().id}.tmp")
                val payload = json.encodeToString(HomeCacheSnapshot.serializer(), normalized)
                FileOutputStream(tmp).use { fos ->
                    GZIPOutputStream(fos).bufferedWriter(Charsets.UTF_8).use { writer ->
                        writer.write(payload)
                    }
                }
                atomicReplace(tmp, target)
                memoryCache[key] = normalized
                true
            } catch (ex: Throwable) {
                Timber.w(ex, "Failed to write home cache for %s/%s", snapshot.serverId, snapshot.userId)
                false
            }
        }
    }

    /** Deletes both L1 and disk cache for a specific `(serverId, userId)` (e.g. logout/removal). */
    fun clear(
        serverId: UUID,
        userId: UUID,
    ) {
        val key = CacheKey(serverId, userId)
        val lock = lockFor(key)
        synchronized(lock) {
            memoryCache.remove(key)
            safeDelete(fileFor(serverId, userId))
        }
    }

    /** Deletes all cached snapshots belonging to [serverId] (e.g. server removed). */
    fun clearServer(serverId: UUID) {
        val prefix = "${serverId}_"
        memoryCache.keys.removeIf { it.serverId == serverId }
        val dir = cacheDirProvider()
        dir
            .listFiles()
            ?.filter { it.name.startsWith(prefix) }
            ?.forEach(::safeDelete)
    }

    /** Clears only the in-memory L1 cache (useful for testing cold disk reads). */
    fun clearMemory() {
        memoryCache.clear()
    }

    /** Reconstructs [HomePageResolvedSettings] with literal string titles from a cached snapshot. */
    fun toResolvedSettings(snapshot: HomeCacheSnapshot): HomePageResolvedSettings =
        HomePageResolvedSettings(
            userId = snapshot.userId,
            source = snapshot.settingsSource,
            rows =
                snapshot.rows.mapIndexed { index, row ->
                    HomeRowConfigDisplay(
                        id = index,
                        title = StringStringProvider(row.title),
                        config = row.config,
                    )
                },
        )

    /** Reconstructs renderable [HomeRowLoadingState] entries from a cached snapshot. */
    fun toHomeRowLoadingStates(snapshot: HomeCacheSnapshot): List<HomeRowLoadingState> =
        snapshot.rows.map { row ->
            val title = StringStringProvider(row.title)
            when (val payload = row.payload) {
                is CachedHomeRowPayload.Items -> {
                    HomeRowLoadingState.Success(
                        title = title,
                        items = payload.items,
                        viewOptions = row.viewOptions,
                        rowType = row.config,
                        showViewMore = row.showViewMore,
                    )
                }

                is CachedHomeRowPayload.Games -> {
                    HomeRowLoadingState.Games(
                        title = title,
                        libraryId = payload.libraryId,
                        games = payload.games,
                        viewOptions = row.viewOptions,
                        showViewMore = row.showViewMore,
                    )
                }

                is CachedHomeRowPayload.Requests -> {
                    HomeRowLoadingState.Requests(
                        title = title,
                        entries = payload.entries,
                        viewOptions = row.viewOptions,
                    )
                }
            }
        }

    /**
     * Builds a [HomeCacheSnapshot] from currently rendered rows, skipping any `Pending`, `Loading`,
     * or `Error` rows (preserving previously cached entries for those keys if supplied in
     * [fallbackByKey]) so failed refreshes never overwrite healthy cached content.
     */
    fun buildSnapshot(
        serverId: UUID,
        userId: UUID,
        settings: HomePageResolvedSettings,
        rowKeys: List<String>,
        homeRows: List<HomeRowLoadingState>,
        rowFetchedAt: Map<String, Long>,
        titleResolver: (StringProvider) -> String,
        newEpisodeLabels: Map<UUID, NewEpisodeSeries.NewLabel> = emptyMap(),
        fallbackByKey: Map<String, CachedHomeRow> = emptyMap(),
        pendingOverrides: Map<String, HomeRowLoadingState> = emptyMap(),
    ): HomeCacheSnapshot? {
        if (settings.rows.isEmpty() || rowKeys.size != settings.rows.size) return null
        val now = clockMs()
        val cachedRows =
            settings.rows.mapIndexedNotNull { index, display ->
                val key = rowKeys[index]
                val effectiveRow = pendingOverrides[key] ?: homeRows.getOrNull(index)
                val fetchedAt = rowFetchedAt[key] ?: now
                toCachedRow(key, display.config, effectiveRow, fetchedAt, titleResolver)
                    ?: fallbackByKey[key]
            }
        if (cachedRows.isEmpty()) return null
        return HomeCacheSnapshot(
            schemaVersion = SCHEMA_VERSION,
            savedAtEpochMs = now,
            serverId = serverId,
            userId = userId,
            settingsSource = settings.source,
            rows = cachedRows,
            newEpisodeLabels = newEpisodeLabels,
        )
    }

    private fun toCachedRow(
        rowKey: String,
        config: HomeRowConfig,
        row: HomeRowLoadingState?,
        fetchedAtEpochMs: Long,
        titleResolver: (StringProvider) -> String,
    ): CachedHomeRow? =
        when (row) {
            is HomeRowLoadingState.Success -> {
                CachedHomeRow(
                    rowKey = rowKey,
                    config = config,
                    title = titleResolver(row.title),
                    fetchedAtEpochMs = fetchedAtEpochMs,
                    viewOptions = row.viewOptions,
                    showViewMore = row.showViewMore,
                    payload = CachedHomeRowPayload.Items(row.items.filterNotNull()),
                )
            }

            is HomeRowLoadingState.Games -> {
                CachedHomeRow(
                    rowKey = rowKey,
                    config = config,
                    title = titleResolver(row.title),
                    fetchedAtEpochMs = fetchedAtEpochMs,
                    viewOptions = row.viewOptions,
                    showViewMore = row.showViewMore,
                    payload = CachedHomeRowPayload.Games(row.libraryId, row.games),
                )
            }

            is HomeRowLoadingState.Requests -> {
                CachedHomeRow(
                    rowKey = rowKey,
                    config = config,
                    title = titleResolver(row.title),
                    fetchedAtEpochMs = fetchedAtEpochMs,
                    viewOptions = row.viewOptions,
                    showViewMore = false,
                    payload = CachedHomeRowPayload.Requests(row.entries),
                )
            }

            else -> null
        }

    private fun isValid(
        snapshot: HomeCacheSnapshot,
        serverId: UUID,
        userId: UUID,
        nowMs: Long,
    ): Boolean {
        if (snapshot.schemaVersion != SCHEMA_VERSION) return false
        if (snapshot.serverId != serverId || snapshot.userId != userId) return false
        if (snapshot.rows.isEmpty()) return false
        val ageMs = nowMs - snapshot.savedAtEpochMs
        if (ageMs > MAX_STALE_MS) return false
        if (ageMs < -CLOCK_SKEW_TOLERANCE_MS) return false
        return true
    }

    private fun lockFor(key: CacheKey): Any = locks.computeIfAbsent(key) { Any() }

    private fun fileFor(
        serverId: UUID,
        userId: UUID,
    ): File = File(cacheDirProvider(), "${serverId}_${userId}.json.gz")

    private fun atomicReplace(
        tmp: File,
        target: File,
    ) {
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            try {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: Exception) {
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    safeDelete(tmp)
                    throw IllegalStateException("Could not move ${tmp.name} into place as ${target.name}")
                }
            }
        }
    }

    private fun safeDelete(file: File) {
        try {
            if (file.exists()) file.delete()
        } catch (_: Throwable) {
            // Best-effort cleanup
        }
    }

    companion object {
        const val SCHEMA_VERSION = 1
        const val CACHE_DIR_NAME = "home_cache"
        const val MAX_STALE_MS = 7L * 24L * 60L * 60L * 1000L
        const val CLOCK_SKEW_TOLERANCE_MS = 5L * 60L * 1000L

        internal val json =
            Json {
                ignoreUnknownKeys = true
                isLenient = true
                encodeDefaults = true
            }

        @Volatile
        private var activeStore: HomeCacheStore? = null

        private val forceRevalidatePending = AtomicBoolean(false)

        /** Signals the next Home load to bypass row TTLs (e.g. Hold Back for Home / reloadHome). */
        fun requestForceRevalidate() {
            forceRevalidatePending.set(true)
        }

        /** Consumes and returns whether a forced revalidation was requested. */
        fun consumeForceRevalidate(): Boolean = forceRevalidatePending.getAndSet(false)

        /** Best-effort invalidation hook for user logout/removal without changing upstream DI signatures. */
        fun invalidate(
            serverId: UUID,
            userId: UUID,
        ) {
            activeStore?.clear(serverId, userId)
        }

        /** Best-effort invalidation hook for server removal without changing upstream DI signatures. */
        fun invalidateServer(serverId: UUID) {
            activeStore?.clearServer(serverId)
        }

        /**
         * Resolves a [StringProvider] to a plain string off-Compose so cached titles never persist
         * fragile Android `R.string.*` integer IDs across app updates.
         */
        fun resolveTitle(
            context: Context?,
            provider: StringProvider,
        ): String =
            when (provider) {
                is StringStringProvider -> provider.str
                is EmptyStringProvider -> ""
                is ResStringProvider -> {
                    context?.let { runCatching { it.getString(provider.stringResId) }.getOrNull() }
                        .orEmpty()
                }
                is ResArgStringProvider -> {
                    context?.let {
                        runCatching { it.getString(provider.stringResId, *provider.args) }.getOrNull()
                    }.orEmpty()
                }
                is ResProviderStringProvider -> {
                    val arg = resolveTitle(context, provider.argProvider)
                    context?.let { runCatching { it.getString(provider.stringResId, arg) }.getOrNull() }
                        ?: arg
                }
                is ConcatStringProvider -> {
                    provider.providers.joinToString(provider.separator) { resolveTitle(context, it) }
                }
            }
    }
}

@Serializable
data class HomeCacheSnapshot(
    val schemaVersion: Int = HomeCacheStore.SCHEMA_VERSION,
    val savedAtEpochMs: Long,
    val serverId: UUID,
    val userId: UUID,
    val settingsSource: HomePageSettingsSource,
    val rows: List<CachedHomeRow>,
    val newEpisodeLabels: Map<UUID, NewEpisodeSeries.NewLabel> = emptyMap(),
)

@Serializable
data class CachedHomeRow(
    val rowKey: String,
    val config: HomeRowConfig,
    val title: String,
    val fetchedAtEpochMs: Long,
    val viewOptions: HomeRowViewOptions,
    val showViewMore: Boolean = true,
    val payload: CachedHomeRowPayload,
)

@Serializable
sealed interface CachedHomeRowPayload {
    @Serializable
    @SerialName("items")
    data class Items(
        val items: List<BaseItem>,
    ) : CachedHomeRowPayload

    @Serializable
    @SerialName("games")
    data class Games(
        val libraryId: String,
        val games: List<GameSummary>,
    ) : CachedHomeRowPayload

    @Serializable
    @SerialName("requests")
    data class Requests(
        val entries: List<MyRequests.Entry>,
    ) : CachedHomeRowPayload
}
