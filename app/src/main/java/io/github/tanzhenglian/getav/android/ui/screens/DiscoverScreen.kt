package io.github.tanzhenglian.getav.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import io.github.tanzhenglian.getav.android.ui.components.CoverImage
import io.github.tanzhenglian.getav.android.ui.components.EmptyStateView
import io.github.tanzhenglian.getav.android.ui.components.FilmTile
import io.github.tanzhenglian.getav.android.ui.components.ListingOptionsButton
import io.github.tanzhenglian.getav.android.ui.theme.Ink
import io.github.tanzhenglian.getav.android.ui.theme.InkCard
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.ui.theme.SubtleBorder
import io.github.tanzhenglian.getav.android.web.CatalogSession
import io.github.tanzhenglian.getav.android.web.CatalogState
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverScreen(
    catalog: CatalogSession,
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
    activePreviewId: String?,
    onTogglePreview: (String?) -> Unit,
    onBack: () -> Unit,
    onOpenDetail: (Film) -> Unit
) {
    val context = LocalContext.current
    val searchScript by library.searchScript.collectAsState()
    val resolvedUrls = remember(link.url, searchScript) {
        val activeUrl = Site.rewritingToActiveHost(link.url)
        SearchScriptHelper.collectionUrls(searchScript, activeUrl)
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
                    IconButton(onClick = onBack) {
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
            ListingResultsBody(
                catalog = catalog,
                library = library,
                gridState = gridState,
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
    activePreviewId: String?,
    onTogglePreview: (String?) -> Unit,
    onOpenDetail: (Film) -> Unit
) {
    val films by catalog.films.collectAsState()
    val cursor by catalog.cursor.collectAsState()
    val cardPreviews by library.cardPreviews.collectAsState()
    val favorites by library.favorites.collectAsState()
    val favKeys = remember(favorites) { favorites.map { it.libraryKey }.toSet() }

    CatalogSurface(catalog = catalog, library = library) {
        if (films.isEmpty() && cursor == null) {
            EmptyStateView(
                icon = Icons.Default.Search,
                title = "没有找到影片",
                description = "试试其他片名或番号。"
            )
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val columns = when {
                    maxWidth >= 900.dp -> 4
                    maxWidth >= 600.dp -> 3
                    else -> 2
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = gridState,
                    contentPadding = PaddingValues(16.dp),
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
    val actorGridState = rememberLazyGridState()
    val tagListState = rememberLazyListState()

    val visiblePage by remember(directory, page) {
        derivedStateOf {
            val ids = if (page == CatalogPage.ACTORS) {
                actorGridState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }
            } else {
                tagListState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }
            }
            catalog.visiblePage(ids)
        }
    }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink),
                navigationIcon = {
                    IconButton(onClick = onBack) {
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
                        icon = if (page == CatalogPage.ACTORS) Icons.Default.People else Icons.Default.LocalOffer,
                        title = "暂无${link.name}"
                    )
                } else if (page == CatalogPage.ACTORS) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 90.dp),
                        state = actorGridState,
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(items = directory, key = { _, item -> item.id }) { index, actor ->
                            LaunchedEffect(index, directory.size) {
                                catalog.preloadMoreIfNeeded(
                                    currentIndex = index,
                                    totalCount = directory.size,
                                    threshold = 16
                                )
                            }
                            ActorCard(
                                actor = actor,
                                onClick = { onOpenCollection(actor) }
                            )
                        }
                        item(span = { GridItemSpan(maxLineSpan) }, key = "actors_continuation") {
                            CatalogContinuationFooter(catalog = catalog)
                        }
                    }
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

@Composable
private fun ActorCard(
    actor: CatalogLink,
    onClick: () -> Unit
) {
    val initial = actor.name.trim().firstOrNull()?.toString()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(78.dp)
                .aspectRatio(1f)
                .clip(CircleShape)
                .background(
                    if (actor.portrait == null) Rose.copy(alpha = 0.16f)
                    else Color.White.copy(alpha = 0.10f)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (!actor.portrait.isNullOrEmpty()) {
                CoverImage(
                    url = actor.portrait,
                    modifier = Modifier.fillMaxSize(),
                    showFallbackIcon = false
                )
            } else if (!initial.isNullOrEmpty()) {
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
