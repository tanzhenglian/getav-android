package io.github.tanzhenglian.getav.android.data

import android.os.SystemClock
import android.webkit.CookieManager
import io.github.tanzhenglian.getav.android.web.SiteFetcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.Reader
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume

enum class DomainProbeStatus {
    AVAILABLE,
    UNREACHABLE,
    VERIFICATION_REQUIRED,
    RATE_LIMITED,
    INVALID_PAGE
}

data class DomainProbeResult(
    val host: String,
    val status: DomainProbeStatus,
    val latencyMs: Long?
)

sealed class DirectoryFetchResult {
    data class Success(val domains: List<OfficialDomain>) : DirectoryFetchResult()
    data object VerificationRequired : DirectoryFetchResult()
    data object Failed : DirectoryFetchResult()
}

/**
 * 负责并发检测动态官方域名的真实首页可访问性与延迟，并在 AUTO 模式下选出最低延迟地址。
 */
object DomainProbe {
    private const val PROBE_TIMEOUT_SECONDS = 8L
    private const val MAX_BODY_READ_CHARS = 48 * 1024
    private const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val okHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(PROBE_TIMEOUT_SECONDS + 2L, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val challengeMarkers = listOf(
        "challenges.cloudflare.com",
        "/cdn-cgi/challenge-platform/",
        "id=\"challenge-stage\"",
        "id=\"challenge-running\"",
        "cf-turnstile",
        "just a moment",
        "verify you are human",
        "正在进行安全验证",
        "验证您是真人"
    )

    private val siteContentMarkers = listOf(
        "/zh/videos/",
        "/videos/",
        "worldstatic.com",
        "getav",
        "/zh/stars",
        "/zh/genres",
        "/zh/latest"
    )

    fun classifyHttpResponse(
        statusCode: Int,
        cfMitigatedHeader: String?,
        bodySample: String,
        elapsedMs: Long
    ): Pair<DomainProbeStatus, Long?> {
        // 优先识别限流与 IP 封禁页（含 HTTP 200 返回封禁提示的场景），绝不将其误判为可用站点
        if (statusCode == 429 || SiteFetcher.isIpBannedBody(bodySample)) {
            return DomainProbeStatus.RATE_LIMITED to null
        }
        val lowerBody = bodySample.lowercase(Locale.ROOT)
        val isCfHeader = cfMitigatedHeader?.contains("challenge", ignoreCase = true) == true
        val hasChallengeMarker = challengeMarkers.any { lowerBody.contains(it) }
        val hasSiteMarker = siteContentMarkers.any { lowerBody.contains(it) }

        if (isCfHeader || (hasChallengeMarker && !hasSiteMarker)) {
            return DomainProbeStatus.VERIFICATION_REQUIRED to null
        }
        if (statusCode in 200..299) {
            return if (hasSiteMarker) {
                DomainProbeStatus.AVAILABLE to elapsedMs.coerceAtLeast(1L)
            } else {
                DomainProbeStatus.INVALID_PAGE to null
            }
        }
        return DomainProbeStatus.UNREACHABLE to null
    }

    /**
     * 仅从 AVAILABLE 结果中选出延迟最低的域名；同延迟时保留官方发布顺序。
     * 主站与备用站平权，不给予主站额外优先级。
     */
    fun selectFastestAvailable(
        officialOrder: List<String>,
        results: Map<String, DomainProbeResult>
    ): String? {
        var bestHost: String? = null
        var bestLatency = Long.MAX_VALUE
        for (host in officialOrder) {
            val probe = results[host] ?: continue
            if (probe.status != DomainProbeStatus.AVAILABLE) continue
            val latency = probe.latencyMs ?: continue
            if (latency < bestLatency) {
                bestLatency = latency
                bestHost = host
            }
        }
        return bestHost
    }

    suspend fun probeHost(host: String): DomainProbeResult = withContext(Dispatchers.IO) {
        val normalized = SiteRules.normalizeHost(host)
            ?: return@withContext DomainProbeResult(host, DomainProbeStatus.UNREACHABLE, null)
        val url = "https://$normalized/zh"
        val startedMs = SystemClock.elapsedRealtime()
        try {
            val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
            val reqBuilder = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", DEFAULT_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .header("Cache-Control", "no-cache")
            if (!cookie.isNullOrEmpty()) {
                reqBuilder.header("Cookie", cookie)
            }
            val call = okHttp.newCall(reqBuilder.build())
            suspendCancellableCoroutine { cont ->
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (!cont.isActive) return
                        cont.resume(DomainProbeResult(host = normalized, status = DomainProbeStatus.UNREACHABLE, latencyMs = null))
                    }

                    override fun onResponse(call: Call, response: Response) {
                        val result = try {
                            response.use { resp ->
                                val cfMitigated = resp.header("cf-mitigated")
                                val bodySample = readPrefix(resp.body?.charStream(), MAX_BODY_READ_CHARS)
                                val elapsed = SystemClock.elapsedRealtime() - startedMs
                                val (status, latency) = classifyHttpResponse(
                                    statusCode = resp.code,
                                    cfMitigatedHeader = cfMitigated,
                                    bodySample = bodySample,
                                    elapsedMs = elapsed
                                )
                                DomainProbeResult(host = normalized, status = status, latencyMs = latency)
                            }
                        } catch (_: Throwable) {
                            DomainProbeResult(host = normalized, status = DomainProbeStatus.UNREACHABLE, latencyMs = null)
                        }
                        if (cont.isActive) {
                            cont.resume(result)
                        }
                    }
                })
            }
        } catch (_: Throwable) {
            DomainProbeResult(host = normalized, status = DomainProbeStatus.UNREACHABLE, latencyMs = null)
        }
    }

    /**
     * 仅解析发布页 HTML 中 `aria-label="Official domains"`（或对应官方域名容器）内部的 `<a>` 链接。
     * 绝不扫描整页文本或其它区域。
     */
    fun parseOfficialDomainsFromHtml(html: String): List<OfficialDomain> {
        if (html.isBlank()) return emptyList()
        val containerRegex = Regex(
            """<([a-zA-Z][a-zA-Z0-9]*)\b[^>]*aria-label\s*=\s*["']\s*(?:official\s+domains|官方域名|官方地址)\s*["'][^>]*>""",
            setOf(RegexOption.IGNORE_CASE)
        )
        val startMatch = containerRegex.find(html) ?: return emptyList()
        val tagName = startMatch.groupValues[1]
        val contentStart = startMatch.range.last + 1

        // 沿同名标签深度平衡定位该容器的闭合边界
        val tagTokenRegex = Regex("""<(/?)$tagName\b[^>]*>""", setOf(RegexOption.IGNORE_CASE))
        var depth = 1
        var contentEnd = html.length
        for (m in tagTokenRegex.findAll(html, contentStart)) {
            val isClosing = m.groupValues[1] == "/"
            val isSelfClosing = !isClosing && m.value.endsWith("/>")
            if (isClosing) {
                depth--
                if (depth == 0) {
                    contentEnd = m.range.first
                    break
                }
            } else if (!isSelfClosing) {
                depth++
            }
        }
        val regionHtml = html.substring(contentStart, contentEnd)
        val anchorRegex = Regex(
            """<a\b[^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val rawEntries = mutableListOf<RawOfficialDomainEntry>()
        for (m in anchorRegex.findAll(regionHtml)) {
            val href = m.groupValues[1].trim()
            val innerText = m.groupValues[2]
                .replace(Regex("""<[^>]+>"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            val label = when {
                innerText.contains("主站") || innerText.contains("Primary", ignoreCase = true) -> "主站"
                innerText.contains("备用") || innerText.contains("備用") || innerText.contains("Backup", ignoreCase = true) -> "备用"
                else -> ""
            }
            rawEntries.add(RawOfficialDomainEntry(url = href, label = label))
        }
        return SiteRules.parseOfficialDomains(rawEntries)
    }

    /**
     * 判断发布页 HTTP 响应：解析成功返回官方域名，命中 Cloudflare 验证返回 VerificationRequired，其余返回 Failed。
     */
    fun classifyDirectoryResponse(
        statusCode: Int,
        cfMitigatedHeader: String?,
        bodySample: String
    ): DirectoryFetchResult {
        val isCfHeader = cfMitigatedHeader?.contains("challenge", ignoreCase = true) == true
        val parsed = if (statusCode in 200..299) parseOfficialDomainsFromHtml(bodySample) else emptyList()
        if (parsed.isNotEmpty()) {
            return DirectoryFetchResult.Success(parsed)
        }
        val lowerBody = bodySample.lowercase(Locale.ROOT)
        val hasChallengeMarker = challengeMarkers.any { lowerBody.contains(it) }
        if (isCfHeader || hasChallengeMarker) {
            return DirectoryFetchResult.VerificationRequired
        }
        return DirectoryFetchResult.Failed
    }

    /**
     * 后台静默拉取官方发布页（复用 WebView Cookie），仅遇到人机验证时才返回 VerificationRequired。
     */
    suspend fun fetchOfficialDomainsDetailed(): DirectoryFetchResult = withContext(Dispatchers.IO) {
        val url = SiteRules.directoryPageUrl
        try {
            val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
            val reqBuilder = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", DEFAULT_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .header("Cache-Control", "no-cache")
            if (!cookie.isNullOrEmpty()) {
                reqBuilder.header("Cookie", cookie)
            }
            okHttp.newCall(reqBuilder.build()).execute().use { resp ->
                val cfMitigated = resp.header("cf-mitigated")
                val body = readPrefix(resp.body?.charStream(), MAX_BODY_READ_CHARS * 2)
                classifyDirectoryResponse(
                    statusCode = resp.code,
                    cfMitigatedHeader = cfMitigated,
                    bodySample = body
                )
            }
        } catch (_: Throwable) {
            DirectoryFetchResult.Failed
        }
    }

    /**
     * 启动阶段静默拉取官方发布页（复用 WebView Cookie）。
     * 若遇 Cloudflare 拦截或网络异常直接返回空列表，不弹窗打断启动。
     */
    suspend fun fetchOfficialDomainsFromDirectory(): List<OfficialDomain> {
        return when (val res = fetchOfficialDomainsDetailed()) {
            is DirectoryFetchResult.Success -> res.domains
            DirectoryFetchResult.VerificationRequired,
            DirectoryFetchResult.Failed -> emptyList()
        }
    }

    private fun readPrefix(reader: Reader?, maxChars: Int): String {
        if (reader == null) return ""
        val buf = CharArray(4096)
        val sb = StringBuilder()
        var total = 0
        while (total < maxChars) {
            val read = reader.read(buf, 0, minOf(buf.size, maxChars - total))
            if (read <= 0) break
            sb.append(buf, 0, read)
            total += read
        }
        return sb.toString()
    }
}

