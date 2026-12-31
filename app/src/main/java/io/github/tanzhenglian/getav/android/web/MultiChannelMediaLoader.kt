package io.github.tanzhenglian.getav.android.web

import android.net.Uri
import android.util.Log
import android.webkit.CookieManager
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import io.github.tanzhenglian.getav.android.data.OfflineDownloadRules
import io.github.tanzhenglian.getav.android.data.Site
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.URI
import java.util.LinkedHashMap
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.max
import kotlin.math.min

/**
 * 跨影片共享的多通道 CDN 连接池：维护 4 个彼此独立的 OkHttpClient（独立 ConnectionPool 与 Dispatcher），
 * 打破单个连接池在 HTTP/2 下将同一 CDN 域名所有分片挤进单条 TCP 连接的丢包掉速瓶颈；
 * 同时跟踪各通道健康度，慢通道自动冷却 20 秒并立即回收重建其底层连接池，避免冷却结束后继续复用限速僵尸连接。
 */
internal object MultiChannelOkHttpPool {
    const val CHANNEL_COUNT = 4
    private const val DEFAULT_SLOW_COOLDOWN_MS = 20_000L

    private fun createChannelClient(): OkHttpClient {
        val dispatcher = Dispatcher().apply {
            maxRequests = 8
            maxRequestsPerHost = 4
        }
        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(4, 5, TimeUnit.MINUTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val channelClients: AtomicReferenceArray<OkHttpClient> by lazy {
        AtomicReferenceArray(Array(CHANNEL_COUNT) { createChannelClient() })
    }

    val channels: List<OkHttpClient>
        get() = List(CHANNEL_COUNT) { idx -> channelClients.get(idx) }

    private val nextIndex = AtomicInteger(0)
    private val slowUntilMs = AtomicLongArray(CHANNEL_COUNT)

    fun markSlotSlow(index: Int, cooldownMs: Long = DEFAULT_SLOW_COOLDOWN_MS) {
        val slot = Math.floorMod(index, CHANNEL_COUNT)
        val now = System.currentTimeMillis()
        val until = now + cooldownMs
        var newlyCooled = false
        while (true) {
            val cur = slowUntilMs.get(slot)
            if (cur >= until) return
            if (slowUntilMs.compareAndSet(slot, cur, until)) {
                newlyCooled = cur <= now
                break
            }
        }
        if (newlyCooled) {
            val oldClient = channelClients.getAndSet(slot, createChannelClient())
            runCatching { oldClient.connectionPool.evictAll() }
            runCatching { Log.i("GetAV", "MultiChannel SLOT_RECYCLE: slot=$slot cooldownMs=$cooldownMs") }
        }
    }

    internal fun resetSlowCooldownsForTest() {
        for (i in 0 until CHANNEL_COUNT) {
            slowUntilMs.set(i, 0L)
        }
    }

    fun nextChannelIndex(excluding: Int = -1): Int {
        val now = System.currentTimeMillis()
        val start = Math.floorMod(nextIndex.getAndIncrement(), CHANNEL_COUNT)
        // 优先挑选未处于慢速冷却期的健康通道
        for (offset in 0 until CHANNEL_COUNT) {
            val slot = (start + offset) % CHANNEL_COUNT
            if (slot == excluding) continue
            if (slowUntilMs.get(slot) <= now) {
                return slot
            }
        }
        // 所有通道都在冷却期时，退回选择冷却最早结束的非排除通道
        var bestSlot = (start) % CHANNEL_COUNT
        var earliestUntil = Long.MAX_VALUE
        for (offset in 0 until CHANNEL_COUNT) {
            val slot = (start + offset) % CHANNEL_COUNT
            if (slot == excluding) continue
            val until = slowUntilMs.get(slot)
            if (until < earliestUntil) {
                earliestUntil = until
                bestSlot = slot
            }
        }
        return bestSlot
    }

    fun clientAt(index: Int): OkHttpClient = channelClients.get(Math.floorMod(index, CHANNEL_COUNT))
}

internal data class HlsSegmentEntry(
    val url: String,
    val startSeconds: Double,
    val durationSeconds: Double
)

/**
 * HLS 媒体播放列表分片地址与时间轴解析工具：仅提取 `#EXTINF:` 对应的媒体分片并累计起止秒数，
 * 用于断点续播直奔目标分片以及分片预取索引（绝不把 `.key` 等非分片请求混入预取锚点）。
 */
internal object HlsManifestParser {
    fun extractSegments(manifestText: String, baseUrl: String): List<HlsSegmentEntry> {
        val baseUri = runCatching { URI(baseUrl) }.getOrNull() ?: return emptyList()
        val result = ArrayList<HlsSegmentEntry>()
        var pendingDuration: Double? = null
        var elapsed = 0.0
        for (rawLine in manifestText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val rawDur = line.substring(8).substringBefore(',').trim()
                pendingDuration = rawDur.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                continue
            }
            if (line.startsWith("#")) continue
            val duration = pendingDuration ?: continue
            pendingDuration = null
            val resolved = runCatching { baseUri.resolve(line).toASCIIString() }.getOrNull()
            if (!resolved.isNullOrBlank() &&
                (resolved.startsWith("https://", true) || resolved.startsWith("http://", true))
            ) {
                result.add(
                    HlsSegmentEntry(
                        url = resolved,
                        startSeconds = elapsed,
                        durationSeconds = duration
                    )
                )
                elapsed += duration
            }
        }
        return result
    }

    fun extractSegmentUrls(manifestText: String, baseUrl: String): List<String> =
        extractSegments(manifestText, baseUrl).map { it.url }

    fun findSegmentIndexForTime(segments: List<HlsSegmentEntry>, targetSeconds: Double): Int {
        if (segments.isEmpty()) return -1
        if (!targetSeconds.isFinite() || targetSeconds <= 0.0) return 0
        var low = 0
        var high = segments.lastIndex
        while (low < high) {
            val mid = (low + high) ushr 1
            val seg = segments[mid]
            if (targetSeconds < seg.startSeconds + seg.durationSeconds) {
                high = mid
            } else {
                low = mid + 1
            }
        }
        return low
    }
}

/**
 * 支持边下边吐的流式分片缓冲：预取线程持续写入收到的字节块，播放器命中在途预取时立刻实时读取，
 * 无需等待整片 2–4MB 下完才输出首字节。
 */
internal class StreamingSegmentBuffer(
    private val maxCacheBytes: Int = MAX_CACHED_SEGMENT_BYTES
) {
    private val lock = Object()
    private val chunks = ArrayList<ByteArray?>()
    private var totalWritten = 0
    private var retainedBytes = 0
    private var cursorIndex = 0
    private var releasedUpTo = 0
    private var responseReady = false
    private var completed = false
    private var aborted = false
    private var cacheable = true
    private var responseCode = 0
    private var responseMessage: String? = null
    private var responseHeaders: Map<String, List<String>> = emptyMap()
    private var contentLength: Long = C.LENGTH_UNSET.toLong()
    private var errorBody: ByteArray = ByteArray(0)
    private var failure: IOException? = null

    fun onResponseHeaders(
        code: Int,
        message: String?,
        headers: Map<String, List<String>>,
        length: Long
    ) {
        synchronized(lock) {
            responseCode = code
            responseMessage = message
            responseHeaders = headers
            contentLength = length
            responseReady = true
            lock.notifyAll()
        }
    }

    fun onHttpError(
        code: Int,
        message: String?,
        headers: Map<String, List<String>>,
        body: ByteArray
    ) {
        synchronized(lock) {
            responseCode = code
            responseMessage = message
            responseHeaders = headers
            errorBody = body
            responseReady = true
            completed = true
            cacheable = false
            lock.notifyAll()
        }
    }

    /**
     * 写入新收到的字节块；
     * - 超过 `maxCacheBytes` 且尚未被播放器挂载时立刻拒收并停止复制，防止大分片无界涨内存；
     * - 已被播放器挂载时释放已读块并施加反压，确保常驻内存严格受 `maxCacheBytes` 约束。
     */
    fun appendChunk(bytes: ByteArray, length: Int, isAttached: () -> Boolean = { true }): Boolean {
        if (length <= 0) return true
        synchronized(lock) {
            if (aborted) return false
            if (totalWritten + length > maxCacheBytes) {
                cacheable = false
                releaseConsumedLocked()
                if (!isAttached()) {
                    return false
                }
                while (!aborted && retainedBytes > 0 && retainedBytes + length > maxCacheBytes) {
                    if (!isAttached()) {
                        return false
                    }
                    try {
                        lock.wait(50L)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return false
                    }
                    releaseConsumedLocked()
                }
                if (aborted) return false
            }
            val copy = bytes.copyOf(length)
            chunks.add(copy)
            totalWritten += length
            retainedBytes += length
            lock.notifyAll()
            return cacheable
        }
    }

    private fun releaseConsumedLocked() {
        while (releasedUpTo < cursorIndex && releasedUpTo < chunks.size) {
            val consumed = chunks[releasedUpTo]
            if (consumed != null) {
                retainedBytes -= consumed.size
                chunks[releasedUpTo] = null
            }
            releasedUpTo++
        }
    }

    internal fun retainedBytesForTest(): Int = synchronized(lock) { retainedBytes }

    fun markCompleted() {
        synchronized(lock) {
            completed = true
            responseReady = true
            lock.notifyAll()
        }
    }

    fun markFailed(error: IOException) {
        synchronized(lock) {
            failure = error
            cacheable = false
            completed = true
            responseReady = true
            lock.notifyAll()
        }
    }

    fun abort() {
        synchronized(lock) {
            aborted = true
            cacheable = false
            completed = true
            responseReady = true
            chunks.clear()
            retainedBytes = 0
            lock.notifyAll()
        }
    }

    fun isFinished(): Boolean = synchronized(lock) { completed }

    fun snapshotForCache(): CachedSegment? = synchronized(lock) {
        if (!completed || aborted || !cacheable || failure != null || responseCode !in 200..299 || totalWritten <= 0) {
            return null
        }
        val merged = ByteArray(totalWritten)
        var offset = 0
        for (chunk in chunks) {
            if (chunk == null) return null
            System.arraycopy(chunk, 0, merged, offset, chunk.size)
            offset += chunk.size
        }
        CachedSegment(
            responseHeaders = responseHeaders,
            data = merged
        )
    }

    data class ResponseMeta(
        val code: Int,
        val message: String?,
        val headers: Map<String, List<String>>,
        val contentLength: Long,
        val errorBody: ByteArray
    )

    @Throws(IOException::class)
    fun awaitResponseMeta(isClosed: () -> Boolean): ResponseMeta {
        synchronized(lock) {
            while (!responseReady && !isClosed()) {
                try {
                    lock.wait(250L)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("Interrupted while waiting for segment headers")
                }
            }
            if (isClosed()) {
                throw InterruptedIOException("DataSource closed")
            }
            failure?.let { throw it }
            if (aborted) {
                throw InterruptedIOException("Prefetch aborted")
            }
            return ResponseMeta(
                code = responseCode,
                message = responseMessage,
                headers = responseHeaders,
                contentLength = contentLength,
                errorBody = errorBody
            )
        }
    }

    fun openCursor(): Cursor = Cursor()

    inner class Cursor {
        private var chunkIndex = 0
        private var chunkOffset = 0

        @Throws(IOException::class)
        fun read(target: ByteArray, offset: Int, maxLength: Int, isClosed: () -> Boolean): Int {
            if (maxLength == 0) return 0
            synchronized(lock) {
                while (true) {
                    if (isClosed()) {
                        throw InterruptedIOException("DataSource closed")
                    }
                    if (chunkIndex < chunks.size) {
                        val current = chunks[chunkIndex]
                        if (current == null) {
                            chunkIndex++
                            chunkOffset = 0
                            cursorIndex = max(cursorIndex, chunkIndex)
                            continue
                        }
                        val available = current.size - chunkOffset
                        val toCopy = min(available, maxLength)
                        System.arraycopy(current, chunkOffset, target, offset, toCopy)
                        chunkOffset += toCopy
                        if (chunkOffset >= current.size) {
                            chunkIndex++
                            chunkOffset = 0
                            cursorIndex = max(cursorIndex, chunkIndex)
                            if (!cacheable) {
                                releaseConsumedLocked()
                                lock.notifyAll()
                            }
                        }
                        return toCopy
                    }
                    failure?.let { throw it }
                    if (aborted) {
                        throw InterruptedIOException("Prefetch aborted")
                    }
                    if (completed) {
                        return C.RESULT_END_OF_INPUT
                    }
                    try {
                        lock.wait(250L)
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw InterruptedIOException("Interrupted while reading streaming segment")
                    }
                }
            }
        }
    }

    companion object {
        const val MAX_CACHED_SEGMENT_BYTES = 8 * 1024 * 1024
    }
}

internal data class CachedSegment(
    val responseHeaders: Map<String, List<String>>,
    val data: ByteArray,
    val finalUrl: String? = null
)

/**
 * 面向 ExoPlayer 的多通道优先级媒体加载器：
 * 1. 4 个独立 OkHttpClient 连接池轮询分发，打破 HTTP/2 单条 TCP 丢包掉速瓶颈；
 * 2. 提前异步预热主清 Manifest 并做在途去重 + 内存缓存（自动 gzip 压缩），消除重复下载与起播空等；
 * 3. 解析 `#EXTINF:` 时间轴，断点续播时直接预热目标续播分片而非第 0 片；
 * 4. 当前播放分片绝对优先：前台分片传输期间绝不新开后台预取抢带宽；前台片下完后在独立通道上串行预取后 1～2 片，命中在途预取即时流式边下边吐；
 * 5. 严格防封：绝不对 GetAV 主站域名发起预取，遇 HTTP 429 或 403 IP_BANNED 立即熔断全部预取。
 */
@OptIn(UnstableApi::class)
internal class MultiChannelMediaLoader(
    private val filmSource: FilmSource,
    private val syntheticMasterUrl: String,
    private val initialResumeSeconds: Double = 0.0,
    private val enablePrefetch: Boolean = true,
    private val diskCache: VideoDiskCache? = null,
    private val bypassManifestDiskCache: Boolean = false,
    private val prefetchTransferListener: TransferListener? = null,
    private val cookieProvider: (String) -> String? = { url ->
        runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
    }
) : DataSource.Factory {

    private data class SegmentLocation(
        val playlistUrl: String,
        val index: Int
    )

    private sealed class ManifestFetchOutcome {
        data class Success(val segment: CachedSegment) : ManifestFetchOutcome()
        data class HttpError(
            val code: Int,
            val message: String?,
            val headers: Map<String, List<String>>,
            val errorBody: ByteArray
        ) : ManifestFetchOutcome()
        data class Failed(val error: IOException) : ManifestFetchOutcome()
    }

    private data class HedgedHttpResponse(
        val call: Call,
        val response: Response,
        val channelIndex: Int
    )

    private class PrefetchHandle(
        val url: String,
        val playlistUrl: String,
        val segmentIndex: Int,
        val channelIndex: Int,
        val urgent: Boolean,
        val buffer: StreamingSegmentBuffer
    ) {
        @Volatile
        var call: Call? = null
        @Volatile
        var hedgeCancelAction: (() -> Unit)? = null
        val attached = AtomicBoolean(false)
        val cancelled = AtomicBoolean(false)

        fun cancel() {
            if (cancelled.compareAndSet(false, true)) {
                hedgeCancelAction?.invoke()
                call?.cancel()
                buffer.abort()
            }
        }
    }

    private val released = AtomicBoolean(false)
    private val rateLimited = AtomicBoolean(false)
    private val activeForegroundCount = AtomicInteger(0)

    @Volatile
    private var lastRequestedSegmentUrl: String? = null
    @Volatile
    private var lastActivePlaylistUrl: String? = null
    @Volatile
    private var lastChannelIndex: Int = 0
    @Volatile
    private var pendingSeekTargetUrl: String? = null
    @Volatile
    private var pendingSeekPlaylistUrl: String? = null

    internal var onPrefetchNetworkSampleForTest: ((String, Long) -> Unit)? = null

    private val prefetchMetricSource: DataSource = object : DataSource {
        override fun addTransferListener(transferListener: TransferListener) {}
        override fun open(dataSpec: DataSpec): Long = C.LENGTH_UNSET.toLong()
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = C.RESULT_END_OF_INPUT
        override fun getUri(): Uri? = null
        override fun close() {}
    }

    private val manifestCache = ConcurrentHashMap<String, CachedSegment>()
    private val inFlightManifests = ConcurrentHashMap<String, CompletableFuture<ManifestFetchOutcome>>()
    private val playlistSegments = ConcurrentHashMap<String, List<HlsSegmentEntry>>()
    private val segmentLocations = ConcurrentHashMap<String, SegmentLocation>()
    private val inFlightPrefetches = ConcurrentHashMap<String, PrefetchHandle>()
    private val prefetchSkipUntilMs = ConcurrentHashMap<String, Long>()
    private val subtitleUrlSet: Set<String> = filmSource.subtitles.map { it.url }.toSet()
    private val subtitleCache = ConcurrentHashMap<String, ByteArray>()
    private val activeCalls = ConcurrentHashMap.newKeySet<Call>()

    private val segmentCacheLock = Object()
    private val segmentCache = LinkedHashMap<String, CachedSegment>(16, 0.75f, true)
    private var segmentCacheBytes = 0

    private val backgroundExecutor: ExecutorService = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "getav-hls-loader").apply { isDaemon = true }
    }
    private val hedgeExecutor: ExecutorService = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "getav-hls-net").apply { isDaemon = true }
    }
    private val hedgeScheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "getav-hls-hedge").apply { isDaemon = true }
    }

    override fun createDataSource(): DataSource = MultiChannelDataSource()

    internal fun createTestDataSource(): MultiChannelDataSource = MultiChannelDataSource()

    fun cachedSubtitleBytes(url: String): ByteArray? = subtitleCache[url]

    /**
     * 拿到片源后立即后台预热最高清媒体播放列表（与 ExoPlayer 初始化并行），
     * 下完后立刻按断点续播时间定位并预热首个目标分片。
     */
    fun warmupPrimaryManifest() {
        if (!enablePrefetch || released.get() || rateLimited.get() || !filmSource.isHls) return
        val targetUrl = filmSource.url
        if (targetUrl.isBlank() || Site.isMainSiteHost(targetUrl)) return
        if (manifestCache.containsKey(targetUrl) || inFlightManifests.containsKey(targetUrl)) return
        val future = CompletableFuture<ManifestFetchOutcome>()
        if (inFlightManifests.putIfAbsent(targetUrl, future) != null) return
        runCatching {
            backgroundExecutor.execute {
                val outcome = fetchManifestInternal(targetUrl, warmInitialTargetSegment = true)
                future.complete(outcome)
                inFlightManifests.remove(targetUrl, future)
            }
        }.onFailure {
            future.complete(ManifestFetchOutcome.Failed(IOException("Warmup executor rejected")))
            inFlightManifests.remove(targetUrl, future)
        }
    }

    /**
     * 快进/拖动进度条前主动通知加载器：
     * 1. 根据 `#EXTINF:` 时间轴 `O(log n)` 二分定位目标分片下标并登记为受保护的 `pendingSeekTargetUrl`；
     * 2. 立刻取消旧播放位置的所有未挂载预取（释放全部带宽给目标位置，同时绝不误取消新目标分片）；
     * 3. 若目标分片尚未在内存/磁盘/在途预取中，立刻在健康独立通道以紧急 1.8s 慢首字节对冲预热该目标分片。
     */
    fun prepareForSeek(targetSeconds: Double) {
        if (!enablePrefetch || released.get() || rateLimited.get() || !targetSeconds.isFinite()) return
        val playlistUrl = lastActivePlaylistUrl ?: filmSource.url
        val segments = playlistSegments[playlistUrl] ?: return
        val targetIndex = HlsManifestParser.findSegmentIndexForTime(segments, targetSeconds)
        if (targetIndex !in segments.indices) return
        val targetUrl = segments[targetIndex].url

        pendingSeekTargetUrl = targetUrl
        pendingSeekPlaylistUrl = playlistUrl
        // 同步推进锚点到新快进目标，杜绝任何竞态窗口内调度器再按旧播放位置重拉已取消的废弃分片
        lastRequestedSegmentUrl = targetUrl
        lastActivePlaylistUrl = playlistUrl
        // 立刻清理远离新目标位置的旧预取（避免旧位置下载继续占带宽）
        cancelStalePrefetches(SegmentLocation(playlistUrl, targetIndex))

        // 若目标分片已在内存、命中失败/超大分片跳过规则或在途预取中则不重复后台预热，磁盘检查放后台线程避免主线程 I/O
        if (Site.isMainSiteHost(targetUrl) ||
            isPrefetchSkipped(targetUrl) ||
            readCachedSegment(targetUrl) != null
        ) {
            if (pendingSeekTargetUrl == targetUrl) {
                pendingSeekTargetUrl = null
                pendingSeekPlaylistUrl = null
            }
            return
        }
        if (inFlightPrefetches.containsKey(targetUrl)) return

        runCatching {
            backgroundExecutor.execute {
                if (released.get() || rateLimited.get() || pendingSeekTargetUrl != targetUrl) return@execute
                if (isPrefetchSkipped(targetUrl) ||
                    readCachedSegment(targetUrl) != null ||
                    diskCache?.hasSegment(targetUrl) == true
                ) {
                    if (pendingSeekTargetUrl == targetUrl) {
                        pendingSeekTargetUrl = null
                        pendingSeekPlaylistUrl = null
                    }
                    return@execute
                }
                if (inFlightPrefetches.containsKey(targetUrl)) return@execute
                val channelIdx = MultiChannelOkHttpPool.nextChannelIndex(excluding = lastChannelIndex)
                lastChannelIndex = channelIdx
                val started = startSinglePrefetch(
                    url = targetUrl,
                    playlistUrl = playlistUrl,
                    segmentIndex = targetIndex,
                    channelIndex = channelIdx,
                    urgent = true
                )
                if (!started && !inFlightPrefetches.containsKey(targetUrl) && pendingSeekTargetUrl == targetUrl) {
                    pendingSeekTargetUrl = null
                    pendingSeekPlaylistUrl = null
                }
            }
        }.onFailure {
            if (pendingSeekTargetUrl == targetUrl) {
                pendingSeekTargetUrl = null
                pendingSeekPlaylistUrl = null
            }
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        pendingSeekTargetUrl = null
        pendingSeekPlaylistUrl = null
        for (handle in inFlightPrefetches.values) {
            handle.cancel()
        }
        inFlightPrefetches.clear()
        for (call in activeCalls) {
            call.cancel()
        }
        activeCalls.clear()
        for ((url, future) in inFlightManifests) {
            future.complete(ManifestFetchOutcome.Failed(InterruptedIOException("Loader released")))
            inFlightManifests.remove(url, future)
        }
        synchronized(segmentCacheLock) {
            segmentCache.clear()
            segmentCacheBytes = 0
        }
        manifestCache.clear()
        playlistSegments.clear()
        segmentLocations.clear()
        prefetchSkipUntilMs.clear()
        hedgeScheduler.shutdownNow()
        hedgeExecutor.shutdownNow()
        backgroundExecutor.shutdownNow()
    }

    private fun isManifestUrl(url: String): Boolean {
        if (!filmSource.isHls) return false
        if (url == filmSource.url) return true
        val lower = url.lowercase(Locale.ROOT)
        val path = runCatching { URI(url).path?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
        return path.endsWith(".m3u8") ||
            path.endsWith("/index.txt") ||
            lower.contains(".m3u8?") ||
            (filmSource.masterPlaylist?.contains(url) == true)
    }

    private fun buildRequest(url: String, rangeHeader: String? = null): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", filmSource.userAgent)
        filmSource.buildReferer(url)?.let { builder.header("Referer", it) }
        filmSource.buildOriginHeader(url)?.let { builder.header("Origin", it) }
        val cookies = cookieProvider(url)
        if (!cookies.isNullOrEmpty()) {
            builder.header("Cookie", cookies)
        }
        if (!rangeHeader.isNullOrBlank()) {
            builder.header("Range", rangeHeader)
        }
        return builder.build()
    }

    private fun checkAndMarkRateLimit(statusCode: Int, errorBodyBytes: ByteArray) {
        val body = if (errorBodyBytes.isEmpty()) {
            ""
        } else {
            String(errorBodyBytes, 0, min(errorBodyBytes.size, 16_384), Charsets.UTF_8)
        }
        val recovery = MediaPlaybackDecisions.classifyHttpRecovery(statusCode, body)
        if (recovery == PlayerHttpRecovery.RateLimited || recovery == PlayerHttpRecovery.IpBanned) {
            if (rateLimited.compareAndSet(false, true)) {
                for (handle in inFlightPrefetches.values) {
                    if (!handle.attached.get()) {
                        handle.cancel()
                    }
                }
            }
        }
    }

    private fun readCachedSegment(url: String): CachedSegment? = synchronized(segmentCacheLock) {
        segmentCache[url]
    }

    private fun putCachedSegment(url: String, segment: CachedSegment) {
        if (released.get() || segment.data.size > MAX_SINGLE_SEGMENT_CACHE_BYTES) return
        synchronized(segmentCacheLock) {
            segmentCache.remove(url)?.let { prev ->
                segmentCacheBytes -= prev.data.size
            }
            segmentCache[url] = segment
            segmentCacheBytes += segment.data.size
            val iter = segmentCache.entries.iterator()
            while (iter.hasNext() && (segmentCacheBytes > MAX_TOTAL_SEGMENT_CACHE_BYTES || segmentCache.size > MAX_CACHED_SEGMENTS)) {
                val eldest = iter.next()
                segmentCacheBytes -= eldest.value.data.size
                iter.remove()
            }
        }
    }

    private fun indexManifestSegments(manifestKey: String, baseUrl: String, manifestBytes: ByteArray): List<HlsSegmentEntry> {
        val text = String(manifestBytes, Charsets.UTF_8)
        if (!text.contains("#EXTINF:", ignoreCase = true)) return emptyList()
        val segments = HlsManifestParser.extractSegments(text, baseUrl)
        if (segments.isEmpty()) return emptyList()
        playlistSegments[manifestKey] = segments
        segments.forEachIndexed { idx, seg ->
            segmentLocations[seg.url] = SegmentLocation(manifestKey, idx)
        }
        return segments
    }

    private fun fetchManifestInternal(url: String, warmInitialTargetSegment: Boolean): ManifestFetchOutcome {
        if (released.get()) {
            return ManifestFetchOutcome.Failed(InterruptedIOException("Loader released"))
        }
        // 优先命中本地磁盘缓存（6 小时有效；刷新重载时跳过以避免复用过期签名）
        if (!bypassManifestDiskCache) {
            diskCache?.readManifest(url)?.let { diskBytes ->
                val cleanHeaders = mapOf(
                    "Content-Type" to listOf("application/vnd.apple.mpegurl"),
                    "Content-Length" to listOf(diskBytes.size.toString())
                )
                val cached = CachedSegment(cleanHeaders, diskBytes, finalUrl = url)
                if (diskBytes.size <= MAX_MANIFEST_CACHE_BYTES && manifestCache.size < MAX_CACHED_MANIFESTS) {
                    manifestCache[url] = cached
                }
                val segments = indexManifestSegments(url, url, diskBytes)
                if (warmInitialTargetSegment && segments.isNotEmpty()) {
                    scheduleInitialTargetSegmentWarmup(url, segments, MultiChannelOkHttpPool.nextChannelIndex())
                }
                return ManifestFetchOutcome.Success(cached)
            }
        }
        val channelIdx = MultiChannelOkHttpPool.nextChannelIndex()
        val startedMs = System.currentTimeMillis()
        var winningCall: Call? = null
        var activeChannelIdx = channelIdx
        return try {
            val hedged = executeWithTtfbHedge(
                url = url,
                rangeHeader = null,
                primaryChannel = channelIdx,
                hedgeDelayMs = MANIFEST_HEDGE_DELAY_MS,
                isClosed = { released.get() },
                onActiveCall = {}
            )
            winningCall = hedged.call
            activeChannelIdx = hedged.channelIndex
            hedged.response.use { response ->
                val headersMap = response.headers.toMultimap()
                if (!response.isSuccessful) {
                    val errBytes = readBoundedBytes(response.body?.byteStream(), 16_384)
                    checkAndMarkRateLimit(response.code, errBytes)
                    return ManifestFetchOutcome.HttpError(response.code, response.message, headersMap, errBytes)
                }
                val body = response.body ?: return ManifestFetchOutcome.Failed(IOException("Empty manifest body"))
                val finalUrl = response.request.url.toString()
                val declaredLength = body.contentLength()
                if (declaredLength > MAX_MANIFEST_CACHE_BYTES) {
                    return ManifestFetchOutcome.Failed(IOException("Manifest exceeds size limit: $declaredLength"))
                }
                val bytes = readBoundedManifestBytes(body.byteStream(), MAX_MANIFEST_CACHE_BYTES)
                recordChannelThroughput(activeChannelIdx, bytes.size.toLong(), System.currentTimeMillis() - startedMs)
                val cleanHeaders = mapOf(
                    "Content-Type" to listOf("application/vnd.apple.mpegurl"),
                    "Content-Length" to listOf(bytes.size.toString())
                )
                val cached = CachedSegment(cleanHeaders, bytes, finalUrl = finalUrl)
                if (bytes.size <= MAX_MANIFEST_CACHE_BYTES && manifestCache.size < MAX_CACHED_MANIFESTS) {
                    manifestCache[url] = cached
                }
                // 若发生跨域/跨目录重定向，避免把未记录重定向基准的原始播放列表落盘导致相对路径 404
                if (finalUrl == url) {
                    diskCache?.writeManifestAsync(url, bytes)
                }
                val segments = indexManifestSegments(url, finalUrl, bytes)
                runCatching { Log.i("GetAV", "MultiChannel manifest loaded: bytes=${bytes.size} indexed=${segments.size}") }
                if (warmInitialTargetSegment && segments.isNotEmpty()) {
                    scheduleInitialTargetSegmentWarmup(url, segments, activeChannelIdx)
                }
                ManifestFetchOutcome.Success(cached)
            }
        } catch (e: IOException) {
            MultiChannelOkHttpPool.markSlotSlow(activeChannelIdx)
            ManifestFetchOutcome.Failed(e)
        } finally {
            winningCall?.let { activeCalls.remove(it) }
        }
    }

    private fun recordChannelThroughput(channelIdx: Int, bytes: Long, elapsedMs: Long) {
        if (elapsedMs >= SLOW_THROUGHPUT_MIN_ELAPSED_MS && bytes > 0L) {
            val bytesPerSec = (bytes * 1000L) / elapsedMs
            if (bytesPerSec < SLOW_THROUGHPUT_THRESHOLD_BPS) {
                MultiChannelOkHttpPool.markSlotSlow(channelIdx)
            }
        }
    }

    /**
     * 对外置 CDN 直连请求提供慢首字节对冲救援：主通道超过 `hedgeDelayMs`（Manifest 1.6s / 前台及快进 1.8s / 后台预取 3.5s）
     * 仍未收到响应头时，标记并回收主通道连接池，同时在另一条健康独立通道发起 1 次对冲请求，谁先响应谁胜出并取消慢通道。
     */
    @Throws(IOException::class)
    private fun executeWithTtfbHedge(
        url: String,
        rangeHeader: String?,
        primaryChannel: Int,
        hedgeDelayMs: Long = URGENT_HEDGE_DELAY_MS,
        isClosed: () -> Boolean,
        onActiveCall: (Call) -> Unit,
        onRegisterCancel: ((() -> Unit)?) -> Unit = {}
    ): HedgedHttpResponse {
        val request = buildRequest(url, rangeHeader)
        val allowHedge = !Site.isMainSiteHost(url) && !rateLimited.get() && !released.get()
        if (!allowHedge) {
            val call = MultiChannelOkHttpPool.clientAt(primaryChannel).newCall(request)
            onActiveCall(call)
            activeCalls.add(call)
            return try {
                HedgedHttpResponse(call, call.execute(), primaryChannel)
            } catch (e: IOException) {
                activeCalls.remove(call)
                throw e
            }
        }

        val primaryCall = MultiChannelOkHttpPool.clientAt(primaryChannel).newCall(request)
        onActiveCall(primaryCall)
        activeCalls.add(primaryCall)

        val winner = CompletableFuture<HedgedHttpResponse>()
        val primaryDone = AtomicBoolean(false)
        val pendingAttempts = AtomicInteger(1)
        val hedgeCallRef = AtomicReference<Call?>(null)
        val timerRef = AtomicReference<ScheduledFuture<*>?>(null)

        val cancelAll: () -> Unit = {
            timerRef.get()?.cancel(false)
            primaryCall.cancel()
            hedgeCallRef.get()?.cancel()
            winner.completeExceptionally(InterruptedIOException("Request canceled"))
        }
        onRegisterCancel(cancelAll)
        if (isClosed() || released.get()) {
            cancelAll()
            onRegisterCancel(null)
            activeCalls.remove(primaryCall)
            throw InterruptedIOException("Request canceled")
        }

        val hedgeTimer = runCatching {
            hedgeScheduler.schedule({
                if (primaryDone.get() || winner.isDone || isClosed() || released.get() || rateLimited.get()) return@schedule
                if (!pendingAttempts.compareAndSet(1, 2)) return@schedule
                MultiChannelOkHttpPool.markSlotSlow(primaryChannel)
                val backupChannel = MultiChannelOkHttpPool.nextChannelIndex(excluding = primaryChannel)
                val backupCall = MultiChannelOkHttpPool.clientAt(backupChannel).newCall(request)
                hedgeCallRef.set(backupCall)
                activeCalls.add(backupCall)
                if (isClosed() || released.get() || winner.isDone) {
                    backupCall.cancel()
                    activeCalls.remove(backupCall)
                    if (pendingAttempts.decrementAndGet() == 0) {
                        winner.completeExceptionally(InterruptedIOException("Request canceled"))
                    }
                    return@schedule
                }
                runCatching {
                    hedgeExecutor.execute {
                        try {
                            val resp = backupCall.execute()
                            if (!isClosed() && !released.get() &&
                                winner.complete(HedgedHttpResponse(backupCall, resp, backupChannel))
                            ) {
                                primaryCall.cancel()
                                onActiveCall(backupCall)
                            } else {
                                resp.close()
                                activeCalls.remove(backupCall)
                            }
                        } catch (e: IOException) {
                            activeCalls.remove(backupCall)
                            if (!backupCall.isCanceled()) {
                                MultiChannelOkHttpPool.markSlotSlow(backupChannel)
                            }
                            if (pendingAttempts.decrementAndGet() == 0) {
                                winner.completeExceptionally(e)
                            }
                        }
                    }
                }.onFailure { err ->
                    activeCalls.remove(backupCall)
                    if (pendingAttempts.decrementAndGet() == 0) {
                        winner.completeExceptionally(IOException("Hedge executor rejected", err))
                    }
                }
            }, hedgeDelayMs, TimeUnit.MILLISECONDS)
        }.getOrNull()
        timerRef.set(hedgeTimer)

        val primaryWorker = runCatching {
            hedgeExecutor.execute {
                try {
                    val resp = primaryCall.execute()
                    primaryDone.set(true)
                    if (!isClosed() && !released.get() &&
                        winner.complete(HedgedHttpResponse(primaryCall, resp, primaryChannel))
                    ) {
                        hedgeCallRef.get()?.cancel()
                    } else {
                        resp.close()
                        activeCalls.remove(primaryCall)
                    }
                } catch (e: IOException) {
                    primaryDone.set(true)
                    activeCalls.remove(primaryCall)
                    if (!primaryCall.isCanceled()) {
                        MultiChannelOkHttpPool.markSlotSlow(primaryChannel)
                    }
                    if (pendingAttempts.decrementAndGet() == 0) {
                        winner.completeExceptionally(e)
                    }
                }
            }
        }
        if (primaryWorker.isFailure) {
            hedgeTimer?.cancel(false)
            onRegisterCancel(null)
            if (released.get() || isClosed()) {
                activeCalls.remove(primaryCall)
                throw InterruptedIOException("Loader released")
            }
            return try {
                HedgedHttpResponse(primaryCall, primaryCall.execute(), primaryChannel)
            } catch (e: IOException) {
                activeCalls.remove(primaryCall)
                throw e
            }
        }

        fun closeWinnerIfRaced() {
            if (winner.isDone && !winner.isCompletedExceptionally) {
                runCatching { winner.getNow(null) }.getOrNull()?.let { won ->
                    runCatching { won.response.close() }
                    activeCalls.remove(won.call)
                }
            }
        }

        return try {
            winner.get(20L, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            cancelAll()
            closeWinnerIfRaced()
            throw InterruptedIOException("Interrupted while awaiting hedged HTTP response")
        } catch (e: TimeoutException) {
            cancelAll()
            closeWinnerIfRaced()
            throw IOException("Timed out waiting for CDN response", e)
        } catch (e: ExecutionException) {
            val cause = e.cause
            if (cause is IOException) throw cause
            throw IOException("CDN request failed", cause ?: e)
        } finally {
            hedgeTimer?.cancel(false)
            onRegisterCancel(null)
        }
    }

    private fun markPrefetchSkipped(url: String, durationMs: Long) {
        val until = if (durationMs == Long.MAX_VALUE) {
            Long.MAX_VALUE
        } else {
            System.currentTimeMillis() + durationMs
        }
        prefetchSkipUntilMs[url] = until
    }

    private fun isPrefetchSkipped(url: String): Boolean {
        val until = prefetchSkipUntilMs[url] ?: return false
        if (until == Long.MAX_VALUE) return true
        if (System.currentTimeMillis() < until) return true
        prefetchSkipUntilMs.remove(url, until)
        return false
    }

    /**
     * Manifest 预热完成后，若播放器尚未请求任何分片，直接按断点续播时间预热首个目标分片（仅 1 片，不抢带宽）。
     */
    private fun scheduleInitialTargetSegmentWarmup(
        playlistUrl: String,
        segments: List<HlsSegmentEntry>,
        manifestChannelIndex: Int
    ) {
        if (!enablePrefetch || released.get() || rateLimited.get()) return
        if (activeForegroundCount.get() > 0 || lastRequestedSegmentUrl != null || inFlightPrefetches.isNotEmpty()) return
        val targetIndex = HlsManifestParser.findSegmentIndexForTime(segments, initialResumeSeconds)
        if (targetIndex !in segments.indices) return
        val targetUrl = segments[targetIndex].url
        if (Site.isMainSiteHost(targetUrl) ||
            isPrefetchSkipped(targetUrl) ||
            readCachedSegment(targetUrl) != null ||
            diskCache?.hasSegment(targetUrl) == true
        ) return
        val nextChannel = MultiChannelOkHttpPool.nextChannelIndex(excluding = manifestChannelIndex)
        startSinglePrefetch(
            url = targetUrl,
            playlistUrl = playlistUrl,
            segmentIndex = targetIndex,
            channelIndex = nextChannel,
            urgent = true
        )
    }

    private fun cancelStalePrefetches(location: SegmentLocation) {
        val keepMin = location.index
        val keepMax = location.index + PREFETCH_AHEAD
        val protectedSeekUrl = pendingSeekTargetUrl
        for ((url, handle) in inFlightPrefetches) {
            if (url == protectedSeekUrl) continue
            if (handle.playlistUrl != location.playlistUrl ||
                handle.segmentIndex < keepMin ||
                handle.segmentIndex > keepMax
            ) {
                if (!handle.attached.get()) {
                    inFlightPrefetches.remove(url, handle)
                    handle.cancel()
                }
            }
        }
    }

    /**
     * 当前分片绝对优先调度：仅在无前台分片传输且无活跃快进目标预热时，于独立连接池上串行预取 1 个紧邻后续分片（最多向前缓存 2 片），
     * 避免多路后台预取与当前播放分片或快进目标分片争抢带宽导致二次缓冲。
     */
    private fun schedulePrefetchIfIdle() {
        if (!enablePrefetch || released.get() || rateLimited.get()) return
        if (activeForegroundCount.get() > 0) return
        if (pendingSeekTargetUrl != null) return
        if (inFlightPrefetches.isNotEmpty()) return
        val anchorUrl = lastRequestedSegmentUrl ?: return
        val location = segmentLocations[anchorUrl] ?: return
        val segments = playlistSegments[location.playlistUrl] ?: return

        for (offset in 1..PREFETCH_AHEAD) {
            val targetIndex = location.index + offset
            if (targetIndex !in segments.indices) break
            val targetUrl = segments[targetIndex].url
            if (Site.isMainSiteHost(targetUrl) || isPrefetchSkipped(targetUrl)) continue
            if (readCachedSegment(targetUrl) != null || diskCache?.hasSegment(targetUrl) == true) continue
            val channelIdx = MultiChannelOkHttpPool.nextChannelIndex(excluding = lastChannelIndex)
            if (startSinglePrefetch(targetUrl, location.playlistUrl, targetIndex, channelIdx, urgent = false)) {
                // 每次只开 1 路独立通道后台预取，完成后自动推进到下一片，杜绝多路互抢
                return
            }
        }
    }

    private fun startSinglePrefetch(
        url: String,
        playlistUrl: String,
        segmentIndex: Int,
        channelIndex: Int,
        urgent: Boolean
    ): Boolean {
        val handle = PrefetchHandle(
            url = url,
            playlistUrl = playlistUrl,
            segmentIndex = segmentIndex,
            channelIndex = channelIndex,
            urgent = urgent,
            buffer = StreamingSegmentBuffer(MAX_SINGLE_SEGMENT_CACHE_BYTES)
        )
        if (inFlightPrefetches.putIfAbsent(url, handle) != null) return false
        return runCatching {
            backgroundExecutor.execute { runPrefetch(handle) }
            true
        }.getOrElse {
            inFlightPrefetches.remove(url, handle)
            handle.cancel()
            false
        }
    }

    private fun runPrefetch(handle: PrefetchHandle) {
        if (released.get() || rateLimited.get() || handle.cancelled.get()) {
            inFlightPrefetches.remove(handle.url, handle)
            handle.buffer.abort()
            return
        }
        val startedMs = System.currentTimeMillis()
        var totalBytes = 0L
        var activeChannelIdx = handle.channelIndex
        if (handle.cancelled.get() || released.get()) {
            inFlightPrefetches.remove(handle.url, handle)
            handle.buffer.abort()
            return
        }
        var winningCall: Call? = null
        try {
            val hedgeDelayMs = if (handle.urgent) URGENT_HEDGE_DELAY_MS else PREFETCH_HEDGE_DELAY_MS
            val hedged = executeWithTtfbHedge(
                url = handle.url,
                rangeHeader = null,
                primaryChannel = handle.channelIndex,
                hedgeDelayMs = hedgeDelayMs,
                isClosed = { handle.cancelled.get() || released.get() },
                onActiveCall = { c -> handle.call = c },
                onRegisterCancel = { action -> handle.hedgeCancelAction = action }
            )
            val call = hedged.call
            val response = hedged.response
            activeChannelIdx = hedged.channelIndex
            winningCall = call
            handle.call = call
            if (handle.cancelled.get() || released.get()) {
                response.close()
                call.cancel()
                handle.buffer.abort()
                return
            }
            response.use { resp ->
                val headersMap = resp.headers.toMultimap()
                if (!resp.isSuccessful) {
                    val errBytes = readBoundedBytes(resp.body?.byteStream(), 16_384)
                    checkAndMarkRateLimit(resp.code, errBytes)
                    markPrefetchSkipped(handle.url, FAILED_PREFETCH_COOLDOWN_MS)
                    handle.buffer.onHttpError(resp.code, resp.message, headersMap, errBytes)
                    return
                }
                val body = resp.body
                if (body == null) {
                    markPrefetchSkipped(handle.url, FAILED_PREFETCH_COOLDOWN_MS)
                    handle.buffer.markFailed(IOException("Empty response body"))
                    return
                }
                val contentLength = body.contentLength().let { if (it >= 0L) it else C.LENGTH_UNSET.toLong() }
                if (contentLength > MAX_SINGLE_SEGMENT_CACHE_BYTES && !handle.attached.get()) {
                    markPrefetchSkipped(handle.url, Long.MAX_VALUE)
                    handle.cancel()
                    return
                }
                handle.buffer.onResponseHeaders(resp.code, resp.message, headersMap, contentLength)
                val stream = body.byteStream()
                val readBuf = ByteArray(STREAM_BUFFER_BYTES)
                val metricSpec = if (prefetchTransferListener != null) {
                    runCatching { Uri.parse(handle.url) }.getOrNull()?.let { DataSpec(it) }
                } else {
                    null
                }
                var metricStarted = false
                if (prefetchTransferListener != null && metricSpec != null) {
                    prefetchTransferListener.onTransferInitializing(prefetchMetricSource, metricSpec, true)
                    prefetchTransferListener.onTransferStart(prefetchMetricSource, metricSpec, true)
                    metricStarted = true
                }
                try {
                    while (!handle.cancelled.get() && !released.get()) {
                        val n = stream.read(readBuf)
                        if (n < 0) break
                        if (n > 0) {
                            totalBytes += n
                            if (metricStarted && prefetchTransferListener != null && metricSpec != null) {
                                prefetchTransferListener.onBytesTransferred(prefetchMetricSource, metricSpec, true, n)
                            }
                            val stillCacheable = handle.buffer.appendChunk(
                                bytes = readBuf,
                                length = n,
                                isAttached = { handle.attached.get() }
                            )
                            if (!stillCacheable && !handle.attached.get()) {
                                markPrefetchSkipped(handle.url, Long.MAX_VALUE)
                                handle.cancel()
                                return
                            }
                        }
                    }
                } finally {
                    if (metricStarted && prefetchTransferListener != null && metricSpec != null) {
                        prefetchTransferListener.onTransferEnd(prefetchMetricSource, metricSpec, true)
                    }
                    if (totalBytes > 0L) {
                        onPrefetchNetworkSampleForTest?.invoke(handle.url, totalBytes)
                    }
                }
                if (handle.cancelled.get() || released.get()) {
                    handle.buffer.abort()
                    return
                }
                recordChannelThroughput(activeChannelIdx, totalBytes, System.currentTimeMillis() - startedMs)
                handle.buffer.markCompleted()
                handle.buffer.snapshotForCache()?.let { cached ->
                    putCachedSegment(handle.url, cached)
                    diskCache?.writeSegmentAsync(handle.url, cached.data)
                }
            }
        } catch (e: IOException) {
            if (handle.cancelled.get() || released.get()) {
                handle.buffer.abort()
            } else {
                markPrefetchSkipped(handle.url, FAILED_PREFETCH_COOLDOWN_MS)
                MultiChannelOkHttpPool.markSlotSlow(activeChannelIdx)
                handle.buffer.markFailed(e)
            }
        } finally {
            winningCall?.let { activeCalls.remove(it) }
            inFlightPrefetches.remove(handle.url, handle)
            if (pendingSeekTargetUrl == handle.url) {
                pendingSeekTargetUrl = null
                pendingSeekPlaylistUrl = null
            }
            if (!handle.attached.get() && !handle.cancelled.get() && !released.get()) {
                schedulePrefetchIfIdle()
            }
        }
    }

    @Throws(IOException::class)
    private fun readBoundedManifestBytes(stream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(min(maxBytes, 64 * 1024))
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) {
                throw IOException("Manifest exceeds size limit: $maxBytes")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun readBoundedBytes(stream: InputStream?, maxBytes: Int): ByteArray {
        if (stream == null) return ByteArray(0)
        return runCatching {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var total = 0
            while (total < maxBytes) {
                val n = stream.read(buf, 0, min(buf.size, maxBytes - total))
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
            out.toByteArray()
        }.getOrDefault(ByteArray(0))
    }

    internal inner class MultiChannelDataSource : DataSource {
        private val transferListeners = ArrayList<TransferListener>(1)
        internal var transferIsNetworkLogForTest: MutableList<Boolean>? = null
        private var activeDataSpec: DataSpec? = null
        private var currentTransferIsNetwork = false
        private var opened = false
        private var currentUri: Uri? = null
        private var responseHeaders: Map<String, List<String>> = emptyMap()

        private var memoryBytes: ByteArray? = null
        private var memoryPos = 0

        private var streamingCursor: StreamingSegmentBuffer.Cursor? = null
        private var attachedPrefetch: PrefetchHandle? = null

        @Volatile
        private var directCall: Call? = null
        @Volatile
        private var directHedgeCancel: (() -> Unit)? = null
        private var directResponse: Response? = null
        private var directStream: InputStream? = null
        private var directBytesRemaining: Long = C.LENGTH_UNSET.toLong()
        private var directChannelIdx: Int = -1
        private var directStartedMs: Long = 0L
        private var directBytesRead: Long = 0L
        private var directCacheUrl: String? = null
        private var directCacheOut: ByteArrayOutputStream? = null
        private var directSubtitleUrl: String? = null
        private var directSubtitleOut: ByteArrayOutputStream? = null

        private val closed = AtomicBoolean(false)
        private val foregroundHeld = AtomicBoolean(false)

        override fun addTransferListener(transferListener: TransferListener) {
            if (!transferListeners.contains(transferListener)) {
                transferListeners.add(transferListener)
            }
        }

        private fun notifyTransferStart(dataSpec: DataSpec?, isNetwork: Boolean) {
            activeDataSpec = dataSpec
            currentTransferIsNetwork = isNetwork
            transferIsNetworkLogForTest?.add(isNetwork)
            if (dataSpec == null) return
            for (i in 0 until transferListeners.size) {
                transferListeners[i].onTransferInitializing(this, dataSpec, isNetwork)
            }
            for (i in 0 until transferListeners.size) {
                transferListeners[i].onTransferStart(this, dataSpec, isNetwork)
            }
        }

        private fun notifyBytesTransferred(count: Int) {
            val spec = activeDataSpec ?: return
            for (i in 0 until transferListeners.size) {
                transferListeners[i].onBytesTransferred(this, spec, currentTransferIsNetwork, count)
            }
        }

        private fun notifyTransferEnd() {
            val spec = activeDataSpec ?: return
            for (i in 0 until transferListeners.size) {
                transferListeners[i].onTransferEnd(this, spec, currentTransferIsNetwork)
            }
            activeDataSpec = null
            currentTransferIsNetwork = false
        }

        private fun acquireForeground() {
            if (foregroundHeld.compareAndSet(false, true)) {
                activeForegroundCount.incrementAndGet()
            }
        }

        private fun releaseForeground() {
            if (foregroundHeld.compareAndSet(true, false)) {
                if (activeForegroundCount.decrementAndGet() <= 0) {
                    schedulePrefetchIfIdle()
                }
            }
        }

        override fun getUri(): Uri? = currentUri

        override fun getResponseHeaders(): Map<String, List<String>> = responseHeaders

        @Throws(IOException::class)
        override fun open(dataSpec: DataSpec): Long =
            openWithParams(dataSpec, dataSpec.uri.toString(), dataSpec.position, dataSpec.length)

        @Throws(IOException::class)
        internal fun openUrlForTest(
            url: String,
            position: Long = 0L,
            length: Long = C.LENGTH_UNSET.toLong()
        ): Long = openWithParams(null, url, position, length)

        @Throws(IOException::class)
        private fun openWithParams(
            dataSpec: DataSpec?,
            url: String,
            position: Long,
            length: Long
        ): Long {
            closed.set(false)
            currentUri = dataSpec?.uri

            // 1. 合成多清晰度主播放列表：零延迟内存直出（不计入网络带宽采样）
            if (url == syntheticMasterUrl && !filmSource.masterPlaylist.isNullOrEmpty()) {
                val bytes = filmSource.masterPlaylist.toByteArray(Charsets.UTF_8)
                responseHeaders = mapOf(
                    "Content-Type" to listOf("application/vnd.apple.mpegurl"),
                    "Content-Length" to listOf(bytes.size.toString())
                )
                return openFromMemory(dataSpec, position, length, bytes)
            }

            val isWholeRequest = position == 0L && length == C.LENGTH_UNSET.toLong()
            val isManifest = isManifestUrl(url)

            // 2. Manifest 缓存命中或复用在途预热请求：彻底消除重复下载
            if (isManifest && isWholeRequest) {
                manifestCache[url]?.let { cached ->
                    cached.finalUrl?.let { raw -> runCatching { Uri.parse(raw) }.getOrNull()?.let { currentUri = it } }
                    responseHeaders = cached.responseHeaders
                    return openFromMemory(dataSpec, position, length, cached.data)
                }
                inFlightManifests[url]?.let { pending ->
                    val outcome = awaitManifestFuture(pending)
                    return applyManifestOutcome(dataSpec, position, length, outcome)
                }
                val outcome = fetchManifestInternal(url, warmInitialTargetSegment = false)
                return applyManifestOutcome(dataSpec, position, length, outcome)
            }

            val segmentLoc = if (!isManifest && isWholeRequest) segmentLocations[url] else null
            val activeSeekPlaylist = pendingSeekPlaylistUrl
            if (url == pendingSeekTargetUrl ||
                (segmentLoc != null && activeSeekPlaylist != null && segmentLoc.playlistUrl != activeSeekPlaylist)
            ) {
                pendingSeekTargetUrl = null
                pendingSeekPlaylistUrl = null
            }
            if (segmentLoc != null) {
                lastActivePlaylistUrl = segmentLoc.playlistUrl
                cancelStalePrefetches(segmentLoc)
            }

            // 3. 已预取完成的视频分片（内存或本地磁盘）命中：零等待直出并立即在空闲后台预取下一片（不计入网络带宽采样）
            if (!isManifest && isWholeRequest) {
                val cached = readCachedSegment(url) ?: diskCache?.readSegment(url)?.let { diskBytes ->
                    CachedSegment(
                        responseHeaders = mapOf("Content-Length" to listOf(diskBytes.size.toString())),
                        data = diskBytes
                    )
                }
                if (cached != null) {
                    responseHeaders = cached.responseHeaders
                    if (segmentLoc != null) {
                        lastRequestedSegmentUrl = url
                        lastChannelIndex = MultiChannelOkHttpPool.nextChannelIndex()
                    }
                    val len = openFromMemory(dataSpec, position, length, cached.data)
                    if (segmentLoc != null) {
                        schedulePrefetchIfIdle()
                    }
                    return len
                }
            }

            // 4. 命中在途预取：立即流式挂载（边下边吐），仅在仍在真实拉流时计入网络带宽
            if (!isManifest && isWholeRequest) {
                val inFlight = inFlightPrefetches[url]
                if (inFlight != null && !inFlight.cancelled.get() && inFlight.attached.compareAndSet(false, true)) {
                    if (segmentLoc != null) {
                        lastRequestedSegmentUrl = url
                        lastChannelIndex = inFlight.channelIndex
                    }
                    acquireForeground()
                    val meta = try {
                        inFlight.buffer.awaitResponseMeta { closed.get() || released.get() }
                    } catch (e: IOException) {
                        inFlight.attached.set(false)
                        releaseForeground()
                        if (inFlight.cancelled.get() && !closed.get() && !released.get()) {
                            null
                        } else {
                            throw e
                        }
                    }
                    if (meta != null) {
                        responseHeaders = meta.headers
                        if (meta.code !in 200..299) {
                            inFlight.attached.set(false)
                            releaseForeground()
                            throw invalidResponseException(meta.code, meta.message, meta.headers, dataSpec, meta.errorBody)
                        }
                        attachedPrefetch = inFlight
                        streamingCursor = inFlight.buffer.openCursor()
                        opened = true
                        // 在途预取可能已提前缓冲大量字节并跳过了首字节等待，统一按非直连上报避免虚高带宽估算
                        notifyTransferStart(dataSpec, isNetwork = false)
                        return meta.contentLength
                    }
                }
            }

            // 5. 未命中缓存/预取：从健康独立连接池直连（附带紧急 1.8s 慢首字节对冲救援），前台分片传输期间独占带宽不抢占
            val channelIdx = MultiChannelOkHttpPool.nextChannelIndex()
            if (segmentLoc != null) {
                lastRequestedSegmentUrl = url
                lastChannelIndex = channelIdx
                acquireForeground()
            }

            val rangeHeader = buildRangeHeader(position, length)
            directChannelIdx = channelIdx
            directStartedMs = System.currentTimeMillis()
            directBytesRead = 0L
            directBytesRemaining = C.LENGTH_UNSET.toLong()

            val hedged = try {
                executeWithTtfbHedge(
                    url = url,
                    rangeHeader = rangeHeader,
                    primaryChannel = channelIdx,
                    hedgeDelayMs = URGENT_HEDGE_DELAY_MS,
                    isClosed = { closed.get() },
                    onActiveCall = { directCall = it },
                    onRegisterCancel = { directHedgeCancel = it }
                )
            } catch (e: IOException) {
                directCall = null
                directHedgeCancel = null
                releaseForeground()
                throw e
            }
            val winningCall = hedged.call
            val response = hedged.response
            if (closed.get() || released.get()) {
                response.close()
                winningCall.cancel()
                activeCalls.remove(winningCall)
                directCall = null
                releaseForeground()
                throw InterruptedIOException("DataSource closed")
            }
            directChannelIdx = hedged.channelIndex
            directCall = winningCall
            directResponse = response
            runCatching { Uri.parse(response.request.url.toString()) }.getOrNull()?.let { currentUri = it }
            responseHeaders = response.headers.toMultimap()

            if (!response.isSuccessful) {
                val errBytes = readBoundedBytes(response.body?.byteStream(), 16_384)
                val code = response.code
                val msg = response.message
                response.close()
                activeCalls.remove(winningCall)
                directCall = null
                directResponse = null
                releaseForeground()
                checkAndMarkRateLimit(code, errBytes)
                throw invalidResponseException(code, msg, responseHeaders, dataSpec, errBytes)
            }

            val body = response.body ?: run {
                response.close()
                activeCalls.remove(winningCall)
                directCall = null
                directResponse = null
                releaseForeground()
                throw IOException("Empty HTTP response body")
            }

            val rawStream = body.byteStream()
            val serverLength = body.contentLength()
            val skipBytes = if (response.code != 206 && position > 0L) position else 0L
            if (skipBytes > 0L) {
                if (serverLength in 0L until skipBytes) {
                    closeDirectResourcesOnError(winningCall, response, rawStream)
                    throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
                }
                try {
                    skipFully(rawStream, skipBytes)
                } catch (e: IOException) {
                    closeDirectResourcesOnError(winningCall, response, rawStream)
                    throw e
                }
            }

            val availableFromServer = if (serverLength >= 0L) {
                max(0L, serverLength - skipBytes)
            } else {
                C.LENGTH_UNSET.toLong()
            }
            directBytesRemaining = when {
                length != C.LENGTH_UNSET.toLong() && availableFromServer != C.LENGTH_UNSET.toLong() ->
                    min(length, availableFromServer)
                length != C.LENGTH_UNSET.toLong() -> length
                else -> availableFromServer
            }

            if (segmentLoc != null && isWholeRequest && skipBytes == 0L && diskCache != null && !Site.isMainSiteHost(url)) {
                if (serverLength <= MAX_SINGLE_SEGMENT_CACHE_BYTES) {
                    directCacheUrl = url
                    directCacheOut = ByteArrayOutputStream(if (serverLength > 0L) serverLength.toInt() else 512 * 1024)
                }
            } else if (isWholeRequest && skipBytes == 0L && url in subtitleUrlSet && serverLength <= MAX_SUBTITLE_CACHE_BYTES) {
                directSubtitleUrl = url
                directSubtitleOut = ByteArrayOutputStream(if (serverLength > 0L) serverLength.toInt() else 64 * 1024)
            }
            directStream = rawStream
            opened = true
            notifyTransferStart(dataSpec, isNetwork = true)
            return directBytesRemaining
        }

        private fun invalidResponseException(
            code: Int,
            message: String?,
            headers: Map<String, List<String>>,
            dataSpec: DataSpec?,
            errorBody: ByteArray
        ): IOException {
            return if (dataSpec != null) {
                HttpDataSource.InvalidResponseCodeException(code, message, null, headers, dataSpec, errorBody)
            } else {
                IOException("HTTP $code ${message.orEmpty()}")
            }
        }

        private fun closeDirectResourcesOnError(call: Call, response: Response, stream: InputStream) {
            runCatching { stream.close() }
            runCatching { response.close() }
            activeCalls.remove(call)
            directCall = null
            directResponse = null
            directStream = null
            directBytesRemaining = C.LENGTH_UNSET.toLong()
            releaseForeground()
        }

        @Throws(IOException::class)
        private fun skipFully(stream: InputStream, bytesToSkip: Long) {
            var remaining = bytesToSkip
            val discardBuf = ByteArray(16 * 1024)
            while (remaining > 0L) {
                if (closed.get() || released.get()) {
                    throw InterruptedIOException("DataSource closed while skipping bytes")
                }
                val readLen = min(remaining, discardBuf.size.toLong()).toInt()
                val n = stream.read(discardBuf, 0, readLen)
                if (n < 0) {
                    throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
                }
                remaining -= n
            }
        }

        @Throws(IOException::class)
        private fun awaitManifestFuture(future: CompletableFuture<ManifestFetchOutcome>): ManifestFetchOutcome {
            return try {
                future.get(30L, TimeUnit.SECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Interrupted while awaiting warmup manifest")
            } catch (e: TimeoutException) {
                throw IOException("Timed out awaiting warmup manifest", e)
            } catch (e: ExecutionException) {
                val cause = e.cause
                if (cause is IOException) throw cause
                throw IOException("Warmup manifest failed", cause ?: e)
            }
        }

        @Throws(IOException::class)
        private fun applyManifestOutcome(
            dataSpec: DataSpec?,
            position: Long,
            length: Long,
            outcome: ManifestFetchOutcome
        ): Long {
            return when (outcome) {
                is ManifestFetchOutcome.Success -> {
                    outcome.segment.finalUrl?.let { raw -> runCatching { Uri.parse(raw) }.getOrNull()?.let { currentUri = it } }
                    responseHeaders = outcome.segment.responseHeaders
                    openFromMemory(dataSpec, position, length, outcome.segment.data)
                }
                is ManifestFetchOutcome.HttpError -> {
                    responseHeaders = outcome.headers
                    throw invalidResponseException(
                        outcome.code,
                        outcome.message,
                        outcome.headers,
                        dataSpec,
                        outcome.errorBody
                    )
                }
                is ManifestFetchOutcome.Failed -> throw outcome.error
            }
        }

        private fun openFromMemory(dataSpec: DataSpec?, position: Long, length: Long, bytes: ByteArray): Long {
            val start = position.toInt().coerceIn(0, bytes.size)
            val remaining = bytes.size - start
            val sliceLen = if (length != C.LENGTH_UNSET.toLong()) {
                min(remaining.toLong(), length).toInt()
            } else {
                remaining
            }
            memoryBytes = if (start == 0 && sliceLen == bytes.size) {
                bytes
            } else {
                bytes.copyOfRange(start, start + sliceLen)
            }
            memoryPos = 0
            opened = true
            notifyTransferStart(dataSpec, isNetwork = false)
            return memoryBytes!!.size.toLong()
        }

        private fun buildRangeHeader(position: Long, length: Long): String? {
            if (position == 0L && length == C.LENGTH_UNSET.toLong()) return null
            return if (length != C.LENGTH_UNSET.toLong()) {
                "bytes=$position-${position + length - 1}"
            } else {
                "bytes=$position-"
            }
        }

        @Throws(IOException::class)
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0

            memoryBytes?.let { data ->
                val remaining = data.size - memoryPos
                if (remaining <= 0) return C.RESULT_END_OF_INPUT
                val toCopy = min(remaining, length)
                System.arraycopy(data, memoryPos, buffer, offset, toCopy)
                memoryPos += toCopy
                notifyBytesTransferred(toCopy)
                return toCopy
            }

            streamingCursor?.let { cursor ->
                val n = cursor.read(buffer, offset, length) { closed.get() || released.get() }
                if (n == C.RESULT_END_OF_INPUT) {
                    releaseForeground()
                    return C.RESULT_END_OF_INPUT
                }
                if (n > 0) notifyBytesTransferred(n)
                return n
            }

            val stream = directStream ?: return C.RESULT_END_OF_INPUT
            if (directBytesRemaining == 0L) {
                finishDirectRead()
                return C.RESULT_END_OF_INPUT
            }
            val maxRead = if (directBytesRemaining != C.LENGTH_UNSET.toLong()) {
                min(length.toLong(), directBytesRemaining).toInt()
            } else {
                length
            }
            val n = stream.read(buffer, offset, maxRead)
            if (n < 0) {
                finishDirectRead()
                return C.RESULT_END_OF_INPUT
            }
            if (n > 0) {
                directBytesRead += n
                if (directBytesRemaining != C.LENGTH_UNSET.toLong()) {
                    directBytesRemaining -= n
                }
                directCacheOut?.let { out ->
                    if (out.size() + n <= MAX_SINGLE_SEGMENT_CACHE_BYTES) {
                        out.write(buffer, offset, n)
                    } else {
                        directCacheUrl = null
                        directCacheOut = null
                    }
                }
                directSubtitleOut?.let { out ->
                    if (out.size() + n <= MAX_SUBTITLE_CACHE_BYTES) {
                        out.write(buffer, offset, n)
                    } else {
                        directSubtitleUrl = null
                        directSubtitleOut = null
                    }
                }
                notifyBytesTransferred(n)
            }
            return n
        }

        private fun finishDirectRead() {
            if (directChannelIdx >= 0) {
                recordChannelThroughput(directChannelIdx, directBytesRead, System.currentTimeMillis() - directStartedMs)
                directChannelIdx = -1
            }
            val cacheUrl = directCacheUrl
            val cacheOut = directCacheOut
            directCacheUrl = null
            directCacheOut = null
            if (cacheUrl != null && cacheOut != null && cacheOut.size() > 0) {
                diskCache?.writeSegmentAsync(cacheUrl, cacheOut.toByteArray())
            }
            val subUrl = directSubtitleUrl
            val subOut = directSubtitleOut
            directSubtitleUrl = null
            directSubtitleOut = null
            if (subUrl != null && subOut != null && subOut.size() > 0 && subtitleCache.size < MAX_CACHED_SUBTITLES) {
                val bytes = subOut.toByteArray()
                if (OfflineDownloadRules.isValidWebVtt(bytes)) {
                    subtitleCache[subUrl] = bytes
                }
            }
            releaseForeground()
        }

        override fun close() {
            closed.set(true)
            directHedgeCancel?.invoke()
            directHedgeCancel = null
            memoryBytes = null
            memoryPos = 0
            streamingCursor = null
            attachedPrefetch?.let { handle ->
                handle.attached.set(false)
                // 拖动进度条提前中断尚未下完的流式分片时，立即取消该废弃下载，避免抢占新进度带宽
                if (!handle.buffer.isFinished()) {
                    inFlightPrefetches.remove(handle.url, handle)
                    handle.cancel()
                }
            }
            attachedPrefetch = null
            directCacheUrl = null
            directCacheOut = null
            directSubtitleUrl = null
            directSubtitleOut = null
            directChannelIdx = -1
            directBytesRemaining = C.LENGTH_UNSET.toLong()
            runCatching { directStream?.close() }
            directStream = null
            runCatching { directResponse?.close() }
            directResponse = null
            directCall?.let { call ->
                activeCalls.remove(call)
                if (!call.isCanceled()) {
                    call.cancel()
                }
            }
            directCall = null
            currentUri = null
            releaseForeground()
            if (opened) {
                opened = false
                notifyTransferEnd()
            }
        }
    }

    companion object {
        private const val PREFETCH_AHEAD = 2
        private const val FAILED_PREFETCH_COOLDOWN_MS = 60_000L
        private const val MANIFEST_HEDGE_DELAY_MS = 1_600L
        private const val URGENT_HEDGE_DELAY_MS = 1_800L
        private const val PREFETCH_HEDGE_DELAY_MS = 3_500L
        private const val SLOW_THROUGHPUT_MIN_ELAPSED_MS = 2_500L
        private const val SLOW_THROUGHPUT_THRESHOLD_BPS = 250L * 1024L
        private const val STREAM_BUFFER_BYTES = 32 * 1024
        private const val MAX_SINGLE_SEGMENT_CACHE_BYTES = 8 * 1024 * 1024
        private const val MAX_TOTAL_SEGMENT_CACHE_BYTES = 24 * 1024 * 1024
        private const val MAX_CACHED_SEGMENTS = 6
        private const val MAX_MANIFEST_CACHE_BYTES = 2 * 1024 * 1024
        private const val MAX_CACHED_MANIFESTS = 8
        private const val MAX_SUBTITLE_CACHE_BYTES = 2 * 1024 * 1024
        private const val MAX_CACHED_SUBTITLES = 4
    }
}
