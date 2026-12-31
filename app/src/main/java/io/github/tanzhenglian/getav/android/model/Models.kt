package io.github.tanzhenglian.getav.android.model

import kotlinx.serialization.Serializable
import java.net.URI
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

object UrlPathHelper {
    fun lastPathSegment(rawUrl: String): String {
        val path = runCatching { URI(rawUrl).path }.getOrNull().orEmpty()
        return path.trimEnd('/').substringAfterLast('/', "")
    }

    fun pathSegments(rawUrl: String): List<String> {
        val path = runCatching { URI(rawUrl).path }.getOrNull().orEmpty()
        return path.split('/').filter { it.isNotEmpty() }
    }

    fun directoryKey(rawUrl: String): String {
        val segments = pathSegments(rawUrl)
        return segments.takeLast(2).joinToString("/")
    }
}

@Serializable
data class Film(
    val url: String,
    val title: String,
    val badges: List<String> = emptyList(),
    val cover: String? = null,
    val preview: String? = null,
    val duration: String? = null,
    val group: String = "大家正在看"
) {
    val id: String get() = url
    val code: String get() = UrlPathHelper.lastPathSegment(url).uppercase(Locale.ROOT)
    val libraryKey: String get() = UrlPathHelper.lastPathSegment(url).lowercase(Locale.ROOT)

    /**
     * 合并同一影片后续补齐的封面、标题、时长与标签；
     * replaceCover 为 true 时允许用本轮实时有效封面替换缓存兜底封面。
     */
    fun mergeFrom(newer: Film, replaceCover: Boolean = false): Pair<Film, Boolean> {
        var changed = false
        var nextCover = cover
        var nextPreview = preview
        var nextTitle = title
        var nextBadges = badges
        var nextDuration = duration

        if (newer.cover != null && (nextCover == null || (replaceCover && nextCover != newer.cover))) {
            nextCover = newer.cover
            changed = true
        }
        if (nextPreview == null && newer.preview != null) {
            nextPreview = newer.preview
            changed = true
        }
        val isTruncated = nextTitle.endsWith("…") || nextTitle.endsWith("...")
        val newerIsTruncated = newer.title.endsWith("…") || newer.title.endsWith("...")
        val shouldUpgradeTitle = newer.title.isNotEmpty() && newer.title != newer.code && (
            nextTitle.isEmpty() || nextTitle == code ||
                (isTruncated && !newerIsTruncated && newer.title.length > nextTitle.length)
            )
        if (shouldUpgradeTitle) {
            nextTitle = newer.title
            changed = true
        }
        if (nextBadges.isEmpty() && newer.badges.isNotEmpty()) {
            nextBadges = newer.badges
            changed = true
        }
        if (nextDuration == null && newer.duration != null) {
            nextDuration = newer.duration
            changed = true
        }
        return if (changed) {
            copy(
                title = nextTitle,
                badges = nextBadges,
                cover = nextCover,
                preview = nextPreview,
                duration = nextDuration
            ) to true
        } else {
            this to false
        }
    }
}

@Serializable
data class CatalogLink(
    val name: String,
    val url: String,
    val portrait: String? = null
) {
    val id: String get() = url
    val directoryKey: String get() = UrlPathHelper.directoryKey(url)

    fun mergeFrom(newer: CatalogLink): Pair<CatalogLink, Boolean> {
        var changed = false
        var nextPortrait = portrait
        var nextName = name
        if (nextPortrait == null && newer.portrait != null) {
            nextPortrait = newer.portrait
            changed = true
        }
        if (nextName.isEmpty() && newer.name.isNotEmpty()) {
            nextName = newer.name
            changed = true
        }
        return if (changed) {
            copy(name = nextName, portrait = nextPortrait) to true
        } else {
            this to false
        }
    }
}

@Serializable
data class NavigationGroup(
    val name: String,
    val url: String? = null,
    val children: List<CatalogLink> = emptyList()
) {
    val id: String get() = name
}

@Serializable
data class ResolvedSubtitleTrack(
    val url: String,
    val label: String = "字幕",
    val lang: String = "zh"
)