/**
 * 可测试的动态官方域名测速协调器，负责取消竞态、手动锁定与自动选址。
 */
class DomainProbeCoordinator(
    private val getSelectionMode: () -> DomainSelectionMode,
    private val getSelectionGeneration: () -> Long,
    private val getOfficialDomains: () -> List<OfficialDomain>,
    private val getAllKnownHosts: () -> List<String>,
    private val selectManualHost: (String) -> Boolean,
    private val enableAutoModeAction: () -> Long,
    private val updateOfficialDomainsAction: (List<OfficialDomain>) -> List<OfficialDomain>,
    private val applyAutoSelectedHostAction: (String, Long) -> Boolean,
    private val prober: suspend (String) -> DomainProbeResult,
    private val directoryFetcher: suspend () -> List<OfficialDomain> = { emptyList() },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val probeDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _probeResults = MutableStateFlow<Map<String, DomainProbeResult>>(emptyMap())
    val probeResults: StateFlow<Map<String, DomainProbeResult>> = _probeResults.asStateFlow()

    private val _isProbing = MutableStateFlow(false)
    val isProbing: StateFlow<Boolean> = _isProbing.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private var activeProbeJob: Job? = null
    private val probeTokenSeq = AtomicLong(0L)
    private val probeMutex = Mutex()

    fun selectManual(host: String): Boolean {
        cancelProbing()
        _notice.value = null
        return selectManualHost(host)
    }

    fun cancelProbing() {
        probeTokenSeq.incrementAndGet()
        activeProbeJob?.cancel()
        activeProbeJob = null
        _isProbing.value = false
    }

    fun enableAutoAndProbe(canApplyNow: () -> Boolean = { true }): Job? {
        val gen = enableAutoModeAction()
        _notice.value = null
        val hosts = probeTargetHosts()
        if (hosts.isEmpty()) return null
        return launchProbe(hosts = hosts, generation = gen, allowAutoSwitch = true, canApplyNow = canApplyNow)
    }

    fun onOfficialDomainsUpdated(
        domains: List<OfficialDomain>,
        canApplyNow: () -> Boolean = { true }
    ): Job? {
        val updated = updateOfficialDomainsAction(domains)
        if (updated.isEmpty()) return null
        val isAuto = getSelectionMode() == DomainSelectionMode.AUTO
        val gen = getSelectionGeneration()
        return launchProbe(
            hosts = updated.map { it.host },
            generation = gen,
            allowAutoSwitch = isAuto,
            canApplyNow = canApplyNow
        )
    }

    fun reprobeNow(canApplyNow: () -> Boolean = { true }): Job? {
        val hosts = probeTargetHosts()
        if (hosts.isEmpty()) {
            _notice.value = "请先从官方发布页刷新地址。"
            return null
        }
        val isAuto = getSelectionMode() == DomainSelectionMode.AUTO
        val gen = getSelectionGeneration()
        return launchProbe(
            hosts = hosts,
            generation = gen,
            allowAutoSwitch = isAuto,
            canApplyNow = canApplyNow
        )
    }

    fun probeAtStartupIfAuto(canApplyNow: () -> Boolean): Job? {
        if (getSelectionMode() != DomainSelectionMode.AUTO) return null
        val gen = getSelectionGeneration()
        val cachedOfficial = getOfficialDomains().map { it.host }
        if (cachedOfficial.isNotEmpty()) {
            return launchProbe(
                hosts = cachedOfficial,
                generation = gen,
                allowAutoSwitch = true,
                canApplyNow = canApplyNow
            )
        }
        val token = probeTokenSeq.incrementAndGet()
        activeProbeJob?.cancel()
        _probeResults.value = emptyMap()
        _isProbing.value = true
        _notice.value = null
        val job = scope.launch {
            try {
                probeMutex.withLock {
                    if (!isActive || probeTokenSeq.get() != token) return@withLock
                    val fetched = withContext(probeDispatcher) { directoryFetcher() }
                    if (!isActive || probeTokenSeq.get() != token || fetched.isEmpty()) return@withLock
                    val updated = updateOfficialDomainsAction(fetched)
                    if (updated.isEmpty()) return@withLock
                    val stillAuto = getSelectionMode() == DomainSelectionMode.AUTO
                    if (!stillAuto || getSelectionGeneration() != gen) return@withLock
                    runProbeAndMaybeApply(
                        hosts = updated.map { it.host },
                        generation = gen,
                        token = token,
                        allowAutoSwitch = true,
                        canApplyNow = canApplyNow
                    )
                }
            } finally {
                if (probeTokenSeq.get() == token) {
                    _isProbing.value = false
                }
            }
        }
        activeProbeJob = job
        return job
    }

    private fun probeTargetHosts(): List<String> {
        val official = getOfficialDomains().map { it.host }
        if (official.isNotEmpty()) return official
        return getAllKnownHosts()
    }

    private fun launchProbe(
        hosts: List<String>,
        generation: Long,
        allowAutoSwitch: Boolean,
        canApplyNow: () -> Boolean
    ): Job {
        val token = probeTokenSeq.incrementAndGet()
        activeProbeJob?.cancel()
        _probeResults.value = emptyMap()
        _isProbing.value = true
        _notice.value = null
        val job = scope.launch {
            try {
                // 使用互斥锁确保前一轮在途测速彻底退出后新一轮才开始，彻底杜绝跨轮并发重叠
                probeMutex.withLock {
                    if (!coroutineContext.isActive || probeTokenSeq.get() != token) return@withLock
                    runProbeAndMaybeApply(
                        hosts = hosts,
                        generation = generation,
                        token = token,
                        allowAutoSwitch = allowAutoSwitch,
                        canApplyNow = canApplyNow
                    )
                }
            } finally {
                if (probeTokenSeq.get() == token) {
                    _isProbing.value = false
                }
            }
        }
        activeProbeJob = job
        return job
    }

    private suspend fun runProbeAndMaybeApply(
        hosts: List<String>,
        generation: Long,
        token: Long,
        allowAutoSwitch: Boolean,
        canApplyNow: () -> Boolean
    ) {
        val resultsMap = LinkedHashMap<String, DomainProbeResult>()
        var hitRateLimit = false
        // 严格串行逐个探测各官方域名，遇到 429/IP 封禁立刻停止剩余探测且不自动换站刷新首页
        for (host in hosts) {
            if (!coroutineContext.isActive || probeTokenSeq.get() != token) return
            val res = withContext(probeDispatcher) {
                prober(host)
            }
            if (!coroutineContext.isActive || probeTokenSeq.get() != token) return
            resultsMap[res.host] = res
            _probeResults.value = _probeResults.value + (res.host to res)
            if (res.status == DomainProbeStatus.RATE_LIMITED) {
                hitRateLimit = true
                break
            }
        }
        if (!coroutineContext.isActive || probeTokenSeq.get() != token) return

        if (hitRateLimit) {
            _notice.value = "当前 IP 访问受限，已停止继续测速，请切换网络或代理节点后重试。"
            return
        }

        val best = DomainProbe.selectFastestAvailable(hosts, resultsMap)
        if (best != null) {
            if (allowAutoSwitch && canApplyNow()) {
                applyAutoSelectedHostAction(best, generation)
            }
        } else {
            val anyNeedVerify = resultsMap.values.any { it.status == DomainProbeStatus.VERIFICATION_REQUIRED }
            _notice.value = if (anyNeedVerify) {
                "部分官方地址需要人机验证，可手动选择后完成验证，或添加自定义地址。"
            } else {
                "当前网络下暂未检测到可直接访问的官方地址，请重试或添加自定义地址。"
            }
        }
    }
}

