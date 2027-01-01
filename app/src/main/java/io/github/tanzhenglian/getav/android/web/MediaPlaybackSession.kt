package io.github.tanzhenglian.getav.android.web

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.util.Log
import android.webkit.WebSettings
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.text.Subtitle
import androidx.media3.extractor.text.webvtt.WebvttParser
import io.github.tanzhenglian.getav.android.cast.CastMediaSource
import io.github.tanzhenglian.getav.android.data.OfflineDownloadRules
import io.github.tanzhenglian.getav.android.data.OfflineMovieRecord
import io.github.tanzhenglian.getav.android.data.OfflineQualityVariant
import io.github.tanzhenglian.getav.android.data.SiteRules
import io.github.tanzhenglian.getav.android.model.PlayerPreferences
import io.github.tanzhenglian.getav.android.model.ResolvedFilmMedia
import io.github.tanzhenglian.getav.android.ui.components.isTvDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URI
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

sealed class PlaybackMode {
    data object Loading : PlaybackMode()
    data object Native : PlaybackMode()
    data class Error(val message: String, val isRateLimited: Boolean = false) : PlaybackMode()
}

data class PlaybackTimeline(
    val elapsed: Double = 0.0,
    val start: Double = 0.0,
    val end: Double = 0.0,
    val duration: Double = 0.0
) {
    val canSeek: Boolean get() = end > start
}

@Serializable
data class SubtitleTrack(
    val url: String,
    val label: String = "字幕",
    val lang: String = "zh"
)

sealed class PlayerHttpRecovery {
    data object RateLimited : PlayerHttpRecovery()
    data object IpBanned : PlayerHttpRecovery()
    data object AuthDenied : PlayerHttpRecovery()
    data object Generic : PlayerHttpRecovery()
}

enum class PlayerCenterControlState {
    BUFFERING,
    PLAYING,
    PAUSED,
    ENDED
}

object MediaPlaybackDecisions {
    fun resolveCenterControlState(
        playbackState: Int,
        isPlaying: Boolean,
        playWhenReady: Boolean
    ): PlayerCenterControlState = when {
        playbackState == Player.STATE_ENDED -> PlayerCenterControlState.ENDED
        playbackState == Player.STATE_BUFFERING && playWhenReady -> PlayerCenterControlState.BUFFERING
        isPlaying -> PlayerCenterControlState.PLAYING
        else -> PlayerCenterControlState.PAUSED
    }

    fun shouldPauseOnToggle(
        playbackState: Int,
        isPlaying: Boolean,
        playWhenReady: Boolean
    ): Boolean {
        if (playbackState == Player.STATE_ENDED) return false
        return isPlaying || playWhenReady
    }

    fun shouldRestartFromStartOnResume(
        playbackState: Int,
        timeline: PlaybackTimeline
    ): Boolean {
        if (playbackState == Player.STATE_ENDED) return true
        return timeline.duration > 0.0 && timeline.elapsed >= timeline.duration - 0.3
    }

    fun findHttpError(error: Throwable?): Pair<Int, String>? {
        var cur: Throwable? = error
        var depth = 0
        while (cur != null && depth < 8) {
            if (cur is HttpDataSource.InvalidResponseCodeException) {
                val body = runCatching {
                    val bytes = cur.responseBody
                    if (bytes.isEmpty()) "" else String(bytes, 0, min(bytes.size, 16_384), Charsets.UTF_8)
                }.getOrDefault("")
                return cur.responseCode to body
            }
            cur = cur.cause
            depth++
        }
        return null
    }

    fun classifyHttpRecovery(statusCode: Int?, responseBody: String?): PlayerHttpRecovery {
        if (statusCode == 429) return PlayerHttpRecovery.RateLimited
        if (!responseBody.isNullOrBlank() && SiteFetcher.isIpBannedBody(responseBody)) {
            return PlayerHttpRecovery.IpBanned
        }
        if (statusCode == 401 || statusCode == 403) return PlayerHttpRecovery.AuthDenied
        return PlayerHttpRecovery.Generic
    }

    fun computeCoalescedSkipTarget(
        pendingTargetSec: Double?,
        currentPositionSec: Double,
        deltaSeconds: Int,
        minSec: Double,
        maxSec: Double
    ): Double {
        val base = pendingTargetSec ?: max(0.0, currentPositionSec)
        return min(maxSec, max(minSec, base + deltaSeconds))
    }

    fun shouldDisableMedia3Retry(error: Throwable?): Boolean {
        val (status, body) = findHttpError(error) ?: return false
        return when (classifyHttpRecovery(status, body)) {
            PlayerHttpRecovery.RateLimited, PlayerHttpRecovery.IpBanned -> true
            PlayerHttpRecovery.AuthDenied, PlayerHttpRecovery.Generic -> false
        }
    }

    /**
     * 仅电视端在线完整播放 HLS 且带外置 VTT 字幕时，改用 SingleSampleMediaSource 路径，
     * 避免 Media3 1.6.1 ProgressiveMediaPeriod 慢字幕阻塞 CompositeSequenceableLoader 调度后续视频分片。
     */
    fun shouldUseNonBlockingExternalVtt(
        isTv: Boolean,
        isHls: Boolean,
        hasExternalSubtitles: Boolean,
        isExcerpt: Boolean
    ): Boolean = isTv && isHls && hasExternalSubtitles && !isExcerpt

    /**
     * 从 MergingMediaPeriod 合并后的字幕轨 format.id（"1:"..）解析外置 VTT 在 FilmSource.subtitles 中的下标。
     * 主视频源占索引 0，外置字幕从 1 开始；非外置 VTT 或越界返回 null。
     */
    fun resolveSelectedExternalSubtitleIndex(
        formatId: String?,
        sampleMimeType: String?,
        subtitleCount: Int
    ): Int? {
        if (subtitleCount <= 0 || sampleMimeType != MimeTypes.TEXT_VTT || formatId.isNullOrBlank()) {
            return null
        }
        val childIndex = formatId.substringBefore(':').toIntOrNull() ?: return null
        val subtitleIndex = childIndex - 1
        return subtitleIndex.takeIf { it in 0 until subtitleCount }
    }
}

/**
 * 覆盖 Media3 默认重试与切轨策略：底层遇到 HTTP 429 或 403 IP_BANNED 时同时禁止重试（返回 C.TIME_UNSET）
 * 与自动切轨/切线路（返回 null），彻底阻止 DefaultHlsPlaylistTracker / Loader 在回调应用层前继续请求。
 */
@OptIn(UnstableApi::class)
internal class NoRateLimitRetryLoadErrorHandlingPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo
    ): LoadErrorHandlingPolicy.FallbackSelection? {
        if (MediaPlaybackDecisions.shouldDisableMedia3Retry(loadErrorInfo.exception)) {
            return null
        }
        return super.getFallbackSelectionFor(fallbackOptions, loadErrorInfo)
    }

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        if (MediaPlaybackDecisions.shouldDisableMedia3Retry(loadErrorInfo.exception)) {
            return C.TIME_UNSET
        }
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}

sealed class VideoQualitySelection {
    data object Highest : VideoQualitySelection()
    data object Auto : VideoQualitySelection()
    data class Fixed(
        val groupIndex: Int,
        val trackIndex: Int,
        val height: Int,
        val bitrate: Int
    ) : VideoQualitySelection()
}

data class VideoQualityOption(
    val id: String,
    val label: String,
    val height: Int,
    val bitrate: Int,
    val selection: VideoQualitySelection
)

