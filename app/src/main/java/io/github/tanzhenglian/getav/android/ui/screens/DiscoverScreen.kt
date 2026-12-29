package io.github.tanzhenglian.getav.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tanzhenglian.getav.android.data.ActorDirectoryHelper
import io.github.tanzhenglian.getav.android.data.ActorLetterGroup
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
import io.github.tanzhenglian.getav.android.web.CatalogContinuationState
import io.github.tanzhenglian.getav.android.web.CatalogSession
import io.github.tanzhenglian.getav.android.web.CatalogState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.URLEncoder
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
    val continuation by catalog.continuation.collectAsState()
    val controls by catalog.controls.collectAsState()
    val searchScript by library.searchScript.collectAsState()
    val actorGridState = rememberLazyGridState()
    val tagListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    var actorQuery by remember(resolvedUrl, page) { mutableStateOf("") }
    var sortBySurname by remember(resolvedUrl, page) { mutableStateOf(true) }
    var scrubbingLetter by remember(resolvedUrl, page) { mutableStateOf<String?>(null) }
    var pendingJumpLetter by remember(resolvedUrl, page) { mutableStateOf<String?>(null) }
    var pendingLoadRemaining by remember(resolvedUrl, page) { mutableIntStateOf(0) }
    var jumpNotice by remember(resolvedUrl, page) { mutableStateOf<String?>(null) }

    fun cancelPendingJump(clearNotice: Boolean = true) {
        pendingJumpLetter = null
        pendingLoadRemaining = 0
        if (clearNotice) jumpNotice = null
    }

    // 仅在 directory 变更时构建一次拼音与简体索引，避免输入搜索词时逐字重跑 ICU Transliterator
    val indexedActors = remember(directory, page) {
        if (page != CatalogPage.ACTORS) emptyList()
        else ActorDirectoryHelper.buildIndex(directory)
    }

    val trimmedActorQuery = actorQuery.trim()
    val groupedActors = remember(indexedActors, trimmedActorQuery, sortBySurname, searchScript, page) {
        if (page != CatalogPage.ACTORS || !sortBySurname) emptyList()
        else ActorDirectoryHelper.filterAndGroupIndexed(
            indexed = indexedActors,
            query = trimmedActorQuery,
            searchScript = searchScript
        )
    }
    val filteredActorsDefaultOrder = remember(indexedActors, trimmedActorQuery, sortBySurname, searchScript, page) {
        if (page != CatalogPage.ACTORS || sortBySurname) emptyList()
        else ActorDirectoryHelper.filterIndexed(
            indexed = indexedActors,
            query = trimmedActorQuery,
            sortBySurname = false,
            searchScript = searchScript
        )
    }
    val matchedActorCount = if (sortBySurname) {
        groupedActors.sumOf { it.actors.size }
    } else {
        filteredActorsDefaultOrder.size
    }

    val letterHeaderIndices = remember(groupedActors) {
        val map = LinkedHashMap<String, Int>()
        var gridIndex = 0
        for (group in groupedActors) {
            map[group.letter] = gridIndex
            gridIndex += 1 + group.actors.size
        }
        map
    }

    val activeVisibleLetter by remember(letterHeaderIndices) {
        derivedStateOf {
            if (letterHeaderIndices.isEmpty()) return@derivedStateOf null
            val firstVisible = actorGridState.firstVisibleItemIndex
            var current: String? = null
            for ((letter, startIdx) in letterHeaderIndices) {
                if (startIdx <= firstVisible) current = letter else break
            }
            current ?: letterHeaderIndices.keys.firstOrNull()
        }
    }

    // 若点击了尚未加载到的姓氏字母，自动向后翻页最多 8 页，找到后立即滚动定位
    LaunchedEffect(pendingJumpLetter, directory.size, continuation, cursor, letterHeaderIndices) {
        val target = pendingJumpLetter ?: return@LaunchedEffect
        val foundIndex = letterHeaderIndices[target]
        if (foundIndex != null) {
            cancelPendingJump()
            actorGridState.animateScrollToItem(foundIndex)
            return@LaunchedEffect
        }
        if (cursor == null || pendingLoadRemaining <= 0) {
            cancelPendingJump(clearNotice = false)
            jumpNotice = "当前已加载的 ${directory.size} 位演员中暂未找到「$target」姓氏"
            return@LaunchedEffect
        }
        if (continuation == CatalogContinuationState.Idle) {
            pendingLoadRemaining--
            catalog.loadMore()
        } else if (continuation is CatalogContinuationState.Failed || continuation == CatalogContinuationState.Verify) {
            cancelPendingJump(clearNotice = false)
            jumpNotice = "自动加载中断，请稍后重试定位「$target」"
        }
    }

    LaunchedEffect(jumpNotice) {
        if (jumpNotice != null) {
            delay(3200L)
            jumpNotice = null
        }
    }

    fun jumpToLetter(letter: String, animated: Boolean, allowAutoLoad: Boolean) {
        jumpNotice = null
        val targetIdx = letterHeaderIndices[letter]
        if (targetIdx != null) {
            cancelPendingJump()
            coroutineScope.launch {
                if (animated) {
                    actorGridState.animateScrollToItem(targetIdx)
                } else {
                    actorGridState.scrollToItem(targetIdx)
                }
            }
        } else if (allowAutoLoad && trimmedActorQuery.isEmpty() && cursor != null) {
            pendingJumpLetter = letter
            pendingLoadRemaining = 8
        } else if (allowAutoLoad) {
            jumpNotice = "当前列表中暂无「$letter」姓氏演员"
        }
    }

    fun openRemoteActorSearch(keyword: String) {
        val clean = keyword.trim()
        if (clean.isEmpty()) return
        keyboard?.hide()
        val encoded = URLEncoder.encode(clean, Charsets.UTF_8.name()).replace("+", "%20")
        val searchUrl = "${Site.homeUrl.trimEnd('/')}/search?q=$encoded"
        onOpenCollection(CatalogLink(name = "搜索：$clean", url = searchUrl))
    }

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
                        onSort = {
                            cancelPendingJump()
                            catalog.sort(it)
                        },
                        onJump = {
                            cancelPendingJump()
                            catalog.jump(it)
                        }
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
                    ActorsDirectoryBody(
                        catalog = catalog,
                        totalLoadedCount = directory.size,
                        actorQuery = actorQuery,
                        trimmedActorQuery = trimmedActorQuery,
                        sortBySurname = sortBySurname,
                        groupedActors = groupedActors,
                        filteredActorsDefaultOrder = filteredActorsDefaultOrder,
                        matchedActorCount = matchedActorCount,
                        letterHeaderIndices = letterHeaderIndices,
                        activeVisibleLetter = activeVisibleLetter,
                        scrubbingLetter = scrubbingLetter,
                        pendingJumpLetter = pendingJumpLetter,
                        jumpNotice = jumpNotice,
                        hasMorePages = cursor != null,
                        actorGridState = actorGridState,
                        onQueryChange = {
                            actorQuery = it
                            cancelPendingJump()
                        },
                        onSearchDone = { keyboard?.hide() },
                        onSelectSortBySurname = { enable ->
                            if (sortBySurname != enable) {
                                sortBySurname = enable
                                cancelPendingJump()
                                coroutineScope.launch { actorGridState.scrollToItem(0) }
                            }
                        },
                        onCancelPendingJump = { cancelPendingJump() },
                        onTapLetter = { letter ->
                            scrubbingLetter = null
                            jumpToLetter(letter, animated = true, allowAutoLoad = true)
                        },
                        onDragLetter = { letter ->
                            scrubbingLetter = letter
                            jumpToLetter(letter, animated = false, allowAutoLoad = false)
                        },
                        onDragEnd = { lastLetter ->
                            scrubbingLetter = null
                            if (lastLetter != null && lastLetter !in letterHeaderIndices) {
                                jumpToLetter(lastLetter, animated = true, allowAutoLoad = true)
                            }
                        },
                        onOpenCollection = onOpenCollection,
                        onOpenRemoteSearch = ::openRemoteActorSearch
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

@Composable
private fun ActorSortChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Text(
        text = label,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) Rose else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) Rose.copy(alpha = 0.16f) else InkCard)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

