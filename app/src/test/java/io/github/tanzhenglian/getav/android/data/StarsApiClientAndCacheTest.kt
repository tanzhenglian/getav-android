package io.github.tanzhenglian.getav.android.data

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.model.ListingPayload
import io.github.tanzhenglian.getav.android.ui.components.FilmListingFilterState
import io.github.tanzhenglian.getav.android.ui.components.ListingFilterContext
import io.github.tanzhenglian.getav.android.web.CatalogSession
import io.github.tanzhenglian.getav.android.web.CatalogState
import io.github.tanzhenglian.getav.android.web.FilmSource
import io.github.tanzhenglian.getav.android.web.HlsManifestParser
import io.github.tanzhenglian.getav.android.web.JsonFetchOutcome
import io.github.tanzhenglian.getav.android.web.MediaPlaybackDecisions
import io.github.tanzhenglian.getav.android.web.MultiChannelMediaLoader
import io.github.tanzhenglian.getav.android.web.MultiChannelOkHttpPool
import io.github.tanzhenglian.getav.android.web.NoRateLimitRetryLoadErrorHandlingPolicy
import io.github.tanzhenglian.getav.android.web.PlaybackTimeline
import io.github.tanzhenglian.getav.android.web.PlayerCenterControlState
import io.github.tanzhenglian.getav.android.web.PlayerHttpRecovery
import io.github.tanzhenglian.getav.android.web.SiteFetcher
import io.github.tanzhenglian.getav.android.web.StreamingSegmentBuffer
import io.github.tanzhenglian.getav.android.web.SubtitleTrack
import io.github.tanzhenglian.getav.android.web.VideoDiskCache
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.Json
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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

        val ipBannedBody = """{"success":false,"error":"访问已被临时封禁","code":"IP_BANNED","reason":"自动封禁：directory_scrape_burst 连续触发","retryAfter":83699}"""
        val ipBanned = SiteFetcher.classifyJsonResponse(403, "application/json", ipBannedBody)
        assertTrue(ipBanned is JsonFetchOutcome.IpBanned)
        assertEquals(SiteFetcher.IP_BANNED_USER_MESSAGE, (ipBanned as JsonFetchOutcome.IpBanned).message)

        val rateLimited = SiteFetcher.classifyJsonResponse(429, "application/json", """{"error":"Too Many Requests"}""")
        assertTrue(rateLimited is JsonFetchOutcome.IpBanned)
        assertEquals(SiteFetcher.RATE_LIMITED_USER_MESSAGE, (rateLimited as JsonFetchOutcome.IpBanned).message)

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

    @Test
    fun siteFetcherPendingRequestRemovedAndAbortedOnCancellation() = runBlocking {
        val before = SiteFetcher.pendingRequestCountForTest()
        val aborted = AtomicBoolean(false)
        val job = launch {
            SiteFetcher.awaitPendingForTest(
                requestId = "cancel-test-req",
                timeoutMs = 5_000L,
                onAbort = {
                    delay(20L)
                    aborted.set(true)
                }
            )
        }
        delay(50L)
        assertEquals(before + 1, SiteFetcher.pendingRequestCountForTest())
        job.cancel()
        job.join()
        assertEquals(before, SiteFetcher.pendingRequestCountForTest())
        assertTrue("Cancellation must trigger abort hook", aborted.get())
    }

    @Test
    fun siteFetcherRunSerializedOriginRequestPreventsConcurrentRequests() = runBlocking {
        val activeCount = AtomicInteger(0)
        val maxObservedConcurrent = AtomicInteger(0)

        val jobs = (1..3).map { idx ->
            async {
                SiteFetcher.runSerializedOriginRequest(minIntervalMs = 20L) {
                    val now = activeCount.incrementAndGet()
                    maxObservedConcurrent.updateAndGet { prev -> maxOf(prev, now) }
                    delay(40L)
                    activeCount.decrementAndGet()
                    idx
                }
            }
        }
        assertEquals(listOf(1, 2, 3), jobs.awaitAll())
        assertEquals(1, maxObservedConcurrent.get())
    }

    @Test
    fun mediaPlaybackDecisionsReplayImmediatelyAfterEndedAndBlockHttp429Retry() {
        // 播完状态下即使 ExoPlayer 的 playWhenReady 仍为 true，首次点击必须走重播而非暂停
        assertFalse(
            MediaPlaybackDecisions.shouldPauseOnToggle(
                playbackState = Player.STATE_ENDED,
                isPlaying = false,
                playWhenReady = true
            )
        )
        assertTrue(
            MediaPlaybackDecisions.shouldRestartFromStartOnResume(
                playbackState = Player.STATE_ENDED,
                timeline = PlaybackTimeline(elapsed = 10.0, start = 0.0, end = 60.0, duration = 60.0)
            )
        )
        assertTrue(
            MediaPlaybackDecisions.shouldPauseOnToggle(
                playbackState = Player.STATE_READY,
                isPlaying = true,
                playWhenReady = true
            )
        )

        // HTTP 429 与 403 IP_BANNED 必须分类为不自动重试的熔断类型
        assertEquals(
            PlayerHttpRecovery.RateLimited,
            MediaPlaybackDecisions.classifyHttpRecovery(429, "Too Many Requests")
        )
        assertEquals(
            PlayerHttpRecovery.IpBanned,
            MediaPlaybackDecisions.classifyHttpRecovery(
                403,
                """{"success":false,"code":"IP_BANNED","error":"访问已被临时封禁"}"""
            )
        )
        assertEquals(
            PlayerHttpRecovery.AuthDenied,
            MediaPlaybackDecisions.classifyHttpRecovery(403, "Forbidden")
        )
        assertEquals(
            PlayerHttpRecovery.Generic,
            MediaPlaybackDecisions.classifyHttpRecovery(500, "Internal Server Error")
        )
    }

    @OptIn(UnstableApi::class)
    @Test
    fun media3LoadErrorPolicyDisablesRetryOn429AndIpBanned() {
        val policy = NoRateLimitRetryLoadErrorHandlingPolicy()
        val loadEventCtor = LoadEventInfo::class.java.getConstructor(
            Long::class.javaPrimitiveType,
            DataSpec::class.java,
            Uri::class.java,
            Map::class.java,
            Long::class.javaPrimitiveType,
            Long::class.javaPrimitiveType,
            Long::class.javaPrimitiveType
        )
        val loadEvent = loadEventCtor.newInstance(1L, null, null, emptyMap<String, List<String>>(), 0L, 0L, 0L)
        val mediaLoad = MediaLoadData(C.DATA_TYPE_MANIFEST)
        val httpErrCtor = HttpDataSource.InvalidResponseCodeException::class.java.getConstructor(
            Int::class.javaPrimitiveType,
            String::class.java,
            IOException::class.java,
            Map::class.java,
            DataSpec::class.java,
            ByteArray::class.java
        )

        val fallbackOptions = LoadErrorHandlingPolicy.FallbackOptions(
            /* numberOfLocations= */ 1,
            /* numberOfExcludedLocations= */ 0,
            /* numberOfTracks= */ 2,
            /* numberOfExcludedTracks= */ 0
        )

        val err429 = httpErrCtor.newInstance(
            429,
            "Too Many Requests",
            null,
            emptyMap<String, List<String>>(),
            null,
            ByteArray(0)
        )
        val info429 = LoadErrorHandlingPolicy.LoadErrorInfo(loadEvent, mediaLoad, err429, 1)
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(info429))
        assertNull(policy.getFallbackSelectionFor(fallbackOptions, info429))

        val errIpBanned = httpErrCtor.newInstance(
            403,
            "Forbidden",
            null,
            emptyMap<String, List<String>>(),
            null,
            """{"success":false,"code":"IP_BANNED"}""".toByteArray(Charsets.UTF_8)
        )
        val infoIpBanned = LoadErrorHandlingPolicy.LoadErrorInfo(loadEvent, mediaLoad, errIpBanned, 1)
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(infoIpBanned))
        assertNull(policy.getFallbackSelectionFor(fallbackOptions, infoIpBanned))

        val err403Normal = httpErrCtor.newInstance(
            403,
            "Forbidden",
            null,
            emptyMap<String, List<String>>(),
            null,
            "Forbidden".toByteArray(Charsets.UTF_8)
        )
        val info403Normal = LoadErrorHandlingPolicy.LoadErrorInfo(loadEvent, mediaLoad, err403Normal, 1)
        assertNotNull(policy.getFallbackSelectionFor(fallbackOptions, info403Normal))

        val err500 = httpErrCtor.newInstance(
            500,
            "Internal Server Error",
            null,
            emptyMap<String, List<String>>(),
            null,
            ByteArray(0)
        )
        assertTrue(
            policy.getRetryDelayMsFor(LoadErrorHandlingPolicy.LoadErrorInfo(loadEvent, mediaLoad, err500, 1)) >= 0L
        )
    }

    @Test
    fun catalogJsEmptyMessageMatchesActorEmptyWorkPhrases() {
        val assetFile = listOf(
            File("src/main/assets/Catalog.js"),
            File("app/src/main/assets/Catalog.js")
        ).firstOrNull { it.isFile }
        assertNotNull("Catalog.js should exist", assetFile)
        val js = assetFile!!.readText()
        val match = Regex("""const emptyMessage = /(.+)/i;""").find(js)
        assertNotNull("emptyMessage regex should exist in Catalog.js", match)
        val regex = Regex(match!!.groupValues[1], RegexOption.IGNORE_CASE)

        assertTrue(regex.matches("暂无影片"))
        assertTrue(regex.matches("没有结果"))
        assertTrue(regex.matches("暂无作品"))
        assertTrue(regex.matches("该演员暂未收录任何作品"))
        assertTrue(regex.matches("該演員暫未收錄任何作品"))
        assertFalse(regex.matches("作品合集 (12)"))
    }

    @Test
    fun domainProbeCoordinatorProbesMultipleHostsStrictlySerially() = runBlocking {
        val activeCount = AtomicInteger(0)
        val maxObservedConcurrent = AtomicInteger(0)
        val probedOrder = mutableListOf<String>()
        val selectedHost = mutableListOf<String>()
        val domains = listOf(
            OfficialDomain("getav.live", "官方1"),
            OfficialDomain("getav.co", "官方2"),
            OfficialDomain("getav.vip", "官方3"),
            OfficialDomain("getav.cc", "官方4"),
            OfficialDomain("getav.tv", "官方5")
        )
        val coordinator = DomainProbeCoordinator(
            getSelectionMode = { DomainSelectionMode.AUTO },
            getSelectionGeneration = { 1L },
            getOfficialDomains = { domains },
            getAllKnownHosts = { domains.map { it.host } },
            selectManualHost = { true },
            enableAutoModeAction = { 1L },
            updateOfficialDomainsAction = { it },
            applyAutoSelectedHostAction = { host, _ ->
                selectedHost.add(host)
                true
            },
            prober = { host ->
                val now = activeCount.incrementAndGet()
                maxObservedConcurrent.updateAndGet { prev -> maxOf(prev, now) }
                probedOrder.add(host)
                delay(20L)
                activeCount.decrementAndGet()
                DomainProbeResult(
                    host = host,
                    status = DomainProbeStatus.AVAILABLE,
                    latencyMs = if (host == "getav.vip") 15L else 80L
                )
            },
            scope = this,
            probeDispatcher = Dispatchers.Default
        )

        val job = coordinator.reprobeNow()
        assertNotNull(job)
        job!!.join()

        assertEquals(1, maxObservedConcurrent.get())
        assertEquals(domains.map { it.host }, probedOrder)
        assertEquals(listOf("getav.vip"), selectedHost)
    }

    @Test
    fun domainProbeRejectsHttp200BanPageAndStopsOnRateLimit() = runBlocking {
        // HTTP 200 封禁提示页即使包含 GetAV 字样与极低耗时，也绝不能判为 AVAILABLE
        val (banStatus, banLatency) = DomainProbe.classifyHttpResponse(
            statusCode = 200,
            cfMitigatedHeader = null,
            bodySample = """<html><title>GetAV</title><body>{"code":"IP_BANNED","error":"访问已被临时封禁"}</body></html>""",
            elapsedMs = 12L
        )
        assertEquals(DomainProbeStatus.RATE_LIMITED, banStatus)
        assertNull(banLatency)

        val (rateStatus, rateLatency) = DomainProbe.classifyHttpResponse(
            statusCode = 429,
            cfMitigatedHeader = null,
            bodySample = "Too Many Requests",
            elapsedMs = 10L
        )
        assertEquals(DomainProbeStatus.RATE_LIMITED, rateStatus)
        assertNull(rateLatency)

        // 选址必须跳过 RATE_LIMITED（哪怕延迟更低），只选真正的 AVAILABLE
        val selected = DomainProbe.selectFastestAvailable(
            officialOrder = listOf("banned.example", "ok.example"),
            results = mapOf(
                "banned.example" to DomainProbeResult("banned.example", DomainProbeStatus.RATE_LIMITED, 12L),
                "ok.example" to DomainProbeResult("ok.example", DomainProbeStatus.AVAILABLE, 100L)
            )
        )
        assertEquals("ok.example", selected)

        // 串行测速中第 1 个域名即遇限流，必须立即终止，不探测其余 4 个域名
        val probedHosts = mutableListOf<String>()
        val domains = listOf(
            OfficialDomain("d1.example", "1"),
            OfficialDomain("d2.example", "2"),
            OfficialDomain("d3.example", "3"),
            OfficialDomain("d4.example", "4"),
            OfficialDomain("d5.example", "5")
        )
        val coordinator = DomainProbeCoordinator(
            getSelectionMode = { DomainSelectionMode.AUTO },
            getSelectionGeneration = { 1L },
            getOfficialDomains = { domains },
            getAllKnownHosts = { domains.map { it.host } },
            selectManualHost = { true },
            enableAutoModeAction = { 1L },
            updateOfficialDomainsAction = { it },
            applyAutoSelectedHostAction = { _, _ -> true },
            prober = { host ->
                probedHosts.add(host)
                DomainProbeResult(host, DomainProbeStatus.RATE_LIMITED, null)
            },
            scope = this,
            probeDispatcher = Dispatchers.Default
        )
        coordinator.reprobeNow()!!.join()
        assertEquals(listOf("d1.example"), probedHosts)
        assertTrue(coordinator.notice.value.orEmpty().contains("受限"))
    }

    @Test
    fun playerCenterControlStateDistinguishesBufferingPausedPlayingAndEnded() {
        assertEquals(
            PlayerCenterControlState.BUFFERING,
            MediaPlaybackDecisions.resolveCenterControlState(
                playbackState = Player.STATE_BUFFERING,
                isPlaying = false,
                playWhenReady = true
            )
        )
        assertEquals(
            PlayerCenterControlState.PAUSED,
            MediaPlaybackDecisions.resolveCenterControlState(
                playbackState = Player.STATE_BUFFERING,
                isPlaying = false,
                playWhenReady = false
            )
        )
        assertEquals(
            PlayerCenterControlState.PLAYING,
            MediaPlaybackDecisions.resolveCenterControlState(
                playbackState = Player.STATE_READY,
                isPlaying = true,
                playWhenReady = true
            )
        )
        assertEquals(
            PlayerCenterControlState.ENDED,
            MediaPlaybackDecisions.resolveCenterControlState(
                playbackState = Player.STATE_ENDED,
                isPlaying = false,
                playWhenReady = true
            )
        )
    }

    @Test
    fun domainProbeLongBanPageBeyond512CharsStillClassifiedAsRateLimited() {
        for (padLen in listOf(504, 512, 1200, 4000)) {
            val body = "<html><title>GetAV</title><body>" + " ".repeat(padLen) + """{"code":"IP_BANNED"}</body></html>"""
            val (status200, latency200) = DomainProbe.classifyHttpResponse(200, null, body, 12L)
            assertEquals("HTTP 200 ban marker at pad=$padLen must be RATE_LIMITED", DomainProbeStatus.RATE_LIMITED, status200)
            assertNull(latency200)
            val (status403, latency403) = DomainProbe.classifyHttpResponse(403, null, body, 12L)
            assertEquals("HTTP 403 ban marker at pad=$padLen must be RATE_LIMITED", DomainProbeStatus.RATE_LIMITED, status403)
            assertNull(latency403)
        }
    }

    @Test
    fun domainProbeMidRoundRateLimitDoesNotSwitchHostOrKeepStaleFastest() = runBlocking {
        val domains = listOf(
            OfficialDomain("a.example", "A"),
            OfficialDomain("b.example", "B"),
            OfficialDomain("c.example", "C")
        )
        val switchedHosts = mutableListOf<String>()
        var round = 1
        val coordinator = DomainProbeCoordinator(
            getSelectionMode = { DomainSelectionMode.AUTO },
            getSelectionGeneration = { 1L },
            getOfficialDomains = { domains },
            getAllKnownHosts = { domains.map { it.host } },
            selectManualHost = { true },
            enableAutoModeAction = { 1L },
            updateOfficialDomainsAction = { it },
            applyAutoSelectedHostAction = { host, _ ->
                switchedHosts.add(host)
                true
            },
            prober = { host ->
                if (round == 1) {
                    val lat = when (host) {
                        "a.example" -> 80L
                        "b.example" -> 50L
                        else -> 5L
                    }
                    DomainProbeResult(host, DomainProbeStatus.AVAILABLE, lat)
                } else {
                    when (host) {
                        "a.example" -> DomainProbeResult(host, DomainProbeStatus.AVAILABLE, 80L)
                        else -> DomainProbeResult(host, DomainProbeStatus.RATE_LIMITED, null)
                    }
                }
            },
            scope = this,
            probeDispatcher = Dispatchers.Default
        )

        coordinator.reprobeNow()!!.join()
        assertEquals(listOf("c.example"), switchedHosts)
        assertTrue(coordinator.probeResults.value.containsKey("c.example"))

        round = 2
        coordinator.reprobeNow()!!.join()
        // 中途 B 受限：不得自动切回 A，且不能保留上轮未测到的 C(5ms) 结果
        assertEquals(listOf("c.example"), switchedHosts)
        assertFalse(coordinator.probeResults.value.containsKey("c.example"))
        assertEquals(DomainProbeStatus.RATE_LIMITED, coordinator.probeResults.value["b.example"]?.status)
    }

    @Test
    fun domainProbeCoordinatorSerializesOverlappingProbeRounds() = runBlocking {
        val activeCount = AtomicInteger(0)
        val maxObservedConcurrent = AtomicInteger(0)
        val domains = listOf(
            OfficialDomain("a.example", "A"),
            OfficialDomain("b.example", "B")
        )
        val coordinator = DomainProbeCoordinator(
            getSelectionMode = { DomainSelectionMode.AUTO },
            getSelectionGeneration = { 1L },
            getOfficialDomains = { domains },
            getAllKnownHosts = { domains.map { it.host } },
            selectManualHost = { true },
            enableAutoModeAction = { 1L },
            updateOfficialDomainsAction = { it },
            applyAutoSelectedHostAction = { _, _ -> true },
            prober = { host ->
                val now = activeCount.incrementAndGet()
                maxObservedConcurrent.updateAndGet { prev -> maxOf(prev, now) }
                try {
                    // 模拟不可即时中断的短暂阻塞，验证 probeMutex 阻止两轮测速重叠
                    Thread.sleep(60L)
                } finally {
                    activeCount.decrementAndGet()
                }
                DomainProbeResult(host, DomainProbeStatus.AVAILABLE, 30L)
            },
            scope = this,
            probeDispatcher = Dispatchers.IO
        )

        val job1 = coordinator.reprobeNow()!!
        delay(15L)
        val job2 = coordinator.reprobeNow()!!
        job1.join()
        job2.join()

        assertEquals(1, maxObservedConcurrent.get())
    }

    @Test
    fun domainProbeStartupColdFetchSharesProbeMutexWithSubsequentReprobe() = runBlocking {
        val activeCount = AtomicInteger(0)
        val maxObservedConcurrent = AtomicInteger(0)
        var cachedDomains = emptyList<OfficialDomain>()
        val fetchedDomains = listOf(
            OfficialDomain("s1.example", "1"),
            OfficialDomain("s2.example", "2")
        )
        val coordinator = DomainProbeCoordinator(
            getSelectionMode = { DomainSelectionMode.AUTO },
            getSelectionGeneration = { 1L },
            getOfficialDomains = { cachedDomains },
            getAllKnownHosts = { cachedDomains.map { it.host } },
            selectManualHost = { true },
            enableAutoModeAction = { 1L },
            updateOfficialDomainsAction = {
                cachedDomains = it
                it
            },
            applyAutoSelectedHostAction = { _, _ -> true },
            prober = { host ->
                val now = activeCount.incrementAndGet()
                maxObservedConcurrent.updateAndGet { prev -> maxOf(prev, now) }
                try {
                    Thread.sleep(50L)
                } finally {
                    activeCount.decrementAndGet()
                }
                DomainProbeResult(host, DomainProbeStatus.AVAILABLE, 25L)
            },
            directoryFetcher = {
                delay(15L)
                fetchedDomains
            },
            scope = this,
            probeDispatcher = Dispatchers.IO
        )

        val startupJob = coordinator.probeAtStartupIfAuto { true }!!
        delay(30L)
        val manualJob = coordinator.reprobeNow()
        startupJob.join()
        manualJob?.join()

        assertEquals(1, maxObservedConcurrent.get())
    }

    @Test
    fun listingPayloadDeserializesSsrMediaAndRateLimitErrorFlag() {
        val raw = """
            {
              "films": [],
              "detail": {
                "title": "JUQ-259 示例影片",
                "cover": "https://img.example.com/cover.jpg",
                "actors": [],
                "tags": [],
                "hasRelatedSection": true,
                "media": {
                  "url": "https://cdn.example.com/1080p/index.m3u8",
                  "masterPlaylist": "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-STREAM-INF:BANDWIDTH=450000,RESOLUTION=854x480,NAME=\"480p\"\nhttps://cdn.example.com/480p/index.m3u8\n",
                  "isHls": true,
                  "subtitles": [
                    {
                      "url": "https://sub.example.com/refined/zh.vtt",
                      "label": "AI 精校中字",
                      "lang": "zh"
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val payload = json.decodeFromString<ListingPayload>(raw)
        val media = payload.detail?.media
        assertNotNull("SSR detail.media should deserialize", media)
        assertEquals("https://cdn.example.com/1080p/index.m3u8", media!!.url)
        assertTrue(media.masterPlaylist.orEmpty().startsWith("#EXTM3U"))
        assertTrue(media.isHls)
        assertEquals(1, media.subtitles.size)
        assertEquals("AI 精校中字", media.subtitles[0].label)

        assertTrue(CatalogState.Error("限流", isRateLimited = true).isRateLimited)
        assertFalse(CatalogState.Error("普通错误").isRateLimited)
    }

    @Test
    fun multiChannelPoolUsesFourIndependentConnectionPoolsAndStreamingPrefetchWorks() {
        val clients = MultiChannelOkHttpPool.channels
        assertEquals(4, clients.size)
        val distinctPools = clients.map { System.identityHashCode(it.connectionPool) }.toSet()
        val distinctDispatchers = clients.map { System.identityHashCode(it.dispatcher) }.toSet()
        assertEquals("4 channels must use 4 independent ConnectionPools", 4, distinctPools.size)
        assertEquals("4 channels must use 4 independent Dispatchers", 4, distinctDispatchers.size)

        val manifest = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXTINF:6.000,
            seg_000.woff2
            #EXTINF:6.000,
            /cdn/seg_001.woff2
            #EXTINF:6.000,
            https://other.cdn.example/seg_002.woff2
        """.trimIndent()
        val segments = HlsManifestParser.extractSegments(manifest, "https://static.worldstatic.com/hls/v1/index.txt")
        assertEquals(
            listOf(
                "https://static.worldstatic.com/hls/v1/seg_000.woff2",
                "https://static.worldstatic.com/cdn/seg_001.woff2",
                "https://other.cdn.example/seg_002.woff2"
            ),
            segments.map { it.url }
        )
        // 验证断点续播按 #EXTINF 时长精准定位目标分片（且 .key 不会混入分片列表）
        assertEquals(0, HlsManifestParser.findSegmentIndexForTime(segments, 0.0))
        assertEquals(0, HlsManifestParser.findSegmentIndexForTime(segments, 5.9))
        assertEquals(1, HlsManifestParser.findSegmentIndexForTime(segments, 6.1))
        assertEquals(2, HlsManifestParser.findSegmentIndexForTime(segments, 13.5))
        assertEquals(2, HlsManifestParser.findSegmentIndexForTime(segments, 999.0))

        // 验证边下边吐流式交接：writer 尚未完成时 reader 就能立刻读到已写入的首批字节
        val buffer = StreamingSegmentBuffer(maxCacheBytes = 1024)
        buffer.onResponseHeaders(200, "OK", mapOf("Content-Type" to listOf("video/mp2t")), 10L)
        buffer.appendChunk("hello".toByteArray(), 5)
        val cursor = buffer.openCursor()
        val firstRead = ByteArray(16)
        val n1 = cursor.read(firstRead, 0, firstRead.size) { false }
        assertEquals(5, n1)
        assertEquals("hello", String(firstRead, 0, n1))
        assertFalse(buffer.isFinished())

        buffer.appendChunk("world".toByteArray(), 5)
        buffer.markCompleted()
        val n2 = cursor.read(firstRead, 0, firstRead.size) { false }
        assertEquals(5, n2)
        assertEquals("world", String(firstRead, 0, n2))
        assertEquals(C.RESULT_END_OF_INPUT, cursor.read(firstRead, 0, firstRead.size) { false })

        val cached = buffer.snapshotForCache()
        assertNotNull(cached)
        assertEquals("helloworld", String(cached!!.data))
    }

    @Test
    fun catalogAndFilmMediaJsIncludeRscEscapedFastPath() {
        val catalogFile = listOf(
            File("src/main/assets/Catalog.js"),
            File("app/src/main/assets/Catalog.js")
        ).firstOrNull { it.isFile }
        val filmMediaFile = listOf(
            File("src/main/assets/FilmMedia.js"),
            File("app/src/main/assets/FilmMedia.js")
        ).firstOrNull { it.isFile }
        assertNotNull(catalogFile)
        assertNotNull(filmMediaFile)
        val catalogJs = catalogFile!!.readText()
        val filmMediaJs = filmMediaFile!!.readText()
        assertTrue(catalogJs.contains("function extractJsonArrayAt(text, openBracketIndex, rscEscaped)"))
        assertTrue(catalogJs.contains("function extractSsrMedia()"))
        assertTrue(catalogJs.contains("media: ssrMedia"))
        assertTrue(filmMediaJs.contains("function extractJsonArrayAt(text, openBracketIndex, rscEscaped)"))
        assertTrue(filmMediaJs.contains("parseVideoSourcesFromScripts()"))
    }

    @Test
    fun multiChannelSlowSlotCooldownRoutesAwayFromDegradedChannel() {
        MultiChannelOkHttpPool.resetSlowCooldownsForTest()
        try {
            val client0Before = MultiChannelOkHttpPool.clientAt(0)
            MultiChannelOkHttpPool.markSlotSlow(0, cooldownMs = 60_000L)
            val client0After = MultiChannelOkHttpPool.clientAt(0)
            assertTrue(
                "markSlotSlow must recycle slot OkHttpClient & ConnectionPool",
                client0Before !== client0After && client0Before.connectionPool !== client0After.connectionPool
            )
            // 同一冷却窗口内重复触发不得反复重建连接池
            MultiChannelOkHttpPool.markSlotSlow(0, cooldownMs = 60_000L)
            assertTrue(client0After === MultiChannelOkHttpPool.clientAt(0))

            MultiChannelOkHttpPool.markSlotSlow(1, cooldownMs = 60_000L)
            MultiChannelOkHttpPool.markSlotSlow(2, cooldownMs = 60_000L)
            repeat(6) {
                assertEquals(3, MultiChannelOkHttpPool.nextChannelIndex())
            }
            // 排除唯一健康通道时，退回选择冷却中的其他通道而非抛错
            val fallback = MultiChannelOkHttpPool.nextChannelIndex(excluding = 3)
            assertTrue(fallback in 0..2)
        } finally {
            MultiChannelOkHttpPool.resetSlowCooldownsForTest()
        }
    }

    @Test
    fun hlsManifestParserBinarySearchHandlesVariableExtinfDurations() {
        val manifest = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXTINF:5.96,
            seg_0.ts
            #EXTINF:6.04,
            seg_1.ts
            #EXTINF:5.87,
            seg_2.ts
            #EXTINF:6.13,
            seg_3.ts
            #EXTINF:4.00,
            seg_4.ts
            #EXTINF:8.00,
            seg_5.ts
        """.trimIndent()
        val segments = HlsManifestParser.extractSegments(manifest, "https://cdn.example.com/hls/index.m3u8")
        assertEquals(6, segments.size)
        assertEquals(0, HlsManifestParser.findSegmentIndexForTime(segments, -1.0))
        assertEquals(0, HlsManifestParser.findSegmentIndexForTime(segments, 0.0))
        assertEquals(0, HlsManifestParser.findSegmentIndexForTime(segments, 5.95))
        assertEquals(1, HlsManifestParser.findSegmentIndexForTime(segments, 5.96))
        assertEquals(1, HlsManifestParser.findSegmentIndexForTime(segments, 11.99))
        assertEquals(2, HlsManifestParser.findSegmentIndexForTime(segments, 12.0))
        assertEquals(3, HlsManifestParser.findSegmentIndexForTime(segments, 17.87))
        assertEquals(4, HlsManifestParser.findSegmentIndexForTime(segments, 24.0))
        assertEquals(5, HlsManifestParser.findSegmentIndexForTime(segments, 28.0))
        assertEquals(5, HlsManifestParser.findSegmentIndexForTime(segments, 35.99))
        assertEquals(5, HlsManifestParser.findSegmentIndexForTime(segments, 100.0))
    }

    @Test
    fun videoDiskCacheStripsVolatileParamsAndPersistsManifestAndSegments() {
        val k1 = VideoDiskCache.cacheKey("https://static.worldstatic.com/hls/v1/seg_01.woff2?token=abc&expires=123")
        val k2 = VideoDiskCache.cacheKey("https://static.worldstatic.com/hls/v1/seg_01.woff2?token=xyz&expires=999")
        assertEquals("Volatile auth params must map to the same cache key", k1, k2)

        val tempDir = Files.createTempDirectory("getav-video-cache-test").toFile()
        try {
            val cache = VideoDiskCache(cacheDir = tempDir, maxDiskBytes = 1024L)
            val manifestUrl = "https://static.worldstatic.com/hls/v1/index.txt"
            val manifestBytes = "#EXTM3U\n#EXTINF:6.0,\nseg_0.woff2\n".toByteArray()
            cache.writeManifestAsync(manifestUrl, manifestBytes)
            cache.flushForTest()
            assertEquals(String(manifestBytes), String(cache.readManifest(manifestUrl)!!))

            val segUrl1 = "https://static.worldstatic.com/hls/v1/seg_0.woff2"
            val segUrl2 = "https://static.worldstatic.com/hls/v1/seg_1.woff2"
            assertFalse(cache.hasSegment(segUrl1))
            cache.writeSegmentAsync(segUrl1, ByteArray(700) { 1 })
            cache.flushForTest()
            assertTrue(cache.hasSegment(segUrl1))
            assertEquals(700, cache.readSegment(segUrl1)?.size)

            // 验证 invalidateManifest 在 IO 线程串行执行并立刻使旧签名播放列表失效
            cache.invalidateManifest(manifestUrl)
            cache.flushForTest()
            assertNull(cache.readManifest(manifestUrl))

            // 验证主站域名防护不区分 http/https 协议
            assertTrue(SiteRules.isMainSiteHost("http://getav.live/zh", listOf("getav.live")))
            assertTrue(SiteRules.isMainSiteHost("https://getav.live/zh", listOf("getav.live")))
            assertFalse(SiteRules.isMainSiteHost("https://static.worldstatic.com/a.ts", listOf("getav.live")))

            Thread.sleep(20L)
            cache.writeSegmentAsync(segUrl2, ByteArray(700) { 2 })
            cache.flushForTest()
            cache.trimNow()
            assertNotNull("Newer segment must survive LRU trim", cache.readSegment(segUrl2))
            assertTrue("totalSizeBytes should reflect persisted files", cache.totalSizeBytes() >= 700L)
            cache.clearAll()
            assertEquals(0L, cache.totalSizeBytes())
            assertFalse(cache.hasSegment(segUrl2))
            assertNull(cache.readSegment(segUrl2))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun rapidSkipCoalescingAccumulatesAndClampsToTimelineBounds() {
        var pending: Double? = null
        // 模拟在 120s 处连续双击快进 5 次（每次 +10s），每次必须在累计目标上递增而非被旧 currentPosition 覆盖
        repeat(5) {
            pending = MediaPlaybackDecisions.computeCoalescedSkipTarget(
                pendingTargetSec = pending,
                currentPositionSec = 120.0,
                deltaSeconds = 10,
                minSec = 0.0,
                maxSec = 3600.0
            )
        }
        assertEquals(170.0, pending!!, 0.001)

        // 验证边界截断（下限 0，上限总时长）
        assertEquals(
            0.0,
            MediaPlaybackDecisions.computeCoalescedSkipTarget(null, 5.0, -10, 0.0, 3600.0),
            0.001
        )
        assertEquals(
            3600.0,
            MediaPlaybackDecisions.computeCoalescedSkipTarget(3595.0, 120.0, 10, 0.0, 3600.0),
            0.001
        )
    }

    @Test
    fun offlineDownloadRulesParsesVariantsAndRewritesHlsPlaylist() {
        val master = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-STREAM-INF:BANDWIDTH=180000,RESOLUTION=426x240,NAME="240p"
            https://cdn.example.com/240p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=450000,RESOLUTION=854x480,NAME="480p"
            https://cdn.example.com/480p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1400000,RESOLUTION=1920x1080,NAME="1080p"
            https://cdn.example.com/1080p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=3840x2160,NAME="4K"
            https://cdn.example.com/4k/index.m3u8
        """.trimIndent()
        val variants = OfflineDownloadRules.parseSelectableVariants(master, null)
        // 默认过滤 240p，按清晰度降序排列
        assertEquals(listOf(2160, 1080, 480), variants.map { it.height })
        assertEquals("4K", variants[0].label)
        assertEquals("4K", variants[0].shortLabel)

        val mediaPlaylist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXT-X-KEY:METHOD=AES-128,URI="enc/key.bin",IV=0x1234
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:6.000,
            seg_0.ts
            #EXTINF:6.000,
            /abs/seg_1.ts
        """.trimIndent()
        val rewritten = OfflineDownloadRules.parseAndRewritePlaylist(
            mediaPlaylist,
            "https://cdn.example.com/hls/1080p/index.m3u8"
        )
        assertEquals(1, rewritten.keyAssets.size)
        assertEquals("key.bin", rewritten.keyAssets[0].fileName)
        assertEquals("https://cdn.example.com/hls/1080p/enc/key.bin", rewritten.keyAssets[0].remoteUrl)
        assertEquals(1, rewritten.mapAssets.size)
        assertEquals("init-0.mp4", rewritten.mapAssets[0].fileName)
        assertEquals("https://cdn.example.com/hls/1080p/init.mp4", rewritten.mapAssets[0].remoteUrl)
        assertEquals(
            listOf(
                "https://cdn.example.com/hls/1080p/seg_0.ts",
                "https://cdn.example.com/abs/seg_1.ts"
            ),
            rewritten.segmentUrls
        )
        assertTrue(rewritten.localM3u8.contains("""URI="key.bin""""))
        assertTrue(rewritten.localM3u8.contains("""URI="init-0.mp4""""))
        assertTrue(rewritten.localM3u8.contains("seg-0.ts"))
        assertTrue(rewritten.localM3u8.contains("seg-1.ts"))
    }

    @Test
    fun offlineDownloadManagerPersistsReusesDiskCacheResumesAndDeletes() = runBlocking {
        val tempRoot = Files.createTempDirectory("getav-offline-test").toFile()
        val diskCacheDir = File(tempRoot, "video-cache")
        val offlineDir = File(tempRoot, "offline-movies")
        try {
            val diskCache = VideoDiskCache(cacheDir = diskCacheDir, maxDiskBytes = 1024L * 1024L)
            val seg0Url = "https://cdn.example.com/hls/seg_0.ts"
            val seg1Url = "https://cdn.example.com/hls/seg_1.ts"
            val keyUrl = "https://cdn.example.com/hls/key.bin"
            val playlistUrl = "https://cdn.example.com/hls/index.m3u8"
            val subUrl = "https://cdn.example.com/sub/zh.vtt"

            // 预埋 seg_0 到临时播放缓存，验证离线下载自动 0 流量复用而不发网络请求
            diskCache.writeSegmentAsync(seg0Url, "cached-seg-0".toByteArray())
            diskCache.flushForTest()

            val fetchedUrls = Collections.synchronizedList(mutableListOf<String>())
            var failSeg1Once = true
            val playlistBody = """
                #EXTM3U
                #EXT-X-VERSION:3
                #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
                #EXTINF:6.0,
                seg_0.ts
                #EXTINF:6.0,
                seg_1.ts
            """.trimIndent().toByteArray()

            val manager = OfflineDownloadManager(
                rootDir = offlineDir,
                diskCache = diskCache,
                defaultUserAgentProvider = { "TestUA" },
                cookieProvider = { null },
                bytesFetcher = { url, _ ->
                    fetchedUrls.add(url)
                    when (url) {
                        playlistUrl -> FetchedOfflineBytes(playlistBody, url)
                        keyUrl -> FetchedOfflineBytes(ByteArray(16) { 7 }, url)
                        subUrl -> FetchedOfflineBytes("WEBVTT\n\n00:00:00.000 --> 00:00:02.000\n你好\n".toByteArray(), url)
                        seg1Url -> {
                            if (failSeg1Once) {
                                failSeg1Once = false
                                throw IOException("Simulated transient CDN failure")
                            }
                            FetchedOfflineBytes("network-seg-1".toByteArray(), url)
                        }
                        else -> throw IOException("Unexpected url $url")
                    }
                }
            )

            val film = Film(
                url = "https://getav.vip/movies/abw-123",
                title = "ABW-123 离线测试影片"
            )
            val variant = OfflineQualityVariant(
                url = playlistUrl,
                label = "1080p",
                shortLabel = "1080p",
                height = 1080,
                bandwidth = 1_400_000
            )
            val source = FilmSource(
                url = playlistUrl,
                page = film.url,
                userAgent = "TestUA",
                isHls = true
            )
            manager.startDownload(film, variant, source, SubtitleTrack(subUrl, "AI 精校中字", "zh"))
            manager.awaitJobForTest(film.libraryKey)

            // 第一次 seg_1 失败后应进入 FAILED，且 seg_0 未走网络（直接复用磁盘缓存）
            val failedRec = manager.recordFor(film)
            assertNotNull(failedRec)
            assertEquals(OfflineDownloadStatus.FAILED, failedRec!!.status)
            assertFalse("seg_0 must be reused from VideoDiskCache without network fetch", fetchedUrls.contains(seg0Url))

            // 断点续传：恢复下载后只需补下 seg_1，最终 COMPLETED 且本地文件齐全
            manager.resume(film.libraryKey)
            manager.awaitJobForTest(film.libraryKey)

            val doneRec = manager.completedRecord(film.libraryKey)
            assertNotNull("Completed offline record must exist", doneRec)
            assertEquals(2, doneRec!!.completedSegments)
            assertEquals(2, doneRec.totalSegments)
            assertTrue(doneRec.hasSubtitle)
            val movieDir = manager.movieDirectory(doneRec)
            assertTrue(File(movieDir, "index.m3u8").isFile)
            assertTrue(File(movieDir, "key.bin").isFile)
            assertTrue(File(movieDir, "subtitle.vtt").isFile)
            assertEquals("cached-seg-0", File(movieDir, "seg-0.ts").readText())
            assertEquals("network-seg-1", File(movieDir, "seg-1.ts").readText())

            // 校验冷重启恢复：若落盘时仍处于 DOWNLOADING，重启加载后必须自动归一化为 PAUSED 以便续传
            val interruptedFilm = Film(
                url = "https://getav.vip/movies/abw-999",
                title = "ABW-999 中断恢复测试"
            )
            val interruptedManager = OfflineDownloadManager(
                rootDir = offlineDir,
                diskCache = diskCache,
                defaultUserAgentProvider = { "TestUA" },
                cookieProvider = { null },
                bytesFetcher = { url, _ ->
                    if (url == playlistUrl) {
                        FetchedOfflineBytes(playlistBody, url)
                    } else {
                        delay(5_000L)
                        FetchedOfflineBytes("slow".toByteArray(), url)
                    }
                }
            )
            interruptedManager.startDownload(interruptedFilm, variant, source, null)
            delay(50L)
            interruptedManager.pause(interruptedFilm.libraryKey)
            assertEquals(OfflineDownloadStatus.PAUSED, interruptedManager.recordFor(interruptedFilm)?.status)

            // 模拟进程被杀后冷启动重新读取 index.json（含残留 DOWNLOADING 状态）
            val rawIndex = File(offlineDir, "index.json").readText()
                .replace("\"PAUSED\"", "\"DOWNLOADING\"")
            File(offlineDir, "index.json").writeText(rawIndex)
            val reloadedManager = OfflineDownloadManager(
                rootDir = offlineDir,
                diskCache = diskCache,
                defaultUserAgentProvider = { "TestUA" },
                cookieProvider = { null },
                bytesFetcher = { _, _ -> throw IOException("unused") }
            )
            assertEquals(OfflineDownloadStatus.PAUSED, reloadedManager.recordFor(interruptedFilm)?.status)

            // 校验在 Manifest 拉取阶段失败后，依赖启动断点计划依然可以 resume() 恢复并完成下载
            var failManifestOnce = true
            val manifestRetryFilm = Film(
                url = "https://getav.vip/movies/abw-777",
                title = "ABW-777 Manifest 断点恢复测试"
            )
            val manifestRetryManager = OfflineDownloadManager(
                rootDir = offlineDir,
                diskCache = diskCache,
                defaultUserAgentProvider = { "TestUA" },
                cookieProvider = { null },
                bytesFetcher = { url, _ ->
                    when (url) {
                        playlistUrl -> {
                            if (failManifestOnce) {
                                failManifestOnce = false
                                throw IOException("Initial manifest timeout")
                            }
                            FetchedOfflineBytes(playlistBody, url)
                        }
                        keyUrl -> FetchedOfflineBytes(ByteArray(16) { 7 }, url)
                        seg1Url -> FetchedOfflineBytes("network-seg-1".toByteArray(), url)
                        else -> throw IOException("Unexpected url $url")
                    }
                }
            )
            manifestRetryManager.startDownload(manifestRetryFilm, variant, source, null)
            manifestRetryManager.awaitJobForTest(manifestRetryFilm.libraryKey)
            assertEquals(OfflineDownloadStatus.FAILED, manifestRetryManager.recordFor(manifestRetryFilm)?.status)
            manifestRetryManager.resume(manifestRetryFilm.libraryKey)
            manifestRetryManager.awaitJobForTest(manifestRetryFilm.libraryKey)
            assertNotNull(manifestRetryManager.completedRecord(manifestRetryFilm.libraryKey))

            // 校验 startDownload 后立刻 pause 再 resume 仍能保留启动断点计划并完整完成，随后 delete 不留孤儿目录
            val instantPauseFilm = Film(
                url = "https://getav.vip/movies/abw-888",
                title = "ABW-888 瞬时暂停恢复测试"
            )
            val instantPauseDir = File(offlineDir, OfflineDownloadRules.folderNameFor(instantPauseFilm.libraryKey))
            manifestRetryManager.startDownload(instantPauseFilm, variant, source, null)
            manifestRetryManager.pause(instantPauseFilm.libraryKey)
            manifestRetryManager.awaitJobForTest(instantPauseFilm.libraryKey)
            assertEquals(OfflineDownloadStatus.PAUSED, manifestRetryManager.recordFor(instantPauseFilm)?.status)
            manifestRetryManager.resume(instantPauseFilm.libraryKey)
            manifestRetryManager.awaitJobForTest(instantPauseFilm.libraryKey)
            assertNotNull(manifestRetryManager.completedRecord(instantPauseFilm.libraryKey))

            // 删除后目录与索引一并清空
            manifestRetryManager.delete(film.libraryKey)
            manifestRetryManager.awaitDeletionForTest(film.libraryKey)
            assertNull(manifestRetryManager.recordFor(film))
            manifestRetryManager.delete(interruptedFilm.libraryKey)
            manifestRetryManager.awaitDeletionForTest(interruptedFilm.libraryKey)
            assertNull(manifestRetryManager.recordFor(interruptedFilm))
            manifestRetryManager.delete(manifestRetryFilm.libraryKey)
            manifestRetryManager.awaitDeletionForTest(manifestRetryFilm.libraryKey)
            assertNull(manifestRetryManager.recordFor(manifestRetryFilm))
            manifestRetryManager.delete(instantPauseFilm.libraryKey)
            manifestRetryManager.awaitDeletionForTest(instantPauseFilm.libraryKey)
            assertNull(manifestRetryManager.recordFor(instantPauseFilm))
            assertFalse("Deleted movie folder must not leave orphaned files", instantPauseDir.exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun streamingSegmentBufferEnforcesMemoryCapAndReleasesConsumedChunks() = runBlocking {
        // 1. 未挂载状态下写入超过上限的数据必须立刻拒收，常驻内存绝不突破上限
        val unattachedBuf = StreamingSegmentBuffer(maxCacheBytes = 256 * 1024)
        val chunk64k = ByteArray(64 * 1024) { 3 }
        repeat(4) {
            assertTrue(unattachedBuf.appendChunk(chunk64k, chunk64k.size, isAttached = { false }))
        }
        assertFalse(unattachedBuf.appendChunk(chunk64k, chunk64k.size, isAttached = { false }))
        assertTrue(
            "Unattached buffer must not exceed maxCacheBytes",
            unattachedBuf.retainedBytesForTest() <= 256 * 1024
        )

        // 2. 已挂载流式传输 4 MiB 通过 256 KiB 上限缓冲区：读完即释放，峰值常驻严格受控且字节完整
        val streamBuf = StreamingSegmentBuffer(maxCacheBytes = 256 * 1024)
        streamBuf.onResponseHeaders(200, "OK", emptyMap(), 4L * 1024L * 1024L)
        val cursor = streamBuf.openCursor()
        var peakRetained = 0
        val writer = launch(Dispatchers.IO) {
            repeat(64) { idx ->
                val block = ByteArray(64 * 1024) { (idx and 0x7F).toByte() }
                streamBuf.appendChunk(block, block.size, isAttached = { true })
                peakRetained = maxOf(peakRetained, streamBuf.retainedBytesForTest())
            }
            streamBuf.markCompleted()
        }
        val readBuf = ByteArray(32 * 1024)
        var totalRead = 0
        while (true) {
            val n = cursor.read(readBuf, 0, readBuf.size) { false }
            if (n == C.RESULT_END_OF_INPUT) break
            totalRead += n
        }
        writer.join()
        assertEquals(4 * 1024 * 1024, totalRead)
        assertTrue(
            "Streaming buffer retained bytes must stay bounded (peak=$peakRetained)",
            peakRetained <= 256 * 1024
        )
        assertEquals(0, streamBuf.retainedBytesForTest())
        assertNull("Oversized segment must not snapshot into RAM cache", streamBuf.snapshotForCache())
    }

    @OptIn(UnstableApi::class)
    @Test
    fun multiChannelLoaderStopsPrefetchRetryLoopsReportsNetworkFlagsAndHandlesHttp200Range() = runBlocking {
        val counts = ConcurrentHashMap<String, AtomicInteger>()
        val server = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val baseUrl = "http://127.0.0.1:$port"
        val rangePayload = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toByteArray()
        val manifestBody = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXTINF:6.0,
            $baseUrl/seg0.ts
            #EXTINF:6.0,
            $baseUrl/seg404.ts
            #EXTINF:6.0,
            $baseUrl/segBig.ts
            #EXTINF:6.0,
            $baseUrl/seg500.ts
        """.trimIndent().toByteArray()

        val serverJob = launch(Dispatchers.IO) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                launch(Dispatchers.IO) {
                    socket.use { sock ->
                        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                        val requestLine = reader.readLine() ?: return@use
                        while (true) {
                            val h = reader.readLine() ?: break
                            if (h.isEmpty()) break
                        }
                        val path = requestLine.split(" ").getOrNull(1).orEmpty()
                        counts.computeIfAbsent(path) { AtomicInteger(0) }.incrementAndGet()
                        val out = sock.getOutputStream()
                        fun send(status: String, declaredLen: Long, body: ByteArray) {
                            val hdr = "HTTP/1.1 $status\r\nContent-Length: $declaredLen\r\nConnection: close\r\n\r\n"
                            out.write(hdr.toByteArray(Charsets.US_ASCII))
                            if (body.isNotEmpty()) out.write(body)
                            out.flush()
                        }
                        when (path) {
                            "/index.m3u8" -> send("200 OK", manifestBody.size.toLong(), manifestBody)
                            "/seg0.ts" -> {
                                val data = "segment-zero-ok".toByteArray()
                                send("200 OK", data.size.toLong(), data)
                            }
                            "/seg404.ts" -> send("404 Not Found", 0L, ByteArray(0))
                            "/seg500.ts" -> send("500 Internal Server Error", 0L, ByteArray(0))
                            "/segBig.ts" -> send("200 OK", 9L * 1024L * 1024L, ByteArray(0))
                            "/range200.mp4" -> send("200 OK", rangePayload.size.toLong(), rangePayload)
                            else -> send("404 Not Found", 0L, ByteArray(0))
                        }
                    }
                }
            }
        }

        val source = FilmSource(
            url = "$baseUrl/index.m3u8",
            page = "https://example.invalid/watch",
            userAgent = "TestUA",
            isHls = true,
            masterPlaylist = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1400000,RESOLUTION=1920x1080\n$baseUrl/index.m3u8\n"
        )
        val loader = MultiChannelMediaLoader(
            filmSource = source,
            syntheticMasterUrl = "https://getav-master.invalid/master.m3u8",
            enablePrefetch = true,
            diskCache = null,
            cookieProvider = { null }
        )
        try {
            val networkFlags = Collections.synchronizedList(mutableListOf<Boolean>())

            // 1. 合成主播放列表与 Manifest 缓存命中必须上报 isNetwork = false
            val ds = loader.createTestDataSource()
            ds.transferIsNetworkLogForTest = networkFlags
            ds.openUrlForTest("https://getav-master.invalid/master.m3u8")
            ds.close()
            ds.openUrlForTest("$baseUrl/index.m3u8")
            ds.close()
            assertEquals(listOf(false, false), networkFlags)

            // 2. 直连读取 seg0（上报 isNetwork = true），随后触发预取 seg404 / segBig；等待 450ms 验证均仅请求 1 次不死循环
            val segBuf = ByteArray(64)
            ds.openUrlForTest("$baseUrl/seg0.ts")
            val n0 = ds.read(segBuf, 0, segBuf.size)
            assertEquals("segment-zero-ok", String(segBuf, 0, n0))
            assertEquals(C.RESULT_END_OF_INPUT, ds.read(segBuf, 0, segBuf.size))
            ds.close()
            assertEquals(true, networkFlags.last())

            delay(450L)
            assertEquals("404 prefetch must not loop", 1, counts["/seg404.ts"]?.get() ?: 0)
            assertEquals("Oversize 9MiB prefetch must not loop", 1, counts["/segBig.ts"]?.get() ?: 0)

            // 2b. 连续 4 次快进定位到已跳过的 404 分片（7s）与 9 MiB 大分片（13s），绝不再重复触发后台预热
            repeat(4) {
                loader.prepareForSeek(7.0)
                loader.prepareForSeek(13.0)
            }
            delay(250L)
            assertEquals("Repeated seek to 404 segment must stay skipped", 1, counts["/seg404.ts"]?.get() ?: 0)
            assertEquals("Repeated seek to 9MiB segment must stay skipped", 1, counts["/segBig.ts"]?.get() ?: 0)

            // 3. 校验忽略 Range 返回 HTTP 200 时，正确跳过 position=10 并按 length=6 截断读取
            val rangeLen = ds.openUrlForTest("$baseUrl/range200.mp4", position = 10L, length = 6L)
            assertEquals(6L, rangeLen)
            val sliceBuf = ByteArray(32)
            val readTotal = ds.read(sliceBuf, 0, sliceBuf.size)
            assertEquals(6, readTotal)
            assertEquals("ABCDEF", String(sliceBuf, 0, readTotal))
            assertEquals(C.RESULT_END_OF_INPUT, ds.read(sliceBuf, 0, sliceBuf.size))
            ds.close()
        } finally {
            loader.release()
            runCatching { server.close() }
            serverJob.cancel()
        }
    }

    @OptIn(UnstableApi::class)
    @Test
    fun crossQualitySeekCancelsAbandonedPrefetchAndPrefetchSamplesRealNetworkBytes() = runBlocking {
        val hi1Started = AtomicBoolean(false)
        val hi1CompletedFullWrite = AtomicBoolean(false)
        val server = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val baseUrl = "http://127.0.0.1:$port"

        val hiManifest = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXTINF:6.0,
            $baseUrl/hi0.ts
            #EXTINF:6.0,
            $baseUrl/hi1.ts
        """.trimIndent().toByteArray()
        val loManifest = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXTINF:6.0,
            $baseUrl/lo0.ts
            #EXTINF:6.0,
            $baseUrl/lo1.ts
            #EXTINF:6.0,
            $baseUrl/lo2.ts
        """.trimIndent().toByteArray()

        val serverJob = launch(Dispatchers.IO) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                launch(Dispatchers.IO) {
                    socket.use { sock ->
                        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                        val requestLine = reader.readLine() ?: return@use
                        while (true) {
                            val h = reader.readLine() ?: break
                            if (h.isEmpty()) break
                        }
                        val path = requestLine.split(" ").getOrNull(1).orEmpty()
                        val out = sock.getOutputStream()
                        fun send(body: ByteArray) {
                            val hdr = "HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                            out.write(hdr.toByteArray(Charsets.US_ASCII))
                            out.write(body)
                            out.flush()
                        }
                        when (path) {
                            "/hi.m3u8" -> send(hiManifest)
                            "/lo.m3u8" -> send(loManifest)
                            "/hi0.ts" -> send("hi-zero".toByteArray())
                            "/lo0.ts" -> send("lo-zero".toByteArray())
                            "/lo1.ts" -> send("lo-one-ok".toByteArray())
                            "/lo2.ts" -> send(ByteArray(32_768) { 5 })
                            "/hi1.ts" -> {
                                hi1Started.set(true)
                                val chunk = ByteArray(4096) { 9 }
                                val totalLen = chunk.size * 20
                                val hdr = "HTTP/1.1 200 OK\r\nContent-Length: $totalLen\r\nConnection: close\r\n\r\n"
                                runCatching {
                                    out.write(hdr.toByteArray(Charsets.US_ASCII))
                                    out.flush()
                                    repeat(20) {
                                        Thread.sleep(40L)
                                        out.write(chunk)
                                        out.flush()
                                    }
                                    hi1CompletedFullWrite.set(true)
                                }
                            }
                        }
                    }
                }
            }
        }

        val source = FilmSource(
            url = "$baseUrl/hi.m3u8",
            page = "https://example.invalid/watch",
            userAgent = "TestUA",
            isHls = true,
            masterPlaylist = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=5500000,RESOLUTION=1920x1080\n$baseUrl/hi.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=1100000,RESOLUTION=854x480\n$baseUrl/lo.m3u8\n"
        )
        val sampledPrefetches = ConcurrentHashMap<String, Long>()
        val loader = MultiChannelMediaLoader(
            filmSource = source,
            syntheticMasterUrl = "https://getav-master.invalid/master.m3u8",
            enablePrefetch = true,
            diskCache = null,
            cookieProvider = { null }
        )
        loader.onPrefetchNetworkSampleForTest = { url, bytes -> sampledPrefetches[url] = bytes }
        try {
            val ds = loader.createTestDataSource()
            // 索引高低清两个播放列表，并先读取 hi0（建立 hi 为当前播放画质）
            ds.openUrlForTest("$baseUrl/lo.m3u8")
            ds.close()
            ds.openUrlForTest("$baseUrl/hi.m3u8")
            ds.close()
            ds.openUrlForTest("$baseUrl/hi0.ts")
            val buf = ByteArray(128)
            while (ds.read(buf, 0, buf.size) != C.RESULT_END_OF_INPUT) {}
            ds.close()

            // 快进到 7s（按旧画质 hi 启动慢速 hi1 预热）
            loader.prepareForSeek(7.0)
            var waited = 0
            while (!hi1Started.get() && waited < 1000) {
                delay(20L)
                waited += 20
            }
            assertTrue("hi1 seek prewarm should have started", hi1Started.get())

            // 前台 Auto ABR 切到低清拉 lo1.ts：必须立刻取消废弃的高清 hi1 预热，不再继续完整下载
            ds.openUrlForTest("$baseUrl/lo1.ts")
            val nLo = ds.read(buf, 0, buf.size)
            assertEquals("lo-one-ok", String(buf, 0, nLo))
            assertEquals(C.RESULT_END_OF_INPUT, ds.read(buf, 0, buf.size))
            ds.close()

            delay(350L)
            assertFalse("Abandoned hi1 prefetch must be cancelled on cross-quality seek", hi1CompletedFullWrite.get())
            // lo1 下完后触发 lo2 预取，应记录到真实网络预取字节采样（32 KiB）
            assertEquals(32_768L, sampledPrefetches["$baseUrl/lo2.ts"])
        } finally {
            loader.release()
            runCatching { server.close() }
            serverJob.cancel()
        }
    }

    @Test
    fun catalogAndFilmMediaJsDeclareCalibratedHighBitrates() {
        val catalogFile = listOf(
            File("src/main/assets/Catalog.js"),
            File("app/src/main/assets/Catalog.js")
        ).first { it.isFile }
        val filmMediaFile = listOf(
            File("src/main/assets/FilmMedia.js"),
            File("app/src/main/assets/FilmMedia.js")
        ).first { it.isFile }
        for (js in listOf(catalogFile.readText(), filmMediaFile.readText())) {
            assertTrue(js.contains("bandwidth: 12000000"))
            assertTrue(js.contains("bandwidth: 5500000"))
            assertTrue(js.contains("bandwidth: 2400000"))
            assertTrue(js.contains("bandwidth: 1100000"))
            assertTrue(js.contains(".replace(/\\\\u002f/gi, \"/\")"))
            assertTrue(js.contains("normalizeSubUrl"))
            assertTrue(js.contains("parseScriptJsonArray(\"subtitles\")"))
            assertTrue(js.contains("s.filePath || s.path || s.url || s.src"))
            assertTrue(js.contains("relVttRe"))
            assertTrue(js.contains("subDiag"))
        }
        assertTrue(filmMediaFile.readText().contains("document.querySelectorAll(\"track[src]\")"))
    }

    @OptIn(UnstableApi::class)
    @Test
    fun seekCancelsStalePrefetchWithoutReFetchingCancelledSegmentAcross20Rounds() = runBlocking {
        repeat(20) { round ->
            val bRequests = AtomicInteger(0)
            val bStarted = AtomicBoolean(false)
            val server = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
            val port = server.localPort
            val baseUrl = "http://127.0.0.1:$port"
            val manifest = """
                #EXTM3U
                #EXT-X-VERSION:3
                #EXTINF:6.0,
                $baseUrl/a.ts
                #EXTINF:6.0,
                $baseUrl/b.ts
                #EXTINF:6.0,
                $baseUrl/c.ts
                #EXTINF:6.0,
                $baseUrl/d.ts
                #EXTINF:6.0,
                $baseUrl/e.ts
            """.trimIndent().toByteArray()

            val serverJob = launch(Dispatchers.IO) {
                while (!server.isClosed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    launch(Dispatchers.IO) {
                        socket.use { sock ->
                            val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                            val reqLine = reader.readLine() ?: return@use
                            while (true) {
                                val h = reader.readLine() ?: break
                                if (h.isEmpty()) break
                            }
                            val path = reqLine.split(" ").getOrNull(1).orEmpty()
                            val out = sock.getOutputStream()
                            fun send(body: ByteArray) {
                                val hdr = "HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                                out.write(hdr.toByteArray(Charsets.US_ASCII))
                                out.write(body)
                                out.flush()
                            }
                            when (path) {
                                "/index.m3u8" -> send(manifest)
                                "/a.ts" -> send("seg-a".toByteArray())
                                "/e.ts" -> send("seg-e".toByteArray())
                                "/b.ts" -> {
                                    bRequests.incrementAndGet()
                                    bStarted.set(true)
                                    val chunk = ByteArray(1024) { 1 }
                                    val hdr = "HTTP/1.1 200 OK\r\nContent-Length: ${chunk.size * 10}\r\nConnection: close\r\n\r\n"
                                    runCatching {
                                        out.write(hdr.toByteArray(Charsets.US_ASCII))
                                        out.flush()
                                        repeat(10) {
                                            Thread.sleep(25L)
                                            out.write(chunk)
                                            out.flush()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val source = FilmSource(
                url = "$baseUrl/index.m3u8",
                page = "https://example.invalid/watch",
                userAgent = "TestUA",
                isHls = true
            )
            val loader = MultiChannelMediaLoader(
                filmSource = source,
                syntheticMasterUrl = "https://getav-master.invalid/master.m3u8",
                enablePrefetch = true,
                diskCache = null,
                cookieProvider = { null }
            )
            try {
                val ds = loader.createTestDataSource()
                ds.openUrlForTest("$baseUrl/index.m3u8")
                ds.close()

                // 读取 A，触发后台预取 B
                val buf = ByteArray(64)
                ds.openUrlForTest("$baseUrl/a.ts")
                while (ds.read(buf, 0, buf.size) != C.RESULT_END_OF_INPUT) {}
                ds.close()

                var waited = 0
                while (!bStarted.get() && waited < 500) {
                    delay(5L)
                    waited += 5
                }
                assertTrue("round=$round: B prefetch should start", bStarted.get())

                // 从 A 直接快进到 E（25s），并在 20ms 后前台打开 E（复现 Codex 20/20 触发窗口）
                loader.prepareForSeek(25.0)
                delay(20L)
                ds.openUrlForTest("$baseUrl/e.ts")
                val n = ds.read(buf, 0, buf.size)
                assertEquals("seg-e", String(buf, 0, n))
                assertEquals(C.RESULT_END_OF_INPUT, ds.read(buf, 0, buf.size))
                ds.close()

                delay(30L)
                assertEquals("round=$round: cancelled B must never be re-fetched", 1, bRequests.get())
            } finally {
                loader.release()
                runCatching { server.close() }
                serverJob.cancel()
            }
        }
    }

    @Test
    fun offlineDownloadRules_ignoresAverageBandwidthRegardlessOfAttributeOrder() {
        val avgFirst = """
            #EXTM3U
            #EXT-X-STREAM-INF:AVERAGE-BANDWIDTH=1000000,BANDWIDTH=4000000,RESOLUTION=1280x720
            a.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,AVERAGE-BANDWIDTH=900000,RESOLUTION=1280x720
            b.m3u8
        """.trimIndent()
        val bwFirst = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=4000000,AVERAGE-BANDWIDTH=1000000,RESOLUTION=1280x720
            a.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,AVERAGE-BANDWIDTH=900000,RESOLUTION=1280x720
            b.m3u8
        """.trimIndent()
        val baseUrl = "https://example.org/path/index.m3u8"
        val r1 = OfflineDownloadRules.parseSelectableVariants(avgFirst, null, baseUrl)
        val r2 = OfflineDownloadRules.parseSelectableVariants(bwFirst, null, baseUrl)
        assertEquals(1, r1.size)
        assertEquals("https://example.org/path/a.m3u8", r1[0].url)
        assertEquals(4_000_000, r1[0].bandwidth)
        assertEquals(r1, r2)
    }

    @Test
    fun offlineDownloadRules_rejectsUnresolvableSegmentAndFailsDownloadInsteadOfCompleting() = runBlocking {
        val badSpacePlaylist = """
            #EXTM3U
            #EXTINF:5,
            a b.ts
            #EXTINF:5,
            b.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val badPercentPlaylist = """
            #EXTM3U
            #EXTINF:5,
            seg.ts?sig=abc%zx
            #EXTINF:5,
            b.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        for (bad in listOf(badSpacePlaylist, badPercentPlaylist)) {
            try {
                OfflineDownloadRules.parseAndRewritePlaylist(bad, "https://cdn.example.org/hls/index.m3u8")
                fail("Expected IOException for unresolvable segment URI")
            } catch (_: IOException) {
                // expected
            }
        }

        val tmpDir = Files.createTempDirectory("getav-offline-bad-seg").toFile()
        val film = Film(
            url = "https://example.org/zh/v/bad-001",
            title = "BAD-001 Bad Segment Test"
        )
        val manager = OfflineDownloadManager(
            rootDir = tmpDir,
            diskCache = null,
            defaultUserAgentProvider = { "TestUA" },
            cookieProvider = { null },
            bytesFetcher = { url, _ ->
                if (url.endsWith("index.m3u8")) {
                    FetchedOfflineBytes(badSpacePlaylist.toByteArray(Charsets.UTF_8), url)
                } else {
                    FetchedOfflineBytes("ok".toByteArray(Charsets.UTF_8), url)
                }
            }
        )
        try {
            val variant = OfflineQualityVariant(
                url = "https://cdn.example.org/hls/index.m3u8",
                label = "1080p",
                shortLabel = "1080p",
                height = 1080,
                bandwidth = 5_500_000
            )
            val source = FilmSource(
                url = variant.url,
                page = film.url,
                userAgent = "TestUA",
                isHls = true
            )
            manager.startDownload(film = film, variant = variant, source = source, subtitle = null)
            manager.awaitJobForTest(film.libraryKey)
            val record = manager.recordFor(film)
            assertNotNull(record)
            assertEquals(OfflineDownloadStatus.FAILED, record?.status)
            val movieDir = File(tmpDir, OfflineDownloadRules.folderNameFor(film.libraryKey))
            assertFalse("index.m3u8 must not be written when playlist has unresolvable segment", File(movieDir, "index.m3u8").exists())
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun videoDiskCache_distinguishesCrossSchemePortsWhileNormalizingDefaultPorts() {
        assertEquals(
            VideoDiskCache.cacheKey("https://example.org/a"),
            VideoDiskCache.cacheKey("https://example.org:443/a")
        )
        assertEquals(
            VideoDiskCache.cacheKey("http://example.org/a"),
            VideoDiskCache.cacheKey("http://example.org:80/a")
        )
        assertNotEquals(
            VideoDiskCache.cacheKey("https://example.org/a"),
            VideoDiskCache.cacheKey("https://example.org:80/a")
        )
        assertNotEquals(
            VideoDiskCache.cacheKey("http://example.org/a"),
            VideoDiskCache.cacheKey("http://example.org:443/a")
        )

        val tmpDir = Files.createTempDirectory("getav-port-cache").toFile()
        try {
            val cache = VideoDiskCache(tmpDir)
            val bytesA = "https-default-443".toByteArray(Charsets.UTF_8)
            val bytesB = "https-explicit-80".toByteArray(Charsets.UTF_8)
            cache.writeSegmentAsync("https://example.org/a", bytesA)
            cache.writeSegmentAsync("https://example.org:80/a", bytesB)
            cache.flushForTest()
            assertArrayEquals(bytesA, cache.readSegment("https://example.org/a"))
            assertArrayEquals(bytesA, cache.readSegment("https://example.org:443/a"))
            assertArrayEquals(bytesB, cache.readSegment("https://example.org:80/a"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun listingFilterState_preservesAndResetsRouteFilterRoundTrip() {
        val baseUrl = "https://getav.ws/zh/latest?sort=uploadDate&page=1"
        val ctx = ListingFilterContext.resolve(baseUrl)
        assertNotNull(ctx)
        val initial = FilmListingFilterState.parse(baseUrl, ctx!!)
        assertEquals(0, initial.activeFilterCount(ctx))

        val applied = initial.copy(soloOnly = true)
        val filteredUrl = applied.applying(baseUrl, ctx)
        assertTrue(filteredUrl.contains("solo=1"))
        val restored = FilmListingFilterState.parse(filteredUrl, ctx)
        assertEquals(1, restored.activeFilterCount(ctx))
        assertTrue(restored.soloOnly)

        val clearedUrl = restored.resetFilters().applying(baseUrl, ctx)
        assertFalse(clearedUrl.contains("solo=1"))
        assertEquals(0, FilmListingFilterState.parse(clearedUrl, ctx).activeFilterCount(ctx))

        // 显式跳页：替换已有 page=1 且保留筛选参数
        val page2 = CatalogSession.withPageNumber(baseUrl, 2)
        assertEquals("https://getav.ws/zh/latest?sort=uploadDate&page=2", page2)
        val filteredPage3 = CatalogSession.withPageNumber(filteredUrl, 3)
        assertNotNull(filteredPage3)
        assertTrue(filteredPage3!!.contains("solo=1"))
        assertTrue(filteredPage3.contains("page=3"))
        assertFalse(filteredPage3.contains("page=1"))
        assertNull(CatalogSession.withPageNumber(baseUrl, 0))
    }

    @Test
    fun catalogAndFilmMediaJs_executeSubtitleParsingWithWhitespaceAndTrackRelativePaths() {
        val catalogFile = listOf(
            File("src/main/assets/Catalog.js"),
            File("app/src/main/assets/Catalog.js")
        ).first { it.isFile }
        val filmMediaFile = listOf(
            File("src/main/assets/FilmMedia.js"),
            File("app/src/main/assets/FilmMedia.js")
        ).first { it.isFile }

        val nodeBin = listOf("/opt/homebrew/bin/node", "/usr/local/bin/node", "node").firstOrNull { candidate ->
            runCatching {
                val p = ProcessBuilder(candidate, "--version").start()
                p.waitFor() == 0
            }.getOrDefault(false)
        } ?: throw AssertionError("Node.js is required to execute Catalog.js and FilmMedia.js regression assertions")

        val script = """
            const fs = require("fs");
            const vm = require("vm");
            const filmCode = fs.readFileSync(${Json.encodeToString(filmMediaFile.absolutePath)}, "utf8");
            const catalogCode = fs.readFileSync(${Json.encodeToString(catalogFile.absolutePath)}, "utf8");

            function runFilmMedia({ pageUrl, scripts, tracks }) {
              const scriptEls = scripts.map(t => ({ textContent: t }));
              const trackEls = tracks.map(t => ({
                label: t.label || "",
                srclang: t.srclang || "",
                getAttribute(k) { return k === "src" ? t.src : k === "label" ? (t.label || "") : k === "srclang" ? (t.srclang || "") : ""; }
              }));
              const videoEl = {
                clientWidth: 640, clientHeight: 360,
                closest: () => null,
                querySelectorAll: () => [],
                getClientRects: () => [{width: 640, height: 360}]
              };
              const doc = {
                baseURI: pageUrl,
                addEventListener: () => {},
                querySelector(sel) { return sel === "video" ? videoEl : null; },
                querySelectorAll(sel) {
                  if (sel === "script") return scriptEls;
                  if (sel === "track[src]" || sel === "track") return trackEls;
                  if (sel === "video") return [videoEl];
                  return [];
                }
              };
              const win = {
                location: { href: pageUrl },
                navigator: { userAgent: "TestUA" },
                document: doc,
                performance: { getEntriesByType: () => [] },
                HTMLMediaElement: function(){},
                HTMLVideoElement: function(){},
                URL,
                crypto: { randomUUID: () => "uuid" }
              };
              win.window = win;
              win.top = win;
              vm.runInNewContext(filmCode, win);
              return win.missavFilm.inspect([], "active");
            }

            const baseSources = `"videoSources" : [ { "source": "tiktok", "type": "raw_1080p", "url": "https://static.worldstatic.com/cdn/v/1080/index.txt", "priority": 25 } ]`;

            // 1. Whitespace, newlines, escaped RSC, and empty array in FilmMedia.js
            const rCompact = runFilmMedia({
              pageUrl: "https://example.org/movie/42",
              scripts: [`{${'$'}{baseSources}, "subtitles":[{"filePath":"subs/zh.vtt","language":"zh","source":"refined"}]}`],
              tracks: []
            });
            const rSpaced = runFilmMedia({
              pageUrl: "https://example.org/movie/42",
              scripts: [`{${'$'}{baseSources}, "subtitles" : \n  [ {"filePath":"subs/zh.vtt","language":"zh","source":"refined"} ]}`],
              tracks: []
            });
            const rEscaped = runFilmMedia({
              pageUrl: "https://example.org/movie/42",
              scripts: [`self.__next_f.push([1, "{\\"videoSources\\" : [{\\"source\\":\\"tiktok\\",\\"type\\":\\"raw_1080p\\",\\"url\\":\\"https://static.worldstatic.com/cdn/v/1080/index.txt\\",\\"priority\\":25}], \\"subtitles\\" : [{\\"filePath\\":\\"subs/zh.vtt\\",\\"language\\":\\"zh\\",\\"source\\":\\"refined\\"}]}"]);`],
              tracks: []
            });
            const rEmpty = runFilmMedia({
              pageUrl: "https://example.org/movie/42",
              scripts: [`{${'$'}{baseSources}, "subtitles": []}`],
              tracks: []
            });
            if (JSON.stringify(rCompact.subtitles) !== JSON.stringify(rSpaced.subtitles)) throw new Error("spaced mismatch");
            if (JSON.stringify(rCompact.subtitles) !== JSON.stringify(rEscaped.subtitles)) throw new Error("escaped mismatch");
            if (rCompact.subtitles[0].url !== "https://example.org/subs/zh.vtt" || rCompact.subtitles[0].label !== "AI 精校中字") throw new Error("api root-relative failed");
            if (rEmpty.subtitles.length !== 0) throw new Error("empty array should remain empty");

            // 2. HTML <track> relative paths preserve page directory in FilmMedia.js
            const rTracks = runFilmMedia({
              pageUrl: "https://example.org/movie/42",
              scripts: [`{${'$'}{baseSources}}`],
              tracks: [
                { src: "subs/zh.vtt", label: "Rel", srclang: "zh" },
                { src: "./cur.vtt", label: "Dot", srclang: "zh" },
                { src: "../shared/up.vtt", label: "Parent", srclang: "en" },
                { src: "/root/abs.vtt", label: "Root", srclang: "ja" },
                { src: "https://cdn.example.org/full.vtt?sig=1", label: "Full", srclang: "ko" }
              ]
            });
            const trackUrls = rTracks.subtitles.map(s => s.url);
            for (const expected of [
              "https://example.org/movie/subs/zh.vtt",
              "https://example.org/movie/cur.vtt",
              "https://example.org/shared/up.vtt",
              "https://example.org/root/abs.vtt",
              "https://cdn.example.org/full.vtt?sig=1"
            ]) {
              if (!trackUrls.includes(expected)) throw new Error("Missing expected track URL: " + expected + " in " + JSON.stringify(trackUrls));
            }

            // 3. Catalog.js inert execution: spaced JSON + <track> with and without <base href>
            function runCatalog({ pageUrl, baseTagHref, scripts, tracks }) {
              const scriptEls = scripts.map(t => ({ textContent: t }));
              const trackEls = tracks.map(t => ({
                getAttribute(k) { return k === "src" ? t.src : k === "label" ? (t.label || "") : k === "srclang" ? (t.srclang || "") : ""; }
              }));
              const emptyNode = {
                nodeType: 1, childNodes: [], textContent: "",
                closest: () => null, matches: () => false, getAttribute: () => null,
                querySelector: () => null, querySelectorAll: () => [],
                lastElementChild: null
              };
              const doc = {
                defaultView: null,
                baseURI: pageUrl,
                title: "TEST-001",
                body: emptyNode,
                querySelector(sel) {
                  if (sel === "base[href]") return baseTagHref ? { getAttribute: () => baseTagHref } : null;
                  if (sel === "main, [role=main]") return emptyNode;
                  return null;
                },
                querySelectorAll(sel) {
                  if (sel === "script") return scriptEls;
                  if (sel === "track[src]") return trackEls;
                  return [];
                }
              };
              const fn = vm.runInNewContext(catalogCode, { URL, location: { href: pageUrl } });
              return JSON.parse(fn("detail", doc, pageUrl, ["example.org"]));
            }

            const c1 = runCatalog({
              pageUrl: "https://example.org/movie/42",
              baseTagHref: null,
              scripts: [`{${'$'}{baseSources}, "subtitles" : [ {"filePath":"subs/api.vtt","language":"zh"} ]}`],
              tracks: [{ src: "subs/track.vtt", label: "Track", srclang: "zh" }, { src: "./local.vtt", label: "Dot", srclang: "en" }]
            });
            const c1Urls = c1.detail.media.subtitles.map(s => s.url);
            for (const expected of [
              "https://example.org/subs/api.vtt",
              "https://example.org/movie/subs/track.vtt",
              "https://example.org/movie/local.vtt"
            ]) {
              if (!c1Urls.includes(expected)) throw new Error("Catalog.js missing URL: " + expected + " in " + JSON.stringify(c1Urls));
            }

            const c2 = runCatalog({
              pageUrl: "https://example.org/movie/42",
              baseTagHref: "/cdn/v2/",
              scripts: [`{${'$'}{baseSources}}`],
              tracks: [{ src: "subs/base.vtt", label: "Base", srclang: "zh" }]
            });
            if (c2.detail.media.subtitles[0].url !== "https://example.org/cdn/v2/subs/base.vtt") {
              throw new Error("Catalog.js <base href> failed: " + JSON.stringify(c2.detail.media.subtitles));
            }

            // 4. Offline error document must NEVER be recognized as film detail (#17)
            function runCatalogOffline(headingText, docTitle, hasMainFrameError) {
              const h1El = {
                nodeType: 1, childNodes: [{ nodeType: 3, textContent: headingText }],
                textContent: headingText, innerText: headingText,
                offsetWidth: 200, offsetHeight: 40,
                getClientRects: () => [{ width: 200, height: 40 }],
                closest: () => null, matches: () => false, getAttribute: () => null,
                querySelector: () => null, querySelectorAll: () => []
              };
              const bodyNode = {
                nodeType: 1, childNodes: [h1El], textContent: headingText + " Retry",
                closest: () => null, matches: () => false, getAttribute: () => null,
                querySelector: () => null,
                querySelectorAll(sel) { return sel === "h1" ? [h1El] : []; },
                lastElementChild: h1El
              };
              const doc = {
                defaultView: null,
                baseURI: "https://getav.live/zh/videos/silkc-244",
                title: docTitle,
                body: bodyNode,
                querySelector(sel) {
                  if (hasMainFrameError && sel.includes("#main-frame-error")) return bodyNode;
                  return null;
                },
                querySelectorAll() { return []; }
              };
              const fn = vm.runInNewContext(catalogCode, {
                URL,
                location: { href: "https://getav.live/zh/videos/silkc-244" },
                Node: { TEXT_NODE: 3, ELEMENT_NODE: 1 }
              });
              return JSON.parse(fn("detail", doc, "https://getav.live/zh/videos/silkc-244", ["getav.live"]));
            }
            if (runCatalogOffline("You are offline", "You are offline", false).detail !== null) {
              throw new Error("Offline page 'You are offline' was wrongly recognized as detail");
            }
            if (runCatalogOffline("网络连接已断开", "网页无法打开", false).detail !== null) {
              throw new Error("Chinese offline page was wrongly recognized as detail");
            }
            if (runCatalogOffline("Some Error", "Error", true).detail !== null) {
              throw new Error("#main-frame-error page was wrongly recognized as detail");
            }

            // 5. Same-site /api/subtitle-proxy structured subtitles (1 & 32 entries), priority, and sanitized subDiag
            const proxy32 = [];
            for (let i = 0; i < 30; i++) {
              proxy32.push({ filePath: `/api/subtitle-proxy?lang=en&seq=${'$'}{i}&sig=tok${'$'}{i}`, language: "en", source: "auto" });
            }
            proxy32.push({ filePath: "/api/subtitle-proxy?lang=zh-tw&seq=30&sig=tw", language: "zh-TW", source: "refined" });
            proxy32.push({ filePath: "/api/subtitle-proxy?lang=zh&seq=31&sig=zh", language: "zh", source: "refined" });
            const cProxy = runCatalog({
              pageUrl: "https://example.org/zh/videos/silkc-248",
              baseTagHref: null,
              scripts: [`{${'$'}{baseSources}, "subtitles": ${'$'}{JSON.stringify(proxy32)}}`],
              tracks: []
            });
            const cProxySubs = cProxy.detail.media.subtitles;
            if (cProxySubs.length !== 8) throw new Error("Expected 8 proxy subtitles from 32 entries, got " + cProxySubs.length);
            if (cProxySubs[0].url !== "https://example.org/api/subtitle-proxy?lang=zh&seq=31&sig=zh") {
              throw new Error("Expected refined zh proxy first, got " + JSON.stringify(cProxySubs[0]));
            }
            if (cProxySubs[0].label !== "AI 精校中字") throw new Error("Expected AI 精校中字 label, got " + cProxySubs[0].label);
            if (cProxySubs[1].label !== "AI 精校繁中") throw new Error("Expected AI 精校繁中 second, got " + cProxySubs[1].label);

            // Reject non-proxy extensionless and cross-origin proxy, and ensure subDiag strips query params
            const cRejected = runCatalog({
              pageUrl: "https://example.org/zh/videos/silkc-248",
              baseTagHref: null,
              scripts: [`{${'$'}{baseSources}, "subtitles": [{"filePath":"/api/other?secret=LEAK_ME"},{"filePath":"https://evil.invalid/api/subtitle-proxy?secret=LEAK_ME"}]}`],
              tracks: []
            });
            if (cRejected.detail.media.subtitles.length !== 0) throw new Error("Non-proxy/cross-origin proxy must be rejected");
            if ((cRejected.detail.media.subDiag || "").includes("LEAK_ME")) {
              throw new Error("subDiag must not leak query parameters: " + cRejected.detail.media.subDiag);
            }
            console.log("JS_REGRESSION_OK");
        """.trimIndent()

        val proc = ProcessBuilder(nodeBin, "-e", script)
            .redirectErrorStream(true)
            .start()
        val output = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        assertEquals("JS execution failed:\n$output", 0, code)
        assertTrue("Expected JS_REGRESSION_OK in:\n$output", output.contains("JS_REGRESSION_OK"))
    }

    @Test
    fun offlineDownload_rejectsInvalidMapUriSanitizesErrorsAndVerifiesManifestAndTruncatedSegment() = runBlocking {
        // #12: #EXT-X-MAP 无效 URI 必须失败（且 #EXT-X-KEY:METHOD=NONE 保持合法）
        val badMapPlaylist = """
            #EXTM3U
            #EXT-X-KEY:METHOD=NONE
            #EXT-X-MAP:URI="init bad.mp4"
            #EXTINF:6,
            a.ts
            #EXTINF:6,
            b.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        try {
            OfflineDownloadRules.parseAndRewritePlaylist(badMapPlaylist, "https://cdn.example.org/test.m3u8")
            fail("Expected IOException for invalid #EXT-X-MAP URI")
        } catch (e: IOException) {
            assertFalse(e.message.orEmpty().contains("init bad.mp4"))
        }

        val validMapAndNoneKey = """
            #EXTM3U
            #EXT-X-KEY:METHOD=NONE
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:6,
            a.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val parsedValid = OfflineDownloadRules.parseAndRewritePlaylist(validMapAndNoneKey, "https://cdn.example.org/test.m3u8")
        assertEquals(1, parsedValid.mapAssets.size)
        assertEquals("init-0.mp4", parsedValid.mapAssets[0].fileName)
        assertEquals(0, parsedValid.keyAssets.size)

        // #15: 错误消息与持久化 index.json 不得泄露原始 URL 签名参数
        val markerDir = Files.createTempDirectory("getav-err-sanitize").toFile()
        try {
            val badMarkerPlaylist = "#EXTM3U\n#EXTINF:5,\na b.ts?sig=QA_MARKER\n#EXTINF:5,\nb.ts\n#EXT-X-ENDLIST\n"
            val film = Film(url = "https://example.org/zh/v/san-001", title = "SAN-001")
            val manager = OfflineDownloadManager(
                rootDir = markerDir,
                diskCache = null,
                defaultUserAgentProvider = { "TestUA" },
                cookieProvider = { null },
                bytesFetcher = { url, _ -> FetchedOfflineBytes(badMarkerPlaylist.toByteArray(Charsets.UTF_8), url) }
            )
            val variant = OfflineQualityVariant("https://cdn.example.org/m.m3u8", "480p", "480p", 480, 1_100_000)
            manager.startDownload(film, variant, FilmSource(variant.url, film.url, "UA", isHls = true), null)
            manager.awaitJobForTest(film.libraryKey)
            val rec = manager.recordFor(film)
            assertEquals(OfflineDownloadStatus.FAILED, rec?.status)
            assertFalse("errorMessage must not leak raw URI marker", rec?.errorMessage.orEmpty().contains("QA_MARKER"))
            val indexText = File(markerDir, "index.json").readText()
            assertFalse("index.json must not leak raw URI marker", indexText.contains("QA_MARKER"))
        } finally {
            markerDir.deleteRecursively()
        }

        // #13 & #14: 暂停后校验缺失/零字节 index.m3u8 拦截完成 + 截断分片自动重拉修复
        val resumeDir = Files.createTempDirectory("getav-resume-integrity").toFile()
        try {
            val segABytes = "segment-a-full-28-bytes-0001".toByteArray(Charsets.UTF_8)
            val segBBytes = "segment-b-full-28-bytes-0002".toByteArray(Charsets.UTF_8)
            val twoSegPlaylist = "#EXTM3U\n#EXTINF:5,\na.ts\n#EXTINF:5,\nb.ts\n#EXT-X-ENDLIST\n"
            val segACompleted = AtomicBoolean(false)
            val blockSegB = AtomicBoolean(true)
            val segAFetchCount = AtomicInteger(0)

            val film = Film(url = "https://example.org/zh/v/res-001", title = "RES-001")
            val manager = OfflineDownloadManager(
                rootDir = resumeDir,
                diskCache = null,
                defaultUserAgentProvider = { "TestUA" },
                cookieProvider = { null },
                bytesFetcher = { url, _ ->
                    when {
                        url.endsWith("m.m3u8") -> FetchedOfflineBytes(twoSegPlaylist.toByteArray(Charsets.UTF_8), url)
                        url.endsWith("a.ts") -> {
                            segAFetchCount.incrementAndGet()
                            segACompleted.set(true)
                            FetchedOfflineBytes(segABytes, url)
                        }
                        url.endsWith("b.ts") -> {
                            while (blockSegB.get()) {
                                Thread.sleep(15L)
                            }
                            FetchedOfflineBytes(segBBytes, url)
                        }
                        else -> throw IOException("Unexpected $url")
                    }
                }
            )
            val variant = OfflineQualityVariant("https://cdn.example.org/m.m3u8", "480p", "480p", 480, 1_100_000)
            manager.startDownload(film, variant, FilmSource(variant.url, film.url, "UA", isHls = true), null)
            var waited = 0
            while (!segACompleted.get() && waited < 2000) {
                delay(15L)
                waited += 15
            }
            val movieDir = File(resumeDir, OfflineDownloadRules.folderNameFor(film.libraryKey))
            while (!File(movieDir, "seg-0.ts").isFile && waited < 2000) {
                delay(15L)
                waited += 15
            }
            manager.pause(film.libraryKey)
            blockSegB.set(false)
            manager.awaitJobForTest(film.libraryKey)

            // 模拟外部截断 seg-0.ts 为 1 字节，且删除 index.m3u8
            val seg0 = File(movieDir, "seg-0.ts")
            seg0.writeBytes(byteArrayOf(0x47))
            val m3u8 = File(movieDir, "index.m3u8")
            val m3u8Backup = m3u8.readBytes()
            assertTrue(m3u8.delete())

            // #13: 缺失 index.m3u8 时续传必须标记 FAILED（同时已重拉修复被截断的 seg-0.ts）
            manager.resume(film.libraryKey)
            manager.awaitJobForTest(film.libraryKey)
            assertEquals(OfflineDownloadStatus.FAILED, manager.recordFor(film)?.status)
            assertNull(manager.completedRecord(film.libraryKey))
            assertTrue("manifest_source.json should be kept on missing index.m3u8 failure", File(movieDir, "manifest_source.json").isFile)
            assertEquals("Truncated seg-0.ts must be re-fetched", 2, segAFetchCount.get())
            assertArrayEquals(segABytes, seg0.readBytes())

            // 零字节 index.m3u8 也不能标记 COMPLETED
            m3u8.writeBytes(ByteArray(0))
            manager.resume(film.libraryKey)
            manager.awaitJobForTest(film.libraryKey)
            assertEquals(OfflineDownloadStatus.FAILED, manager.recordFor(film)?.status)

            // 恢复有效 index.m3u8 后正常完成（总字节 56，无需再重拉 seg-0.ts）
            m3u8.writeBytes(m3u8Backup)
            manager.resume(film.libraryKey)
            manager.awaitJobForTest(film.libraryKey)
            val completed = manager.completedRecord(film.libraryKey)
            assertNotNull(completed)
            assertEquals(56L, completed?.downloadedBytes)
            assertEquals(2, segAFetchCount.get())
        } finally {
            resumeDir.deleteRecursively()
        }
    }

    @OptIn(UnstableApi::class)
    @Test
    fun subtitleProxyValidationPreloadedReuseAndHtmlRejectionWorkEndToEnd() = runBlocking {
        // WebVTT 合法性校验（含 UTF-8 BOM）与错误页/JSON 拦截
        val validVtt = "WEBVTT\n\n00:00:30.000 --> 00:00:32.000\n精校中文字幕\n".toByteArray(Charsets.UTF_8)
        val bomVtt = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + validVtt
        assertTrue(OfflineDownloadRules.isValidWebVtt(validVtt))
        assertTrue(OfflineDownloadRules.isValidWebVtt(bomVtt))
        assertFalse(OfflineDownloadRules.isValidWebVtt("<!DOCTYPE html><html>You are offline</html>".toByteArray()))
        assertFalse(OfflineDownloadRules.isValidWebVtt("{\"error\":\"denied\"}".toByteArray()))
        assertFalse(OfflineDownloadRules.isValidWebVtt("WEBVTTX\n".toByteArray()))
        assertFalse(OfflineDownloadRules.isValidWebVtt(ByteArray(0)))

        // 主站代理字幕路径判断：只放行同源 /api/subtitle-proxy，其余主站路径保持拦截
        assertTrue(OfflineDownloadRules.isAllowedMainSiteSubtitleProxy("https://getav.live/api/subtitle-proxy?id=1"))
        assertFalse(OfflineDownloadRules.isAllowedMainSiteSubtitleProxy("https://getav.live/zh/videos/silkc-248"))
        assertFalse(OfflineDownloadRules.isAllowedMainSiteSubtitleProxy("https://cdn.example.org/api/subtitle-proxy?id=1"))

        val tmpDir = Files.createTempDirectory("getav-proxy-sub-test").toFile()
        val playlist = "#EXTM3U\n#EXTINF:6,\na.ts\n#EXT-X-ENDLIST\n".toByteArray(Charsets.UTF_8)
        val segBytes = "video-seg-bytes".toByteArray(Charsets.UTF_8)
        val proxySubUrl = "https://getav.live/api/subtitle-proxy?id=248&sig=abc"
        try {
            // 1) 在线预加载 VTT 字节直接复用：零额外字幕请求即落盘 subtitle.vtt
            val subFetchCount = AtomicInteger(0)
            val film1 = Film(url = "https://getav.live/zh/videos/silkc-248", title = "SILKC-248")
            val manager1 = OfflineDownloadManager(
                rootDir = File(tmpDir, "case1"),
                diskCache = null,
                defaultUserAgentProvider = { "TestUA" },
                cookieProvider = { null },
                bytesFetcher = { url, _ ->
                    if (url.endsWith(".m3u8")) FetchedOfflineBytes(playlist, url) else FetchedOfflineBytes(segBytes, url)
                },
                subtitleFetcher = { url, _ ->
                    subFetchCount.incrementAndGet()
                    FetchedOfflineBytes(validVtt, url)
                }
            )
            val variant = OfflineQualityVariant("https://cdn.example.org/p.m3u8", "480p", "480p", 480, 1_100_000)
            manager1.startDownload(
                film = film1,
                variant = variant,
                source = FilmSource(variant.url, film1.url, "UA", isHls = true),
                subtitle = SubtitleTrack(url = proxySubUrl, label = "AI 精校中字", lang = "zh"),
                preloadedSubtitleBytes = validVtt
            )
            manager1.awaitJobForTest(film1.libraryKey)
            val rec1 = manager1.completedRecord(film1.libraryKey)
            assertNotNull(rec1)
            assertTrue("Expected hasSubtitle=true from preloaded VTT", rec1!!.hasSubtitle)
            assertEquals("Preloaded VTT must avoid extra subtitle fetch", 0, subFetchCount.get())
            assertArrayEquals(validVtt, manager1.localSubtitleFile(rec1)!!.readBytes())

            // 2) 字幕返回 HTML 错误页时不得落盘 subtitle.vtt，且不阻断视频完成
            val film2 = Film(url = "https://getav.live/zh/videos/silkc-249", title = "SILKC-249")
            val manager2 = OfflineDownloadManager(
                rootDir = File(tmpDir, "case2"),
                diskCache = null,
                defaultUserAgentProvider = { "TestUA" },
                cookieProvider = { null },
                bytesFetcher = { url, _ ->
                    if (url.endsWith(".m3u8")) FetchedOfflineBytes(playlist, url) else FetchedOfflineBytes(segBytes, url)
                },
                subtitleFetcher = { url, _ ->
                    FetchedOfflineBytes("<html><body>403 Forbidden</body></html>".toByteArray(), url)
                }
            )
            manager2.startDownload(
                film = film2,
                variant = variant,
                source = FilmSource(variant.url, film2.url, "UA", isHls = true),
                subtitle = SubtitleTrack(url = proxySubUrl, label = "AI 精校中字", lang = "zh")
            )
            manager2.awaitJobForTest(film2.libraryKey)
            val rec2 = manager2.completedRecord(film2.libraryKey)
            assertNotNull(rec2)
            assertFalse("HTML response must not set hasSubtitle=true", rec2!!.hasSubtitle)
            assertNull(manager2.localSubtitleFile(rec2))

            // 3) MultiChannelMediaLoader 在线读取合法字幕后自动缓存供离线复用
            val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
            val subHttpUrl = "http://127.0.0.1:${server.localPort}/api/subtitle-proxy?id=248"
            val serverJob = launch(Dispatchers.IO) {
                runCatching {
                    server.accept().use { sock ->
                        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val out = sock.getOutputStream()
                        val hdr = "HTTP/1.1 200 OK\r\nContent-Type: text/vtt\r\nContent-Length: ${validVtt.size}\r\nConnection: close\r\n\r\n"
                        out.write(hdr.toByteArray(Charsets.US_ASCII))
                        out.write(validVtt)
                        out.flush()
                    }
                }
            }
            val loader = MultiChannelMediaLoader(
                filmSource = FilmSource(
                    url = "http://127.0.0.1:${server.localPort}/index.m3u8",
                    page = "https://getav.live/zh/videos/silkc-248",
                    userAgent = "TestUA",
                    isHls = true,
                    subtitles = listOf(SubtitleTrack(url = subHttpUrl, label = "AI 精校中字", lang = "zh"))
                ),
                syntheticMasterUrl = "https://getav-master.invalid/master.m3u8",
                enablePrefetch = false,
                diskCache = null,
                cookieProvider = { null }
            )
            try {
                val ds = loader.createTestDataSource()
                ds.openUrlForTest(subHttpUrl)
                val buf = ByteArray(256)
                while (ds.read(buf, 0, buf.size) != C.RESULT_END_OF_INPUT) {}
                ds.close()
                assertArrayEquals(validVtt, loader.cachedSubtitleBytes(subHttpUrl))
            } finally {
                loader.release()
                runCatching { server.close() }
                serverJob.cancel()
            }
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun offlineDownload_autoPausesWhenFreeStorageBelow1GbAndResumesAfterSpaceFreed() = runBlocking {
        val tmpDir = Files.createTempDirectory("getav-low-storage-test").toFile()
        val playlist = "#EXTM3U\n#EXTINF:5,\na.ts\n#EXTINF:5,\nb.ts\n#EXT-X-ENDLIST\n".toByteArray(Charsets.UTF_8)
        val segABytes = "seg-a-bytes".toByteArray(Charsets.UTF_8)
        val segBBytes = "seg-b-bytes".toByteArray(Charsets.UTF_8)
        val simulatedFreeBytes = AtomicLong(2L * 1024L * 1024L * 1024L)
        val dropSpaceOnce = AtomicBoolean(true)
        val segAFetches = AtomicInteger(0)

        val manager = OfflineDownloadManager(
            rootDir = tmpDir,
            diskCache = null,
            defaultUserAgentProvider = { "TestUA" },
            cookieProvider = { null },
            bytesFetcher = { url, _ ->
                when {
                    url.endsWith(".m3u8") -> FetchedOfflineBytes(playlist, url)
                    url.endsWith("a.ts") -> {
                        segAFetches.incrementAndGet()
                        FetchedOfflineBytes(segABytes, url)
                    }
                    url.endsWith("b.ts") -> {
                        // 首次下载第 2 片时模拟设备剩余空间跌破 1 GB
                        if (dropSpaceOnce.compareAndSet(true, false)) {
                            simulatedFreeBytes.set(500L * 1024L * 1024L)
                        }
                        FetchedOfflineBytes(segBBytes, url)
                    }
                    else -> throw IOException("Unexpected $url")
                }
            },
            usableSpaceProvider = { simulatedFreeBytes.get() }
        )
        try {
            assertTrue(manager.hasEnoughFreeStorage())
            val film = Film(url = "https://getav.live/zh/videos/low-001", title = "LOW-001")
            val variant = OfflineQualityVariant("https://cdn.example.org/p.m3u8", "480p", "480p", 480, 1_100_000)
            manager.startDownload(
                film = film,
                variant = variant,
                source = FilmSource(variant.url, film.url, "UA", isHls = true),
                subtitle = null
            )
            manager.awaitJobForTest(film.libraryKey)

            val paused = manager.recordFor(film)
            assertNotNull(paused)
            assertEquals(OfflineDownloadStatus.PAUSED, paused?.status)
            assertEquals(OfflineDownloadManager.LOW_STORAGE_MESSAGE, paused?.errorMessage)
            assertFalse(manager.hasEnoughFreeStorage())
            val movieDir = File(tmpDir, OfflineDownloadRules.folderNameFor(film.libraryKey))
            assertTrue(File(movieDir, "manifest_source.json").isFile)
            assertFalse("seg-1.ts must not be written when free space < 1 GB", File(movieDir, "seg-1.ts").exists())

            // 释放空间后继续下载：自动清除提示、复用已下分片并顺利完成
            simulatedFreeBytes.set(2L * 1024L * 1024L * 1024L)
            assertTrue(manager.hasEnoughFreeStorage())
            manager.resume(film.libraryKey)
            manager.awaitJobForTest(film.libraryKey)

            val done = manager.completedRecord(film.libraryKey)
            assertNotNull(done)
            assertEquals(OfflineDownloadStatus.COMPLETED, done?.status)
            assertNull(done?.errorMessage)
            assertEquals(2, done?.completedSegments)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun offlineDownload_resumeValidatesExistingSubtitleFileAndSyncsHasSubtitleFlag() = runBlocking {
        val validVtt = "WEBVTT\n\n00:00:01.000 --> 00:00:03.000\n你好\n".toByteArray(Charsets.UTF_8)
        val playlist = "#EXTM3U\n#EXTINF:5,\na.ts\n#EXTINF:5,\nb.ts\n#EXT-X-ENDLIST\n".toByteArray(Charsets.UTF_8)
        val segABytes = "seg-a-ok".toByteArray(Charsets.UTF_8)
        val segBBytes = "seg-b-ok".toByteArray(Charsets.UTF_8)
        val subUrl = "https://getav.live/api/subtitle-proxy?id=resume-sub"

        suspend fun runCase(
            caseName: String,
            mutatePausedSubtitle: (File) -> Unit,
            failSubtitleOnResume: Boolean
        ): Pair<OfflineMovieRecord, Int> {
            val dir = Files.createTempDirectory("getav-sub-resume-$caseName").toFile()
            val subFetches = AtomicInteger(0)
            val segADone = AtomicBoolean(false)
            val blockSegB = AtomicBoolean(true)
            val failSub = AtomicBoolean(false)
            try {
                val manager = OfflineDownloadManager(
                    rootDir = dir,
                    diskCache = null,
                    defaultUserAgentProvider = { "TestUA" },
                    cookieProvider = { null },
                    bytesFetcher = { url, _ ->
                        when {
                            url.endsWith(".m3u8") -> FetchedOfflineBytes(playlist, url)
                            url.endsWith("a.ts") -> {
                                segADone.set(true)
                                FetchedOfflineBytes(segABytes, url)
                            }
                            url.endsWith("b.ts") -> {
                                while (blockSegB.get()) Thread.sleep(10L)
                                FetchedOfflineBytes(segBBytes, url)
                            }
                            else -> throw IOException("Unexpected $url")
                        }
                    },
                    subtitleFetcher = { url, _ ->
                        subFetches.incrementAndGet()
                        if (failSub.get()) throw IOException("Simulated subtitle fetch failure")
                        FetchedOfflineBytes(validVtt, url)
                    }
                )
                val film = Film(url = "https://getav.live/zh/videos/$caseName", title = caseName)
                val variant = OfflineQualityVariant("https://cdn.example.org/p.m3u8", "480p", "480p", 480, 1_100_000)
                manager.startDownload(
                    film = film,
                    variant = variant,
                    source = FilmSource(variant.url, film.url, "UA", isHls = true),
                    subtitle = SubtitleTrack(url = subUrl, label = "AI 精校中字", lang = "zh")
                )
                val movieDir = File(dir, OfflineDownloadRules.folderNameFor(film.libraryKey))
                val vttFile = File(movieDir, "subtitle.vtt")
                var waited = 0
                while ((!segADone.get() || !vttFile.isFile || !File(movieDir, "seg-0.ts").isFile) && waited < 2000) {
                    delay(15L)
                    waited += 15
                }
                manager.pause(film.libraryKey)
                blockSegB.set(false)
                manager.awaitJobForTest(film.libraryKey)
                assertEquals(1, subFetches.get())

                mutatePausedSubtitle(vttFile)
                failSub.set(failSubtitleOnResume)
                manager.resume(film.libraryKey)
                manager.awaitJobForTest(film.libraryKey)
                val completed = manager.completedRecord(film.libraryKey)
                assertNotNull("case=$caseName must still complete video", completed)
                if (completed!!.hasSubtitle) {
                    assertArrayEquals("case=$caseName valid VTT expected", validVtt, vttFile.readBytes())
                } else {
                    assertFalse("case=$caseName invalid/missing subtitle must not leave file", vttFile.exists())
                }
                return completed to subFetches.get()
            } finally {
                dir.deleteRecursively()
            }
        }

        // 1. 正常 VTT：复用不重拉
        val (recValid, fetchesValid) = runCase("valid", {}, false)
        assertTrue(recValid.hasSubtitle)
        assertEquals(1, fetchesValid)

        // 2. 空文件：重新拉取并恢复 VTT
        val (recEmpty, fetchesEmpty) = runCase("empty", { it.writeBytes(ByteArray(0)) }, false)
        assertTrue(recEmpty.hasSubtitle)
        assertEquals(2, fetchesEmpty)

        // 3. 损坏的非空 HTML：头部校验不通过，重新拉取并恢复有效 VTT
        val (recHtml, fetchesHtml) = runCase("html", { it.writeBytes("<html>403 err</html>".toByteArray()) }, false)
        assertTrue(recHtml.hasSubtitle)
        assertEquals(2, fetchesHtml)

        // 4. 缺失字幕且续传拉取失败：视频 2/2 照常完成，hasSubtitle 准确清回 false
        val (recMissingFail, fetchesMissingFail) = runCase("missing-fail", { assertTrue(it.delete()) }, true)
        assertFalse(recMissingFail.hasSubtitle)
        assertEquals(2, fetchesMissingFail)
    }
}