/**
 * 全局应用级协调器，绑定到 Site 与真实网络探测。
 */
object DomainAutoSelector {
    private val coordinator = DomainProbeCoordinator(
        getSelectionMode = { Site.selectionMode },
        getSelectionGeneration = { Site.selectionGeneration },
        getOfficialDomains = { Site.officialDomains },
        getAllKnownHosts = { Site.domains },
        selectManualHost = { Site.selectManual(it) },
        enableAutoModeAction = { Site.enableAutoMode() },
        updateOfficialDomainsAction = { Site.updateOfficialDomains(it) },
        applyAutoSelectedHostAction = { host, gen -> Site.applyAutoSelectedHost(host, gen) },
        prober = { DomainProbe.probeHost(it) },
        directoryFetcher = { DomainProbe.fetchOfficialDomainsFromDirectory() }
    )

    val probeResults: StateFlow<Map<String, DomainProbeResult>> get() = coordinator.probeResults
    val isProbing: StateFlow<Boolean> get() = coordinator.isProbing
    val notice: StateFlow<String?> get() = coordinator.notice

    fun selectManual(host: String): Boolean = coordinator.selectManual(host)

    fun cancelProbing() = coordinator.cancelProbing()

    fun enableAutoAndProbe(canApplyNow: () -> Boolean = { true }) {
        coordinator.enableAutoAndProbe(canApplyNow)
    }

    fun onOfficialDomainsUpdated(
        domains: List<OfficialDomain>,
        canApplyNow: () -> Boolean = { true }
    ) {
        coordinator.onOfficialDomainsUpdated(domains, canApplyNow)
    }

    fun reprobeNow(canApplyNow: () -> Boolean = { true }) {
        coordinator.reprobeNow(canApplyNow)
    }

    fun probeAtStartupIfAuto(canApplyNow: () -> Boolean) {
        coordinator.probeAtStartupIfAuto(canApplyNow)
    }
}
