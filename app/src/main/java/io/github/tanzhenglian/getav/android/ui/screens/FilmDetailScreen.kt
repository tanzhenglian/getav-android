package io.github.tanzhenglian.getav.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import io.github.tanzhenglian.getav.android.cast.DlnaDevice
import io.github.tanzhenglian.getav.android.cast.TvCastManager
import io.github.tanzhenglian.getav.android.data.FilmLibrary
import io.github.tanzhenglian.getav.android.data.OfflineDownloadManager
import io.github.tanzhenglian.getav.android.data.OfflineDownloadRules
import io.github.tanzhenglian.getav.android.data.OfflineDownloadStatus
import io.github.tanzhenglian.getav.android.data.OfflineMovieRecord
import io.github.tanzhenglian.getav.android.data.OfflineQualityVariant
import io.github.tanzhenglian.getav.android.data.Site
import io.github.tanzhenglian.getav.android.model.CatalogLink
import io.github.tanzhenglian.getav.android.model.CatalogPage
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.model.FilmMetadata
import io.github.tanzhenglian.getav.android.ui.components.CenteredVerificationOverlay
import io.github.tanzhenglian.getav.android.ui.components.FilmAccessConfirmationOverlay
import io.github.tanzhenglian.getav.android.ui.components.FilmTile
import io.github.tanzhenglian.getav.android.ui.components.filmGridColumns
import io.github.tanzhenglian.getav.android.ui.components.homeFilmGridPadding
import io.github.tanzhenglian.getav.android.ui.components.ShimmerBox
import io.github.tanzhenglian.getav.android.ui.components.TvDialogTextButton
import io.github.tanzhenglian.getav.android.ui.components.TvSafeAlertDialog
import io.github.tanzhenglian.getav.android.ui.components.TvSafePullToRefreshBox
import io.github.tanzhenglian.getav.android.ui.components.WebViewContainer
import io.github.tanzhenglian.getav.android.ui.components.rememberIsTvDevice
import io.github.tanzhenglian.getav.android.ui.components.TvRetryButton
import io.github.tanzhenglian.getav.android.ui.components.tvActionFocus
import io.github.tanzhenglian.getav.android.ui.components.tvFocusHighlight
import io.github.tanzhenglian.getav.android.ui.theme.Ink
import io.github.tanzhenglian.getav.android.ui.theme.InkCard
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.ui.theme.SubtleBorder
import io.github.tanzhenglian.getav.android.web.CatalogSession
import io.github.tanzhenglian.getav.android.web.CatalogState
import io.github.tanzhenglian.getav.android.web.MediaPlaybackSession
import io.github.tanzhenglian.getav.android.web.PlaybackMode
import io.github.tanzhenglian.getav.android.web.SiteFetcher
import io.github.tanzhenglian.getav.android.web.SubtitleTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val DetailOfflineGreen = Color(0xFF4ADE80)
private val DetailOfflineOrange = Color(0xFFFB923C)

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilmDetailScreen(
    originalFilm: Film,
    library: FilmLibrary,
    onBack: () -> Unit,
    onOpenDetail: (Film) -> Unit,
    onOpenCollection: (CatalogLink) -> Unit,
    onFullscreenChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val isTv = rememberIsTvDevice()
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val resolvedUrl = remember(originalFilm.url) { Site.rewritingToActiveHost(originalFilm.url) }
    val detailCatalog = remember(resolvedUrl) {
        CatalogSession(context = context.applicationContext, url = resolvedUrl, page = CatalogPage.DETAIL)
    }
    val playback = remember(resolvedUrl) {
        MediaPlaybackSession(context = context.applicationContext, entryUrl = resolvedUrl)
    }

    val metadata by detailCatalog.metadata.collectAsState()
    val relatedFilms by detailCatalog.films.collectAsState()
    val detailState by detailCatalog.state.collectAsState()
    val finishedReadingRelated by detailCatalog.finishedReadingRelated.collectAsState()
    val detailVerifyNonce by detailCatalog.verificationSheetNonce.collectAsState()
    val hasDetailWebView by detailCatalog.hasWebViewFlow.collectAsState()

    val playbackMode by playback.mode.collectAsState()
    val timeline by playback.timeline.collectAsState()
    val hasPlayed by playback.hasPlayed.collectAsState()
    val sessionDownloadVariants by playback.downloadableVariants.collectAsState()

    val offlineDownloads = remember(context) { OfflineDownloadManager.getInstance(context) }
    val offlineRecords by offlineDownloads.records.collectAsState()
    val offlineRecord = remember(offlineRecords, originalFilm.libraryKey) {
        offlineRecords.firstOrNull { it.id == originalFilm.libraryKey }
    }

    val castManager = remember(context) { TvCastManager.getInstance(context) }
    val castState by castManager.state.collectAsState()
    val isCastingThisFilm = castState.isCasting && castState.activeFilmId == originalFilm.libraryKey

    val rate by library.playerRate.collectAsState()
    val favorites by library.favorites.collectAsState()
    val cardPreviews by library.cardPreviews.collectAsState()
    val favKeys = remember(favorites) { favorites.map { it.libraryKey }.toSet() }

    val film = remember(originalFilm, metadata) {
        val updatedTitle = metadata?.title?.takeIf { it.isNotEmpty() } ?: originalFilm.title
        val updatedCover = originalFilm.cover ?: metadata?.cover
        originalFilm.copy(title = updatedTitle, cover = updatedCover)
    }
    val isFavorite = film.libraryKey in favKeys

    val availableDownloadVariants = remember(sessionDownloadVariants, metadata, resolvedUrl) {
        if (sessionDownloadVariants.isNotEmpty()) {
            sessionDownloadVariants
        } else {
            val ssr = metadata?.media
            if (ssr != null && (ssr.isHls || !ssr.masterPlaylist.isNullOrBlank())) {
                OfflineDownloadRules.parseSelectableVariants(
                    masterPlaylist = ssr.masterPlaylist,
                    fallbackUrl = ssr.url,
                    baseUrl = resolvedUrl
                )
            } else {
                emptyList()
            }
        }
    }

    var isFullscreen by remember(isTv) { mutableStateOf(isTv) }
    val fullscreenBtnFocusRequester = remember { FocusRequester() }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showingDetailSite by remember { mutableStateOf(false) }
    var confirmingSite by remember { mutableStateOf(false) }
    var titleExpanded by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var activePreviewId by remember { mutableStateOf<String?>(null) }
    var showQualityPicker by remember { mutableStateOf(false) }
    var showOfflineActions by remember { mutableStateOf(false) }
    var downloadNotice by remember { mutableStateOf<String?>(null) }
    var showCastDialog by remember { mutableStateOf(false) }
    var castNotice by remember { mutableStateOf<String?>(null) }

    val latestFilm by rememberUpdatedState(film)
    val latestRate by rememberUpdatedState(rate)
    val useUnifiedSsrFastPath = remember(resolvedUrl) { SiteFetcher.isAvailable }
    var playbackStarted by remember(resolvedUrl) { mutableStateOf(false) }
    var playingOffline by remember(resolvedUrl) { mutableStateOf(false) }

    fun beginOfflineDownload(variant: OfflineQualityVariant) {
        if (!offlineDownloads.hasEnoughFreeStorage()) {
            downloadNotice = OfflineDownloadManager.LOW_STORAGE_NOTICE
            return
        }
        val ctx = playback.activeDownloadContext()
        val ssr = metadata?.media
        val fallbackSubtitle = ssr?.subtitles?.firstOrNull()?.let {
            SubtitleTrack(url = it.url, label = it.label, lang = it.lang)
        }
        when {
            ctx != null -> {
                val chosenSub = ctx.second ?: fallbackSubtitle
                val preloadedSubBytes = chosenSub?.url?.let { playback.cachedSubtitleBytes(it) }
                offlineDownloads.startDownload(
                    film = latestFilm,
                    variant = variant,
                    source = ctx.first,
                    subtitle = chosenSub,
                    preloadedSubtitleBytes = preloadedSubBytes
                )
            }
            ssr != null -> offlineDownloads.startDownload(
                film = latestFilm,
                variant = variant,
                media = ssr,
                pageUrl = resolvedUrl
            )
            else -> downloadNotice = "片源仍在加载中，请稍候开始播放后再点离线缓存。"
        }
    }

    fun saveProgress() {
        val currentCast = castManager.state.value
        if (currentCast.isCasting && currentCast.activeFilmId == originalFilm.libraryKey && currentCast.positionSeconds > 0.0) {
            val dur = maxOf(currentCast.durationSeconds, playback.timeline.value.duration)
            library.recordWatch(latestFilm, seconds = currentCast.positionSeconds, duration = dur)
            return
        }
        if (!playback.hasPlayed.value) return
        val tl = playback.timeline.value
        library.recordWatch(latestFilm, seconds = tl.elapsed, duration = tl.duration)
    }

    fun openCastPicker() {
        showCastDialog = true
        castManager.scanDevices()
    }

    fun startCastToDevice(device: DlnaDevice) {
        val castSource = playback.activeCastSource(
            filmId = originalFilm.libraryKey,
            title = latestFilm.title
        )
        if (castSource == null) {
            showCastDialog = false
            castNotice = "片源仍在加载中，请稍候开始播放后再投屏。"
            return
        }
        playback.pause()
        val currentCast = castManager.state.value
        val startSec = if (currentCast.isCasting && currentCast.activeFilmId == originalFilm.libraryKey) {
            currentCast.positionSeconds
        } else {
            playback.timeline.value.elapsed
        }
        val knownDur = maxOf(currentCast.durationSeconds, playback.timeline.value.duration)
        castManager.startCasting(
            device = device,
            source = castSource,
            startSeconds = startSec,
            knownDurationSeconds = knownDur
        )
        showCastDialog = false
    }

    fun stopCastAndSyncLocal() {
        val currentCast = castManager.state.value
        val wasThisFilm = currentCast.activeFilmId == originalFilm.libraryKey
        val knownDur = maxOf(currentCast.durationSeconds, playback.timeline.value.duration)
        val syncedSeconds = castManager.stopCasting()
        if (wasThisFilm) {
            if (syncedSeconds > 0.0) {
                library.recordWatch(latestFilm, seconds = syncedSeconds, duration = knownDur)
            }
            playback.syncPositionFromCast(syncedSeconds, autoResume = true)
        }
    }

    FullscreenOrientationEffect(isFullscreen = isFullscreen)
    LaunchedEffect(isFullscreen) { onFullscreenChange(isFullscreen) }
    LaunchedEffect(isTv, isFullscreen) {
        if (isTv && !isFullscreen) {
            delay(80L)
            runCatching { fullscreenBtnFocusRequester.requestFocus() }
        }
    }

    BackHandler(enabled = isFullscreen) {
        isFullscreen = false
    }

    DisposableEffect(detailCatalog, playback) {
        val completedOffline = offlineDownloads.completedRecord(originalFilm.libraryKey)
        if (completedOffline != null) {
            playbackStarted = true
            playingOffline = true
            playback.startWithOfflineRecord(
                record = completedOffline,
                movieDir = offlineDownloads.movieDirectory(completedOffline),
                atSeconds = library.resumeTime(film),
                rate = rate,
                volume = 1.0
            )
            if (useUnifiedSsrFastPath) {
                detailCatalog.activate()
            } else {
                detailCatalog.abortForExternalError("离线播放中，联网后下拉可刷新影片资料")
            }
        } else if (useUnifiedSsrFastPath) {
            // 同源抓取可用时只发 1 次 SSR 请求，同时拿回详情元数据与多清晰度片源，免除新建隐藏 WebView
            detailCatalog.activate()
        } else {
            playbackStarted = true
            playback.start(
                atSeconds = library.resumeTime(film),
                rate = rate,
                volume = 1.0
            )
        }
        onDispose {
            onFullscreenChange(false)
            saveProgress()
            detailCatalog.destroy()
            playback.stop()
        }
    }

    // SSR 快路径结果回来后直接驱动原生播放器起播；仅在未提取到 SSR 片源时才回退隐藏 WebView 解析
    LaunchedEffect(useUnifiedSsrFastPath, detailState, metadata) {
        if (!useUnifiedSsrFastPath || playbackStarted) return@LaunchedEffect
        val ssrMedia = metadata?.media
        if (ssrMedia != null) {
            playbackStarted = true
            playback.startWithDirectSource(
                media = ssrMedia,
                pageUrl = resolvedUrl,
                atSeconds = library.resumeTime(latestFilm),
                rate = latestRate,
                volume = 1.0
            )
            return@LaunchedEffect
        }
        val detailErr = detailState as? CatalogState.Error
        if (detailErr != null && detailErr.isRateLimited) {
            playbackStarted = true
            playback.failExternalError(detailErr.message, isRateLimited = true)
            return@LaunchedEffect
        }
        if (detailState == CatalogState.Ready || detailErr != null) {
            playbackStarted = true
            playback.start(
                atSeconds = library.resumeTime(latestFilm),
                rate = latestRate,
                volume = 1.0
            )
        }
    }

    // 非快路径下等待播放器离开 Loading 再抓详情；若播放器触发限流/封禁则同步熔断详情加载态
    LaunchedEffect(detailCatalog, playbackMode, useUnifiedSsrFastPath, playingOffline) {
        if (playingOffline) return@LaunchedEffect
        val errorMode = playbackMode as? PlaybackMode.Error
        if (errorMode != null && errorMode.isRateLimited) {
            detailCatalog.abortForExternalError(errorMode.message, isRateLimited = true)
        } else if (!useUnifiedSsrFastPath && playbackMode != PlaybackMode.Loading) {
            detailCatalog.activate()
        }
    }

    DisposableEffect(lifecycleOwner, playback) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                saveProgress()
                activePreviewId = null
                playback.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(rate) { playback.setRate(rate) }
    LaunchedEffect(isCastingThisFilm, playbackMode) {
        if (isCastingThisFilm && playbackMode == PlaybackMode.Native) {
            playback.pause()
        }
    }
    LaunchedEffect(hasPlayed) { if (hasPlayed) saveProgress() }
    LaunchedEffect((timeline.elapsed / 15.0).toInt()) { saveProgress() }
    LaunchedEffect((castState.positionSeconds / 15.0).toInt(), isCastingThisFilm) {
        if (isCastingThisFilm) saveProgress()
    }
    LaunchedEffect(playbackMode) {
        if (playbackMode is PlaybackMode.Error) {
            isFullscreen = false
            saveProgress()
        }
    }

    val needsDetailVerify = detailState == CatalogState.Website
    LaunchedEffect(detailVerifyNonce, playingOffline) {
        if (!playingOffline && detailVerifyNonce > 0 && needsDetailVerify) showingDetailSite = true
    }
    LaunchedEffect(needsDetailVerify, playingOffline) {
        if (needsDetailVerify && !playingOffline) {
            showingDetailSite = true
        } else if (showingDetailSite && !needsDetailVerify) {
            delay(50L)
            if (detailCatalog.state.value != CatalogState.Website) {
                showingDetailSite = false
            }
        }
    }
    LaunchedEffect(metadata?.title) { library.updateMetadata(listOf(film)) }
    LaunchedEffect(relatedFilms) { library.updateMetadata(relatedFilms) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink)
    ) {
        // 详情页后台 WebView（按需创建后挂载，验证弹窗展示时自动让位）
        if (hasDetailWebView && !showingDetailSite) {
            WebViewContainer(
                webView = detailCatalog.webView,
                modifier = Modifier
                    .size(1.dp)
                    .alpha(0.01f),
                hideFromAccessibility = true
            )
        }

        if (isFullscreen) {
            InlinePlayerStage(
                film = film,
                session = playback,
                isFullscreen = true,
                rate = rate,
                onRateChange = { library.setPlayerRate(it) },
                onBack = onBack,
                onToggleFullscreen = { isFullscreen = false },
                onShowJump = { showJumpDialog = true },
                jumpDialogOpen = showJumpDialog,
                onConfirmSite = { confirmingSite = true },
                isFavorite = isFavorite,
                onToggleFavorite = { library.toggleFavorite(film) },
                castState = castState,
                onOpenCastPicker = if (isTv) null else ::openCastPicker,
                onCastTogglePlayPause = { castManager.togglePlayPause() },
                onCastSeek = { castManager.seekTo(it) },
                onCastSkip = { castManager.skipBy(it) },
                onCastAdjustVolume = { castManager.adjustVolume(it) },
                onStopCast = ::stopCastAndSyncLocal,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .statusBarsPadding()
            ) {
                val isWideLandscape = maxWidth > maxHeight * 1.35f
                if (isWideLandscape) {
                    Row(modifier = Modifier.fillMaxSize().background(Ink)) {
                        InlinePlayerStage(
                            film = film,
                            session = playback,
                            isFullscreen = false,
                            rate = rate,
                            onRateChange = { library.setPlayerRate(it) },
                            onBack = onBack,
                            onToggleFullscreen = { isFullscreen = true },
                            onShowJump = { showJumpDialog = true },
                            onConfirmSite = { confirmingSite = true },
                            castState = castState,
                            onOpenCastPicker = if (isTv) null else ::openCastPicker,
                            onCastTogglePlayPause = { castManager.togglePlayPause() },
                            onCastSeek = { castManager.seekTo(it) },
                            onCastSkip = { castManager.skipBy(it) },
                            onCastAdjustVolume = { castManager.adjustVolume(it) },
                            onStopCast = ::stopCastAndSyncLocal,
                            modifier = Modifier
                                .fillMaxWidth(0.58f)
                                .fillMaxHeight()
                        )
                        DetailContentScroll(
                            film = film,
                            metadata = metadata,
                            detailState = detailState,
                            relatedFilms = relatedFilms,
                            finishedReadingRelated = finishedReadingRelated,
                            isFavorite = isFavorite,
                            isTv = isTv,
                            fullscreenBtnFocusRequester = fullscreenBtnFocusRequester,
                            onEnterFullscreen = { isFullscreen = true },
                            offlineRecord = offlineRecord,
                            availableDownloadVariants = availableDownloadVariants,
                            showQualityPicker = showQualityPicker,
                            showOfflineActions = showOfflineActions,
                            titleExpanded = titleExpanded,
                            isRefreshing = isRefreshing,
                            cardPreviews = cardPreviews,
                            favKeys = favKeys,
                            activePreviewId = activePreviewId,
                            onToggleTitle = { titleExpanded = !titleExpanded },
                            onToggleFavorite = { library.toggleFavorite(film) },
                            onOfflineClick = {
                                if (offlineRecord != null) {
                                    showOfflineActions = true
                                } else if (availableDownloadVariants.isEmpty()) {
                                    downloadNotice = "正在读取清晰度，请稍候重试。"
                                } else {
                                    showQualityPicker = true
                                }
                            },
                            onDismissQualityPicker = { showQualityPicker = false },
                            onSelectQuality = { variant ->
                                showQualityPicker = false
                                beginOfflineDownload(variant)
                            },
                            onDismissOfflineActions = { showOfflineActions = false },
                            onPauseOffline = {
                                showOfflineActions = false
                                offlineRecord?.let { offlineDownloads.pause(it.id) }
                            },
                            onResumeOffline = {
                                showOfflineActions = false
                                offlineRecord?.let { offlineDownloads.resume(it.id) }
                            },
                            onDeleteOffline = {
                                showOfflineActions = false
                                val wasPlayingOffline = playingOffline
                                if (wasPlayingOffline) {
                                    playingOffline = false
                                    playback.exitOfflineAndReloadOnline()
                                }
                                offlineRecord?.let { offlineDownloads.delete(it.id) }
                            },
                            onToggleItemFavorite = { library.toggleFavorite(it) },
                            onTogglePreview = { activePreviewId = it },
                            onRefresh = {
                                if (playbackMode == PlaybackMode.Loading) return@DetailContentScroll
                                coroutineScope.launch {
                                    isRefreshing = true
                                    detailCatalog.activate(autoLoad = false)
                                    detailCatalog.refreshAndWait()
                                    isRefreshing = false
                                }
                            },
                            onOpenVerification = {
                                detailCatalog.openSiteVerification()
                                showingDetailSite = true
                            },
                            onRetryDetail = {
                                detailCatalog.activate(autoLoad = false)
                                detailCatalog.open()
                            },
                            onOpenCollection = onOpenCollection,
                            onOpenDetail = onOpenDetail,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                } else {
                    val playerHeight = (maxWidth * 9f / 16f).coerceAtMost(maxHeight * 0.44f)
                    Column(modifier = Modifier.fillMaxSize().background(Ink)) {
                        InlinePlayerStage(
                            film = film,
                            session = playback,
                            isFullscreen = false,
                            rate = rate,
                            onRateChange = { library.setPlayerRate(it) },
                            onBack = onBack,
                            onToggleFullscreen = { isFullscreen = true },
                            onShowJump = { showJumpDialog = true },
                            onConfirmSite = { confirmingSite = true },
                            castState = castState,
                            onOpenCastPicker = if (isTv) null else ::openCastPicker,
                            onCastTogglePlayPause = { castManager.togglePlayPause() },
                            onCastSeek = { castManager.seekTo(it) },
                            onCastSkip = { castManager.skipBy(it) },
                            onCastAdjustVolume = { castManager.adjustVolume(it) },
                            onStopCast = ::stopCastAndSyncLocal,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(playerHeight)
                        )
                        DetailContentScroll(
                            film = film,
                            metadata = metadata,
                            detailState = detailState,
                            relatedFilms = relatedFilms,
                            finishedReadingRelated = finishedReadingRelated,
                            isFavorite = isFavorite,
                            isTv = isTv,
                            fullscreenBtnFocusRequester = fullscreenBtnFocusRequester,
                            onEnterFullscreen = { isFullscreen = true },
                            offlineRecord = offlineRecord,
                            availableDownloadVariants = availableDownloadVariants,
                            showQualityPicker = showQualityPicker,
                            showOfflineActions = showOfflineActions,
                            titleExpanded = titleExpanded,
                            isRefreshing = isRefreshing,
                            cardPreviews = cardPreviews,
                            favKeys = favKeys,
                            activePreviewId = activePreviewId,
                            onToggleTitle = { titleExpanded = !titleExpanded },
                            onToggleFavorite = { library.toggleFavorite(film) },
                            onOfflineClick = {
                                if (offlineRecord != null) {
                                    showOfflineActions = true
                                } else if (availableDownloadVariants.isEmpty()) {
                                    downloadNotice = "正在读取清晰度，请稍候重试。"
                                } else {
                                    showQualityPicker = true
                                }
                            },
                            onDismissQualityPicker = { showQualityPicker = false },
                            onSelectQuality = { variant ->
                                showQualityPicker = false
                                beginOfflineDownload(variant)
                            },
                            onDismissOfflineActions = { showOfflineActions = false },
                            onPauseOffline = {
                                showOfflineActions = false
                                offlineRecord?.let { offlineDownloads.pause(it.id) }
                            },
                            onResumeOffline = {
                                showOfflineActions = false
                                offlineRecord?.let { offlineDownloads.resume(it.id) }
                            },
                            onDeleteOffline = {
                                showOfflineActions = false
                                val wasPlayingOffline = playingOffline
                                if (wasPlayingOffline) {
                                    playingOffline = false
                                    playback.exitOfflineAndReloadOnline()
                                }
                                offlineRecord?.let { offlineDownloads.delete(it.id) }
                            },
                            onToggleItemFavorite = { library.toggleFavorite(it) },
                            onTogglePreview = { activePreviewId = it },
                            onRefresh = {
                                if (playbackMode == PlaybackMode.Loading) return@DetailContentScroll
                                coroutineScope.launch {
                                    isRefreshing = true
                                    detailCatalog.activate(autoLoad = false)
                                    detailCatalog.refreshAndWait()
                                    isRefreshing = false
                                }
                            },
                            onOpenVerification = {
                                detailCatalog.openSiteVerification()
                                showingDetailSite = true
                            },
                            onRetryDetail = {
                                detailCatalog.activate(autoLoad = false)
                                detailCatalog.open()
                            },
                            onOpenCollection = onOpenCollection,
                            onOpenDetail = onOpenDetail,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                    }
                }
            }
        }

        if (showingDetailSite) {
            CenteredVerificationOverlay(
                catalog = detailCatalog,
                onDismiss = {
                    showingDetailSite = false
                    if (useUnifiedSsrFastPath && !playbackStarted && detailCatalog.state.value == CatalogState.Website) {
                        playbackStarted = true
                        playback.start(
                            atSeconds = library.resumeTime(latestFilm),
                            rate = latestRate,
                            volume = 1.0
                        )
                    }
                }
            )
        } else if (confirmingSite) {
            FilmAccessConfirmationOverlay(
                url = resolvedUrl,
                onDismiss = { confirmingSite = false },
                onResume = {
                    confirmingSite = false
                    playback.reloadFilm()
                }
            )
        }
    }

    if (showJumpDialog) {
        JumpToTimeDialog(
            timeline = timeline,
            onDismiss = { showJumpDialog = false },
            onSeek = { playback.seek(it, exact = true) }
        )
    }

    downloadNotice?.let { message ->
        TvSafeAlertDialog(
            onDismissRequest = { downloadNotice = null },
            title = { Text("无法离线缓存") },
            text = { Text(message) },
            confirmButton = {
                TvDialogTextButton(text = "知道了", onClick = { downloadNotice = null })
            }
        )
    }

    castNotice?.let { message ->
        TvSafeAlertDialog(
            onDismissRequest = { castNotice = null },
            title = { Text("暂时无法投屏") },
            text = { Text(message) },
            confirmButton = {
                TvDialogTextButton(text = "知道了", onClick = { castNotice = null })
            }
        )
    }

    if (showCastDialog) {
        TvCastDeviceDialog(
            castState = castState,
            onDismiss = {
                showCastDialog = false
                castManager.clearError()
            },
            onRescan = { castManager.scanDevices() },
            onSelectDevice = ::startCastToDevice,
            onStopCast = ::stopCastAndSyncLocal
        )
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun DetailContentScroll(
    film: Film,
    metadata: FilmMetadata?,
    detailState: CatalogState,
    relatedFilms: List<Film>,
    finishedReadingRelated: Boolean,
    isFavorite: Boolean,
    isTv: Boolean,
    fullscreenBtnFocusRequester: FocusRequester,
    onEnterFullscreen: () -> Unit,
    offlineRecord: OfflineMovieRecord?,
    availableDownloadVariants: List<OfflineQualityVariant>,
    showQualityPicker: Boolean,
    showOfflineActions: Boolean,
    titleExpanded: Boolean,
    isRefreshing: Boolean,
    cardPreviews: Boolean,
    favKeys: Set<String>,
    activePreviewId: String?,
    onToggleTitle: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOfflineClick: () -> Unit,
    onDismissQualityPicker: () -> Unit,
    onSelectQuality: (OfflineQualityVariant) -> Unit,
    onDismissOfflineActions: () -> Unit,
    onPauseOffline: () -> Unit,
    onResumeOffline: () -> Unit,
    onDeleteOffline: () -> Unit,
    onToggleItemFavorite: (Film) -> Unit,
    onTogglePreview: (String?) -> Unit,
    onRefresh: () -> Unit,
    onOpenVerification: () -> Unit,
    onRetryDetail: () -> Unit,
    onOpenCollection: (CatalogLink) -> Unit,
    onOpenDetail: (Film) -> Unit,
    modifier: Modifier = Modifier
) {
    TvSafePullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.background(Ink)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val columns = filmGridColumns(maxWidth, isTv)
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = if (isTv) homeFilmGridPadding else PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "detail_meta") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // 番号 + 时长 + 收藏按钮
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = film.code,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = Rose,
                                fontSize = 14.sp
                            )
                            if (!film.duration.isNullOrEmpty()) {
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = film.duration,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            if (isTv) {
                                Surface(
                                    color = Rose.copy(alpha = 0.22f),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .focusRequester(fullscreenBtnFocusRequester)
                                        .tvFocusHighlight(shape = CircleShape, borderWidth = 2.5.dp, borderColor = Color.White)
                                        .clickable(onClick = onEnterFullscreen)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Fullscreen,
                                            contentDescription = null,
                                            tint = Rose,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "全屏播放",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Rose
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            if (!isTv) {
                                Box {
                                    DetailOfflinePill(
                                        record = offlineRecord,
                                        onClick = onOfflineClick
                                    )
                                    DropdownMenu(
                                        expanded = showQualityPicker && offlineRecord == null,
                                        onDismissRequest = onDismissQualityPicker,
                                        containerColor = InkCard,
                                        modifier = Modifier
                                            .widthIn(min = 76.dp, max = 104.dp)
                                            .heightIn(max = 160.dp)
                                    ) {
                                        availableDownloadVariants.forEach { variant ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { onSelectQuality(variant) }
                                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = variant.shortLabel,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = showOfflineActions && offlineRecord != null,
                                        onDismissRequest = onDismissOfflineActions,
                                        containerColor = InkCard,
                                        modifier = Modifier.widthIn(min = 104.dp, max = 132.dp)
                                    ) {
                                        val rec = offlineRecord
                                        if (rec?.status == OfflineDownloadStatus.DOWNLOADING) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable(onClick = onPauseOffline)
                                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Pause,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = "暂停下载",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1
                                                )
                                            }
                                        } else if (rec?.status == OfflineDownloadStatus.PAUSED ||
                                            rec?.status == OfflineDownloadStatus.FAILED
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable(onClick = onResumeOffline)
                                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.PlayArrow,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = "继续下载",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable(onClick = onDeleteOffline)
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.DeleteOutline,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "删除缓存",
                                                color = MaterialTheme.colorScheme.error,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Surface(
                                color = InkCard,
                                shape = CircleShape,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
                                    .clickable(onClick = onToggleFavorite)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                        contentDescription = null,
                                        tint = if (isFavorite) Rose else Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "收藏",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White
                                    )
                                }
                            }
                        }

                        // 可展开标题
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvActionFocus()
                                .clickable(onClick = onToggleTitle),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = film.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = if (titleExpanded) Int.MAX_VALUE else 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = if (titleExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        if (metadata != null) {
                            if (metadata.actors.isNotEmpty()) {
                                MetadataChipRow(
                                    label = "演员",
                                    links = metadata.actors,
                                    onClick = onOpenCollection
                                )
                            }
                            if (metadata.tags.isNotEmpty()) {
                                MetadataChipRow(
                                    label = "标签",
                                    links = metadata.tags,
                                    onClick = onOpenCollection
                                )
                            }
                        }

                        when (detailState) {
                            CatalogState.Loading -> if (metadata == null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = Rose,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "正在读取影片资料",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            CatalogState.Website -> {
                                OutlinedButton(modifier = Modifier.tvActionFocus(CircleShape), onClick = onOpenVerification) {
                                    Text("前往站点完成验证")
                                }
                            }
                            is CatalogState.Error -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = detailState.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isTv) {
                                        TvRetryButton(onClick = onRetryDetail, text = "重试")
                                    } else {
                                        Text(
                                            text = "重试",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Rose,
                                            modifier = Modifier.clickable(onClick = onRetryDetail)
                                        )
                                    }
                                }
                            }
                            CatalogState.Ready -> Unit
                        }

                        HorizontalDivider(color = SubtleBorder)
                    }
                }

                if (relatedFilms.isNotEmpty() || !finishedReadingRelated) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "related_header") {
                        Text(
                            text = "相似推荐",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (relatedFilms.isNotEmpty()) {
                    items(items = relatedFilms, key = { "rel_${it.id}" }) { related ->
                        FilmTile(
                            film = related,
                            isPreviewing = activePreviewId == related.id,
                            previewsEnabled = cardPreviews,
                            isFavorite = related.libraryKey in favKeys,
                            onOpenDetail = {
                                onTogglePreview(null)
                                onOpenDetail(it)
                            },
                            onTogglePreview = {
                                onTogglePreview(if (activePreviewId == related.id) null else related.id)
                            },
                            onToggleFavorite = { onToggleItemFavorite(related) }
                        )
                    }
                } else if (!finishedReadingRelated) {
                    items(count = columns * 2, key = { "skeleton_$it" }) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ShimmerBox(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(7.dp))
                            )
                            ShimmerBox(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            ShimmerBox(
                                modifier = Modifier
                                    .width(100.dp)
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailOfflinePill(
    record: OfflineMovieRecord?,
    onClick: () -> Unit
) {
    val (label, icon, tint) = when (record?.status) {
        null -> Triple("离线缓存", Icons.Default.Download, Color.White)
        OfflineDownloadStatus.COMPLETED -> Triple(
            "已离线 · ${record.qualityLabel}",
            Icons.Default.CheckCircle,
            DetailOfflineGreen
        )
        OfflineDownloadStatus.DOWNLOADING -> Triple(
            "缓存 ${(record.progress * 100f).roundToInt()}%",
            Icons.Default.Downloading,
            Rose
        )
        OfflineDownloadStatus.PAUSED -> Triple(
            "已暂停 ${(record.progress * 100f).roundToInt()}%",
            Icons.Default.PauseCircleOutline,
            DetailOfflineOrange
        )
        OfflineDownloadStatus.FAILED -> Triple(
            "缓存失败",
            Icons.Default.ErrorOutline,
            MaterialTheme.colorScheme.error
        )
    }
    Surface(
        color = InkCard,
        shape = CircleShape,
        modifier = Modifier
            .clip(CircleShape)
            .tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = tint
            )
        }
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetadataChipRow(
    label: String,
    links: List<CatalogLink>,
    onClick: (CatalogLink) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            links.forEach { link ->
                AssistChip(
                    onClick = { onClick(link) },
                    label = { Text(link.name, fontSize = 13.sp) },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = InkCard,
                        labelColor = Color.White
                    ),
                    modifier = Modifier.tvFocusHighlight(shape = RoundedCornerShape(8.dp), borderWidth = 2.dp)
                )
            }
        }
    }
}
