package io.github.tanzhenglian.getav.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import io.github.tanzhenglian.getav.android.data.ActorActiveFilter
import io.github.tanzhenglian.getav.android.data.ActorAgeFilter
import io.github.tanzhenglian.getav.android.data.ActorBustFilter
import io.github.tanzhenglian.getav.android.data.ActorDirectoryHelper
import io.github.tanzhenglian.getav.android.data.ActorFilterState
import io.github.tanzhenglian.getav.android.data.ActorGender
import io.github.tanzhenglian.getav.android.data.ActorHeightFilter
import io.github.tanzhenglian.getav.android.data.ActorLetterGroup
import io.github.tanzhenglian.getav.android.data.ActorSortMode
import io.github.tanzhenglian.getav.android.data.ActorsDirectoryStore
import io.github.tanzhenglian.getav.android.data.ActorsDirectoryUiState
import io.github.tanzhenglian.getav.android.data.CoverCache
import io.github.tanzhenglian.getav.android.data.FilmLibrary
import io.github.tanzhenglian.getav.android.data.Site
import io.github.tanzhenglian.getav.android.model.CatalogLink
import io.github.tanzhenglian.getav.android.model.CatalogPage
import io.github.tanzhenglian.getav.android.ui.components.ActiveFilterChipsRow
import io.github.tanzhenglian.getav.android.ui.components.CenteredVerificationOverlay
import io.github.tanzhenglian.getav.android.ui.components.EmptyStateView
import io.github.tanzhenglian.getav.android.ui.components.TvModalFocusRestoreEffect
import io.github.tanzhenglian.getav.android.ui.components.TvSafeModalSheet
import io.github.tanzhenglian.getav.android.ui.components.TvSafePullToRefreshBox
import io.github.tanzhenglian.getav.android.ui.components.rememberIsTvDevice
import io.github.tanzhenglian.getav.android.ui.components.TvRetryButton
import io.github.tanzhenglian.getav.android.ui.components.tvActionFocus
import io.github.tanzhenglian.getav.android.ui.components.tvFocusHighlight
import io.github.tanzhenglian.getav.android.ui.components.FilterOptionGroup
import io.github.tanzhenglian.getav.android.ui.components.FilterOptionPill
import io.github.tanzhenglian.getav.android.ui.components.FilterTriggerButton
import io.github.tanzhenglian.getav.android.ui.components.LoadErrorView
import io.github.tanzhenglian.getav.android.ui.components.LoadingView
import io.github.tanzhenglian.getav.android.ui.components.SortUnderlineTab
import io.github.tanzhenglian.getav.android.ui.components.WebViewContainer
import io.github.tanzhenglian.getav.android.ui.theme.Ink
import io.github.tanzhenglian.getav.android.ui.theme.InkCard
import io.github.tanzhenglian.getav.android.ui.theme.InkSurface
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.ui.theme.SubtleBorder
import io.github.tanzhenglian.getav.android.web.CatalogSession
import io.github.tanzhenglian.getav.android.web.CatalogState
import kotlinx.coroutines.launch
import java.net.URLEncoder

private val ACTOR_ALPHABET_LETTERS: List<String> = ('A'..'Z').map { it.toString() } + "#"

