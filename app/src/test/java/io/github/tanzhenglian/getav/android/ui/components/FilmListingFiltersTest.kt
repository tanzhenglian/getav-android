package io.github.tanzhenglian.getav.android.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmListingFiltersTest {

    @Test
    fun resolveContextMatchesAllChannelsAndExcludesNonListings() {
        assertEquals(ListingFilterContext.LATEST, ListingFilterContext.resolve("https://getav.live/zh/latest"))
        assertEquals(ListingFilterContext.HOT, ListingFilterContext.resolve("https://getav.live/zh/hot?period=week"))
        assertEquals(ListingFilterContext.CENSORED, ListingFilterContext.resolve("https://getav.live/zh/censored?source=uc"))
        assertEquals(ListingFilterContext.UNCENSORED, ListingFilterContext.resolve("https://getav.live/zh/uncensored"))
        assertEquals(ListingFilterContext.SUBTITLE, ListingFilterContext.resolve("https://getav.live/zh/subtitle?type=refined"))
        assertEquals(ListingFilterContext.FOUR_K, ListingFilterContext.resolve("https://getav.live/zh/4k"))
        assertEquals(ListingFilterContext.SEARCH, ListingFilterContext.resolve("https://getav.live/zh/search?q=SSIS"))
        assertEquals(ListingFilterContext.ACTOR, ListingFilterContext.resolve("https://getav.live/zh/stars/abc123"))
        assertEquals(ListingFilterContext.ACTOR, ListingFilterContext.resolve("https://getav.live/stars/440"))
        assertEquals(ListingFilterContext.GENERAL, ListingFilterContext.resolve("https://getav.live/zh/genres/12"))
        assertEquals(ListingFilterContext.GENERAL, ListingFilterContext.resolve("https://getav.live/zh/studios/1"))
        assertEquals(ListingFilterContext.GENERAL, ListingFilterContext.resolve("https://getav.live/zh/series/1"))

        assertNull(ListingFilterContext.resolve("https://getav.live/zh"))
        assertNull(ListingFilterContext.resolve("https://getav.live/zh/stars"))
        assertNull(ListingFilterContext.resolve("https://getav.live/zh/genres"))
        assertNull(ListingFilterContext.resolve("https://getav.live/zh/videos/fc2ppv-4806412"))
    }

    @Test
    fun parseAndApplySearchPreservesQueryDropsPageAndEncodesFilters() {
        val baseUrl = "https://getav.live/zh/search?q=%E4%B8%89%E4%B8%8A&page=3"
        val context = ListingFilterContext.SEARCH
        val initial = FilmListingFilterState.parse(baseUrl, context)
        assertEquals("", initial.sort)
        assertEquals(0, initial.activeFilterCount(context))

        val updated = initial.copy(
            sort = "popular",
            censorship = FilmCensorshipFilter.CENSORED,
            soloOnly = true,
            hasSubtitle = true,
            subtitleModeAll = true,
            fourKOnly = true,
            duration = FilmDurationFilter.MEDIUM,
            year = "2025"
        )
        assertEquals(6, updated.activeFilterCount(context))

        val applied = updated.applying(baseUrl, context)
        assertTrue(applied.contains("q=%E4%B8%89%E4%B8%8A"))
        assertFalse(applied.contains("page="))
        assertTrue(applied.contains("sort=popular"))
        assertTrue(applied.contains("censorship=censored"))
        assertTrue(applied.contains("solo=1"))
        assertTrue(applied.contains("sub=1"))
        assertTrue(applied.contains("subMode=all"))
        assertTrue(applied.contains("4k=1"))
        assertTrue(applied.contains("duration=medium"))
        assertTrue(applied.contains("year=2025"))

        val reparsed = FilmListingFilterState.parse(applied, context)
        assertEquals(updated, reparsed)
    }

    @Test
    fun hotChannelUsesSortDailyWeeklyMonthlyTotalAndSupportsFilters() {
        val url = "https://getav.live/zh/hot?sort=monthly&page=2"
        val context = ListingFilterContext.HOT
        assertTrue(context.supportsFilters)

        val state = FilmListingFilterState.parse(url, context)
        assertEquals("monthly", state.sort)
        assertEquals(0, state.activeFilterCount(context))

        val dailyUrl = state.copy(sort = "daily").applying(url, context)
        assertEquals("https://getav.live/zh/hot?sort=daily", dailyUrl)

        val weeklyFilteredUrl = state.copy(sort = "weekly", fourKOnly = true).applying(url, context)
        assertEquals("https://getav.live/zh/hot?sort=weekly&4k=1", weeklyFilteredUrl)
    }

    @Test
    fun subtitleAndCensoredChannelsHandleSubModesAndHideRedundantFilters() {
        val subUrl = "https://getav.live/zh/subtitle?type=refined"
        val subState = FilmListingFilterState.parse(subUrl, ListingFilterContext.SUBTITLE)
        assertEquals("refined", subState.subMode)
        assertFalse(ListingFilterContext.SUBTITLE.showsSubtitleOption)

        val allSubUrl = subState.copy(subMode = "", hasSubtitle = true, fourKOnly = true)
            .applying(subUrl, ListingFilterContext.SUBTITLE)
        assertFalse(allSubUrl.contains("type="))
        assertFalse(allSubUrl.contains("sub=1"))
        assertTrue(allSubUrl.contains("4k=1"))

        val censoredUrl = "https://getav.live/zh/censored?source=uc"
        val censoredState = FilmListingFilterState.parse(censoredUrl, ListingFilterContext.CENSORED)
        assertEquals("uc", censoredState.subMode)
        assertFalse(ListingFilterContext.CENSORED.showsCensorshipFilter)
        assertFalse(ListingFilterContext.CENSORED.showsUncensoredLeakOption)
    }

    @Test
    fun removingChipAndResetFiltersUpdateStateCorrectly() {
        val context = ListingFilterContext.GENERAL
        val state = FilmListingFilterState(
            sort = "rating",
            censorship = FilmCensorshipFilter.UNCENSORED,
            soloOnly = true,
            hasSubtitle = true,
            subtitleModeAll = true,
            year = "2026"
        )
        assertEquals(4, state.activeChips(context).size)

        val afterRemoveSub = state.removingChip("sub")
        assertFalse(afterRemoveSub.hasSubtitle)
        assertFalse(afterRemoveSub.subtitleModeAll)
        assertEquals(3, afterRemoveSub.activeFilterCount(context))

        val reset = state.resetFilters()
        assertEquals("rating", reset.sort)
        assertEquals(0, reset.activeFilterCount(context))
    }

    @Test
    fun actorFilmographyDefaultsToDateUsesSortByAndClearsConflicts() {
        val baseUrl = "https://getav.live/zh/stars/440"
        val context = ListingFilterContext.resolve(baseUrl)
        assertEquals(ListingFilterContext.ACTOR, context)
        context!!

        // 无参数默认高亮发行日期（date）
        val initial = FilmListingFilterState.parse(baseUrl, context)
        assertEquals("date", initial.sort)
        assertEquals("发行日期", context.sortOptions.first { it.value == initial.sort }.title)

        // 切到最新与切回发行日期分别生成唯一 sortBy=latest / sortBy=date
        val latestUrl = initial.copy(sort = "latest").applying(baseUrl, context)
        assertEquals("https://getav.live/zh/stars/440?sortBy=latest", latestUrl)
        val dateUrl = initial.copy(sort = "date").applying(latestUrl, context)
        assertEquals("https://getav.live/zh/stars/440?sortBy=date", dateUrl)

        // 解析兼容 sortBy 优先、缺失回退 sort，且冲突时以非空 sortBy 为准
        assertEquals("date", FilmListingFilterState.parse("$baseUrl?sortBy=date&page=1", context).sort)
        assertEquals("latest", FilmListingFilterState.parse("$baseUrl?sortBy=latest&page=1", context).sort)
        assertEquals("date", FilmListingFilterState.parse("$baseUrl?sort=date", context).sort)
        assertEquals("latest", FilmListingFilterState.parse("$baseUrl?sort=latest", context).sort)
        assertEquals("latest", FilmListingFilterState.parse("$baseUrl?sortBy=latest&sort=date", context).sort)
        assertEquals("date", FilmListingFilterState.parse("$baseUrl?sortBy=&sort=date", context).sort)

        // 第 3 页带 solo=1 且存在旧 sortBy + sort 冲突时切换排序：回第 1 页、清除冲突键、保留 solo=1
        val conflictedUrl = "$baseUrl?sortBy=latest&sort=releaseDate&page=3&solo=1"
        val parsedConflict = FilmListingFilterState.parse(conflictedUrl, context)
        assertEquals("latest", parsedConflict.sort)
        assertTrue(parsedConflict.soloOnly)
        val switched = parsedConflict.copy(sort = "date").applying(conflictedUrl, context)
        assertEquals("https://getav.live/zh/stars/440?sortBy=date&solo=1", switched)
        assertFalse(switched.contains("sort="))
        assertFalse(switched.contains("page="))

        // 其他 GENERAL 页面（片商/分类）仍保持原有 sort=releaseDate 与默认 latest 不受影响
        val studioUrl = "https://getav.live/zh/studios/1"
        val studioCtx = ListingFilterContext.resolve(studioUrl)!!
        assertEquals(ListingFilterContext.GENERAL, studioCtx)
        val studioState = FilmListingFilterState.parse(studioUrl, studioCtx)
        assertEquals("latest", studioState.sort)
        assertEquals("https://getav.live/zh/studios/1?sort=releaseDate", studioState.copy(sort = "releaseDate").applying(studioUrl, studioCtx))
    }

    @Test
    fun relativeYearChipsDisplayLocalizedChineseLabels() {
        val context = ListingFilterContext.GENERAL
        val parsedMonth = FilmListingFilterState.parse("https://getav.live/zh/stars/1?year=month", context)
        assertEquals("近 1 个月", parsedMonth.activeChips(context).single().title)
        assertEquals("近 3 个月", FilmListingFilterState.yearDisplayTitle("threeMonths"))
        assertEquals("近 1 年", FilmListingFilterState.yearDisplayTitle("rollingYear"))
        assertEquals("更早", FilmListingFilterState.yearDisplayTitle("older"))
        assertEquals("2026年", FilmListingFilterState.yearDisplayTitle("2026"))
    }
}
