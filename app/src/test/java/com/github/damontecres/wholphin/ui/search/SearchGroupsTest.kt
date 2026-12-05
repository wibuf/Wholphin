package com.github.damontecres.wholphin.ui.search

import org.jellyfin.sdk.model.api.BaseItemKind
import org.junit.Assert
import org.junit.Test

class SearchGroupsTest {
    @Test
    fun `titles and episodes are asked for apart`() {
        val (titles, many) =
            SearchGroups.split(
                listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.EPISODE, BaseItemKind.BOX_SET, BaseItemKind.PERSON, BaseItemKind.AUDIO),
            )
        Assert.assertEquals(listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.BOX_SET, BaseItemKind.PERSON), titles)
        Assert.assertEquals(listOf(BaseItemKind.EPISODE, BaseItemKind.AUDIO), many)
    }

    @Test
    fun `a group with nothing in it is empty`() {
        Assert.assertTrue(SearchGroups.split(listOf(BaseItemKind.EPISODE)).first.isEmpty())
        Assert.assertTrue(SearchGroups.split(listOf(BaseItemKind.MOVIE)).second.isEmpty())
    }
}
