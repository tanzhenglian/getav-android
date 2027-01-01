package io.github.tanzhenglian.getav.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tanzhenglian.getav.android.ui.theme.InkCard
import io.github.tanzhenglian.getav.android.ui.theme.InkSurface
import io.github.tanzhenglian.getav.android.ui.theme.Rose
import io.github.tanzhenglian.getav.android.ui.theme.SubtleBorder
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale

data class FilmSortOption(
    val value: String,
    val title: String
)

data class FilmSubModeOption(
    val paramName: String,
    val value: String,
    val title: String
)

data class ActiveFilterChip(
    val id: String,
    val title: String
)

enum class FilmCensorshipFilter(val queryValue: String, val title: String) {
    ALL("", "全部"),
    CENSORED("censored", "有码"),
    UNCENSORED("uncensored", "无码");

    companion object {
        fun fromQuery(raw: String?): FilmCensorshipFilter {
            return entries.firstOrNull { it.queryValue.equals(raw, ignoreCase = true) } ?: ALL
        }
    }
}

enum class FilmDurationFilter(val queryValue: String, val title: String, val shortTitle: String) {
    ALL("", "全部", "全部"),
    SHORT("short", "<60 分钟", "<60分钟"),
    MEDIUM("medium", "60–120 分钟", "60-120分钟"),
    LONG("long", "120–240 分钟", "120-240分钟"),
    VERY_LONG("veryLong", "≥240 分钟", "≥240分钟");

    companion object {
        fun fromQuery(raw: String?): FilmDurationFilter {
            return entries.firstOrNull { it.queryValue.equals(raw, ignoreCase = true) } ?: ALL
        }
    }
}

/**
 * 影片列表页上下文：根据 URL 路径自动匹配 GetAV 对应频道的排序项、专区子模式与可用筛选项。
 */
enum class ListingFilterContext {
    LATEST,
    HOT,
    CENSORED,
    UNCENSORED,
    SUBTITLE,
    FOUR_K,
    SEARCH,
    ACTOR,
    GENERAL;

    val sortParamName: String
        get() = if (this == ACTOR) "sortBy" else "sort"

    val sortOptions: List<FilmSortOption>
        get() = when (this) {
            LATEST -> listOf(
                FilmSortOption("uploadDate", "最近上传"),
                FilmSortOption("releaseDate", "发行日期"),
                FilmSortOption("contentUpdatedAt", "最近更新"),
                FilmSortOption("popular", "最热"),
                FilmSortOption("favorites", "最多收藏"),
                FilmSortOption("rating", "最高评分")
            )
            HOT -> listOf(
                FilmSortOption("daily", "今日热门"),
                FilmSortOption("weekly", "本周热门"),
                FilmSortOption("monthly", "本月热门"),
                FilmSortOption("total", "总榜热门")
            )
            SEARCH -> listOf(
                FilmSortOption("", "相关度"),
                FilmSortOption("latest", "最新"),
                FilmSortOption("popular", "最热"),
                FilmSortOption("favorites", "最多收藏"),
                FilmSortOption("rating", "最高评分"),
                FilmSortOption("releaseDate", "发行日期"),
                FilmSortOption("duration", "时长")
            )
            ACTOR -> listOf(
                FilmSortOption("date", "发行日期"),
                FilmSortOption("latest", "最新"),
                FilmSortOption("popular", "最热"),
                FilmSortOption("favorites", "最多收藏"),
                FilmSortOption("rating", "最高评分"),
                FilmSortOption("duration", "时长")
            )
            CENSORED, UNCENSORED, SUBTITLE, FOUR_K, GENERAL -> listOf(
                FilmSortOption("latest", "最新"),
                FilmSortOption("popular", "最热"),
                FilmSortOption("favorites", "最多收藏"),
                FilmSortOption("rating", "最高评分"),
                FilmSortOption("releaseDate", "发行日期"),
                FilmSortOption("duration", "时长")
            )
        }

    val defaultSortValue: String
        get() = when (this) {
            LATEST -> "releaseDate"
            HOT -> "daily"
            SEARCH -> ""
            ACTOR -> "date"
            CENSORED, UNCENSORED, SUBTITLE, FOUR_K, GENERAL -> "latest"
        }

