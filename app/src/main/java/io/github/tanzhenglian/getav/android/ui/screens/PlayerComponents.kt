package io.github.tanzhenglian.getav.android.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.model.PlayerPreferences
import io.github.tanzhenglian.getav.android.ui.components.CoverImage
import io.github.tanzhenglian.getav.android.ui.components.WebViewContainer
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
    onConfirmSite: () -> Unit,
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
    var controlsVisible by remember { mutableStateOf(true) }
    var hideJob by remember { mutableStateOf<Job?>(null) }
    var scrubValue by remember { mutableStateOf<Double?>(null) }
    var skipFeedbackDelta by remember { mutableStateOf<Int?>(null) }
    var skipFeedbackJob by remember { mutableStateOf<Job?>(null) }
    var boostingSpeed by remember { mutableStateOf(false) }
    var optionsMenuOpen by remember { mutableStateOf(false) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var qualityMenuOpen by remember { mutableStateOf(false) }

    val qualityBadgeLabel = remember(activeVideoHeight, selectedQuality) {
        VideoQualityRules.shortBadgeLabel(activeVideoHeight, selectedQuality)
    }

    val canSeek = mode == PlaybackMode.Native && timeline.canSeek
    // 播放中途自动缓冲时不强制弹出控栏误显“暂停态”，仅在用户暂停、播完、首帧加载或手动点击时常显控栏
    val showOverlay = controlsVisible || (!playing && !buffering) || mode != PlaybackMode.Native ||
        scrubValue != null || optionsMenuOpen || speedMenuOpen || qualityMenuOpen

    fun cancelAutoHide() {
        hideJob?.cancel()
        hideJob = null
    }

    fun scheduleAutoHide() {
        cancelAutoHide()
        if ((!playing && !buffering) || mode != PlaybackMode.Native || scrubValue != null) return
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
                delay(750L)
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

    DisposableEffect(Unit) {
        onDispose {
            cancelAutoHide()
            skipFeedbackJob?.cancel()
            if (boostingSpeed) session.setRate(rate)
        }
    }

    Box(
        modifier = modifier
            .background(Color.Black)
    ) {
        if (mode == PlaybackMode.WebPlayer) {
            var customFullscreenView by remember { mutableStateOf<android.view.View?>(null) }
            var customViewCallback by remember { mutableStateOf<android.webkit.WebChromeClient.CustomViewCallback?>(null) }

            DisposableEffect(session) {
                session.onShowCustomView = { view, cb ->
                    customFullscreenView = view
                    customViewCallback = cb
                    if (!isFullscreen) onToggleFullscreen()
                }
                session.onHideCustomView = {
                    customFullscreenView = null
                    customViewCallback?.onCustomViewHidden()
                    customViewCallback = null
                    if (isFullscreen) onToggleFullscreen()
                }
                onDispose {
                    session.onShowCustomView = null
                    session.onHideCustomView = null
                    customViewCallback?.onCustomViewHidden()
                }
            }

            if (customFullscreenView != null) {
                AndroidView(
                    factory = { ctx ->
                        android.widget.FrameLayout(ctx).apply {
                            (customFullscreenView?.parent as? ViewGroup)?.removeView(customFullscreenView)
                            addView(
                                customFullscreenView,
                                ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                WebViewContainer(
                    webView = session.webView,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = if (isFullscreen) onToggleFullscreen else onBack,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.52f))
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = Color.White
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f))
                        .clickable { session.switchToNativePlayer() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayCircleOutline,
                        contentDescription = null,
                        tint = Rose,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "切回原生",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            return@Box
        }

        if (mode == PlaybackMode.Loading && hasWebView) {
            WebViewContainer(
                webView = session.webView,
                modifier = Modifier
                    .size(1.dp)
                    .alpha(0.01f)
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
        if (mode == PlaybackMode.Native) {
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

        // 双击快进/后退反馈胶囊
        AnimatedVisibility(
            visible = skipFeedbackDelta != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(if ((skipFeedbackDelta ?: 0) < 0) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 24.dp)
        ) {
            val delta = skipFeedbackDelta ?: 0
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = if (delta < 0) Icons.Default.Replay10 else Icons.Default.Forward10,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (delta < 0) "后退 10 秒" else "快进 10 秒",
                    color = Color.White,
                    fontSize = 12.sp,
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
                                colors = ButtonDefaults.buttonColors(containerColor = Rose, contentColor = Color(0xFF2A0014))
                            ) {
                                Text("前往站点确认")
                            }
                        } else {
                            Button(
                                onClick = { session.switchToWebPlayer() },
                                colors = ButtonDefaults.buttonColors(containerColor = Rose, contentColor = Color(0xFF2A0014))
                            ) {
                                Text("切换网页播放")
                            }
                        }
                        OutlinedButton(onClick = { session.reloadFilm() }) {
                            Text("重新载入", color = Color.White)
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
            PlaybackMode.WebPlayer -> Unit
        }

        // 控栏浮层
        AnimatedVisibility(
            visible = showOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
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

                    Box {
                        IconButton(
                            onClick = { optionsMenuOpen = true },
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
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
                                text = { Text("播放速度（${PlayerPreferences.rateLabel(rate)}）") },
                                leadingIcon = { Icon(Icons.Default.Speed, contentDescription = null) },
                                onClick = {
                                    optionsMenuOpen = false
                                    speedMenuOpen = true
                                }
                            )
                            DropdownMenuItem(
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
                                    }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("自动（推荐 · 高清优先自适应）") },
                                        trailingIcon = if (selectedQuality == VideoQualitySelection.Auto) {
                                            { Icon(Icons.Default.Check, contentDescription = null, tint = Rose) }
                                        } else null,
                                        onClick = {
                                            qualityMenuOpen = false
                                            session.selectVideoQuality(VideoQualitySelection.Auto)
                                            scheduleAutoHide()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("最高清（锁定原画）") },
                                        trailingIcon = if (selectedQuality == VideoQualitySelection.Highest) {
                                            { Icon(Icons.Default.Check, contentDescription = null, tint = Rose) }
                                        } else null,
                                        onClick = {
                                            qualityMenuOpen = false
                                            session.selectVideoQuality(VideoQualitySelection.Highest)
                                            scheduleAutoHide()
                                        }
                                    )
                                    if (qualityOptions.size > 1) {
                                        qualityOptions.forEach { option ->
                                            val isSelected = selectedQuality == option.selection
                                            DropdownMenuItem(
                                                text = { Text(option.label) },
                                                trailingIcon = if (isSelected) {
                                                    { Icon(Icons.Default.Check, contentDescription = null, tint = Rose) }
                                                } else null,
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
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "当前片源为单一清晰度（$singleLabel）",
                                                    fontSize = 12.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            },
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
                                    .clickable { speedMenuOpen = true }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                            IconButton(
                                onClick = onToggleFullscreen,
                                modifier = Modifier.size(34.dp)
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

        // 收起控栏时的极细底部进度条
        if (!showOverlay && mode == PlaybackMode.Native) {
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
    }
}

@Composable
fun FullscreenOrientationEffect(isFullscreen: Boolean) {
    val context = LocalContext.current
    DisposableEffect(isFullscreen) {
        val activity = context as? Activity
        if (activity != null) {
            val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            if (isFullscreen) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (isFullscreen && activity != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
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
        AlertDialog(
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
                TextButton(
                    enabled = typedTarget != null,
                    onClick = {
                        typedTarget?.let {
                            onSeek(it)
                            onDismiss()
                        }
                    }
                ) { Text("跳转") }
            },
            dismissButton = {
                TextButton(onClick = { typingMode = false }) { Text("返回") }
            }
        )
        return
    }

    val hour = selection / 3600
    val minute = (selection / 60) % 60
    val second = selection % 60

    AlertDialog(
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
                    TextButton(onClick = {
                        textInput = ""
                        typingMode = true
                    }) {
                        Icon(Icons.Default.Keyboard, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("键盘输入")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canPick,
                onClick = {
                    onSeek(selection.toDouble())
                    onDismiss()
                }
            ) { Text("跳转") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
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
        TextButton(onClick = onIncrement) { Text("+") }
        Text(
            text = String.format(java.util.Locale.US, "%02d", value),
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace
        )
        TextButton(onClick = onDecrement) { Text("−") }
    }
}
