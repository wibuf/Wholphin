package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.ui.components.formatRating
import com.github.damontecres.wholphin.ui.components.ratingColor
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.junit.Assert
import org.junit.Test
import java.util.UUID

class ReviewsServiceTest {
    private val proxy = "https://add.beefmc.com/api/gooseflix/seerr"

    private fun item(
        type: BaseItemKind,
        name: String,
        ids: Map<String, String?> = emptyMap(),
        season: Int? = null,
        episode: Int? = null,
        year: Int? = null,
    ) = BaseItemDto(
        id = UUID.randomUUID(),
        type = type,
        name = name,
        providerIds = ids,
        parentIndexNumber = season,
        indexNumber = episode,
        productionYear = year,
    )

    @Test
    fun `a movie sends its own ids`() {
        val q = ReviewsService.query(item(BaseItemKind.MOVIE, "Dune: Part Two", mapOf("Tmdb" to "693134", "Imdb" to "tt15239678"), year = 2024), null, "Movies")!!
        val url = q.url(proxy)!!
        Assert.assertEquals("https://add.beefmc.com/api/gooseflix/reviews", url.toString().substringBefore('?'))
        Assert.assertEquals("movie", url.queryParameter("type"))
        Assert.assertEquals("693134", url.queryParameter("tmdb"))
        Assert.assertEquals("tt15239678", url.queryParameter("imdb"))
        Assert.assertEquals("2024", url.queryParameter("year"))
        Assert.assertNull(url.queryParameter("anime"))
    }

    @Test
    fun `an episode sends its show's ids with season and episode`() {
        val show = item(BaseItemKind.SERIES, "Severance", mapOf("Tvdb" to "371980", "Tmdb" to "95396"), year = 2022)
        val ep = item(BaseItemKind.EPISODE, "Good News About Hell", mapOf("Tvdb" to "8888"), season = 1, episode = 1)
        val url = ReviewsService.query(ep, show, "TV")!!.url(proxy)!!
        Assert.assertEquals("show", url.queryParameter("type"))
        Assert.assertEquals("371980", url.queryParameter("tvdb"))
        Assert.assertEquals("95396", url.queryParameter("tmdb"))
        Assert.assertEquals("1", url.queryParameter("season"))
        Assert.assertEquals("1", url.queryParameter("episode"))
        Assert.assertEquals("Severance", url.queryParameter("title"))
    }

    @Test
    fun `titles in an anime library are marked anime`() {
        val frieren = item(BaseItemKind.SERIES, "Frieren: Beyond Journey's End", mapOf("Tmdb" to "209867", "MyAnimeList" to "52991"))
        Assert.assertEquals("1", ReviewsService.query(frieren, null, "Anime")!!.url(proxy)!!.queryParameter("anime"))
        Assert.assertEquals("52991", ReviewsService.query(frieren, null, "Anime (Streaming)")!!.url(proxy)!!.queryParameter("mal"))
        Assert.assertNull(ReviewsService.query(frieren, null, "TV")!!.url(proxy)!!.queryParameter("anime"))
    }

    @Test
    fun `other kinds of item get no reviews, and no Scuffed means no request`() {
        Assert.assertNull(ReviewsService.query(item(BaseItemKind.MUSIC_ALBUM, "x"), null, "Music"))
        val q = ReviewsService.query(item(BaseItemKind.MOVIE, "x", mapOf("Tmdb" to "1")), null, null)!!
        Assert.assertNull(q.url(""))
    }

    @Test
    fun `discover anime is Japanese and animated`() {
        Assert.assertTrue(ReviewsService.looksLikeAnime("ja", listOf(16, 10765)))
        Assert.assertFalse(ReviewsService.looksLikeAnime("ja", listOf(18)))
        Assert.assertFalse(ReviewsService.looksLikeAnime("en", listOf(16)))
    }

    @Test
    fun `Scuffed's answer parses, extra fields ignored`() {
        val body =
            """{"total":238,"items":[{"source":"trakt","author":"sandwalker","rating":9,"date":"2026-11-20T18:04:00Z",
            "summary":"Villeneuve tops the first one","text":"Full text","spoiler":false,"likes":412,"scope":"movie",
            "url":"https://trakt.tv/comments/1","extra":"x"},{"source":"anilist","rating":8.5,"spoiler":true}]}"""
        val reviews = Json { ignoreUnknownKeys = true }.decodeFromString<Reviews>(body)
        Assert.assertEquals(238, reviews.total)
        Assert.assertEquals("Trakt", reviews.items[0].sourceName)
        Assert.assertEquals("AniList", reviews.items[1].sourceName)
        Assert.assertTrue(reviews.items[1].spoiler)
        Assert.assertEquals("9", formatRating(9.0))
        Assert.assertEquals("8.5", formatRating(8.5))
        // Score pills: green from 7, amber from 5, red below
        Assert.assertEquals(ratingColor(7.0), ratingColor(10.0))
        Assert.assertEquals(ratingColor(5.0), ratingColor(6.9))
        Assert.assertEquals(ratingColor(1.7), ratingColor(4.9))
        Assert.assertNotEquals(ratingColor(7.0), ratingColor(6.9))
        Assert.assertNotEquals(ratingColor(5.0), ratingColor(4.9))
    }
}
