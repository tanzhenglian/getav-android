package io.github.tanzhenglian.getav.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.tanzhenglian.getav.android.data.ActorsDirectoryStore
import io.github.tanzhenglian.getav.android.data.DomainAutoSelector
import io.github.tanzhenglian.getav.android.data.FilmLibrary
import io.github.tanzhenglian.getav.android.data.SearchScriptHelper
import io.github.tanzhenglian.getav.android.data.Site
import io.github.tanzhenglian.getav.android.model.CatalogLink
import io.github.tanzhenglian.getav.android.model.CatalogPage
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.ui.components.FilmListingFilterState
import io.github.tanzhenglian.getav.android.ui.components.LocalTvModalOverlayController
import io.github.tanzhenglian.getav.android.ui.components.TvModalOverlayController
import io.github.tanzhenglian.getav.android.ui.components.WebViewContainer
import io.github.tanzhenglian.getav.android.ui.components.rememberIsTvDevice
import io.github.tanzhenglian.getav.android.ui.components.tvFocusHighlight
import io.github.tanzhenglian.getav.android.ui.theme.Ink
import io.github.tanzhenglian.getav.android.ui.theme.InkSurface
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.web.CatalogSession

private enum class AppTab(
    val title: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("首页", Icons.Filled.Home, Icons.Outlined.Home),
    DISCOVER("发现", Icons.Filled.Explore, Icons.Outlined.Explore),
    FAVORITES("收藏", Icons.Filled.Favorite, Icons.Outlined.FavoriteBorder),
    MINE("我的", Icons.Filled.Person, Icons.Outlined.Person),
    SEARCH("搜索", Icons.Filled.Search, Icons.Outlined.Search)
}

private sealed class AppRoute {
    data class Detail(val film: Film) : AppRoute()
    data class Collection(
        val link: CatalogLink,
        val routeId: Long = nextCollectionRouteId(),
        val appliedFilter: FilmListingFilterState? = null,
        val appliedPage: Int? = null,
        val preferFourColumnsOnTv: Boolean = false
    ) : AppRoute()
    data class Directory(val link: CatalogLink, val page: CatalogPage) : AppRoute()
    data object DomainSettings : AppRoute()
    data object OfflineDownloads : AppRoute()

    companion object {
        private var nextRouteSeq = 0L

        private fun nextCollectionRouteId(): Long {
            nextRouteSeq += 1L
            return nextRouteSeq
        }
    }
}