@Serializable
data class ResolvedFilmMedia(
    val url: String,
    val masterPlaylist: String? = null,
    val isHls: Boolean = true,
    val subtitles: List<ResolvedSubtitleTrack> = emptyList(),
    val subDiag: String? = null
)

@Serializable
data class FilmMetadata(
    val title: String? = null,
    val cover: String? = null,
    val actors: List<CatalogLink> = emptyList(),
    val tags: List<CatalogLink> = emptyList(),
    val hasRelatedSection: Boolean = false,
    val media: ResolvedFilmMedia? = null
)

enum class CatalogPage(val mode: String) {
    HOME("home"),
    LISTING("listing"),
    DETAIL("detail"),
    ACTORS("actors"),
    TAGS("tags")
}

enum class BrowseChannel(val slug: String, val title: String) {
    RECENT("latest?sort=uploadDate&page=1", "最近更新"),
    HOT("hot", "热门影片"),
    CENSORED("censored", "有码"),
    UNCENSORED("uncensored", "无码"),
    UNCENSORED_LEAK("censored?source=uc&sort=latest&page=1", "AI 去码"),
    SUBTITLE("subtitle?type=refined&page=1", "精校字幕"),
    FOUR_K("4k", "4K 超清"),
    ACTORS("stars", "演员"),
    TAGS("genres", "题材分类"),
    STUDIOS("studios", "片商"),
    SERIES("series", "系列"),
    CODES("codes", "番号前缀"),
    DIRECTORS("directors", "导演");

    val pathSlug: String get() = slug.substringBefore('?')
}

@Serializable
data class Recommendations(
    val found: Boolean = false,
    val more: Boolean = false,
    val busy: Boolean = false,
    val empty: Boolean = false
)

@Serializable
data class ListingControls(
    val sorts: List<CatalogLink> = emptyList(),
    val selectedSort: String? = null,
    val currentPage: Int = 1,
    val lastPage: Int? = null,
    val pageURL: String? = null
)

@Serializable
data class GateRect(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double
)

@Serializable
data class ListingPayload(
    val films: List<Film> = emptyList(),
    val controls: ListingControls? = null,
    val detail: FilmMetadata? = null,
    val home: Recommendations? = null,
    val directory: List<CatalogLink>? = null,
    val feeds: List<CatalogLink>? = null,
    val navigationGroups: List<NavigationGroup>? = null,
    val empty: Boolean? = null,
    val emptyResults: Boolean? = null,
    val gate: Boolean? = null,
    val gateRect: GateRect? = null,
    val ipBanned: Boolean? = null,
    val next: String? = null,
    val searchAction: String? = null,
    val searchField: String? = null
)

@Serializable
data class WatchEntry(
    val film: Film,
    val seconds: Double,
    val duration: Double,
    val dateEpochMs: Long = System.currentTimeMillis()
) {
    val id: String get() = film.libraryKey
    val resumeTime: Double
        get() = if (duration > 0.0 && duration - seconds <= 5.0) 0.0 else seconds
}

enum class SearchScript(val key: String, val title: String) {
    TRADITIONAL("traditional", "使用繁体"),
    SIMPLIFIED("simplified", "使用简体"),
    SIMPLIFIED_THEN_TRADITIONAL("simplifiedThenTraditional", "简体无结果时再搜繁体");

    companion object {
        fun fromKey(raw: String?): SearchScript {
            return entries.firstOrNull { it.key == raw } ?: SIMPLIFIED_THEN_TRADITIONAL
        }
    }
}

object PlayerPreferences {
    val rates: List<Double> = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0)

    fun rateLabel(rate: Double): String {
        return when (rate) {
            0.5 -> "0.5×"
            0.75 -> "0.75×"
            1.0 -> "1.0×"
            1.25 -> "1.25×"
            1.5 -> "1.5×"
            1.75 -> "1.75×"
            2.0 -> "2.0×"
            else -> String.format(Locale.US, "%.2g×", rate)
        }
    }

    fun clock(seconds: Double): String {
        val safe = if (seconds.isFinite()) min(max(0.0, seconds), 35_999_999.0) else 0.0
        val n = floor(safe).toInt()
        return String.format(Locale.US, "%02d:%02d:%02d", n / 3600, (n / 60) % 60, n % 60)
    }
}

