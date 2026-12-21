package com.github.damontecres.wholphin.services

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.lifecycleScope
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.data.SeerrServerDao
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.data.model.SeerrAuthMethod
import com.github.damontecres.wholphin.ui.launchDefault
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.hilt.android.qualifiers.ActivityContext
import dagger.hilt.android.scopes.ActivityScoped
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/**
 * Listens for JF user switching in the app to also switch other settings like Seerr user/server
 */
@ActivityScoped
class UserSwitchListener
    @Inject
    constructor(
        @param:ActivityContext private val context: Context,
        private val serverRepository: ServerRepository,
        private val seerrServerRepository: SeerrServerRepository,
        private val seerrServerDao: SeerrServerDao,
        private val seerrApi: SeerrApi,
        private val homeSettingsService: HomeSettingsService,
        private val serverPluginApi: ServerPluginApi,
        private val franchisesService: FranchisesService,
    ) {
        init {
            context as AppCompatActivity
            context.lifecycleScope.launchDefault {
                serverRepository.currentUserFlow
                    .distinctUntilChanged { old, new ->
                        old?.id == new?.id && old?.uiLanguage == new?.uiLanguage
                    }.collectLatest { user ->
                        Timber.d("UserSwitch: %s", user?.id)
                        seerrServerRepository.clear()
                        homeSettingsService.currentSettings.update { HomePageResolvedSettings.EMPTY }
                        if (BuildConfig.GOOSEFLIX) NewEpisodeSeries.clear()
                        if (user != null) {
                            switchUser(user)
                        }
                    }
            }
        }

        private suspend fun switchUser(user: JellyfinUser) =
            supervisorScope {
                // Switch the locale to either the user's choice or the system default (empty)
                val localeList =
                    user.uiLanguage?.let { LocaleListCompat.forLanguageTags(it) }
                        ?: LocaleListCompat.getEmptyLocaleList()
                Timber.i("Switching locale to %s", localeList)
                withContext(WholphinDispatchers.Main) {
                    AppCompatDelegate.setApplicationLocales(localeList)
                }

                // Fork: drop the previous user's rows first. Until the new user's settings load,
                // the home page would otherwise fetch the old rows with the new user's sign-in,
                // eg another person's "Recently added in Movies" on an account without Movies.
                homeSettingsService.currentSettings.value = HomePageResolvedSettings.EMPTY
                // Fork: ask the new user's server for the personal rows afresh (GooseFlix #1636)
                PersonalRows.reset()
                // Fork: drop cached franchise guides for the previous user (GooseFlix #1779)
                if (BuildConfig.GOOSEFLIX) franchisesService.invalidate()
                // Check if plugin is installed, then for home settings & seerr settings
                launchIO {
                    val serverPluginInstalled =
                        try {
                            serverPluginApi.checkInstalled()
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            Timber.e(ex, "Error checking for server plugin")
                            false
                        }
                    Timber.i("Server plugin installed: %s", serverPluginInstalled)
                    serverRepository.serverPluginInstalled.value = serverPluginInstalled

                    launchIO {
                        // Check for home settings
                        homeSettingsService.loadCurrentSettings(user)
                    }

                    if (BuildConfig.DISCOVER_ENABLED && GooseFlixSeerr.enabled) {
                        // Fork: every user gets Seerr through Scuffed, no setup (GooseFlix #1516).
                        // This comes before the Wholphin server plugin's Seerr settings, so the
                        // plugin's Seerr part never applies here even if it's installed.
                        launchIO { GooseFlixSeerr.connect(user, seerrServerRepository, seerrServerDao) }
                    } else if (BuildConfig.DISCOVER_ENABLED) {
                        // Check for seerr server
                        launchIO {
                            if (serverPluginInstalled) {
                                serverPluginApi.fetchSeerrSettings()?.let {
                                    Timber.d("Trying seerr auto login")
                                    val result = seerrServerRepository.usePluginProvidedServer(it)
                                    if (result) {
                                        // Successfully used server plugin provided seerr
                                        Timber.i("Seerr auto login succeeded")
                                        return@launchIO
                                    }
                                }
                            }
                            Timber.v("Checking for existing configured seerr server")
                            // Either no server plugin seerr or there was an issue with it
                            seerrServerDao
                                .getUsersByJellyfinUser(user.rowId)
                                .lastOrNull()
                                ?.let { seerrUser ->
                                    val server =
                                        seerrServerDao.getServer(seerrUser.serverId)?.server
                                    if (server != null) {
                                        Timber.i("Found a seerr user & server")
                                        try {
                                            seerrApi.update(server.url, seerrUser.credential)
                                            val userConfig =
                                                if (seerrUser.authMethod != SeerrAuthMethod.API_KEY) {
                                                    seerrLogin(
                                                        seerrApi.api,
                                                        seerrUser.authMethod,
                                                        seerrUser.username,
                                                        seerrUser.password,
                                                    )
                                                } else {
                                                    seerrApi.api.usersApi.authMeGet()
                                                }
                                            seerrServerRepository.set(
                                                server,
                                                seerrUser,
                                                userConfig,
                                            )
                                        } catch (ex: Exception) {
                                            Timber.w(
                                                ex,
                                                "Error logging into %s",
                                                server.url,
                                            )
                                            seerrServerRepository.error(server, seerrUser, ex)
                                        }
                                    }
                                }
                        }
                    }
                }
            }
    }
