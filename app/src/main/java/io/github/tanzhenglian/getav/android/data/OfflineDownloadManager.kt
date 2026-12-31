package io.github.tanzhenglian.getav.android.data

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import io.github.tanzhenglian.getav.android.model.CatalogPage
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.model.ListingPayload
import io.github.tanzhenglian.getav.android.model.ResolvedFilmMedia
import io.github.tanzhenglian.getav.android.web.FilmSource
import io.github.tanzhenglian.getav.android.web.MediaPlaybackDecisions
import io.github.tanzhenglian.getav.android.web.MultiChannelOkHttpPool
import io.github.tanzhenglian.getav.android.web.PlayerHttpRecovery
import io.github.tanzhenglian.getav.android.web.SiteFetcher
import io.github.tanzhenglian.getav.android.web.SubtitleTrack
import io.github.tanzhenglian.getav.android.web.VideoDiskCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.math.min

@Serializable
enum class OfflineDownloadStatus {
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

@Serializable
data class OfflineMovieRecord(
    val folderName: String,
    val film: Film,
    val qualityLabel: String,
    val qualityHeight: Int,
    val status: OfflineDownloadStatus,
    val totalSegments: Int = 0,
    val completedSegments: Int = 0,
    val downloadedBytes: Long = 0L,
    val hasSubtitle: Boolean = false,
    val subtitleLabel: String? = null,
    val errorMessage: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val id: String get() = film.libraryKey
    val progress: Float
        get() = if (totalSegments > 0) {
            (completedSegments.toFloat() / totalSegments.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

data class OfflineQualityVariant(
    val url: String,
    val label: String,
    val shortLabel: String,
    val height: Int,
    val bandwidth: Int
)

@Serializable
internal data class OfflineLocalAsset(
    val fileName: String,
    val remoteUrl: String
)

@Serializable
internal data class OfflineDownloadPlan(
    val pageUrl: String,
    val userAgent: String,
    val referrerPolicy: String,
    val cors: Boolean,
    val playlistUrl: String,
    val keyAssets: List<OfflineLocalAsset> = emptyList(),
    val mapAssets: List<OfflineLocalAsset> = emptyList(),
    val subtitleUrl: String? = null,
    val subtitleLabel: String? = null,
    val segmentUrls: List<String> = emptyList(),
    val segmentSizes: Map<Int, Long> = emptyMap()
)

internal data class RewrittenOfflinePlaylist(
    val localM3u8: String,
    val keyAssets: List<OfflineLocalAsset>,
    val mapAssets: List<OfflineLocalAsset>,
    val segmentUrls: List<String>
)

internal data class FetchedOfflineBytes(
    val data: ByteArray,
    val finalUrl: String
)

sealed class HistorySsrMediaResult {
    data class Success(val media: ResolvedFilmMedia, val pageUrl: String) : HistorySsrMediaResult()
    data class IpBanned(val message: String) : HistorySsrMediaResult()
    data object Unavailable : HistorySsrMediaResult()
}

/**
 * 离线缓存纯逻辑规则（可直接在 JVM 单元测试验证）：
 * - 解析主播放列表中的固定清晰度档位（默认过滤 240p/360p，除非影片只有低清档）；
 * - 将 HLS 媒体播放列表重写为本地相对路径（`index.m3u8` / `key-N.bin` / `init-N.mp4` / `seg-N.ts`）。
 */
object OfflineDownloadRules {
    private val uriAttrRegex = Regex("""(?<![A-Z0-9-])URI="([^"]+)"""")
    private val resolutionRegex = Regex("""(?<![A-Z0-9-])RESOLUTION=(\d+)x(\d+)""", RegexOption.IGNORE_CASE)
    private val bandwidthRegex = Regex("""(?<![A-Z0-9-])BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE)
    private val nameRegex = Regex("""(?<![A-Z0-9-])NAME="([^"]+)"""", RegexOption.IGNORE_CASE)

    fun formatLabel(height: Int, bandwidth: Int, rawName: String? = null): Pair<String, String> {
        val cleanName = rawName?.trim().orEmpty()
        return when {
            height >= 2160 -> "4K" to "4K"
            height > 0 -> "${height}p" to "${height}p"
            cleanName.isNotEmpty() && !cleanName.equals("default", ignoreCase = true) -> cleanName to cleanName
            bandwidth > 0 -> "${bandwidth / 1000}k" to "${bandwidth / 1000}k"
            else -> "原画" to "原画"
        }
    }

    fun parseSelectableVariants(
        masterPlaylist: String?,
        fallbackUrl: String?,
        baseUrl: String? = null
    ): List<OfflineQualityVariant> {
        val parsed = parseMasterVariants(masterPlaylist, baseUrl)
        if (parsed.isNotEmpty()) {
            val deduped = if (parsed.any { it.height > 0 }) {
                parsed.groupBy { it.height }.values.map { group -> group.maxBy { it.bandwidth } }
            } else {
                parsed.distinctBy { it.url }
            }
            val standard = deduped.filter { it.height >= 480 }
            val chosen = if (standard.isNotEmpty()) standard else deduped
            return chosen.sortedWith(
                compareByDescending<OfflineQualityVariant> { it.height }
                    .thenByDescending { it.bandwidth }
            )
        }
        val cleanFallback = fallbackUrl?.trim()?.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        } ?: return emptyList()
        return listOf(
            OfflineQualityVariant(
                url = cleanFallback,
                label = "默认原画",
                shortLabel = "原画",
                height = 0,
                bandwidth = 0
            )
        )
    }

    fun parseMasterVariants(masterPlaylist: String?, baseUrl: String? = null): List<OfflineQualityVariant> {
        if (masterPlaylist.isNullOrBlank()) return emptyList()
        val baseUri = baseUrl?.let { runCatching { URI(it) }.getOrNull() }
        val result = mutableListOf<OfflineQualityVariant>()
        var pendingHeight = 0
        var pendingBandwidth = 0
        var pendingName: String? = null
        var expectingUri = false

        for (rawLine in masterPlaylist.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                pendingHeight = resolutionRegex.find(line)?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
                pendingBandwidth = bandwidthRegex.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                pendingName = nameRegex.find(line)?.groupValues?.getOrNull(1)
                expectingUri = true
                continue
            }
            if (line.startsWith("#")) continue
            if (!expectingUri) continue
            expectingUri = false
            val resolved = resolveHttpUrl(line, baseUri) ?: continue
            val (label, shortLabel) = formatLabel(pendingHeight, pendingBandwidth, pendingName)
            result.add(
                OfflineQualityVariant(
                    url = resolved,
                    label = label,
                    shortLabel = shortLabel,
                    height = pendingHeight,
                    bandwidth = pendingBandwidth
                )
            )
        }
        return result
    }

    internal fun parseAndRewritePlaylist(manifestText: String, baseUrl: String): RewrittenOfflinePlaylist {
        val baseUri = runCatching { URI(baseUrl) }.getOrNull()
        val keyUrlToFile = LinkedHashMap<String, String>()
        val mapUrlToFile = LinkedHashMap<String, String>()
        val segmentUrls = mutableListOf<String>()
        val outputLines = mutableListOf<String>()

        for (rawLine in manifestText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                    val rewritten = rewriteUriAttribute(
                        line = line,
                        baseUri = baseUri,
                        mapping = keyUrlToFile,
                        requireUri = false,
                        invalidErrorMessage = "播放列表包含无效密钥地址"
                    ) { idx ->
                        if (idx == 0) "key.bin" else "key-$idx.bin"
                    }
                    outputLines.add(rewritten)
                }
                line.startsWith("#EXT-X-MAP:", ignoreCase = true) -> {
                    val rewritten = rewriteUriAttribute(
                        line = line,
                        baseUri = baseUri,
                        mapping = mapUrlToFile,
                        requireUri = true,
                        invalidErrorMessage = "播放列表包含无效初始化分片地址"
                    ) { idx ->
                        "init-$idx.mp4"
                    }
                    outputLines.add(rewritten)
                }
                line.startsWith("#") -> {
                    outputLines.add(line)
                }
                else -> {
                    val resolved = resolveHttpUrl(line, baseUri)
                        ?: throw IOException("播放列表包含无效分片地址（第 ${segmentUrls.size + 1} 段）")
                    val idx = segmentUrls.size
                    segmentUrls.add(resolved)
                    outputLines.add("seg-$idx.ts")
                }
            }
        }

        val keyAssets = keyUrlToFile.map { (remote, local) -> OfflineLocalAsset(local, remote) }
        val mapAssets = mapUrlToFile.map { (remote, local) -> OfflineLocalAsset(local, remote) }
        return RewrittenOfflinePlaylist(
            localM3u8 = outputLines.joinToString("\n") + "\n",
            keyAssets = keyAssets,
            mapAssets = mapAssets,
            segmentUrls = segmentUrls
        )
    }

    private fun rewriteUriAttribute(
        line: String,
        baseUri: URI?,
        mapping: LinkedHashMap<String, String>,
        requireUri: Boolean,
        invalidErrorMessage: String,
        fileNameBuilder: (Int) -> String
    ): String {
        val match = uriAttrRegex.find(line)
        if (match == null) {
            if (requireUri) throw IOException(invalidErrorMessage)
            return line
        }
        val rawUri = match.groupValues[1]
        val resolved = resolveHttpUrl(rawUri, baseUri)
            ?: throw IOException(invalidErrorMessage)
        val localName = mapping.getOrPut(resolved) { fileNameBuilder(mapping.size) }
        val range = match.groups[1]?.range ?: return line
        return line.substring(0, range.first) + localName + line.substring(range.last + 1)
    }

    private fun resolveHttpUrl(raw: String, baseUri: URI?): String? {
        val candidate = if (raw.startsWith("https://", true) || raw.startsWith("http://", true)) {
            raw
        } else {
            baseUri?.let { runCatching { it.resolve(raw).toASCIIString() }.getOrNull() }
        }
        return candidate?.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        }
    }

    internal fun isValidWebVtt(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        var offset = 0
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            offset = 3
        }
        val probeLen = min(bytes.size - offset, 64)
        if (probeLen < 6) return false
        val head = String(bytes, offset, probeLen, Charsets.UTF_8).trimStart()
        if (!head.startsWith("WEBVTT")) return false
        if (head.length == 6) return true
        val next = head[6]
        return next == '\r' || next == '\n' || next == ' ' || next == '\t'
    }

    internal fun isAllowedMainSiteSubtitleProxy(url: String): Boolean {
        if (!Site.isMainSiteHost(url)) return false
        val path = runCatching { URI(url).path?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
        return path == "/api/subtitle-proxy" || path.startsWith("/api/subtitle-proxy/")
    }

    internal fun folderNameFor(filmKey: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(filmKey.lowercase(Locale.ROOT).toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(32)
        for (i in 0 until min(16, digest.size)) {
            sb.append(String.format(Locale.ROOT, "%02x", digest[i]))
        }
        return sb.toString()
    }
}

/**
 * 离线影片下载与持久化管理：
 * - 落盘在 `filesDir/GetAVOffline`（独立于 512 MB 播放临时缓存，不会被系统或「清理缓存」自动淘汰）；
 * - 支持选择清晰度、2 路独立通道并发拉取、自动 0 流量复用已有 `VideoDiskCache` 分片、暂停/断点续传与彻底删除；
 * - 下载完成后播放器通过 Media3 `FileDataSource` 100% 本地秒播，无需任何网络连接。
 */
class OfflineDownloadManager internal constructor(
    private val rootDir: File,
    private val diskCache: VideoDiskCache?,
    private val defaultUserAgentProvider: () -> String,
    private val cookieProvider: (String) -> String?,
    private val bytesFetcher: suspend (url: String, source: FilmSource) -> FetchedOfflineBytes,
    private val subtitleFetcher: (suspend (url: String, source: FilmSource) -> FetchedOfflineBytes)? = null,
    private val usableSpaceProvider: (File) -> Long = { dir -> dir.usableSpace }
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateLock = Any()
    private val indexFile = File(rootDir, "index.json")
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val runningJobs = ConcurrentHashMap<String, Job>()
    private val pendingDeletions = ConcurrentHashMap<String, Job>()
    private val bootstrapPlans = ConcurrentHashMap<String, OfflineDownloadPlan>()
    private val preloadedSubtitles = ConcurrentHashMap<String, ByteArray>()
    private val globalDownloadGate = Semaphore(MAX_CONCURRENT_FILMS)

    private val _records = MutableStateFlow<List<OfflineMovieRecord>>(emptyList())
    val records: StateFlow<List<OfflineMovieRecord>> = _records.asStateFlow()

    init {
        ensureRootDir()
        loadIndex()
    }

    fun recordFor(film: Film): OfflineMovieRecord? = recordForKey(film.libraryKey)

    fun recordForKey(filmKey: String): OfflineMovieRecord? =
        _records.value.firstOrNull { it.id == filmKey }

    fun completedRecord(filmKey: String): OfflineMovieRecord? {
        val rec = recordForKey(filmKey) ?: return null
        if (rec.status != OfflineDownloadStatus.COMPLETED) return null
        val m3u8 = File(movieDirectory(rec), "index.m3u8")
        return if (m3u8.isFile && m3u8.length() > 0L) rec else null
    }

    fun movieDirectory(record: OfflineMovieRecord): File = File(rootDir, record.folderName)

    fun localSubtitleFile(record: OfflineMovieRecord): File? {
        if (!record.hasSubtitle) return null
        val vtt = File(movieDirectory(record), "subtitle.vtt")
        return if (vtt.isFile && vtt.length() > 0L) vtt else null
    }

    fun totalDiskBytes(): Long = _records.value.sumOf { it.downloadedBytes }

    fun hasEnoughFreeStorage(extraBytes: Long = 0L): Boolean {
        ensureRootDir()
        val available = runCatching { usableSpaceProvider(rootDir) }.getOrDefault(-1L)
        if (available < 0L) return true
        return available - extraBytes >= MIN_FREE_STORAGE_BYTES
    }

    private fun ensureEnoughStorage(extraBytes: Long = 0L) {
        if (!hasEnoughFreeStorage(extraBytes)) {
            throw InsufficientStorageException()
        }
    }

    fun startDownload(
        film: Film,
        variant: OfflineQualityVariant,
        media: ResolvedFilmMedia,
        pageUrl: String
    ) {
        val source = FilmSource(
            url = variant.url,
            page = pageUrl.ifBlank { Site.rewritingToActiveHost(film.url) },
            userAgent = defaultUserAgentProvider(),
            referrerPolicy = "strict-origin-when-cross-origin",
            cors = true,
            isHls = true,
            masterPlaylist = media.masterPlaylist,
            subtitles = media.subtitles.map { SubtitleTrack(url = it.url, label = it.label, lang = it.lang) }
        )
        startDownload(
            film = film,
            variant = variant,
            source = source,
            subtitle = source.subtitles.firstOrNull()
        )
    }

    fun startDownload(
        film: Film,
        variant: OfflineQualityVariant,
        source: FilmSource,
        subtitle: SubtitleTrack?,
        preloadedSubtitleBytes: ByteArray? = null
    ) {
        val key = film.libraryKey
        val previousActive = activeJobs.remove(key)
        previousActive?.cancel()
        val previousRunning = runningJobs[key]
        previousRunning?.cancel()
        if (preloadedSubtitleBytes != null && OfflineDownloadRules.isValidWebVtt(preloadedSubtitleBytes)) {
            preloadedSubtitles[key] = preloadedSubtitleBytes
        } else {
            preloadedSubtitles.remove(key)
        }

        val folder = OfflineDownloadRules.folderNameFor(key)
        val dir = File(rootDir, folder)
        val existing = recordForKey(key)
        val shouldWipeDir = existing != null &&
            (existing.qualityHeight != variant.height || existing.qualityLabel != variant.shortLabel)

        val bootstrapPlan = OfflineDownloadPlan(
            pageUrl = source.page,
            userAgent = source.userAgent,
            referrerPolicy = source.referrerPolicy,
            cors = source.cors,
            playlistUrl = variant.url,
            subtitleUrl = subtitle?.url,
            subtitleLabel = subtitle?.label
        )
        bootstrapPlans[key] = bootstrapPlan

        val now = System.currentTimeMillis()
        val initialRecord = OfflineMovieRecord(
            folderName = folder,
            film = film,
            qualityLabel = variant.shortLabel,
            qualityHeight = variant.height,
            status = OfflineDownloadStatus.DOWNLOADING,
            totalSegments = 0,
            completedSegments = 0,
            downloadedBytes = 0L,
            hasSubtitle = false,
            subtitleLabel = subtitle?.label,
            errorMessage = null,
            createdAtMs = existing?.createdAtMs ?: now,
            updatedAtMs = now
        )
        synchronized(stateLock) {
            upsertLocked(initialRecord)
            saveIndexLocked()
        }

        val job = scope.launch(start = CoroutineStart.LAZY) {
            val selfJob = coroutineContext[Job] ?: return@launch
            try {
                withContext(NonCancellable) {
                    previousActive?.cancelAndJoin()
                    if (previousRunning != null && previousRunning !== previousActive) {
                        previousRunning.cancelAndJoin()
                    }
                    pendingDeletions[key]?.join()
                    val stillTracked = synchronized(stateLock) {
                        val rec = _records.value.firstOrNull { it.id == key }
                        rec != null && rec.folderName == folder &&
                            (activeJobs[key] === selfJob || rec.status == OfflineDownloadStatus.PAUSED)
                    }
                    if (!stillTracked) return@withContext
                    if (shouldWipeDir) {
                        // 切换清晰度重新下载时在后台清空旧目录，避免混档及阻塞主线程
                        runCatching { dir.deleteRecursively() }
                    }
                    runCatching { if (!dir.exists()) dir.mkdirs() }
                    runCatching {
                        writeAtomically(
                            File(dir, PLAN_FILE_NAME),
                            json.encodeToString(bootstrapPlan).toByteArray(Charsets.UTF_8)
                        )
                    }
                }
                coroutineContext.ensureActive()
                runFreshDownload(
                    filmKey = key,
                    myJob = selfJob,
                    folderDir = dir,
                    playlistUrl = variant.url,
                    source = source,
                    subtitle = subtitle
                )
            } finally {
                activeJobs.remove(key, selfJob)
                runningJobs.remove(key, selfJob)
            }
        }
        activeJobs[key] = job
        runningJobs[key] = job
        job.start()
    }

    fun pause(filmKey: String) {
        activeJobs.remove(filmKey)?.cancel()
        synchronized(stateLock) {
            mutateLocked(filmKey) { rec ->
                if (rec.status == OfflineDownloadStatus.DOWNLOADING) {
                    rec.copy(
                        status = OfflineDownloadStatus.PAUSED,
                        errorMessage = null,
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else {
                    rec
                }
            }
            saveIndexLocked()
        }
    }

    fun resume(filmKey: String) {
        val existing = recordForKey(filmKey) ?: return
        if (existing.status != OfflineDownloadStatus.PAUSED && existing.status != OfflineDownloadStatus.FAILED) return

        val dir = movieDirectory(existing)
        val previousActive = activeJobs.remove(filmKey)
        previousActive?.cancel()
        val previousRunning = runningJobs[filmKey]
        previousRunning?.cancel()

        synchronized(stateLock) {
            mutateLocked(filmKey) { rec ->
                rec.copy(
                    status = OfflineDownloadStatus.DOWNLOADING,
                    errorMessage = null,
                    updatedAtMs = System.currentTimeMillis()
                )
            }
            saveIndexLocked()
        }

        val job = scope.launch(start = CoroutineStart.LAZY) {
            val selfJob = coroutineContext[Job] ?: return@launch
            try {
                previousActive?.cancelAndJoin()
                if (previousRunning != null && previousRunning !== previousActive) {
                    previousRunning.cancelAndJoin()
                }
                pendingDeletions[filmKey]?.join()
                coroutineContext.ensureActive()

                val planFile = File(dir, PLAN_FILE_NAME)
                val plan = runCatching {
                    if (planFile.isFile) json.decodeFromString<OfflineDownloadPlan>(planFile.readText()) else null
                }.getOrNull() ?: bootstrapPlans[filmKey]

                if (plan == null) {
                    markFailedIfCurrent(filmKey, selfJob, "缺少断点信息，请删除后重新缓存")
                    return@launch
                }
                if (!dir.exists()) runCatching { dir.mkdirs() }

                if (plan.segmentUrls.isEmpty()) {
                    val source = FilmSource(
                        url = plan.playlistUrl,
                        page = plan.pageUrl,
                        userAgent = plan.userAgent,
                        referrerPolicy = plan.referrerPolicy,
                        cors = plan.cors,
                        isHls = true
                    )
                    val subtitle = plan.subtitleUrl?.let {
                        SubtitleTrack(url = it, label = plan.subtitleLabel ?: "中文字幕", lang = "zh")
                    }
                    runFreshDownload(
                        filmKey = filmKey,
                        myJob = selfJob,
                        folderDir = dir,
                        playlistUrl = plan.playlistUrl,
                        source = source,
                        subtitle = subtitle
                    )
                } else {
                    executePlan(filmKey = filmKey, myJob = selfJob, folderDir = dir, plan = plan)
                }
            } finally {
                activeJobs.remove(filmKey, selfJob)
                runningJobs.remove(filmKey, selfJob)
            }
        }
        activeJobs[filmKey] = job
        runningJobs[filmKey] = job
        job.start()
    }

    fun delete(filmKey: String) {
        val oldActive = activeJobs.remove(filmKey)
        oldActive?.cancel()
        val oldRunning = runningJobs[filmKey]
        oldRunning?.cancel()
        bootstrapPlans.remove(filmKey)
        val removed = synchronized(stateLock) {
            val current = _records.value
            val target = current.firstOrNull { it.id == filmKey }
            if (target != null) {
                _records.value = current.filterNot { it.id == filmKey }
                saveIndexLocked()
            }
            target
        }
        if (removed != null) {
            val prevDelete = pendingDeletions[filmKey]
            val delJob = scope.launch(start = CoroutineStart.LAZY) {
                val self = coroutineContext[Job]
                try {
                    prevDelete?.join()
                    oldActive?.cancelAndJoin()
                    if (oldRunning != null && oldRunning !== oldActive) {
                        oldRunning.cancelAndJoin()
                    }
                    runCatching { movieDirectory(removed).deleteRecursively() }
                } finally {
                    if (self != null) pendingDeletions.remove(filmKey, self)
                }
            }
            pendingDeletions[filmKey] = delJob
            delJob.start()
        }
    }

    fun deleteAll() {
        val activeSnapshot = activeJobs.values.toList()
        activeJobs.clear()
        bootstrapPlans.clear()
        val runningSnapshot = runningJobs.values.toList()
        activeSnapshot.forEach { it.cancel() }
        runningSnapshot.forEach { it.cancel() }
        val removedItems = synchronized(stateLock) {
            val old = _records.value
            _records.value = emptyList()
            saveIndexLocked()
            old
        }
        val prevDeletes = pendingDeletions.values.toList()
        val barrierJob = scope.launch(start = CoroutineStart.LAZY) {
            val self = coroutineContext[Job]
            try {
                prevDeletes.forEach { it.join() }
                activeSnapshot.forEach { it.cancelAndJoin() }
                runningSnapshot.forEach { it.cancelAndJoin() }
                removedItems.forEach { rec -> runCatching { movieDirectory(rec).deleteRecursively() } }
            } finally {
                if (self != null) {
                    removedItems.forEach { rec -> pendingDeletions.remove(rec.id, self) }
                }
            }
        }
        removedItems.forEach { rec -> pendingDeletions[rec.id] = barrierJob }
        barrierJob.start()
    }

    /**
     * 在「观看记录」中一键触发离线缓存时，通过已验证的 `SiteFetcher` 单通道串行抓取该影片详情页 SSR 片源。
     */
    suspend fun fetchSsrMediaForHistory(filmUrl: String): HistorySsrMediaResult {
        val resolvedUrl = Site.rewritingToActiveHost(filmUrl)
        if (!SiteFetcher.isAvailable) return HistorySsrMediaResult.Unavailable
        val fetched = SiteFetcher.fetchAndExtract(resolvedUrl, CatalogPage.DETAIL.mode)
            ?: return HistorySsrMediaResult.Unavailable
        if (fetched.ipBanned) {
            return HistorySsrMediaResult.IpBanned(SiteFetcher.IP_BANNED_USER_MESSAGE)
        }
        if (fetched.raw.isBlank()) return HistorySsrMediaResult.Unavailable
        val payload = runCatching { json.decodeFromString<ListingPayload>(fetched.raw) }.getOrNull()
            ?: return HistorySsrMediaResult.Unavailable
        if (payload.ipBanned == true) {
            return HistorySsrMediaResult.IpBanned(SiteFetcher.IP_BANNED_USER_MESSAGE)
        }
        if (payload.gate == true) return HistorySsrMediaResult.Unavailable
        val media = payload.detail?.media ?: return HistorySsrMediaResult.Unavailable
        return HistorySsrMediaResult.Success(media, fetched.finalUrl.ifBlank { resolvedUrl })
    }

    internal suspend fun awaitJobForTest(filmKey: String) {
        activeJobs[filmKey]?.join()
        runningJobs[filmKey]?.join()
    }

    internal suspend fun awaitDeletionForTest(filmKey: String) {
        pendingDeletions[filmKey]?.join()
    }

    private suspend fun runFreshDownload(
        filmKey: String,
        myJob: Job,
        folderDir: File,
        playlistUrl: String,
        source: FilmSource,
        subtitle: SubtitleTrack?
    ) {
        try {
            ensureEnoughStorage()
            val (manifestText, baseUrl) = fetchResolvedMediaPlaylist(playlistUrl, source)
            coroutineContext.ensureActive()

            val rewritten = OfflineDownloadRules.parseAndRewritePlaylist(manifestText, baseUrl)
            if (rewritten.segmentUrls.isEmpty()) {
                throw OfflineDownloadException("无法解析影片播放列表")
            }

            writeAtomically(File(folderDir, "index.m3u8"), rewritten.localM3u8.toByteArray(Charsets.UTF_8))
            val plan = OfflineDownloadPlan(
                pageUrl = source.page,
                userAgent = source.userAgent,
                referrerPolicy = source.referrerPolicy,
                cors = source.cors,
                playlistUrl = baseUrl,
                keyAssets = rewritten.keyAssets,
                mapAssets = rewritten.mapAssets,
                subtitleUrl = subtitle?.url,
                subtitleLabel = subtitle?.label,
                segmentUrls = rewritten.segmentUrls
            )
            writeAtomically(
                File(folderDir, PLAN_FILE_NAME),
                json.encodeToString(plan).toByteArray(Charsets.UTF_8)
            )
            synchronized(stateLock) {
                if (activeJobs[filmKey] !== myJob) return
                mutateLocked(filmKey) { rec ->
                    rec.copy(
                        totalSegments = rewritten.segmentUrls.size,
                        updatedAtMs = System.currentTimeMillis()
                    )
                }
                saveIndexLocked()
            }
            executePlan(filmKey = filmKey, myJob = myJob, folderDir = folderDir, plan = plan)
        } catch (e: CancellationException) {
            throw e
        } catch (_: InsufficientStorageException) {
            markPausedForLowStorageIfCurrent(filmKey, myJob)
        } catch (e: Exception) {
            markFailedIfCurrent(filmKey, myJob, e.message ?: "离线缓存失败，请稍后重试")
        } finally {
            activeJobs.remove(filmKey, myJob)
        }
    }

    private suspend fun fetchResolvedMediaPlaylist(
        initialUrl: String,
        source: FilmSource
    ): Pair<String, String> {
        var currentUrl = initialUrl
        repeat(2) { hop ->
            // 离线下载始终直拉最新 Manifest，避免复用已过期的签名分片地址（视频分片仍自动复用本地 VideoDiskCache）
            val fetched = bytesFetcher(currentUrl, source)
            val rawText = String(fetched.data, Charsets.UTF_8)
            val baseUrl = fetched.finalUrl
            val cleaned = rawText.trimStart('\uFEFF')
            if (!cleaned.startsWith("#EXTM3U")) {
                throw OfflineDownloadException("无法解析影片播放列表")
            }
            if (cleaned.contains("#EXTINF:", ignoreCase = true)) {
                return cleaned to baseUrl
            }
            if (hop == 0 && cleaned.contains("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                val subVariants = OfflineDownloadRules.parseMasterVariants(cleaned, baseUrl)
                val best = subVariants.maxWithOrNull(
                    compareBy<OfflineQualityVariant> { it.height }.thenBy { it.bandwidth }
                ) ?: throw OfflineDownloadException("无法解析子播放列表")
                currentUrl = best.url
            } else {
                throw OfflineDownloadException("播放列表中未找到有效分片")
            }
        }
        throw OfflineDownloadException("无法解析影片播放列表")
    }

    private suspend fun executePlan(
        filmKey: String,
        myJob: Job,
        folderDir: File,
        plan: OfflineDownloadPlan
    ) {
        val source = FilmSource(
            url = plan.playlistUrl,
            page = plan.pageUrl,
            userAgent = plan.userAgent,
            referrerPolicy = plan.referrerPolicy,
            cors = plan.cors,
            isHls = true
        )
        try {
            if (!folderDir.exists()) folderDir.mkdirs()
            // 清理上次意外中断遗留的半截 .tmp 文件
            folderDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".tmp")) {
                    runCatching { file.delete() }
                }
            }

            // 1. 下载 AES-128 密钥与 fMP4 初始化段（如有）
            ensureEnoughStorage()
            for (asset in plan.keyAssets + plan.mapAssets) {
                coroutineContext.ensureActive()
                val target = File(folderDir, asset.fileName)
                if (!target.isFile || target.length() <= 0L) {
                    val data = diskCache?.readSegment(asset.remoteUrl)
                        ?: bytesFetcher(asset.remoteUrl, source).data
                    coroutineContext.ensureActive()
                    ensureEnoughStorage(data.size.toLong())
                    writeAtomically(target, data)
                }
            }

            // 2. 字幕按需落盘（续传时对已有文件做 WebVTT 头部校验，无效则重新拉取；按实际结果回写 hasSubtitle，失败不阻断视频）
            val subUrl = plan.subtitleUrl
            if (!subUrl.isNullOrBlank()) {
                val vttFile = File(folderDir, "subtitle.vtt")
                val hasVtt = if (isExistingValidVtt(vttFile)) {
                    true
                } else {
                    val preloaded = preloadedSubtitles.remove(filmKey)
                    if (preloaded != null && OfflineDownloadRules.isValidWebVtt(preloaded)) {
                        ensureEnoughStorage(preloaded.size.toLong())
                        writeAtomically(vttFile, preloaded)
                        true
                    } else {
                        try {
                            val fetcher = subtitleFetcher ?: bytesFetcher
                            val fetched = fetcher(subUrl, source)
                            coroutineContext.ensureActive()
                            if (OfflineDownloadRules.isValidWebVtt(fetched.data)) {
                                ensureEnoughStorage(fetched.data.size.toLong())
                                writeAtomically(vttFile, fetched.data)
                                true
                            } else {
                                if (vttFile.exists()) runCatching { vttFile.delete() }
                                false
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: InsufficientStorageException) {
                            throw e
                        } catch (_: Exception) {
                            if (vttFile.exists()) runCatching { vttFile.delete() }
                            false
                        }
                    }
                }
                synchronized(stateLock) {
                    if (activeJobs[filmKey] === myJob) {
                        mutateLocked(filmKey) { it.copy(hasSubtitle = hasVtt) }
                    }
                }
            }

            // 3. 扫描已落盘分片，计算断点续传待下载列表（若计划中记录了分片预期字节数则校验长度防截断）
            val total = plan.segmentUrls.size
            if (total == 0) {
                throw OfflineDownloadException("播放列表中未找到有效分片")
            }
            val verifiedSizes = ConcurrentHashMap<Int, Long>(plan.segmentSizes)
            var initialCompleted = 0
            var initialBytes = 0L
            val pendingIndices = ArrayList<Int>(total)
            for (idx in 0 until total) {
                val segFile = File(folderDir, "seg-$idx.ts")
                val expectedSize = verifiedSizes[idx]
                val fileSize = if (segFile.isFile) segFile.length() else 0L
                val intact = fileSize > 0L && (expectedSize == null || fileSize == expectedSize)
                if (intact) {
                    initialCompleted++
                    initialBytes += fileSize
                } else {
                    pendingIndices.add(idx)
                }
            }

            fun persistVerifiedPlanSizes() {
                if (verifiedSizes.isEmpty()) return
                val updatedPlan = plan.copy(segmentSizes = HashMap(verifiedSizes))
                runCatching {
                    writeAtomically(
                        File(folderDir, PLAN_FILE_NAME),
                        json.encodeToString(updatedPlan).toByteArray(Charsets.UTF_8)
                    )
                }
            }

            val completedCounter = AtomicInteger(initialCompleted)
            val bytesCounter = AtomicLong(initialBytes)
            val lastSaveMs = AtomicLong(System.currentTimeMillis())

            synchronized(stateLock) {
                if (activeJobs[filmKey] !== myJob) return
                mutateLocked(filmKey) { rec ->
                    rec.copy(
                        totalSegments = total,
                        completedSegments = initialCompleted,
                        downloadedBytes = initialBytes,
                        updatedAtMs = System.currentTimeMillis()
                    )
                }
                saveIndexLocked()
            }

            // 4. 全局并发限流 + 单片 2 路并发拉取剩余分片（已看过片段自动 0 流量复用本地 VideoDiskCache）
            if (pendingIndices.isNotEmpty()) {
                try {
                    globalDownloadGate.withPermit {
                        val cursor = AtomicInteger(0)
                        val workerCount = min(MAX_CONCURRENT_SEGMENTS, pendingIndices.size)
                        coroutineScope {
                            (0 until workerCount).map {
                                async {
                                    while (true) {
                                        coroutineContext.ensureActive()
                                        val pos = cursor.getAndIncrement()
                                        if (pos >= pendingIndices.size) break
                                        val segIdx = pendingIndices[pos]
                                        val remoteUrl = plan.segmentUrls[segIdx]
                                        val targetFile = File(folderDir, "seg-$segIdx.ts")
                                        val data = diskCache?.readSegment(remoteUrl)
                                            ?: bytesFetcher(remoteUrl, source).data
                                        coroutineContext.ensureActive()
                                        ensureEnoughStorage(data.size.toLong())
                                        writeAtomically(targetFile, data)
                                        verifiedSizes[segIdx] = data.size.toLong()

                                        completedCounter.incrementAndGet()
                                        bytesCounter.addAndGet(data.size.toLong())
                                        val now = System.currentTimeMillis()
                                        val prevSave = lastSaveMs.get()
                                        val shouldPersist = (now - prevSave >= PROGRESS_PERSIST_INTERVAL_MS) &&
                                            lastSaveMs.compareAndSet(prevSave, now)
                                        synchronized(stateLock) {
                                            if (activeJobs[filmKey] === myJob) {
                                                val latestDone = completedCounter.get()
                                                val latestBytes = bytesCounter.get()
                                                mutateLocked(filmKey) { rec ->
                                                    rec.copy(
                                                        completedSegments = latestDone,
                                                        downloadedBytes = latestBytes,
                                                        updatedAtMs = now
                                                    )
                                                }
                                                if (shouldPersist) {
                                                    saveIndexLocked()
                                                    persistVerifiedPlanSizes()
                                                }
                                            }
                                        }
                                    }
                                }
                            }.awaitAll()
                        }
                    }
                } catch (e: CancellationException) {
                    persistVerifiedPlanSizes()
                    throw e
                } catch (e: Exception) {
                    persistVerifiedPlanSizes()
                    throw e
                }
            }

            // 5. 全部完成：先核验本地 index.m3u8 存在且非空，再清理断点计划文件并标记 COMPLETED
            coroutineContext.ensureActive()
            val localPlaylist = File(folderDir, "index.m3u8")
            if (!localPlaylist.isFile || localPlaylist.length() <= 0L) {
                persistVerifiedPlanSizes()
                throw OfflineDownloadException("离线播放清单已缺失，请重新缓存")
            }
            synchronized(stateLock) {
                if (activeJobs[filmKey] !== myJob) return
                runCatching { File(folderDir, PLAN_FILE_NAME).delete() }
                bootstrapPlans.remove(filmKey)
                preloadedSubtitles.remove(filmKey)
                mutateLocked(filmKey) { rec ->
                    rec.copy(
                        status = OfflineDownloadStatus.COMPLETED,
                        totalSegments = total,
                        completedSegments = total,
                        downloadedBytes = bytesCounter.get(),
                        errorMessage = null,
                        updatedAtMs = System.currentTimeMillis()
                    )
                }
                saveIndexLocked()
            }
        } catch (e: CancellationException) {
            synchronized(stateLock) { saveIndexLocked() }
            throw e
        } catch (_: InsufficientStorageException) {
            markPausedForLowStorageIfCurrent(filmKey, myJob)
        } catch (e: Exception) {
            markFailedIfCurrent(filmKey, myJob, e.message ?: "离线缓存失败，请稍后重试")
        } finally {
            activeJobs.remove(filmKey, myJob)
        }
    }

    private fun markPausedForLowStorageIfCurrent(filmKey: String, myJob: Job) {
        synchronized(stateLock) {
            if (activeJobs[filmKey] !== myJob) return
            mutateLocked(filmKey) { rec ->
                if (rec.status == OfflineDownloadStatus.DOWNLOADING) {
                    rec.copy(
                        status = OfflineDownloadStatus.PAUSED,
                        errorMessage = LOW_STORAGE_MESSAGE,
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else {
                    rec
                }
            }
            saveIndexLocked()
        }
    }

    private fun markFailedIfCurrent(filmKey: String, myJob: Job, message: String) {
        synchronized(stateLock) {
            if (activeJobs[filmKey] !== myJob) return
            mutateLocked(filmKey) { rec ->
                if (rec.status == OfflineDownloadStatus.DOWNLOADING) {
                    rec.copy(
                        status = OfflineDownloadStatus.FAILED,
                        errorMessage = message,
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else {
                    rec
                }
            }
            saveIndexLocked()
        }
    }

    private fun ensureRootDir() {
        runCatching {
            if (!rootDir.exists()) rootDir.mkdirs()
        }
    }

    private fun loadIndex() {
        val loaded = runCatching {
            if (!indexFile.isFile) return@runCatching emptyList<OfflineMovieRecord>()
            json.decodeFromString<List<OfflineMovieRecord>>(indexFile.readText())
        }.getOrDefault(emptyList())

        var changed = false
        val normalized = loaded.map { rec ->
            if (rec.status == OfflineDownloadStatus.DOWNLOADING) {
                changed = true
                rec.copy(status = OfflineDownloadStatus.PAUSED)
            } else {
                rec
            }
        }.sortedByDescending { it.updatedAtMs }

        synchronized(stateLock) {
            _records.value = normalized
            if (changed) saveIndexLocked()
        }
    }

    private fun upsertLocked(record: OfflineMovieRecord) {
        val list = _records.value.toMutableList()
        val idx = list.indexOfFirst { it.id == record.id }
        if (idx >= 0) {
            list[idx] = record
        } else {
            list.add(0, record)
        }
        _records.value = list
    }

    private fun mutateLocked(filmKey: String, transform: (OfflineMovieRecord) -> OfflineMovieRecord) {
        val list = _records.value.toMutableList()
        val idx = list.indexOfFirst { it.id == filmKey }
        if (idx >= 0) {
            list[idx] = transform(list[idx])
            _records.value = list
        }
    }

    private fun saveIndexLocked() {
        ensureRootDir()
        runCatching {
            val bytes = json.encodeToString(_records.value).toByteArray(Charsets.UTF_8)
            writeAtomically(indexFile, bytes)
        }
    }

    private fun isExistingValidVtt(vttFile: File): Boolean {
        if (!vttFile.isFile || vttFile.length() <= 0L) return false
        return runCatching {
            val head = ByteArray(64)
            val read = FileInputStream(vttFile).use { it.read(head) }
            if (read <= 0) false else OfflineDownloadRules.isValidWebVtt(head.copyOf(read))
        }.getOrDefault(false)
    }

    private fun writeAtomically(target: File, data: ByteArray) {
        target.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
        }
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(data)
        if (tmp.renameTo(target)) return
        try {
            try {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            throw IOException("离线文件写入失败", e)
        }
    }

    private class OfflineDownloadException(message: String) : IOException(message)

    private class InsufficientStorageException : IOException(LOW_STORAGE_MESSAGE)

    companion object {
        const val MIN_FREE_STORAGE_BYTES = 1L * 1024L * 1024L * 1024L
        const val LOW_STORAGE_MESSAGE = "设备剩余空间不足 1 GB，已暂停离线缓存"
        const val LOW_STORAGE_NOTICE = "设备剩余空间不足 1 GB，请清理部分存储空间后再离线缓存。"
        private const val MAX_CONCURRENT_FILMS = 2
        private const val MAX_CONCURRENT_SEGMENTS = 2
        private const val MAX_FETCH_ATTEMPTS = 3
        private const val MAX_OFFLINE_ASSET_BYTES = 24 * 1024 * 1024
        private const val MAX_OFFLINE_SUBTITLE_BYTES = 2 * 1024 * 1024
        private const val PROGRESS_PERSIST_INTERVAL_MS = 3_000L
        private const val PLAN_FILE_NAME = "manifest_source.json"
        private const val FALLBACK_UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        @Volatile
        private var instance: OfflineDownloadManager? = null

        fun getInstance(context: Context): OfflineDownloadManager {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: run {
                    val appContext = context.applicationContext
                    val cookieProvider: (String) -> String? = { url ->
                        runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
                    }
                    OfflineDownloadManager(
                        rootDir = File(appContext.filesDir, "GetAVOffline"),
                        diskCache = VideoDiskCache.getInstance(appContext),
                        defaultUserAgentProvider = {
                            runCatching { WebSettings.getDefaultUserAgent(appContext) }
                                .getOrNull()
                                ?.takeIf { it.isNotBlank() }
                                ?: FALLBACK_UA
                        },
                        cookieProvider = cookieProvider,
                        bytesFetcher = { url, source ->
                            fetchWithRetries(url, source, cookieProvider)
                        },
                        subtitleFetcher = { url, source ->
                            fetchSubtitleOnce(url, source, cookieProvider)
                        }
                    ).also { instance = it }
                }
            }
        }

        /**
         * 字幕专用受控拉取：外置 CDN 仍走常规通道；主站域名仅允许单次拉取已核实的 `/api/subtitle-proxy`（不走多通道并发重试），
         * 且严格校验响应正文为合法 `WEBVTT` 后才返回，保持主站视频分片/清单防封策略完全不变。
         */
        private suspend fun fetchSubtitleOnce(
            url: String,
            source: FilmSource,
            cookieProvider: (String) -> String?
        ): FetchedOfflineBytes = withContext(Dispatchers.IO) {
            if (!Site.isMainSiteHost(url)) {
                return@withContext fetchWithRetries(url, source, cookieProvider)
            }
            if (!OfflineDownloadRules.isAllowedMainSiteSubtitleProxy(url)) {
                throw NonRetryableOfflineException("为防封禁，禁止直接离线抓取主站资源")
            }
            val requestBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", source.userAgent)
            source.buildReferer(url)?.let { requestBuilder.header("Referer", it) }
            source.buildOriginHeader(url)?.let { requestBuilder.header("Origin", it) }
            cookieProvider(url)?.takeIf { it.isNotEmpty() }?.let { requestBuilder.header("Cookie", it) }

            val channelIdx = MultiChannelOkHttpPool.nextChannelIndex()
            val call = MultiChannelOkHttpPool.clientAt(channelIdx).newCall(requestBuilder.build())
            val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { call.cancel() }
            try {
                call.execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    if (Site.isMainSiteHost(finalUrl) && !OfflineDownloadRules.isAllowedMainSiteSubtitleProxy(finalUrl)) {
                        throw NonRetryableOfflineException("为防封禁，禁止直接离线抓取主站资源")
                    }
                    if (!response.isSuccessful) {
                        throw OfflineDownloadException("字幕请求返回 HTTP ${response.code}")
                    }
                    val body = response.body ?: throw OfflineDownloadException("字幕返回空响应")
                    if (body.contentLength() > MAX_OFFLINE_SUBTITLE_BYTES) {
                        throw NonRetryableOfflineException("字幕文件过大")
                    }
                    val bytes = readBoundedAssetBytes(body.byteStream(), MAX_OFFLINE_SUBTITLE_BYTES)
                    if (!OfflineDownloadRules.isValidWebVtt(bytes)) {
                        throw NonRetryableOfflineException("字幕响应不是有效 WebVTT")
                    }
                    FetchedOfflineBytes(data = bytes, finalUrl = finalUrl)
                }
            } catch (e: CancellationException) {
                call.cancel()
                throw e
            } finally {
                cancelHandle?.dispose()
            }
        }

        private suspend fun fetchWithRetries(
            url: String,
            source: FilmSource,
            cookieProvider: (String) -> String?
        ): FetchedOfflineBytes = withContext(Dispatchers.IO) {
            if (Site.isMainSiteHost(url)) {
                throw NonRetryableOfflineException("为防封禁，禁止直接离线抓取主站资源")
            }
            var lastError: Exception = OfflineDownloadException("网络连接失败，请稍后重试")
            var lastChannel = -1
            for (attempt in 0 until MAX_FETCH_ATTEMPTS) {
                coroutineContext.ensureActive()
                val channelIdx = MultiChannelOkHttpPool.nextChannelIndex(excluding = lastChannel)
                lastChannel = channelIdx
                val startedMs = System.currentTimeMillis()
                val requestBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", source.userAgent)
                source.buildReferer(url)?.let { requestBuilder.header("Referer", it) }
                source.buildOriginHeader(url)?.let { requestBuilder.header("Origin", it) }
                cookieProvider(url)?.takeIf { it.isNotEmpty() }?.let { requestBuilder.header("Cookie", it) }

                val call = MultiChannelOkHttpPool.clientAt(channelIdx).newCall(requestBuilder.build())
                val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { call.cancel() }
                try {
                    val result = call.execute().use { response ->
                        val finalUrl = response.request.url.toString()
                        if (Site.isMainSiteHost(finalUrl)) {
                            throw NonRetryableOfflineException("为防封禁，禁止直接离线抓取主站资源")
                        }
                        if (!response.isSuccessful) {
                            val errBody = runCatching { response.body?.string().orEmpty().take(4096) }.getOrDefault("")
                            val recovery = MediaPlaybackDecisions.classifyHttpRecovery(response.code, errBody)
                            if (recovery == PlayerHttpRecovery.RateLimited || recovery == PlayerHttpRecovery.IpBanned) {
                                throw NonRetryableOfflineException(
                                    if (recovery == PlayerHttpRecovery.IpBanned) {
                                        SiteFetcher.IP_BANNED_USER_MESSAGE
                                    } else {
                                        SiteFetcher.RATE_LIMITED_USER_MESSAGE
                                    }
                                )
                            }
                            throw OfflineDownloadException("片源请求返回 HTTP ${response.code}")
                        }
                        val body = response.body ?: throw OfflineDownloadException("片源返回空响应")
                        val declaredLength = body.contentLength()
                        if (declaredLength > MAX_OFFLINE_ASSET_BYTES) {
                            throw NonRetryableOfflineException("当前片源单个文件过大，暂不支持离线缓存")
                        }
                        val bytes = readBoundedAssetBytes(body.byteStream(), MAX_OFFLINE_ASSET_BYTES)
                        if (bytes.isEmpty()) {
                            throw OfflineDownloadException("片源返回空响应")
                        }
                        val elapsedMs = System.currentTimeMillis() - startedMs
                        if (elapsedMs >= 2_500L && (bytes.size.toLong() * 1000L) / elapsedMs < 250L * 1024L) {
                            MultiChannelOkHttpPool.markSlotSlow(channelIdx)
                        }
                        FetchedOfflineBytes(
                            data = bytes,
                            finalUrl = finalUrl
                        )
                    }
                    return@withContext result
                } catch (e: CancellationException) {
                    call.cancel()
                    throw e
                } catch (e: NonRetryableOfflineException) {
                    throw e
                } catch (e: Exception) {
                    coroutineContext.ensureActive()
                    MultiChannelOkHttpPool.markSlotSlow(channelIdx)
                    lastError = e
                    if (attempt < MAX_FETCH_ATTEMPTS - 1) {
                        delay(600L * (attempt + 1))
                    }
                } finally {
                    cancelHandle?.dispose()
                }
            }
            throw lastError
        }

        private fun readBoundedAssetBytes(stream: InputStream, maxBytes: Int): ByteArray {
            val out = ByteArrayOutputStream(min(maxBytes, 256 * 1024))
            val buf = ByteArray(32 * 1024)
            var total = 0
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) {
                    throw NonRetryableOfflineException("当前片源单个文件过大，暂不支持离线缓存")
                }
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }

        private class NonRetryableOfflineException(message: String) : IOException(message)
    }
}
