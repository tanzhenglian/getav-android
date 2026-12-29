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
        assertEquals(ListingFilterContext.GENERAL, ListingFilterContext.resolve("https://getav.live/zh/stars/abc123"))
        assertEquals(ListingFilterContext.GENERAL, ListingFilterContext.resolve("https://getav.live/zh/genres/12"))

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
