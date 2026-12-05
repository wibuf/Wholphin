package com.github.damontecres.wholphin.ui.search

import org.jellyfin.sdk.model.api.BaseItemKind

/**
 * Fork-only (GooseFlix): combined search results ask for titles and for the many small items
 * separately. In one request capped at 50, Jellyfin ranks episodes above series, so a search
 * like "camp" (22 Laid-Back Camp and other episodes first) never got to the shows themselves.
 * Asked apart, each group gets its own 50 and the relevance sort puts shows and movies first.
 */
object SearchGroups {
    /** Types that come in large numbers and would crowd titles out */
    private val many =
        setOf(
            BaseItemKind.EPISODE,
            BaseItemKind.AUDIO,
            BaseItemKind.LIVE_TV_PROGRAM,
            BaseItemKind.TV_PROGRAM,
            BaseItemKind.PROGRAM,
            BaseItemKind.PHOTO,
        )

    /** [types] split into titles (shows, movies, collections…) and the many small items; either may be empty */
    fun split(types: List<BaseItemKind>): Pair<List<BaseItemKind>, List<BaseItemKind>> = types.partition { it !in many }
}
