package com.github.damontecres.wholphin.preferences

import com.github.damontecres.wholphin.BuildConfig

/**
 * Fork-only: GooseFlix's defaults for a fresh install, where they differ from upstream's. A setting
 * someone has already changed keeps their value; these only fill in what has never been set.
 */
object GooseFlixDefaults {
    val themeColors: AppThemeColors = AppThemeColors.OLED_BLACK

    const val ONE_CLICK_PAUSE = true

    const val MAX_ITEMS_PER_ROW = 50

    /**
     * Maximum streaming bitrate, 5 Mbps (owner, 2026-12-02). Upstream's is 100. TVs that were
     * still on 100 are moved to 5 once (AppUpgradeHandler); a bitrate someone chose stays.
     */
    const val MAX_BITRATE = 5 * AppPreference.MEGA_BIT

    /** The server's critic and community scores are hidden: the MDBList ratings replace them */
    val hiddenDisplayToggles =
        setOf(
            DisplayToggle.CRITIC_RATING,
            DisplayToggle.COMMUNITY_RATING,
            // GooseFlix #1671: available, off until turned on
            DisplayToggle.MDBLIST_METACRITIC,
            DisplayToggle.MDBLIST_METACRITIC_USER,
            DisplayToggle.MDBLIST_LETTERBOXD,
            DisplayToggle.MDBLIST_TRAKT,
        )

    fun displayToggles(all: List<DisplayToggle>): List<DisplayToggle> =
        if (BuildConfig.GOOSEFLIX) all.filterNot { it in hiddenDisplayToggles } else all
}
