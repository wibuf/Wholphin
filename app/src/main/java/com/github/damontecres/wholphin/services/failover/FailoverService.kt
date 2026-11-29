package com.github.damontecres.wholphin.services.failover

import android.content.Context
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.data.JellyfinServerDao
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jellyfin.sdk.api.client.ApiClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.jellyfin.sdk.model.api.QuickConnectDto
import org.jellyfin.sdk.api.client.extensions.authenticationApi
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork-only (GooseFlix): fails over to the backup Jellyfin server (jellybean, GooseFlix #1733)
 * when the main one can't be reached, and comes back when it's healthy again. The timing is
 * [FailoverRules]; this does the checks and the switching.
 *
 * The backup is its own server with its own accounts, so failing over is a switch to a second
 * saved sign-in, the way the app switches users. That sign-in comes from Scuffed
 * (`GET /api/gooseflix/backup-login`, the user's main-server token in `X-Api-Key`) or, for
 * testing, from signing in to the backup in the app's own server screens.
 */
@Singleton
class FailoverService
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val serverRepository: ServerRepository,
        private val serverDao: JellyfinServerDao,
        private val navigationManager: NavigationManager,
        private val apiClient: ApiClient,
        private val jellyfin: Jellyfin,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + WholphinDispatchers.IO)
        private val prefs = context.getSharedPreferences("gooseflix_failover", Context.MODE_PRIVATE)
        private val rules = FailoverRules()
        private val switching = Mutex()
        private val json = Json { ignoreUnknownKeys = true }

        // Its own client: the checks mustn't count as main-server requests themselves
        private val checkClient =
            OkHttpClient
                .Builder()
                .callTimeout(5, TimeUnit.SECONDS)
                .build()

        @Volatile private var started = false

        @Volatile private var checking = false

        @Volatile private var resumedSinceBack = false

        fun start() {
            if (!BuildConfig.GOOSEFLIX || started) return
            started = true
            listener = ::onMainRequest
            _state.update { it.copy(onBackup = onBackupNow()) }
            scope.launch { loop() }
        }

        /**
         * Settings → Test backup server: switches now, without the main server being down. Coming
         * back follows the normal rule (five healthy minutes, then when nothing is playing).
         */
        suspend fun testFailover() {
            val login = backupLogin()
            when {
                login == null -> showToast(context, "No backup sign-in yet: sign in to ${BuildConfig.BACKUP_SERVER_URL} first")
                !healthy(login.url) -> showToast(context, "The backup server isn't answering")
                else -> switchToBackup(login, test = true)
            }
        }

        /** The activity came back to the foreground: a good moment to switch back */
        fun onAppResumed() {
            if (!_state.value.mainBack) return
            resumedSinceBack = true
            scope.launch { maybeSwitchBack() }
        }

        private fun onMainRequest(
            host: String,
            ok: Boolean,
        ) {
            if (_state.value.onBackup || host != mainHost()) return
            if (rules.onMainRequest(ok, System.currentTimeMillis()) && !checking) {
                checking = true
                scope.launch {
                    try {
                        checkAndFailOver()
                    } finally {
                        checking = false
                    }
                }
            }
        }

        private suspend fun loop() {
            while (true) {
                delay(FailoverRules.CHECK_EVERY_MS)
                try {
                    // The session may have been restored onto the backup after start-up
                    val onBackup = onBackupNow()
                    if (onBackup != _state.value.onBackup) _state.update { FailoverState(onBackup = onBackup) }
                    if (onBackup) {
                        if (rules.onMainCheck(healthy(mainUrl())) && !_state.value.mainBack) {
                            Timber.i("Failover: the main server has been healthy for five minutes")
                            _state.update { it.copy(mainBack = true) }
                        }
                        maybeSwitchBack()
                    } else if (System.currentTimeMillis() - prefs.getLong(KEY_LOGIN_AT, 0) > LOGIN_REFRESH_MS) {
                        refreshBackupLogin()
                    }
                } catch (ex: Exception) {
                    Timber.w(ex, "Failover check")
                }
            }
        }

        private suspend fun checkAndFailOver() {
            repeat(FailoverRules.PROBE_TRIES) { attempt ->
                if (healthy(mainUrl())) {
                    rules.reset()
                    return
                }
                if (attempt < FailoverRules.PROBE_TRIES - 1) delay(FailoverRules.PROBE_GAP_MS)
            }
            val login = backupLogin()
            if (login == null) {
                Timber.w("Failover: the main server is down, but there's no backup sign-in")
                return
            }
            if (!healthy(login.url)) {
                Timber.w("Failover: the main server is down, and so is the backup")
                return
            }
            switchToBackup(login, test = false)
        }

        private suspend fun switchToBackup(
            login: BackupLogin,
            test: Boolean,
        ) =
            switching.withLock {
                val current = serverRepository.current.value ?: return@withLock
                if (current.server.id == login.serverId) return@withLock
                val resume = NowPlayingSnapshot.resumable(navigationManager.backStack.lastOrNull())
                Timber.i("Failover: switching to the backup server (resume=%s)", resume?.item?.name)
                prefs
                    .edit()
                    .putString(KEY_MAIN_SERVER, current.server.id.toString())
                    .putString(KEY_MAIN_USER, current.user.id.toString())
                    .putString(KEY_MAIN_URL, current.server.url)
                    .putString(KEY_BACKUP_SERVER, login.serverId.toString())
                    .apply()
                val server = JellyfinServer(id = login.serverId, name = "GooseFlix backup", url = login.url, version = null)
                val user =
                    (serverDao.getUser(login.serverId, login.userId) ?: JellyfinUser(
                        id = login.userId,
                        name = current.user.name,
                        serverId = login.serverId,
                        accessToken = login.accessToken,
                        appPreferences = current.user.appPreferences,
                    )).copy(accessToken = login.accessToken)
                try {
                    serverRepository.changeUser(server, user)
                } catch (ex: Exception) {
                    Timber.e(ex, "Failover: couldn't sign in to the backup")
                    return@withLock
                }
                rules.reset()
                resumedSinceBack = false
                _state.update { FailoverState(onBackup = true) }
                val target = resume?.let { BackupItemFinder.find(apiClient, it.item) }
                withContext(WholphinDispatchers.Main) {
                    navigationManager.reloadHome()
                    if (target != null) {
                        navigationManager.navigateTo(Destination.Playback(target, resume.positionMs))
                    }
                }
                showToast(
                    context,
                    when {
                        test -> "Testing: switched to the backup server"
                        resume == null -> "Main server unreachable: switched to the backup server"
                        target != null -> "Main server unreachable: resuming on the backup server"
                        else -> "Main server unreachable. \"${resume.item.name}\" isn't on the backup server"
                    },
                )
            }

        private suspend fun maybeSwitchBack() {
            if (!_state.value.mainBack || NowPlayingSnapshot.playing(navigationManager.backStack.lastOrNull())) return
            val onHome = navigationManager.backStack.lastOrNull() is Destination.Home
            if (!onHome && !resumedSinceBack) return
            switching.withLock {
                val serverId = prefs.getString(KEY_MAIN_SERVER, null)?.toUUIDOrNull()
                val userId = prefs.getString(KEY_MAIN_USER, null)?.toUUIDOrNull()
                val server = serverId?.let { serverDao.getServer(it)?.server }
                val user = if (serverId != null && userId != null) serverDao.getUser(serverId, userId) else null
                if (server == null || user == null) {
                    Timber.w("Failover: no main-server sign-in to switch back to")
                    return@withLock
                }
                try {
                    serverRepository.changeUser(server, user)
                } catch (ex: Exception) {
                    Timber.w(ex, "Failover: switching back failed; staying on the backup")
                    rules.reset()
                    _state.update { it.copy(mainBack = false) }
                    return@withLock
                }
                Timber.i("Failover: back on the main server")
                prefs.edit().remove(KEY_BACKUP_SERVER).apply()
                rules.reset()
                _state.update { FailoverState() }
                withContext(WholphinDispatchers.Main) { navigationManager.reloadHome() }
                showToast(context, "Back on the main server")
            }
        }

        /** The backup sign-in for the current main-server user: Scuffed's, else one saved in the app */
        private suspend fun backupLogin(): BackupLogin? {
            val current = serverRepository.current.value ?: return null
            stored(current.user.id)?.let { return it }
            val backupHost = BuildConfig.BACKUP_SERVER_URL.toHttpUrlOrNull()?.host ?: return null
            val saved =
                serverDao.getServers().firstOrNull { it.server.url.toHttpUrlOrNull()?.host == backupHost } ?: return null
            val user =
                saved.users.firstOrNull { it.name.equals(current.user.name, ignoreCase = true) && !it.accessToken.isNullOrBlank() }
                    ?: saved.users.firstOrNull { !it.accessToken.isNullOrBlank() }
                    ?: return null
            return BackupLogin(saved.server.url, saved.server.id, user.id, user.accessToken!!)
        }

        /**
         * Gets this user's own sign-in on the backup with Quick Connect, approved by Scuffed: the
         * accounts are the same on both servers (same name and password, kept in step by
         * Scuffed), so nobody signs in twice and no password is handled. The app asks the backup
         * for a code, Scuffed (an admin there) approves it for the user's backup account once
         * the main-server token proves who they are, and the app finishes the sign-in. A 404
         * from Scuffed means the user has no backup account yet. A sign-in that still works is
         * kept.
         */
        private suspend fun refreshBackupLogin() {
            val current = serverRepository.current.value ?: return
            val token = current.user.accessToken ?: return
            val backupUrl = BuildConfig.BACKUP_SERVER_URL.takeIf { it.isNotBlank() } ?: return
            val approveUrl =
                BuildConfig.SEERR_PROXY_URL
                    .takeIf { it.endsWith("/seerr") }
                    ?.removeSuffix("/seerr")
                    ?.let { "$it/backup-login".toHttpUrlOrNull() } ?: return
            withContext(WholphinDispatchers.IO) {
                try {
                    val existing = stored(current.user.id)
                    if (existing != null && signedIn(existing)) {
                        prefs.edit().putLong(KEY_LOGIN_AT, System.currentTimeMillis()).apply()
                        return@withContext
                    }
                    val backup = jellyfin.createApi(baseUrl = backupUrl)
                    val started by backup.authenticationApi.initiateQuickConnect()
                    val body =
                        json.encodeToString(QuickConnectApproval(started.code)).toRequestBody("application/json".toMediaType())
                    val approved =
                        checkClient
                            .newCall(Request.Builder().url(approveUrl).header("X-Api-Key", token).post(body).build())
                            .execute()
                            .use { response ->
                                if (response.code == 404) prefs.edit().remove(KEY_LOGIN_PREFIX + current.user.id).apply()
                                response.isSuccessful
                            }
                    if (approved) {
                        val auth by backup.authenticationApi.authenticateWithQuickConnect(QuickConnectDto(secret = started.secret))
                        val serverId = auth.serverId?.toUUIDOrNull()
                        val userId = auth.user?.id
                        val accessToken = auth.accessToken
                        if (serverId != null && userId != null && accessToken != null) {
                            prefs
                                .edit()
                                .putString(KEY_LOGIN_PREFIX + current.user.id, json.encodeToString(BackupLogin(backupUrl, serverId, userId, accessToken)))
                                .apply()
                            Timber.i("Failover: signed in to the backup server")
                        }
                    }
                    prefs.edit().putLong(KEY_LOGIN_AT, System.currentTimeMillis()).apply()
                } catch (ex: Exception) {
                    Timber.d(ex, "Failover: couldn't get a backup sign-in")
                }
            }
        }

        /** Whether a saved backup sign-in is still accepted */
        private fun signedIn(login: BackupLogin): Boolean {
            val url = login.url.toHttpUrlOrNull()?.newBuilder()?.addPathSegments("Users/Me")?.build() ?: return false
            val header = "MediaBrowser Token=\"${login.accessToken}\""
            return try {
                checkClient.newCall(Request.Builder().url(url).header("Authorization", header).build()).execute().use {
                    // Only a refusal means the sign-in is gone; a backup that's down keeps it
                    it.code != 401 && it.code != 403
                }
            } catch (ex: IOException) {
                true
            }
        }

        private fun stored(mainUserId: UUID): BackupLogin? =
            prefs.getString(KEY_LOGIN_PREFIX + mainUserId, null)?.let {
                try {
                    json.decodeFromString<BackupLogin>(it)
                } catch (ex: Exception) {
                    null
                }
            }

        private suspend fun healthy(url: String): Boolean =
            withContext(WholphinDispatchers.IO) {
                val target = url.toHttpUrlOrNull()?.newBuilder()?.addPathSegments("System/Info/Public")?.build() ?: return@withContext false
                try {
                    checkClient.newCall(Request.Builder().url(target).build()).execute().use { it.isSuccessful }
                } catch (ex: IOException) {
                    false
                }
            }

        private fun onBackupNow(): Boolean {
            val serverId = serverRepository.current.value?.server?.id ?: return false
            return serverId.toString() == prefs.getString(KEY_BACKUP_SERVER, null)
        }

        private fun mainUrl(): String = prefs.getString(KEY_MAIN_URL, null) ?: serverRepository.current.value?.server?.url ?: BuildConfig.HOME_SERVER_URL

        private fun mainHost(): String? = (if (_state.value.onBackup) mainUrl() else serverRepository.current.value?.server?.url)?.toHttpUrlOrNull()?.host

        companion object {
            private const val KEY_MAIN_SERVER = "main_server"
            private const val KEY_MAIN_USER = "main_user"
            private const val KEY_MAIN_URL = "main_url"
            private const val KEY_BACKUP_SERVER = "backup_server"
            private const val KEY_LOGIN_PREFIX = "login_"
            private const val KEY_LOGIN_AT = "login_at"
            private const val LOGIN_REFRESH_MS = 24 * 60 * 60_000L

            private val _state = MutableStateFlow(FailoverState())

            /** For the banner */
            val state: StateFlow<FailoverState> = _state

            @Volatile private var listener: ((String, Boolean) -> Unit)? = null

            /** Added to the app's HTTP client: reports how each request to a server went */
            val interceptor =
                Interceptor { chain ->
                    val request = chain.request()
                    val response: Response =
                        try {
                            chain.proceed(request)
                        } catch (ex: IOException) {
                            listener?.invoke(request.url.host, false)
                            throw ex
                        }
                    listener?.invoke(request.url.host, !FailoverRules.isServerFailure(response.code))
                    response
                }
        }
    }

