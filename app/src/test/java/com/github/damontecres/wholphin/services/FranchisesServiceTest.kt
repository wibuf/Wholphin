package com.github.damontecres.wholphin.services

import org.junit.Assert
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class FranchisesServiceTest {
    private val proxy = "https://add.beefmc.com/api/gooseflix/seerr"

    @Test
    fun `URLs are derived from Scuffed proxy base`() {
        Assert.assertEquals(
            "https://add.beefmc.com/api/gooseflix/franchises",
            FranchisesApi.listUrl(proxy).toString(),
        )
        Assert.assertEquals(
            "https://add.beefmc.com/api/gooseflix/franchises/mcu?route=chronological",
            FranchisesApi.routeUrl(proxy, "mcu", "chronological").toString(),
        )
        Assert.assertEquals(
            "https://add.beefmc.com/api/gooseflix/franchises/mcu",
            FranchisesApi.routeUrl(proxy, "mcu", null).toString(),
        )
        Assert.assertEquals(
            "https://add.beefmc.com/api/gooseflix/franchises/choices",
            FranchisesApi.choicesUrl(proxy).toString(),
        )
        Assert.assertEquals(
            "https://add.beefmc.com/api/gooseflix/franchises/mcu/watched/loki-s1",
            FranchisesApi.watchedUrl(proxy, "mcu", "loki-s1").toString(),
        )
        Assert.assertNull(FranchisesApi.listUrl(""))
        Assert.assertNull(FranchisesApi.listUrl("https://example.com/other"))
    }

    @Test
    fun `list response parses and picks visible packs`() {
        val body =
            """{
              "chosen": null,
              "packs": [
                {"id":"startrek","name":"Star Trek","shortName":"Star Trek","popularity":70,"ownedCount":0,"totalNodes":40,"routes":[{"id":"release","name":"Release Order","nodeCount":40}]},
                {"id":"mcu","name":"Marvel Cinematic Universe","shortName":"MCU","popularity":100,"ownedCount":42,"watchedCount":12,"totalNodes":55,"hasFinale":true,"theme":{"accent":"#e62429","emblem":"mask"},"routes":[{"id":"release","name":"Release Order","nodeCount":55}]},
                {"id":"starwars","name":"Star Wars","popularity":90,"ownedCount":15,"watchedCount":5,"totalNodes":25,"routes":[{"id":"release","name":"Release Order","nodeCount":25}]}
              ]
            }"""
        val parsed = FranchisesService.json.decodeFromString<FranchisesListResponse>(body)
        // Without explicit choices, only owned packs appear, ordered by popularity
        Assert.assertEquals(listOf("mcu", "starwars"), parsed.visiblePacks().map { it.id })
        Assert.assertEquals("MCU", parsed.packs[1].displayShortName)
        Assert.assertEquals("Star Wars", parsed.packs[2].displayShortName)

        // With explicit choices, user order is preserved
        val withChoices = parsed.copy(chosen = listOf("startrek", "mcu"))
        Assert.assertEquals(listOf("startrek", "mcu"), withChoices.visiblePacks().map { it.id })
    }

    @Test
    fun `route state parses hero, episodes, request badge, debuts and finale`() {
        val body =
            """{
              "pack": {"id":"mcu","name":"Marvel Cinematic Universe","shortName":"MCU","theme":{"accent":"#e62429","emblem":"mask"},"routes":[{"id":"release","name":"Release Order","nodeCount":55}]},
              "route": {"id":"release","name":"Release Order"},
              "nextUpKey": "loki-s1",
              "progress": {"watched":1,"owned":9,"total":55},
              "characters": {"met":4,"total":119},
              "finale": {"title":"Avengers: Doomsday","type":"movie","tmdb":1003596,"releaseDate":"2026-12-18","streaming":false},
              "chapters": [
                {
                  "index": 0,
                  "title": "Phase Four",
                  "years": "2021 – 2022",
                  "watchedCount": 1,
                  "ownedCount": 2,
                  "totalCount": 3,
                  "debuts": [
                    {"name":"Kang the Conqueror","actor":"Jonathan Majors","nodeKey":"loki-s1","nodeTitle":"Loki","nodeYear":2021,"met":false,"locked":false}
                  ],
                  "nodes": [
                    {"key":"black-widow","tmdb":497698,"type":"movie","title":"Black Widow","year":2021,"group":"Phase Four","status":"watched","itemId":"0123456789abcdef0123456789abcdef","hasLogo":true},
                    {"key":"loki-s1","tmdb":84958,"type":"tv","title":"Loki","year":2021,"group":"Phase Four","seasons":[1],"status":"inProgress","itemId":"11111111-2222-3333-4444-555555555555","hasLogo":true,"episodes":{"watched":1,"owned":6}},
                    {"key":"shang-chi","tmdb":566525,"type":"movie","title":"Shang-Chi","year":2021,"group":"Phase Four","status":"missing","requestStatus":{"state":"downloading","label":"Downloading","progress":42.7}}
                  ]
                }
              ]
            }"""
        val state = FranchisesService.json.decodeFromString<FranchiseRouteState>(body)
        Assert.assertEquals(1, state.progress.percent)
        Assert.assertEquals("loki-s1", state.featuredNode?.key)
        Assert.assertEquals("2021  ·  Phase Four  ·  Season 1", state.featuredNode?.metaLine)
        Assert.assertEquals("1 of 6 episodes watched", state.featuredNode?.statusLabel)
        Assert.assertEquals(1f / 6f, state.featuredNode?.episodes?.fraction ?: 0f, 0.001f)
        Assert.assertNotNull(state.chapters[0].nodes[0].itemUuid)
        Assert.assertNotNull(state.chapters[0].nodes[1].itemUuid)
        Assert.assertEquals("Downloading 42%", state.chapters[0].nodes[2].statusLabel)
        Assert.assertEquals("KT", state.chapters[0].debuts[0].initials)
    }

    @Test
    fun `countdown computes days hours minutes seconds and released state`() {
        val utc = ZoneOffset.UTC
        val now = ZonedDateTime.of(2026, 12, 10, 12, 30, 15, 0, utc).toInstant().toEpochMilli()
        val parts = computeCountdown("2026-12-18", nowEpochMs = now, zoneId = utc)!!
        Assert.assertFalse(parts.released)
        Assert.assertEquals(7L, parts.days)
        Assert.assertEquals(11L, parts.hours)
        Assert.assertEquals(29L, parts.minutes)
        Assert.assertEquals(45L, parts.seconds)

        val after = ZonedDateTime.of(2026, 12, 19, 0, 0, 0, 0, utc).toInstant().toEpochMilli()
        Assert.assertTrue(computeCountdown("2026-12-18", nowEpochMs = after, zoneId = utc)!!.released)
        Assert.assertNull(computeCountdown("not-a-date", nowEpochMs = now, zoneId = utc))
    }

    @Test
    fun `accent color parsing and foreground contrast`() {
        val red = parseAccentArgb("#e62429")
        Assert.assertEquals(0xFFE62429.toInt(), red)
        Assert.assertTrue(needsLightForeground(red))

        val yellow = parseAccentArgb("#f4d03f")
        Assert.assertFalse(needsLightForeground(yellow))

        Assert.assertEquals(0xFFE62429.toInt(), parseAccentArgb("bad"))
    }

    @Test
    fun `winding road wave alternates sides and poster tilts`() {
        Assert.assertEquals(0f, roadWaveOffset(0), 0.0001f)
        Assert.assertTrue(roadWaveOffset(1) > 0f)
        Assert.assertTrue(roadLabelOnLeft(1))
        Assert.assertEquals(-2.5f, roadPosterTilt(0), 0.001f)
        Assert.assertEquals(2.5f, roadPosterTilt(1), 0.001f)
        Assert.assertTrue(roadWaveOffset(5) < 0f)
        Assert.assertFalse(roadLabelOnLeft(5))
    }
}
