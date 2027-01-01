package io.github.tanzhenglian.getav.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tanzhenglian.getav.android.data.FilmLibrary
import io.github.tanzhenglian.getav.android.data.SearchScriptHelper
import io.github.tanzhenglian.getav.android.data.Site
import io.github.tanzhenglian.getav.android.model.BrowseChannel
import io.github.tanzhenglian.getav.android.model.CatalogLink
import io.github.tanzhenglian.getav.android.model.CatalogPage
import io.github.tanzhenglian.getav.android.model.DiscoverNavigationHelper
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.model.NavigationGroup
import io.github.tanzhenglian.getav.android.ui.components.CatalogContinuationFooter
import io.github.tanzhenglian.getav.android.ui.components.CatalogSurface
import io.github.tanzhenglian.getav.android.ui.components.EmptyStateView
import io.github.tanzhenglian.getav.android.ui.components.FilmListingFilterBar
import io.github.tanzhenglian.getav.android.ui.components.FilmListingFilterSheet
import io.github.tanzhenglian.getav.android.ui.components.FilmListingFilterState
import io.github.tanzhenglian.getav.android.ui.components.FilmTile
import io.github.tanzhenglian.getav.android.ui.components.filmGridColumns
import io.github.tanzhenglian.getav.android.ui.components.homeFilmGridPadding
import io.github.tanzhenglian.getav.android.ui.components.ListingFilterContext
import io.github.tanzhenglian.getav.android.ui.components.ListingOptionsButton
import io.github.tanzhenglian.getav.android.ui.components.TvModalFocusRestoreEffect
import io.github.tanzhenglian.getav.android.ui.components.rememberIsTvDevice
import io.github.tanzhenglian.getav.android.ui.components.tvActionFocus
import io.github.tanzhenglian.getav.android.ui.components.tvFocusHighlight
import io.github.tanzhenglian.getav.android.ui.theme.Ink
import io.github.tanzhenglian.getav.android.ui.theme.InkCard
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.ui.theme.SubtleBorder
import io.github.tanzhenglian.getav.android.web.CatalogSession
import io.github.tanzhenglian.getav.android.web.CatalogState
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverScreen(
    catalog: CatalogSession,
    listState: LazyListState = rememberLazyListState(),
    onOpenCollection: (CatalogLink) -> Unit,
    onOpenDirectory: (CatalogLink, CatalogPage) -> Unit,
    onOpenVerification: () -> Unit
) {
    val navGroups by catalog.navigationGroups.collectAsState()
    val state by catalog.state.collectAsState()
    var expandedGroup by remember { mutableStateOf<String?>(null) }

    val displayedGroups = remember(navGroups) {
        DiscoverNavigationHelper.displayedNavigationGroups(navGroups)
    }

    DisposableEffect(catalog) {
        if (catalog.navigationGroups.value.isEmpty()) {
            catalog.activate(owner = "discover")
        }
        onDispose {
            catalog.deactivate(owner = "discover")
        }
    }

    fun openSmartLink(link: CatalogLink) {
        when {
            DiscoverNavigationHelper.isActorsDirectoryUrl(link.url) -> onOpenDirectory(link, CatalogPage.ACTORS)
            DiscoverNavigationHelper.isTagsDirectoryUrl(link.url) -> onOpenDirectory(link, CatalogPage.TAGS)
            else -> onOpenCollection(link)
        }
    }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink),
                title = { Text("发现", fontWeight = FontWeight.Bold) }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "sec_recent") {
                DiscoverSectionCard {
                    DiscoverRowItem(
                        icon = Icons.Default.History,
                        title = BrowseChannel.RECENT.title,
                        onClick = { onOpenCollection(catalog.link(BrowseChannel.RECENT)) }
                    )
                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(start = 48.dp))
                    DiscoverRowItem(
                        icon = Icons.Default.Whatshot,
                        title = BrowseChannel.HOT.title,
                        onClick = { onOpenCollection(catalog.link(BrowseChannel.HOT)) }
                    )
                }
            }

            item(key = "sec_library") {
                DiscoverSectionHeader("片库专区")
                Spacer(modifier = Modifier.height(6.dp))
                DiscoverSectionCard {
                    DiscoverRowItem(
                        icon = Icons.Default.PlayCircleOutline,
                        title = BrowseChannel.CENSORED.title,
                        onClick = { onOpenCollection(catalog.link(BrowseChannel.CENSORED)) }
                    )
                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(start = 48.dp))
                    DiscoverRowItem(
                        icon = Icons.Default.Visibility,
                        title = BrowseChannel.UNCENSORED.title,
                        onClick = { onOpenCollection(catalog.link(BrowseChannel.UNCENSORED)) }
                    )
                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(start = 48.dp))
                    DiscoverRowItem(
                        icon = Icons.Default.BarChart,
                        title = BrowseChannel.UNCENSORED_LEAK.title,
                        onClick = { onOpenCollection(catalog.link(BrowseChannel.UNCENSORED_LEAK)) }
                    )
                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(start = 48.dp))
                    DiscoverRowItem(
                        icon = Icons.Default.ClosedCaption,
                        title = BrowseChannel.SUBTITLE.title,
                        onClick = { onOpenCollection(catalog.link(BrowseChannel.SUBTITLE)) }
                    )
                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(start = 48.dp))
                    DiscoverRowItem(
                        icon = Icons.Default.CalendarMonth,
                        title = BrowseChannel.FOUR_K.title,
                        onClick = { onOpenCollection(catalog.link(BrowseChannel.FOUR_K)) }
                    )
                }
            }

            item(key = "sec_categories") {
                DiscoverSectionHeader("影片分类")
                Spacer(modifier = Modifier.height(6.dp))
                DiscoverSectionCard {
                    when {
                        displayedGroups.isNotEmpty() -> {
                            displayedGroups.forEachIndexed { idx, group ->
                                if (idx > 0) {
                                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(start = 48.dp))
                                }
                                if (group.children.isEmpty() && group.url != null) {
                                    DiscoverRowItem(
                                        icon = iconForNavigationGroup(group),
                                        title = group.name,
                                        onClick = { openSmartLink(CatalogLink(group.name, group.url)) }
                                    )
                                } else {
                                    val isExpanded = expandedGroup == group.id
                                    Column {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .tvFocusHighlight(shape = RoundedCornerShape(10.dp))
                                                .clickable {
                                                    expandedGroup = if (isExpanded) null else group.id
                                                }
                                                .padding(horizontal = 14.dp, vertical = 13.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = iconForNavigationGroup(group),
                                                contentDescription = null,
                                                tint = Rose,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(14.dp))
                                            Text(
                                                text = group.name,
                                                style = MaterialTheme.typography.bodyLarge,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Icon(
                                                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        AnimatedVisibility(visible = isExpanded) {
                                            Column {
                                                group.children.forEach { child ->
                                                    HorizontalDivider(
                                                        color = SubtleBorder,
                                                        modifier = Modifier.padding(start = 48.dp)
                                                    )
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .tvFocusHighlight(shape = RoundedCornerShape(10.dp))
                                                            .clickable { openSmartLink(child) }
                                                            .padding(start = 48.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = child.name,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        Icon(
                                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        state == CatalogState.Loading -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = Rose,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "正在读取站点分类",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                        state == CatalogState.Website -> {
                            DiscoverRowItem(
                                icon = Icons.Default.Security,
                                title = "前往首页完成站点验证以加载分类",
                                onClick = onOpenVerification
                            )
                        }
                        else -> {
                            Text(
                                text = "暂未读取到站点分类",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }
            }

            item(key = "sec_browse") {
                DiscoverSectionHeader("索引目录")
                Spacer(modifier = Modifier.height(6.dp))
                DiscoverSectionCard {
                    DiscoverRowItem(
                        icon = Icons.Default.People,
                        title = BrowseChannel.ACTORS.title,
                        onClick = { onOpenDirectory(catalog.link(BrowseChannel.ACTORS), CatalogPage.ACTORS) }
                    )
                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(start = 48.dp))
                    DiscoverRowItem(
                        icon = Icons.Default.LocalOffer,
                        title = BrowseChannel.TAGS.title,
                        onClick = { onOpenDirectory(catalog.link(BrowseChannel.TAGS), CatalogPage.TAGS) }
                    )
                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(start = 48.dp))
                    DiscoverRowItem(
                        icon = Icons.Default.Public,
                        title = BrowseChannel.STUDIOS.title,
                        onClick = { onOpenDirectory(catalog.link(BrowseChannel.STUDIOS), CatalogPage.TAGS) }
                    )
                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(start = 48.dp))
                    DiscoverRowItem(
                        icon = Icons.Default.GridView,
                        title = BrowseChannel.SERIES.title,
                        onClick = { onOpenDirectory(catalog.link(BrowseChannel.SERIES), CatalogPage.TAGS) }
                    )
                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(start = 48.dp))
                    DiscoverRowItem(
                        icon = Icons.Default.Search,
                        title = BrowseChannel.CODES.title,
                        onClick = { onOpenDirectory(catalog.link(BrowseChannel.CODES), CatalogPage.TAGS) }
                    )
                    HorizontalDivider(color = SubtleBorder, modifier = Modifier.padding(start = 48.dp))
                    DiscoverRowItem(
                        icon = Icons.Default.Person,
                        title = BrowseChannel.DIRECTORS.title,
                        onClick = { onOpenDirectory(catalog.link(BrowseChannel.DIRECTORS), CatalogPage.TAGS) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoverSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun DiscoverSectionCard(content: @Composable () -> Unit) {
    Surface(
        color = InkCard,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column { content() }
    }
}

@Composable
private fun DiscoverRowItem(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusHighlight(shape = RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Rose,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

private fun iconForNavigationGroup(group: NavigationGroup): ImageVector {
    val label = group.name.lowercase(Locale.ROOT)
    return when {
        label.contains("字幕") || label.contains("subtitle") -> Icons.Default.ClosedCaption
        label.contains("日本") || label.contains("jav") -> Icons.Default.PlayCircleOutline
        label.contains("素人") || label.contains("amateur") -> Icons.Default.Person
        label.contains("无码") || label.contains("無碼") || label.contains("uncensored") -> Icons.Default.Visibility
        label.contains("亚洲") || label.contains("亞洲") || label.contains("asia") -> Icons.Default.Public
        else -> Icons.Default.GridView
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteListingScreen(
    link: CatalogLink,
    library: FilmLibrary,
    initialAppliedFilter: FilmListingFilterState? = null,
    initialAppliedPage: Int? = null,
    onAppliedFilterChanged: ((FilmListingFilterState?) -> Unit)? = null,
    onAppliedPageChanged: ((Int?) -> Unit)? = null,
    activePreviewId: String?,
    onTogglePreview: (String?) -> Unit,
    onBack: () -> Unit,
    onOpenDetail: (Film) -> Unit
) {
    val context = LocalContext.current
    val searchScript by library.searchScript.collectAsState()
    val capturedInitialFilter = remember { initialAppliedFilter }
    val capturedInitialPage = remember { initialAppliedPage }
    val resolvedUrls = remember(link.url, searchScript, capturedInitialFilter, capturedInitialPage) {
        val activeUrl = Site.rewritingToActiveHost(link.url)
        val ctx = ListingFilterContext.resolve(activeUrl)
        val filteredUrl = if (capturedInitialFilter != null && ctx != null) {
            capturedInitialFilter.applying(activeUrl, ctx)
        } else {
            activeUrl
        }
        val pagedUrl = if (capturedInitialPage != null && capturedInitialPage > 1) {
            CatalogSession.withPageNumber(filteredUrl, capturedInitialPage) ?: filteredUrl
        } else {
            filteredUrl
        }
        if (pagedUrl != activeUrl) {
            pagedUrl to null
        } else {
            SearchScriptHelper.collectionUrls(searchScript, activeUrl)
        }
    }
    val catalog = remember(resolvedUrls) {
        CatalogSession(
            context = context.applicationContext,
            url = resolvedUrls.first,
            page = CatalogPage.LISTING,
            fallbackSearchUrl = resolvedUrls.second
        )
    }

    DisposableEffect(catalog) {
        catalog.activate()
        onDispose {
            onTogglePreview(null)
            catalog.destroy()
        }
    }

    val controls by catalog.controls.collectAsState()
    val films by catalog.films.collectAsState()
    val currentListingUrl by catalog.currentListingUrl.collectAsState()
    val hasFilterBar = remember(currentListingUrl) {
        ListingFilterContext.resolve(currentListingUrl) != null
    }
    val gridState = rememberLazyGridState()

    val visiblePage by remember(films) {
        derivedStateOf {
            val ids = gridState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }
            catalog.visiblePage(ids)
        }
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
                },
                actions = {
                    ListingOptionsButton(
                        controls = controls,
                        currentPage = visiblePage,
                        onSort = { option ->
                            catalog.sort(option)
                            onAppliedPageChanged?.invoke(null)
                        },
                        onJump = { pageNumber ->
                            if (catalog.jump(pageNumber)) {
                                onAppliedPageChanged?.invoke(pageNumber.takeIf { it > 1 })
                            }
                        },
                        showSorts = !hasFilterBar
                    )
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            ListingResultsBody(
                catalog = catalog,
                library = library,
                gridState = gridState,
                onAppliedFilterChanged = { nextFilter ->
                    val activeBase = Site.rewritingToActiveHost(link.url)
                    val ctx = ListingFilterContext.resolve(activeBase)
                    val isDefault = ctx == null || nextFilter.applying(activeBase, ctx) == activeBase
                    onAppliedFilterChanged?.invoke(if (isDefault) null else nextFilter)
                },
                activePreviewId = activePreviewId,
                onTogglePreview = onTogglePreview,
                onOpenDetail = onOpenDetail
            )
        }
    }
}

@Composable
fun ListingResultsBody(
    catalog: CatalogSession,
    library: FilmLibrary,
    gridState: LazyGridState = rememberLazyGridState(),
    onAppliedFilterChanged: ((FilmListingFilterState) -> Unit)? = null,
    activePreviewId: String?,
    onTogglePreview: (String?) -> Unit,
    onOpenDetail: (Film) -> Unit
) {
    val isTv = rememberIsTvDevice()
    val films by catalog.films.collectAsState()
    val cursor by catalog.cursor.collectAsState()
    val currentListingUrl by catalog.currentListingUrl.collectAsState()
    val cardPreviews by library.cardPreviews.collectAsState()
    val favorites by library.favorites.collectAsState()
    val favKeys = remember(favorites) { favorites.map { it.libraryKey }.toSet() }
    val coroutineScope = rememberCoroutineScope()
    val filterTriggerFocusRequester = remember { FocusRequester() }

    val filterContext = remember(currentListingUrl) {
        ListingFilterContext.resolve(currentListingUrl)
    }
    var filterState by remember(catalog) {
        mutableStateOf(
            if (filterContext != null) {
                FilmListingFilterState.parse(currentListingUrl, filterContext)
            } else {
                FilmListingFilterState()
            }
        )
    }
    var showingFilterSheet by remember(catalog) { mutableStateOf(false) }
    var pendingFocusRestore by remember(catalog) { mutableStateOf<FocusRequester?>(null) }

    TvModalFocusRestoreEffect(
        pendingTarget = pendingFocusRestore,
        isModalOpen = showingFilterSheet,
        canFocusTarget = { filterContext?.supportsFilters == true },
        onConsumed = { pendingFocusRestore = null }
    )

    LaunchedEffect(currentListingUrl, filterContext) {
        if (filterContext != null) {
            val parsed = FilmListingFilterState.parse(currentListingUrl, filterContext)
            if (parsed != filterState) {
                filterState = parsed
            }
        }
    }

    fun applyFilterState(next: FilmListingFilterState) {
        val ctx = filterContext ?: return
        filterState = next
        onAppliedFilterChanged?.invoke(next)
        val targetUrl = next.applying(currentListingUrl, ctx)
        coroutineScope.launch { gridState.scrollToItem(0) }
        catalog.applyListingUrl(targetUrl)
    }

    val activeFilterCount = filterContext?.let { filterState.activeFilterCount(it) } ?: 0

    Column(modifier = Modifier.fillMaxSize()) {
        if (filterContext != null) {
            FilmListingFilterBar(
                context = filterContext,
                state = filterState,
                onSelectSort = { sortValue ->
                    applyFilterState(filterState.copy(sort = sortValue))
                },
                onUpdateState = ::applyFilterState,
                onOpenFilterSheet = {
                    pendingFocusRestore = null
                    showingFilterSheet = true
                },
                filterButtonModifier = Modifier.focusRequester(filterTriggerFocusRequester)
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            CatalogSurface(catalog = catalog, library = library) {
                if (films.isEmpty() && cursor == null) {
                    EmptyStateView(
                        icon = Icons.Default.Search,
                        title = if (activeFilterCount > 0) "没有符合筛选条件的影片" else "没有找到影片",
                        description = if (activeFilterCount > 0) "可以调整或清空当前筛选条件。" else "试试其他片名或番号。",
                        actionLabel = if (activeFilterCount > 0) "重置筛选" else null,
                        onAction = if (activeFilterCount > 0) {
                            { applyFilterState(filterState.resetFilters()) }
                        } else null
                    )
                } else {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val columns = filmGridColumns(maxWidth, isTv)
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(columns),
                            state = gridState,
                            contentPadding = if (isTv) homeFilmGridPadding else PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(items = films, key = { _, f -> f.id }) { index, film ->
                                LaunchedEffect(index, films.size) {
                                    catalog.preloadMoreIfNeeded(currentIndex = index, totalCount = films.size)
                                }
                                FilmTile(
                                    film = film,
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
                            item(span = { GridItemSpan(maxLineSpan) }, key = "listing_continuation") {
                                CatalogContinuationFooter(catalog = catalog)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showingFilterSheet && filterContext != null) {
        FilmListingFilterSheet(
            context = filterContext,
            initialState = filterState,
            onDismiss = {
                if (isTv) {
                    pendingFocusRestore = filterTriggerFocusRequester
                }
                showingFilterSheet = false
            },
            onApply = { next ->
                applyFilterState(next)
                pendingFocusRestore = null
                showingFilterSheet = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DirectoryScreen(
    link: CatalogLink,
    page: CatalogPage,
    library: FilmLibrary,
    onBack: () -> Unit,
    onOpenCollection: (CatalogLink) -> Unit
) {
    val context = LocalContext.current
    val resolvedUrl = remember(link.url) { Site.rewritingToActiveHost(link.url) }
    val catalog = remember(resolvedUrl, page) {
        CatalogSession(
            context = context.applicationContext,
            url = resolvedUrl,
            page = page
        )
    }

    DisposableEffect(catalog) {
        catalog.activate()
        onDispose { catalog.destroy() }
    }

    val directory by catalog.directory.collectAsState()
    val cursor by catalog.cursor.collectAsState()
    val controls by catalog.controls.collectAsState()
    val tagListState = rememberLazyListState()

    val visiblePage by remember(directory) {
        derivedStateOf {
            val ids = tagListState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }
            catalog.visiblePage(ids)
        }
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
                },
                actions = {
                    ListingOptionsButton(
                        controls = controls,
                        currentPage = visiblePage,
                        onSort = { catalog.sort(it) },
                        onJump = { catalog.jump(it) }
                    )
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            CatalogSurface(
                catalog = catalog,
                library = library,
                loadingLabel = "正在读取${link.name}目录"
            ) {
                if (directory.isEmpty() && cursor == null) {
                    EmptyStateView(
                        icon = Icons.Default.LocalOffer,
                        title = "暂无${link.name}"
                    )
                } else {
                    LazyColumn(
                        state = tagListState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(items = directory, key = { _, item -> item.id }) { index, tag ->
                            LaunchedEffect(index, directory.size) {
                                catalog.preloadMoreIfNeeded(
                                    currentIndex = index,
                                    totalCount = directory.size,
                                    threshold = 12
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvActionFocus()
                                    .clickable { onOpenCollection(tag) }
                                    .padding(vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = tag.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            HorizontalDivider(color = SubtleBorder)
                        }
                        item(key = "tags_continuation") {
                            CatalogContinuationFooter(catalog = catalog)
                        }
                    }
                }
            }
        }
    }
}
