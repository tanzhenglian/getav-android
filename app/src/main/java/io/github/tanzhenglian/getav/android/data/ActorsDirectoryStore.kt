package io.github.tanzhenglian.getav.android.data

import android.webkit.WebView
import io.github.tanzhenglian.getav.android.model.CatalogLink
import io.github.tanzhenglian.getav.android.model.SearchScript
import io.github.tanzhenglian.getav.android.web.SiteFetcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

data class ActorsDirectoryUiState(
    val sortMode: ActorSortMode = ActorSortMode.POPULAR,
    val filters: ActorFilterState = ActorFilterState(),
    // 常规浏览（最热 / 作品最多 / 最新）
    val feedActors: List<CatalogLink> = emptyList(),
    val feedTotal: Int = 0,
    val feedTotalPages: Int = 0,
    val feedPage: Int = 0,
    val feedLoading: Boolean = false,
    val feedLoadingMore: Boolean = false,
    val feedError: String? = null,
    val feedLoadMoreError: String? = null,
    // A-Z 独立模式
    val alphabetActors: List<CatalogLink> = emptyList(),
    val alphabetSections: List<ActorLetterGroup> = emptyList(),
    val alphabetTotal: Int = 0,
    val alphabetTotalPages: Int = 0,
    val alphabetLoadedPages: Int = 0,
    val alphabetIsComplete: Boolean = false,
    val alphabetLoading: Boolean = false,
    val alphabetSyncing: Boolean = false,
    val alphabetError: String? = null,
    val alphabetPendingTotal: Int = 0,
    val alphabetPendingIsComplete: Boolean = false,
    // 搜索独立状态
    val searchServerActors: List<CatalogLink> = emptyList(),
    val searchServerTotal: Int? = null,
    val searchPage: Int = 0,
    val searchTotalPages: Int = 0,
    val searchLoading: Boolean = false,
    val searchLoadingMore: Boolean = false,
    val searchError: String? = null,
    val searchLoadMoreError: String? = null,
    // 会话预热与提示
    val sessionWarmupNonce: Long = 0L,
    val warmingUpSession: Boolean = false,
    val incrementalNotice: String? = null
) {
    val hasMoreFeedPages: Boolean
        get() = feedPage > 0 && feedPage < feedTotalPages

    val hasMoreSearchPages: Boolean
        get() = searchPage > 0 && searchPage < searchTotalPages
}

private enum class PendingSessionSlot {
    FEED,
    ALPHABET,
    SEARCH
}

private sealed class PendingSessionAction(val slot: PendingSessionSlot) {
    data object InitialFeed : PendingSessionAction(PendingSessionSlot.FEED)
    data object LoadMoreFeed : PendingSessionAction(PendingSessionSlot.FEED)
    data object IncrementalFeed : PendingSessionAction(PendingSessionSlot.FEED)
    data object InitialAlphabet : PendingSessionAction(PendingSessionSlot.ALPHABET)
    data object ResumeAlphabet : PendingSessionAction(PendingSessionSlot.ALPHABET)
    data object IncrementalAlphabet : PendingSessionAction(PendingSessionSlot.ALPHABET)
    data class InitialSearch(val query: String, val script: SearchScript) : PendingSessionAction(PendingSessionSlot.SEARCH)
    data object LoadMoreSearch : PendingSessionAction(PendingSessionSlot.SEARCH)
}

private data class BatchPageFetchResult(
    val pages: Map<Int, StarsApiClient.PageResult>,
    val needsWebSession: Boolean
)

/**
 * 演员目录数据与状态管理：多视图本地持久化缓存 + 内存复用 + 12 小时静默增量刷新 + A-Z 分批同步。
 */
object ActorsDirectoryStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(ActorsDirectoryUiState())
    val uiState: StateFlow<ActorsDirectoryUiState> = _uiState.asStateFlow()

    private var sessionWebViewRef: WeakReference<WebView>? = null
    private var sessionWebViewUrl: String? = null
    private val pendingSessionActions = LinkedHashMap<PendingSessionSlot, PendingSessionAction>()

    private var feedJob: Job? = null
    private var feedMoreJob: Job? = null
    private var feedIncrementalJob: Job? = null
    private var alphabetJob: Job? = null
    private var alphabetIncrementalJob: Job? = null
    private var searchJob: Job? = null
    private var searchMoreJob: Job? = null
    private var noticeJob: Job? = null

    private var feedGeneration = 0L
    private var alphabetGeneration = 0L
    private var searchGeneration = 0L

    private var loadedFeedKey: String? = null
    private var loadedFeedHost: String? = null
    private var feedItems: List<ActorDirectoryCache.Item> = emptyList()
    private var feedLastCheckedAtMs: Long? = null

    private var loadedAlphabetKey: String? = null
    private var loadedAlphabetHost: String? = null
    private var alphabetItems: List<ActorDirectoryCache.Item> = emptyList()
    private var alphabetLastCheckedAtMs: Long? = null
    private val alphabetLoadedPageSet = LinkedHashSet<Int>()
    private val alphabetPageMap = LinkedHashMap<Int, StarsApiClient.PageResult>()
    private var stagedAlphabetActors: List<CatalogLink> = emptyList()
    private var stagedAlphabetSections: List<ActorLetterGroup> = emptyList()
    private var stagedAlphabetCacheItems: List<ActorDirectoryCache.Item> = emptyList()

    private var searchServerQuery: String = ""
    private var searchServerFilterKey: String = ""
    private var searchActiveTerm: String = ""

    private var cachedLocalPoolRef: List<CatalogLink> = emptyList()
    private var cachedLocalIndexed: List<IndexedActor> = emptyList()

    private val preferredWebView: WebView?
        get() = sessionWebViewRef?.get()

    val localSearchPool: List<CatalogLink>
        get() {
            val s = _uiState.value
            return if (s.alphabetActors.size > s.feedActors.size) s.alphabetActors else s.feedActors
        }

    private fun feedCacheKey(sort: ActorSortMode, filters: ActorFilterState): String {
        return "${sort.apiSortValue}|${filters.cacheKey}"
    }

    private fun alphabetCacheKey(filters: ActorFilterState): String {
        return "alphabet|${filters.cacheKey}"
    }

    fun mergedSearchResults(query: String, searchScript: SearchScript): List<CatalogLink> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val pool = localSearchPool
        if (pool !== cachedLocalPoolRef) {
            cachedLocalPoolRef = pool
            cachedLocalIndexed = ActorDirectoryHelper.buildIndex(pool)
        }
        val localHits = ActorDirectoryHelper.filterIndexed(
            indexed = cachedLocalIndexed,
            query = trimmed,
            sortBySurname = false,
            searchScript = searchScript
        )
        val s = _uiState.value
        val includeServer = searchServerQuery == trimmed && searchServerFilterKey == s.filters.cacheKey
        val seen = LinkedHashSet<String>()
        val combined = ArrayList<CatalogLink>((if (includeServer) s.searchServerActors.size else 0) + localHits.size)
        if (includeServer) {
            for (actor in s.searchServerActors) {
                if (seen.add(actor.url)) combined.add(actor)
            }
        }
        for (actor in localHits) {
            if (seen.add(actor.url)) combined.add(actor)
        }
        return combined
    }

    fun ensureInitialLoad() {
        if (_uiState.value.sortMode == ActorSortMode.ALPHABET) {
            ensureAlphabetLoaded(forceNetwork = false)
        } else {
            ensureFeedLoaded(forceNetwork = false)
        }
    }

    fun selectSort(mode: ActorSortMode) {
        if (_uiState.value.sortMode == mode) return
        if (mode == ActorSortMode.ALPHABET) {
            pendingSessionActions.remove(PendingSessionSlot.FEED)
        } else {
            pendingSessionActions.remove(PendingSessionSlot.ALPHABET)
        }
        _uiState.update { it.copy(sortMode = mode) }
        if (mode == ActorSortMode.ALPHABET) {
            if (stagedAlphabetActors.size > _uiState.value.alphabetActors.size && stagedAlphabetSections.isNotEmpty()) {
                applyStagedAlphabetUpdate()
            } else {
                ensureAlphabetLoaded(forceNetwork = false)
            }
        } else {
            pauseAlphabetBackgroundSync()
            ensureFeedLoaded(forceNetwork = false)
        }
    }

    fun applyFilters(next: ActorFilterState) {
        val sanitized = next.sanitized()
        if (sanitized == _uiState.value.filters) return
        _uiState.update { it.copy(filters = sanitized) }
        resetFeedState()
        resetAlphabetState()
        resetSearchState()
        if (_uiState.value.sortMode == ActorSortMode.ALPHABET) {
            ensureAlphabetLoaded(forceNetwork = false)
        } else {
            ensureFeedLoaded(forceNetwork = false)
        }
    }

    fun attachSessionWebView(webView: WebView, currentUrl: String?, forceReload: Boolean = true) {
        sessionWebViewRef = WeakReference(webView)
        sessionWebViewUrl = currentUrl
        SiteFetcher.registerIfNeeded(webView, currentUrl)
        _uiState.update { it.copy(warmingUpSession = false) }
        val actions = LinkedHashMap(pendingSessionActions)
        pendingSessionActions.clear()

        if (actions.isEmpty()) {
            val s = _uiState.value
            if (s.sortMode == ActorSortMode.ALPHABET) {
                if (forceReload && s.alphabetActors.isEmpty()) {
                    ensureAlphabetLoaded(forceNetwork = true, retriedAfterWarmup = true)
                }
            } else if (forceReload && s.feedActors.isEmpty()) {
                ensureFeedLoaded(forceNetwork = true, retriedAfterWarmup = true)
            }
            return
        }

        val currentSort = _uiState.value.sortMode
        for (slot in listOf(PendingSessionSlot.FEED, PendingSessionSlot.ALPHABET, PendingSessionSlot.SEARCH)) {
            when (val action = actions[slot]) {
                null -> Unit
                PendingSessionAction.LoadMoreFeed -> {
                    if (currentSort != ActorSortMode.ALPHABET) {
                        _uiState.update { it.copy(feedLoadMoreError = null) }
                        loadMoreFeed(retriedAfterWarmup = true)
                    }
                }
                PendingSessionAction.IncrementalFeed -> {
                    if (currentSort != ActorSortMode.ALPHABET) {
                        feedIncrementalJob?.cancel()
                        feedIncrementalJob = scope.launch {
                            performIncrementalFeedCheck(silent = false, retriedAfterWarmup = true)
                        }
                    }
                }
                PendingSessionAction.ResumeAlphabet, PendingSessionAction.InitialAlphabet -> {
                    if (currentSort == ActorSortMode.ALPHABET) {
                        ensureAlphabetLoaded(forceNetwork = true, retriedAfterWarmup = true)
                    }
                }
                PendingSessionAction.IncrementalAlphabet -> {
                    if (currentSort == ActorSortMode.ALPHABET) {
                        alphabetIncrementalJob?.cancel()
                        alphabetIncrementalJob = scope.launch {
                            performIncrementalAlphabetCheck(silent = false, retriedAfterWarmup = true)
                        }
                    }
                }
                is PendingSessionAction.InitialSearch -> {
                    if (searchServerQuery == action.query) {
                        updateSearch(action.query, action.script, retriedAfterWarmup = true)
                    }
                }
                PendingSessionAction.LoadMoreSearch -> {
                    _uiState.update { it.copy(searchLoadMoreError = null) }
                    loadMoreSearch(retriedAfterWarmup = true)
                }
                PendingSessionAction.InitialFeed -> {
                    if (currentSort != ActorSortMode.ALPHABET) {
                        ensureFeedLoaded(forceNetwork = true, retriedAfterWarmup = true)
                    }
                }
            }
        }
    }

    fun detachSessionWebView() {
        sessionWebViewRef = null
        sessionWebViewUrl = null
    }

    fun cancelPendingSessionWarmup() {
        if (!_uiState.value.warmingUpSession && pendingSessionActions.isEmpty()) return
        val cancelledSlots = pendingSessionActions.keys.toSet()
        pendingSessionActions.clear()
        _uiState.update { s ->
            var next = s.copy(warmingUpSession = false)
            if (PendingSessionSlot.FEED in cancelledSlots) {
                next = next.copy(feedLoading = false, feedLoadingMore = false)
            }
            if (PendingSessionSlot.ALPHABET in cancelledSlots) {
                next = next.copy(alphabetLoading = false, alphabetSyncing = false)
            }
            if (PendingSessionSlot.SEARCH in cancelledSlots) {
                next = next.copy(searchLoading = false, searchLoadingMore = false)
            }
            next
        }
    }

    fun handleDomainSwitch() {
        val host = Site.activeHost
        detachSessionWebView()
        if (feedItems.isNotEmpty()) {
            loadedFeedHost = host
            val actors = materialize(feedItems, host)
            _uiState.update { it.copy(feedActors = actors) }
        }
        if (alphabetItems.isNotEmpty()) {
            loadedAlphabetHost = host
            val itemsCopy = alphabetItems
            scope.launch {
                val built = withContext(Dispatchers.Default) {
                    val actors = materialize(itemsCopy, host)
                    val sections = ActorDirectoryHelper.filterAndGroupBySurname(actors, query = "")
                    actors to sections
                }
                if (loadedAlphabetHost == host) {
                    _uiState.update {
                        it.copy(alphabetActors = built.first, alphabetSections = built.second)
                    }
                }
            }
        }
        resetSearchState()
    }

    fun clearMemoryCache() {
        scope.launch {
            resetFeedState()
            resetAlphabetState()
            resetSearchState()
            _uiState.update { it.copy(incrementalNotice = null) }
        }
    }

    fun failSessionWarmup(message: String) {
        val failedActions = LinkedHashMap(pendingSessionActions)
        pendingSessionActions.clear()
        _uiState.update { s ->
            var next = s.copy(warmingUpSession = false)
            if (s.sortMode == ActorSortMode.ALPHABET || failedActions.containsKey(PendingSessionSlot.ALPHABET)) {
                next = next.copy(
                    alphabetLoading = false,
                    alphabetSyncing = false,
                    alphabetError = if (s.alphabetActors.isEmpty()) message else s.alphabetError
                )
            }
            if (s.sortMode != ActorSortMode.ALPHABET || failedActions.containsKey(PendingSessionSlot.FEED)) {
                next = next.copy(
                    feedLoading = false,
                    feedLoadingMore = false,
                    feedError = if (s.feedActors.isEmpty()) message else s.feedError,
                    feedLoadMoreError = if (failedActions[PendingSessionSlot.FEED] == PendingSessionAction.LoadMoreFeed) {
                        message
                    } else s.feedLoadMoreError
                )
            }
            if (s.searchLoading || failedActions.containsKey(PendingSessionSlot.SEARCH)) {
                next = next.copy(
                    searchLoading = false,
                    searchLoadingMore = false,
                    searchLoadMoreError = if (failedActions[PendingSessionSlot.SEARCH] == PendingSessionAction.LoadMoreSearch) {
                        message
                    } else s.searchLoadMoreError,
                    searchError = if (failedActions[PendingSessionSlot.SEARCH] != PendingSessionAction.LoadMoreSearch) {
                        message
                    } else s.searchError
                )
            }
            next
        }
    }

    fun reloadAfterVerificationOrDomainSwitch(force: Boolean = true) {
        pendingSessionActions.clear()
        _uiState.update { it.copy(warmingUpSession = false) }
        if (force) {
            resetFeedState()
            resetAlphabetState()
            resetSearchState()
        }
        if (_uiState.value.sortMode == ActorSortMode.ALPHABET) {
            ensureAlphabetLoaded(forceNetwork = force)
        } else {
            ensureFeedLoaded(forceNetwork = force)
        }
    }

    suspend fun refreshCurrentMode() {
        val s = _uiState.value
        if (s.sortMode == ActorSortMode.ALPHABET) {
            if (s.alphabetActors.isEmpty()) {
                ensureAlphabetLoaded(forceNetwork = true)
                alphabetJob?.join()
            } else {
                performIncrementalAlphabetCheck(silent = false)
            }
        } else {
            if (s.feedActors.isEmpty()) {
                ensureFeedLoaded(forceNetwork = true)
                feedJob?.join()
            } else {
                performIncrementalFeedCheck(silent = false)
            }
        }
    }

    fun preloadMoreFeedIfNeeded(currentIndex: Int) {
        val s = _uiState.value
        if (s.sortMode == ActorSortMode.ALPHABET || !s.hasMoreFeedPages ||
            s.feedLoading || s.feedLoadingMore || s.feedLoadMoreError != null
        ) return
        if (currentIndex >= maxOf(0, s.feedActors.size - 24)) {
            loadMoreFeed()
        }
    }

    fun loadMoreFeed(retriedAfterWarmup: Boolean = false) {
        val s = _uiState.value
        if (s.sortMode == ActorSortMode.ALPHABET || !s.hasMoreFeedPages ||
            s.feedLoading || s.feedLoadingMore
        ) return
        _uiState.update { it.copy(feedLoadMoreError = null, feedLoadingMore = true) }
        val nextPage = s.feedPage + 1
        val sort = s.sortMode
        val activeFilters = s.filters
        val cacheKey = feedCacheKey(sort, activeFilters)
        val generation = feedGeneration
        val wv = preferredWebView
        val wvUrl = sessionWebViewUrl

        feedMoreJob?.cancel()
        feedMoreJob = scope.launch {
            val outcome = StarsApiClient.fetchPage(
                page = nextPage,
                sort = sort.apiSortValue,
                filters = activeFilters,
                preferredWebView = wv,
                preferredUrl = wvUrl
            )
            if (!isActive || feedGeneration != generation) return@launch
            when (outcome) {
                is StarsFetchOutcome.Success -> {
                    val result = outcome.result
                    val merged = ActorDirectoryCache.merge(feedItems, result.cacheItems, prependNew = false)
                    val host = Site.activeHost
                    feedItems = merged.items
                    loadedFeedHost = host
                    val actors = materialize(merged.items, host)
                    _uiState.update {
                        it.copy(
                            feedLoadingMore = false,
                            feedActors = actors,
                            feedPage = result.page,
                            feedTotal = maxOf(result.total, merged.items.size),
                            feedTotalPages = result.totalPages
                        )
                    }
                    persistFeedCache(cacheKey)
                }
                is StarsFetchOutcome.NeedsWebSession -> {
                    if (!retriedAfterWarmup) {
                        requestSessionWarmup(PendingSessionAction.LoadMoreFeed)
                        _uiState.update {
                            it.copy(
                                feedLoadingMore = false,
                                feedLoadMoreError = "正在重新建立站点会话，请稍候重试"
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                feedLoadingMore = false,
                                feedLoadMoreError = "站点拒绝接口访问（${outcome.reason}），请稍后重试"
                            )
                        }
                    }
                }
                is StarsFetchOutcome.Failed -> {
                    _uiState.update {
                        it.copy(feedLoadingMore = false, feedLoadMoreError = outcome.message)
                    }
                }
            }
        }
    }

    fun applyStagedAlphabetUpdate() {
        if (stagedAlphabetActors.isEmpty() || stagedAlphabetSections.isEmpty()) return
        alphabetItems = stagedAlphabetCacheItems
        _uiState.update {
            it.copy(
                alphabetActors = stagedAlphabetActors,
                alphabetSections = stagedAlphabetSections,
                alphabetIsComplete = it.alphabetPendingIsComplete,
                alphabetPendingTotal = 0
            )
        }
        persistAlphabetCache(alphabetCacheKey(_uiState.value.filters))
    }

    fun resumeIncompleteAlphabetSync() {
        val s = _uiState.value
        if (s.alphabetIsComplete || s.alphabetSyncing || s.alphabetLoading) return
        ensureAlphabetLoaded(forceNetwork = true)
    }

    fun pauseAlphabetBackgroundSync() {
        if (!_uiState.value.alphabetSyncing) return
        alphabetGeneration++
        alphabetJob?.cancel()
        alphabetJob = null
        _uiState.update { it.copy(alphabetSyncing = false) }
    }

    fun updateSearch(query: String, script: SearchScript, retriedAfterWarmup: Boolean = false) {
        searchJob?.cancel()
        searchMoreJob?.cancel()
        searchGeneration++
        val trimmed = query.trim()
        val currentFilters = _uiState.value.filters

        if (trimmed != searchServerQuery || currentFilters.cacheKey != searchServerFilterKey) {
            searchActiveTerm = ""
            _uiState.update {
                it.copy(
                    searchServerActors = emptyList(),
                    searchServerTotal = null,
                    searchPage = 0,
                    searchTotalPages = 0,
                    searchLoadingMore = false,
                    searchLoadMoreError = null
                )
            }
        } else {
            _uiState.update { it.copy(searchLoadingMore = false, searchLoadMoreError = null) }
        }

        if (trimmed.isEmpty()) {
            resetSearchState()
            return
        }

        searchServerQuery = trimmed
        searchServerFilterKey = currentFilters.cacheKey
        _uiState.update { it.copy(searchError = null) }

        if (ActorDirectoryHelper.isPureAsciiQuery(trimmed) && trimmed.length <= 2) {
            _uiState.update { it.copy(searchLoading = false) }
            return
        }

        val generation = searchGeneration
        val filterKey = currentFilters.cacheKey
        val wv = preferredWebView
        val wvUrl = sessionWebViewUrl
        _uiState.update { it.copy(searchLoading = true) }

        searchJob = scope.launch {
            if (!retriedAfterWarmup) {
                delay(280L)
            }
            if (!isActive || searchGeneration != generation) return@launch
            val (firstTerm, fallbackTerm) = SearchScriptHelper.terms(script, trimmed)
            val primaryOutcome = StarsApiClient.fetchPage(
                page = 1,
                limit = StarsApiClient.PAGE_SIZE,
                sort = "popular",
                filters = currentFilters,
                search = firstTerm,
                preferredWebView = wv,
                preferredUrl = wvUrl
            )
            if (!isActive || searchGeneration != generation) return@launch

            when (primaryOutcome) {
                is StarsFetchOutcome.Success -> {
                    val primary = primaryOutcome.result
                    if (primary.actors.isEmpty() && fallbackTerm != null) {
                        val fallbackOutcome = StarsApiClient.fetchPage(
                            page = 1,
                            limit = StarsApiClient.PAGE_SIZE,
                            sort = "popular",
                            filters = currentFilters,
                            search = fallbackTerm,
                            preferredWebView = wv,
                            preferredUrl = wvUrl
                        )
                        if (!isActive || searchGeneration != generation) return@launch
                        if (fallbackOutcome is StarsFetchOutcome.Success) {
                            val sec = fallbackOutcome.result
                            searchServerQuery = trimmed
                            searchServerFilterKey = filterKey
                            searchActiveTerm = fallbackTerm
                            _uiState.update {
                                it.copy(
                                    searchServerActors = sec.actors,
                                    searchServerTotal = sec.total,
                                    searchPage = sec.page,
                                    searchTotalPages = sec.totalPages,
                                    searchLoading = false
                                )
                            }
                            return@launch
                        }
                    }
                    searchServerQuery = trimmed
                    searchServerFilterKey = filterKey
                    searchActiveTerm = firstTerm
                    _uiState.update {
                        it.copy(
                            searchServerActors = primary.actors,
                            searchServerTotal = primary.total,
                            searchPage = primary.page,
                            searchTotalPages = primary.totalPages,
                            searchLoading = false
                        )
                    }
                }
                is StarsFetchOutcome.NeedsWebSession -> {
                    if (!retriedAfterWarmup) {
                        requestSessionWarmup(PendingSessionAction.InitialSearch(trimmed, script))
                    } else {
                        _uiState.update {
                            it.copy(
                                searchLoading = false,
                                searchError = "站点拒绝接口访问（${primaryOutcome.reason}），请稍后重试"
                            )
                        }
                    }
                }
                is StarsFetchOutcome.Failed -> {
                    _uiState.update {
                        it.copy(searchLoading = false, searchError = primaryOutcome.message)
                    }
                }
            }
        }
    }

    fun preloadMoreSearchIfNeeded(currentIndex: Int, totalCount: Int) {
        val s = _uiState.value
        if (!s.hasMoreSearchPages || searchActiveTerm.isEmpty() ||
            s.searchLoading || s.searchLoadingMore || s.searchLoadMoreError != null
        ) return
        if (currentIndex >= maxOf(0, totalCount - 24)) {
            loadMoreSearch()
        }
    }

    fun loadMoreSearch(retriedAfterWarmup: Boolean = false) {
        val s = _uiState.value
        if (!s.hasMoreSearchPages || searchActiveTerm.isEmpty() ||
            s.searchLoading || s.searchLoadingMore
        ) return
        _uiState.update { it.copy(searchLoadMoreError = null, searchLoadingMore = true) }
        val nextPage = s.searchPage + 1
        val activeTerm = searchActiveTerm
        val activeFilters = s.filters
        val generation = searchGeneration
        val wv = preferredWebView
        val wvUrl = sessionWebViewUrl

        searchMoreJob?.cancel()
        searchMoreJob = scope.launch {
            val outcome = StarsApiClient.fetchPage(
                page = nextPage,
                limit = StarsApiClient.PAGE_SIZE,
                sort = "popular",
                filters = activeFilters,
                search = activeTerm,
                preferredWebView = wv,
                preferredUrl = wvUrl
            )
            if (!isActive || searchGeneration != generation) return@launch
            when (outcome) {
                is StarsFetchOutcome.Success -> {
                    val result = outcome.result
                    _uiState.update { cur ->
                        val seen = cur.searchServerActors.map { it.url }.toMutableSet()
                        val fresh = result.actors.filter { seen.add(it.url) }
                        cur.copy(
                            searchLoadingMore = false,
                            searchServerActors = cur.searchServerActors + fresh,
                            searchPage = result.page,
                            searchServerTotal = result.total,
                            searchTotalPages = result.totalPages
                        )
                    }
                }
                is StarsFetchOutcome.NeedsWebSession -> {
                    if (!retriedAfterWarmup) {
                        requestSessionWarmup(PendingSessionAction.LoadMoreSearch)
                        _uiState.update {
                            it.copy(
                                searchLoadingMore = false,
                                searchLoadMoreError = "正在重新建立站点会话，请稍候重试"
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                searchLoadingMore = false,
                                searchLoadMoreError = "站点拒绝接口访问（${outcome.reason}），请稍后重试"
                            )
                        }
                    }
                }
                is StarsFetchOutcome.Failed -> {
                    _uiState.update {
                        it.copy(searchLoadingMore = false, searchLoadMoreError = outcome.message)
                    }
                }
            }
        }
    }

    private fun requestSessionWarmup(action: PendingSessionAction?) {
        if (action != null) {
            pendingSessionActions[action.slot] = action
        }
        if (_uiState.value.warmingUpSession) return
        _uiState.update {
            it.copy(
                warmingUpSession = true,
                sessionWarmupNonce = it.sessionWarmupNonce + 1L
            )
        }
    }

    private fun showNotice(text: String) {
        _uiState.update { it.copy(incrementalNotice = text) }
        noticeJob?.cancel()
        noticeJob = scope.launch {
            delay(2200L)
            if (_uiState.value.incrementalNotice == text) {
                _uiState.update { it.copy(incrementalNotice = null) }
            }
        }
    }

    private fun resetFeedState() {
        feedJob?.cancel()
        feedMoreJob?.cancel()
        feedIncrementalJob?.cancel()
        feedGeneration++
        loadedFeedKey = null
        loadedFeedHost = null
        feedItems = emptyList()
        feedLastCheckedAtMs = null
        _uiState.update {
            it.copy(
                feedActors = emptyList(),
                feedPage = 0,
                feedTotal = 0,
                feedTotalPages = 0,
                feedLoading = false,
                feedLoadingMore = false,
                feedError = null,
                feedLoadMoreError = null
            )
        }
    }

    private fun resetAlphabetState() {
        alphabetJob?.cancel()
        alphabetIncrementalJob?.cancel()
        alphabetGeneration++
        loadedAlphabetKey = null
        loadedAlphabetHost = null
        alphabetItems = emptyList()
        alphabetLastCheckedAtMs = null
        alphabetLoadedPageSet.clear()
        alphabetPageMap.clear()
        stagedAlphabetActors = emptyList()
        stagedAlphabetSections = emptyList()
        stagedAlphabetCacheItems = emptyList()
        _uiState.update {
            it.copy(
                alphabetActors = emptyList(),
                alphabetSections = emptyList(),
                alphabetTotal = 0,
                alphabetTotalPages = 0,
                alphabetLoadedPages = 0,
                alphabetIsComplete = false,
                alphabetLoading = false,
                alphabetSyncing = false,
                alphabetError = null,
                alphabetPendingTotal = 0,
                alphabetPendingIsComplete = false
            )
        }
    }

    private fun resetSearchState() {
        searchJob?.cancel()
        searchMoreJob?.cancel()
        searchGeneration++
        searchServerQuery = ""
        searchServerFilterKey = ""
        searchActiveTerm = ""
        _uiState.update {
            it.copy(
                searchServerActors = emptyList(),
                searchServerTotal = null,
                searchPage = 0,
                searchTotalPages = 0,
                searchLoading = false,
                searchLoadingMore = false,
                searchError = null,
                searchLoadMoreError = null
            )
        }
    }

    private fun materialize(items: List<ActorDirectoryCache.Item>, host: String): List<CatalogLink> {
        return items.mapNotNull { StarsApiClient.catalogLink(it.id, it.name, it.avatar, host) }
    }

    private fun persistFeedCache(key: String) {
        if (feedItems.isEmpty()) return
        val now = System.currentTimeMillis()
        val s = _uiState.value
        val entry = ActorDirectoryCache.Entry(
            key = key,
            total = maxOf(s.feedTotal, feedItems.size),
            totalPages = maxOf(1, s.feedTotalPages),
            loadedPages = maxOf(1, s.feedPage),
            loadedPageNumbers = null,
            isComplete = s.feedTotalPages > 0 && s.feedPage >= s.feedTotalPages,
            lastCheckedAtMs = feedLastCheckedAtMs ?: now,
            savedAtMs = now,
            items = feedItems
        )
        ActorDirectoryCache.saveEntry(entry)
    }

    private fun persistAlphabetCache(key: String) {
        val itemsToSave = if (stagedAlphabetCacheItems.size > alphabetItems.size) {
            stagedAlphabetCacheItems
        } else {
            alphabetItems
        }
        if (itemsToSave.isEmpty()) return
        val now = System.currentTimeMillis()
        val s = _uiState.value
        val sortedPages = alphabetLoadedPageSet.sorted()
        val entry = ActorDirectoryCache.Entry(
            key = key,
            total = maxOf(s.alphabetTotal, itemsToSave.size),
            totalPages = maxOf(1, s.alphabetTotalPages),
            loadedPages = maxOf(sortedPages.size, s.alphabetLoadedPages),
            loadedPageNumbers = sortedPages.ifEmpty { null },
            isComplete = s.alphabetIsComplete || s.alphabetPendingIsComplete,
            lastCheckedAtMs = alphabetLastCheckedAtMs ?: now,
            savedAtMs = now,
            items = itemsToSave
        )
        ActorDirectoryCache.saveEntry(entry)
    }

    private fun scheduleSilentIncrementalFeedCheckIfNeeded() {
        val last = feedLastCheckedAtMs ?: return
        if (System.currentTimeMillis() - last < ActorDirectoryCache.INCREMENTAL_CHECK_INTERVAL_MS) return
        feedIncrementalJob?.cancel()
        feedIncrementalJob = scope.launch {
            performIncrementalFeedCheck(silent = true)
        }
    }

    private fun scheduleSilentIncrementalAlphabetCheckIfNeeded() {
        val last = alphabetLastCheckedAtMs ?: return
        if (System.currentTimeMillis() - last < ActorDirectoryCache.INCREMENTAL_CHECK_INTERVAL_MS) return
        alphabetIncrementalJob?.cancel()
        alphabetIncrementalJob = scope.launch {
            performIncrementalAlphabetCheck(silent = true)
        }
    }

    private suspend fun performIncrementalFeedCheck(
        silent: Boolean,
        retriedAfterWarmup: Boolean = false
    ) {
        val s = _uiState.value
        if (s.sortMode == ActorSortMode.ALPHABET) return
        val sort = s.sortMode
        val activeFilters = s.filters
        val cacheKey = feedCacheKey(sort, activeFilters)
        val generation = feedGeneration
        val wv = preferredWebView
        val wvUrl = sessionWebViewUrl

        val outcome = StarsApiClient.fetchPage(
            page = 1,
            sort = sort.apiSortValue,
            filters = activeFilters,
            preferredWebView = wv,
            preferredUrl = wvUrl
        )
        if (feedGeneration != generation) return

        when (outcome) {
            is StarsFetchOutcome.Success -> {
                val result = outcome.result
                val merged = ActorDirectoryCache.merge(
                    existing = feedItems,
                    incoming = result.cacheItems,
                    prependNew = true,
                    reorderIncomingFirst = true
                )
                val host = Site.activeHost
                feedLastCheckedAtMs = System.currentTimeMillis()
                if (merged.insertedCount > 0 || merged.updatedCount > 0 || merged.reordered) {
                    feedItems = merged.items
                    loadedFeedHost = host
                    val actors = materialize(merged.items, host)
                    _uiState.update {
                        it.copy(
                            feedActors = actors,
                            feedTotal = maxOf(result.total, merged.items.size),
                            feedTotalPages = maxOf(it.feedTotalPages, result.totalPages)
                        )
                    }
                    CoverCache.prefetchPortraits(actors, limit = 24)
                } else {
                    _uiState.update {
                        it.copy(
                            feedTotal = maxOf(result.total, merged.items.size),
                            feedTotalPages = maxOf(it.feedTotalPages, result.totalPages)
                        )
                    }
                }
                persistFeedCache(cacheKey)
                if (!silent) {
                    showNotice(
                        when {
                            merged.insertedCount > 0 -> "已更新 · 新增 ${merged.insertedCount} 位演员"
                            merged.reordered -> "榜单排序已更新"
                            else -> "已是最新"
                        }
                    )
                }
            }
            is StarsFetchOutcome.NeedsWebSession -> {
                if (!silent) {
                    if (!retriedAfterWarmup) {
                        requestSessionWarmup(PendingSessionAction.IncrementalFeed)
                        showNotice("正在同步站点会话，请稍候…")
                    } else {
                        showNotice("站点拒绝接口访问（${outcome.reason}），请稍后重试")
                    }
                }
            }
            is StarsFetchOutcome.Failed -> {
                if (!silent) showNotice(outcome.message)
            }
        }
    }

    private suspend fun performIncrementalAlphabetCheck(
        silent: Boolean,
        retriedAfterWarmup: Boolean = false
    ) {
        val activeFilters = _uiState.value.filters
        val cacheKey = alphabetCacheKey(activeFilters)
        val generation = alphabetGeneration
        val wv = preferredWebView
        val wvUrl = sessionWebViewUrl

        val outcome = StarsApiClient.fetchPage(
            page = 1,
            sort = "latest",
            filters = activeFilters,
            preferredWebView = wv,
            preferredUrl = wvUrl
        )
        if (alphabetGeneration != generation) return

        when (outcome) {
            is StarsFetchOutcome.Success -> {
                val result = outcome.result
                val baseItems = if (stagedAlphabetCacheItems.size > alphabetItems.size) {
                    stagedAlphabetCacheItems
                } else {
                    alphabetItems
                }
                val merged = ActorDirectoryCache.merge(baseItems, result.cacheItems, prependNew = true)
                val host = Site.activeHost
                alphabetLastCheckedAtMs = System.currentTimeMillis()
                if (merged.insertedCount > 0 || merged.updatedCount > 0) {
                    val itemsCopy = merged.items
                    val built = withContext(Dispatchers.Default) {
                        val actors = materialize(itemsCopy, host)
                        val sections = ActorDirectoryHelper.filterAndGroupBySurname(actors, query = "")
                        actors to sections
                    }
                    if (alphabetGeneration != generation) return
                    alphabetItems = merged.items
                    loadedAlphabetHost = host
                    stagedAlphabetCacheItems = merged.items
                    stagedAlphabetActors = built.first
                    stagedAlphabetSections = built.second
                    _uiState.update {
                        it.copy(
                            alphabetActors = built.first,
                            alphabetSections = built.second,
                            alphabetTotal = maxOf(result.total, merged.items.size),
                            alphabetTotalPages = maxOf(it.alphabetTotalPages, result.totalPages)
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            alphabetTotal = maxOf(result.total, merged.items.size),
                            alphabetTotalPages = maxOf(it.alphabetTotalPages, result.totalPages)
                        )
                    }
                }
                persistAlphabetCache(cacheKey)
                if (!silent) {
                    showNotice(if (merged.insertedCount > 0) "已更新 · 新增 ${merged.insertedCount} 位演员" else "已是最新")
                }
            }
            is StarsFetchOutcome.NeedsWebSession -> {
                if (!silent) {
                    if (!retriedAfterWarmup) {
                        requestSessionWarmup(PendingSessionAction.IncrementalAlphabet)
                        showNotice("正在同步站点会话，请稍候…")
                    } else {
                        showNotice("站点拒绝接口访问（${outcome.reason}），请稍后重试")
                    }
                }
            }
            is StarsFetchOutcome.Failed -> {
                if (!silent) showNotice(outcome.message)
            }
        }
    }

    private fun ensureFeedLoaded(forceNetwork: Boolean, retriedAfterWarmup: Boolean = false) {
        val s = _uiState.value
        val sort = s.sortMode
        if (sort == ActorSortMode.ALPHABET) return
        val activeFilters = s.filters
        val cacheKey = feedCacheKey(sort, activeFilters)
        val host = Site.activeHost

        if (!forceNetwork && loadedFeedKey == cacheKey && s.feedActors.isNotEmpty()) {
            if (loadedFeedHost != host) {
                loadedFeedHost = host
                val actors = materialize(feedItems, host)
                _uiState.update { it.copy(feedActors = actors) }
            }
            CoverCache.prefetchPortraits(_uiState.value.feedActors, limit = 24)
            scheduleSilentIncrementalFeedCheckIfNeeded()
            return
        }

        if (loadedFeedKey != cacheKey) {
            resetFeedState()
        } else {
            feedJob?.cancel()
            feedMoreJob?.cancel()
            feedGeneration++
        }
        val generation = feedGeneration

        _uiState.update {
            it.copy(
                feedLoading = it.feedActors.isEmpty(),
                feedLoadingMore = false,
                feedError = null,
                feedLoadMoreError = null
            )
        }

        val wv = preferredWebView
        val wvUrl = sessionWebViewUrl

        feedJob = scope.launch {
            if (!forceNetwork) {
                val cached = ActorDirectoryCache.loadEntry(cacheKey)
                if (!isActive || feedGeneration != generation) return@launch
                if (cached != null) {
                    val restored = cached.materializedActors(host)
                    if (restored.isNotEmpty()) {
                        loadedFeedKey = cacheKey
                        loadedFeedHost = host
                        feedItems = cached.items
                        feedLastCheckedAtMs = cached.lastCheckedAtMs
                        _uiState.update {
                            it.copy(
                                feedActors = restored,
                                feedPage = cached.loadedPages,
                                feedTotal = cached.total,
                                feedTotalPages = cached.totalPages,
                                feedLoading = false
                            )
                        }
                        CoverCache.prefetchPortraits(restored, limit = 24)
                        if (cached.needsIncrementalCheck()) {
                            scheduleSilentIncrementalFeedCheckIfNeeded()
                        }
                        return@launch
                    }
                }
            }

            val outcome = StarsApiClient.fetchPage(
                page = 1,
                sort = sort.apiSortValue,
                filters = activeFilters,
                preferredWebView = wv,
                preferredUrl = wvUrl
            )
            if (!isActive || feedGeneration != generation) return@launch

            when (outcome) {
                is StarsFetchOutcome.Success -> {
                    val result = outcome.result
                    loadedFeedKey = cacheKey
                    loadedFeedHost = host
                    feedItems = result.cacheItems
                    feedLastCheckedAtMs = System.currentTimeMillis()
                    _uiState.update {
                        it.copy(
                            feedLoading = false,
                            feedActors = result.actors,
                            feedPage = result.page,
                            feedTotal = result.total,
                            feedTotalPages = result.totalPages
                        )
                    }
                    persistFeedCache(cacheKey)
                    CoverCache.prefetchPortraits(result.actors, limit = 24)
                }
                is StarsFetchOutcome.NeedsWebSession -> {
                    if (!retriedAfterWarmup) {
                        requestSessionWarmup(PendingSessionAction.InitialFeed)
                    } else {
                        _uiState.update {
                            it.copy(
                                feedLoading = false,
                                feedError = "站点拒绝接口访问（${outcome.reason}），请重新载入或点击站点验证"
                            )
                        }
                    }
                }
                is StarsFetchOutcome.Failed -> {
                    _uiState.update {
                        it.copy(feedLoading = false, feedError = outcome.message)
                    }
                }
            }
        }
    }

    private fun ensureAlphabetLoaded(forceNetwork: Boolean, retriedAfterWarmup: Boolean = false) {
        val s = _uiState.value
        val activeFilters = s.filters
        val cacheKey = alphabetCacheKey(activeFilters)
        val host = Site.activeHost

        if (!forceNetwork && loadedAlphabetKey == cacheKey && s.alphabetActors.isNotEmpty()) {
            if (loadedAlphabetHost != host) {
                handleDomainSwitch()
            }
            scheduleSilentIncrementalAlphabetCheckIfNeeded()
            return
        }

        if (loadedAlphabetKey != cacheKey) {
            resetAlphabetState()
        } else {
            alphabetJob?.cancel()
            alphabetGeneration++
        }
        val generation = alphabetGeneration
        val existingMap = LinkedHashMap(alphabetPageMap)
        val knownLoadedPages = LinkedHashSet<Int>().apply {
            addAll(alphabetLoadedPageSet)
            addAll(existingMap.keys)
        }
        val knownTotal = _uiState.value.alphabetTotal
        val knownTotalPages = _uiState.value.alphabetTotalPages

        _uiState.update {
            it.copy(
                alphabetLoading = it.alphabetActors.isEmpty(),
                alphabetSyncing = false,
                alphabetError = null
            )
        }

        alphabetJob = scope.launch {
            if (!forceNetwork && existingMap.isEmpty()) {
                val cached = ActorDirectoryCache.loadEntry(cacheKey)
                if (!isActive || alphabetGeneration != generation) return@launch
                if (cached != null) {
                    val built = withContext(Dispatchers.Default) {
                        val actors = cached.materializedActors(host)
                        val sections = ActorDirectoryHelper.filterAndGroupBySurname(actors, query = "")
                        actors to sections
                    }
                    if (!isActive || alphabetGeneration != generation) return@launch
                    if (built.first.isNotEmpty()) {
                        val restoredPageSet = cached.resolvedLoadedPageSet()
                        loadedAlphabetKey = cacheKey
                        loadedAlphabetHost = host
                        alphabetItems = cached.items
                        alphabetLastCheckedAtMs = cached.lastCheckedAtMs
                        alphabetLoadedPageSet.clear()
                        alphabetLoadedPageSet.addAll(restoredPageSet)
                        stagedAlphabetActors = built.first
                        stagedAlphabetSections = built.second
                        stagedAlphabetCacheItems = cached.items
                        _uiState.update {
                            it.copy(
                                alphabetActors = built.first,
                                alphabetSections = built.second,
                                alphabetTotal = cached.total,
                                alphabetTotalPages = cached.totalPages,
                                alphabetLoadedPages = maxOf(restoredPageSet.size, cached.loadedPages),
                                alphabetIsComplete = cached.isComplete,
                                alphabetPendingTotal = 0,
                                alphabetPendingIsComplete = cached.isComplete,
                                alphabetLoading = false
                            )
                        }
                        CoverCache.prefetchPortraits(built.first, limit = 24)
                        if (cached.needsIncrementalCheck()) {
                            scheduleSilentIncrementalAlphabetCheckIfNeeded()
                        }
                        return@launch
                    }
                }
            }

            val wv = preferredWebView
            val wvUrl = sessionWebViewUrl
            val pageMap = LinkedHashMap(existingMap)
            val totalCount: Int
            val totalPages: Int

            if (knownTotalPages > 0 && knownLoadedPages.contains(1) && alphabetItems.isNotEmpty()) {
                totalCount = maxOf(knownTotal, alphabetItems.size)
                totalPages = knownTotalPages
            } else if (pageMap.containsKey(1)) {
                val first = pageMap.getValue(1)
                totalCount = first.total
                totalPages = maxOf(1, first.totalPages)
                knownLoadedPages.add(1)
            } else {
                val firstOutcome = StarsApiClient.fetchPage(
                    page = 1,
                    sort = "popular",
                    filters = activeFilters,
                    preferredWebView = wv,
                    preferredUrl = wvUrl
                )
                if (!isActive || alphabetGeneration != generation) return@launch
                when (firstOutcome) {
                    is StarsFetchOutcome.Success -> {
                        pageMap[1] = firstOutcome.result
                        knownLoadedPages.add(1)
                        totalCount = firstOutcome.result.total
                        totalPages = maxOf(1, firstOutcome.result.totalPages)
                    }
                    is StarsFetchOutcome.NeedsWebSession -> {
                        if (!retriedAfterWarmup) {
                            val act = if (alphabetItems.isEmpty()) PendingSessionAction.InitialAlphabet else PendingSessionAction.ResumeAlphabet
                            requestSessionWarmup(act)
                        } else {
                            _uiState.update {
                                it.copy(
                                    alphabetLoading = false,
                                    alphabetError = "站点拒绝接口访问（${firstOutcome.reason}），请重新载入或点击站点验证"
                                )
                            }
                        }
                        return@launch
                    }
                    is StarsFetchOutcome.Failed -> {
                        _uiState.update {
                            it.copy(alphabetLoading = false, alphabetError = firstOutcome.message)
                        }
                        return@launch
                    }
                }
            }

            val initialTargetPages = if (totalPages <= 10) totalPages else minOf(5, totalPages)
            val initialMissing = (1..initialTargetPages).filter { it !in knownLoadedPages }

            if (initialMissing.isNotEmpty()) {
                val batch = fetchPagesWithRetry(
                    pages = initialMissing,
                    maxConcurrent = 4,
                    filters = activeFilters,
                    preferredWebView = wv,
                    preferredUrl = wvUrl
                )
                if (!isActive || alphabetGeneration != generation) return@launch
                if (batch.needsWebSession && knownLoadedPages.size <= 1 && !retriedAfterWarmup) {
                    val act = if (alphabetItems.isEmpty()) PendingSessionAction.InitialAlphabet else PendingSessionAction.ResumeAlphabet
                    requestSessionWarmup(act)
                    return@launch
                }
                for ((pageNo, res) in batch.pages) {
                    pageMap[pageNo] = res
                    knownLoadedPages.add(pageNo)
                }
            }

            alphabetPageMap.clear()
            alphabetPageMap.putAll(pageMap)
            alphabetLoadedPageSet.clear()
            alphabetLoadedPageSet.addAll(knownLoadedPages)
            val initialAllLoaded = (1..totalPages).all { it in knownLoadedPages }

            if (_uiState.value.alphabetActors.isEmpty() || initialTargetPages >= totalPages) {
                val existingItems = alphabetItems
                val snapshotMap = LinkedHashMap(pageMap)
                val built = withContext(Dispatchers.Default) {
                    val flattened = flattenOrderedPages(snapshotMap, totalPages)
                    val merged = ActorDirectoryCache.merge(existingItems, flattened, prependNew = false)
                    val actors = materialize(merged.items, host)
                    val sections = ActorDirectoryHelper.filterAndGroupBySurname(actors, query = "")
                    Triple(merged.items, actors, sections)
                }
                if (!isActive || alphabetGeneration != generation) return@launch
                loadedAlphabetKey = cacheKey
                loadedAlphabetHost = host
                alphabetItems = built.first
                alphabetLastCheckedAtMs = System.currentTimeMillis()
                stagedAlphabetCacheItems = built.first
                stagedAlphabetActors = built.second
                stagedAlphabetSections = built.third
                _uiState.update {
                    it.copy(
                        alphabetActors = built.second,
                        alphabetSections = built.third,
                        alphabetTotal = maxOf(totalCount, built.first.size),
                        alphabetTotalPages = totalPages,
                        alphabetLoadedPages = knownLoadedPages.size,
                        alphabetIsComplete = initialAllLoaded,
                        alphabetPendingTotal = 0,
                        alphabetPendingIsComplete = initialAllLoaded,
                        alphabetLoading = false
                    )
                }
                persistAlphabetCache(cacheKey)
                CoverCache.prefetchPortraits(built.second, limit = 24)
            } else {
                _uiState.update { it.copy(alphabetLoading = false) }
            }

            if (initialAllLoaded) return@launch

            val remainingMissing = (1..totalPages).filter { it !in knownLoadedPages }
            if (remainingMissing.isEmpty()) return@launch

            _uiState.update { it.copy(alphabetSyncing = true) }
            val batchSize = 6
            var offset = 0
            var batchesCompleted = 0
            var fetchedAnyPage = false
            while (offset < remainingMissing.size) {
                if (!isActive || alphabetGeneration != generation) return@launch
                val end = minOf(remainingMissing.size, offset + batchSize)
                val chunk = remainingMissing.subList(offset, end)
                val batch = fetchPagesWithRetry(
                    pages = chunk,
                    maxConcurrent = 3,
                    filters = activeFilters,
                    preferredWebView = wv,
                    preferredUrl = wvUrl
                )
                if (!isActive || alphabetGeneration != generation) return@launch
                if (batch.pages.isEmpty() && batch.needsWebSession) {
                    break
                }
                for ((pageNo, res) in batch.pages) {
                    pageMap[pageNo] = res
                    knownLoadedPages.add(pageNo)
                    fetchedAnyPage = true
                }
                alphabetPageMap.clear()
                alphabetPageMap.putAll(pageMap)
                alphabetLoadedPageSet.clear()
                alphabetLoadedPageSet.addAll(knownLoadedPages)
                batchesCompleted++
                offset = end

                val allDone = (1..totalPages).all { it in knownLoadedPages }
                if (allDone || batchesCompleted % 2 == 0) {
                    val baseItems = alphabetItems
                    val mapCopy = LinkedHashMap(pageMap)
                    val built = withContext(Dispatchers.Default) {
                        val flattened = flattenOrderedPages(mapCopy, totalPages)
                        val merged = ActorDirectoryCache.merge(baseItems, flattened, prependNew = false)
                        val actors = materialize(merged.items, host)
                        val sections = ActorDirectoryHelper.filterAndGroupBySurname(actors, query = "")
                        Triple(merged.items, actors, sections)
                    }
                    if (!isActive || alphabetGeneration != generation) return@launch
                    stagedAlphabetCacheItems = built.first
                    stagedAlphabetActors = built.second
                    stagedAlphabetSections = built.third
                    _uiState.update {
                        it.copy(
                            alphabetLoadedPages = knownLoadedPages.size,
                            alphabetPendingTotal = built.first.size,
                            alphabetPendingIsComplete = allDone
                        )
                    }
                    persistAlphabetCache(cacheKey)
                }
                delay(80L)
            }

            if (!isActive || alphabetGeneration != generation) return@launch
            val finalAllDone = (1..totalPages).all { it in knownLoadedPages }
            if (fetchedAnyPage) {
                val baseItems = alphabetItems
                val mapCopy = LinkedHashMap(pageMap)
                val built = withContext(Dispatchers.Default) {
                    val flattened = flattenOrderedPages(mapCopy, totalPages)
                    val merged = ActorDirectoryCache.merge(baseItems, flattened, prependNew = false)
                    val actors = materialize(merged.items, host)
                    val sections = ActorDirectoryHelper.filterAndGroupBySurname(actors, query = "")
                    Triple(merged.items, actors, sections)
                }
                if (!isActive || alphabetGeneration != generation) return@launch
                stagedAlphabetCacheItems = built.first
                stagedAlphabetActors = built.second
                stagedAlphabetSections = built.third
                _uiState.update {
                    it.copy(
                        alphabetSyncing = false,
                        alphabetLoadedPages = knownLoadedPages.size,
                        alphabetPendingTotal = built.first.size,
                        alphabetPendingIsComplete = finalAllDone
                    )
                }
                persistAlphabetCache(cacheKey)
            } else {
                _uiState.update { it.copy(alphabetSyncing = false) }
            }
        }
    }

    private suspend fun fetchPagesWithRetry(
        pages: List<Int>,
        maxConcurrent: Int,
        filters: ActorFilterState,
        preferredWebView: WebView?,
        preferredUrl: String?
    ): BatchPageFetchResult = coroutineScope {
        val semaphore = Semaphore(maxConcurrent)
        val results = pages.map { pageNo ->
            async {
                semaphore.withPermit {
                    var outcome = StarsApiClient.fetchPage(
                        page = pageNo,
                        sort = "popular",
                        filters = filters,
                        preferredWebView = preferredWebView,
                        preferredUrl = preferredUrl
                    )
                    if (outcome is StarsFetchOutcome.Failed) {
                        delay(350L)
                        outcome = StarsApiClient.fetchPage(
                            page = pageNo,
                            sort = "popular",
                            filters = filters,
                            preferredWebView = preferredWebView,
                            preferredUrl = preferredUrl
                        )
                    }
                    pageNo to outcome
                }
            }
        }.awaitAll()

        val successMap = LinkedHashMap<Int, StarsApiClient.PageResult>()
        var sawNeedsSession = false
        for ((pageNo, outcome) in results) {
            when (outcome) {
                is StarsFetchOutcome.Success -> successMap[pageNo] = outcome.result
                is StarsFetchOutcome.NeedsWebSession -> sawNeedsSession = true
                is StarsFetchOutcome.Failed -> Unit
            }
        }
        BatchPageFetchResult(pages = successMap, needsWebSession = sawNeedsSession)
    }

    private fun flattenOrderedPages(
        pageMap: Map<Int, StarsApiClient.PageResult>,
        upTo: Int
    ): List<ActorDirectoryCache.Item> {
        val items = mutableListOf<ActorDirectoryCache.Item>()
        for (p in 1..upTo) {
            pageMap[p]?.cacheItems?.let { items.addAll(it) }
        }
        return items
    }
}
