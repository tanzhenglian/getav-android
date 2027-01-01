package io.github.tanzhenglian.getav.android.ui.screens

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.tanzhenglian.getav.android.data.FilmLibrary
import io.github.tanzhenglian.getav.android.data.SearchScriptHelper
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.ui.components.EmptyStateView
import io.github.tanzhenglian.getav.android.ui.components.FilmTile
import io.github.tanzhenglian.getav.android.ui.components.filmGridColumns
import io.github.tanzhenglian.getav.android.ui.components.homeFilmGridPadding
import io.github.tanzhenglian.getav.android.ui.components.ListingFilterContext
import io.github.tanzhenglian.getav.android.ui.components.ListingOptionsButton
import io.github.tanzhenglian.getav.android.ui.components.TvDialogTextButton
import io.github.tanzhenglian.getav.android.ui.components.TvModalFocusRestoreEffect
import io.github.tanzhenglian.getav.android.ui.components.TvSafeAlertDialog
import io.github.tanzhenglian.getav.android.ui.components.rememberIsTvDevice
import io.github.tanzhenglian.getav.android.ui.components.tvActionFocus
import io.github.tanzhenglian.getav.android.ui.components.tvFocusHighlight
import io.github.tanzhenglian.getav.android.ui.theme.Ink
import io.github.tanzhenglian.getav.android.ui.theme.InkCard
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.ui.theme.SubtleBorder
import io.github.tanzhenglian.getav.android.web.CatalogSession

