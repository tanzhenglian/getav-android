package io.github.tanzhenglian.getav.android.data

import io.github.tanzhenglian.getav.android.web.JsonFetchOutcome
import io.github.tanzhenglian.getav.android.web.SiteFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StarsApiClientAndCacheTest {

    @Test
    fun buildUrlEncodesFiltersAndOmitsBustForMaleActors() {
        val femaleFilters = ActorFilterState(
            gender = ActorGender.FEMALE,
            active = ActorActiveFilter.RECENT_3M,
            age = ActorAgeFilter.AGE_18_24,
            height = ActorHeightFilter.MEDIUM,
            bust = ActorBustFilter.LARGE
        )
        val url = StarsApiClient.buildUrl(
            host = "getav.live",
            page = 2,
            limit = 100,
            sort = ActorSortMode.MOVIES.apiSortValue,
            filters = femaleFilters,
            search = "三上"
        )
        assertTrue(url.startsWith("https://getav.live/api/stars?"))
        assertTrue(url.contains("page=2"))
        assertTrue(url.contains("limit=100"))
        assertTrue(url.contains("locale=zh"))
        assertTrue(url.contains("gender=2"))
        assertTrue(url.contains("sort=movies"))
        assertTrue(url.contains("search=%E4%B8%89%E4%B8%8A"))
        assertTrue(url.contains("active=3m"))
        assertTrue(url.contains("age=18-24"))
        assertTrue(url.contains("height=medium"))
        assertTrue(url.contains("bust=large"))

        val maleFilters = femaleFilters.copy(gender = ActorGender.MALE)
        assertEquals(ActorBustFilter.ALL, maleFilters.effectiveBust)
        val maleUrl = StarsApiClient.buildUrl(
            host = "getav.live",
            page = 1,
            sort = "popular",
            filters = maleFilters
        )
        assertTrue(maleUrl.contains("gender=1"))
        assertFalse(maleUrl.contains("bust="))
    }

    @Test
    fun decodeParsesEnvelopeAndResolvesRelativeAvatars() {
        val rawJson = """
            {
              "success": true,
              "data": {
                "stars": [
                  {
                    "id": "star-1",
                    "name": "三上悠亚",
                    "originalName": "三上悠亜",
                    "avatar": "/avatars/remote.jpg",
                    "localAvatar": "/local/mikami.webp"
                  },
                  {
                    "id": "star-2",
                    "name": "   ",
                    "originalName": "河北彩花",
                    "avatar": "https://cdn.example.com/kawakita.jpg",
                    "localAvatar": ""
                  },
                  {
                    "id": "",
                    "name": "无效项"
                  }
                ],
                "pagination": {
                  "page": 1,
                  "limit": 100,
                  "total": 250,
                  "totalPages": 3
                }
              }
            }
        """.trimIndent()

        val result = StarsApiClient.decode(rawJson, "getav.live")
        assertNotNull(result)
        val page = result!!
        assertEquals(2, page.actors.size)
        assertEquals(250, page.total)
        assertEquals(3, page.totalPages)

        assertEquals("三上悠亚", page.actors[0].name)
        assertEquals("https://getav.live/zh/stars/star-1", page.actors[0].url)
        assertEquals("${StarsApiClient.ASSET_ORIGIN}/local/mikami.webp", page.actors[0].portrait)

        assertEquals("河北彩花", page.actors[1].name)
        assertEquals("https://cdn.example.com/kawakita.jpg", page.actors[1].portrait)

        assertNull(StarsApiClient.resolveAvatarUrl("   "))
        assertNull(StarsApiClient.resolveAvatarUrl("javascript:alert(1)"))
    }

    @Test
    fun actorDirectoryCacheMergeSupportsPrependAndAppendAndUpdatesMetadata() {
        val existing = listOf(
            ActorDirectoryCache.Item("1", "旧名", null),
            ActorDirectoryCache.Item("2", "第二位", "/a.jpg")
        )
        val incoming = listOf(
            ActorDirectoryCache.Item("3", "新入库", "/c.jpg"),
            ActorDirectoryCache.Item("1", "新名", "/new1.jpg"),
            ActorDirectoryCache.Item("3", "重复新入库", "/c2.jpg")
        )

        val prepended = ActorDirectoryCache.merge(existing, incoming, prependNew = true)
        assertEquals(1, prepended.insertedCount)
        assertEquals(1, prepended.updatedCount)
        assertEquals(listOf("3", "1", "2"), prepended.items.map { it.id })
        assertEquals("新名", prepended.items[1].name)
        assertEquals("/new1.jpg", prepended.items[1].avatar)

        val appended = ActorDirectoryCache.merge(existing, incoming, prependNew = false)
        assertEquals(listOf("1", "2", "3"), appended.items.map { it.id })

        val reordered = ActorDirectoryCache.merge(
            existing = listOf(
                ActorDirectoryCache.Item("A", "甲"),
                ActorDirectoryCache.Item("B", "乙"),
                ActorDirectoryCache.Item("C", "丙")
            ),
            incoming = listOf(
                ActorDirectoryCache.Item("B", "乙"),
                ActorDirectoryCache.Item("D", "丁"),
                ActorDirectoryCache.Item("A", "甲")
            ),
            prependNew = true,
            reorderIncomingFirst = true
        )
        assertEquals(listOf("B", "D", "A", "C"), reordered.items.map { it.id })
        assertEquals(1, reordered.insertedCount)
        assertTrue(reordered.reordered)
    }

    @Test
    fun siteFetcherClassifyJsonResponseHandlesJsonHtmlAndChallenges() {
        val okJson = SiteFetcher.classifyJsonResponse(200, "application/json; charset=utf-8", """{"success":true}""")
        assertTrue(okJson is JsonFetchOutcome.Data)

        val htmlChallenge = SiteFetcher.classifyJsonResponse(200, "text/html", "<!DOCTYPE html><html>Just a moment</html>")
        assertTrue(htmlChallenge is JsonFetchOutcome.NeedsWebSession)

        val forbidden = SiteFetcher.classifyJsonResponse(403, "text/html", "Forbidden")
        assertTrue(forbidden is JsonFetchOutcome.NeedsWebSession)

        val serverErr = SiteFetcher.classifyJsonResponse(500, "text/plain", "Internal Error")
        assertTrue(serverErr is JsonFetchOutcome.HttpError)
        assertEquals(500, (serverErr as JsonFetchOutcome.HttpError).code)
    }

    @Test
    fun actorDirectoryHelperPureAsciiDetection() {
        assertTrue(ActorDirectoryHelper.isPureAsciiQuery("m"))
        assertTrue(ActorDirectoryHelper.isPureAsciiQuery("mikami"))
        assertFalse(ActorDirectoryHelper.isPureAsciiQuery("三上"))
        assertFalse(ActorDirectoryHelper.isPureAsciiQuery("123"))
        assertFalse(ActorDirectoryHelper.isPureAsciiQuery("   "))
    }
}