@Composable
private fun ActorScrubBubble(
    letter: String?,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = letter != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black.copy(alpha = 0.78f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = letter.orEmpty(),
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                color = Rose
            )
        }
    }
}

private val ACTOR_ALPHABET_LETTERS: List<String> = ('A'..'Z').map { it.toString() } + "#"

@Composable
private fun ActorsDirectoryBody(
    catalog: CatalogSession,
    totalLoadedCount: Int,
    actorQuery: String,
    trimmedActorQuery: String,
    sortBySurname: Boolean,
    groupedActors: List<ActorLetterGroup>,
    filteredActorsDefaultOrder: List<CatalogLink>,
    matchedActorCount: Int,
    letterHeaderIndices: Map<String, Int>,
    activeVisibleLetter: String?,
    scrubbingLetter: String?,
    pendingJumpLetter: String?,
    jumpNotice: String?,
    hasMorePages: Boolean,
    actorGridState: LazyGridState,
    onQueryChange: (String) -> Unit,
    onSearchDone: () -> Unit,
    onSelectSortBySurname: (Boolean) -> Unit,
    onCancelPendingJump: () -> Unit,
    onTapLetter: (String) -> Unit,
    onDragLetter: (String) -> Unit,
    onDragEnd: (String?) -> Unit,
    onOpenCollection: (CatalogLink) -> Unit,
    onOpenRemoteSearch: (String) -> Unit
) {
    // 仅在「默认排序且未输入搜索词」时启用自动续载，避免搜索态死循环翻页或字母排序态重排顶跑视野
    val allowAutoPagination = !sortBySurname && trimmedActorQuery.isEmpty()

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = actorQuery,
            onValueChange = onQueryChange,
            singleLine = true,
            placeholder = { Text("搜索演员名字或首字母") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailingIcon = {
                if (actorQuery.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "清除搜索",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearchDone() }),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Rose,
                unfocusedBorderColor = SubtleBorder,
                focusedContainerColor = InkCard,
                unfocusedContainerColor = InkCard
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ActorSortChip(
                label = "按姓氏字母",
                selected = sortBySurname,
                onClick = { onSelectSortBySurname(true) }
            )
            ActorSortChip(
                label = "默认排序",
                selected = !sortBySurname,
                onClick = { onSelectSortBySurname(false) }
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = if (trimmedActorQuery.isEmpty()) {
                    "共 $totalLoadedCount 位"
                } else {
                    "命中 $matchedActorCount / $totalLoadedCount"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (pendingJumpLetter != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(InkCard)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    color = Rose,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "正在加载更多演员以定位「$pendingJumpLetter」…",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "取消",
                    style = MaterialTheme.typography.labelMedium,
                    color = Rose,
                    modifier = Modifier
                        .clickable(onClick = onCancelPendingJump)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        } else if (jumpNotice != null) {
            Text(
                text = jumpNotice,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFFFB74D),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        if (matchedActorCount == 0) {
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
                    modifier = Modifier.size(40.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "已加载的 $totalLoadedCount 位演员中暂无匹配",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (hasMorePages) {
                        "可继续加载下一页演员，或直接全站搜索该名字的相关影片。"
                    } else {
                        "试试其他关键词，或直接全站搜索该名字的相关影片。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (hasMorePages) {
                        TextButton(onClick = { catalog.loadMore() }) {
                            Text("加载更多演员", color = Rose)
                        }
                    }
                    if (trimmedActorQuery.isNotEmpty()) {
                        TextButton(onClick = { onOpenRemoteSearch(trimmedActorQuery) }) {
                            Text("全站搜「$trimmedActorQuery」影片", color = Rose)
                        }
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 90.dp),
                    state = actorGridState,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        top = 10.dp,
                        end = if (sortBySurname) 34.dp else 16.dp,
                        bottom = 16.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (sortBySurname) {
                        groupedActors.forEach { group ->
                            item(
                                span = { GridItemSpan(maxLineSpan) },
                                key = "letter_${group.letter}"
                            ) {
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
                                    HorizontalDivider(
                                        color = SubtleBorder,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${group.actors.size} 位",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            itemsIndexed(
                                items = group.actors,
                                key = { _, item -> item.id }
                            ) { _, actor ->
                                ActorCard(
                                    actor = actor,
                                    onClick = { onOpenCollection(actor) }
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = filteredActorsDefaultOrder,
                            key = { _, item -> item.id }
                        ) { index, actor ->
                            LaunchedEffect(index, matchedActorCount, allowAutoPagination) {
                                if (allowAutoPagination) {
                                    catalog.preloadMoreIfNeeded(
                                        currentIndex = index,
                                        totalCount = matchedActorCount,
                                        threshold = 16
                                    )
                                }
                            }
                            ActorCard(
                                actor = actor,
                                onClick = { onOpenCollection(actor) }
                            )
                        }
                    }

                    if (trimmedActorQuery.isNotEmpty()) {
                        item(
                            span = { GridItemSpan(maxLineSpan) },
                            key = "actors_remote_search_footer"
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                TextButton(onClick = { onOpenRemoteSearch(trimmedActorQuery) }) {
                                    Text("全站搜「$trimmedActorQuery」影片", color = Rose)
                                }
                            }
                        }
                    }

                    item(span = { GridItemSpan(maxLineSpan) }, key = "actors_continuation") {
                        if (allowAutoPagination) {
                            CatalogContinuationFooter(catalog = catalog)
                        } else {
                            ActorManualContinuationFooter(
                                catalog = catalog,
                                totalLoadedCount = totalLoadedCount
                            )
                        }
                    }
                }

                if (sortBySurname) {
                    ActorAlphabetRail(
                        availableLetters = letterHeaderIndices.keys,
                        activeLetter = scrubbingLetter ?: pendingJumpLetter ?: activeVisibleLetter,
                        onTapLetter = onTapLetter,
                        onDragLetter = onDragLetter,
                        onDragEnd = onDragEnd,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 2.dp, top = 4.dp, bottom = 4.dp)
                    )

                    ActorScrubBubble(
                        letter = scrubbingLetter,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }
        }
    }
}

@Composable
private fun ActorManualContinuationFooter(
    catalog: CatalogSession,
    totalLoadedCount: Int
) {
    val cursor by catalog.cursor.collectAsState()
    val continuation by catalog.continuation.collectAsState()
    val isRetrying by catalog.isRetrying.collectAsState()

    if (cursor == null) return

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        when (val state = continuation) {
            CatalogContinuationState.Idle -> {
                OutlinedButton(onClick = { catalog.loadMore() }) {
                    Text("加载更多演员（已加载 $totalLoadedCount 位）", color = Rose)
                }
            }
            CatalogContinuationState.Loading -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        color = Rose,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "正在载入更多演员",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            is CatalogContinuationState.Failed -> {
                if (isRetrying) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            color = Rose,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Text("正在重新连接", style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(onClick = { catalog.loadMore(retrying = true) }) {
                            Text("重试")
                        }
                    }
                }
            }
            CatalogContinuationState.Verify -> {
                OutlinedButton(onClick = { catalog.openSiteVerification() }) {
                    Text("完成站点验证以继续浏览")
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
    onDragEnd: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestOnTap by rememberUpdatedState(onTapLetter)
    val latestOnDrag by rememberUpdatedState(onDragLetter)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    var railHeightPx by remember { mutableIntStateOf(0) }
    var lastDraggedLetter by remember { mutableStateOf<String?>(null) }

    fun letterAtY(y: Float): String? {
        if (railHeightPx <= 0) return null
        val ratio = (y / railHeightPx.toFloat()).coerceIn(0f, 0.9999f)
        val idx = (ratio * ACTOR_ALPHABET_LETTERS.size).toInt()
            .coerceIn(0, ACTOR_ALPHABET_LETTERS.lastIndex)
        return ACTOR_ALPHABET_LETTERS[idx]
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
                        letterAtY(offset.y)?.let { latestOnTap(it) }
                    }
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            val letter = letterAtY(offset.y)
                            lastDraggedLetter = letter
                            if (letter != null) latestOnDrag(letter)
                        },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val letter = letterAtY(change.position.y)
                            if (letter != null && letter != lastDraggedLetter) {
                                lastDraggedLetter = letter
                                latestOnDrag(letter)
                            }
                        },
                        onDragEnd = {
                            val endLetter = lastDraggedLetter
                            lastDraggedLetter = null
                            latestOnDragEnd(endLetter)
                        },
                        onDragCancel = {
                            lastDraggedLetter = null
                            latestOnDragEnd(null)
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