data class SubmittedSearchState(
    val keyword: String,
    val session: CatalogSession
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    homeCatalog: CatalogSession,
    library: FilmLibrary,
    query: String,
    submitted: SubmittedSearchState?,
    activePreviewId: String?,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onTogglePreview: (String?) -> Unit,
    onOpenDetail: (Film) -> Unit
) {
    val isTv = rememberIsTvDevice()
    val keyboard = LocalSoftwareKeyboardController.current
    val clearHistoryFocusRequester = remember { FocusRequester() }
    val homeFilms by homeCatalog.films.collectAsState()
    val favorites by library.favorites.collectAsState()
    val history by library.history.collectAsState()
    val searchHistory by library.searchHistory.collectAsState()
    val searchScript by library.searchScript.collectAsState()
    val cardPreviews by library.cardPreviews.collectAsState()
    val favKeys = remember(favorites) { favorites.map { it.libraryKey }.toSet() }

    var confirmClear by remember { mutableStateOf(false) }
    var pendingFocusRestore by remember { mutableStateOf<FocusRequester?>(null) }
    val term = query.trim()

    TvModalFocusRestoreEffect(
        pendingTarget = pendingFocusRestore,
        isModalOpen = confirmClear,
        canFocusTarget = { searchHistory.isNotEmpty() && term.isEmpty() },
        onConsumed = { pendingFocusRestore = null }
    )

    val localMatches = remember(term, searchScript, homeFilms, favorites, history) {
        if (term.isEmpty()) emptyList()
        else {
            val allLocal = homeFilms + favorites + history.map { it.film }
            fun match(keyword: String): List<Film> {
                val seen = LinkedHashSet<String>()
                return allLocal.filter { film ->
                    (film.title.contains(keyword, ignoreCase = true) ||
                        film.code.contains(keyword, ignoreCase = true)) &&
                        seen.add(film.libraryKey)
                }
            }
            val (first, fallback) = SearchScriptHelper.terms(searchScript, term)
            val primary = match(first)
            if (primary.isEmpty() && fallback != null) match(fallback) else primary
        }
    }

    val activeResults = submitted?.takeIf { it.keyword == term }?.session
    val resultGridState = rememberLazyGridState()

    val controlsState = activeResults?.controls?.collectAsState()
    val resultsFilmsState = activeResults?.films?.collectAsState()
    val visiblePage by remember(activeResults, resultsFilmsState?.value) {
        derivedStateOf {
            if (activeResults == null) 1
            else {
                val ids = resultGridState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }
                activeResults.visiblePage(ids)
            }
        }
    }

    DisposableEffect(activeResults) {
        activeResults?.activate()
        onDispose {
            onTogglePreview(null)
            activeResults?.deactivate()
        }
    }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink),
                title = { Text("搜索", fontWeight = FontWeight.Bold) },
                actions = {
                    if (activeResults != null) {
                        val currentUrl by activeResults.currentListingUrl.collectAsState()
                        val hasFilterBar = ListingFilterContext.resolve(currentUrl) != null
                        ListingOptionsButton(
                            controls = controlsState?.value,
                            currentPage = visiblePage,
                            onSort = { activeResults.sort(it) },
                            onJump = { activeResults.jump(it) },
                            showSorts = !hasFilterBar
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                placeholder = { Text("片名或番号") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(modifier = Modifier.tvActionFocus(CircleShape), onClick = { onQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "清空")
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = InkCard,
                    unfocusedContainerColor = InkCard,
                    focusedBorderColor = Rose,
                    unfocusedBorderColor = SubtleBorder
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        keyboard?.hide()
                        onSubmitSearch(query)
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    term.isEmpty() -> {
                        if (searchHistory.isEmpty()) {
                            EmptyStateView(
                                icon = Icons.Default.Search,
                                title = "搜索影片",
                                description = "输入片名或番号搜索全站。"
                            )
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                item(key = "history_header") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "搜索历史",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = {
                                                pendingFocusRestore = null
                                                confirmClear = true
                                            },
                                            modifier = Modifier
                                                .focusRequester(clearHistoryFocusRequester)
                                                .tvFocusHighlight(shape = RoundedCornerShape(8.dp), borderWidth = 2.dp)
                                        ) {
                                            Text("清空", color = Rose)
                                        }
                                    }
                                }
                                items(items = searchHistory, key = { it }) { item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .tvFocusHighlight(shape = RoundedCornerShape(10.dp))
                                            .clickable {
                                                keyboard?.hide()
                                                onSubmitSearch(item)
                                            }
                                            .padding(horizontal = 8.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.History,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Text(
                                            text = item,
                                            style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = { library.removeSearch(item) },
                                            modifier = Modifier.size(32.dp).tvActionFocus(CircleShape)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.DeleteOutline,
                                                contentDescription = "删除",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    HorizontalDivider(color = SubtleBorder)
                                }
                            }
                        }
                    }
                    activeResults != null -> {
                        ListingResultsBody(
                            catalog = activeResults,
                            library = library,
                            gridState = resultGridState,
                            activePreviewId = activePreviewId,
                            onTogglePreview = onTogglePreview,
                            onOpenDetail = onOpenDetail
                        )
                    }
                    localMatches.isNotEmpty() -> {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val columns = filmGridColumns(maxWidth, isTv)
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(columns),
                                contentPadding = if (isTv) homeFilmGridPadding else PaddingValues(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "local_header") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "本机匹配",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(modifier = Modifier.tvActionFocus(), onClick = {
                                            keyboard?.hide()
                                            onSubmitSearch(term)
                                        }) {
                                            Text("搜索全站", color = Rose)
                                        }
                                    }
                                }
                                items(items = localMatches, key = { it.id }) { film ->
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
                            }
                        }
                    }
                    else -> {
                        EmptyStateView(
                            icon = Icons.Default.Search,
                            title = "搜索「$term」",
                            actionLabel = "搜索全站",
                            onAction = {
                                keyboard?.hide()
                                onSubmitSearch(term)
                            }
                        )
                    }
                }
            }
        }
    }

    if (confirmClear) {
        val dismissClearDialog = {
            if (isTv) {
                pendingFocusRestore = clearHistoryFocusRequester
            }
            confirmClear = false
        }
        TvSafeAlertDialog(
            onDismissRequest = dismissClearDialog,
            title = { Text("清空本机搜索历史？") },
            text = { Text("清空后将移除所有本机搜索记录。") },
            confirmButton = {
                TvDialogTextButton(
                    text = "清空搜索历史",
                    isDestructive = true,
                    onClick = {
                        pendingFocusRestore = null
                        library.clearSearchHistory()
                        confirmClear = false
                    }
                )
            },
            dismissButton = {
                TvDialogTextButton(text = "取消", onClick = dismissClearDialog)
            }
        )
    }
}
