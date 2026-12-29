package io.github.tanzhenglian.getav.android.data

import android.webkit.WebView
import io.github.tanzhenglian.getav.android.model.CatalogLink
import io.github.tanzhenglian.getav.android.ui.components.ActiveFilterChip
import io.github.tanzhenglian.getav.android.web.JsonFetchOutcome
import io.github.tanzhenglian.getav.android.web.SiteFetcher
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

enum class ActorSortMode(val apiSortValue: String, val title: String) {
    POPULAR("popular", "最热"),
    MOVIES("movies", "作品最多"),
    LATEST("latest", "最新"),
    ALPHABET("popular", "A-Z")
}

enum class ActorGender(val queryValue: String, val title: String) {
    FEMALE("2", "女优"),
    MALE("1", "男优")
}

enum class ActorActiveFilter(val queryValue: String, val title: String) {
    ALL("", "全部"),
    RECENT_3M("3m", "近3个月"),
    RECENT_1Y("1y", "近1年")
}

enum class ActorAgeFilter(val queryValue: String, val title: String, val shortTitle: String) {
    ALL("", "全部", "全部"),
    AGE_18_24("18-24", "18–24 岁", "18-24"),
    AGE_25_29("25-29", "25–29 岁", "25-29"),
    AGE_30_34("30-34", "30–34 岁", "30-34"),
    AGE_35_PLUS("35+", "35 岁以上", "35+")
}

enum class ActorHeightFilter(val queryValue: String, val title: String, val shortTitle: String) {
    ALL("", "全部", "全部"),
    SHORT("short", "<155cm", "<155"),
    MEDIUM("medium", "155-164cm", "155-164"),
    TALL("tall", "≥165cm", "≥165")
}

enum class ActorBustFilter(val queryValue: String, val title: String, val shortTitle: String) {
    ALL("", "全部", "全部"),
    SMALL("small", "<84cm", "<84"),
    MEDIUM("medium", "84-91cm", "84-91"),
    LARGE("large", "≥92cm", "≥92")
}

data class ActorFilterState(
    val gender: ActorGender = ActorGender.FEMALE,
    val active: ActorActiveFilter = ActorActiveFilter.ALL,
    val age: ActorAgeFilter = ActorAgeFilter.ALL,
    val height: ActorHeightFilter = ActorHeightFilter.ALL,
    val bust: ActorBustFilter = ActorBustFilter.ALL
) {
    val effectiveBust: ActorBustFilter
        get() = if (gender == ActorGender.MALE) ActorBustFilter.ALL else bust

    val isDefault: Boolean
        get() = gender == ActorGender.FEMALE &&
            active == ActorActiveFilter.ALL &&
            age == ActorAgeFilter.ALL &&
            height == ActorHeightFilter.ALL &&
            effectiveBust == ActorBustFilter.ALL

    val activeFilterCount: Int
        get() {
            var count = 0
            if (gender != ActorGender.FEMALE) count++
            if (active != ActorActiveFilter.ALL) count++
            if (age != ActorAgeFilter.ALL) count++
            if (height != ActorHeightFilter.ALL) count++
            if (effectiveBust != ActorBustFilter.ALL) count++
            return count
        }

    val cacheKey: String
        get() = "${gender.queryValue}|${active.queryValue}|${age.queryValue}|${height.queryValue}|${effectiveBust.queryValue}"

    fun activeChips(): List<ActiveFilterChip> {
        val chips = mutableListOf<ActiveFilterChip>()
        if (gender != ActorGender.FEMALE) {
            chips.add(ActiveFilterChip("gender", gender.title))
        }
        if (active != ActorActiveFilter.ALL) {
            chips.add(ActiveFilterChip("active", active.title))
        }
        if (age != ActorAgeFilter.ALL) {
            chips.add(ActiveFilterChip("age", "${age.shortTitle}岁"))
        }
        if (height != ActorHeightFilter.ALL) {
            chips.add(ActiveFilterChip("height", "身高 ${height.shortTitle}"))
        }
        if (effectiveBust != ActorBustFilter.ALL) {
            chips.add(ActiveFilterChip("bust", "胸围 ${effectiveBust.shortTitle}"))
        }
        return chips
    }

    fun sanitized(): ActorFilterState {
        return if (gender == ActorGender.MALE) copy(bust = ActorBustFilter.ALL) else this
    }

    fun removingChip(id: String): ActorFilterState = when (id) {
        "gender" -> copy(gender = ActorGender.FEMALE)
        "active" -> copy(active = ActorActiveFilter.ALL)
        "age" -> copy(age = ActorAgeFilter.ALL)
        "height" -> copy(height = ActorHeightFilter.ALL)
        "bust" -> copy(bust = ActorBustFilter.ALL)
        else -> this
    }
}

sealed class StarsFetchOutcome {
    data class Success(val result: StarsApiClient.PageResult) : StarsFetchOutcome()
    data class NeedsWebSession(val reason: String) : StarsFetchOutcome()
    data class IpBanned(val message: String) : StarsFetchOutcome()
    data class Failed(val message: String) : StarsFetchOutcome()
}

/**
 * GetAV `/api/stars` JSON 接口客户端：支持排序、多维筛选与全库演员搜索（每页最多 100 位）。
 */
object StarsApiClient {
    const val PAGE_SIZE = 100
    const val ASSET_ORIGIN = "https://static.worldstatic.com"

    @Serializable
    private data class ResponseEnvelope(
        val success: Boolean? = null,
        val data: Payload? = null
    )

    @Serializable
    private data class Payload(
        val stars: List<StarRecord> = emptyList(),
        val pagination: Pagination = Pagination()
    )

    @Serializable
    private data class StarRecord(
        val id: String = "",
        val name: String = "",
        val originalName: String? = null,
        val avatar: String? = null,
        val localAvatar: String? = null
    )