@Composable
fun GetAVAppRoot(
    homeCatalog: CatalogSession,
    library: FilmLibrary
) {
    val context = LocalContext.current
    val isTv = rememberIsTvDevice()
    val tvModalController = remember { TvModalOverlayController() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val activeHost by Site.activeHostFlow.collectAsState()
    val searchScript by library.searchScript.collectAsState()
    val homeVerificationPresented by homeCatalog.isVerificationPresented.collectAsState()

    var currentTab by remember { mutableStateOf(AppTab.HOME) }
    var homeReselectNonce by remember { mutableLongStateOf(0L) }
    var activePreviewId by remember { mutableStateOf<String?>(null) }
    var playerFullscreen by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    var submittedSearch by remember { mutableStateOf<SubmittedSearchState?>(null) }

    val homeStack = remember { mutableStateListOf<AppRoute>() }
    val discoverStack = remember { mutableStateListOf<AppRoute>() }
    val favoritesStack = remember { mutableStateListOf<AppRoute>() }
    val mineStack = remember { mutableStateListOf<AppRoute>() }
    val searchStack = remember { mutableStateListOf<AppRoute>() }
    val homeGridState = rememberLazyGridState()
    val discoverListState = rememberLazyListState()

    fun stackFor(tab: AppTab) = when (tab) {
        AppTab.HOME -> homeStack
        AppTab.DISCOVER -> discoverStack
        AppTab.FAVORITES -> favoritesStack
        AppTab.MINE -> mineStack
        AppTab.SEARCH -> searchStack
    }

    val currentStack = stackFor(currentTab)
    val topRoute = currentStack.lastOrNull()
    val showBottomBar = !(topRoute is AppRoute.Detail && playerFullscreen)

    LaunchedEffect(topRoute) {
        if (topRoute !is AppRoute.Detail) {
            playerFullscreen = false
        }
    }

    fun push(route: AppRoute) {
        activePreviewId = null
        currentStack.add(route)
    }

    fun updateCollectionFilter(routeId: Long, filter: FilmListingFilterState?) {
        val idx = currentStack.indexOfLast { it is AppRoute.Collection && it.routeId == routeId }
        if (idx >= 0) {
            val existing = currentStack[idx] as AppRoute.Collection
            if (existing.appliedFilter != filter || existing.appliedPage != null) {
                currentStack[idx] = existing.copy(appliedFilter = filter, appliedPage = null)
            }
        }
    }

    fun updateCollectionPage(routeId: Long, page: Int?) {
        val idx = currentStack.indexOfLast { it is AppRoute.Collection && it.routeId == routeId }
        if (idx >= 0) {
            val existing = currentStack[idx] as AppRoute.Collection
            val normalizedPage = page?.takeIf { it > 1 }
            if (existing.appliedPage != normalizedPage) {
                currentStack[idx] = existing.copy(appliedPage = normalizedPage)
            }
        }
    }

    fun pop() {
        activePreviewId = null
        if (currentStack.isNotEmpty()) {
            val removed = currentStack.removeAt(currentStack.lastIndex)
            if (removed is AppRoute.Directory && removed.page == CatalogPage.ACTORS) {
                ActorsDirectoryStore.clearViewSessionState()
            }
        }
    }

    fun popToRoot(tab: AppTab) {
        activePreviewId = null
        val stack = stackFor(tab)
        if (stack.any { it is AppRoute.Directory && it.page == CatalogPage.ACTORS }) {
            ActorsDirectoryStore.clearViewSessionState()
        }
        stack.clear()
    }

    fun performSearch(raw: String) {
        val keyword = raw.trim()
        if (keyword.isEmpty()) return
        searchQuery = keyword
        val (first, fallback) = SearchScriptHelper.terms(searchScript, keyword)
        submittedSearch?.session?.destroy()
        val session = CatalogSession(
            context = context.applicationContext,
            url = homeCatalog.searchUrl(first),
            page = CatalogPage.LISTING,
            fallbackSearchUrl = fallback?.let { homeCatalog.searchUrl(it) }
        )
        submittedSearch = SubmittedSearchState(keyword = keyword, session = session)
        library.recordSearch(keyword)
    }

    val canApplyStartupAutoSwitch by rememberUpdatedState(
        currentTab == AppTab.HOME && topRoute == null && submittedSearch == null
    )

    // 启动选址：仅在 AUTO 模式且用户尚未进入详情/搜索/二级页时测速并选择最快可用官方地址
    LaunchedEffect(Unit) {
        DomainAutoSelector.probeAtStartupIfAuto(canApplyNow = { canApplyStartupAutoSwitch })
    }

    // 切换主站域名时重建首页会话并清理其它 Tab 二级栈（保留“我的”页及域名设置页）
    LaunchedEffect(activeHost) {
        val targetHome = Site.homeUrl
        if (homeCatalog.entryUrl != targetHome) {
            submittedSearch?.session?.destroy()
            submittedSearch = null
            homeStack.clear()
            discoverStack.clear()
            favoritesStack.clear()
            searchStack.clear()
            ActorsDirectoryStore.handleDomainSwitch()
            homeCatalog.switchHomeDomain(targetHome)
        }
    }

    LaunchedEffect(searchQuery) {
        if (searchQuery.trim().isEmpty()) {
            submittedSearch?.session?.destroy()
            submittedSearch = null
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                activePreviewId = null
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        onDispose {
            submittedSearch?.session?.destroy()
        }
    }

    BackHandler(enabled = currentStack.isNotEmpty() || currentTab != AppTab.HOME) {
        if (currentStack.isNotEmpty()) {
            pop()
        } else {
            currentTab = AppTab.HOME
        }
    }

    CompositionLocalProvider(
        LocalTvModalOverlayController provides if (isTv) tvModalController else null
    ) {
    Box(modifier = Modifier.fillMaxSize().background(Ink)) {
        // 锚点首页 WebView 始终挂载于不透明背景之下；电视端压至 480dp×1dp，既避免整屏 1080p Chromium 图层常驻合成，又防止 1dp 宽度导致弹出验证页视觉视口异常放大
        if (!homeVerificationPresented) {
            WebViewContainer(
                webView = homeCatalog.webView,
                modifier = if (isTv) {
                    Modifier.size(width = 480.dp, height = 1.dp).alpha(0.01f)
                } else {
                    Modifier.fillMaxSize()
                },
                hideFromAccessibility = true
            )
        }

        Scaffold(
            containerColor = Ink,
            modifier = if (isTv && tvModalController.hasActiveModal) {
                Modifier.focusProperties {
                    canFocus = false
                    onEnter = { cancelFocusChange() }
                }
            } else {
                Modifier
            },
        bottomBar = {
            if (showBottomBar && !isTv) {
                NavigationBar(
                    containerColor = InkSurface,
                    contentColor = Color.White
                ) {
                    AppTab.entries.forEach { tab ->
                        val selected = currentTab == tab
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                activePreviewId = null
                                if (currentTab == tab) {
                                    if (currentStack.isNotEmpty()) {
                                        popToRoot(tab)
                                    } else if (tab == AppTab.HOME) {
                                        homeReselectNonce++
                                    }
                                } else {
                                    currentTab = tab
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.title
                                )
                            },
                            label = { Text(tab.title) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Rose,
                                selectedTextColor = Rose,
                                indicatorColor = Rose.copy(alpha = 0.16f),
                                unselectedIconColor = Color.White.copy(alpha = 0.65f),
                                unselectedTextColor = Color.White.copy(alpha = 0.65f)
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            if (isTv && showBottomBar) {
                NavigationRail(
                    containerColor = InkSurface,
                    contentColor = Color.White,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(vertical = 16.dp, horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    activePreviewId = null
                                    if (currentTab == tab) {
                                        if (currentStack.isNotEmpty()) {
                                            popToRoot(tab)
                                        } else if (tab == AppTab.HOME) {
                                            homeReselectNonce++
                                        }
                                    } else {
                                        currentTab = tab
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.title
                                    )
                                },
                                label = { Text(tab.title) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = Rose,
                                    selectedTextColor = Rose,
                                    indicatorColor = Rose.copy(alpha = 0.20f),
                                    unselectedIconColor = Color.White.copy(alpha = 0.72f),
                                    unselectedTextColor = Color.White.copy(alpha = 0.72f)
                                ),
                                modifier = Modifier.tvFocusHighlight(
                                    shape = RoundedCornerShape(12.dp),
                                    borderWidth = 2.dp
                                )
                            )
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                when (val route = topRoute) {
                is AppRoute.Detail -> {
                    key(route.film.id) {
                        FilmDetailScreen(
                            originalFilm = route.film,
                            library = library,
                            onBack = ::pop,
                            onOpenDetail = { push(AppRoute.Detail(it)) },
                            onOpenCollection = { push(AppRoute.Collection(it)) },
                            onFullscreenChange = { playerFullscreen = it }
                        )
                    }
                }
                is AppRoute.Collection -> {
                    key(route.routeId) {
                        RemoteListingScreen(
                            link = route.link,
                            library = library,
                            initialAppliedFilter = route.appliedFilter,
                            initialAppliedPage = route.appliedPage,
                            onAppliedFilterChanged = { updateCollectionFilter(route.routeId, it) },
                            onAppliedPageChanged = { updateCollectionPage(route.routeId, it) },
                            preferFourColumnsOnTv = route.preferFourColumnsOnTv,
                            activePreviewId = activePreviewId,
                            onTogglePreview = { activePreviewId = it },
                            onBack = ::pop,
                            onOpenDetail = { push(AppRoute.Detail(it)) }
                        )
                    }
                }
                is AppRoute.Directory -> {
                    key(route.link.id, route.page) {
                        if (route.page == CatalogPage.ACTORS) {
                            ActorsDirectoryScreen(
                                link = route.link,
                                library = library,
                                onBack = ::pop,
                                onOpenCollection = { push(AppRoute.Collection(it)) }
                            )
                        } else {
                            DirectoryScreen(
                                link = route.link,
                                page = route.page,
                                library = library,
                                onBack = ::pop,
                                onOpenCollection = { push(AppRoute.Collection(it)) }
                            )
                        }
                    }
                }
                AppRoute.DomainSettings -> {
                    DomainSettingsScreen(onBack = ::pop)
                }
                AppRoute.OfflineDownloads -> {
                    OfflineDownloadsScreen(
                        onBack = ::pop,
                        onOpenDetail = { push(AppRoute.Detail(it)) }
                    )
                }
                null -> {
                    when (currentTab) {
                        AppTab.HOME -> HomeScreen(
                            catalog = homeCatalog,
                            library = library,
                            gridState = homeGridState,
                            reselectNonce = homeReselectNonce,
                            onConsumeReselect = { homeReselectNonce = 0L },
                            activePreviewId = activePreviewId,
                            onTogglePreview = { activePreviewId = it },
                            onOpenDetail = { push(AppRoute.Detail(it)) }
                        )
                        AppTab.DISCOVER -> DiscoverScreen(
                            catalog = homeCatalog,
                            listState = discoverListState,
                            onOpenCollection = { push(AppRoute.Collection(it, preferFourColumnsOnTv = true)) },
                            onOpenDirectory = { link, page -> push(AppRoute.Directory(link, page)) },
                            onOpenVerification = {
                                currentTab = AppTab.HOME
                                homeCatalog.openSiteVerification()
                            }
                        )
                        AppTab.FAVORITES -> FavoritesScreen(
                            library = library,
                            activePreviewId = activePreviewId,
                            onTogglePreview = { activePreviewId = it },
                            onOpenDetail = { push(AppRoute.Detail(it)) }
                        )
                        AppTab.MINE -> MineScreen(
                            library = library,
                            onOpenDomainSettings = { push(AppRoute.DomainSettings) },
                            onOpenOfflineDownloads = { push(AppRoute.OfflineDownloads) },
                            onOpenDetail = { push(AppRoute.Detail(it)) }
                        )
                        AppTab.SEARCH -> SearchScreen(
                            homeCatalog = homeCatalog,
                            library = library,
                            query = searchQuery,
                            submitted = submittedSearch,
                            activePreviewId = activePreviewId,
                            onQueryChange = { searchQuery = it },
                            onSubmitSearch = ::performSearch,
                            onTogglePreview = { activePreviewId = it },
                            onOpenDetail = { push(AppRoute.Detail(it)) }
                        )
                    }
                }
            }
        }
        }
    }

        // 电视端主窗口顶层模态弹窗渲染层（规避小米电视澎湃 OS 4 独立 Dialog 窗口不交换帧缓冲区的问题）
        if (isTv && tvModalController.hasActiveModal) {
            tvModalController.activeEntries.forEach { (modalKey, modalContent) ->
                key(modalKey) {
                    modalContent()
                }
            }
        }
    }
    }
}
