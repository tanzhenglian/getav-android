package io.github.tanzhenglian.getav.android.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.KeyEvent
import android.view.ViewGroup
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import io.github.tanzhenglian.getav.android.ui.components.LocalTvModalOverlayController
import io.github.tanzhenglian.getav.android.ui.components.TvModalFocusRestoreEffect
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.github.tanzhenglian.getav.android.cast.TvCastState
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.model.PlayerPreferences
import io.github.tanzhenglian.getav.android.ui.components.CoverImage
import io.github.tanzhenglian.getav.android.ui.components.TvDialogTextButton
import io.github.tanzhenglian.getav.android.ui.components.TvPlayerRemoteAction
import io.github.tanzhenglian.getav.android.ui.components.TvSafeAlertDialog
import io.github.tanzhenglian.getav.android.ui.components.TvRemoteKeyDecisions
import io.github.tanzhenglian.getav.android.ui.components.WebViewContainer
import io.github.tanzhenglian.getav.android.ui.components.rememberIsTvDevice
import io.github.tanzhenglian.getav.android.ui.components.TvRetryButton
import io.github.tanzhenglian.getav.android.ui.components.tvActionFocus
import io.github.tanzhenglian.getav.android.ui.components.tvFocusHighlight
import io.github.tanzhenglian.getav.android.ui.theme.InkCard
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.web.MediaPlaybackSession
import io.github.tanzhenglian.getav.android.web.PlaybackMode
import io.github.tanzhenglian.getav.android.web.PlaybackTimeline
import io.github.tanzhenglian.getav.android.web.VideoQualityRules
import io.github.tanzhenglian.getav.android.web.VideoQualitySelection
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

@OptIn(UnstableApi::class)
@Composable
fun ExoVideoSurface(
    player: Player,
    modifier: Modifier = Modifier,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
    subtitleBottomPaddingFraction: Float = 0.08f
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                keepScreenOn = true
                this.resizeMode = resizeMode
                this.player = player
                subtitleView?.setBottomPaddingFraction(subtitleBottomPaddingFraction)
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
        },
        update = { view ->
            view.resizeMode = resizeMode
            view.subtitleView?.setBottomPaddingFraction(subtitleBottomPaddingFraction)
            if (view.player !== player) {
                view.player = player
            }
        },
        onRelease = { view ->
            view.player = null
        }
    )
}