    @Serializable
    private data class Pagination(
        val page: Int = 1,
        val limit: Int = PAGE_SIZE,
        val total: Int = 0,
        val totalPages: Int = 0
    )

    data class PageResult(
        val actors: List<CatalogLink>,
        val cacheItems: List<ActorDirectoryCache.Item>,
        val page: Int,
        val total: Int,
        val totalPages: Int
    )

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    fun buildUrl(
        host: String,
        page: Int,
        limit: Int = PAGE_SIZE,
        sort: String,
        filters: ActorFilterState,
        search: String? = null
    ): String {
        val params = mutableListOf(
            "page" to maxOf(1, page).toString(),
            "limit" to limit.coerceIn(1, PAGE_SIZE).toString(),
            "locale" to "zh",
            "gender" to filters.gender.queryValue,
            "sort" to sort
        )
        val cleanSearch = search?.trim()
        if (!cleanSearch.isNullOrEmpty()) {
            params.add("search" to cleanSearch)
        }
        if (filters.active != ActorActiveFilter.ALL) {
            params.add("active" to filters.active.queryValue)
        }
        if (filters.age != ActorAgeFilter.ALL) {
            params.add("age" to filters.age.queryValue)
        }
        if (filters.height != ActorHeightFilter.ALL) {
            params.add("height" to filters.height.queryValue)
        }
        if (filters.effectiveBust != ActorBustFilter.ALL) {
            params.add("bust" to filters.effectiveBust.queryValue)
        }
        val query = params.joinToString("&") { (k, v) ->
            "${encodeQuery(k)}=${encodeQuery(v)}"
        }
        return "https://$host/api/stars?$query"
    }

    fun resolveAvatarUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("/")) {
            return ASSET_ORIGIN + trimmed
        }
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        return if (scheme == "https" || scheme == "http") trimmed else null
    }

    fun catalogLink(id: String, name: String, avatarRaw: String?, host: String): CatalogLink? {
        val cleanId = id.trim()
        val cleanName = name.trim()
        if (cleanId.isEmpty() || cleanName.isEmpty()) return null
        return CatalogLink(
            name = cleanName,
            url = "https://$host/zh/stars/$cleanId",
            portrait = resolveAvatarUrl(avatarRaw)
        )
    }

    fun decode(body: String, host: String): PageResult? {
        val envelope = runCatching {
            json.decodeFromString<ResponseEnvelope>(body)
        }.getOrNull() ?: return null
        val payload = envelope.data ?: return null

        val actors = ArrayList<CatalogLink>(payload.stars.size)
        val cacheItems = ArrayList<ActorDirectoryCache.Item>(payload.stars.size)
        for (star in payload.stars) {
            val displayName = star.name.trim().ifEmpty { star.originalName?.trim().orEmpty() }
            val rawAvatar = star.localAvatar?.takeIf { it.isNotBlank() } ?: star.avatar
            val link = catalogLink(star.id, displayName, rawAvatar, host) ?: continue
            actors.add(link)
            cacheItems.add(ActorDirectoryCache.Item(id = star.id.trim(), name = link.name, avatar = rawAvatar))
        }
        return PageResult(
            actors = actors,
            cacheItems = cacheItems,
            page = payload.pagination.page,
            total = payload.pagination.total,
            totalPages = payload.pagination.totalPages
        )
    }

    suspend fun fetchPage(
        page: Int,
        limit: Int = PAGE_SIZE,
        sort: String,
        filters: ActorFilterState,
        search: String? = null,
        preferredWebView: WebView? = null,
        preferredUrl: String? = null
    ): StarsFetchOutcome {
        val host = Site.activeHost
        val url = buildUrl(host, page, limit, sort, filters, search)
        val outcome = SiteFetcher.fetchJson(
            url = url,
            preferredWebView = preferredWebView,
            preferredUrl = preferredUrl
        )
        return when (outcome) {
            is JsonFetchOutcome.Data -> {
                val decoded = decode(outcome.body, host)
                if (decoded != null) StarsFetchOutcome.Success(decoded)
                else StarsFetchOutcome.Failed("演员列表解析失败")
            }
            is JsonFetchOutcome.IpBanned -> StarsFetchOutcome.IpBanned(outcome.message)
            is JsonFetchOutcome.NeedsWebSession -> {
                if (preferredWebView != null) {
                    delay(650L)
                    when (val retry = SiteFetcher.fetchJson(url, preferredWebView, preferredUrl)) {
                        is JsonFetchOutcome.Data -> {
                            val decoded = decode(retry.body, host)
                            if (decoded != null) StarsFetchOutcome.Success(decoded)
                            else StarsFetchOutcome.Failed("演员列表解析失败")
                        }
                        is JsonFetchOutcome.IpBanned -> StarsFetchOutcome.IpBanned(retry.message)
                        is JsonFetchOutcome.NeedsWebSession -> StarsFetchOutcome.NeedsWebSession(retry.reason)
                        is JsonFetchOutcome.HttpError -> StarsFetchOutcome.Failed("站点返回 HTTP ${retry.code}")
                        is JsonFetchOutcome.Failed -> StarsFetchOutcome.Failed(retry.message)
                    }
                } else {
                    StarsFetchOutcome.NeedsWebSession(outcome.reason)
                }
            }
            is JsonFetchOutcome.HttpError -> StarsFetchOutcome.Failed("站点返回 HTTP ${outcome.code}")
            is JsonFetchOutcome.Failed -> StarsFetchOutcome.Failed(outcome.message)
        }
    }

    private fun encodeQuery(raw: String): String {
        return URLEncoder.encode(raw, Charsets.UTF_8.name()).replace("+", "%20")
    }
}
