package com.github.damontecres.wholphin.services.failover

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.junit.Assert
import org.junit.Test
import java.util.UUID

class FailoverRulesTest {
    @Test
    fun `three failures in a row within a minute start a check`() {
        val rules = FailoverRules()
        Assert.assertFalse(rules.onMainRequest(false, 0))
        Assert.assertFalse(rules.onMainRequest(false, 1_000))
        Assert.assertTrue(rules.onMainRequest(false, 2_000))
    }

    @Test
    fun `a success in between starts the count again`() {
        val rules = FailoverRules()
        rules.onMainRequest(false, 0)
        rules.onMainRequest(false, 1_000)
        Assert.assertFalse(rules.onMainRequest(true, 2_000))
        Assert.assertFalse(rules.onMainRequest(false, 3_000))
        Assert.assertFalse(rules.onMainRequest(false, 4_000))
        Assert.assertTrue(rules.onMainRequest(false, 5_000))
    }

    @Test
    fun `failures spread over more than a minute don't add up`() {
        val rules = FailoverRules()
        rules.onMainRequest(false, 0)
        rules.onMainRequest(false, 30_000)
        Assert.assertFalse(rules.onMainRequest(false, 61_000))
        Assert.assertFalse(rules.onMainRequest(false, 62_000))
        Assert.assertTrue(rules.onMainRequest(false, 63_000))
    }

    @Test
    fun `back after ten healthy checks in a row, one failure restarts the count`() {
        val rules = FailoverRules()
        repeat(9) { Assert.assertFalse(rules.onMainCheck(true)) }
        Assert.assertFalse(rules.onMainCheck(false))
        repeat(9) { Assert.assertFalse(rules.onMainCheck(true)) }
        Assert.assertTrue(rules.onMainCheck(true))
        Assert.assertEquals(5 * 60_000L, FailoverRules.HEALTHY_STREAK * FailoverRules.CHECK_EVERY_MS)
    }

    @Test
    fun `only gateway errors count as the server failing`() {
        Assert.assertTrue(FailoverRules.isServerFailure(502))
        Assert.assertTrue(FailoverRules.isServerFailure(503))
        Assert.assertTrue(FailoverRules.isServerFailure(504))
        Assert.assertFalse(FailoverRules.isServerFailure(500))
        Assert.assertFalse(FailoverRules.isServerFailure(401))
        Assert.assertFalse(FailoverRules.isServerFailure(404))
    }

    private fun movie(
        name: String,
        year: Int? = null,
        ids: Map<String, String?>? = null,
        type: BaseItemKind = BaseItemKind.MOVIE,
    ) = BaseItemDto(id = UUID.randomUUID(), type = type, name = name, productionYear = year, providerIds = ids)

    @Test
    fun `the same title is matched by a shared provider id`() {
        val main = movie("Elf", 2003, mapOf("Tmdb" to "10719", "Imdb" to "tt0319343"))
        Assert.assertTrue(FailoverRules.sameTitle(main, movie("Elf", 2003, mapOf("tmdb" to "10719"))))
        // Same name, different film
        Assert.assertFalse(FailoverRules.sameTitle(main, movie("Elf", 2003, mapOf("Tmdb" to "99999"))))
        // A different type is never the same title
        Assert.assertFalse(FailoverRules.sameTitle(main, movie("Elf", 2003, mapOf("Tmdb" to "10719"), BaseItemKind.SERIES)))
    }

    @Test
    fun `without shared ids, the same name and year`() {
        val main = movie("Klaus", 2019, mapOf("Tmdb" to "508965"))
        Assert.assertTrue(FailoverRules.sameTitle(main, movie("klaus", 2019)))
        Assert.assertFalse(FailoverRules.sameTitle(main, movie("Klaus", 2009)))
        Assert.assertFalse(FailoverRules.sameTitle(main, movie("Klaus 2", 2019)))
    }

    @Test
    fun `movies, episodes and channels can be resumed, folders can't`() {
        Assert.assertTrue(FailoverRules.resumable(movie("x")))
        Assert.assertTrue(FailoverRules.resumable(movie("x", type = BaseItemKind.EPISODE)))
        Assert.assertTrue(FailoverRules.resumable(movie("x", type = BaseItemKind.TV_CHANNEL)))
        Assert.assertFalse(FailoverRules.resumable(movie("x", type = BaseItemKind.FOLDER)))
    }
}
