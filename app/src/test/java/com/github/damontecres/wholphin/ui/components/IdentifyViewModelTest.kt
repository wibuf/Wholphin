package com.github.damontecres.wholphin.ui.components

import org.junit.Assert
import org.junit.Test

class IdentifyViewModelTest {
    @Test
    fun `typed ids go to Jellyfin under its provider names`() {
        val both = IdentifyViewModel.providerIds(IdentifyState(tmdb = "693134", imdb = "tt15239678"))
        Assert.assertEquals(mapOf("Tmdb" to "693134", "Imdb" to "tt15239678"), both)
    }

    @Test
    fun `blank ids and an IMDb id without tt are left out`() {
        Assert.assertEquals(emptyMap<String, String?>(), IdentifyViewModel.providerIds(IdentifyState(imdb = "15239678")))
        Assert.assertEquals(mapOf("Tmdb" to "1"), IdentifyViewModel.providerIds(IdentifyState(tmdb = "1", imdb = "")))
    }
}
