package io.github.tanzhenglian.getav.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tanzhenglian.getav.android.data.FilmLibrary
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.ui.components.CatalogContinuationFooter
import io.github.tanzhenglian.getav.android.ui.components.CatalogSurface
import io.github.tanzhenglian.getav.android.ui.components.FilmTile
import io.github.tanzhenglian.getav.android.ui.components.filmGridColumns
import io.github.tanzhenglian.getav.android.ui.components.homeFilmGridPadding
import io.github.tanzhenglian.getav.android.ui.components.TvSafePullToRefreshBox
import io.github.tanzhenglian.getav.android.ui.components.rememberIsTvDevice
import io.github.tanzhenglian.getav.android.ui.components.TvRetryButton
import io.github.tanzhenglian.getav.android.ui.components.tvActionFocus
import io.github.tanzhenglian.getav.android.ui.components.tvFocusHighlight
import io.github.tanzhenglian.getav.android.ui.theme.HomeTopTint
import io.github.tanzhenglian.getav.android.ui.theme.Ink
import io.github.tanzhenglian.getav.android.ui.theme.InkCard
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.web.CatalogSession
import io.github.tanzhenglian.getav.android.web.CatalogState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    catalog: CatalogSession,
    library: FilmLibrary,
    gridState: LazyGridState = rememberLazyGridState(),
    reselectNonce: Long,
    onConsumeReselect: () -> Unit,
    activePreviewId: String?,
    onTogglePreview: (String?) -> Unit,
    onOpenDetail: (Film) -> Unit
) {
    val state by catalog.state.collectAsState()
    val films by catalog.films.collectAsState()
    val previewFilms by catalog.previewFilms.collectAsState()
    val pendingHomeFilms by catalog.pendingHomeFilms.collectAsState()
    val pendingHomeNewCount by catalog.pendingHomeNewCount.collectAsState()
    val isVerificationPresented by catalog.isVerificationPresented.collectAsState()
    val isRetrying by catalog.isRetrying.collectAsState()
    val cardPreviews by library.cardPreviews.collectAsState()
    val favorites by library.favorites.collectAsState()
    val favKeys = remember(favorites) { favorites.map { it.libraryKey }.toSet() }

    val coroutineScope = rememberCoroutineScope()
    val isTv = rememberIsTvDevice()
    var lastManualRefreshMs by remember { mutableLongStateOf(0L) }
    var isPullRefreshing by remember { mutableStateOf(false) }

    val atTop by remember {
        derivedStateOf {
            gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset <= 10
        }
    }

    LaunchedEffect(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset) {
        catalog.deferHomeReplacement = gridState.firstVisibleItemIndex > 1 ||
            (gridState.firstVisibleItemIndex == 1 && gridState.firstVisibleItemScrollOffset > 120)
    }

    fun triggerManualRefresh() {
        val now = System.currentTimeMillis()
        if (now - lastManualRefreshMs < 600L) return
        lastManualRefreshMs = now
        coroutineScope.launch { gridState.animateScrollToItem(0) }
        catalog.deferHomeReplacement = false
        catalog.refresh()
    }

    LaunchedEffect(reselectNonce) {
        if (reselectNonce == 0L) return@LaunchedEffect
        onConsumeReselect()
        if (state == CatalogState.Website) {
            catalog.openSiteVerification()
        } else if (state == CatalogState.Ready && !atTop) {
            coroutineScope.launch { gridState.animateScrollToItem(0) }
        } else {
            triggerManualRefresh()
        }
    }

    DisposableEffect(catalog) {
        catalog.activate(owner = "home")
        onDispose {
            onTogglePreview(null)
            catalog.deactivate(owner = "home")
        }
    }

    val displayItems = catalog.displayFilms(films, previewFilms, state)

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Ink.copy(alpha = 0.94f),
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                ),
                title = {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = Color.White)) { append("Get") }
                            withStyle(SpanStyle(color = Rose)) { append("AV") }
                        },
                        fontSize = 23.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontStyle = FontStyle.Italic
                    )
                },
                actions = {
                    IconButton(
                        onClick = { triggerManualRefresh() },
                        modifier = Modifier.tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
                    ) {
                        if (state == CatalogState.Loading || isRetrying) {
                            CircularProgressIndicator(
                                color = Rose,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新推荐")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            CatalogSurface(catalog = catalog, library = library) {
                TvSafePullToRefreshBox(
                    isRefreshing = isPullRefreshing,
                    onRefresh = {
                        coroutineScope.launch {
                            isPullRefreshing = true
                            catalog.deferHomeReplacement = false
                            catalog.refreshAndWait()
                            isPullRefreshing = false
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(HomeTopTint, Ink)))
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val isLandscapeWide = maxWidth > maxHeight && maxWidth >= 600.dp
                        val columns = filmGridColumns(maxWidth, isTv)
                        val hero = if (isTv) null else displayItems.firstOrNull()
                        val gridItems = when {
                            isTv -> displayItems
                            displayItems.size > 1 -> displayItems.drop(1)
                            else -> emptyList()
                        }

                        LazyVerticalGrid(
                            columns = GridCells.Fixed(columns),
                            state = gridState,
                            contentPadding = homeFilmGridPadding,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "home_header") {
                                Text(
                                    text = displayItems.firstOrNull()?.group?.takeIf { it.isNotBlank() } ?: "大家正在看",
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }

                            if (displayItems.isNotEmpty()) {
                                if (hero != null) {
                                    item(span = { GridItemSpan(maxLineSpan) }, key = "hero_${hero.id}") {
                                        Box(
                                            modifier = Modifier.fillMaxWidth(),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            FilmTile(
                                                film = hero,
                                                featured = true,
                                                isPreviewing = activePreviewId == hero.id,
                                                previewsEnabled = cardPreviews,
                                                isFavorite = hero.libraryKey in favKeys,
                                                onOpenDetail = {
                                                    onTogglePreview(null)
                                                    onOpenDetail(it)
                                                },
                                                onTogglePreview = {
                                                    onTogglePreview(if (activePreviewId == hero.id) null else hero.id)
                                                },
                                                onToggleFavorite = { library.toggleFavorite(hero) },
                                                modifier = if (isLandscapeWide) {
                                                    Modifier.widthIn(max = 460.dp)
                                                } else {
                                                    Modifier.fillMaxWidth()
                                                }
                                            )
                                        }
                                    }
                                }

                                itemsIndexed(
                                    items = gridItems,
                                    key = { _, film -> film.id }
                                ) { index, film ->
                                    LaunchedEffect(index, gridItems.size) {
                                        catalog.preloadMoreIfNeeded(currentIndex = index, totalCount = gridItems.size)
                                    }
                                    FilmTile(
                                        film = film,
                                        featured = false,
                                        isPreviewing = activePreviewId == film.id,
                                        previewsEnabled = cardPreviews,
                                        isFavorite = film.libraryKey in favKeys,
                                        onOpenDetail = {
                                            onTogglePreview(null)
                                            onOpenDetail(it)
                                        },
                                        onTogglePreview = {
                                            onTogglePreview(if (activePreviewId == film.id) null else film.id)
                                        },
                                        onToggleFavorite = { library.toggleFavorite(film) }
                                    )
                                }
                            } else {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "home_empty") {
                                    Text(
                                        text = "站点暂无推荐影片",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 24.dp)
                                    )
                                }
                            }

                            item(span = { GridItemSpan(maxLineSpan) }, key = "home_continuation") {
                                CatalogContinuationFooter(catalog = catalog)
                            }
                        }
                    }

                    // 顶部悬浮状态胶囊
                    HomeStatusBanner(
                        pendingCount = if (pendingHomeFilms != null) pendingHomeNewCount else 0,
                        state = state,
                        hasDisplayFilms = displayItems.isNotEmpty(),
                        isVerificationPresented = isVerificationPresented,
                        onApplyPending = {
                            coroutineScope.launch { gridState.animateScrollToItem(0) }
                            catalog.deferHomeReplacement = false
                            catalog.applyPendingHomeUpdates()
                        },
                        onOpenVerification = { catalog.openSiteVerification() },
                        onRetry = { triggerManualRefresh() },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp, start = 16.dp, end = 16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeStatusBanner(
    pendingCount: Int,
    state: CatalogState,
    hasDisplayFilms: Boolean,
    isVerificationPresented: Boolean,
    onApplyPending: () -> Unit,
    onOpenVerification: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isTv = rememberIsTvDevice()
    val showPending = pendingCount > 0
    val showVerify = !showPending && state == CatalogState.Website && !isVerificationPresented && hasDisplayFilms
    val showError = !showPending && !showVerify && state is CatalogState.Error && hasDisplayFilms

    AnimatedVisibility(
        visible = showPending || showVerify || showError,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = modifier
    ) {
        Surface(
            color = InkCard.copy(alpha = 0.94f),
            shape = CircleShape,
            shadowElevation = 8.dp
        ) {
            when {
                showPending -> {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .tvActionFocus(CircleShape)
                            .clickable(onClick = onApplyPending)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = Rose,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "有 $pendingCount 部新推荐",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }
                showVerify -> {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "需要完成安全验证",
                            fontSize = 12.sp,
                            maxLines = 1,
                            color = Color.White
                        )
                        Text(
                            text = "前往验证",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Rose,
                            modifier = Modifier
                                .tvActionFocus()
                                .clickable(onClick = onOpenVerification)
                                .then(if (isTv) Modifier.padding(horizontal = 6.dp, vertical = 4.dp) else Modifier)
                        )
                    }
                }
                showError -> {
                    val msg = (state as CatalogState.Error).message
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = msg,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = Color.White,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            text = "站点验证",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier
                                .tvActionFocus()
                                .clickable(onClick = onOpenVerification)
                                .then(if (isTv) Modifier.padding(horizontal = 6.dp, vertical = 4.dp) else Modifier)
                        )
                        if (isTv) {
                            TvRetryButton(onClick = onRetry, text = "重试")
                        } else {
                            Text(
                                text = "重试",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Rose,
                                modifier = Modifier.clickable(onClick = onRetry)
                            )
                        }
                    }
                }
            }
        }
    }
}