/**
 * 演员目录页（与 iOS `ActorsDirectoryView` 布局与交互对齐）：
 * 顶部可滚动折叠搜索栏 + 单行下划线排序栏（最热 / 作品最多 / 最新 / A-Z）+ 筛选按钮与半屏筛选面板 + 独立 A-Z 索引条与搜索覆盖层。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActorsDirectoryScreen(
    link: CatalogLink,
    library: FilmLibrary,
    onBack: () -> Unit,
    onOpenCollection: (CatalogLink) -> Unit
) {
    val context = LocalContext.current
    val isTv = rememberIsTvDevice()
    val coroutineScope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val filterTriggerFocusRequester = remember { FocusRequester() }

    val uiState by ActorsDirectoryStore.uiState.collectAsState()
    val searchScript by library.searchScript.collectAsState()
    val activeHost by Site.activeHostFlow.collectAsState()

    val resolvedUrl = remember(link.url, activeHost) { Site.rewritingToActiveHost(link.url) }
    val sessionCatalog = remember(resolvedUrl) {
        CatalogSession(
            context = context.applicationContext,
            url = resolvedUrl,
            page = CatalogPage.ACTORS,
            preferDirectWebView = true
        )
    }
    val sessionState by sessionCatalog.state.collectAsState()
    val hasSessionWebView by sessionCatalog.hasWebViewFlow.collectAsState()

    var searchQuery by remember { mutableStateOf(ActorsDirectoryStore.savedSearchQuery) }
    var searchFocused by remember { mutableStateOf(false) }
    var searchBarCollapsed by remember { mutableStateOf(false) }
    var showingFilterSheet by remember { mutableStateOf(false) }
    var pendingFocusRestore by remember { mutableStateOf<FocusRequester?>(null) }
    var showingVerification by remember { mutableStateOf(false) }
    var isPullRefreshing by remember { mutableStateOf(false) }
    var scrubbingLetter by remember { mutableStateOf<String?>(null) }

    TvModalFocusRestoreEffect(
        pendingTarget = pendingFocusRestore,
        isModalOpen = showingFilterSheet,
        onConsumed = { pendingFocusRestore = null }
    )

    val feedGridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = ActorsDirectoryStore.savedFeedScrollIndex,
        initialFirstVisibleItemScrollOffset = ActorsDirectoryStore.savedFeedScrollOffset
    )
    val alphabetGridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = ActorsDirectoryStore.savedAlphabetScrollIndex,
        initialFirstVisibleItemScrollOffset = ActorsDirectoryStore.savedAlphabetScrollOffset
    )
    val trimmedSearch = searchQuery.trim()
    val isSearching = trimmedSearch.isNotEmpty()

    // 滚动收起/展开搜索栏状态
    var scrollAccumulated by remember { mutableFloatStateOf(0f) }
    val searchCollapseConnection = remember(isSearching, searchFocused) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (isSearching || searchFocused) {
                    if (searchBarCollapsed) searchBarCollapsed = false
                    scrollAccumulated = 0f
                    return Offset.Zero
                }
                val dy = available.y
                if (dy < -1f) {
                    // 向下滑动内容（手指向上划）
                    if (scrollAccumulated > 0f) scrollAccumulated = 0f
                    scrollAccumulated += dy
                    if (scrollAccumulated <= -96f && !searchBarCollapsed) {
                        searchBarCollapsed = true
                        scrollAccumulated = 0f
                    }
                } else if (dy > 1f) {
                    // 向上滑动内容（手指向下划）
                    if (scrollAccumulated < 0f) scrollAccumulated = 0f
                    scrollAccumulated += dy
                    if (scrollAccumulated >= 72f && searchBarCollapsed) {
                        searchBarCollapsed = false
                        scrollAccumulated = 0f
                    }
                }
                return Offset.Zero
            }
        }
    }

    LaunchedEffect(Unit) {
        ActorsDirectoryStore.ensureInitialLoad()
    }

    DisposableEffect(sessionCatalog) {
        onDispose {
            ActorsDirectoryStore.detachSessionWebView()
            ActorsDirectoryStore.cancelPendingSessionWarmup()
            ActorsDirectoryStore.pauseAlphabetBackgroundSync()
            sessionCatalog.destroy()
        }
    }

    // 静默会话预热：仅在当前确实处于 warmingUpSession 状态时执行，避免返回演员页时因历史 nonce 重复预热
    LaunchedEffect(uiState.sessionWarmupNonce, uiState.warmingUpSession) {
        if (!uiState.warmingUpSession || uiState.sessionWarmupNonce <= 0L) return@LaunchedEffect
        ActorsDirectoryStore.detachSessionWebView()
        val isFresh = !sessionCatalog.hasWebView && sessionCatalog.state.value == CatalogState.Loading
        sessionCatalog.activate()
        if (!isFresh) {
            sessionCatalog.refresh()
        }
    }

    LaunchedEffect(sessionState) {
        when (val st = sessionState) {
            CatalogState.Ready -> {
                showingVerification = false
                if (sessionCatalog.hasWebView) {
                    ActorsDirectoryStore.attachSessionWebView(
                        webView = sessionCatalog.webView,
                        currentUrl = sessionCatalog.currentUrl ?: resolvedUrl,
                        forceReload = true
                    )
                }
            }
            CatalogState.Website -> {
                if (uiState.warmingUpSession || showingVerification) {
                    showingVerification = true
                }
            }
            is CatalogState.Error -> {
                if (uiState.warmingUpSession) {
                    sessionCatalog.deactivate()
                    ActorsDirectoryStore.failSessionWarmup(st.message)
                }
            }
            CatalogState.Loading -> Unit
        }
    }

    LaunchedEffect(searchQuery, searchScript, uiState.filters, activeHost) {
        ActorsDirectoryStore.savedSearchQuery = searchQuery
        ActorsDirectoryStore.updateSearch(searchQuery, searchScript)
        if (searchQuery.trim().isNotEmpty()) {
            searchBarCollapsed = false
        }
    }

    fun openCollectionPreservingState(target: CatalogLink) {
        ActorsDirectoryStore.savedSearchQuery = searchQuery
        ActorsDirectoryStore.saveFeedScrollPosition(
            feedGridState.firstVisibleItemIndex,
            feedGridState.firstVisibleItemScrollOffset
        )
        ActorsDirectoryStore.saveAlphabetScrollPosition(
            alphabetGridState.firstVisibleItemIndex,
            alphabetGridState.firstVisibleItemScrollOffset
        )
        onOpenCollection(target)
    }

    fun openSiteFilmSearch(keyword: String) {
        val clean = keyword.trim()
        if (clean.isEmpty()) return
        keyboard?.hide()
        val encoded = URLEncoder.encode(clean, Charsets.UTF_8.name()).replace("+", "%20")
        val url = "${Site.homeUrl.trimEnd('/')}/search?q=$encoded"
        openCollectionPreservingState(CatalogLink(name = "搜索：$clean", url = url))
    }

    fun openManualVerification() {
        sessionCatalog.activate()
        sessionCatalog.openSiteVerification()
        showingVerification = true
    }

    Box(modifier = Modifier.fillMaxSize().background(Ink)) {
        // 后台隐藏预热 WebView 置于不透明 Scaffold 之下，保持正常挂载与尺寸避免 Chromium 节流（验证弹窗展示时自动让位）
        if (hasSessionWebView && !showingVerification) {
            WebViewContainer(
                webView = sessionCatalog.webView,
                modifier = Modifier.fillMaxSize(),
                hideFromAccessibility = true
            )
        }

        Scaffold(
            containerColor = Ink,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink),
                    navigationIcon = {
                        IconButton(onClick = onBack, modifier = Modifier.tvActionFocus(CircleShape)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    title = {
                        Text(
                            text = link.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // 统一顶部区域：可折叠搜索框 + 单行下划线排序 Tab + 筛选按钮 + 已选筛选胶囊
                ActorsTopHeader(
                    searchQuery = searchQuery,
                    showSearchBar = !searchBarCollapsed || searchFocused || isSearching,
                    sortMode = uiState.sortMode,
                    filters = uiState.filters,
                    onSearchQueryChange = { searchQuery = it },
                    onSearchFocusChange = { focused ->
                        searchFocused = focused
                        if (focused) searchBarCollapsed = false
                    },
                    onSearchSubmit = {
                        keyboard?.hide()
                        ActorsDirectoryStore.updateSearch(searchQuery, searchScript)
                    },
                    onSelectSort = { mode ->
                        searchBarCollapsed = false
                        ActorsDirectoryStore.selectSort(mode)
                    },
                    onOpenFilterSheet = {
                        pendingFocusRestore = null
                        showingFilterSheet = true
                    },
                    onRemoveFilterChip = { id ->
                        ActorsDirectoryStore.applyFilters(uiState.filters.removingChip(id))
                    },
                    onClearFilters = {
                        ActorsDirectoryStore.applyFilters(ActorFilterState())
                    },
                    filterButtonModifier = Modifier.focusRequester(filterTriggerFocusRequester)
                )

                // 主内容区（搜索时以覆盖层展示搜索结果，底层浏览进度与滚动位原样保留）
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .nestedScroll(searchCollapseConnection)
                ) {
                    if (uiState.sortMode == ActorSortMode.ALPHABET) {
                        ActorAlphabetArea(
                            uiState = uiState,
                            gridState = alphabetGridState,
                            isPullRefreshing = isPullRefreshing,
                            scrubbingLetter = scrubbingLetter,
                            onPullRefresh = {
                                coroutineScope.launch {
                                    isPullRefreshing = true
                                    ActorsDirectoryStore.refreshCurrentMode()
                                    isPullRefreshing = false
                                }
                            },
                            onScrubLetterChange = { scrubbingLetter = it },
                            onApplyStagedUpdate = { ActorsDirectoryStore.applyStagedAlphabetUpdate() },
                            onResumeSync = { ActorsDirectoryStore.resumeIncompleteAlphabetSync() },
                            onRetry = {
                                ActorsDirectoryStore.detachSessionWebView()
                                ActorsDirectoryStore.reloadAfterVerificationOrDomainSwitch(force = true)
                            },
                            onVerifySite = ::openManualVerification,
                            onResetFilters = { ActorsDirectoryStore.applyFilters(ActorFilterState()) },
                            onOpenActor = ::openCollectionPreservingState
                        )
                    } else {
                        ActorStandardFeedArea(
                            uiState = uiState,
                            gridState = feedGridState,
                            isPullRefreshing = isPullRefreshing,
                            onPullRefresh = {
                                coroutineScope.launch {
                                    isPullRefreshing = true
                                    ActorsDirectoryStore.refreshCurrentMode()
                                    isPullRefreshing = false
                                }
                            },
                            onPreloadMore = { idx -> ActorsDirectoryStore.preloadMoreFeedIfNeeded(idx) },
                            onLoadMore = { ActorsDirectoryStore.loadMoreFeed() },
                            onRetry = {
                                ActorsDirectoryStore.detachSessionWebView()
                                ActorsDirectoryStore.reloadAfterVerificationOrDomainSwitch(force = true)
                            },
                            onVerifySite = ::openManualVerification,
                            onResetFilters = { ActorsDirectoryStore.applyFilters(ActorFilterState()) },
                            onOpenActor = ::openCollectionPreservingState
                        )
                    }

                    if (isSearching) {
                        val mergedResults = remember(
                            trimmedSearch,
                            searchScript,
                            uiState.searchServerActors,
                            uiState.feedActors,
                            uiState.alphabetActors,
                            uiState.filters
                        ) {
                            ActorsDirectoryStore.mergedSearchResults(trimmedSearch, searchScript)
                        }
                        ActorSearchResultsOverlay(
                            query = trimmedSearch,
                            uiState = uiState,
                            results = mergedResults,
                            localPoolCount = ActorsDirectoryStore.localSearchPool.size,
                            onPreloadMore = { idx, total ->
                                ActorsDirectoryStore.preloadMoreSearchIfNeeded(idx, total)
                            },
                            onLoadMore = { ActorsDirectoryStore.loadMoreSearch() },
                            onResetFiltersAndRetry = {
                                ActorsDirectoryStore.applyFilters(ActorFilterState())
                                ActorsDirectoryStore.updateSearch(trimmedSearch, searchScript)
                            },
                            onOpenActor = ::openCollectionPreservingState,
                            onOpenSiteSearch = { openSiteFilmSearch(trimmedSearch) }
                        )
                    }

                    IncrementalNoticeBanner(
                        notice = uiState.incrementalNotice,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp)
                    )
                }
            }
        }

        if (showingFilterSheet) {
            ActorFilterSheet(
                initialFilters = uiState.filters,
                onDismiss = {
                    if (isTv) {
                        pendingFocusRestore = filterTriggerFocusRequester
                    }
                    showingFilterSheet = false
                },
                onApply = { next ->
                    ActorsDirectoryStore.applyFilters(next)
                    pendingFocusRestore = null
                    showingFilterSheet = false
                }
            )
        }

        if (showingVerification) {
            CenteredVerificationOverlay(
                catalog = sessionCatalog,
                onDismiss = {
                    showingVerification = false
                    if (sessionState != CatalogState.Ready) {
                        ActorsDirectoryStore.failSessionWarmup("需要完成站点安全验证后才能加载演员列表")
                    }
                }
            )
        }
    }
}

@Composable
private fun IncrementalNoticeBanner(
    notice: String?,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = notice != null,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = modifier
    ) {
        Surface(
            color = InkCard.copy(alpha = 0.94f),
            shape = CircleShape,
            shadowElevation = 8.dp
        ) {
            Text(
                text = notice.orEmpty(),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
            )
        }
    }
}

@Composable
private fun ActorsTopHeader(
    searchQuery: String,
    showSearchBar: Boolean,
    sortMode: ActorSortMode,
    filters: ActorFilterState,
    onSearchQueryChange: (String) -> Unit,
    onSearchFocusChange: (Boolean) -> Unit,
    onSearchSubmit: () -> Unit,
    onSelectSort: (ActorSortMode) -> Unit,
    onOpenFilterSheet: () -> Unit,
    onRemoveFilterChip: (String) -> Unit,
    onClearFilters: () -> Unit,
    filterButtonModifier: Modifier = Modifier
) {
    val activeChips = remember(filters) { filters.activeChips() }

    Column(modifier = Modifier.fillMaxWidth()) {
        // 1. 可随滚动收起/展开的紧凑搜索框
        AnimatedVisibility(
            visible = showSearchBar,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Surface(
                color = InkCard,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "搜索演员名字或拼音",
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = TextStyle(
                                color = Color.White,
                                fontSize = 14.sp
                            ),
                            cursorBrush = SolidColor(Rose),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { onSearchFocusChange(it.isFocused) }
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "清除搜索",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .tvActionFocus(CircleShape)
                                .clickable { onSearchQueryChange("") }
                        )
                    }
                }
            }
        }

        // 2. 单行排序下划线 Tab 栏 + 右侧筛选按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ActorSortMode.entries.forEach { mode ->
                    SortUnderlineTab(
                        title = mode.title,
                        selected = sortMode == mode,
                        onClick = { onSelectSort(mode) }
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            FilterTriggerButton(
                activeCount = filters.activeFilterCount,
                onClick = onOpenFilterSheet,
                modifier = filterButtonModifier
            )
        }

        // 3. 已选筛选条件横向可移除胶囊
        if (activeChips.isNotEmpty()) {
            ActiveFilterChipsRow(
                chips = activeChips,
                onRemoveChip = onRemoveFilterChip,
                onClearAll = onClearFilters
            )
        }

        HorizontalDivider(color = SubtleBorder)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActorStandardFeedArea(
    uiState: ActorsDirectoryUiState,
    gridState: LazyGridState,
    isPullRefreshing: Boolean,
    onPullRefresh: () -> Unit,
    onPreloadMore: (Int) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onVerifySite: () -> Unit,
    onResetFilters: () -> Unit,
    onOpenActor: (CatalogLink) -> Unit
) {
    when {
        uiState.feedLoading && uiState.feedActors.isEmpty() -> {
            LoadingView(label = "正在读取演员列表")
        }
        uiState.feedError != null && uiState.feedActors.isEmpty() -> {
            val needsManualVerify = uiState.feedError.contains("站点验证") || uiState.feedError.contains("拒绝接口访问")
            LoadErrorView(
                message = uiState.feedError,
                onRetry = onRetry,
                onVerifySite = if (needsManualVerify) onVerifySite else null
            )
        }
        uiState.feedActors.isEmpty() -> {
            EmptyStateView(
                icon = Icons.Default.People,
                title = "没有符合条件的演员",
                description = "可以尝试放宽年龄、身高或活跃度筛选条件。",
                actionLabel = if (!uiState.filters.isDefault) "重置筛选" else null,
                onAction = if (!uiState.filters.isDefault) onResetFilters else null
            )
        }
        else -> {
            TvSafePullToRefreshBox(
                isRefreshing = isPullRefreshing,
                onRefresh = onPullRefresh,
                modifier = Modifier.fillMaxSize()
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 86.dp),
                    state = gridState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (uiState.feedTotal > 0) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "feed_summary") {
                            Text(
                                text = if (uiState.feedActors.size < uiState.feedTotal) {
                                    "已显示 ${uiState.feedActors.size} / 共 ${uiState.feedTotal} 位演员"
                                } else {
                                    "共 ${uiState.feedTotal} 位演员"
                                },
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    itemsIndexed(
                        items = uiState.feedActors,
                        key = { _, actor -> actor.id }
                    ) { index, actor ->
                        LaunchedEffect(index, uiState.feedActors.size) {
                            onPreloadMore(index)
                        }
                        ActorAvatarCard(actor = actor, onClick = { onOpenActor(actor) })
                    }

                    item(span = { GridItemSpan(maxLineSpan) }, key = "feed_footer") {
                        ActorLoadMoreFooter(
                            loadingMore = uiState.feedLoadingMore,
                            errorMessage = uiState.feedLoadMoreError,
                            hasMore = uiState.hasMoreFeedPages,
                            onLoadMore = onLoadMore
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActorAlphabetArea(
    uiState: ActorsDirectoryUiState,
    gridState: LazyGridState,
    isPullRefreshing: Boolean,
    scrubbingLetter: String?,
    onPullRefresh: () -> Unit,
    onScrubLetterChange: (String?) -> Unit,
    onApplyStagedUpdate: () -> Unit,
    onResumeSync: () -> Unit,
    onRetry: () -> Unit,
    onVerifySite: () -> Unit,
    onResetFilters: () -> Unit,
    onOpenActor: (CatalogLink) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    when {
        uiState.alphabetLoading && uiState.alphabetSections.isEmpty() -> {
            LoadingView(label = "正在建立 A-Z 姓氏索引")
        }
        uiState.alphabetError != null && uiState.alphabetSections.isEmpty() -> {
            val needsManualVerify = uiState.alphabetError.contains("站点验证") || uiState.alphabetError.contains("拒绝接口访问")
            LoadErrorView(
                message = uiState.alphabetError,
                onRetry = onRetry,
                onVerifySite = if (needsManualVerify) onVerifySite else null
            )
        }
        uiState.alphabetSections.isEmpty() -> {
            EmptyStateView(
                icon = Icons.Default.People,
                title = "没有符合条件的演员",
                description = "可以尝试放宽或重置当前筛选条件。",
                actionLabel = if (!uiState.filters.isDefault) "重置筛选" else null,
                onAction = if (!uiState.filters.isDefault) onResetFilters else null
            )
        }
        else -> {
            val letterHeaderIndices = remember(uiState.alphabetSections) {
                val map = LinkedHashMap<String, Int>()
                // 索引 0 为顶部状态条（alphabet_banner）
                var gridIndex = 1
                for (group in uiState.alphabetSections) {
                    map[group.letter] = gridIndex
                    gridIndex += 1 + group.actors.size
                }
                map
            }

            val activeVisibleLetter by remember(letterHeaderIndices) {
                derivedStateOf {
                    if (letterHeaderIndices.isEmpty()) return@derivedStateOf null
                    val firstVisible = gridState.firstVisibleItemIndex
                    var current: String? = null
                    for ((letter, startIdx) in letterHeaderIndices) {
                        if (startIdx <= firstVisible) current = letter else break
                    }
                    current ?: letterHeaderIndices.keys.firstOrNull()
                }
            }

            fun scrollToLetter(letter: String, animated: Boolean) {
                val idx = letterHeaderIndices[letter] ?: return
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                coroutineScope.launch {
                    if (animated) gridState.animateScrollToItem(idx)
                    else gridState.scrollToItem(idx)
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                TvSafePullToRefreshBox(
                    isRefreshing = isPullRefreshing,
                    onRefresh = onPullRefresh,
                    modifier = Modifier.fillMaxSize()
                ) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 86.dp),
                        state = gridState,
                        contentPadding = PaddingValues(start = 16.dp, top = 10.dp, end = 34.dp, bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "alphabet_banner") {
                            AlphabetIndexBanner(
                                uiState = uiState,
                                onApplyStagedUpdate = onApplyStagedUpdate,
                                onResumeSync = onResumeSync
                            )
                        }

                        uiState.alphabetSections.forEach { group: ActorLetterGroup ->
                            item(span = { GridItemSpan(maxLineSpan) }, key = "az_${group.letter}") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = group.letter,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Rose
                                    )
                                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.weight(1f))
                                    Text(
                                        text = "${group.actors.size} 位",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            itemsIndexed(
                                items = group.actors,
                                key = { _, actor -> "az_${group.letter}_${actor.id}" }
                            ) { _, actor ->
                                ActorAvatarCard(actor = actor, onClick = { onOpenActor(actor) })
                            }
                        }
                    }
                }

                ActorAlphabetRail(
                    availableLetters = letterHeaderIndices.keys,
                    activeLetter = scrubbingLetter ?: activeVisibleLetter,
                    onTapLetter = { letter ->
                        onScrubLetterChange(null)
                        scrollToLetter(letter, animated = true)
                    },
                    onDragLetter = { letter ->
                        onScrubLetterChange(letter)
                        scrollToLetter(letter, animated = false)
                    },
                    onDragEnd = { onScrubLetterChange(null) },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 2.dp, top = 4.dp, bottom = 4.dp)
                )

                AnimatedVisibility(
                    visible = scrubbingLetter != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.Black.copy(alpha = 0.80f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = scrubbingLetter.orEmpty(),
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Bold,
                            color = Rose
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlphabetIndexBanner(
    uiState: ActorsDirectoryUiState,
    onApplyStagedUpdate: () -> Unit,
    onResumeSync: () -> Unit
) {
    when {
        uiState.alphabetSyncing -> {
            val synced = maxOf(uiState.alphabetActors.size, uiState.alphabetPendingTotal)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    color = Rose,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "正在低速加载 $synced/${uiState.alphabetTotal}…",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
        uiState.alphabetPendingTotal > uiState.alphabetActors.size -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Rose.copy(alpha = 0.14f))
                    .tvActionFocus()
                    .clickable(onClick = onApplyStagedUpdate)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    tint = Rose,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = if (uiState.alphabetPendingIsComplete) {
                        "完整目录已就绪（共 ${uiState.alphabetPendingTotal} 位）· 点击更新"
                    } else {
                        "已加载部分目录（${uiState.alphabetPendingTotal}/${uiState.alphabetTotal} 位）· 点击更新"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Rose
                )
            }
        }
        uiState.alphabetTotal > 0 && !uiState.alphabetIsComplete -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .tvActionFocus()
                    .clickable(onClick = onResumeSync)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "已加载 ${uiState.alphabetActors.size}/${uiState.alphabetTotal} 位 · 防限流按需分批加载",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "加载更多",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Rose
                )
            }
        }
        uiState.alphabetTotal > 0 -> {
            Text(
                text = "共 ${uiState.alphabetActors.size} 位 · 按姓氏 A–Z 排序",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ActorSearchResultsOverlay(
    query: String,
    uiState: ActorsDirectoryUiState,
    results: List<CatalogLink>,
    localPoolCount: Int,
    onPreloadMore: (Int, Int) -> Unit,
    onLoadMore: () -> Unit,
    onResetFiltersAndRetry: () -> Unit,
    onOpenActor: (CatalogLink) -> Unit,
    onOpenSiteSearch: () -> Unit
) {
    val pureAscii = remember(query) { ActorDirectoryHelper.isPureAsciiQuery(query) }
    val localOnlyShortAscii = pureAscii && query.length <= 2
    val totalKnownActors = maxOf(uiState.alphabetTotal, uiState.feedTotal, localPoolCount)

    // 拦截搜索覆盖层的全部未消费点击与拖动事件，彻底防止触摸穿透到底层目录与右侧 A-Z 索引条
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        event.changes.forEach { change ->
                            if (!change.isConsumed) {
                                change.consume()
                            }
                        }
                    }
                }
            }
    ) {
        if (results.isEmpty() && !uiState.searchLoading) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "未找到「$query」",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                val emptyHint = when {
                    !uiState.searchError.isNullOrEmpty() -> uiState.searchError
                    localOnlyShortAscii && totalKnownActors > localPoolCount ->
                        "两字符拼音与首字母仅匹配已加载的 $localPoolCount/$totalKnownActors 位演员，输入中文可检索全库演员。"
                    localOnlyShortAscii ->
                        "两字符拼音与首字母仅匹配已加载的 $localPoolCount 位演员，输入中文可检索全库演员。"
                    else -> "试试更换关键词、简繁体或清空部分筛选条件。"
                }
                Text(
                    text = emptyHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onOpenSiteSearch,
                    modifier = Modifier.tvActionFocus(CircleShape),
                    colors = ButtonDefaults.buttonColors(containerColor = Rose, contentColor = Color.Black),
                    shape = CircleShape
                ) {
                    Text("全站搜索「$query」影片", fontWeight = FontWeight.SemiBold)
                }
                if (!uiState.filters.isDefault) {
                    Spacer(modifier = Modifier.height(8.dp))
                    if (rememberIsTvDevice()) {
                        TvRetryButton(onClick = onResetFiltersAndRetry, text = "清空筛选重试")
                    } else {
                        OutlinedButton(onClick = onResetFiltersAndRetry, shape = CircleShape) {
                            Text("清空筛选重试", color = Color.White)
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 86.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "search_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (uiState.searchLoading) {
                                CircularProgressIndicator(
                                    color = Rose,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            val statusText = when {
                                uiState.searchServerTotal != null && uiState.searchServerTotal > results.size ->
                                    "找到 ${uiState.searchServerTotal} 位相关演员（已显示 ${results.size} 位）"
                                results.isNotEmpty() ->
                                    "已找到 ${results.size} 位演员"
                                uiState.searchLoading ->
                                    "正在全库搜索「$query」…"
                                else -> ""
                            }
                            if (statusText.isNotEmpty()) {
                                Text(
                                    text = statusText,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (!uiState.searchError.isNullOrEmpty()) {
                            Text(
                                text = "全库搜索提示：${uiState.searchError}",
                                fontSize = 11.sp,
                                color = Rose
                            )
                        }
                        if (pureAscii) {
                            val scopeText = if (totalKnownActors > localPoolCount) {
                                "拼音与首字母仅匹配已加载的 $localPoolCount/$totalKnownActors 位，输入中文可检索全库演员。"
                            } else {
                                "拼音与首字母仅匹配已加载的 $localPoolCount 位，输入中文可检索全库演员。"
                            }
                            Text(
                                text = scopeText,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                            )
                        }
                    }
                }

                itemsIndexed(
                    items = results,
                    key = { _, actor -> "search_${actor.id}" }
                ) { index, actor ->
                    LaunchedEffect(index, results.size) {
                        onPreloadMore(index, results.size)
                    }
                    ActorAvatarCard(actor = actor, onClick = { onOpenActor(actor) })
                }

                item(span = { GridItemSpan(maxLineSpan) }, key = "search_footer") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        ActorLoadMoreFooter(
                            loadingMore = uiState.searchLoadingMore,
                            errorMessage = uiState.searchLoadMoreError,
                            hasMore = uiState.hasMoreSearchPages,
                            onLoadMore = onLoadMore
                        )
                        OutlinedButton(
                            onClick = onOpenSiteSearch,
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth().tvActionFocus(CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = Rose,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "全站搜索「$query」相关影片",
                                fontSize = 13.sp,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActorLoadMoreFooter(
    loadingMore: Boolean,
    errorMessage: String?,
    hasMore: Boolean,
    onLoadMore: () -> Unit
) {
    if (!loadingMore && errorMessage == null && !hasMore) return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        when {
            loadingMore -> {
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
                        text = "正在载入更多演员",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            errorMessage != null -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = errorMessage,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    if (rememberIsTvDevice()) {
                        TvRetryButton(onClick = onLoadMore, text = "重试")
                    } else {
                        OutlinedButton(onClick = onLoadMore, shape = CircleShape) {
                            Text("重试", color = Rose)
                        }
                    }
                }
            }
            hasMore -> {
                LaunchedEffect(Unit) { onLoadMore() }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ActorAvatarCard(
    actor: CatalogLink,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val initial = actor.name.trim().firstOrNull()?.toString()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .tvFocusHighlight(shape = RoundedCornerShape(12.dp), borderWidth = 2.dp, scaleOnFocus = 1.03f)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(78.dp)
                .aspectRatio(1f)
                .clip(CircleShape)
                .background(Rose.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            // 底层常驻玫红姓氏首字兜底，头像加载中或 404 时不会出现空白圆圈
            if (!initial.isNullOrEmpty()) {
                Text(
                    text = initial,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Rose
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(30.dp)
                )
            }
            if (!actor.portrait.isNullOrEmpty()) {
                val request = remember(actor.portrait) {
                    ImageRequest.Builder(context)
                        .data(actor.portrait)
                        .build()
                }
                AsyncImage(
                    model = request,
                    imageLoader = CoverCache.imageLoader,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Text(
            text = actor.name,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * 底部半屏筛选面板：完整承载 GetAV `/zh/stars` 的性别、活跃度、年龄、身高与胸围筛选。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ActorFilterSheet(
    initialFilters: ActorFilterState,
    onDismiss: () -> Unit,
    onApply: (ActorFilterState) -> Unit
) {
    var draft by remember(initialFilters) { mutableStateOf(initialFilters) }

    TvSafeModalSheet(
        onDismissRequest = onDismiss,
        containerColor = InkSurface,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { draft = ActorFilterState() },
                    enabled = !draft.isDefault,
                    modifier = Modifier.tvFocusHighlight(shape = RoundedCornerShape(8.dp), borderWidth = 2.dp)
                ) {
                    Text(
                        text = "重置",
                        color = if (!draft.isDefault) Rose else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    )
                }
                Text(
                    text = "筛选",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { onApply(draft.sanitized()) },
                    modifier = Modifier.tvFocusHighlight(shape = RoundedCornerShape(8.dp), borderWidth = 2.dp)
                ) {
                    Text("完成", color = Rose, fontWeight = FontWeight.SemiBold)
                }
            }

            HorizontalDivider(color = SubtleBorder)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                FilterOptionGroup(title = "性别") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ActorGender.entries.forEach { option ->
                            FilterOptionPill(
                                title = option.title,
                                selected = draft.gender == option,
                                onClick = {
                                    draft = if (option == ActorGender.MALE) {
                                        draft.copy(gender = option, bust = ActorBustFilter.ALL)
                                    } else {
                                        draft.copy(gender = option)
                                    }
                                }
                            )
                        }
                    }
                }

                FilterOptionGroup(title = "活跃度") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ActorActiveFilter.entries.forEach { option ->
                            FilterOptionPill(
                                title = option.title,
                                selected = draft.active == option,
                                onClick = { draft = draft.copy(active = option) }
                            )
                        }
                    }
                }

                FilterOptionGroup(title = "年龄") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ActorAgeFilter.entries.forEach { option ->
                            FilterOptionPill(
                                title = option.shortTitle,
                                selected = draft.age == option,
                                onClick = { draft = draft.copy(age = option) }
                            )
                        }
                    }
                }

                FilterOptionGroup(title = "身高（cm）") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ActorHeightFilter.entries.forEach { option ->
                            FilterOptionPill(
                                title = option.shortTitle,
                                selected = draft.height == option,
                                onClick = { draft = draft.copy(height = option) }
                            )
                        }
                    }
                }

                if (draft.gender == ActorGender.FEMALE) {
                    FilterOptionGroup(title = "胸围（cm）") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ActorBustFilter.entries.forEach { option ->
                                FilterOptionPill(
                                    title = option.shortTitle,
                                    selected = draft.bust == option,
                                    onClick = { draft = draft.copy(bust = option) }
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = SubtleBorder)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp)
            ) {
                Button(
                    onClick = {
                        onApply(draft.sanitized())
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Rose,
                        contentColor = Color.Black
                    ),
                    shape = CircleShape,
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusHighlight(shape = CircleShape, borderWidth = 2.5.dp, borderColor = Color.White)
                ) {
                    Text(
                        text = "查看结果",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun ActorAlphabetRail(
    availableLetters: Set<String>,
    activeLetter: String?,
    onTapLetter: (String) -> Unit,
    onDragLetter: (String) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latestOnTap by rememberUpdatedState(onTapLetter)
    val latestOnDrag by rememberUpdatedState(onDragLetter)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val latestAvailable by rememberUpdatedState(availableLetters)
    var railHeightPx by remember { mutableIntStateOf(0) }
    var lastDraggedLetter by remember { mutableStateOf<String?>(null) }

    fun availableLetterAtY(y: Float): String? {
        if (railHeightPx <= 0) return null
        val ratio = (y / railHeightPx.toFloat()).coerceIn(0f, 0.9999f)
        val idx = (ratio * ACTOR_ALPHABET_LETTERS.size).toInt()
            .coerceIn(0, ACTOR_ALPHABET_LETTERS.lastIndex)
        val letter = ACTOR_ALPHABET_LETTERS[idx]
        return letter.takeIf { it in latestAvailable }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxHeight(0.92f)
            .width(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.28f))
            .padding(vertical = 4.dp)
    ) {
        val slotHeightDp = maxHeight.value / ACTOR_ALPHABET_LETTERS.size.toFloat()
        val normalSp = (slotHeightDp * 0.68f).coerceIn(7f, 10.5f).sp
        val activeSp = (slotHeightDp * 0.76f).coerceIn(7.5f, 11.5f).sp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { railHeightPx = it.height }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        availableLetterAtY(offset.y)?.let { latestOnTap(it) }
                    }
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            val letter = availableLetterAtY(offset.y)
                            lastDraggedLetter = letter
                            if (letter != null) latestOnDrag(letter)
                        },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val letter = availableLetterAtY(change.position.y)
                            if (letter != null && letter != lastDraggedLetter) {
                                lastDraggedLetter = letter
                                latestOnDrag(letter)
                            }
                        },
                        onDragEnd = {
                            lastDraggedLetter = null
                            latestOnDragEnd()
                        },
                        onDragCancel = {
                            lastDraggedLetter = null
                            latestOnDragEnd()
                        }
                    )
                },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ACTOR_ALPHABET_LETTERS.forEach { letter ->
                val isActive = letter == activeLetter
                val isLoaded = letter in availableLetters
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = letter,
                        fontSize = if (isActive) activeSp else normalSp,
                        lineHeight = if (isActive) activeSp else normalSp,
                        maxLines = 1,
                        fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Medium,
                        color = when {
                            isActive -> Rose
                            isLoaded -> Color.White.copy(alpha = 0.88f)
                            else -> Color.White.copy(alpha = 0.28f)
                        },
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}