@OptIn(UnstableApi::class)
@Composable
fun InlinePlayerStage(
    film: Film,
    session: MediaPlaybackSession,
    isFullscreen: Boolean,
    rate: Double,
    onRateChange: (Double) -> Unit,
    onBack: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onShowJump: () -> Unit,
    jumpDialogOpen: Boolean = false,
    onConfirmSite: () -> Unit,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    castState: TvCastState = TvCastState(),
    onOpenCastPicker: (() -> Unit)? = null,
    onCastTogglePlayPause: () -> Unit = {},
    onCastSeek: (Double) -> Unit = {},
    onCastSkip: (Int) -> Unit = {},
    onCastAdjustVolume: (Int) -> Unit = {},
    onStopCast: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val mode by session.mode.collectAsState()
    val status by session.status.collectAsState()
    val timeline by session.timeline.collectAsState()
    val playing by session.playing.collectAsState()
    val buffering by session.buffering.collectAsState()
    val ended by session.ended.collectAsState()
    val needsSiteConfirmation by session.needsSiteConfirmation.collectAsState()
    val qualityOptions by session.videoQualityOptions.collectAsState()
    val selectedQuality by session.selectedQuality.collectAsState()
    val activeVideoHeight by session.activeVideoHeight.collectAsState()
    val offlineBadgeLabel by session.offlineBadgeLabel.collectAsState()
    val hasWebView by session.hasWebViewFlow.collectAsState()

    val coroutineScope = rememberCoroutineScope()
    val isTv = rememberIsTvDevice()
    val isTvMinimalFullscreen = isTv && isFullscreen
    val playerFocusRequester = remember { FocusRequester() }
    val tvOverlayPlayFocusRequester = remember { FocusRequester() }
    var playerSelfFocused by remember { mutableStateOf(false) }
    var playerChildFocused by remember { mutableStateOf(false) }
    var lastRemoteSkipMs by remember { mutableLongStateOf(0L) }
    var controlsVisible by remember { mutableStateOf(!isTvMinimalFullscreen) }
    var hideJob by remember { mutableStateOf<Job?>(null) }
    var scrubValue by remember { mutableStateOf<Double?>(null) }
    var skipFeedbackDelta by remember { mutableStateOf<Int?>(null) }
    var skipFeedbackJob by remember { mutableStateOf<Job?>(null) }
    var boostingSpeed by remember { mutableStateOf(false) }
    var optionsMenuOpen by remember { mutableStateOf(false) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var qualityMenuOpen by remember { mutableStateOf(false) }
    var wasJumpDialogOpen by remember { mutableStateOf(false) }

    val qualityBadgeLabel = remember(activeVideoHeight, selectedQuality) {
        VideoQualityRules.shortBadgeLabel(activeVideoHeight, selectedQuality)
    }

    val isCastingThisFilm = castState.isCasting && castState.activeFilmId == film.libraryKey
    val canSeek = mode == PlaybackMode.Native && timeline.canSeek
    // 播放中途自动缓冲时不强制弹出控栏误显“暂停态”，仅在用户暂停、播完、首帧加载或手动点击时常显控栏
    val showOverlay = !isCastingThisFilm && (
        controlsVisible || (!playing && !buffering) || mode != PlaybackMode.Native ||
            scrubValue != null || optionsMenuOpen || speedMenuOpen || qualityMenuOpen
        )

    fun cancelAutoHide() {
        hideJob?.cancel()
        hideJob = null
    }

    fun scheduleAutoHide() {
        cancelAutoHide()
        if ((!playing && !buffering) || mode != PlaybackMode.Native || scrubValue != null ||
            (isTvMinimalFullscreen && (jumpDialogOpen || qualityMenuOpen || speedMenuOpen))
        ) return
        hideJob = coroutineScope.launch {
            delay(3500L)
            if ((playing || buffering) && scrubValue == null) {
                controlsVisible = false
            }
        }
    }

    fun triggerSkip(delta: Int, showFeedback: Boolean) {
        if (!canSeek) return
        session.skip(delta)
        if (showFeedback) {
            skipFeedbackDelta = delta
            skipFeedbackJob?.cancel()
            skipFeedbackJob = coroutineScope.launch {
                delay(if (isTv) 1150L else 750L)
                skipFeedbackDelta = null
            }
        }
        if (controlsVisible) scheduleAutoHide()
    }

    LaunchedEffect(playing, buffering, mode) {
        if ((playing || buffering) && mode == PlaybackMode.Native) {
            scheduleAutoHide()
        } else {
            cancelAutoHide()
            controlsVisible = true
        }
    }

    LaunchedEffect(isTvMinimalFullscreen, jumpDialogOpen, mode) {
        if (!isTvMinimalFullscreen || mode != PlaybackMode.Native) {
            wasJumpDialogOpen = jumpDialogOpen
            return@LaunchedEffect
        }
        if (jumpDialogOpen) {
            wasJumpDialogOpen = true
            cancelAutoHide()
        } else if (wasJumpDialogOpen) {
            wasJumpDialogOpen = false
            if (controlsVisible && !optionsMenuOpen && !speedMenuOpen && !qualityMenuOpen) {
                scheduleAutoHide()
            }
        }
    }

    LaunchedEffect(isTv, isFullscreen, showOverlay, mode) {
        if (!isTv || mode != PlaybackMode.Native) return@LaunchedEffect
        if (isTvMinimalFullscreen && showOverlay) {
            delay(60L)
            runCatching { tvOverlayPlayFocusRequester.requestFocus() }
        } else if (
            TvRemoteKeyDecisions.shouldRequestPlayerContainerFocus(
                isTv = isTv,
                isFullscreen = isFullscreen,
                overlayVisible = showOverlay,
                isNativeMode = mode == PlaybackMode.Native
            )
        ) {
            runCatching { playerFocusRequester.requestFocus() }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cancelAutoHide()
            skipFeedbackJob?.cancel()
            if (boostingSpeed) session.setRate(rate)
        }
    }

    val playerContainerFocusable = TvRemoteKeyDecisions.shouldAllowPlayerContainerFocus(
        isTv = isTv,
        isFullscreen = isFullscreen,
        overlayVisible = showOverlay,
        isNativeMode = mode == PlaybackMode.Native,
        hasChildFocus = playerChildFocused
    )

    Box(
        modifier = modifier
            .background(Color.Black)
            .focusRequester(playerFocusRequester)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown || isCastingThisFilm) {
                    return@onPreviewKeyEvent false
                }
                if (optionsMenuOpen || speedMenuOpen || qualityMenuOpen) {
                    return@onPreviewKeyEvent false
                }
                val nativeKeyCode = keyEvent.nativeKeyEvent.keyCode
                // 电视端小窗态仅当播放器容器自身聚焦且已进入原生播放态时，确认键直接一键进全屏（不抢子按钮事件）
                if (TvRemoteKeyDecisions.shouldEnterFullscreenOnOk(
                        isTv = isTv,
                        isFullscreen = isFullscreen,
                        playerContainerSelfFocused = playerSelfFocused,
                        isNativeMode = mode == PlaybackMode.Native,
                        keyCode = nativeKeyCode
                    )
                ) {
                    onToggleFullscreen()
                    return@onPreviewKeyEvent true
                }
                val action = TvRemoteKeyDecisions.resolvePlayerAction(
                    keyCode = nativeKeyCode,
                    overlayVisible = showOverlay,
                    isNativeMode = mode == PlaybackMode.Native
                )
                if (showOverlay && action == TvPlayerRemoteAction.NONE) {
                    scheduleAutoHide()
                    return@onPreviewKeyEvent false
                }
                when (action) {
                    TvPlayerRemoteAction.TOGGLE_PLAY_PAUSE -> {
                        session.togglePlayback()
                        if (session.playing.value || session.buffering.value) {
                            scheduleAutoHide()
                        } else {
                            controlsVisible = true
                        }
                        true
                    }
                    TvPlayerRemoteAction.PLAY -> {
                        session.resume()
                        scheduleAutoHide()
                        true
                    }
                    TvPlayerRemoteAction.PAUSE -> {
                        session.pause()
                        controlsVisible = true
                        true
                    }
                    TvPlayerRemoteAction.SKIP_BACKWARD -> {
                        val repeat = keyEvent.nativeKeyEvent.repeatCount
                        val now = System.currentTimeMillis()
                        if (TvRemoteKeyDecisions.shouldConsumeRepeatSkip(repeat, now, lastRemoteSkipMs)) {
                            lastRemoteSkipMs = now
                            val step = TvRemoteKeyDecisions.computeSkipStepSeconds(repeat)
                            triggerSkip(-step, showFeedback = true)
                        }
                        true
                    }
                    TvPlayerRemoteAction.SKIP_FORWARD -> {
                        val repeat = keyEvent.nativeKeyEvent.repeatCount
                        val now = System.currentTimeMillis()
                        if (TvRemoteKeyDecisions.shouldConsumeRepeatSkip(repeat, now, lastRemoteSkipMs)) {
                            lastRemoteSkipMs = now
                            val step = TvRemoteKeyDecisions.computeSkipStepSeconds(repeat)
                            triggerSkip(step, showFeedback = true)
                        }
                        true
                    }
                    TvPlayerRemoteAction.SHOW_CONTROLS -> {
                        controlsVisible = true
                        scheduleAutoHide()
                        true
                    }
                    TvPlayerRemoteAction.NONE -> false
                }
            }
            .tvFocusHighlight(
                shape = RoundedCornerShape(4.dp),
                borderWidth = if (isFullscreen) 0.dp else 2.5.dp,
                focusedContainerAlpha = 0f
            )
            .onFocusChanged { state ->
                if (playerSelfFocused != state.isFocused) {
                    playerSelfFocused = state.isFocused
                }
                val nextChildFocused = state.hasFocus && !state.isFocused
                if (playerChildFocused != nextChildFocused) {
                    playerChildFocused = nextChildFocused
                }
            }
            .focusProperties { canFocus = playerContainerFocusable }
            .focusable()
    ) {
        if (mode == PlaybackMode.Loading && hasWebView) {
            WebViewContainer(
                webView = session.webView,
                modifier = Modifier
                    .size(1.dp)
                    .alpha(0.01f),
                hideFromAccessibility = true
            )
        }

        val subtitleBottomPadding = when {
            showOverlay && isFullscreen -> 0.22f
            showOverlay -> 0.34f
            isFullscreen -> 0.10f
            else -> 0.08f
        }
        ExoVideoSurface(
            player = session.player,
            subtitleBottomPaddingFraction = subtitleBottomPadding,
            modifier = Modifier.fillMaxSize()
        )

        if (mode != PlaybackMode.Native) {
            CoverImage(
                url = film.cover,
                modifier = Modifier.fillMaxSize(),
                showFallbackIcon = false
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.56f))
            )
        }

        // 手势层：单击显隐控栏、双击左右 ±10 秒、长按 2.0× 倍速
        if (mode == PlaybackMode.Native && !isCastingThisFilm) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(canSeek, rate, playing) {
                        detectTapGestures(
                            onTap = {
                                controlsVisible = !controlsVisible
                                if (controlsVisible) scheduleAutoHide() else cancelAutoHide()
                            },
                            onDoubleTap = { offset ->
                                val delta = if (offset.x < size.width / 2f) -10 else 10
                                triggerSkip(delta, showFeedback = !showOverlay)
                            },
                            onPress = {
                                val boostJob = coroutineScope.launch {
                                    delay(350L)
                                    if (playing) {
                                        boostingSpeed = true
                                        session.setRate(2.0)
                                    }
                                }
                                tryAwaitRelease()
                                boostJob.cancel()
                                if (boostingSpeed) {
                                    boostingSpeed = false
                                    session.setRate(rate)
                                }
                            }
                        )
                    }
            )
        }

        // 快进/后退反馈胶囊（电视全屏态居中上方显示步长 + 实时目标时间，方便 2-4 小时大片精准松手）
        AnimatedVisibility(
            visible = skipFeedbackDelta != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = if (isTvMinimalFullscreen) {
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 28.dp)
            } else {
                Modifier
                    .align(if ((skipFeedbackDelta ?: 0) < 0) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(horizontal = 24.dp)
            }
        ) {
            val delta = skipFeedbackDelta ?: 0
            val label = TvRemoteKeyDecisions.formatSkipFeedbackLabel(delta)
            val totalSec = if (timeline.duration > 0.0) timeline.duration else timeline.end
            val text = if (isTvMinimalFullscreen && totalSec > 0.0) {
                "$label · ${PlayerPreferences.clock(timeline.elapsed)} / ${PlayerPreferences.clock(totalSec)}"
            } else {
                label
            }
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = if (isTvMinimalFullscreen) 16.dp else 12.dp, vertical = if (isTvMinimalFullscreen) 9.dp else 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (delta < 0) Icons.Default.Replay10 else Icons.Default.Forward10,
                    contentDescription = null,
                    tint = Rose,
                    modifier = Modifier.size(if (isTvMinimalFullscreen) 18.dp else 16.dp)
                )
                Text(
                    text = text,
                    color = Color.White,
                    fontSize = if (isTvMinimalFullscreen) 15.sp else 12.sp,
                    fontFamily = if (isTvMinimalFullscreen) FontFamily.Monospace else FontFamily.Default,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // 长按 2.0× 倍速提示
        AnimatedVisibility(
            visible = boostingSpeed,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.FastForward,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "2.0×",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // 加载态 / 错误态提示
        when (val m = mode) {
            PlaybackMode.Loading -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = status,
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 12.sp
                    )
                }
            }
            is PlaybackMode.Error -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = m.message,
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (needsSiteConfirmation) {
                            Button(
                                onClick = onConfirmSite,
                                colors = ButtonDefaults.buttonColors(containerColor = Rose, contentColor = Color(0xFF2A0014)),
                                modifier = Modifier.tvFocusHighlight(shape = CircleShape, borderWidth = 2.5.dp, borderColor = Color.White)
                            ) {
                                Text("前往站点确认")
                            }
                        }
                        if (isTv) {
                            TvRetryButton(onClick = { session.reloadFilm() })
                        } else {
                            OutlinedButton(
                                onClick = { session.reloadFilm() },
                                modifier = Modifier.tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
                            ) {
                                Text("重新载入", color = Color.White)
                            }
                        }
                    }
                }
            }
            PlaybackMode.Native -> {
                if (buffering && !showOverlay) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black.copy(alpha = 0.62f))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(26.dp)
                        )
                        Text(
                            text = "正在缓冲",
                            color = Color.White.copy(alpha = 0.92f),
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // 控栏浮层
        AnimatedVisibility(
            visible = showOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            if (isTvMinimalFullscreen && mode != PlaybackMode.Native) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Text(
                        text = film.title,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(horizontal = 28.dp, vertical = 18.dp)
                    )
                }
            } else if (isTvMinimalFullscreen && mode == PlaybackMode.Native) {
                // 电视极简全屏控栏：顶部仅片名，底部仅进度条 + 4 个单行焦点按钮（播放、清晰度、倍速、重载）
                val shown = scrubValue ?: timeline.elapsed
                val span = max(0.01, timeline.end - timeline.start)
                val ratio = min(1.0, max(0.0, (shown - timeline.start) / span)).toFloat()
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(72.dp)
                            .align(Alignment.TopCenter)
                            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)))
                    )
                    Text(
                        text = film.title,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(horizontal = 28.dp, vertical = 18.dp)
                    )

                    if (!playing && !buffering) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.56f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (ended) Icons.Default.Replay else Icons.Default.PlayArrow,
                                contentDescription = if (ended) "重新播放" else "已暂停",
                                tint = Color.White,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(132.dp)
                            .align(Alignment.BottomCenter)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f))))
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 28.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color.White.copy(alpha = 0.25f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(ratio)
                                    .fillMaxHeight()
                                    .background(Rose)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "${PlayerPreferences.clock(shown)} / ${PlayerPreferences.clock(if (timeline.duration > 0) timeline.duration else timeline.end)}",
                                color = Color.White.copy(alpha = 0.94f),
                                fontSize = 14.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .tvFocusHighlight(shape = RoundedCornerShape(8.dp), borderWidth = 2.dp)
                                    .clickable(enabled = canSeek) {
                                        cancelAutoHide()
                                        onShowJump()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                            Text(
                                text = "· 左右键长按加速快进 · 点时间可跳转",
                                color = Color.White.copy(alpha = 0.58f),
                                fontSize = 12.sp
                            )
                            Spacer(modifier = Modifier.weight(1f))

                            Text(
                                text = if (playing) "暂停" else "播放",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .focusRequester(tvOverlayPlayFocusRequester)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .tvFocusHighlight(shape = RoundedCornerShape(8.dp), borderWidth = 2.dp)
                                    .clickable {
                                        session.togglePlayback()
                                        if (session.playing.value || session.buffering.value) {
                                            controlsVisible = false
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 7.dp)
                            )

                            if (onToggleFavorite != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .tvFocusHighlight(shape = RoundedCornerShape(8.dp), borderWidth = 2.dp)
                                        .clickable {
                                            onToggleFavorite()
                                            scheduleAutoHide()
                                        }
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                        contentDescription = null,
                                        tint = if (isFavorite) Rose else Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "收藏",
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }

                            Box {
                                val trigger = remember { FocusRequester() }
                                Text(
                                    text = qualityBadgeLabel,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .focusRequester(trigger)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .tvFocusHighlight(shape = RoundedCornerShape(8.dp), borderWidth = 2.dp)
                                        .clickable {
                                            controlsVisible = true
                                            cancelAutoHide()
                                            qualityMenuOpen = true
                                        }
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                )
                                TvPlayerMenu(
                                    trigger = trigger,
                                    expanded = qualityMenuOpen,
                                    onDismissRequest = {
                                        qualityMenuOpen = false
                                        scheduleAutoHide()
                                    },
                                    modifier = Modifier
                                        .widthIn(min = 96.dp, max = 132.dp)
                                        .heightIn(max = 220.dp)
                                ) {
                                    CompactMenuOptionRow(
                                        label = "自动",
                                        selected = selectedQuality == VideoQualitySelection.Auto,
                                        onClick = {
                                            qualityMenuOpen = false
                                            session.selectVideoQuality(VideoQualitySelection.Auto)
                                            scheduleAutoHide()
                                        }
                                    )
                                    if (qualityOptions.size > 1) {
                                        qualityOptions.forEach { option ->
                                            CompactMenuOptionRow(
                                                label = option.label,
                                                selected = selectedQuality == option.selection,
                                                onClick = {
                                                    qualityMenuOpen = false
                                                    session.selectVideoQuality(option.selection)
                                                    scheduleAutoHide()
                                                }
                                            )
                                        }
                                    } else {
                                        val singleLabel = activeVideoHeight?.let {
                                            VideoQualityRules.resolutionLabel(it, 0)
                                        } ?: "默认"
                                        CompactMenuOptionRow(
                                            label = singleLabel,
                                            selected = false,
                                            enabled = false,
                                            onClick = {}
                                        )
                                    }
                                }
                            }

                            Box {
                                val trigger = remember { FocusRequester() }
                                Text(
                                    text = PlayerPreferences.rateLabel(rate),
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .focusRequester(trigger)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .tvFocusHighlight(shape = RoundedCornerShape(8.dp), borderWidth = 2.dp)
                                        .clickable {
                                            controlsVisible = true
                                            cancelAutoHide()
                                            speedMenuOpen = true
                                        }
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                )
                                TvPlayerMenu(
                                    trigger = trigger,
                                    expanded = speedMenuOpen,
                                    onDismissRequest = {
                                        speedMenuOpen = false
                                        scheduleAutoHide()
                                    },
                                    modifier = Modifier.width(112.dp)
                                ) {
                                    PlayerPreferences.rates.forEach { option ->
                                        DropdownMenuItem(
                                            modifier = Modifier.tvActionFocus(),
                                            text = { Text(PlayerPreferences.rateLabel(option)) },
                                            trailingIcon = if (option == rate) {
                                                { Icon(Icons.Default.Check, contentDescription = null, tint = Rose) }
                                            } else null,
                                            onClick = {
                                                speedMenuOpen = false
                                                onRateChange(option)
                                                scheduleAutoHide()
                                            }
                                        )
                                    }
                                }
                            }

                            Text(
                                text = "重载",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .tvFocusHighlight(shape = RoundedCornerShape(8.dp), borderWidth = 2.dp)
                                    .clickable {
                                        controlsVisible = false
                                        session.reloadFilm()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            } else {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.68f), Color.Transparent)))
                )
                if (mode == PlaybackMode.Native) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(96.dp)
                            .align(Alignment.BottomCenter)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.80f))))
                    )
                }

                // 顶部栏：返回 + 选项菜单（全屏态避让刘海/挖孔屏安全区，防止返回键被遮挡）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .then(if (isFullscreen) Modifier.displayCutoutPadding() else Modifier)
                        .padding(horizontal = if (isFullscreen) 18.dp else 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = if (isFullscreen) onToggleFullscreen else onBack,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
                            .background(Color.Black.copy(alpha = 0.36f))
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = Color.White
                        )
                    }
                    if (isFullscreen) {
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = film.title,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    if (onOpenCastPicker != null && mode == PlaybackMode.Native) {
                        IconButton(
                            onClick = {
                                cancelAutoHide()
                                onOpenCastPicker()
                            },
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.36f))
                        ) {
                            Icon(
                                imageVector = if (castState.isCasting) Icons.Default.CastConnected else Icons.Default.Cast,
                                contentDescription = "投屏到电视",
                                tint = if (castState.isCasting) Rose else Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                    }

                    Box {
                        IconButton(
                            onClick = { optionsMenuOpen = true },
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
                                .background(Color.Black.copy(alpha = 0.36f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "播放选项",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = optionsMenuOpen,
                            onDismissRequest = { optionsMenuOpen = false }
                        ) {
                            DropdownMenuItem(
                                modifier = Modifier.tvActionFocus(),
                                text = { Text("播放速度（${PlayerPreferences.rateLabel(rate)}）") },
                                leadingIcon = { Icon(Icons.Default.Speed, contentDescription = null) },
                                onClick = {
                                    optionsMenuOpen = false
                                    speedMenuOpen = true
                                }
                            )
                            DropdownMenuItem(
                                modifier = Modifier.tvActionFocus(),
                                text = { Text("重新载入影片") },
                                leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                onClick = {
                                    optionsMenuOpen = false
                                    session.reloadFilm()
                                }
                            )
                        }
                        DropdownMenu(
                            expanded = speedMenuOpen,
                            onDismissRequest = { speedMenuOpen = false }
                        ) {
                            PlayerPreferences.rates.forEach { option ->
                                DropdownMenuItem(
                                    modifier = Modifier.tvActionFocus(),
                                    text = { Text(PlayerPreferences.rateLabel(option)) },
                                    trailingIcon = if (option == rate) {
                                        { Icon(Icons.Default.Check, contentDescription = null, tint = Rose) }
                                    } else null,
                                    onClick = {
                                        speedMenuOpen = false
                                        onRateChange(option)
                                    }
                                )
                            }
                        }
                    }
                }

                // 中央控制按钮：-10s / 播放暂停 / +10s
                if (mode == PlaybackMode.Native) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(40.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { triggerSkip(-10, showFeedback = false) },
                            enabled = canSeek,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
                                .background(Color.Black.copy(alpha = 0.36f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Replay10,
                                contentDescription = "后退 10 秒",
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            IconButton(
                                enabled = !buffering,
                                onClick = {
                                    session.togglePlayback()
                                    if (session.playing.value || session.buffering.value) scheduleAutoHide()
                                },
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(CircleShape)
                                    .tvFocusHighlight(shape = CircleShape, borderWidth = 2.5.dp)
                                    .background(Color.Black.copy(alpha = 0.48f))
                            ) {
                                when {
                                    buffering -> {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            strokeWidth = 2.6.dp,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                    ended -> {
                                        Icon(
                                            imageVector = Icons.Default.Replay,
                                            contentDescription = "重新播放",
                                            tint = Color.White,
                                            modifier = Modifier.size(32.dp)
                                        )
                                    }
                                    playing -> {
                                        Icon(
                                            imageVector = Icons.Default.Pause,
                                            contentDescription = "暂停",
                                            tint = Color.White,
                                            modifier = Modifier.size(34.dp)
                                        )
                                    }
                                    else -> {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = "播放",
                                            tint = Color.White,
                                            modifier = Modifier.size(34.dp)
                                        )
                                    }
                                }
                            }
                            if (buffering) {
                                Text(
                                    text = "正在缓冲",
                                    color = Color.White.copy(alpha = 0.92f),
                                    fontSize = 11.sp
                                )
                            }
                        }

                        IconButton(
                            onClick = { triggerSkip(10, showFeedback = false) },
                            enabled = canSeek,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
                                .background(Color.Black.copy(alpha = 0.36f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Forward10,
                                contentDescription = "快进 10 秒",
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    // 底部进度条与时间 / 清晰度 / 倍速 / 全屏按钮
                    val shown = scrubValue ?: timeline.elapsed
                    val upper = max(timeline.end, timeline.start + 0.01)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .then(if (isFullscreen) Modifier.displayCutoutPadding() else Modifier)
                            .padding(
                                horizontal = if (isFullscreen) 18.dp else 12.dp,
                                vertical = if (isFullscreen) 10.dp else 6.dp
                            )
                    ) {
                        Slider(
                            value = min(max(timeline.start, shown), upper).toFloat(),
                            onValueChange = {
                                cancelAutoHide()
                                scrubValue = it.toDouble()
                            },
                            onValueChangeFinished = {
                                scrubValue?.let { target ->
                                    session.seek(target)
                                    scrubValue = null
                                }
                                scheduleAutoHide()
                            },
                            valueRange = timeline.start.toFloat()..upper.toFloat(),
                            enabled = canSeek,
                            colors = SliderDefaults.colors(
                                thumbColor = Rose,
                                activeTrackColor = Rose,
                                inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .tvFocusHighlight(shape = RoundedCornerShape(6.dp), borderWidth = 2.dp)
                                    .clickable(enabled = canSeek, onClick = onShowJump)
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = PlayerPreferences.clock(shown),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                                Text(
                                    text = " / ",
                                    color = Color.White.copy(alpha = 0.5f),
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = PlayerPreferences.clock(if (timeline.duration > 0) timeline.duration else timeline.end),
                                    color = Color.White.copy(alpha = 0.78f),
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            Box {
                                val badgeText = offlineBadgeLabel ?: qualityBadgeLabel
                                val isOffline = offlineBadgeLabel != null
                                Text(
                                    text = badgeText,
                                    color = if (isOffline) Color(0xFF4ADE80) else Color.White.copy(alpha = 0.90f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .tvFocusHighlight(shape = RoundedCornerShape(6.dp), borderWidth = 2.dp)
                                        .clickable(enabled = !isOffline) {
                                            cancelAutoHide()
                                            qualityMenuOpen = true
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                                DropdownMenu(
                                    expanded = qualityMenuOpen,
                                    onDismissRequest = {
                                        qualityMenuOpen = false
                                        scheduleAutoHide()
                                    },
                                    containerColor = InkCard,
                                    modifier = Modifier
                                        .widthIn(min = 84.dp, max = 112.dp)
                                        .heightIn(max = 180.dp)
                                ) {
                                    CompactMenuOptionRow(
                                        label = "自动",
                                        selected = selectedQuality == VideoQualitySelection.Auto,
                                        onClick = {
                                            qualityMenuOpen = false
                                            session.selectVideoQuality(VideoQualitySelection.Auto)
                                            scheduleAutoHide()
                                        }
                                    )
                                    if (selectedQuality == VideoQualitySelection.Highest) {
                                        CompactMenuOptionRow(
                                            label = "最高清",
                                            selected = true,
                                            onClick = {
                                                qualityMenuOpen = false
                                                scheduleAutoHide()
                                            }
                                        )
                                    }
                                    if (qualityOptions.size > 1) {
                                        qualityOptions.forEach { option ->
                                            CompactMenuOptionRow(
                                                label = option.label,
                                                selected = selectedQuality == option.selection,
                                                onClick = {
                                                    qualityMenuOpen = false
                                                    session.selectVideoQuality(option.selection)
                                                    scheduleAutoHide()
                                                }
                                            )
                                        }
                                    } else {
                                        val singleLabel = activeVideoHeight?.let {
                                            VideoQualityRules.resolutionLabel(it, 0)
                                        } ?: "默认"
                                        CompactMenuOptionRow(
                                            label = singleLabel,
                                            selected = false,
                                            enabled = false,
                                            onClick = {}
                                        )
                                    }
                                }
                            }
                            Text(
                                text = PlayerPreferences.rateLabel(rate),
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .tvFocusHighlight(shape = RoundedCornerShape(6.dp), borderWidth = 2.dp)
                                    .clickable { speedMenuOpen = true }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                            IconButton(
                                onClick = onToggleFullscreen,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
                            ) {
                                Icon(
                                    imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                    contentDescription = if (isFullscreen) "退出全屏" else "横屏全屏播放",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
            }
        }

        // 收起控栏时的极细底部进度条（电视全屏看片时保持 100% 干净画面，仅快进反馈时显现进度）
        if (!showOverlay && !isCastingThisFilm && mode == PlaybackMode.Native &&
            (!isTvMinimalFullscreen || skipFeedbackDelta != null)
        ) {
            val span = max(0.01, timeline.end - timeline.start)
            val ratio = min(1.0, max(0.0, (timeline.elapsed - timeline.start) / span)).toFloat()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .align(Alignment.BottomCenter)
                    .background(Color.White.copy(alpha = 0.22f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(ratio)
                        .fillMaxHeight()
                        .background(Rose)
                )
            }
        }

        // 正在投屏本片时显示播放器内嵌电视遥控面板
        if (isCastingThisFilm) {
            TvCastStageOverlay(
                film = film,
                castState = castState,
                isFullscreen = isFullscreen,
                onBack = onBack,
                onToggleFullscreen = onToggleFullscreen,
                onOpenDevicePicker = { onOpenCastPicker?.invoke() },
                onTogglePlayPause = onCastTogglePlayPause,
                onSeek = onCastSeek,
                onSkip = onCastSkip,
                onAdjustVolume = onCastAdjustVolume,
                onStopCast = onStopCast,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun FullscreenOrientationEffect(isFullscreen: Boolean) {
    val context = LocalContext.current
    val isTv = rememberIsTvDevice()
    DisposableEffect(isFullscreen, isTv) {
        val activity = context as? Activity
        if (activity != null) {
            val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            if (isFullscreen) {
                if (!isTv) {
                    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                if (!isTv) {
                    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (isFullscreen && activity != null) {
                if (!isTv) {
                    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
                WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}

@Composable
fun JumpToTimeDialog(
    timeline: PlaybackTimeline,
    onDismiss: () -> Unit,
    onSeek: (Double) -> Unit
) {
    val first = if (timeline.canSeek) ceil(timeline.start).toInt() else 0
    val last = if (timeline.canSeek) floor(timeline.end).toInt() else 0
    val canPick = timeline.canSeek && first <= last

    var selection by remember {
        mutableIntStateOf(floor(timeline.elapsed).toInt().coerceIn(first, max(first, last)))
    }
    var typingMode by remember { mutableStateOf(false) }
    var textInput by remember { mutableStateOf("") }

    fun parseTypedSeconds(raw: String): Double? {
        val parts = raw.trim().replace("：", ":").split(":")
        if (parts.isEmpty() || parts.size > 3) return null
        var acc = 0.0
        for ((index, part) in parts.withIndex()) {
            if (part.isEmpty() || part.length > 8 || !part.all { it.isDigit() }) return null
            val n = part.toIntOrNull() ?: return null
            if (index > 0 && n >= 60) return null
            acc = acc * 60.0 + n.toDouble()
        }
        return if (timeline.canSeek && acc >= timeline.start && acc <= timeline.end) acc else null
    }

    if (typingMode) {
        val typedTarget = parseTypedSeconds(textInput)
        TvSafeAlertDialog(
            onDismissRequest = { typingMode = false },
            title = { Text("输入时间") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "输入秒数、分:秒或时:分:秒（${PlayerPreferences.clock(first.toDouble())} – ${PlayerPreferences.clock(last.toDouble())}）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = textInput,
                        onValueChange = { textInput = it },
                        singleLine = true,
                        placeholder = { Text("时:分:秒") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                    )
                }
            },
            confirmButton = {
                TvDialogTextButton(
                    text = "跳转",
                    enabled = typedTarget != null,
                    onClick = {
                        typedTarget?.let {
                            onSeek(it)
                            onDismiss()
                        }
                    }
                )
            },
            dismissButton = {
                TvDialogTextButton(text = "返回", onClick = { typingMode = false })
            }
        )
        return
    }

    val hour = selection / 3600
    val minute = (selection / 60) % 60
    val second = selection % 60

    TvSafeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("跳至时间") },
        text = {
            if (!canPick) {
                Text("当前没有可跳转的时间", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = PlayerPreferences.clock(selection.toDouble()),
                        style = MaterialTheme.typography.headlineSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = Rose
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        TimeStepperColumn(
                            label = "时",
                            value = hour,
                            onDecrement = { selection = (selection - 3600).coerceIn(first, last) },
                            onIncrement = { selection = (selection + 3600).coerceIn(first, last) }
                        )
                        TimeStepperColumn(
                            label = "分",
                            value = minute,
                            onDecrement = { selection = (selection - 60).coerceIn(first, last) },
                            onIncrement = { selection = (selection + 60).coerceIn(first, last) }
                        )
                        TimeStepperColumn(
                            label = "秒",
                            value = second,
                            onDecrement = { selection = (selection - 1).coerceIn(first, last) },
                            onIncrement = { selection = (selection + 1).coerceIn(first, last) }
                        )
                    }
                    Slider(
                        value = selection.toFloat(),
                        onValueChange = { selection = it.toInt().coerceIn(first, last) },
                        valueRange = first.toFloat()..max(first + 1, last).toFloat(),
                        colors = SliderDefaults.colors(thumbColor = Rose, activeTrackColor = Rose)
                    )
                    Text(
                        text = "${PlayerPreferences.clock(first.toDouble())} – ${PlayerPreferences.clock(last.toDouble())}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = {
                            textInput = ""
                            typingMode = true
                        },
                        modifier = Modifier.tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
                    ) {
                        Icon(Icons.Default.Keyboard, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("键盘输入")
                    }
                }
            }
        },
        confirmButton = {
            TvDialogTextButton(
                text = "跳转",
                enabled = canPick,
                onClick = {
                    onSeek(selection.toDouble())
                    onDismiss()
                }
            )
        },
        dismissButton = {
            TvDialogTextButton(text = "取消", onClick = onDismiss)
        }
    )
}

@Composable
private fun TimeStepperColumn(
    label: String,
    value: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(
            onClick = onIncrement,
            modifier = Modifier.tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
        ) { Text("+") }
        Text(
            text = String.format(java.util.Locale.US, "%02d", value),
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace
        )
        TextButton(
            onClick = onDecrement,
            modifier = Modifier.tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
        ) { Text("−") }
    }
}

/** 电视全屏菜单在主窗口内显示在按钮上方，避免新窗口抢占按键。关闭后恢复按钮焦点。 */
@Composable
private fun BoxScope.TvPlayerMenu(
    trigger: FocusRequester,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier,
    content: @Composable () -> Unit
) {
    var pending by remember { mutableStateOf<FocusRequester?>(null) }
    TvModalFocusRestoreEffect(pending, expanded) { pending = null }
    if (!expanded) return
    val controller = checkNotNull(LocalTvModalOverlayController.current)
    val key = remember { Any() }
    val menuFocus = remember { FocusRequester() }
    var anchor by remember { mutableStateOf<Offset?>(null) }
    Spacer(Modifier.matchParentSize().onGloballyPositioned { anchor = it.positionInRoot() })
    val position = anchor ?: return
    val density = LocalDensity.current
    val left = with(density) { position.x.toDp() }
    val top = with(density) { position.y.toDp() }
    val currentContent by rememberUpdatedState(content)
    val dismiss by rememberUpdatedState(onDismissRequest)
    val overlay: @Composable () -> Unit = {
        BackHandler(onBack = dismiss)
        Box(
            Modifier.fillMaxWidth().padding(start = left).height(top),
            contentAlignment = Alignment.BottomStart
        ) {
            Column(
                modifier.clip(RoundedCornerShape(6.dp)).background(InkCard)
                    .focusRequester(menuFocus).focusGroup()
                    .verticalScroll(rememberScrollState()).padding(vertical = 8.dp)
            ) {
                currentContent()
            }
        }
        LaunchedEffect(key) {
            withFrameNanos { }
            menuFocus.requestFocus()
        }
    }
    DisposableEffect(key, position, density) {
        controller.upsert(key, overlay)
        onDispose {
            controller.remove(key)
            pending = trigger
        }
    }
}

@Composable
private fun CompactMenuOptionRow(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val textColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        selected -> Rose
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusHighlight(shape = RoundedCornerShape(6.dp), borderWidth = 2.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1
        )
        if (selected) {
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = Rose,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}