data class FailoverState(
    val onBackup: Boolean = false,
    /** On the backup, and the main server has been healthy long enough to go back */
    val mainBack: Boolean = false,
)

@Serializable
data class BackupLogin(
    val url: String,
    @Serializable(with = org.jellyfin.sdk.model.serializer.UUIDSerializer::class) val serverId: UUID,
    @Serializable(with = org.jellyfin.sdk.model.serializer.UUIDSerializer::class) val userId: UUID,
    val accessToken: String,
)

/** What the app sends Scuffed's `POST /api/gooseflix/backup-login`: the backup's Quick Connect code */
@Serializable
private data class QuickConnectApproval(
    val code: String,
)

/**
 * Fork-only (GooseFlix): what's playing and where, kept while the main server is up, so a
 * failover can resume it on the backup. The player updates it with each progress report.
 */
object NowPlayingSnapshot {
    data class Snapshot(
        val item: BaseItemDto,
        val positionMs: Long,
        val updatedAt: Long,
    )

    @Volatile private var current: Snapshot? = null

    fun started(item: BaseItemDto) {
        current = Snapshot(item, 0L, System.currentTimeMillis())
    }

    fun position(
        itemId: UUID,
        positionMs: Long,
    ) {
        current?.takeIf { it.item.id == itemId }?.let { current = it.copy(positionMs = positionMs, updatedAt = System.currentTimeMillis()) }
    }

    fun playing(destination: Destination?): Boolean = destination is Destination.Playback || destination is Destination.PlaybackList

    /** What was playing, if the player is still on screen and it reported recently */
    fun resumable(destination: Destination?): Snapshot? =
        current?.takeIf {
            playing(destination) &&
                FailoverRules.resumable(it.item) &&
                System.currentTimeMillis() - it.updatedAt < FailoverRules.RESUME_WINDOW_MS
        }
}