    val supportsFilters: Boolean
        get() = true

    val subModeParamName: String?
        get() = when (this) {
            SUBTITLE -> "type"
            CENSORED, UNCENSORED -> "source"
            else -> null
        }

    val subModeOptions: List<FilmSubModeOption>
        get() = when (this) {
            SUBTITLE -> listOf(
                FilmSubModeOption("type", "refined", "精校字幕"),
                FilmSubModeOption("type", "", "全部字幕"),
                FilmSubModeOption("type", "machine", "机器字幕")
            )
            CENSORED -> listOf(
                FilmSubModeOption("source", "", "全部有码"),
                FilmSubModeOption("source", "uc", "AI 去码")
            )
            UNCENSORED -> listOf(
                FilmSubModeOption("source", "", "全部无码"),
                FilmSubModeOption("source", "fc2", "FC2")
            )
            else -> emptyList()
        }

    val showsCensorshipFilter: Boolean
        get() = this != CENSORED && this != UNCENSORED

    val showsUncensoredLeakOption: Boolean
        get() = this != CENSORED && this != UNCENSORED

    val showsSubtitleOption: Boolean
        get() = this != SUBTITLE

    val showsFourKOption: Boolean
        get() = this != FOUR_K

    companion object {
        private val siteLocales = setOf(
            "cn", "zh", "zh-cn", "zh-tw", "en", "ja", "ko", "ms", "th", "de", "fr", "vi", "id", "fil", "pt"
        )

        private val nonFilmDirectoryRoots = setOf(
            "stars", "actresses", "actors", "performers",
            "genres", "tags", "categories",
            "studios", "makers", "series", "codes", "directors", "publishers"
        )

        fun resolve(rawUrl: String): ListingFilterContext? {
            val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return null
            val rawSegments = (uri.path ?: "")
                .split('/')
                .filter { it.isNotEmpty() }
                .map { it.lowercase(Locale.ROOT) }
            val segments = if (rawSegments.isNotEmpty() && rawSegments.first() in siteLocales) {
                rawSegments.drop(1)
            } else {
                rawSegments
            }
            if (segments.isEmpty()) return null
            val first = segments.first()
            if (first == "videos") return null
            if (segments.size == 1 && first in nonFilmDirectoryRoots) return null
            if (segments.size == 2 && first == "stars" && segments[1] != "rankings") return ACTOR
            return when (first) {
                "latest" -> LATEST
                "hot" -> HOT
                "censored" -> CENSORED
                "uncensored" -> UNCENSORED
                "subtitle" -> SUBTITLE
                "4k" -> FOUR_K
                "search" -> SEARCH
                else -> GENERAL
            }
        }
    }
}