object VideoQualityRules {
    fun resolutionLabel(height: Int, bitrate: Int): String = when {
        height >= 2160 -> "4K"
        height > 0 -> "${height}p"
        bitrate > 0 -> "${bitrate / 1000}k"
        else -> "默认"
    }

    fun shortBadgeLabel(height: Int?, selection: VideoQualitySelection): String = when (selection) {
        VideoQualitySelection.Highest -> height?.let { if (it >= 2160) "4K" else "${it}p" } ?: "最高清"
        VideoQualitySelection.Auto -> height?.let { "自动 ${if (it >= 2160) "4K" else "${it}p"}" } ?: "自动"
        is VideoQualitySelection.Fixed -> when {
            selection.height >= 2160 -> "4K"
            selection.height > 0 -> "${selection.height}p"
            selection.bitrate > 0 -> "${selection.bitrate / 1000}k"
            else -> "画质"
        }
    }

    /**
     * 对视频轨道按分辨率/码率去重并降序排列，默认过滤 360p/240p（除非片源仅有低清档），同一分辨率保留最高码率轨道。
     */
    fun buildUniqueSortedOptions(
        rawTracks: List<VideoQualitySelection.Fixed>
    ): List<VideoQualityOption> {
        if (rawTracks.isEmpty()) return emptyList()
        val hasHeight = rawTracks.any { it.height > 0 }
        val deduped = if (hasHeight) {
            val byHeight = rawTracks
                .filter { it.height > 0 }
                .groupBy { it.height }
                .values
                .map { sameHeight -> sameHeight.maxBy { it.bitrate } }
            val standard = byHeight.filter { it.height >= 480 }
            val chosen = if (standard.isNotEmpty()) standard else byHeight
            chosen.sortedWith(compareByDescending<VideoQualitySelection.Fixed> { it.height }.thenByDescending { it.bitrate })
        } else {
            rawTracks
                .groupBy { it.bitrate }
                .values
                .map { it.first() }
                .sortedByDescending { it.bitrate }
        }
        return deduped.map { fixed ->
            VideoQualityOption(
                id = "${fixed.groupIndex}:${fixed.trackIndex}:${fixed.height}:${fixed.bitrate}",
                label = resolutionLabel(fixed.height, fixed.bitrate),
                height = fixed.height,
                bitrate = fixed.bitrate,
                selection = fixed
            )
        }
    }
}

data class FilmSource(
    val url: String,
    val page: String,
    val userAgent: String,
    val referrerPolicy: String = "strict-origin-when-cross-origin",
    val cors: Boolean = false,
    val isHls: Boolean = true,
    val masterPlaylist: String? = null,
    val subtitles: List<SubtitleTrack> = emptyList()
) {
    fun buildReferer(targetUrl: String): String? {
        val pageOrigin = SiteRules.origin(page)
        val targetOrigin = SiteRules.origin(targetUrl)
        val same = pageOrigin.isNotEmpty() && pageOrigin == targetOrigin
        val downgrade = page.startsWith("https://", ignoreCase = true) &&
            !targetUrl.startsWith("https://", ignoreCase = true)
        val fullPage = runCatching {
            val u = URI(page)
            URI(u.scheme, null, u.host, u.port, u.path, u.query, null).toASCIIString()
        }.getOrDefault(page)

        return when (referrerPolicy.lowercase(Locale.ROOT)) {
            "no-referrer" -> null
            "same-origin" -> if (same) fullPage else null
            "origin" -> "$pageOrigin/"
            "strict-origin" -> if (downgrade) null else "$pageOrigin/"
            "unsafe-url" -> fullPage
            "no-referrer-when-downgrade" -> if (downgrade) null else fullPage
            "origin-when-cross-origin" -> if (same) fullPage else "$pageOrigin/"
            else -> if (downgrade) null else if (same) fullPage else "$pageOrigin/"
        }
    }

    fun buildOriginHeader(targetUrl: String): String? {
        val pageOrigin = SiteRules.origin(page)
        val targetOrigin = SiteRules.origin(targetUrl)
        if (!cors || pageOrigin.isEmpty() || pageOrigin == targetOrigin) return null
        return pageOrigin
    }
}

@Serializable
private data class InspectResult(
    val kind: String = "missing",
    val url: String? = null,
    val masterPlaylist: String? = null,
    val page: String? = null,
    val userAgent: String? = null,
    val policy: String? = null,
    val cors: Boolean? = null,
    val playlists: List<String>? = null,
    val subtitles: List<SubtitleTrack>? = null,
    val subDiag: String? = null
)

