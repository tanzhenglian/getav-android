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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import io.github.tanzhenglian.getav.android.data.FilmLibrary
import io.github.tanzhenglian.getav.android.data.Site
import io.github.tanzhenglian.getav.android.model.CatalogLink
import io.github.tanzhenglian.getav.android.model.CatalogPage
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.ui.components.CenteredVerificationOverlay
import io.github.tanzhenglian.getav.android.ui.components.FilmAccessConfirmationOverlay
import io.github.tanzhenglian.getav.android.ui.components.FilmTile
import io.github.tanzhenglian.getav.android.ui.components.ShimmerBox
import io.github.tanzhenglian.getav.android.ui.components.WebViewContainer
import io.github.tanzhenglian.getav.android.ui.theme.Ink
import io.github.tanzhenglian.getav.android.ui.theme.InkCard
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.ui.theme.SubtleBorder
import io.github.tanzhenglian.getav.android.web.CatalogSession
import io.github.tanzhenglian.getav.android.web.CatalogState
import io.github.tanzhenglian.getav.android.web.MediaPlaybackSession
import io.github.tanzhenglian.getav.android.web.PlaybackMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilmDetailScreen(
    originalFilm: Film,
    library: FilmLibrary,
    onBack: () -> Unit,
    onOpenDetail: (Film) -> Unit,
    onOpenCollection: (CatalogLink) -> Unit
) {
    val context = LocalContext.current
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

    val playbackMode by playback.mode.collectAsState()
    val timeline by playback.timeline.collectAsState()
    val hasPlayed by playback.hasPlayed.collectAsState()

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

    var isFullscreen by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showingDetailSite by remember { mutableStateOf(false) }
    var confirmingSite by remember { mutableStateOf(false) }
    var titleExpanded by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var activePreviewId by remember { mutableStateOf<String?>(null) }

    val latestFilm by rememberUpdatedState(film)

    fun saveProgress() {
        if (!playback.hasPlayed.value) return
        val tl = playback.timeline.value
        library.recordWatch(latestFilm, seconds = tl.elapsed, duration = tl.duration)
    }

    FullscreenOrientationEffect(isFullscreen = isFullscreen)

    BackHandler(enabled = isFullscreen) {
        isFullscreen = false
    }

    DisposableEffect(detailCatalog, playback) {
        playback.start(
            atSeconds = library.resumeTime(film),
            rate = rate,
            volume = 1.0
        )
        onDispose {
            saveProgress()
            detailCatalog.destroy()
            playback.stop()
        }
    }

    // 严格等待视频解析离开 Loading 态后再激活详情元数据抓取；若播放器已触发限流/封禁则同步结束详情加载态
    LaunchedEffect(detailCatalog, playbackMode) {
        val errorMode = playbackMode as? PlaybackMode.Error
        if (errorMode != null && errorMode.isRateLimited) {
            detailCatalog.abortForExternalError(errorMode.message)
        } else if (playbackMode != PlaybackMode.Loading) {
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
    LaunchedEffect(hasPlayed) { if (hasPlayed) saveProgress() }
    LaunchedEffect((timeline.elapsed / 15.0).toInt()) { saveProgress() }
    LaunchedEffect(playbackMode) {
        if (playbackMode is PlaybackMode.Error) {
            isFullscreen = false
            saveProgress()
        }
    }

    val needsDetailVerify = detailState == CatalogState.Website
    LaunchedEffect(detailVerifyNonce) {
        if (detailVerifyNonce > 0 && needsDetailVerify) showingDetailSite = true
    }
    LaunchedEffect(needsDetailVerify) {
        if (needsDetailVerify) {
            showingDetailSite = true
        } else if (showingDetailSite) {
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
        if (detailCatalog.hasWebView && !showingDetailSite) {
            WebViewContainer(
                webView = detailCatalog.webView,
                modifier = Modifier
                    .size(1.dp)
                    .alpha(0.01f)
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
                onConfirmSite = { confirmingSite = true },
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
                            titleExpanded = titleExpanded,
                            isRefreshing = isRefreshing,
                            cardPreviews = cardPreviews,
                            favKeys = favKeys,
                            activePreviewId = activePreviewId,
                            onToggleTitle = { titleExpanded = !titleExpanded },
                            onToggleFavorite = { library.toggleFavorite(film) },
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
                            titleExpanded = titleExpanded,
                            isRefreshing = isRefreshing,
                            cardPreviews = cardPreviews,
                            favKeys = favKeys,
                            activePreviewId = activePreviewId,
                            onToggleTitle = { titleExpanded = !titleExpanded },
                            onToggleFavorite = { library.toggleFavorite(film) },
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
                onDismiss = { showingDetailSite = false }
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
            onSeek = { playback.seek(it) }
        )
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun DetailContentScroll(
    film: Film,
    metadata: io.github.tanzhenglian.getav.android.model.FilmMetadata?,
    detailState: CatalogState,
    relatedFilms: List<Film>,
    finishedReadingRelated: Boolean,
    isFavorite: Boolean,
    titleExpanded: Boolean,
    isRefreshing: Boolean,
    cardPreviews: Boolean,
    favKeys: Set<String>,
    activePreviewId: String?,
    onToggleTitle: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleItemFavorite: (Film) -> Unit,
    onTogglePreview: (String?) -> Unit,
    onRefresh: () -> Unit,
    onOpenVerification: () -> Unit,
    onRetryDetail: () -> Unit,
    onOpenCollection: (CatalogLink) -> Unit,
    onOpenDetail: (Film) -> Unit,
    modifier: Modifier = Modifier
) {
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.background(Ink)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val columns = when {
                maxWidth >= 900.dp -> 4
                maxWidth >= 600.dp -> 3
                else -> 2
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(16.dp),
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
                            Surface(
                                color = InkCard,
                                shape = CircleShape,
                                modifier = Modifier
                                    .clip(CircleShape)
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
                                        text = if (isFavorite) "已收藏" else "收藏",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (isFavorite) Rose else Color.White
                                    )
                                }
                            }
                        }

                        // 可展开标题
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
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
                                OutlinedButton(onClick = onOpenVerification) {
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
                                    Text(
                                        text = "重试",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Rose,
                                        modifier = Modifier.clickable(onClick = onRetryDetail)
                                    )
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
                    )
                )
            }
        }
    }
}
