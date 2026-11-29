package com.github.damontecres.wholphin.services.failover

import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.api.client.extensions.showApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.request.GetEpisodesRequest
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetLiveTvChannelsRequest
import timber.log.Timber
import java.util.UUID

/**
 * Fork-only (GooseFlix): finds the title that was playing on the main server among the backup
 * server's own items (their ids differ). The SDK can't query by provider id, so it searches by
 * name and confirms with [FailoverRules.sameTitle]; an episode is its show's season and number,
 * a channel its number.
 */
object BackupItemFinder {
    suspend fun find(
        api: ApiClient,
        item: BaseItemDto,
    ): UUID? =
        try {
            when (item.type) {
                BaseItemKind.EPISODE -> episode(api, item)
                BaseItemKind.TV_CHANNEL -> channel(api, item)
                else -> search(api, item.name, item.type).firstOrNull { FailoverRules.sameTitle(item, it) }?.id
            }
        } catch (ex: Exception) {
            Timber.w(ex, "Failover: couldn't look up %s on the backup", item.name)
            null
        }

    private suspend fun search(
        api: ApiClient,
        name: String?,
        type: BaseItemKind,
    ): List<BaseItemDto> {
        if (name.isNullOrBlank()) return emptyList()
        return api.libraryApi
            .getItems(
                GetItemsRequest(
                    searchTerm = name,
                    includeItemTypes = listOf(type),
                    recursive = true,
                    fields = listOf(ItemFields.PROVIDER_IDS),
                    limit = 20,
                ),
            ).content.items
    }

    private suspend fun episode(
        api: ApiClient,
        item: BaseItemDto,
    ): UUID? {
        val season = item.parentIndexNumber ?: return null
        val number = item.indexNumber ?: return null
        val series =
            search(api, item.seriesName, BaseItemKind.SERIES)
                .firstOrNull { it.name.equals(item.seriesName, ignoreCase = true) } ?: return null
        return api.showApi
            .getEpisodes(GetEpisodesRequest(seriesId = series.id, season = season))
            .content.items
            .firstOrNull { it.parentIndexNumber == season && it.indexNumber == number }
            ?.id
    }

    private suspend fun channel(
        api: ApiClient,
        item: BaseItemDto,
    ): UUID? {
        val channels = api.liveTvApi.getLiveTvChannels(GetLiveTvChannelsRequest()).content.items
        return (
            channels.firstOrNull { !item.number.isNullOrBlank() && it.number == item.number }
                ?: channels.firstOrNull { it.name.equals(item.name, ignoreCase = true) }
        )?.id
    }
}