data class FilmListingFilterState(
    val sort: String = "latest",
    val subMode: String = "",
    val censorship: FilmCensorshipFilter = FilmCensorshipFilter.ALL,
    val soloOnly: Boolean = false,
    val uncensoredLeak: Boolean = false,
    val hasSubtitle: Boolean = false,
    val subtitleModeAll: Boolean = false,
    val fourKOnly: Boolean = false,
    val duration: FilmDurationFilter = FilmDurationFilter.ALL,
    val year: String = ""
) {
    fun activeFilterCount(context: ListingFilterContext): Int {
        if (!context.supportsFilters) return 0
        var count = 0
        if (context.showsCensorshipFilter && censorship != FilmCensorshipFilter.ALL) count++
        if (soloOnly) count++
        if (context.showsUncensoredLeakOption && uncensoredLeak) count++
        if (context.showsSubtitleOption && hasSubtitle) count++
        if (context.showsFourKOption && fourKOnly) count++
        if (duration != FilmDurationFilter.ALL) count++
        if (year.isNotEmpty()) count++
        return count
    }

    fun activeChips(context: ListingFilterContext): List<ActiveFilterChip> {
        if (!context.supportsFilters) return emptyList()
        val chips = mutableListOf<ActiveFilterChip>()
        if (context.showsCensorshipFilter && censorship != FilmCensorshipFilter.ALL) {
            chips.add(ActiveFilterChip("censorship", censorship.title))
        }
        if (soloOnly) {
            chips.add(ActiveFilterChip("solo", "单人作品"))
        }
        if (context.showsUncensoredLeakOption && uncensoredLeak) {
            chips.add(ActiveFilterChip("uc", "AI 去码"))
        }
        if (context.showsSubtitleOption && hasSubtitle) {
            chips.add(ActiveFilterChip("sub", if (subtitleModeAll) "中文字幕（全部）" else "中文字幕（精校）"))
        }
        if (context.showsFourKOption && fourKOnly) {
            chips.add(ActiveFilterChip("4k", "4K"))
        }
        if (duration != FilmDurationFilter.ALL) {
            chips.add(ActiveFilterChip("duration", duration.shortTitle))
        }
        if (year.isNotEmpty()) {
            chips.add(ActiveFilterChip("year", yearDisplayTitle(year)))
        }
        return chips
    }

    fun resetFilters(): FilmListingFilterState {
        return copy(
            censorship = FilmCensorshipFilter.ALL,
            soloOnly = false,
            uncensoredLeak = false,
            hasSubtitle = false,
            subtitleModeAll = false,
            fourKOnly = false,
            duration = FilmDurationFilter.ALL,
            year = ""
        )
    }

    fun removingChip(id: String): FilmListingFilterState = when (id) {
        "censorship" -> copy(censorship = FilmCensorshipFilter.ALL)
        "solo" -> copy(soloOnly = false)
        "uc" -> copy(uncensoredLeak = false)
        "sub" -> copy(hasSubtitle = false, subtitleModeAll = false)
        "4k" -> copy(fourKOnly = false)
        "duration" -> copy(duration = FilmDurationFilter.ALL)
        "year" -> copy(year = "")
        else -> this
    }

    fun applying(toBaseUrl: String, context: ListingFilterContext): String {
        val uri = runCatching { URI(toBaseUrl) }.getOrNull() ?: return toBaseUrl
        val managedKeys = mutableSetOf(
            "sort", "censorship", "solo", "uc", "sub", "subMode", "4k", "is4k", "duration", "year", "page"
        )
        if (context == ListingFilterContext.ACTOR) managedKeys.add("sortBy")
        if (context == ListingFilterContext.SUBTITLE) managedKeys.add("type")
        if (context == ListingFilterContext.CENSORED || context == ListingFilterContext.UNCENSORED) {
            managedKeys.add("source")
        }
        val preserved = parseQueryPairs(uri.rawQuery).filter { (name, _) -> name !in managedKeys }
        val params = preserved.toMutableList()

        val subParam = context.subModeParamName
        if (subParam != null && subMode.isNotEmpty()) {
            params.add(subParam to subMode)
        }

        if (sort.isNotEmpty()) {
            params.add(context.sortParamName to sort)
        }

        if (context.supportsFilters) {
            if (context.showsCensorshipFilter && censorship != FilmCensorshipFilter.ALL) {
                params.add("censorship" to censorship.queryValue)
            }
            if (soloOnly) {
                params.add("solo" to "1")
            }
            if (context.showsUncensoredLeakOption && uncensoredLeak) {
                params.add("uc" to "1")
            }
            if (context.showsSubtitleOption && hasSubtitle) {
                params.add("sub" to "1")
                if (subtitleModeAll) {
                    params.add("subMode" to "all")
                }
            }
            if (context.showsFourKOption && fourKOnly) {
                params.add("4k" to "1")
            }
            if (duration != FilmDurationFilter.ALL) {
                params.add("duration" to duration.queryValue)
            }
            if (year.isNotEmpty()) {
                params.add("year" to year)
            }
        }

        val newQuery = if (params.isEmpty()) {
            null
        } else {
            params.joinToString("&") { (k, v) ->
                "${encodeQueryComponent(k)}=${encodeQueryComponent(v)}"
            }
        }
        val scheme = uri.scheme ?: return toBaseUrl
        val authority = uri.rawAuthority ?: return toBaseUrl
        val path = uri.rawPath ?: ""
        return buildString {
            append(scheme)
            append("://")
            append(authority)
            append(path)
            if (!newQuery.isNullOrEmpty()) {
                append('?')
                append(newQuery)
            }
        }
    }

    companion object {
        val yearOptions: List<String> by lazy {
            val currentYear = maxOf(2026, Calendar.getInstance().get(Calendar.YEAR))
            (currentYear downTo 2019).map { it.toString() }
        }

        fun yearDisplayTitle(raw: String): String = when (raw) {
            "month" -> "近 1 个月"
            "threeMonths" -> "近 3 个月"
            "rollingYear" -> "近 1 年"
            "older" -> "更早"
            else -> "${raw}年"
        }

        fun parse(rawUrl: String, context: ListingFilterContext): FilmListingFilterState {
            val uri = runCatching { URI(rawUrl) }.getOrNull()
            val query = mutableMapOf<String, String>()
            if (uri != null) {
                for ((k, v) in parseQueryPairs(uri.rawQuery)) {
                    query[k] = v
                }
            }

            val validSorts = context.sortOptions.map { it.value }.toSet()
            val rawSort = if (context == ListingFilterContext.ACTOR) {
                query["sortBy"]?.takeIf { it.isNotEmpty() } ?: query["sort"]
            } else {
                query["sort"]
            }
            val sort = if (!rawSort.isNullOrEmpty() && rawSort in validSorts) {
                rawSort
            } else {
                context.defaultSortValue
            }

            val subParam = context.subModeParamName
            val subMode = if (subParam != null) {
                val validValues = context.subModeOptions.map { it.value }.toSet()
                val rawSub = query[subParam]
                if (rawSub != null && rawSub in validValues) rawSub else ""
            } else {
                ""
            }

            val censorship = if (context.showsCensorshipFilter) {
                FilmCensorshipFilter.fromQuery(query["censorship"])
            } else {
                FilmCensorshipFilter.ALL
            }
            val soloOnly = isTruthy(query["solo"])
            val uncensoredLeak = context.showsUncensoredLeakOption && isTruthy(query["uc"])
            val subModeRaw = query["subMode"]?.lowercase(Locale.ROOT)
            val hasSubtitle = context.showsSubtitleOption &&
                (isTruthy(query["sub"]) || subModeRaw == "refined" || subModeRaw == "all")
            val subtitleModeAll = hasSubtitle && subModeRaw == "all"
            val fourKOnly = context.showsFourKOption && (isTruthy(query["4k"]) || isTruthy(query["is4k"]))
            val duration = FilmDurationFilter.fromQuery(query["duration"])
            val rawYear = query["year"].orEmpty()
            val year = if (rawYear in setOf("month", "threeMonths", "rollingYear", "older") ||
                (rawYear.length == 4 && rawYear.all { it.isDigit() })
            ) rawYear else ""

            return FilmListingFilterState(
                sort = sort,
                subMode = subMode,
                censorship = censorship,
                soloOnly = soloOnly,
                uncensoredLeak = uncensoredLeak,
                hasSubtitle = hasSubtitle,
                subtitleModeAll = subtitleModeAll,
                fourKOnly = fourKOnly,
                duration = duration,
                year = year
            )
        }

        private fun isTruthy(raw: String?): Boolean {
            val lower = raw?.trim()?.lowercase(Locale.ROOT) ?: return false
            return lower == "1" || lower == "true" || lower == "yes"
        }

        private fun parseQueryPairs(rawQuery: String?): List<Pair<String, String>> {
            if (rawQuery.isNullOrEmpty()) return emptyList()
            return rawQuery.split('&').mapNotNull { part ->
                if (part.isEmpty()) return@mapNotNull null
                val eq = part.indexOf('=')
                if (eq < 0) {
                    decodeQueryComponent(part) to ""
                } else {
                    decodeQueryComponent(part.substring(0, eq)) to decodeQueryComponent(part.substring(eq + 1))
                }
            }
        }

        private fun decodeQueryComponent(raw: String): String {
            return runCatching { URLDecoder.decode(raw, Charsets.UTF_8.name()) }.getOrDefault(raw)
        }

        private fun encodeQueryComponent(raw: String): String {
            return URLEncoder.encode(raw, Charsets.UTF_8.name()).replace("+", "%20")
        }
    }
}