@OptIn(UnstableApi::class)
class MediaPlaybackSession(
    context: Context,
    entryUrl: String,
    private val excerptLengthSec: Double? = null
) : WebSession(
    appContext = context.applicationContext,
    entryUrl = entryUrl,
    autoplay = true,
    ruleProfile = ContentRuleProfile.DETAIL,
    injectCatalogExtractor = false,
    injectMediaObservers = true,
    lazy = true
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val json = Json { ignoreUnknownKeys = true }

    private val _mode = MutableStateFlow<PlaybackMode>(PlaybackMode.Loading)
    val mode: StateFlow<PlaybackMode> = _mode.asStateFlow()

    private val _status = MutableStateFlow("正在读取片源")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _timeline = MutableStateFlow(PlaybackTimeline())
    val timeline: StateFlow<PlaybackTimeline> = _timeline.asStateFlow()

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val _buffering = MutableStateFlow(false)
    val buffering: StateFlow<Boolean> = _buffering.asStateFlow()

    private val _ended = MutableStateFlow(false)
    val ended: StateFlow<Boolean> = _ended.asStateFlow()

    private val _hasPlayed = MutableStateFlow(false)
    val hasPlayed: StateFlow<Boolean> = _hasPlayed.asStateFlow()

    private val _needsSiteConfirmation = MutableStateFlow(false)
    val needsSiteConfirmation: StateFlow<Boolean> = _needsSiteConfirmation.asStateFlow()

    private val _videoQualityOptions = MutableStateFlow<List<VideoQualityOption>>(emptyList())
    val videoQualityOptions: StateFlow<List<VideoQualityOption>> = _videoQualityOptions.asStateFlow()

    private val _selectedQuality = MutableStateFlow<VideoQualitySelection>(VideoQualitySelection.Auto)
    val selectedQuality: StateFlow<VideoQualitySelection> = _selectedQuality.asStateFlow()

    private val _activeVideoHeight = MutableStateFlow<Int?>(null)
    val activeVideoHeight: StateFlow<Int?> = _activeVideoHeight.asStateFlow()

    private val _offlineBadgeLabel = MutableStateFlow<String?>(null)
    val offlineBadgeLabel: StateFlow<String?> = _offlineBadgeLabel.asStateFlow()

    private val _downloadableVariants = MutableStateFlow<List<OfflineQualityVariant>>(emptyList())
    val downloadableVariants: StateFlow<List<OfflineQualityVariant>> = _downloadableVariants.asStateFlow()

    private val isTv: Boolean = isTvDevice(appContext)
    private var tvTextOutput: TextOutput? = null
    private val trackSelector: DefaultTrackSelector
    private val bandwidthMeter: DefaultBandwidthMeter
    val player: ExoPlayer

    private var active = false
    private var generation = 0L
    private var resumeTime = 0.0
    private var wantsPlayback = true
    private var currentRate = 1.0
    private var renewals = 0
    private var refreshedAfterDenial = false
    private var playingSinceMs: Long? = null
    private var lastFailure: String? = null
    private var source: FilmSource? = null
    private var activeMediaLoader: MultiChannelMediaLoader? = null
    private var offlineRecordContext: Pair<OfflineMovieRecord, File>? = null
    private var forceBypassManifestCache = false
    private var lastVideoGroups: List<Tracks.Group> = emptyList()
    private var usingNonBlockingExternalVtt = false
    // 只保留当前字幕文件的解析结果，切换片源时释放。
    private var pausedSubtitle: Pair<ByteArray, Subtitle>? = null
    private var pausedSubtitleJob: Job? = null
    @Volatile
    private var sniffedHls: SniffedHlsRequest? = null
    @Volatile
    private var adPlaying: Boolean = false

    private var resolvingJob: Job? = null
    private var timeoutJob: Job? = null
    private var timelineJob: Job? = null
    private var skipCoalesceJob: Job? = null
    private var pendingSkipTargetSec: Double? = null

    init {
        val adaptiveSelectionFactory = AdaptiveTrackSelection.Factory(
            MIN_DURATION_FOR_QUALITY_INCREASE_MS,
            MAX_DURATION_FOR_QUALITY_DECREASE_MS,
            MIN_DURATION_TO_RETAIN_AFTER_DISCARD_MS,
            ABR_BANDWIDTH_FRACTION
        )
        trackSelector = DefaultTrackSelector(appContext, adaptiveSelectionFactory).apply {
            setParameters(
                buildUponParameters()
                    .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                    .setMaxVideoBitrate(Int.MAX_VALUE)
                    .setForceHighestSupportedBitrate(false)
            )
        }
        bandwidthMeter = DefaultBandwidthMeter.Builder(appContext)
            .setInitialBitrateEstimate(INITIAL_BITRATE_BPS)
            .build()

        val loadControl = if (excerptLengthSec == null) {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    30_000,
                    120_000,
                    1_000,
                    3_000
                )
                .setBackBuffer(30_000, true)
                .build()
        } else {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    4_000,
                    12_000,
                    1_000,
                    2_000
                )
                .build()
        }

        val playerBuilder = ExoPlayer.Builder(appContext)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(bandwidthMeter)
            .setLoadControl(loadControl)
        if (isTv && excerptLengthSec == null) {
            // 配合 TV 在线外置 VTT 走 SingleSampleMediaSource，为 Media3 1.6.1 TextRenderer 开启旧式字幕解码兼容
            val tvRenderersFactory = object : DefaultRenderersFactory(appContext) {
                override fun buildTextRenderers(
                    context: Context,
                    output: TextOutput,
                    outputLooper: Looper,
                    extensionRendererMode: Int,
                    out: ArrayList<Renderer>
                ) {
                    tvTextOutput = output
                    val renderer = TextRenderer(output, outputLooper)
                    @Suppress("DEPRECATION")
                    renderer.experimentalSetLegacyDecodingEnabled(true)
                    out.add(renderer)
                }
            }
            playerBuilder.setRenderersFactory(tvRenderersFactory)
        }
        player = playerBuilder.build()
        // 默认允许 ±1 秒关键帧容差（与 iOS 对齐），大幅加快拖动与连续快进恢复速度
        player.setSeekParameters(FAST_SEEK_PARAMETERS)

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (!active) return
                when (playbackState) {
                    Player.STATE_READY -> {
                        _needsSiteConfirmation.value = false
                        _mode.value = PlaybackMode.Native
                        _buffering.value = false
                        _ended.value = false
                        timeoutJob?.cancel()
                        updateTimeline()
                        if (wantsPlayback && !player.playWhenReady) {
                            player.playWhenReady = true
                        }
                    }
                    Player.STATE_BUFFERING -> {
                        playingSinceMs = null
                        _ended.value = false
                        val isActiveBuffering = wantsPlayback || player.playWhenReady
                        _buffering.value = isActiveBuffering
                        _status.value = if (isActiveBuffering) "正在缓冲" else "已暂停"
                        if (isActiveBuffering) {
                            armBufferingTimeout()
                        }
                    }
                    Player.STATE_ENDED -> {
                        if (excerptLengthSec != null) {
                            if (wantsPlayback) {
                                player.seekTo(0L)
                                player.playWhenReady = true
                            }
                        } else {
                            wantsPlayback = false
                            if (player.playWhenReady) {
                                player.playWhenReady = false
                            }
                            playingSinceMs = null
                            _playing.value = false
                            _buffering.value = false
                            _ended.value = true
                            _status.value = "已播完"
                            val rawDuration = player.duration
                            val duration = if (rawDuration != C.TIME_UNSET && rawDuration > 0L) rawDuration / 1000.0 else _timeline.value.duration
                            if (duration > 0.0) {
                                _timeline.value = _timeline.value.copy(
                                    elapsed = duration,
                                    end = max(_timeline.value.end, duration),
                                    duration = duration
                                )
                            }
                        }
                    }
                    Player.STATE_IDLE -> {
                        _buffering.value = false
                        _ended.value = false
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!active) return
                _playing.value = isPlaying
                if (isPlaying) {
                    wantsPlayback = true
                    _buffering.value = false
                    _ended.value = false
                    if (playingSinceMs == null) playingSinceMs = System.currentTimeMillis()
                    timeoutJob?.cancel()
                    _status.value = "正在播放"
                    _hasPlayed.value = true
                } else if (player.playbackState == Player.STATE_READY) {
                    playingSinceMs = null
                    _buffering.value = false
                    _status.value = "已暂停"
                } else if (player.playbackState == Player.STATE_BUFFERING) {
                    playingSinceMs = null
                    val isActiveBuffering = wantsPlayback || player.playWhenReady
                    _buffering.value = isActiveBuffering
                    _status.value = if (isActiveBuffering) "正在缓冲" else "已暂停"
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!active) return
                recoverFromPlayerError(error)
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (!active) return
                updateVideoTracks(tracks)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (!active) return
                if (videoSize.height > 0) {
                    _activeVideoHeight.value = videoSize.height
                }
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (!usingNonBlockingExternalVtt || !events.containsAny(
                        Player.EVENT_CUES, Player.EVENT_POSITION_DISCONTINUITY,
                        Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_IS_LOADING_CHANGED,
                        Player.EVENT_TRACKS_CHANGED
                    )
                ) return
                restorePausedSubtitle()
            }
        })
    }

    // 暂停定位会清空旧字幕，旧版 TextRenderer 在恢复播放前不会主动输出新字幕。
    private fun pausedSubtitleBytes(): ByteArray? {
        if (!active || !usingNonBlockingExternalVtt || player.playWhenReady ||
            player.playbackState != Player.STATE_READY || player.currentCues.cues.isNotEmpty()
        ) return null
        val url = resolveSelectedExternalSubtitleUrl(player.currentTracks, source ?: return null) ?: return null
        return activeMediaLoader?.cachedSubtitleBytes(url)
    }

    private fun restorePausedSubtitle() {
        val bytes = pausedSubtitleBytes() ?: return
        val output = tvTextOutput ?: return
        pausedSubtitleJob?.cancel()
        pausedSubtitleJob = scope.launch {
            val subtitle = pausedSubtitle?.takeIf { it.first === bytes }?.second
                ?: withContext(Dispatchers.Default) {
                    runCatching { WebvttParser().parseToLegacySubtitle(bytes, 0, bytes.size) }
                        .onFailure { Log.e("GetAV", "暂停定位时解析 VTT 失败", it) }
                        .getOrNull()
                } ?: return@launch
            // 后台解析期间可能已恢复播放、切轨或换片，按最新播放位置重新取字幕。
            if (pausedSubtitleBytes() !== bytes) return@launch
            pausedSubtitle = bytes to subtitle
            val positionUs = player.currentPosition * 1000L
            val cues = subtitle.getCues(positionUs)
            if (cues.isNotEmpty()) output.onCues(CueGroup(cues, positionUs))
        }
    }

    private fun clearPausedSubtitleRestoreState() {
        usingNonBlockingExternalVtt = false
        pausedSubtitleJob?.cancel()
        pausedSubtitleJob = null
        pausedSubtitle = null
    }

    private fun resolveSelectedExternalSubtitleUrl(tracks: Tracks, filmSource: FilmSource): String? {
        val subtitles = filmSource.subtitles
        if (subtitles.isEmpty()) return null
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT) continue
            for (trackIndex in 0 until group.length) {
                if (!group.isTrackSelected(trackIndex)) continue
                val format = group.getTrackFormat(trackIndex)
                val subtitleIndex = MediaPlaybackDecisions.resolveSelectedExternalSubtitleIndex(
                    formatId = format.id,
                    sampleMimeType = format.sampleMimeType,
                    subtitleCount = subtitles.size
                ) ?: continue
                return subtitles[subtitleIndex].url
            }
        }
        return null
    }

    private fun updateVideoTracks(tracks: Tracks) {
        val videoGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
        lastVideoGroups = videoGroups
        val rawTracks = mutableListOf<VideoQualitySelection.Fixed>()
        var currentHeight: Int? = null
        videoGroups.forEachIndexed { gIdx, group ->
            for (tIdx in 0 until group.length) {
                val fmt = group.getTrackFormat(tIdx)
                if (group.isTrackSelected(tIdx) && fmt.height > 0) {
                    currentHeight = fmt.height
                }
                if (group.isTrackSupported(tIdx)) {
                    rawTracks.add(
                        VideoQualitySelection.Fixed(
                            groupIndex = gIdx,
                            trackIndex = tIdx,
                            height = fmt.height.coerceAtLeast(0),
                            bitrate = fmt.bitrate.coerceAtLeast(0)
                        )
                    )
                }
            }
        }
        if (currentHeight != null) {
            _activeVideoHeight.value = currentHeight
        }
        _videoQualityOptions.value = VideoQualityRules.buildUniqueSortedOptions(rawTracks)
    }

    fun selectVideoQuality(selection: VideoQualitySelection) {
        _selectedQuality.value = selection
        applyTrackSelectionParameters(selection)
    }

    private fun applyTrackSelectionParameters(selection: VideoQualitySelection) {
        val builder = trackSelector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
            .setMaxVideoBitrate(Int.MAX_VALUE)
        when (selection) {
            VideoQualitySelection.Highest -> {
                builder.setForceHighestSupportedBitrate(true)
            }
            VideoQualitySelection.Auto -> {
                builder.setForceHighestSupportedBitrate(false)
            }
            is VideoQualitySelection.Fixed -> {
                builder.setForceHighestSupportedBitrate(false)
                val group = lastVideoGroups.getOrNull(selection.groupIndex)
                if (group != null && selection.trackIndex in 0 until group.length) {
                    builder.setOverrideForType(
                        TrackSelectionOverride(group.mediaTrackGroup, listOf(selection.trackIndex))
                    )
                }
            }
        }
        trackSelector.setParameters(builder)
    }

    fun start(atSeconds: Double, rate: Double, volume: Double) {
        if (active) return
        active = true
        _mode.value = PlaybackMode.Loading
        resumeTime = atSeconds
        setRate(rate)
        setVolume(volume)
        startTimelineTicker()
        open(ignoreCache = false)
    }

    /**
     * 使用详情页 SSR 直出片源直接起播，完全跳过隐藏 WebView 创建与二次请求。
     */
    fun startWithDirectSource(
        media: ResolvedFilmMedia,
        pageUrl: String,
        atSeconds: Double,
        rate: Double,
        volume: Double
    ) {
        val validUrl = media.url.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
        if (validUrl == null) {
            start(atSeconds = atSeconds, rate = rate, volume = volume)
            return
        }
        if (active) return
        active = true
        _mode.value = PlaybackMode.Loading
        resumeTime = atSeconds
        setRate(rate)
        setVolume(volume)
        startTimelineTicker()

        val validMaster = media.masterPlaylist?.takeIf { it.trimStart().startsWith("#EXTM3U") }
        val resolved = FilmSource(
            url = validUrl,
            page = pageUrl.ifBlank { entryUrl },
            userAgent = resolveDefaultUserAgent(),
            referrerPolicy = "strict-origin-when-cross-origin",
            cors = true,
            isHls = media.isHls || validMaster != null || isHlsPlaylistUrl(validUrl),
            masterPlaylist = validMaster,
            subtitles = media.subtitles.map { SubtitleTrack(url = it.url, label = it.label, lang = it.lang) }
        )
        Log.i(
            "GetAV",
            "MediaPlayback started via SSR direct source: isHls=${resolved.isHls} master=${resolved.masterPlaylist != null} subs=${resolved.subtitles.size}"
        )
        if (resolved.subtitles.isEmpty() && !media.subDiag.isNullOrBlank()) {
            Log.i("GetAV", "SUB_EMPTY_SSR ${media.subDiag}")
        }
        attachMediaSource(resolved)
    }

    fun activeDownloadContext(): Pair<FilmSource, SubtitleTrack?>? {
        val current = source ?: return null
        return current to current.subtitles.firstOrNull()
    }

    /**
     * 构造当前影片可供 DLNA 电视投屏的媒体源（优先离线目录，否则选取在线清晰度档位与字幕缓存）。
     */
    fun activeCastSource(filmId: String, title: String): CastMediaSource? {
        val offlineCtx = offlineRecordContext
        if (offlineCtx != null && File(offlineCtx.second, "index.m3u8").isFile) {
            return CastMediaSource.OfflineDirectory(
                filmId = filmId,
                title = title,
                movieDir = offlineCtx.second,
                hasSubtitle = offlineCtx.first.hasSubtitle,
                qualityLabel = "离线 · ${offlineCtx.first.qualityLabel}"
            )
        }
        val current = source ?: return null
        val variants = _downloadableVariants.value
        val selected = _selectedQuality.value
        val chosenVariant = when {
            variants.isEmpty() -> null
            selected is VideoQualitySelection.Fixed && selected.height > 0 -> {
                variants.firstOrNull { it.height == selected.height } ?: variants.first()
            }
            else -> variants.first()
        }
        val sub = current.subtitles.firstOrNull()
        val preloadedSub = sub?.url?.let { cachedSubtitleBytes(it) }
        return CastMediaSource.OnlineStream(
            filmId = filmId,
            title = title,
            filmSource = current,
            preferredPlaylistUrl = chosenVariant?.url,
            qualityLabel = chosenVariant?.shortLabel,
            preloadedSubtitleBytes = preloadedSub,
            subtitleUrl = sub?.url
        )
    }

    /**
     * 退出电视投屏时把电视进度同步回手机本地播放器。
     */
    fun syncPositionFromCast(seconds: Double, autoResume: Boolean = false) {
        if (seconds.isFinite() && seconds > 0.5) {
            resumeTime = seconds
            if (_mode.value == PlaybackMode.Native && _timeline.value.canSeek) {
                seek(seconds, exact = false)
            }
        }
        if (autoResume) {
            resume()
        }
    }

    fun cachedSubtitleBytes(url: String): ByteArray? = activeMediaLoader?.cachedSubtitleBytes(url)

    /**
     * 使用本地已下载完成的离线影片目录 100% 离线播放（直接通过 Media3 FileDataSource 读取本地 index.m3u8 与 subtitle.vtt）。
     */
    fun startWithOfflineRecord(
        record: OfflineMovieRecord,
        movieDir: File,
        atSeconds: Double,
        rate: Double,
        volume: Double
    ) {
        if (active) return
        val playlistFile = File(movieDir, "index.m3u8")
        if (!playlistFile.isFile || playlistFile.length() <= 0L) {
            start(atSeconds = atSeconds, rate = rate, volume = volume)
            return
        }
        active = true
        offlineRecordContext = record to movieDir
        _offlineBadgeLabel.value = "离线 · ${record.qualityLabel}"
        _mode.value = PlaybackMode.Loading
        _status.value = "正在载入离线影片"
        resumeTime = atSeconds
        setRate(rate)
        setVolume(volume)
        startTimelineTicker()
        attachOfflineMediaSource(record, movieDir)
    }

    private fun attachOfflineMediaSource(record: OfflineMovieRecord, movieDir: File) {
        timeoutJob?.cancel()
        unloadToBlank()
        activeMediaLoader?.release()
        activeMediaLoader = null
        clearPausedSubtitleRestoreState()

        val playlistFile = File(movieDir, "index.m3u8")
        if (!playlistFile.isFile || playlistFile.length() <= 0L) {
            showError("离线影片文件缺失，请删除后重新缓存。")
            return
        }
        val mediaItemBuilder = MediaItem.Builder()
            .setUri(Uri.fromFile(playlistFile))
            .setMimeType(MimeTypes.APPLICATION_M3U8)

        val vttFile = File(movieDir, "subtitle.vtt")
        val hasLocalSubtitle = record.hasSubtitle && vttFile.isFile && vttFile.length() > 0L
        if (hasLocalSubtitle) {
            mediaItemBuilder.setSubtitleConfigurations(
                listOf(
                    MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(vttFile))
                        .setMimeType(MimeTypes.TEXT_VTT)
                        .setLanguage("zh")
                        .setLabel(record.subtitleLabel ?: "中文字幕")
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build()
                )
            )
        }
        val mediaItem = mediaItemBuilder.build()
        val fileDataSourceFactory = FileDataSource.Factory()
        val mediaSource = if (hasLocalSubtitle) {
            DefaultMediaSourceFactory(fileDataSourceFactory).createMediaSource(mediaItem)
        } else {
            HlsMediaSource.Factory(fileDataSourceFactory)
                .setAllowChunklessPreparation(true)
                .createMediaSource(mediaItem)
        }

        player.setSeekParameters(FAST_SEEK_PARAMETERS)
        val startPositionMs = if (resumeTime.isFinite() && resumeTime > 0.5 && excerptLengthSec == null) {
            (resumeTime * 1000.0).toLong()
        } else {
            C.TIME_UNSET
        }
        if (startPositionMs != C.TIME_UNSET) {
            player.setMediaSource(mediaSource, startPositionMs)
        } else {
            player.setMediaSource(mediaSource)
        }
        player.playbackParameters = PlaybackParameters(currentRate.toFloat())
        player.playWhenReady = wantsPlayback
        player.prepare()
    }

    /**
     * 外部同源请求（如详情页 SSR）已确认触发限流或封禁时直接熔断，避免播放器发起第二次请求。
     */
    fun failExternalError(message: String, isRateLimited: Boolean = false) {
        if (!active) {
            active = true
            startTimelineTicker()
        }
        _needsSiteConfirmation.value = false
        lastFailure = null
        showError(message, isRateLimited = isRateLimited)
    }

    private fun resolveDefaultUserAgent(): String {
        if (hasWebView) {
            val wvUa = webView.settings.userAgentString
            if (!wvUa.isNullOrBlank()) return wvUa
        }
        return runCatching { WebSettings.getDefaultUserAgent(appContext) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_FALLBACK_UA
    }

    private fun startTimelineTicker() {
        timelineJob?.cancel()
        timelineJob = scope.launch {
            while (isActive) {
                updateTimeline()
                delay(400L)
            }
        }
    }

    override fun onHlsRequestSniffed(request: SniffedHlsRequest) {
        if (!active || source != null || adPlaying) return
        Log.i("GetAV", "MediaPlayback sniffed HLS stream")
        val existing = sniffedHls
        val isMaster = Regex("/(?:master|playlist|index|multivariant)\\.m3u8$", RegexOption.IGNORE_CASE)
            .containsMatchIn(runCatching { URI(request.url).path.orEmpty() }.getOrDefault(""))
        if (existing == null || isMaster) {
            sniffedHls = request
        }
    }

    override fun onNavigationStarted(url: String?) {
        if (!active || source != null || _mode.value != PlaybackMode.Loading) return
        resetResolutionState()
        _status.value = if (renewals == 0) {
            "正在读取片源"
        } else {
            "正在刷新片源，准备从 ${PlayerPreferences.clock(resumeTime)} 继续"
        }
        val currentGen = generation
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(45_000L)
            if (isActive && generation == currentGen && source == null && _mode.value == PlaybackMode.Loading) {
                showError("站点未及时返回片源，请稍后重试。")
            }
        }
    }

    override fun onNavigationCommitted(url: String?) {
        if (url == "about:blank") return
        if (_mode.value == PlaybackMode.Loading && source == null) {
            startResolving()
        }
    }

    override fun onNavigationFinished(url: String?) {
        if (url == "about:blank") return
        if (_mode.value == PlaybackMode.Loading && source == null) {
            startResolving()
        }
    }

    override fun onNavigationFailed(description: String, isNetworkError: Boolean) {
        if (active && _mode.value == PlaybackMode.Loading && source == null) {
            showError(description)
        }
    }

    override fun onMainFrameHttpError(statusCode: Int, url: String?) {
        if (!active || _mode.value != PlaybackMode.Loading || source != null) return
        if (statusCode == 429) {
            lastFailure = "页面请求返回 HTTP 429"
            _needsSiteConfirmation.value = false
            showError(SiteFetcher.RATE_LIMITED_USER_MESSAGE, isRateLimited = true)
        }
    }

    private fun startResolving() {
        if (!active || _mode.value != PlaybackMode.Loading || source != null || resolvingJob != null) return
        val currentGen = generation
        resolvingJob = scope.launch {
            var primed = false
            var adTicks = 0
            var attempt = 0
            while (attempt < 65) {
                if (!isActive || !active || generation != currentGen || _mode.value != PlaybackMode.Loading) return@launch
                val passiveLimit = if (isPageLoading) 3 else 1
                if (attempt == passiveLimit && !adPlaying) {
                    _status.value = "正在从当前会话查找视频流"
                }
                val stage = when {
                    attempt < passiveLimit -> "passive"
                    primed -> "load"
                    else -> "prepare"
                }
                val inspected = inspectMedia(stage)
                if (!isActive || generation != currentGen || _mode.value != PlaybackMode.Loading) return@launch

                when (inspected?.kind) {
                    "ad" -> {
                        adPlaying = true
                        sniffedHls = null
                        _status.value = "正在等待/跳过前置广告..."
                        adTicks++
                        if (adTicks < 45) {
                            delay(400L)
                            continue
                        }
                    }
                    "gate" -> {
                        adPlaying = false
                        _needsSiteConfirmation.value = true
                        showError("站点要求验证。完成后可从上次进度继续。")
                        return@launch
                    }
                    "protected" -> {
                        adPlaying = false
                        _needsSiteConfirmation.value = false
                        showError("此片源受内容保护，暂无法播放。")
                        return@launch
                    }
                    "prime" -> {
                        adPlaying = false
                        primed = true
                    }
                    "media" -> {
                        adPlaying = false
                        val resolved = buildFilmSource(inspected)
                        if (resolved != null && isActive && generation == currentGen) {
                            Log.i("GetAV", "MediaPlayback resolved via JS: isHls=${resolved.isHls} subs=${resolved.subtitles.size}")
                            attachMediaSource(resolved)
                            return@launch
                        }
                    }
                    else -> {
                        adPlaying = false
                        if (attempt == 0 || attempt == 3) {
                            val pageText = evaluateJsString(
                                "(function(){ return (document.body && document.body.innerText) ? document.body.innerText.slice(0, 4096) : ''; })()"
                            )
                            if (!isActive || generation != currentGen || _mode.value != PlaybackMode.Loading) return@launch
                            if (!pageText.isNullOrBlank() && SiteFetcher.isIpBannedBody(pageText)) {
                                _needsSiteConfirmation.value = false
                                showError(SiteFetcher.IP_BANNED_USER_MESSAGE, isRateLimited = true)
                                return@launch
                            }
                        }
                    }
                }

                val sniffed = sniffedHls
                if (sniffed != null && !adPlaying && attempt >= passiveLimit) {
                    val ua = sniffed.userAgent ?: webView.settings.userAgentString.orEmpty()
                    val subtitles = inspectSubtitles()
                    val resolved = FilmSource(
                        url = sniffed.url,
                        page = sniffed.referer ?: currentUrl ?: entryUrl,
                        userAgent = ua,
                        referrerPolicy = "strict-origin-when-cross-origin",
                        cors = sniffed.origin != null,
                        isHls = true,
                        subtitles = subtitles
                    )
                    Log.i("GetAV", "MediaPlayback resolved via sniffed HLS: subs=${subtitles.size}")
                    attachMediaSource(resolved)
                    return@launch
                }

                attempt++
                delay(if (attempt < 8) 250L else 400L)
            }
            if (active && generation == currentGen && source == null && _mode.value == PlaybackMode.Loading) {
                showError("暂未解析到直连视频流，请重新载入或稍后重试。")
            }
        }
    }

    private suspend fun inspectSubtitles(): List<SubtitleTrack> {
        val raw = evaluateJsString(
            """
            (function() {
              try {
                if (!window.missavFilm || typeof window.missavFilm.subtitles !== 'function') return '[]';
                return JSON.stringify(window.missavFilm.subtitles() || []);
              } catch (e) {
                return '[]';
              }
            })();
            """.trimIndent()
        ) ?: return emptyList()
        return runCatching { json.decodeFromString<List<SubtitleTrack>>(raw) }.getOrDefault(emptyList())
    }

    private suspend fun inspectMedia(stage: String): InspectResult? {
        val raw = evaluateJsString(
            """
            (function() {
              try {
                if (!window.missavFilm) return null;
                var records = typeof window.__missavObservedHLS === 'function' ? window.__missavObservedHLS() : [];
                var res = window.missavFilm.inspect(records, "$stage");
                return res ? JSON.stringify(res) : null;
              } catch (e) {
                return null;
              }
            })();
            """.trimIndent()
        ) ?: return null
        return runCatching { json.decodeFromString<InspectResult>(raw) }.getOrNull()
    }

    private fun buildFilmSource(result: InspectResult): FilmSource? {
        val url = result.url?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
            ?: return null
        val page = result.page?.takeIf { it.isNotBlank() } ?: currentUrl ?: entryUrl
        val ua = result.userAgent?.takeIf { it.isNotBlank() } ?: webView.settings.userAgentString.orEmpty()
        val hasSyntheticMaster = !result.masterPlaylist.isNullOrBlank() &&
            result.masterPlaylist.trimStart().startsWith("#EXTM3U")
        val isHls = hasSyntheticMaster ||
            result.playlists?.contains(url) == true ||
            isHlsPlaylistUrl(url)
        val subtitles = result.subtitles.orEmpty()
        if (subtitles.isEmpty() && !result.subDiag.isNullOrBlank()) {
            Log.i("GetAV", "SUB_EMPTY_WV ${result.subDiag}")
        }
        return FilmSource(
            url = url,
            page = page,
            userAgent = ua,
            referrerPolicy = result.policy ?: "strict-origin-when-cross-origin",
            cors = result.cors ?: false,
            isHls = isHls,
            masterPlaylist = if (hasSyntheticMaster) result.masterPlaylist else null,
            subtitles = subtitles
        )
    }

    private fun attachMediaSource(filmSource: FilmSource) {
        timeoutJob?.cancel()
        offlineRecordContext = null
        _offlineBadgeLabel.value = null
        source = filmSource
        _downloadableVariants.value = if (filmSource.isHls) {
            OfflineDownloadRules.parseSelectableVariants(
                masterPlaylist = filmSource.masterPlaylist,
                fallbackUrl = filmSource.url,
                baseUrl = filmSource.page
            )
        } else {
            emptyList()
        }
        // 切入原生 ExoPlayer 后立即卸载隐藏 WebView 到 about:blank，彻底终止网页端播放器与广告抢带宽
        unloadToBlank()

        _status.value = "正在缓冲"
        // 使用 4 个独立 OkHttp 连接池 + 主清 Manifest 提前预热去重 + 当前分片绝对优先的独立通道预取
        player.setSeekParameters(FAST_SEEK_PARAMETERS)
        val startPositionMs = if (resumeTime.isFinite() && resumeTime > 0.5 && excerptLengthSec == null) {
            (resumeTime * 1000.0).toLong()
        } else {
            C.TIME_UNSET
        }
        val initialResumeSec = if (startPositionMs != C.TIME_UNSET) startPositionMs / 1000.0 else 0.0
        val bypassManifest = forceBypassManifestCache || renewals > 0
        forceBypassManifestCache = false
        activeMediaLoader?.release()
        val dataSourceFactory = MultiChannelMediaLoader(
            filmSource = filmSource,
            syntheticMasterUrl = SYNTHETIC_MASTER_URL,
            initialResumeSeconds = initialResumeSec,
            enablePrefetch = excerptLengthSec == null,
            diskCache = if (excerptLengthSec == null) VideoDiskCache.getInstance(appContext) else null,
            bypassManifestDiskCache = bypassManifest,
            prefetchTransferListener = bandwidthMeter.transferListener
        )
        activeMediaLoader = dataSourceFactory
        dataSourceFactory.warmupPrimaryManifest()

        val playbackUri = if (!filmSource.masterPlaylist.isNullOrEmpty()) SYNTHETIC_MASTER_URL else filmSource.url
        val mediaItemBuilder = MediaItem.Builder().setUri(Uri.parse(playbackUri))
        if (filmSource.isHls) {
            mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        if (filmSource.subtitles.isNotEmpty() && excerptLengthSec == null) {
            val subtitleConfigs = filmSource.subtitles.mapIndexed { idx, track ->
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(track.url))
                    .setMimeType(MimeTypes.TEXT_VTT)
                    .setLanguage(track.lang)
                    .setLabel(track.label)
                    .setSelectionFlags(if (idx == 0) C.SELECTION_FLAG_DEFAULT else 0)
                    .build()
            }
            mediaItemBuilder.setSubtitleConfigurations(subtitleConfigs)
        }
        if (excerptLengthSec != null) {
            mediaItemBuilder.setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(0L)
                    .setEndPositionMs((excerptLengthSec * 1000.0).toLong())
                    .build()
            )
        }
        val mediaItem = mediaItemBuilder.build()

        val useNonBlockingVtt = MediaPlaybackDecisions.shouldUseNonBlockingExternalVtt(
            isTv = isTv,
            isHls = filmSource.isHls,
            hasExternalSubtitles = filmSource.subtitles.isNotEmpty(),
            isExcerpt = excerptLengthSec != null
        )
        clearPausedSubtitleRestoreState()
        usingNonBlockingExternalVtt = useNonBlockingVtt
        val loadErrorPolicy = NoRateLimitRetryLoadErrorHandlingPolicy()
        val mediaSource = if (filmSource.isHls && filmSource.subtitles.isEmpty()) {
            HlsMediaSource.Factory(dataSourceFactory)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .setAllowChunklessPreparation(true)
                .createMediaSource(mediaItem)
        } else {
            val factory = DefaultMediaSourceFactory(dataSourceFactory)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
            if (useNonBlockingVtt) {
                @Suppress("DEPRECATION")
                factory.experimentalParseSubtitlesDuringExtraction(false)
            }
            factory.createMediaSource(mediaItem)
        }

        // 直接按所选画质起播（默认最高清原画直出，不先降级到 480p 避免起播糊屏与中途切轨顿挫）
        applyTrackSelectionParameters(_selectedQuality.value)
        player.setSeekParameters(FAST_SEEK_PARAMETERS)

        // 断点续播时原子传入 startPositionMs，避免 ExoPlayer 先下载第 0~3 片再跳转
        if (startPositionMs != C.TIME_UNSET) {
            player.setMediaSource(mediaSource, startPositionMs)
        } else {
            player.setMediaSource(mediaSource)
        }
        player.playbackParameters = PlaybackParameters(currentRate.toFloat())
        player.playWhenReady = wantsPlayback
        player.prepare()
        armBufferingTimeout()
    }

    private fun armBufferingTimeout() {
        timeoutJob?.cancel()
        val startPos = player.currentPosition
        val startBuffered = player.bufferedPosition
        timeoutJob = scope.launch {
            delay(15_000L)
            if (!isActive || !active) return@launch
            if (player.playbackState == Player.STATE_BUFFERING && wantsPlayback) {
                val nowPos = player.currentPosition
                val nowBuffered = player.bufferedPosition
                if (nowPos > startPos + 250L || nowBuffered > startBuffered + 250L) {
                    armBufferingTimeout()
                } else if (offlineRecordContext != null) {
                    lastFailure = "离线缓冲超时"
                    showError("离线影片缓冲超时，请尝试重新载入或重新缓存。", preserveOffline = true)
                } else {
                    recoverGeneric("缓冲连续 15 秒没有进展")
                }
            }
        }
    }

    private fun recoverFromPlayerError(error: PlaybackException) {
        val currentSec = player.currentPosition / 1000.0
        if (currentSec.isFinite() && currentSec > 0.0) {
            resumeTime = currentSec
        }
        if (offlineRecordContext != null) {
            lastFailure = error.errorCodeName
            showError("离线影片读取失败，请尝试删除后重新缓存。", preserveOffline = true)
            return
        }
        val httpError = MediaPlaybackDecisions.findHttpError(error)
        val httpStatus = httpError?.first
        val httpBody = httpError?.second
        lastFailure = if (httpStatus != null) {
            "媒体请求返回 HTTP $httpStatus"
        } else {
            error.errorCodeName
        }

        when (MediaPlaybackDecisions.classifyHttpRecovery(httpStatus, httpBody)) {
            PlayerHttpRecovery.RateLimited -> {
                _needsSiteConfirmation.value = false
                showError(SiteFetcher.RATE_LIMITED_USER_MESSAGE, isRateLimited = true)
            }
            PlayerHttpRecovery.IpBanned -> {
                _needsSiteConfirmation.value = false
                showError(SiteFetcher.IP_BANNED_USER_MESSAGE, isRateLimited = true)
            }
            PlayerHttpRecovery.AuthDenied -> {
                _needsSiteConfirmation.value = true
                source?.url?.let { VideoDiskCache.getInstance(appContext).invalidateManifest(it) }
                if (refreshedAfterDenial) {
                    showError("站点刷新后仍拒绝媒体请求，请前往影片页确认访问权限。")
                } else {
                    refreshedAfterDenial = true
                    renewals++
                    reloadSource()
                }
            }
            PlayerHttpRecovery.Generic -> {
                recoverGeneric(lastFailure ?: "播放异常")
            }
        }
    }

    private fun recoverGeneric(detail: String) {
        lastFailure = detail
        if (offlineRecordContext != null) {
            showError("离线影片播放异常，请尝试重新载入或重新缓存。", preserveOffline = true)
            return
        }
        if (renewals < 2) {
            renewals++
            reloadSource()
        } else {
            showError("刷新片源后仍无法继续播放，请稍后重试。")
        }
    }

    private fun updateTimeline() {
        if (player.playbackState != Player.STATE_READY && player.playbackState != Player.STATE_BUFFERING) return
        val rawDuration = player.duration
        val duration = if (rawDuration != C.TIME_UNSET && rawDuration > 0L) rawDuration / 1000.0 else 0.0
        val playerElapsed = max(0.0, player.currentPosition / 1000.0)
        val elapsed = pendingSkipTargetSec ?: playerElapsed
        val end = if (duration > 0.0) duration else max(elapsed, player.bufferedPosition / 1000.0)
        val next = PlaybackTimeline(
            elapsed = elapsed,
            start = 0.0,
            end = end,
            duration = duration
        )
        if (_timeline.value != next) {
            _timeline.value = next
        }
        if (playerElapsed > 0.0 && excerptLengthSec == null && pendingSkipTargetSec == null) {
            resumeTime = playerElapsed
        }
        val since = playingSinceMs
        if (since != null && System.currentTimeMillis() - since >= 30_000L) {
            renewals = 0
            refreshedAfterDenial = false
            lastFailure = null
        }
    }

    fun seek(seconds: Double, exact: Boolean = false) {
        if (_mode.value != PlaybackMode.Native || !seconds.isFinite()) return
        val tl = _timeline.value
        if (!tl.canSeek) return
        skipCoalesceJob?.cancel()
        skipCoalesceJob = null
        pendingSkipTargetSec = null
        executeSeekNow(seconds, tl, exact = exact)
    }

    private fun executeSeekNow(seconds: Double, tl: PlaybackTimeline, exact: Boolean = false) {
        val clamped = min(tl.end, max(tl.start, seconds))
        val targetMs = (clamped * 1000.0).toLong()
        resumeTime = clamped
        val currentPosMs = player.currentPosition
        val bufferedPosMs = player.bufferedPosition
        val alreadyBuffered = currentPosMs >= 0L &&
            bufferedPosMs > currentPosMs + 500L &&
            targetMs in currentPosMs..(bufferedPosMs - 500L)
        if (!alreadyBuffered) {
            // 目标尚未缓冲时，先通知加载器取消旧位置预取并主动预热目标分片，再驱动 ExoPlayer 跳转
            activeMediaLoader?.prepareForSeek(clamped)
        }
        player.setSeekParameters(if (exact) EXACT_SEEK_PARAMETERS else FAST_SEEK_PARAMETERS)
        player.seekTo(targetMs)
        _timeline.value = tl.copy(elapsed = clamped)
        if (wantsPlayback) {
            armBufferingTimeout()
        }
    }

    fun skip(deltaSeconds: Int) {
        if (_mode.value != PlaybackMode.Native) return
        val tl = _timeline.value
        if (!tl.canSeek) return
        val target = MediaPlaybackDecisions.computeCoalescedSkipTarget(
            pendingTargetSec = pendingSkipTargetSec,
            currentPositionSec = player.currentPosition / 1000.0,
            deltaSeconds = deltaSeconds,
            minSec = tl.start,
            maxSec = tl.end
        )
        pendingSkipTargetSec = target
        resumeTime = target
        _timeline.value = tl.copy(elapsed = target)
        // 连续双击快进/快退合并（180ms 窗口），避免 5 连点发出 5 次废弃分片请求
        skipCoalesceJob?.cancel()
        val currentGen = generation
        skipCoalesceJob = scope.launch {
            delay(SKIP_COALESCE_MS)
            skipCoalesceJob = null
            if (!isActive || !active || generation != currentGen || _mode.value != PlaybackMode.Native) return@launch
            val finalTarget = pendingSkipTargetSec ?: return@launch
            pendingSkipTargetSec = null
            executeSeekNow(finalTarget, _timeline.value)
        }
    }

    fun pause() {
        wantsPlayback = false
        playingSinceMs = null
        player.playWhenReady = false
        player.pause()
        _playing.value = false
        _buffering.value = false
        if (_mode.value == PlaybackMode.Native) {
            _status.value = "已暂停"
        }
    }

    fun resume() {
        wantsPlayback = true
        if (_mode.value == PlaybackMode.Native) {
            val tl = _timeline.value
            if (MediaPlaybackDecisions.shouldRestartFromStartOnResume(player.playbackState, tl)) {
                resumeTime = 0.0
                player.seekTo(0L)
                _timeline.value = tl.copy(elapsed = 0.0)
            }
            _ended.value = false
            if (player.playbackState == Player.STATE_BUFFERING) {
                _buffering.value = true
                _status.value = "正在缓冲"
                armBufferingTimeout()
            }
            player.playWhenReady = true
            player.play()
        }
    }

    fun togglePlayback() {
        if (_mode.value != PlaybackMode.Native) return
        if (MediaPlaybackDecisions.shouldPauseOnToggle(player.playbackState, player.isPlaying, player.playWhenReady)) {
            pause()
        } else {
            resume()
        }
    }

    fun setRate(value: Double) {
        currentRate = if (value in PlayerPreferences.rates) value else 1.0
        player.playbackParameters = PlaybackParameters(currentRate.toFloat())
    }

    fun setVolume(value: Double) {
        player.volume = min(1.0, max(0.0, value)).toFloat()
    }

    fun exitOfflineAndReloadOnline() {
        val currentSec = player.currentPosition / 1000.0
        if (currentSec.isFinite() && currentSec > 0.0) {
            resumeTime = currentSec
        }
        offlineRecordContext = null
        _offlineBadgeLabel.value = null
        reloadFilm()
    }

    fun reloadFilm() {
        if (!active) {
            active = true
            startTimelineTicker()
        }
        renewals = 0
        refreshedAfterDenial = false
        _needsSiteConfirmation.value = false
        lastFailure = null
        val offlineCtx = offlineRecordContext
        if (offlineCtx != null && File(offlineCtx.second, "index.m3u8").isFile) {
            resetResolutionState(preserveOffline = true)
            _mode.value = PlaybackMode.Loading
            _status.value = "正在载入离线影片"
            attachOfflineMediaSource(offlineCtx.first, offlineCtx.second)
            return
        }
        offlineRecordContext = null
        _offlineBadgeLabel.value = null
        forceBypassManifestCache = true
        source?.url?.let { VideoDiskCache.getInstance(appContext).invalidateManifest(it) }
        reloadSource()
    }

    private fun reloadSource() {
        resetResolutionState()
        _mode.value = PlaybackMode.Loading
        loadUrl(entryUrl, ignoreCache = true)
    }

    private fun resetResolutionState(preserveOffline: Boolean = false) {
        generation++
        resolvingJob?.cancel()
        resolvingJob = null
        timeoutJob?.cancel()
        timeoutJob = null
        skipCoalesceJob?.cancel()
        skipCoalesceJob = null
        pendingSkipTargetSec = null
        playingSinceMs = null
        sniffedHls = null
        adPlaying = false
        source = null
        if (!preserveOffline) {
            offlineRecordContext = null
            _offlineBadgeLabel.value = null
            _downloadableVariants.value = emptyList()
        }
        activeMediaLoader?.release()
        activeMediaLoader = null
        clearPausedSubtitleRestoreState()
        lastVideoGroups = emptyList()
        _videoQualityOptions.value = emptyList()
        _activeVideoHeight.value = null
        if (_selectedQuality.value is VideoQualitySelection.Fixed) {
            _selectedQuality.value = VideoQualitySelection.Auto
        }
        applyTrackSelectionParameters(_selectedQuality.value)
        _playing.value = false
        _buffering.value = false
        _ended.value = false
        player.stop()
        player.clearMediaItems()
    }

    private fun showError(
        message: String,
        isRateLimited: Boolean = false,
        preserveOffline: Boolean = false
    ) {
        val position = if (_hasPlayed.value) "上次进度 ${PlayerPreferences.clock(resumeTime)}。" else ""
        val detail = lastFailure?.let { "（$it）" }.orEmpty()
        resetResolutionState(preserveOffline = preserveOffline)
        _mode.value = PlaybackMode.Error(position + message + detail, isRateLimited = isRateLimited)
    }

    private fun isHlsPlaylistUrl(url: String): Boolean {
        val path = runCatching { URI(url).path?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
        return path.endsWith(".m3u8") || path.endsWith("/index.txt")
    }

    fun stop() {
        if (!active && isDestroyed) return
        active = false
        timelineJob?.cancel()
        timelineJob = null
        resetResolutionState()
        tvTextOutput = null
        player.release()
        scope.cancel()
        destroy()
    }

    companion object {
        private const val SYNTHETIC_MASTER_URL = "https://getav-master.invalid/master.m3u8"
        private const val DEFAULT_FALLBACK_UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private const val INITIAL_BITRATE_BPS = 8_000_000L
        private const val SKIP_COALESCE_MS = 180L
        private const val MIN_DURATION_FOR_QUALITY_INCREASE_MS = 3_000
        private const val MAX_DURATION_FOR_QUALITY_DECREASE_MS = 20_000
        private const val MIN_DURATION_TO_RETAIN_AFTER_DISCARD_MS = 20_000
        private const val ABR_BANDWIDTH_FRACTION = 0.85f
        private val FAST_SEEK_PARAMETERS = SeekParameters(1_000_000L, 1_000_000L)
        private val EXACT_SEEK_PARAMETERS = SeekParameters.EXACT
    }
}
