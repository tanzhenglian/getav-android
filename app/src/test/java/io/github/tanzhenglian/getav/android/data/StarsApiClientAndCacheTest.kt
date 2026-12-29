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
import io.github.tanzhenglian.getav.android.web.JsonFetchOutcome
import io.github.tanzhenglian.getav.android.web.MediaPlaybackDecisions
import io.github.tanzhenglian.getav.android.web.NoRateLimitRetryLoadErrorHandlingPolicy
import io.github.tanzhenglian.getav.android.web.PlaybackTimeline
import io.github.tanzhenglian.getav.android.web.PlayerCenterControlState
import io.github.tanzhenglian.getav.android.web.PlayerHttpRecovery
import io.github.tanzhenglian.getav.android.web.SiteFetcher
import io.github.tanzhenglian.getav.android.web.VideoQualitySelection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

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
        assertTrue(MediaPlaybackDecisions.shouldUseFastStart480p(VideoQualitySelection.Highest, excerptLengthSec = null))
        assertFalse(MediaPlaybackDecisions.shouldUseFastStart480p(VideoQualitySelection.Auto, excerptLengthSec = null))
        assertFalse(MediaPlaybackDecisions.shouldUseFastStart480p(VideoQualitySelection.Highest, excerptLengthSec = 10.0))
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
}