/**
 * 影片列表页顶部排序 + 专区子模式 + 筛选条（与演员页顶部视觉语言保持一致）。
 */
@Composable
fun FilmListingFilterBar(
    context: ListingFilterContext,
    state: FilmListingFilterState,
    onSelectSort: (String) -> Unit,
    onUpdateState: (FilmListingFilterState) -> Unit,
    onOpenFilterSheet: () -> Unit,
    modifier: Modifier = Modifier,
    filterButtonModifier: Modifier = Modifier
) {
    val activeCount = state.activeFilterCount(context)
    val chips = state.activeChips(context)

    Column(modifier = modifier.fillMaxWidth()) {
        // 1. 单行主排序下划线 Tab 栏 + 右侧固定筛选按钮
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
                context.sortOptions.forEach { option ->
                    val selected = state.sort == option.value
                    SortUnderlineTab(
                        title = option.title,
                        selected = selected,
                        onClick = { if (!selected) onSelectSort(option.value) }
                    )
                }
            }

            if (context.supportsFilters) {
                Spacer(modifier = Modifier.width(8.dp))
                FilterTriggerButton(
                    activeCount = activeCount,
                    onClick = onOpenFilterSheet,
                    modifier = filterButtonModifier
                )
            }
        }

        // 2. 专区子模式快捷胶囊（如中文字幕精校/全部/机器、有码 AI 去码、无码 FC2）
        if (context.subModeOptions.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                context.subModeOptions.forEach { option ->
                    val selected = state.subMode == option.value
                    Surface(
                        color = if (selected) Rose.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.07f),
                        shape = CircleShape,
                        border = if (selected) BorderStroke(1.dp, Rose.copy(alpha = 0.55f)) else null,
                        modifier = Modifier
                            .clip(CircleShape)
                            .tvActionFocus(CircleShape)
                            .clickable {
                                if (!selected) {
                                    onUpdateState(state.copy(subMode = option.value))
                                }
                            }
                    ) {
                        Text(
                            text = option.title,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) Rose else Color.White.copy(alpha = 0.78f),
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        // 3. 已选筛选条件横向可移除胶囊
        if (chips.isNotEmpty()) {
            ActiveFilterChipsRow(
                chips = chips,
                onRemoveChip = { id -> onUpdateState(state.removingChip(id)) },
                onClearAll = { onUpdateState(state.resetFilters()) }
            )
        }

        HorizontalDivider(color = SubtleBorder)
    }
}