object DiscoverNavigationHelper {
    private val outerChannelSlugs = setOf(
        "hot", "latest", "censored", "uncensored", "subtitle", "4k",
        "stars", "genres", "studios", "series", "codes", "directors"
    )
    private val nonFilmSlugs = setOf(
        "contact", "feedback", "cookie-policy", "content-policy",
        "terms", "privacy", "dmca", "report-abuse", "about", "faq",
        "help", "support", "login", "register", "account", "profile",
        "settings", "library", "games", "feed.xml", "sitemap.xml"
    )
    private val siteLocales = setOf(
        "cn", "zh", "zh-cn", "zh-tw", "en", "ja", "ko", "ms", "th", "de", "fr", "vi", "id", "fil", "pt"
    )

    fun displayedNavigationGroups(source: List<NavigationGroup>): List<NavigationGroup> {
        return source.mapIndexedNotNull { index, group ->
            if (group.children.isEmpty()) {
                val url = group.url ?: return@mapIndexedNotNull null
                return@mapIndexedNotNull if (isNonFilmUrl(url) || duplicatesOuterEntry(url)) null else group
            }
            val laterKeys = source.drop(index + 1).flatMap { nextGroup ->
                val links = nextGroup.children.map { it.url } + listOfNotNull(nextGroup.url)
                links.map(::canonicalRouteKey)
            }.toSet()
            val uniqueChildren = group.children.filter { child ->
                !isNonFilmUrl(child.url) && !duplicatesOuterEntry(child.url) && canonicalRouteKey(child.url) !in laterKeys
            }
            if (uniqueChildren.isEmpty()) null else group.copy(children = uniqueChildren)
        }
    }

    fun isNonFilmUrl(rawUrl: String): Boolean {
        val segments = normalizedSegments(rawUrl)
        if (segments.isEmpty()) return true
        return segments.any { it in nonFilmSlugs }
    }

    private fun normalizedSegments(rawUrl: String): List<String> {
        val segments = UrlPathHelper.pathSegments(rawUrl)
            .map { it.lowercase(Locale.ROOT) }
            .toMutableList()
        if (segments.size > 1 && segments[0] in siteLocales) {
            segments.removeAt(0)
        }
        return segments
    }

    fun canonicalRouteKey(rawUrl: String): String {
        val path = normalizedSegments(rawUrl).joinToString("/")
        val query = runCatching { URI(rawUrl).rawQuery }.getOrNull()
        return if (!query.isNullOrEmpty()) "$path?$query" else path
    }

    fun duplicatesOuterEntry(rawUrl: String): Boolean {
        val segments = normalizedSegments(rawUrl)
        if (segments.size != 1) return false
        val slug = segments[0]
        if (slug !in outerChannelSlugs) return false
        val query = runCatching { URI(rawUrl).rawQuery }.getOrNull().orEmpty()
        return query.isEmpty() ||
            (slug == "latest" && query.contains("sort=uploadDate")) ||
            (slug == "censored" && query.contains("source=uc")) ||
            (slug == "subtitle" && query.contains("type=refined"))
    }

    fun isActorsDirectoryUrl(rawUrl: String): Boolean {
        val components = UrlPathHelper.pathSegments(rawUrl).map { it.lowercase(Locale.ROOT) }
        val last = components.lastOrNull()
        val previous = components.dropLast(1).lastOrNull()
        return last in setOf("stars", "actresses", "actors", "performers") ||
            (previous in setOf("stars", "actresses") && (last == "ranking" || last == "rankings"))
    }

    fun isTagsDirectoryUrl(rawUrl: String): Boolean {
        val last = UrlPathHelper.pathSegments(rawUrl).lastOrNull()?.lowercase(Locale.ROOT)
        return last in setOf(
            "genres", "tags", "categories", "studios", "makers",
            "series", "codes", "directors", "publishers"
        )
    }
}
