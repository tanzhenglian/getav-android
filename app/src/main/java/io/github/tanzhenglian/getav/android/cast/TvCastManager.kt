package io.github.tanzhenglian.getav.android.cast

import android.content.Context
import android.util.Log
import io.github.tanzhenglian.getav.android.web.VideoDiskCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/**
 * 应用级电视投屏管理器：协调 SSDP 发现、局域网 HTTP 媒体中继、UPnP SOAP 播放控制与前台服务保活。
 */
class TvCastManager private constructor(
    private val appContext: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val discovery = DlnaDiscovery()
    private val controlClient = DlnaControlClient()
    private val diskCache: VideoDiskCache by lazy { VideoDiskCache.getInstance(appContext) }
    private val relayServer: CastMediaRelayServer by lazy {
        CastMediaRelayServer(
            upstreamFetcher = MultiChannelCastUpstreamFetcher(diskCache),
            diskCache = diskCache
        )
    }

    private val _state = MutableStateFlow(TvCastState())
    val state: StateFlow<TvCastState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var castJob: Job? = null
    private var pollJob: Job? = null
    private var castGeneration = 0L
    private var suppressPollUntilMs = 0L
    private var hadPlayingState = false
    private var consecutiveStoppedPolls = 0

    fun scanDevices() {
        scanJob?.cancel()
        _state.update { current ->
            val keepConnected = current.connectedDevice?.let { listOf(it) }.orEmpty()
            current.copy(
                scanning = true,
                devices = keepConnected,
                errorMessage = null
            )
        }
        scanJob = scope.launch {
            val found = discovery.discover(
                context = appContext,
                onDeviceFound = { device ->
                    _state.update { current ->
                        val merged = (current.devices + device).distinctBy { it.stableId }
                        current.copy(devices = merged)
                    }
                }
            )
            _state.update { current ->
                val merged = buildList {
                    current.connectedDevice?.let { add(it) }
                    addAll(found)
                }.distinctBy { it.stableId }
                current.copy(
                    scanning = false,
                    devices = merged
                )
            }
        }
    }

    fun startCasting(
        device: DlnaDevice,
        source: CastMediaSource,
        startSeconds: Double = 0.0,
        knownDurationSeconds: Double = 0.0
    ) {
        val lanIp = DlnaDiscovery.findLocalLanIpv4Address()
        if (lanIp.isNullOrBlank()) {
            _state.update {
                it.copy(errorMessage = "未检测到 Wi-Fi 局域网连接，请确保手机与电视连接在同一 Wi-Fi。")
            }
            return
        }

        val prevDevice = _state.value.connectedDevice
        castGeneration++
        val myGen = castGeneration
        castJob?.cancel()
        pollJob?.cancel()
        hadPlayingState = false
        consecutiveStoppedPolls = 0
        suppressPollUntilMs = System.currentTimeMillis() + 3000L

        val initialPos = if (startSeconds.isFinite() && startSeconds > 0.0) startSeconds else 0.0
        val initialDur = if (knownDurationSeconds.isFinite() && knownDurationSeconds > 0.0) knownDurationSeconds else 0.0

        _state.update { current ->
            current.copy(
                connectedDevice = device,
                devices = (current.devices + device).distinctBy { it.stableId },
                activeFilmId = source.filmId,
                activeTitle = source.title,
                activeQualityLabel = source.qualityLabel,
                transportState = CastTransportState.CONNECTING,
                positionSeconds = initialPos,
                durationSeconds = initialDur,
                volume = null,
                errorMessage = null
            )
        }

        castJob = scope.launch {
            if (prevDevice != null && prevDevice.stableId != device.stableId) {
                runCatching { controlClient.stop(prevDevice) }
            }
            val endpoints = runCatching {
                relayServer.start(lanHost = lanIp, source = source)
            }.getOrElse { err ->
                if (castGeneration == myGen) {
                    handleCastFailure("本地投屏服务启动失败：${err.message ?: "未知错误"}")
                }
                return@launch
            }

            Log.i(
                "GetAV",
                "TvCast starting: device=${device.friendlyName} host=${device.host} mime=${endpoints.mimeType}"
            )

            // 先尝试停止电视当前闲置任务，部分电视在旧任务未清零时会拒绝 SetAVTransportURI
            runCatching { controlClient.stop(device) }
            if (castGeneration != myGen) return@launch

            val startResult = runCatching {
                controlClient.setAvTransportUri(
                    device = device,
                    mediaUrl = endpoints.mediaUrl,
                    title = source.title,
                    mimeType = endpoints.mimeType,
                    subtitleUrl = endpoints.subtitleUrl
                )
                controlClient.play(device)
            }
            if (castGeneration != myGen) return@launch

            if (startResult.isFailure) {
                val errMsg = startResult.exceptionOrNull()?.message ?: "电视拒绝连接"
                handleCastFailure("投屏失败：$errMsg")
                return@launch
            }

            CastKeepAliveService.start(appContext, device.friendlyName, source.title)
            _state.update {
                it.copy(
                    transportState = CastTransportState.BUFFERING,
                    errorMessage = null
                )
            }

            // 读取电视当前音量
            runCatching { controlClient.getVolume(device) }.getOrNull()?.let { vol ->
                if (castGeneration == myGen) {
                    _state.update { it.copy(volume = vol) }
                }
            }

            // 若手机已有播放进度，等电视进入播放或缓冲态后再同步跳转，避免起播初期忽略 Seek
            if (initialPos > 2.0) {
                waitUntilReadyAndSeek(device, initialPos, myGen)
            }

            if (castGeneration == myGen) {
                startStatusPolling(device, myGen)
            }
        }
    }

    fun togglePlayPause() {
        val current = _state.value
        val device = current.connectedDevice ?: return
        val shouldPause = current.transportState == CastTransportState.PLAYING ||
            current.transportState == CastTransportState.BUFFERING
        suppressPollUntilMs = System.currentTimeMillis() + 2000L
        _state.update {
            it.copy(
                transportState = if (shouldPause) CastTransportState.PAUSED else CastTransportState.PLAYING,
                errorMessage = null
            )
        }
        scope.launch {
            val result = runCatching {
                if (shouldPause) controlClient.pause(device) else controlClient.play(device)
            }
            if (result.isFailure) {
                _state.update {
                    it.copy(errorMessage = "控制失败：${result.exceptionOrNull()?.message ?: "请检查电视连接"}")
                }
            }
        }
    }

    fun seekTo(seconds: Double) {
        val current = _state.value
        val device = current.connectedDevice ?: return
        if (!seconds.isFinite()) return
        val maxSec = if (current.durationSeconds > 0.0) current.durationSeconds else Double.MAX_VALUE
        val target = min(maxSec, max(0.0, seconds))
        suppressPollUntilMs = System.currentTimeMillis() + 2500L
        _state.update { it.copy(positionSeconds = target, errorMessage = null) }
        scope.launch {
            val result = runCatching { controlClient.seek(device, target) }
            if (result.isFailure) {
                _state.update {
                    it.copy(errorMessage = "拖动进度失败：${result.exceptionOrNull()?.message ?: "电视暂不支持跳转"}")
                }
            }
        }
    }

    fun skipBy(deltaSeconds: Int) {
        val current = _state.value
        seekTo(current.positionSeconds + deltaSeconds)
    }

    fun adjustVolume(delta: Int) {
        val current = _state.value
        val device = current.connectedDevice ?: return
        if (device.renderingControlUrl == null) return
        val base = current.volume ?: 50
        val next = (base + delta).coerceIn(0, 100)
        _state.update { it.copy(volume = next, errorMessage = null) }
        scope.launch {
            runCatching { controlClient.setVolume(device, next) }
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    /**
     * 停止投屏并返回最后已知的电视播放进度（秒），供手机端本地播放器无缝续播。
     */
    fun stopCasting(): Double {
        val snapshot = _state.value
        val lastPosition = snapshot.positionSeconds
        val prevDevice = snapshot.connectedDevice

        castGeneration++
        castJob?.cancel()
        castJob = null
        pollJob?.cancel()
        pollJob = null
        hadPlayingState = false
        consecutiveStoppedPolls = 0

        relayServer.stop()
        CastKeepAliveService.stop(appContext)

        _state.update { current ->
            current.copy(
                connectedDevice = null,
                activeFilmId = null,
                activeTitle = null,
                activeQualityLabel = null,
                transportState = CastTransportState.STOPPED,
                positionSeconds = 0.0,
                durationSeconds = 0.0,
                volume = null,
                errorMessage = null
            )
        }

        if (prevDevice != null) {
            scope.launch(Dispatchers.IO) {
                runCatching { controlClient.stop(prevDevice) }
            }
        }
        return lastPosition
    }

    private suspend fun waitUntilReadyAndSeek(
        device: DlnaDevice,
        targetSeconds: Double,
        myGen: Long
    ) {
        for (attempt in 0 until 8) {
            if (castGeneration != myGen) return
            delay(550L)
            val rawState = runCatching { controlClient.getTransportState(device) }.getOrNull()
            if (rawState == "PLAYING" || (attempt >= 3 && rawState == "TRANSITIONING")) {
                suppressPollUntilMs = System.currentTimeMillis() + 2500L
                runCatching { controlClient.seek(device, targetSeconds) }
                return
            }
        }
    }

    private fun startStatusPolling(device: DlnaDevice, myGen: Long) {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive && castGeneration == myGen) {
                delay(POLL_INTERVAL_MS)
                if (castGeneration != myGen) break

                val rawTransport = runCatching { controlClient.getTransportState(device) }.getOrNull()
                val posInfo = runCatching { controlClient.getPositionInfo(device) }.getOrNull()
                if (castGeneration != myGen) break

                val now = System.currentTimeMillis()
                val mappedState = when (rawTransport) {
                    "PLAYING" -> {
                        hadPlayingState = true
                        consecutiveStoppedPolls = 0
                        CastTransportState.PLAYING
                    }
                    "PAUSED_PLAYBACK", "PAUSED_RECORDING" -> {
                        hadPlayingState = true
                        consecutiveStoppedPolls = 0
                        CastTransportState.PAUSED
                    }
                    "TRANSITIONING" -> {
                        consecutiveStoppedPolls = 0
                        CastTransportState.BUFFERING
                    }
                    "STOPPED", "NO_MEDIA_PRESENT" -> {
                        if (hadPlayingState) consecutiveStoppedPolls++
                        CastTransportState.STOPPED
                    }
                    else -> null
                }

                // 电视端主动按返回退出播放超过 3 次轮询后，自动释放手机端中继和前台保活
                if (hadPlayingState && consecutiveStoppedPolls >= 3) {
                    stopCasting()
                    break
                }

                _state.update { current ->
                    val nextState = if (now < suppressPollUntilMs) {
                        current.transportState
                    } else {
                        mappedState ?: current.transportState
                    }
                    val nextPos = if (now < suppressPollUntilMs) {
                        current.positionSeconds
                    } else {
                        posInfo?.relTimeSeconds?.takeIf { it >= 0.0 } ?: current.positionSeconds
                    }
                    val nextDur = posInfo?.trackDurationSeconds?.takeIf { it > 0.0 } ?: current.durationSeconds
                    current.copy(
                        transportState = nextState,
                        positionSeconds = nextPos,
                        durationSeconds = nextDur
                    )
                }
            }
        }
    }

    private fun handleCastFailure(message: String) {
        relayServer.stop()
        CastKeepAliveService.stop(appContext)
        _state.update { current ->
            current.copy(
                connectedDevice = null,
                activeFilmId = null,
                activeTitle = null,
                activeQualityLabel = null,
                transportState = CastTransportState.ERROR,
                errorMessage = message
            )
        }
    }

    companion object {
        private const val POLL_INTERVAL_MS = 1500L

        @Volatile
        private var instance: TvCastManager? = null

        fun getInstance(context: Context): TvCastManager =
            instance ?: synchronized(this) {
                instance ?: TvCastManager(context.applicationContext).also { instance = it }
            }
    }
}
