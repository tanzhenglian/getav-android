package io.github.tanzhenglian.getav.android

import io.github.tanzhenglian.getav.android.data.DirectoryFetchResult
import io.github.tanzhenglian.getav.android.data.DomainProbe
import io.github.tanzhenglian.getav.android.data.DomainProbeCoordinator
import io.github.tanzhenglian.getav.android.data.DomainProbeResult
import io.github.tanzhenglian.getav.android.data.DomainProbeStatus
import io.github.tanzhenglian.getav.android.data.DomainSelectionMode
import io.github.tanzhenglian.getav.android.data.DomainStore
import io.github.tanzhenglian.getav.android.data.OfficialDomain
import io.github.tanzhenglian.getav.android.data.SiteSnapshotState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DomainProbeTest {

    // D01 & D04: 仅解析 Official domains 容器内的链接，绝不扫描页面外链
    @Test
    fun parseOfficialDomainsFromHtml_extractsOnlyInsideOfficialContainer() {
        val html = """
            <html>
              <body>
                <header><a href="https://getav.info/zh/">发布页</a></header>
                <main>
                  <div class="card" aria-label="Official domains">
                    <div class="list">
                      <a href="https://getav.net/zh"><span>getav.net</span><span>主站</span></a>
                      <a href="https://getav.me/zh"><span>getav.me</span><span>备用</span></a>
                      <a href="https://getav.live/zh"><span>getav.live</span><span>备用</span></a>
                      <a href="https://getav.co/zh"><span>getav.co</span><span>备用</span></a>
                      <a href="https://getav.ws/zh"><span>getav.ws</span><span>备用</span></a>
                    </div>
                  </div>
                  <div class="community">
                    <a href="https://t.me/getav_official">Telegram</a>
                    <a href="https://evil.example.com/ad">Ad</a>
                  </div>
                </main>
              </body>
            </html>
        """.trimIndent()

        val parsed = DomainProbe.parseOfficialDomainsFromHtml(html)
        assertEquals(
            listOf(
                OfficialDomain("getav.net", "主站"),
                OfficialDomain("getav.me", "备用"),
                OfficialDomain("getav.live", "备用"),
                OfficialDomain("getav.co", "备用"),
                OfficialDomain("getav.ws", "备用")
            ),
            parsed
        )

        val okRes = DomainProbe.classifyDirectoryResponse(200, null, html)
        assertEquals(DirectoryFetchResult.Success(parsed), okRes)

        val cfRes = DomainProbe.classifyDirectoryResponse(
            403,
            "challenge",
            "<html><title>Just a moment...</title></html>"
        )
        assertEquals(DirectoryFetchResult.VerificationRequired, cfRes)

        val failRes = DomainProbe.classifyDirectoryResponse(503, null, "<html>Service Unavailable</html>")
        assertEquals(DirectoryFetchResult.Failed, failRes)
    }

    @Test
    fun classifyHttpResponse_distinguishesAvailableChallengeInvalidAndUnreachable() {
        val validBody = """<html><body><a href="/zh/videos/abc-123"><img src="https://static.worldstatic.com/a.avif"></a></body></html>"""
        val (okStatus, okMs) = DomainProbe.classifyHttpResponse(200, null, validBody, 128L)
        assertEquals(DomainProbeStatus.AVAILABLE, okStatus)
        assertEquals(128L, okMs)

        val cfBody = """<html><title>Just a moment...</title><div id="challenge-stage">Verify you are human</div></html>"""
        val (cfStatus, cfMs) = DomainProbe.classifyHttpResponse(403, "challenge", cfBody, 35L)
        assertEquals(DomainProbeStatus.VERIFICATION_REQUIRED, cfStatus)
        assertNull(cfMs)

        val (cfBodyOnlyStatus, cfBodyOnlyMs) = DomainProbe.classifyHttpResponse(200, null, cfBody, 40L)
        assertEquals(DomainProbeStatus.VERIFICATION_REQUIRED, cfBodyOnlyStatus)
        assertNull(cfBodyOnlyMs)

        val (invalidStatus, invalidMs) = DomainProbe.classifyHttpResponse(200, null, "<html><body>Nginx Welcome</body></html>", 22L)
        assertEquals(DomainProbeStatus.INVALID_PAGE, invalidStatus)
        assertNull(invalidMs)

        val (errStatus, errMs) = DomainProbe.classifyHttpResponse(502, null, "Bad Gateway", 15L)
        assertEquals(DomainProbeStatus.UNREACHABLE, errStatus)
        assertNull(errMs)
    }

    // D05 & D06: 备用站快于主站时选备用；人机验证不参与最快排序；同延迟保官方顺序
    @Test
    fun selectFastestAvailable_picksLowestLatencyAndExcludesNonAvailable() {
        val order = listOf("getav.net", "getav.me", "getav.live", "getav.ws")
        val results = mapOf(
            "getav.net" to DomainProbeResult("getav.net", DomainProbeStatus.VERIFICATION_REQUIRED, null),
            "getav.me" to DomainProbeResult("getav.me", DomainProbeStatus.AVAILABLE, 180L),
            "getav.live" to DomainProbeResult("getav.live", DomainProbeStatus.UNREACHABLE, null),
            "getav.ws" to DomainProbeResult("getav.ws", DomainProbeStatus.AVAILABLE, 75L)
        )
        assertEquals("getav.ws", DomainProbe.selectFastestAvailable(order, results))

        // 同延迟按官方发布顺序
        val tieResults = mapOf(
            "getav.net" to DomainProbeResult("getav.net", DomainProbeStatus.AVAILABLE, 120L),
            "getav.me" to DomainProbeResult("getav.me", DomainProbeStatus.AVAILABLE, 120L)
        )
        assertEquals("getav.net", DomainProbe.selectFastestAvailable(order, tieResults))

        // 全部不可用返回 null
        val noneResults = mapOf(
            "getav.net" to DomainProbeResult("getav.net", DomainProbeStatus.VERIFICATION_REQUIRED, null),
            "getav.me" to DomainProbeResult("getav.me", DomainProbeStatus.UNREACHABLE, null)
        )
        assertNull(DomainProbe.selectFastestAvailable(order, noneResults))
    }

    private fun createCoordinator(
        store: DomainStore,
        scope: TestScope,
        dispatcher: CoroutineDispatcher,
        prober: suspend (String) -> DomainProbeResult,
        directoryFetcher: suspend () -> List<OfficialDomain> = { emptyList() }
    ): DomainProbeCoordinator {
        return DomainProbeCoordinator(
            getSelectionMode = { store.selectionMode },
            getSelectionGeneration = { store.generation },
            getOfficialDomains = { store.officialDomains },
            getAllKnownHosts = { store.allKnownHosts },
            selectManualHost = { store.selectManual(it) },
            enableAutoModeAction = { store.enableAutoMode() },
            updateOfficialDomainsAction = { store.updateOfficialDomains(it) },
            applyAutoSelectedHostAction = { host, gen -> store.applyAutoSelectedHost(host, gen) },
            prober = prober,
            directoryFetcher = directoryFetcher,
            scope = scope,
            probeDispatcher = dispatcher
        )
    }

    // D05 & D06 端到端协调：自动选址切换到最快 AVAILABLE 备用站
    @Test
    fun coordinator_autoSelectsFastestAvailableBackup() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = DomainStore(
            initial = SiteSnapshotState(
                activeHost = "getav.live",
                selectionMode = DomainSelectionMode.AUTO,
                officialDomains = listOf(
                    OfficialDomain("getav.net", "主站"),
                    OfficialDomain("getav.live", "备用"),
                    OfficialDomain("getav.ws", "备用")
                )
            )
        )
        val coordinator = createCoordinator(
            store = store,
            scope = this,
            dispatcher = dispatcher,
            prober = { host ->
                when (host) {
                    "getav.net" -> DomainProbeResult(host, DomainProbeStatus.VERIFICATION_REQUIRED, null)
                    "getav.live" -> DomainProbeResult(host, DomainProbeStatus.AVAILABLE, 240L)
                    "getav.ws" -> DomainProbeResult(host, DomainProbeStatus.AVAILABLE, 65L)
                    else -> DomainProbeResult(host, DomainProbeStatus.UNREACHABLE, null)
                }
            }
        )

        coordinator.probeAtStartupIfAuto(canApplyNow = { true })
        advanceUntilIdle()

        assertEquals("getav.ws", store.activeHost)
        assertEquals(DomainSelectionMode.AUTO, store.selectionMode)
        assertEquals(65L, coordinator.probeResults.value["getav.ws"]?.latencyMs)
    }

    // D08: MANUAL 模式下重新测速只更新状态与耗时，绝不自动切换
    @Test
    fun coordinator_manualModeReprobeUpdatesResultsWithoutSwitching() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = DomainStore(
            initial = SiteSnapshotState(
                activeHost = "getav.net",
                selectionMode = DomainSelectionMode.MANUAL,
                officialDomains = listOf(
                    OfficialDomain("getav.net", "主站"),
                    OfficialDomain("getav.ws", "备用")
                )
            )
        )
        val coordinator = createCoordinator(
            store = store,
            scope = this,
            dispatcher = dispatcher,
            prober = { host ->
                when (host) {
                    "getav.net" -> DomainProbeResult(host, DomainProbeStatus.AVAILABLE, 300L)
                    "getav.ws" -> DomainProbeResult(host, DomainProbeStatus.AVAILABLE, 45L)
                    else -> DomainProbeResult(host, DomainProbeStatus.UNREACHABLE, null)
                }
            }
        )

        coordinator.reprobeNow()
        advanceUntilIdle()

        assertEquals("getav.net", store.activeHost)
        assertEquals(DomainSelectionMode.MANUAL, store.selectionMode)
        assertEquals(45L, coordinator.probeResults.value["getav.ws"]?.latencyMs)
    }

    // D09: 自动测速进行中用户手动选址 -> 取消自动测速且不被旧结果覆盖
    @Test
    fun coordinator_manualSelectCancelsInFlightAutoProbe() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val gate = CompletableDeferred<Unit>()
        val store = DomainStore(
            initial = SiteSnapshotState(
                activeHost = "getav.live",
                selectionMode = DomainSelectionMode.AUTO,
                officialDomains = listOf(
                    OfficialDomain("getav.net", "主站"),
                    OfficialDomain("getav.ws", "备用")
                )
            )
        )
        val coordinator = createCoordinator(
            store = store,
            scope = this,
            dispatcher = dispatcher,
            prober = { host ->
                gate.await()
                DomainProbeResult(host, DomainProbeStatus.AVAILABLE, if (host == "getav.ws") 30L else 120L)
            }
        )

        coordinator.probeAtStartupIfAuto(canApplyNow = { true })
        // 测速尚未完成时，用户手动选择 getav.net
        coordinator.selectManual("getav.net")
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals("getav.net", store.activeHost)
        assertEquals(DomainSelectionMode.MANUAL, store.selectionMode)
    }

    // 启动选址时若用户已进入详情页/搜索页，不打断当前页面
    @Test
    fun coordinator_startupProbeDoesNotInterruptSecondaryScreen() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = DomainStore(
            initial = SiteSnapshotState(
                activeHost = "getav.live",
                selectionMode = DomainSelectionMode.AUTO,
                officialDomains = listOf(
                    OfficialDomain("getav.live", "备用"),
                    OfficialDomain("getav.ws", "备用")
                )
            )
        )
        val coordinator = createCoordinator(
            store = store,
            scope = this,
            dispatcher = dispatcher,
            prober = { host ->
                DomainProbeResult(host, DomainProbeStatus.AVAILABLE, if (host == "getav.ws") 40L else 200L)
            }
        )

        coordinator.probeAtStartupIfAuto(canApplyNow = { false })
        advanceUntilIdle()

        assertEquals("getav.live", store.activeHost)
        assertEquals(40L, coordinator.probeResults.value["getav.ws"]?.latencyMs)
    }

    // 首次安装 AUTO 启动：静默从发布页拉取到官方域名后自动测速切换
    @Test
    fun coordinator_firstLaunchFetchesOfficialDomainsAndSelectsFastest() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = DomainStore(
            initial = SiteSnapshotState(
                activeHost = "getav.live",
                selectionMode = DomainSelectionMode.AUTO,
                officialDomains = emptyList()
            )
        )
        val coordinator = createCoordinator(
            store = store,
            scope = this,
            dispatcher = dispatcher,
            directoryFetcher = {
                listOf(
                    OfficialDomain("getav.net", "主站"),
                    OfficialDomain("getav.co", "备用")
                )
            },
            prober = { host ->
                DomainProbeResult(host, DomainProbeStatus.AVAILABLE, if (host == "getav.co") 55L else 190L)
            }
        )

        coordinator.probeAtStartupIfAuto(canApplyNow = { true })
        advanceUntilIdle()

        assertEquals(listOf("getav.net", "getav.co"), store.officialDomains.map { it.host })
        assertEquals("getav.co", store.activeHost)
    }

    // 全部地址不可用/需验证时给出明确提示并保持原地址不变
    @Test
    fun coordinator_allUnavailableSetsNoticeAndKeepsActiveHost() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = DomainStore(
            initial = SiteSnapshotState(
                activeHost = "getav.live",
                selectionMode = DomainSelectionMode.AUTO,
                officialDomains = listOf(OfficialDomain("getav.net", "主站"))
            )
        )
        val coordinator = createCoordinator(
            store = store,
            scope = this,
            dispatcher = dispatcher,
            prober = { host ->
                DomainProbeResult(host, DomainProbeStatus.VERIFICATION_REQUIRED, null)
            }
        )

        coordinator.reprobeNow()
        advanceUntilIdle()

        assertEquals("getav.live", store.activeHost)
        assertNotNull(coordinator.notice.value)
    }
}
