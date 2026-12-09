package com.github.damontecres.wholphin.ui.components

import org.jellyfin.sdk.model.api.BaseItemKind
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

    @Test
    fun `the folder name gives the title and year, tags dropped`() {
        Assert.assertEquals("Matlock" to 2024, IdentifyViewModel.parseFolder("Matlock (2024)"))
        Assert.assertEquals("Ranma 1/2" to 2024, IdentifyViewModel.parseFolder("Ranma 1/2 (2024) {tvdb-449560}"))
        Assert.assertEquals("Fauda" to 2015, IdentifyViewModel.parseFolder("Fauda (2015) [imdbid-tt4565380]"))
        Assert.assertEquals("All's Fair" to null, IdentifyViewModel.parseFolder("All's Fair"))
        Assert.assertEquals("2012" to 2009, IdentifyViewModel.parseFolder("2012 (2009)"))
    }

    @Test
    fun `a movie's folder is its file's parent, a show's is its path`() {
        Assert.assertEquals(
            "T:\\movies\\Elf (2003)",
            IdentifyViewModel.folderOf("T:\\movies\\Elf (2003)\\Elf (2003).mkv", BaseItemKind.MOVIE),
        )
        Assert.assertEquals("/media/tv/Matlock (2024)", IdentifyViewModel.folderOf("/media/tv/Matlock (2024)/", BaseItemKind.SERIES))
        Assert.assertNull(IdentifyViewModel.folderOf(null, BaseItemKind.MOVIE))
    }
}