@Composable
fun SortUnderlineTab(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .tvFocusHighlight(shape = RoundedCornerShape(8.dp), borderWidth = 2.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .width(if (selected) 20.dp else 0.dp)
                .height(2.5.dp)
                .clip(CircleShape)
                .background(if (selected) Rose else Color.Transparent)
        )
    }
}

@Composable
fun FilterTriggerButton(
    activeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val active = activeCount > 0
    Surface(
        color = if (active) Rose.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f),
        shape = CircleShape,
        modifier = modifier
            .padding(bottom = 4.dp)
            .clip(CircleShape)
            .tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = null,
                tint = if (active) Rose else Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "筛选",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = if (active) Rose else Color.White.copy(alpha = 0.9f)
            )
            if (active) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Rose),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = activeCount.toString(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.Black,
                        lineHeight = 10.sp
                    )
                }
            }
        }
    }
}

@Composable
fun ActiveFilterChipsRow(
    chips: List<ActiveFilterChip>,
    onRemoveChip: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        chips.forEach { chip ->
            Surface(
                color = Rose.copy(alpha = 0.16f),
                shape = CircleShape,
                modifier = Modifier
                    .clip(CircleShape)
                    .tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
                    .clickable { onRemoveChip(chip.id) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = chip.title,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Rose
                    )
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "移除${chip.title}",
                        tint = Rose.copy(alpha = 0.85f),
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
        Text(
            text = "清空",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(CircleShape)
                .tvFocusHighlight(shape = CircleShape, borderWidth = 2.dp)
                .clickable(onClick = onClearAll)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/**
 * 影片列表底部半屏筛选抽屉。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilmListingFilterSheet(
    context: ListingFilterContext,
    initialState: FilmListingFilterState,
    onDismiss: () -> Unit,
    onApply: (FilmListingFilterState) -> Unit
) {
    var draft by remember(initialState) { mutableStateOf(initialState) }
    val activeCount = draft.activeFilterCount(context)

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
            // 顶部栏：重置 / 筛选 / 完成
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { draft = draft.resetFilters() },
                    enabled = activeCount > 0,
                    modifier = Modifier.tvFocusHighlight(shape = RoundedCornerShape(8.dp), borderWidth = 2.dp)
                ) {
                    Text(
                        text = "重置",
                        color = if (activeCount > 0) Rose else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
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
                    onClick = { onApply(draft) },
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
                if (context.showsCensorshipFilter) {
                    FilterOptionGroup(title = "马赛克类型") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilmCensorshipFilter.entries.forEach { option ->
                                FilterOptionPill(
                                    title = option.title,
                                    selected = draft.censorship == option,
                                    onClick = { draft = draft.copy(censorship = option) }
                                )
                            }
                        }
                    }
                }

                FilterOptionGroup(title = "作品特征（可多选）") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterOptionPill(
                            title = "单人作品",
                            selected = draft.soloOnly,
                            onClick = { draft = draft.copy(soloOnly = !draft.soloOnly) }
                        )
                        if (context.showsUncensoredLeakOption) {
                            FilterOptionPill(
                                title = "AI 去码",
                                selected = draft.uncensoredLeak,
                                onClick = { draft = draft.copy(uncensoredLeak = !draft.uncensoredLeak) }
                            )
                        }
                        if (context.showsSubtitleOption) {
                            FilterOptionPill(
                                title = "中文字幕",
                                selected = draft.hasSubtitle,
                                onClick = {
                                    val next = !draft.hasSubtitle
                                    draft = draft.copy(
                                        hasSubtitle = next,
                                        subtitleModeAll = if (next) draft.subtitleModeAll else false
                                    )
                                }
                            )
                        }
                        if (context.showsFourKOption) {
                            FilterOptionPill(
                                title = "4K 超清",
                                selected = draft.fourKOnly,
                                onClick = { draft = draft.copy(fourKOnly = !draft.fourKOnly) }
                            )
                        }
                    }

                    if (context.showsSubtitleOption && draft.hasSubtitle) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "字幕范围",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FilterOptionPill(
                                title = "精校字幕",
                                selected = !draft.subtitleModeAll,
                                compact = true,
                                onClick = { draft = draft.copy(subtitleModeAll = false) }
                            )
                            FilterOptionPill(
                                title = "全部字幕",
                                selected = draft.subtitleModeAll,
                                compact = true,
                                onClick = { draft = draft.copy(subtitleModeAll = true) }
                            )
                        }
                    }
                }

                FilterOptionGroup(title = "片长") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilmDurationFilter.entries.forEach { option ->
                            FilterOptionPill(
                                title = option.shortTitle,
                                selected = draft.duration == option,
                                onClick = { draft = draft.copy(duration = option) }
                            )
                        }
                    }
                }

                FilterOptionGroup(title = "发行年份") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterOptionPill(
                            title = "全部",
                            selected = draft.year.isEmpty(),
                            onClick = { draft = draft.copy(year = "") }
                        )
                        FilmListingFilterState.yearOptions.forEach { y ->
                            FilterOptionPill(
                                title = y,
                                selected = draft.year == y,
                                onClick = { draft = draft.copy(year = y) }
                            )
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
                        onApply(draft)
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
fun FilterOptionGroup(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        content()
    }
}

@Composable
fun FilterOptionPill(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (selected) Rose.copy(alpha = 0.18f) else InkCard,
        shape = RoundedCornerShape(10.dp),
        border = if (selected) BorderStroke(1.dp, Rose.copy(alpha = 0.6f)) else null,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .tvFocusHighlight(shape = RoundedCornerShape(10.dp), borderWidth = 2.dp)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = title,
            fontSize = if (compact) 12.sp else 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Rose else Color.White.copy(alpha = 0.9f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(
                horizontal = if (compact) 12.dp else 14.dp,
                vertical = if (compact) 6.dp else 9.dp
            )
        )
    }
}
