package io.github.tanzhenglian.getav.android.web

import android.content.Context
import android.util.Log
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import io.github.tanzhenglian.getav.android.data.CoverCache
import io.github.tanzhenglian.getav.android.data.HomeSnapshot
import io.github.tanzhenglian.getav.android.data.HomeSnapshotData
import io.github.tanzhenglian.getav.android.data.SearchScriptHelper
import io.github.tanzhenglian.getav.android.data.Site
import io.github.tanzhenglian.getav.android.model.BrowseChannel
import io.github.tanzhenglian.getav.android.model.CatalogLink
import io.github.tanzhenglian.getav.android.model.CatalogPage
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.model.FilmMetadata
import io.github.tanzhenglian.getav.android.model.GateRect
import io.github.tanzhenglian.getav.android.model.ListingControls
import io.github.tanzhenglian.getav.android.model.ListingPayload
import io.github.tanzhenglian.getav.android.model.NavigationGroup
import io.github.tanzhenglian.getav.android.model.Recommendations
import io.github.tanzhenglian.getav.android.model.UrlPathHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.roundToInt

sealed class CatalogState {
    data object Loading : CatalogState()
    data object Ready : CatalogState()
    data object Website : CatalogState()
    data class Error(val message: String, val isRateLimited: Boolean = false) : CatalogState()
}

sealed class CatalogContinuationState {
    data object Idle : CatalogContinuationState()
    data object Loading : CatalogContinuationState()
    data object Verify : CatalogContinuationState()
    data class Failed(val message: String) : CatalogContinuationState()
}

sealed class CatalogCursor {
    data class Link(val url: String) : CatalogCursor()
    data object Recommendations : CatalogCursor()
}

private data class DecodedListing(
    val listing: ListingPayload,
    val films: List<Film>,
    val directory: List<CatalogLink>,
    val feeds: List<CatalogLink>,
    val navigationGroups: List<NavigationGroup>
)

private data class MergeFilmsResult(
    val changedExisting: Boolean,
    val enrichedFront: Boolean,
    val newlyCovered: List<Film>,
    val appended: List<Film>
)

private data class MergeDirResult(
    val changedExisting: Boolean,
    val newlyPortraited: List<CatalogLink>,
    val appended: List<CatalogLink>
)

@Serializable
private data class RelatedCardsEnvelope(
    val success: Boolean? = null,
    val movies: List<RelatedCardMovie>? = null
)

@Serializable
private data class RelatedCardMovie(
    val id: String,
    val title: String? = null,
    val img: String? = null,
    val localImg: String? = null,
    val durationFormatted: String? = null,
    val durationSeconds: Double? = null,
    val previewVideoUrl: String? = null,
    val localM3u8PathUc: String? = null,
    val localM3u8Path4k: String? = null,
    val subtitleLanguages: List<String>? = null
)

class CatalogSession(
    context: Context,
    url: String = Site.homeUrl,
    val page: CatalogPage = CatalogPage.LISTING,
    private var fallbackSearchUrl: String? = null,
    private val preferDirectWebView: Boolean = false
) : WebSession(
    appContext = context.applicationContext,
    entryUrl = url,
    autoplay = false,
    ruleProfile = if (page == CatalogPage.DETAIL) ContentRuleProfile.DETAIL else ContentRuleProfile.CATALOG,
    injectCatalogExtractor = true,
    injectMediaObservers = false,
    lazy = page != CatalogPage.HOME
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private val _state = MutableStateFlow<CatalogState>(CatalogState.Loading)
    val state: StateFlow<CatalogState> = _state.asStateFlow()

    private val _films = MutableStateFlow<List<Film>>(emptyList())
    val films: StateFlow<List<Film>> = _films.asStateFlow()

    private val _previewFilms = MutableStateFlow<List<Film>>(emptyList())
    val previewFilms: StateFlow<List<Film>> = _previewFilms.asStateFlow()

    private val _pendingHomeFilms = MutableStateFlow<List<Film>?>(null)
    val pendingHomeFilms: StateFlow<List<Film>?> = _pendingHomeFilms.asStateFlow()

    private val _pendingHomeNewCount = MutableStateFlow(0)
    val pendingHomeNewCount: StateFlow<Int> = _pendingHomeNewCount.asStateFlow()

    private val _metadata = MutableStateFlow<FilmMetadata?>(null)
    val metadata: StateFlow<FilmMetadata?> = _metadata.asStateFlow()

    private val _finishedReadingRelated = MutableStateFlow(false)
    val finishedReadingRelated: StateFlow<Boolean> = _finishedReadingRelated.asStateFlow()

    private val _directory = MutableStateFlow<List<CatalogLink>>(emptyList())
    val directory: StateFlow<List<CatalogLink>> = _directory.asStateFlow()

    private val _navigationGroups = MutableStateFlow<List<NavigationGroup>>(emptyList())
    val navigationGroups: StateFlow<List<NavigationGroup>> = _navigationGroups.asStateFlow()

    private val _controls = MutableStateFlow<ListingControls?>(null)
    val controls: StateFlow<ListingControls?> = _controls.asStateFlow()

    private val _verificationSheetNonce = MutableStateFlow(0L)
    val verificationSheetNonce: StateFlow<Long> = _verificationSheetNonce.asStateFlow()

    private val _gateRect = MutableStateFlow<GateRect?>(null)
    val gateRect: StateFlow<GateRect?> = _gateRect.asStateFlow()

    private val _isVerificationPresented = MutableStateFlow(false)
    val isVerificationPresented: StateFlow<Boolean> = _isVerificationPresented.asStateFlow()

    private val _cursor = MutableStateFlow<CatalogCursor?>(null)
    val cursor: StateFlow<CatalogCursor?> = _cursor.asStateFlow()

    private val _continuation = MutableStateFlow<CatalogContinuationState>(CatalogContinuationState.Idle)
    val continuation: StateFlow<CatalogContinuationState> = _continuation.asStateFlow()

    private val _isRetrying = MutableStateFlow(false)
    val isRetrying: StateFlow<Boolean> = _isRetrying.asStateFlow()

    private val _currentListingUrl = MutableStateFlow(url)
    val currentListingUrl: StateFlow<String> = _currentListingUrl.asStateFlow()

    @Volatile
    var deferHomeReplacement: Boolean = false
    private var forceImmediateHomeApply: Boolean = false

    val isRecommendationFeed: Boolean get() = page == CatalogPage.HOME
    val needsSiteVerification: Boolean
        get() = _state.value == CatalogState.Website || _continuation.value == CatalogContinuationState.Verify

    fun displayFilms(
        currentFilms: List<Film> = _films.value,
        currentPreview: List<Film> = _previewFilms.value,
        currentState: CatalogState = _state.value
    ): List<Film> {
        if (currentFilms.isNotEmpty()) return currentFilms
        return when (currentState) {
            CatalogState.Loading, CatalogState.Website, is CatalogState.Error -> currentPreview
            CatalogState.Ready -> currentFilms
        }
    }

    private var listStartUrl: String? = null
    private val pageNumbers = LinkedHashMap<String, Int>()
    private var firstDisplayedPage = 1
    private var feeds: List<CatalogLink> = emptyList()
    private var pendingPage: CatalogCursor? = null
    private val completedPages = LinkedHashSet<String>()
    private val filmKeys = LinkedHashSet<String>()
    private val filmIndexByKey = LinkedHashMap<String, Int>()

    private var latestHomeFilms = mutableListOf<Film>()
    private val latestHomeKeys = LinkedHashSet<String>()
    private val latestHomeIndexByKey = LinkedHashMap<String, Int>()
    private var cachedHomeMetadataByKey = LinkedHashMap<String, Film>()
    private val fallbackCoverKeys = LinkedHashSet<String>()
    private var metadataCacheEpoch = 0L
    private var deferredBaselineKeys = emptySet<String>()
    private var deferredVisibleCount = 0
    private var deferredBannerSuppressed = false
    private var stagingShortHomeFirstBatch = false

    private val directoryKeys = LinkedHashSet<String>()
    private val directoryIndexByKey = LinkedHashMap<String, Int>()
    private var searchActionUrl: String? = null
    private var searchFieldName: String? = null

    private var readingJob: Job? = null
    private var fastFetchJob: Job? = null
    private var enrichRelatedJob: Job? = null
    private val attemptedEnrichKeys = LinkedHashSet<String>()
    private var retryJob: Job? = null
    private var pageGeneration = 0L
    private var readGeneration = 0L
    private var retryCount = 0
    private var needsRecovery = false
    private var awaitingHomeBatch = true
    private var clickedMore = false
    private var active = false
    private val activeOwners = LinkedHashSet<String>()
    private var savedSnapshotCount = 0
    private var savedSnapshotNavigationGroups: List<NavigationGroup> = emptyList()
    private var lastRecommendationDomKeys: List<String> = emptyList()
    private var consecutiveDuplicatePages = 0
    private var maxSeenIndex = 0
    private var preloadThreshold = 12
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var isNetworkOnline = true

    private val defaultOwner: String get() = if (page == CatalogPage.HOME) "home" else "default"

    fun setVerificationPresented(presented: Boolean) {
        _isVerificationPresented.value = presented
    }

    fun bootstrapHome() {
        if (page != CatalogPage.HOME) return
        activate()
        scope.launch {
            val snapshot = HomeSnapshot.load() ?: return@launch
            restoreHome(snapshot)
        }
    }

    private fun restoreHome(snapshot: HomeSnapshotData) {
        if (page != CatalogPage.HOME) return
        val activeDomain = Site.activeHost
        if (_navigationGroups.value.isEmpty() && !snapshot.navigationGroups.isNullOrEmpty()) {
            val validGroups = sanitizeNavigationGroups(snapshot.navigationGroups, matchingHost = activeDomain)
            if (validGroups.isNotEmpty()) {
                _navigationGroups.value = validGroups
            }
        }
        if (_films.value.isNotEmpty() || _previewFilms.value.isNotEmpty()) return
        val allowed = snapshot.films.filter { Site.allows(it.url) && Site.matchesHost(it.url, activeDomain) }
        if (allowed.isEmpty()) return
        _previewFilms.value = allowed
        captureCachedHomeMetadata(rebuild = false)
        CoverCache.prefetchFilms(allowed, limit = HomeSnapshot.COUNT)
    }

    fun link(channel: BrowseChannel): CatalogLink {
        val targetSlug = channel.slug
        val pathSlug = channel.pathSlug
        val siteUrl = if (!targetSlug.contains('?')) {
            feeds.firstOrNull {
                UrlPathHelper.lastPathSegment(it.url) == pathSlug && Site.matchesHost(it.url, Site.activeHost)
            }?.url
        } else {
            null
        }
        val fallback = "${Site.homeUrl.trimEnd('/')}/$targetSlug"
        return CatalogLink(name = channel.title, url = siteUrl ?: fallback)
    }

    fun searchUrl(query: String): String {
        val encoded = java.net.URLEncoder.encode(query, Charsets.UTF_8.name()).replace("+", "%20")
        val action = searchActionUrl
        val field = searchFieldName
        if (action != null && field != null && Site.matchesHost(action, Site.activeHost)) {
            val sep = if (action.contains('?')) '&' else '?'
            return "$action$sep$field=$encoded"
        }
        return "${Site.homeUrl.trimEnd('/')}/search?q=$encoded"
    }

    fun preloadMoreIfNeeded(currentIndex: Int, totalCount: Int, threshold: Int = 12) {
        if (totalCount <= 0) return
        if (currentIndex > maxSeenIndex) maxSeenIndex = currentIndex
        preloadThreshold = threshold
        if (page == CatalogPage.HOME && _pendingHomeFilms.value != null &&
            deferredVisibleCount > 0 && currentIndex + 1 >= deferredVisibleCount
        ) {
            dismissPendingHomeBanner()
        }
        val remaining = totalCount - 1 - currentIndex
        if (remaining > threshold) return
        if (_state.value != CatalogState.Ready || pendingPage != null ||
            _cursor.value == null || _continuation.value != CatalogContinuationState.Idle
        ) return
        activate()
        loadMore()
    }

    fun loadMore(retrying: Boolean = false) {
        val cur = _cursor.value ?: return
        if (!active || _state.value != CatalogState.Ready || pendingPage != null) return
        if (_continuation.value != CatalogContinuationState.Idle && !retrying) return
        if (retrying) {
            if (needsRecovery) {
                retryCount = 0
                retryInterruptedLoad()
                return
            }
            clickedMore = false
        }
        cancelReading()
        pendingPage = cur
        _continuation.value = CatalogContinuationState.Loading
        when (cur) {
            is CatalogCursor.Link -> loadLinkPage(cur.url, ignoreCache = false)
            CatalogCursor.Recommendations -> readPage()
        }
    }

    override fun open(ignoreCache: Boolean) {
        resetRecovery()
        openFirstPage(ignoreCache = ignoreCache)
    }

    fun visiblePage(visibleIds: List<String>): Int {
        return visibleIds.mapNotNull { pageNumbers[it] }.minOrNull() ?: firstDisplayedPage
    }

    fun sort(option: CatalogLink) {
        if (_controls.value?.sorts?.contains(option) != true) return
        replaceListing(option.url)
    }

    fun jump(pageNumber: Int): Boolean {
        val ctrl = _controls.value ?: return false
        val maxPage = ctrl.lastPage ?: Int.MAX_VALUE
        val base = ctrl.pageURL ?: return false
        if (pageNumber <= 0 || pageNumber > maxPage) return false
        val updatedUrl = replaceQueryParam(base, "page", pageNumber.toString()) ?: return false
        return replaceListing(updatedUrl)
    }

    fun applyListingUrl(url: String) {
        if (!Site.allows(url)) return
        if (_currentListingUrl.value == url && _state.value !is CatalogState.Error) return
        fallbackSearchUrl = null
        listStartUrl = url
        _currentListingUrl.value = url
        open()
    }

    private fun replaceListing(url: String): Boolean {
        if (!active || _state.value != CatalogState.Ready || !Site.allows(url)) return false
        fallbackSearchUrl = null
        listStartUrl = url
        _currentListingUrl.value = url
        open()
        return true
    }

    private fun dismissPendingHomeBanner() {
        _pendingHomeFilms.value = null
        _pendingHomeNewCount.value = 0
        deferredBaselineKeys = emptySet()
        deferredVisibleCount = 0
        deferredBannerSuppressed = true
    }

    private fun resetHomeTracking() {
        _pendingHomeFilms.value = null
        _pendingHomeNewCount.value = 0
        deferredBaselineKeys = emptySet()
        deferredVisibleCount = 0
        deferredBannerSuppressed = false
        stagingShortHomeFirstBatch = false
        fallbackCoverKeys.clear()
        latestHomeFilms.clear()
        latestHomeKeys.clear()
        latestHomeIndexByKey.clear()
    }

    private fun persistHomeSnapshotIfReady(
        candidates: List<Film>,
        hasMore: Boolean,
        forceUpdate: Boolean = false
    ) {
        if (candidates.isEmpty()) return
        if (candidates.size < HomeSnapshot.COUNT && hasMore) return
        val navs = _navigationGroups.value
        val navChanged = navs.isNotEmpty() && navs != savedSnapshotNavigationGroups
        if (savedSnapshotCount == 0 || savedSnapshotCount < HomeSnapshot.COUNT || navChanged || forceUpdate) {
            HomeSnapshot.save(candidates, navs)
            savedSnapshotCount = minOf(candidates.size, HomeSnapshot.COUNT)
            savedSnapshotNavigationGroups = navs
        }
    }

    private fun beginHomeRecommendationBatch() {
        _cursor.value = CatalogCursor.Recommendations
        pendingPage = CatalogCursor.Recommendations
        _continuation.value = CatalogContinuationState.Loading
        clickedMore = false
        readPage()
    }

    private fun commitHomeFirstBatch(
        incoming: List<Film>,
        visible: List<Film>,
        liveCoverKeys: Set<String>
    ) {
        val indexMap = LinkedHashMap<String, Int>(incoming.size)
        incoming.forEachIndexed { idx, film -> indexMap[film.libraryKey] = idx }
        val deferring = page == CatalogPage.HOME && visible.isNotEmpty() && deferHomeReplacement && !forceImmediateHomeApply
        if (deferring) {
            val visibleKeys = visible.map { it.libraryKey }
            val visibleKeySet = visibleKeys.toSet()
            val incomingKeys = incoming.map { it.libraryKey }
            val prefixMatches = incomingKeys.size >= visibleKeys.size &&
                incomingKeys.take(visibleKeys.size) == visibleKeys
            val unseenCount = incoming.count { it.libraryKey !in visibleKeySet }
            if (prefixMatches) {
                _films.value = incoming
                filmIndexByKey.clear()
                filmIndexByKey.putAll(indexMap)
                filmKeys.clear()
                filmKeys.addAll(indexMap.keys)
                _previewFilms.value = emptyList()
                dismissPendingHomeBanner()
                forceImmediateHomeApply = false
            } else if (unseenCount == 0) {
                val newByKey = incoming.associateBy { it.libraryKey }
                val kept = visible.map { old ->
                    val fresh = newByKey[old.libraryKey]
                    if (fresh != null) old.mergeFrom(fresh, replaceCover = old.libraryKey in liveCoverKeys).first else old
                }
                _films.value = kept
                filmIndexByKey.clear()
                kept.forEachIndexed { idx, f -> filmIndexByKey[f.libraryKey] = idx }
                filmKeys.clear()
                filmKeys.addAll(filmIndexByKey.keys)
                _previewFilms.value = emptyList()
                deferredBaselineKeys = visibleKeySet
                deferredVisibleCount = visible.size
                deferredBannerSuppressed = false
                _pendingHomeFilms.value = null
                _pendingHomeNewCount.value = 0
                forceImmediateHomeApply = false
            } else {
                val combined = visible.toMutableList()
                val combinedIndex = LinkedHashMap<String, Int>(combined.size + incoming.size)
                combined.forEachIndexed { idx, f -> combinedIndex[f.libraryKey] = idx }
                val combinedKeys = combinedIndex.keys.toMutableSet()
                for (candidate in incoming) {
                    val key = candidate.libraryKey
                    val existingIdx = combinedIndex[key]
                    if (existingIdx != null && existingIdx < combined.size) {
                        combined[existingIdx] = combined[existingIdx]
                            .mergeFrom(candidate, replaceCover = key in liveCoverKeys).first
                    } else if (combinedKeys.add(key)) {
                        combinedIndex[key] = combined.size
                        combined.add(candidate)
                    }
                }
                _films.value = combined
                filmIndexByKey.clear()
                filmIndexByKey.putAll(combinedIndex)
                filmKeys.clear()
                filmKeys.addAll(combinedKeys)
                _previewFilms.value = emptyList()
                deferredBaselineKeys = visibleKeySet
                deferredVisibleCount = visible.size
                deferredBannerSuppressed = false
                _pendingHomeFilms.value = latestHomeFilms.toList()
                _pendingHomeNewCount.value = unseenCount
            }
        } else {
            _films.value = incoming
            filmIndexByKey.clear()
            filmIndexByKey.putAll(indexMap)
            filmKeys.clear()
            filmKeys.addAll(indexMap.keys)
            _previewFilms.value = emptyList()
            dismissPendingHomeBanner()
            forceImmediateHomeApply = false
        }
    }

    private fun syncCacheEpochIfNeeded(): Boolean {
        val currentEpoch = CoverCache.cacheEpoch
        if (metadataCacheEpoch == currentEpoch) return false
        metadataCacheEpoch = currentEpoch
        cachedHomeMetadataByKey.clear()
        _previewFilms.value = emptyList()
        return true
    }

    private fun preferNewerMetadata(existing: Film, newer: Film): Film {
        return newer.mergeFrom(existing).first
    }

    private fun captureCachedHomeMetadata(rebuild: Boolean) {
        if (page != CatalogPage.HOME) return
        if (syncCacheEpochIfNeeded()) return
        val target = if (rebuild) LinkedHashMap() else LinkedHashMap(cachedHomeMetadataByKey)
        for (film in _previewFilms.value + _films.value + latestHomeFilms) {
            val key = film.libraryKey
            val existing = target[key]
            target[key] = if (existing != null) {
                if (rebuild) preferNewerMetadata(existing, film) else preferNewerMetadata(film, existing)
            } else {
                film
            }
        }
        cachedHomeMetadataByKey = target
    }

    private fun enrichFromCachedHomeMetadata(incoming: List<Film>): Pair<List<Film>, Set<String>> {
        val liveCoverKeys = incoming.mapNotNull { if (it.cover != null) it.libraryKey else null }.toSet()
        if (page != CatalogPage.HOME) return incoming to liveCoverKeys
        syncCacheEpochIfNeeded()
        if (cachedHomeMetadataByKey.isEmpty()) return incoming to liveCoverKeys
        val enriched = incoming.map { film ->
            val cached = cachedHomeMetadataByKey[film.libraryKey] ?: return@map film
            val hadLiveCover = film.cover != null
            val merged = film.mergeFrom(cached).first
            if (!hadLiveCover && merged.cover != null) {
                fallbackCoverKeys.add(merged.libraryKey)
            }
            merged
        }
        return enriched to liveCoverKeys
    }

    fun applyPendingHomeUpdates() {
        val latest = latestHomeFilms.ifEmpty { _pendingHomeFilms.value.orEmpty() }.toList()
        if (latest.isEmpty()) return
        _films.value = latest
        filmIndexByKey.clear()
        latest.forEachIndexed { idx, film -> filmIndexByKey[film.libraryKey] = idx }
        filmKeys.clear()
        filmKeys.addAll(filmIndexByKey.keys)
        _previewFilms.value = emptyList()
        stagingShortHomeFirstBatch = false
        dismissPendingHomeBanner()
        maxSeenIndex = 0
        forceImmediateHomeApply = false
        persistHomeSnapshotIfReady(latest, hasMore = _cursor.value == CatalogCursor.Recommendations)
        if (_cursor.value == CatalogCursor.Recommendations && _films.value.size < HOME_INITIAL_TARGET_COUNT) {
            loadMore()
        }
    }

    fun switchHomeDomain(newUrl: String) {
        if (page != CatalogPage.HOME || entryUrl == newUrl) return
        entryUrl = newUrl
        listStartUrl = null
        feeds = emptyList()
        _navigationGroups.value = emptyList()
        searchActionUrl = null
        searchFieldName = null
        _films.value = emptyList()
        filmIndexByKey.clear()
        _previewFilms.value = emptyList()
        cachedHomeMetadataByKey.clear()
        if (hasWebView) {
            stopLoading()
            SiteFetcher.unregister(webView)
        }
        rulesBypassedForGate = false
        HomeSnapshot.clear()
        refresh()
    }

    fun refresh() {
        forceImmediateHomeApply = true
        dismissPendingHomeBanner()
        resetRecovery()
        openFirstPage(ignoreCache = true, preserveDetail = page == CatalogPage.DETAIL && _metadata.value != null)
    }

    suspend fun refreshAndWait() {
        refresh()
        val targetGen = pageGeneration
        while (_state.value == CatalogState.Loading && pageGeneration == targetGen) {
            delay(120L)
        }
    }

    private fun openFirstPage(ignoreCache: Boolean, preserveDetail: Boolean = false) {
        cancelReading()
        if (page == CatalogPage.HOME) {
            captureCachedHomeMetadata(rebuild = true)
        }
        savedSnapshotCount = 0
        savedSnapshotNavigationGroups = emptyList()
        lastRecommendationDomKeys = emptyList()
        consecutiveDuplicatePages = 0
        maxSeenIndex = 0
        pendingPage = null
        _cursor.value = null
        completedPages.clear()
        _controls.value = null
        pageNumbers.clear()
        firstDisplayedPage = 1
        filmKeys.clear()
        resetHomeTracking()
        directoryKeys.clear()
        directoryIndexByKey.clear()
        if (page != CatalogPage.HOME && !preserveDetail) {
            _films.value = emptyList()
            filmIndexByKey.clear()
            _previewFilms.value = emptyList()
        }
        awaitingHomeBatch = true
        clickedMore = false
        if (!preserveDetail) {
            _metadata.value = null
        }
        _finishedReadingRelated.value = false
        _gateRect.value = null
        _directory.value = emptyList()
        _continuation.value = CatalogContinuationState.Idle
        _state.value = CatalogState.Loading

        val targetUrl = listStartUrl ?: entryUrl
        _currentListingUrl.value = targetUrl
        when (page) {
            CatalogPage.LISTING, CatalogPage.ACTORS, CatalogPage.TAGS -> {
                loadLinkPage(targetUrl, ignoreCache = ignoreCache)
            }
            CatalogPage.DETAIL -> {
                startDetailFastFetch(targetUrl, ignoreCache = ignoreCache)
            }
            CatalogPage.HOME -> {
                loadUrl(targetUrl, ignoreCache = true)
            }
        }
    }

    private fun loadLinkPage(url: String, ignoreCache: Boolean) {
        if (preferDirectWebView || !SiteFetcher.isAvailable) {
            loadUrl(url, ignoreCache = ignoreCache)
            return
        }
        val mode = page.mode
        val gen = pageGeneration
        fastFetchJob?.cancel()
        fastFetchJob = scope.launch {
            try {
                val fetched = SiteFetcher.fetchAndExtract(url, mode)
                if (!isActive || pageGeneration != gen) return@launch
                if (fetched?.ipBanned == true) {
                    reportFailure(SiteFetcher.IP_BANNED_USER_MESSAGE, isRateLimited = true)
                    return@launch
                }
                if (fetched != null) {
                    val decoded = decode(fetched.raw)
                    if (!isActive || pageGeneration != gen) return@launch
                    if (decoded?.listing?.ipBanned == true) {
                        reportFailure(SiteFetcher.IP_BANNED_USER_MESSAGE, isRateLimited = true)
                        return@launch
                    }
                    if (decoded != null && decoded.listing.gate != true) {
                        if (page == CatalogPage.ACTORS || page == CatalogPage.TAGS) {
                            if (decoded.directory.isNotEmpty() || decoded.listing.empty == true) {
                                receiveListing(decoded.listing, emptyList(), decoded.directory, fetched.finalUrl)
                                _state.value = CatalogState.Ready
                                return@launch
                            }
                        } else if (page == CatalogPage.LISTING) {
                            if (decoded.films.isNotEmpty() || decoded.listing.empty == true) {
                                val fallback = fallbackSearchUrl
                                fallbackSearchUrl = null
                                if (decoded.films.isEmpty() && pendingPage == null && listStartUrl == null &&
                                    fallback != null && Site.allows(fallback)
                                ) {
                                    listStartUrl = fallback
                                    open()
                                    return@launch
                                }
                                receiveListing(decoded.listing, decoded.films, emptyList(), fetched.finalUrl)
                                _state.value = CatalogState.Ready
                                return@launch
                            }
                        }
                    }
                }
                if (isActive && pageGeneration == gen) {
                    loadUrl(url, ignoreCache = ignoreCache)
                }
            } finally {
                if (pageGeneration == gen) fastFetchJob = null
            }
        }
    }

    private fun startDetailFastFetch(url: String, ignoreCache: Boolean) {
        if (!SiteFetcher.isAvailable) {
            loadUrl(url, ignoreCache = ignoreCache)
            return
        }
        val gen = pageGeneration
        fastFetchJob?.cancel()
        fastFetchJob = scope.launch {
            try {
                val fetched = SiteFetcher.fetchAndExtract(url, CatalogPage.DETAIL.mode)
                if (!isActive || pageGeneration != gen) return@launch
                if (fetched?.ipBanned == true) {
                    reportFailure(SiteFetcher.IP_BANNED_USER_MESSAGE, isRateLimited = true)
                    return@launch
                }
                if (fetched != null &&
                    UrlPathHelper.lastPathSegment(fetched.finalUrl).equals(
                        UrlPathHelper.lastPathSegment(entryUrl), ignoreCase = true
                    )
                ) {
                    val decoded = decode(fetched.raw)
                    if (!isActive || pageGeneration != gen) return@launch
                    if (decoded?.listing?.ipBanned == true) {
                        reportFailure(SiteFetcher.IP_BANNED_USER_MESSAGE, isRateLimited = true)
                        return@launch
                    }
                    val detail = decoded?.listing?.detail
                    if (decoded != null && decoded.listing.gate != true && detail != null) {
                        _metadata.value = FilmMetadata(
                            title = detail.title,
                            cover = detail.cover,
                            actors = detail.actors.filter { Site.allows(it.url) },
                            tags = detail.tags.filter { Site.allows(it.url) },
                            hasRelatedSection = detail.hasRelatedSection,
                            media = detail.media
                        )
                        val related = mergeDuplicates(decoded.films)
                        if (related.isNotEmpty()) {
                            _films.value = related
                            // 视频起播期间延后 1.2s 再拉取推荐封面，让首屏视频 Manifest 与首片独占出口带宽
                            val deferMs = if (detail.media != null) 1_200L else 0L
                            enrichRelatedChipsIfNeeded(related, delayMs = deferMs)
                        }
                        _state.value = CatalogState.Ready
                        resetRecovery()
                        if (related.isNotEmpty() || !detail.hasRelatedSection) {
                            _finishedReadingRelated.value = true
                            return@launch
                        }
                        loadUrl(url, ignoreCache = ignoreCache)
                        return@launch
                    }
                }
                if (isActive && pageGeneration == gen) {
                    loadUrl(url, ignoreCache = ignoreCache)
                }
            } finally {
                if (pageGeneration == gen) fastFetchJob = null
            }
        }
    }

    fun activate(owner: String? = null, autoLoad: Boolean = true) {
        activeOwners.add(owner ?: defaultOwner)
        if (active) return
        active = true
        retryCount = 0
        registerNetworkMonitor()
        if (!autoLoad) return

        if (needsRecovery) {
            scheduleRetry()
            return
        }

        val hasLiveWeb = hasWebView
        val webUrl = currentUrl
        val canReadWeb = hasLiveWeb && (!isPageLoading || hasCommittedDocument)

        val pending = pendingPage
        if (pending != null) {
            if (fastFetchJob != null) return
            when (pending) {
                is CatalogCursor.Link -> {
                    if (!hasLiveWeb || (webUrl != pending.url && !isPageLoading)) {
                        loadLinkPage(pending.url, ignoreCache = false)
                    } else if (canReadWeb) {
                        readPage()
                    }
                }
                CatalogCursor.Recommendations -> {
                    if (canReadWeb) readPage()
                }
            }
            return
        }

        if (_state.value != CatalogState.Ready && fastFetchJob == null) {
            val hostMismatch = page == CatalogPage.HOME &&
                (webUrl != null && !Site.matchesHost(webUrl, Site.activeHost))
            if (!hasLiveWeb || (webUrl == null && !isPageLoading) || (hostMismatch && !isPageLoading)) {
                open()
            } else if (canReadWeb) {
                readPage()
            }
        } else if (fastFetchJob == null) {
            if (page == CatalogPage.HOME && awaitingHomeBatch && canReadWeb) {
                readPage()
            } else if (page == CatalogPage.DETAIL && !_finishedReadingRelated.value) {
                if (canReadWeb) {
                    readPage()
                } else if (!hasLiveWeb) {
                    loadUrl(entryUrl, ignoreCache = false)
                }
            }
        }
    }

    fun deactivate(owner: String? = null) {
        activeOwners.remove(owner ?: defaultOwner)
        if (!active || activeOwners.isNotEmpty()) return
        active = false
        unregisterNetworkMonitor()
        retryJob?.cancel()
        retryJob = null
        _isRetrying.value = false
        cancelReading()
    }

    /**
     * GetAV 详情页「相似推荐」SSR 仅含番号链接，通过单次批量接口 `/api/recommendations/cards` 一次性补齐最多 24 部封面、标题、时长与角标，
     * 并在视频起播期间延后 1.2s 触发，避免与首屏视频流争抢带宽（同时将原 8 次详情页抓取降为 1 次）。
     */
    private fun enrichRelatedChipsIfNeeded(related: List<Film>, delayMs: Long = 0L) {
        if (page != CatalogPage.DETAIL || !SiteFetcher.isAvailable) return
        val targets = related.filter { it.cover == null && it.libraryKey !in attemptedEnrichKeys }.take(24)
        if (targets.isEmpty()) {
            if (delayMs == 0L) {
                CoverCache.prefetchFilms(related, limit = 6)
            } else {
                val gen = pageGeneration
                scope.launch {
                    delay(delayMs)
                    if (!isActive || pageGeneration != gen) return@launch
                    CoverCache.prefetchFilms(related, limit = 6)
                }
            }
            return
        }
        if (enrichRelatedJob?.isActive == true) return
        val codesParam = URLEncoder.encode(targets.joinToString(",") { it.code }, StandardCharsets.UTF_8.name())
        val cardsUrl = "https://${Site.activeHost}/api/recommendations/cards?ids=$codesParam&locale=zh"
        targets.forEach { attemptedEnrichKeys.add(it.libraryKey) }
        val gen = pageGeneration
        enrichRelatedJob = scope.launch {
            try {
                if (delayMs > 0L) {
                    delay(delayMs)
                }
                if (!isActive || pageGeneration != gen) return@launch
                val outcome = SiteFetcher.fetchJson(
                    url = cardsUrl,
                    preferredWebView = if (hasWebView) webView else null,
                    preferredUrl = currentUrl,
                    timeoutMs = 10_000L
                )
                if (!isActive || pageGeneration != gen) return@launch
                val rawBody = (outcome as? JsonFetchOutcome.Data)?.body ?: return@launch
                val envelope = runCatching { json.decodeFromString<RelatedCardsEnvelope>(rawBody) }.getOrNull()
                val movies = envelope?.movies.orEmpty()
                if (movies.isEmpty()) return@launch

                val cardByKey = movies.associateBy { it.id.lowercase(Locale.ROOT) }
                val enrichedBatch = mutableListOf<Film>()
                var changed = false
                val updated = _films.value.map { item ->
                    val movie = cardByKey[item.libraryKey] ?: return@map item
                    val cover = resolveRelatedStaticUrl(movie.localImg) ?: resolveRelatedStaticUrl(movie.img)
                    val preview = resolveRelatedStaticUrl(movie.previewVideoUrl)
                    val duration = formatRelatedDuration(movie.durationFormatted, movie.durationSeconds)
                    val badges = buildList {
                        if (!movie.localM3u8Path4k.isNullOrBlank()) add("4K")
                        if (!movie.localM3u8PathUc.isNullOrBlank() ||
                            movie.previewVideoUrl?.contains("-uc_", ignoreCase = true) == true
                        ) {
                            add("无码")
                        }
                        if (movie.subtitleLanguages?.any { it.lowercase(Locale.ROOT).startsWith("zh") } == true) {
                            add("字幕")
                        }
                    }
                    val newer = Film(
                        url = item.url,
                        title = movie.title?.takeIf { it.isNotBlank() } ?: item.title,
                        badges = badges,
                        cover = cover,
                        preview = preview,
                        duration = duration,
                        group = item.group
                    )
                    val (merged, didChange) = item.mergeFrom(newer, replaceCover = true)
                    if (didChange) {
                        changed = true
                        if (merged.cover != null) enrichedBatch.add(merged)
                    }
                    merged
                }
                if (changed) {
                    _films.value = updated
                    if (enrichedBatch.isNotEmpty()) {
                        CoverCache.prefetchFilms(enrichedBatch, limit = 12)
                    }
                }
            } finally {
                if (pageGeneration == gen) enrichRelatedJob = null
            }
        }
    }

    private fun cancelReading() {
        pageGeneration++
        readGeneration++
        readingJob?.cancel()
        readingJob = null
        fastFetchJob?.cancel()
        fastFetchJob = null
        enrichRelatedJob?.cancel()
        enrichRelatedJob = null
        attemptedEnrichKeys.clear()
    }

    override fun onPageReadyMessage(url: String) {
        if (!active || !hasWebView || fastFetchJob != null) return
        val cur = currentUrl ?: url
        if (!Site.allows(cur)) return
        if (_state.value != CatalogState.Ready || pendingPage != null ||
            (page == CatalogPage.HOME && awaitingHomeBatch) ||
            (page == CatalogPage.DETAIL && !_finishedReadingRelated.value)
        ) {
            readPage()
        }
    }

    override fun onFilmRecommendationsMessage(path: String) {
        if (!active || !hasWebView || fastFetchJob != null || page != CatalogPage.DETAIL) return
        val cur = currentUrl ?: return
        if (!Site.allows(cur)) return
        if (UrlPathHelper.lastPathSegment(cur).equals(UrlPathHelper.lastPathSegment(entryUrl), true)) {
            readPage()
        }
    }

    override fun onNavigationStarted(url: String?) {
        readGeneration++
        readingJob?.cancel()
        readingJob = null
        retryJob?.cancel()
        retryJob = null
        _isRetrying.value = false
        needsRecovery = false
        if (pendingPage == null) {
            if (_state.value != CatalogState.Website && (page != CatalogPage.DETAIL || _metadata.value == null)) {
                _state.value = CatalogState.Loading
            }
            awaitingHomeBatch = true
            if (page == CatalogPage.HOME) {
                filmKeys.clear()
                _cursor.value = null
            }
        }
    }

    override fun onNavigationCommitted(url: String?) {
        if (!active || needsRecovery || mainFrameLoadFailed || fastFetchJob != null) return
        readPage()
    }

    override fun onNavigationFinished(url: String?) {
        if (needsRecovery || mainFrameLoadFailed || fastFetchJob != null) return
        if (page == CatalogPage.HOME &&
            (readingJob != null || (_state.value == CatalogState.Ready && pendingPage == null && !awaitingHomeBatch))
        ) return
        if (page == CatalogPage.DETAIL && _finishedReadingRelated.value) return
        readPage()
    }

    override fun onMainFrameHttpError(statusCode: Int, url: String?) {
        if (!active || fastFetchJob != null) return
        if (statusCode == 429) {
            reportFailure(SiteFetcher.RATE_LIMITED_USER_MESSAGE, isRateLimited = true)
        }
    }

    override fun onNavigationFailed(description: String, isNetworkError: Boolean) {
        if (isNetworkError) {
            recover(description)
        } else {
            reportFailure(description)
        }
    }

    fun abortForExternalError(message: String, isRateLimited: Boolean = false) {
        resetRecovery()
        cancelReading()
        pendingPage = null
        _continuation.value = CatalogContinuationState.Idle
        if (page == CatalogPage.DETAIL) {
            _finishedReadingRelated.value = true
        }
        if (_state.value != CatalogState.Ready) {
            _state.value = CatalogState.Error(message, isRateLimited = isRateLimited)
        }
    }

    private fun reportFailure(description: String, isRateLimited: Boolean = false) {
        readGeneration++
        readingJob?.cancel()
        readingJob = null
        if (pendingPage != null) {
            pendingPage = null
            if (stagingShortHomeFirstBatch) {
                stagingShortHomeFirstBatch = false
                _continuation.value = CatalogContinuationState.Idle
                _state.value = CatalogState.Error(description, isRateLimited = isRateLimited)
            } else {
                _continuation.value = CatalogContinuationState.Failed(description)
            }
        } else if (page == CatalogPage.DETAIL && _metadata.value != null) {
            if (!needsRecovery) {
                _finishedReadingRelated.value = true
            }
        } else {
            if (page == CatalogPage.DETAIL) {
                _finishedReadingRelated.value = true
            }
            _state.value = CatalogState.Error(description, isRateLimited = isRateLimited)
        }
    }

    private fun recover(message: String) {
        needsRecovery = true
        reportFailure(message)
        if (retryCount >= 2 && page == CatalogPage.DETAIL && _metadata.value != null) {
            _finishedReadingRelated.value = true
        }
        scheduleRetry()
    }

    private fun resetRecovery() {
        retryJob?.cancel()
        retryJob = null
        _isRetrying.value = false
        retryCount = 0
        needsRecovery = false
    }

    private fun scheduleRetry() {
        if (!active || !needsRecovery || retryJob != null || retryCount >= 2 || !isNetworkOnline) return
        val delayMs = if (retryCount == 0) 1000L else 3000L
        _isRetrying.value = true
        retryJob = scope.launch {
            delay(delayMs)
            retryJob = null
            _isRetrying.value = false
            if (!active || !needsRecovery || !isNetworkOnline) return@launch
            retryCount++
            retryInterruptedLoad()
        }
    }

    private fun retryInterruptedLoad() {
        retryJob?.cancel()
        retryJob = null
        _isRetrying.value = false
        needsRecovery = false
        cancelReading()
        var target = pendingPage
        if (_continuation.value is CatalogContinuationState.Failed) {
            target = _cursor.value
        }
        if (target != null) {
            pendingPage = target
            _continuation.value = CatalogContinuationState.Loading
            clickedMore = false
            val targetUrl = when (target) {
                is CatalogCursor.Link -> target.url
                CatalogCursor.Recommendations -> entryUrl
            }
            loadUrl(targetUrl, ignoreCache = true)
        } else if (page == CatalogPage.DETAIL && _metadata.value != null) {
            loadUrl(entryUrl, ignoreCache = true)
        } else {
            openFirstPage(ignoreCache = true)
        }
    }

    fun openSiteVerification() {
        resetRecovery()
        val wv = webView
        enterGateMode()
        if (pendingPage != null) {
            _continuation.value = CatalogContinuationState.Verify
        } else {
            _state.value = CatalogState.Website
        }
        _verificationSheetNonce.value++
        if (currentUrl == null && !isPageLoading) {
            loadUrl(entryUrl, ignoreCache = true)
        }
        if (active && readingJob == null) {
            readPage()
        }
        // Keep wv referenced so lazy creation happened
        wv.hashCode()
    }

    private fun enterGateMode() {
        if (!hasWebView) return
        if (page == CatalogPage.HOME) {
            SiteFetcher.unregister(webView)
        }
        rulesBypassedForGate = true
    }

    private fun restoreRulesIfNeeded() {
        if (!rulesBypassedForGate) return
        rulesBypassedForGate = false
    }

    private fun receiveRecommendations(
        status: Recommendations,
        incoming: List<Film>,
        quietPolls: Int
    ): Boolean {
        val firstPage = pendingPage == null
        val settled = !status.busy && (status.more || quietPolls >= 3)
        var complete = false
        var madeProgress = false

        if (status.found && incoming.isNotEmpty() && (firstPage || (!status.busy && settled))) {
            val (dedupedIncoming, liveCoverKeys) = enrichFromCachedHomeMetadata(mergeDuplicates(incoming))
            val replaceableCoverKeys = fallbackCoverKeys.intersect(liveCoverKeys)
            val incomingDomKeys = dedupedIncoming.map { it.libraryKey }
            val domAdvanced = !firstPage && (
                incomingDomKeys.size > lastRecommendationDomKeys.size ||
                    incomingDomKeys != lastRecommendationDomKeys
                )
            val replace = firstPage && filmKeys.isEmpty() && !stagingShortHomeFirstBatch
            val currentDisplay = displayFilms()
            if (replace && currentDisplay.isNotEmpty() && !settled && dedupedIncoming.size < currentDisplay.size) {
                return false
            }

            var newlyCovered: List<Film> = emptyList()
            var appended: List<Film> = emptyList()

            if (replace) {
                val visible = currentDisplay
                val visibleByKey = visible.associateBy { it.libraryKey }
                val seenKeys = LinkedHashSet<String>()
                val newList = dedupedIncoming
                    .filter { seenKeys.add(it.libraryKey) }
                    .map { item ->
                        val existing = visibleByKey[item.libraryKey] ?: return@map item
                        val hadCover = item.cover != null
                        val merged = item.mergeFrom(existing).first
                        if (!hadCover && merged.cover != null) {
                            fallbackCoverKeys.add(merged.libraryKey)
                        }
                        merged
                    }
                latestHomeFilms = newList.toMutableList()
                latestHomeIndexByKey.clear()
                newList.forEachIndexed { idx, f -> latestHomeIndexByKey[f.libraryKey] = idx }
                latestHomeKeys.clear()
                latestHomeKeys.addAll(latestHomeIndexByKey.keys)
                appended = newList

                val targetVisibleCount = minOf(visible.size, HomeSnapshot.COUNT)
                if (visible.isNotEmpty() && status.more && newList.size < targetVisibleCount) {
                    stagingShortHomeFirstBatch = true
                    fallbackCoverKeys.removeAll(liveCoverKeys)
                    lastRecommendationDomKeys = incomingDomKeys
                    consecutiveDuplicatePages = 0
                    restoreRulesIfNeeded()
                    SiteFetcher.register(webView, currentUrl)
                    CoverCache.prefetchFilms(newList, limit = 8)
                    beginHomeRecommendationBatch()
                    return true
                }
                commitHomeFirstBatch(newList, visible, liveCoverKeys)
                if (settled) {
                    persistHomeSnapshotIfReady(latestHomeFilms, hasMore = status.more)
                }
                CoverCache.prefetchFilms(newList, limit = 8)
            } else if (stagingShortHomeFirstBatch) {
                val latestMerged = mergeIncomingFilms(
                    dedupedIncoming,
                    latestHomeFilms,
                    latestHomeIndexByKey,
                    latestHomeKeys,
                    replaceableCoverKeys
                )
                appended = latestMerged.appended
                newlyCovered = latestMerged.newlyCovered
                if (appended.isNotEmpty()) CoverCache.prefetchFilms(appended, limit = 6)
                if (newlyCovered.isNotEmpty()) CoverCache.prefetchFilms(newlyCovered, limit = 8)
            } else {
                val activeList = _films.value.toMutableList()
                val activeIndex = LinkedHashMap(filmIndexByKey)
                val merged = mergeIncomingFilms(
                    dedupedIncoming,
                    activeList,
                    activeIndex,
                    filmKeys,
                    replaceableCoverKeys
                )
                newlyCovered = merged.newlyCovered
                appended = merged.appended
                if (merged.changedExisting || appended.isNotEmpty()) {
                    _films.value = activeList
                    filmIndexByKey.clear()
                    filmIndexByKey.putAll(activeIndex)
                }
                val latestMerged = mergeIncomingFilms(
                    dedupedIncoming,
                    latestHomeFilms,
                    latestHomeIndexByKey,
                    latestHomeKeys,
                    replaceableCoverKeys
                )
                if (latestMerged.changedExisting || latestMerged.appended.isNotEmpty()) {
                    if (!deferredBannerSuppressed && deferredBaselineKeys.isNotEmpty()) {
                        val unseenCount = latestHomeFilms.count { it.libraryKey !in deferredBaselineKeys }
                        if (unseenCount > 0) {
                            _pendingHomeFilms.value = latestHomeFilms.toList()
                            _pendingHomeNewCount.value = unseenCount
                        }
                    }
                }
                if (settled) {
                    persistHomeSnapshotIfReady(
                        latestHomeFilms,
                        hasMore = status.more,
                        forceUpdate = latestMerged.enrichedFront
                    )
                }
                if (appended.isNotEmpty()) CoverCache.prefetchFilms(appended, limit = 6)
                if (newlyCovered.isNotEmpty()) CoverCache.prefetchFilms(newlyCovered, limit = 8)
            }

            fallbackCoverKeys.removeAll(liveCoverKeys)
            if (firstPage || domAdvanced || appended.isNotEmpty()) {
                lastRecommendationDomKeys = incomingDomKeys
            }
            if (appended.isNotEmpty()) {
                consecutiveDuplicatePages = 0
            } else if (domAdvanced) {
                consecutiveDuplicatePages++
            }
            if (!stagingShortHomeFirstBatch) {
                _state.value = CatalogState.Ready
            }
            restoreRulesIfNeeded()
            SiteFetcher.register(webView, currentUrl)
            madeProgress = appended.isNotEmpty() || (domAdvanced && consecutiveDuplicatePages <= MAX_CONSECUTIVE_DUPLICATE_PAGES)
            complete = settled && (firstPage || appended.isNotEmpty() || domAdvanced)
        } else if (firstPage && status.empty && quietPolls >= 3) {
            _films.value = emptyList()
            filmIndexByKey.clear()
            _previewFilms.value = emptyList()
            resetHomeTracking()
            cachedHomeMetadataByKey.clear()
            forceImmediateHomeApply = false
            filmKeys.clear()
            savedSnapshotCount = 0
            savedSnapshotNavigationGroups = emptyList()
            lastRecommendationDomKeys = emptyList()
            consecutiveDuplicatePages = 0
            HomeSnapshot.clear()
            complete = true
        }

        val reachedEnd = !firstPage && quietPolls >= 6 && (incoming.isNotEmpty() || status.empty)
        if (!complete && !reachedEnd) return false

        if (stagingShortHomeFirstBatch) {
            val visible = displayFilms()
            val targetVisibleCount = minOf(visible.size, HomeSnapshot.COUNT)
            val canContinueStaging = status.more && madeProgress && !reachedEnd && latestHomeFilms.size < targetVisibleCount
            if (canContinueStaging) {
                beginHomeRecommendationBatch()
                return true
            }
            stagingShortHomeFirstBatch = false
            val stalledShortWithMore = status.more && latestHomeFilms.size < targetVisibleCount
            if (stalledShortWithMore && visible.isNotEmpty()) {
                _films.value = visible
                filmIndexByKey.clear()
                visible.forEachIndexed { idx, f -> filmIndexByKey[f.libraryKey] = idx }
                filmKeys.clear()
                filmKeys.addAll(filmIndexByKey.keys)
                _previewFilms.value = emptyList()
                _cursor.value = CatalogCursor.Recommendations
                pendingPage = null
                _continuation.value = CatalogContinuationState.Idle
                awaitingHomeBatch = false
                clickedMore = false
                _state.value = CatalogState.Ready
                restoreRulesIfNeeded()
                SiteFetcher.register(webView, currentUrl)
                resetRecovery()
                return true
            }
            if (latestHomeFilms.isNotEmpty()) {
                val stagedLiveCovers = latestHomeFilms.mapNotNull { f ->
                    if (f.cover != null && f.libraryKey !in fallbackCoverKeys) f.libraryKey else null
                }.toSet()
                commitHomeFirstBatch(latestHomeFilms.toList(), visible, stagedLiveCovers)
                persistHomeSnapshotIfReady(latestHomeFilms, hasMore = status.more)
            }
        }

        _cursor.value = if (status.more) CatalogCursor.Recommendations else null
        pendingPage = null
        _continuation.value = CatalogContinuationState.Idle
        _gateRect.value = null
        awaitingHomeBatch = false
        clickedMore = false
        _state.value = CatalogState.Ready
        restoreRulesIfNeeded()
        SiteFetcher.register(webView, currentUrl)
        resetRecovery()

        if (status.more) {
            val needsInitialFill = _films.value.size < HOME_INITIAL_TARGET_COUNT
            val userApproachingTail = maxSeenIndex > 0 && (_films.value.size - 1 - maxSeenIndex) <= preloadThreshold
            if ((firstPage && needsInitialFill) || (madeProgress && (needsInitialFill || userApproachingTail))) {
                loadMore()
            }
        }
        return true
    }

    private suspend fun evaluateExtractor(mode: String): String? {
        val modeArg = json.encodeToString(mode)
        val hostsArg = json.encodeToString(Site.allowedHosts)
        val invokeScript = """
            (function(){
              try {
                if (typeof window.__missavExtract !== 'function') return null;
                return window.__missavExtract($modeArg, null, null, $hostsArg);
              } catch (e) {
                return "__ERR__:" + (e && e.message ? e.message : String(e));
              }
            })();
        """.trimIndent()
        val firstTry = evaluateJsString(invokeScript)
        if (firstTry != null) {
            if (firstTry.startsWith("__ERR__:")) {
                Log.e("GetAV", "Catalog extractor error mode=$mode: $firstTry")
                return null
            }
            return firstTry
        }
        evaluateJsString("${ScriptAssets.bridgeShimJs}\nwindow.__missavExtract = (${ScriptAssets.catalogJs}); 'ok';")
        val retry = evaluateJsString(invokeScript)
        if (retry != null && retry.startsWith("__ERR__:")) {
            Log.e("GetAV", "Catalog extractor retry error mode=$mode: $retry")
            return null
        }
        return retry
    }

    private fun readPage() {
        readGeneration++
        val pGen = pageGeneration
        val rGen = readGeneration
        readingJob?.cancel()
        readingJob = null
        if (!active || !hasWebView) return
        val curUrl = currentUrl
        if (_state.value == CatalogState.Ready && curUrl != null && curUrl in completedPages) {
            val pending = pendingPage
            if (pending is CatalogCursor.Link && pending.url == curUrl) {
                pendingPage = null
                _cursor.value = null
                _continuation.value = CatalogContinuationState.Idle
            }
            return
        }
        val mode = page.mode
        readingJob = scope.launch {
            try {
                var attempt = 0
                var pollsWithoutMore = 0
                var lastPollHomeKeys: List<String> = emptyList()
                var emptyResultPolls = 0
                var stableRelatedPolls = 0
                val readStartedMs = System.currentTimeMillis()

                while (isActive) {
                    if (pageGeneration != pGen || readGeneration != rGen) return@launch
                    val raw = evaluateExtractor(mode)
                    val decoded = if (raw != null) decode(raw) else null
                    if (!isActive || pageGeneration != pGen || readGeneration != rGen) return@launch

                    if (decoded != null) {
                        val listing = decoded.listing
                        if (listing.ipBanned == true) {
                            reportFailure(SiteFetcher.IP_BANNED_USER_MESSAGE, isRateLimited = true)
                            return@launch
                        }
                        val filmsList = decoded.films
                        emptyResultPolls = if (listing.emptyResults == true) emptyResultPolls + 1 else 0

                        if (page == CatalogPage.HOME && listing.home != null) {
                            val recommendations = listing.home
                            feeds = decoded.feeds
                            if (decoded.navigationGroups.isNotEmpty() && decoded.navigationGroups != _navigationGroups.value) {
                                _navigationGroups.value = decoded.navigationGroups
                                if (savedSnapshotCount > 0 && latestHomeFilms.isNotEmpty()) {
                                    persistHomeSnapshotIfReady(
                                        latestHomeFilms,
                                        hasMore = recommendations.more,
                                        forceUpdate = true
                                    )
                                }
                            }
                            searchActionUrl = listing.searchAction?.takeIf { Site.allows(it) }
                            searchFieldName = listing.searchField
                            val hasRealHomeSignal = recommendations.found || filmsList.isNotEmpty() || recommendations.empty
                            if (_state.value == CatalogState.Website && hasRealHomeSignal) {
                                _state.value = CatalogState.Loading
                                _gateRect.value = null
                                attempt = 0
                            }
                            if (_continuation.value == CatalogContinuationState.Verify && hasRealHomeSignal) {
                                _continuation.value = CatalogContinuationState.Loading
                                _gateRect.value = null
                                clickedMore = false
                                attempt = 0
                            }
                            val currentPollKeys = filmsList.map { it.libraryKey }
                            val homeListUnchanged = currentPollKeys == lastPollHomeKeys
                            lastPollHomeKeys = currentPollKeys
                            pollsWithoutMore = if (recommendations.found && !recommendations.more && !recommendations.busy && homeListUnchanged) {
                                pollsWithoutMore + 1
                            } else {
                                0
                            }
                            val firstPage = pendingPage == null
                            if (receiveRecommendations(recommendations, filmsList, pollsWithoutMore)) return@launch
                            if (recommendations.more && !recommendations.busy && !clickedMore &&
                                (!firstPage || (filmKeys.isEmpty() && attempt >= 3))
                            ) {
                                val action = evaluateExtractor("advanceRecommendations")
                                if (!isActive || pageGeneration != pGen || readGeneration != rGen) return@launch
                                clickedMore = action == "clicked"
                            }
                        } else if (page == CatalogPage.DETAIL && listing.detail != null &&
                            UrlPathHelper.lastPathSegment(currentUrl.orEmpty()).equals(
                                UrlPathHelper.lastPathSegment(entryUrl), ignoreCase = true
                            )
                        ) {
                            val detail = listing.detail
                            if (_state.value == CatalogState.Website) attempt = 0
                            restoreRulesIfNeeded()
                            _metadata.value = FilmMetadata(
                                title = detail.title,
                                cover = detail.cover,
                                actors = detail.actors.filter { Site.allows(it.url) },
                                tags = detail.tags.filter { Site.allows(it.url) },
                                hasRelatedSection = detail.hasRelatedSection,
                                media = detail.media ?: _metadata.value?.media
                            )
                            val incomingRelated = mergeDuplicates(filmsList)
                            val existingByKey = _films.value.associateBy { it.libraryKey }
                            val related = incomingRelated.map { fresh ->
                                val prev = existingByKey[fresh.libraryKey]
                                if (prev != null) prev.mergeFrom(fresh).first else fresh
                            }
                            if (related.isNotEmpty() && related == _films.value) {
                                stableRelatedPolls++
                            } else {
                                stableRelatedPolls = 0
                                if (related.isNotEmpty()) {
                                    _films.value = related
                                    CoverCache.prefetchFilms(related, limit = 6)
                                    enrichRelatedChipsIfNeeded(related)
                                }
                            }
                            _state.value = CatalogState.Ready
                            _gateRect.value = null
                            resetRecovery()
                            if (related.isNotEmpty() && stableRelatedPolls >= 2) {
                                _finishedReadingRelated.value = true
                                return@launch
                            }
                        } else if (page == CatalogPage.ACTORS || page == CatalogPage.TAGS) {
                            val entries = decoded.directory
                            if (entries.isNotEmpty() || listing.empty == true) {
                                restoreRulesIfNeeded()
                                receiveListing(listing, emptyList(), entries, currentUrl)
                                _state.value = CatalogState.Ready
                                return@launch
                            }
                        } else if (page == CatalogPage.LISTING &&
                            (filmsList.isNotEmpty() || listing.empty == true || emptyResultPolls >= 3)
                        ) {
                            val fallback = fallbackSearchUrl
                            fallbackSearchUrl = null
                            if (filmsList.isEmpty() && pendingPage == null && listStartUrl == null &&
                                fallback != null && Site.allows(fallback)
                            ) {
                                listStartUrl = fallback
                                open()
                                return@launch
                            }
                            restoreRulesIfNeeded()
                            receiveListing(listing, filmsList, emptyList(), currentUrl)
                            _state.value = CatalogState.Ready
                            return@launch
                        }

                        if (listing.gate == true) {
                            enterGateMode()
                            if (_gateRect.value != listing.gateRect) {
                                _gateRect.value = listing.gateRect
                            }
                            if (pendingPage != null) {
                                val entering = _continuation.value != CatalogContinuationState.Verify
                                _continuation.value = CatalogContinuationState.Verify
                                if (entering) _verificationSheetNonce.value++
                            } else {
                                val entering = _state.value != CatalogState.Website
                                _state.value = CatalogState.Website
                                if (entering) _verificationSheetNonce.value++
                            }
                        }
                    }

                    if (!isActive || pageGeneration != pGen || readGeneration != rGen) return@launch
                    attempt++
                    val elapsedSec = (System.currentTimeMillis() - readStartedMs) / 1000.0
                    if (pendingPage != null) {
                        if (elapsedSec >= 18.0 && _continuation.value != CatalogContinuationState.Verify) {
                            if (page == CatalogPage.HOME) recover("未能载入更多推荐。")
                            else reportFailure("未能读取更多内容。")
                            return@launch
                        }
                    } else if (page == CatalogPage.HOME) {
                        if (elapsedSec >= 18.0 && _state.value != CatalogState.Website) {
                            recover("暂时无法载入站点的推荐影片。")
                            return@launch
                        }
                    } else if (page != CatalogPage.LISTING) {
                        val timeout = if (page == CatalogPage.DETAIL) {
                            if (_metadata.value?.hasRelatedSection == true) 18.0 else 12.0
                        } else 14.0
                        if (elapsedSec >= timeout && _state.value != CatalogState.Website) {
                            if (page == CatalogPage.DETAIL && _state.value == CatalogState.Ready) {
                                _finishedReadingRelated.value = true
                            }
                            if (_state.value != CatalogState.Ready) {
                                _state.value = CatalogState.Error(
                                    if (page == CatalogPage.DETAIL) "暂时无法读取这部影片的详细资料。"
                                    else "暂时无法读取站点目录。"
                                )
                            }
                            return@launch
                        }
                    } else if (elapsedSec >= 16.0 && _state.value != CatalogState.Website) {
                        reportFailure("暂时无法读取影片列表，请重试。")
                        return@launch
                    }

                    val intervalMs = when {
                        attempt < 4 -> 250L
                        attempt < 8 -> 600L
                        else -> 1200L
                    }
                    delay(intervalMs)
                }
            } finally {
                if (readGeneration == rGen) readingJob = null
            }
        }
    }

    private fun receiveListing(
        listing: ListingPayload,
        incomingFilms: List<Film>,
        incomingEntries: List<CatalogLink>,
        resolvedUrl: String?
    ) {
        resetRecovery()
        val appending = pendingPage != null
        if (!appending) {
            filmKeys.clear()
            filmIndexByKey.clear()
            directoryKeys.clear()
            directoryIndexByKey.clear()
            pageNumbers.clear()
        }
        val mergedFilms = mergeDuplicates(incomingFilms)
        val mergedEntries = mergeDirectoryDuplicates(incomingEntries)
        var newlyCovered: List<Film> = emptyList()
        var newlyPortraited: List<CatalogLink> = emptyList()
        val newFilms: List<Film>
        val newEntries: List<CatalogLink>

        if (appending) {
            val updatedFilms = _films.value.toMutableList()
            val filmMerge = mergeIncomingFilms(mergedFilms, updatedFilms, filmIndexByKey, filmKeys)
            newlyCovered = filmMerge.newlyCovered
            newFilms = filmMerge.appended
            if (filmMerge.changedExisting || newFilms.isNotEmpty()) {
                _films.value = updatedFilms
            }

            val updatedEntries = _directory.value.toMutableList()
            val dirMerge = mergeIncomingDirectory(mergedEntries, updatedEntries, directoryIndexByKey, directoryKeys)
            newlyPortraited = dirMerge.newlyPortraited
            newEntries = dirMerge.appended
            if (dirMerge.changedExisting || newEntries.isNotEmpty()) {
                _directory.value = updatedEntries
            }
        } else {
            newFilms = mergedFilms.filter { filmKeys.add(it.libraryKey) }
            newEntries = mergedEntries.filter { directoryKeys.add(it.directoryKey) }
            _films.value = newFilms
            newFilms.forEachIndexed { idx, f -> filmIndexByKey[f.libraryKey] = idx }
            _directory.value = newEntries
            newEntries.forEachIndexed { idx, item -> directoryIndexByKey[item.directoryKey] = idx }
        }

        listing.controls?.let { ctrl ->
            _controls.value = ctrl
            if (!appending) firstDisplayedPage = ctrl.currentPage
            newFilms.forEach { pageNumbers[it.id] = ctrl.currentPage }
            newEntries.forEach { pageNumbers[it.id] = ctrl.currentPage }
        }

        if (newFilms.isNotEmpty()) CoverCache.prefetchFilms(newFilms, limit = 8)
        if (newlyCovered.isNotEmpty()) CoverCache.prefetchFilms(newlyCovered, limit = 8)
        if (page == CatalogPage.ACTORS) {
            if (newEntries.isNotEmpty()) CoverCache.prefetchPortraits(newEntries, limit = 10)
            if (newlyPortraited.isNotEmpty()) CoverCache.prefetchPortraits(newlyPortraited, limit = 10)
        }

        val pending = pendingPage
        if (pending is CatalogCursor.Link) {
            completedPages.add(pending.url)
        } else {
            completedPages.add(listStartUrl ?: entryUrl)
        }
        if (resolvedUrl != null) completedPages.add(resolvedUrl)

        _cursor.value = listing.next?.takeIf { Site.allows(it) && it !in completedPages }
            ?.let { CatalogCursor.Link(it) }
        pendingPage = null
        _continuation.value = CatalogContinuationState.Idle
        _gateRect.value = null

        val addedAny = newFilms.isNotEmpty() || newEntries.isNotEmpty()
        val currentCount = if (page == CatalogPage.ACTORS || page == CatalogPage.TAGS) {
            _directory.value.size
        } else {
            _films.value.size
        }
        if (addedAny && _cursor.value != null && maxSeenIndex > 0 && (currentCount - 1 - maxSeenIndex) <= preloadThreshold) {
            loadMore()
        }
    }

    private suspend fun decode(raw: String): DecodedListing? = withContext(Dispatchers.Default) {
        val listing = runCatching { json.decodeFromString<ListingPayload>(raw) }
            .onFailure { Log.e("GetAV", "Catalog decode failed: ${it.message}") }
            .getOrNull() ?: return@withContext null
        val filmsList = listing.films.filter { Site.allows(it.url) }
        val directoryList = listing.directory.orEmpty().filter { Site.allows(it.url) }
        val feedsList = listing.feeds.orEmpty().filter { Site.allows(it.url) }
        val navGroups = sanitizeNavigationGroups(listing.navigationGroups.orEmpty())
        DecodedListing(listing, filmsList, directoryList, feedsList, navGroups)
    }

    private fun registerNetworkMonitor() {
        if (networkCallback != null) return
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch {
                    val wasOffline = !isNetworkOnline
                    isNetworkOnline = true
                    retryCount = 0
                    if (needsRecovery) {
                        scheduleRetry()
                    } else if (wasOffline && (_state.value == CatalogState.Loading || _continuation.value == CatalogContinuationState.Loading)) {
                        retryInterruptedLoad()
                    }
                }
            }

            override fun onLost(network: Network) {
                scope.launch {
                    val activeNet = cm.activeNetwork
                    val caps = activeNet?.let { cm.getNetworkCapabilities(it) }
                    isNetworkOnline = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                }
            }
        }
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            cm.registerNetworkCallback(req, cb)
            networkCallback = cb
        }
    }

    private fun unregisterNetworkMonitor() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    override fun destroy() {
        deactivate(defaultOwner)
        activeOwners.clear()
        unregisterNetworkMonitor()
        if (page == CatalogPage.HOME && hasWebView) {
            SiteFetcher.unregister(webView)
        }
        scope.cancel()
        super.destroy()
    }

    companion object {
        private const val HOME_INITIAL_TARGET_COUNT = 24
        private const val MAX_CONSECUTIVE_DUPLICATE_PAGES = 3
        private const val STATIC_CDN_ORIGIN = "https://static.worldstatic.com"

        private fun resolveRelatedStaticUrl(raw: String?): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty() || trimmed.contains("placeholder.", ignoreCase = true)) return null
            if (trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
                return trimmed
            }
            if (trimmed.startsWith("/")) {
                return STATIC_CDN_ORIGIN + trimmed
            }
            return null
        }

        private fun formatRelatedDuration(formatted: String?, seconds: Double?): String? {
            if (!formatted.isNullOrBlank()) {
                var clean = formatted.replace(Regex("""\.\d+$"""), "")
                if (clean.startsWith("0") && clean.length >= 8 && clean[1] != ':') {
                    clean = clean.drop(1)
                }
                if (clean.isNotEmpty()) return clean
            }
            if (seconds == null || !seconds.isFinite() || seconds <= 0.0) return null
            val total = seconds.roundToInt()
            val h = total / 3600
            val m = (total % 3600) / 60
            val s = total % 60
            return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
            else String.format(Locale.ROOT, "%d:%02d", m, s)
        }

        fun withPageNumber(rawUrl: String, pageNumber: Int): String? {
            if (pageNumber <= 0) return null
            return replaceQueryParam(rawUrl, "page", pageNumber.toString())
        }

        private fun replaceQueryParam(rawUrl: String, name: String, value: String): String? {
            val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return null
            val authority = uri.rawAuthority ?: return null
            val existing = uri.rawQuery.orEmpty()
                .split('&')
                .filter { it.isNotEmpty() }
                .filterNot { it.substringBefore('=') == name }
            val updatedQuery = (existing + "$name=$value").joinToString("&")
            return "${uri.scheme}://$authority${uri.rawPath.orEmpty()}?$updatedQuery"
        }

        private fun mergeIncomingFilms(
            deduped: List<Film>,
            list: MutableList<Film>,
            indexByKey: MutableMap<String, Int>,
            filmKeys: MutableSet<String>,
            replaceableCoverKeys: Set<String> = emptySet()
        ): MergeFilmsResult {
            var changedExisting = false
            var enrichedFront = false
            val newlyCovered = mutableListOf<Film>()
            val appended = mutableListOf<Film>()
            for (candidate in deduped) {
                val key = candidate.libraryKey
                val idx = indexByKey[key]
                if (idx != null && idx < list.size) {
                    val previousCover = list[idx].cover
                    val (merged, changed) = list[idx].mergeFrom(candidate, replaceCover = key in replaceableCoverKeys)
                    if (changed) {
                        list[idx] = merged
                        changedExisting = true
                        if (idx < HomeSnapshot.COUNT) enrichedFront = true
                        if (merged.cover != null && (previousCover == null || previousCover != merged.cover)) {
                            newlyCovered.add(merged)
                        }
                    }
                } else if (filmKeys.add(key)) {
                    indexByKey[key] = list.size
                    list.add(candidate)
                    appended.add(candidate)
                }
            }
            return MergeFilmsResult(changedExisting, enrichedFront, newlyCovered, appended)
        }

        private fun mergeIncomingDirectory(
            deduped: List<CatalogLink>,
            list: MutableList<CatalogLink>,
            indexByKey: MutableMap<String, Int>,
            directoryKeys: MutableSet<String>
        ): MergeDirResult {
            var changedExisting = false
            val newlyPortraited = mutableListOf<CatalogLink>()
            val appended = mutableListOf<CatalogLink>()
            for (candidate in deduped) {
                val key = candidate.directoryKey
                val idx = indexByKey[key]
                if (idx != null && idx < list.size) {
                    val hadPortrait = list[idx].portrait != null
                    val (merged, changed) = list[idx].mergeFrom(candidate)
                    if (changed) {
                        list[idx] = merged
                        changedExisting = true
                        if (!hadPortrait && merged.portrait != null) {
                            newlyPortraited.add(merged)
                        }
                    }
                } else if (directoryKeys.add(key)) {
                    indexByKey[key] = list.size
                    list.add(candidate)
                    appended.add(candidate)
                }
            }
            return MergeDirResult(changedExisting, newlyPortraited, appended)
        }

        private fun mergeDuplicates(incoming: List<Film>): List<Film> {
            val result = ArrayList<Film>(incoming.size)
            val indexByKey = HashMap<String, Int>()
            for (film in incoming) {
                val key = film.libraryKey
                val existing = indexByKey[key]
                if (existing != null) {
                    result[existing] = result[existing].mergeFrom(film).first
                } else {
                    indexByKey[key] = result.size
                    result.add(film)
                }
            }
            return result
        }

        private fun mergeDirectoryDuplicates(incoming: List<CatalogLink>): List<CatalogLink> {
            val result = ArrayList<CatalogLink>(incoming.size)
            val indexByKey = HashMap<String, Int>()
            for (item in incoming) {
                val key = item.directoryKey
                val existing = indexByKey[key]
                if (existing != null) {
                    result[existing] = result[existing].mergeFrom(item).first
                } else {
                    indexByKey[key] = result.size
                    result.add(item)
                }
            }
            return result
        }

        private fun sanitizeNavigationGroups(
            groups: List<NavigationGroup>,
            matchingHost: String? = null
        ): List<NavigationGroup> {
            fun permits(url: String): Boolean {
                if (!Site.allows(url)) return false
                if (matchingHost != null) return Site.matchesHost(url, matchingHost)
                return true
            }
            val seen = LinkedHashSet<String>()
            return groups.mapNotNull { group ->
                val name = group.name.trim()
                if (name.isEmpty() || !seen.add(name)) return@mapNotNull null
                val children = group.children.filter { permits(it.url) }
                val directUrl = group.url?.takeIf(::permits)
                if (children.isEmpty() && directUrl == null) return@mapNotNull null
                NavigationGroup(
                    name = name,
                    url = if (children.isEmpty()) directUrl else null,
                    children = children
                )
            }
        }
    }
}
