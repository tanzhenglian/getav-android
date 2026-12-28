package io.github.tanzhenglian.getav.android

import io.github.tanzhenglian.getav.android.model.CatalogLink
import io.github.tanzhenglian.getav.android.model.DiscoverNavigationHelper
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.model.NavigationGroup
import io.github.tanzhenglian.getav.android.model.PlayerPreferences
import io.github.tanzhenglian.getav.android.model.WatchEntry
import io.github.tanzhenglian.getav.android.web.FilmSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmModelsTest {

    @Test
    fun filmMergeFrom_upgradesTruncatedTitleAndOptionalCoverReplacement() {
        val base = Film(
            url = "https://getav.live/zh/videos/dldss-604",
            title = "示例标题…",
            cover = "https://cdn.example/old.jpg"
        )
        val newer = Film(
            url = "https://getav.live/zh/videos/dldss-604",
            title = "示例标题完整版",
            badges = listOf("精校字幕"),
            cover = "https://cdn.example/new.jpg",
            preview = "https://cdn.example/preview.mp4",
            duration = "2:55:18"
        )

        assertEquals("DLDSS-604", base.code)
        assertEquals("dldss-604", base.libraryKey)

        val (mergedNoReplace, changed1) = base.mergeFrom(newer, replaceCover = false)
        assertTrue(changed1)
        assertEquals("示例标题完整版", mergedNoReplace.title)
        assertEquals("https://cdn.example/old.jpg", mergedNoReplace.cover)
        assertEquals("https://cdn.example/preview.mp4", mergedNoReplace.preview)
        assertEquals(listOf("精校字幕"), mergedNoReplace.badges)
        assertEquals("2:55:18", mergedNoReplace.duration)

        val (mergedReplace, changed2) = base.mergeFrom(newer, replaceCover = true)
        assertTrue(changed2)
        assertEquals("https://cdn.example/new.jpg", mergedReplace.cover)
    }

    @Test
    fun watchEntryResumeTime_resetsNearEnd() {
        val film = Film(url = "https://getav.live/zh/videos/dldss-604", title = "Demo")
        assertEquals(120.0, WatchEntry(film, seconds = 120.0, duration = 600.0).resumeTime, 0.001)
        assertEquals(0.0, WatchEntry(film, seconds = 596.0, duration = 600.0).resumeTime, 0.001)
    }

    @Test
    fun clockAndRateFormatting() {
        assertEquals("00:00:00", PlayerPreferences.clock(0.0))
        assertEquals("01:02:03", PlayerPreferences.clock(3723.8))
        assertEquals("1.0×", PlayerPreferences.rateLabel(1.0))
        assertEquals("1.25×", PlayerPreferences.rateLabel(1.25))
    }

    @Test
    fun discoverNavigationHelper_deduplicatesOuterAndRecognizesGetavDirectories() {
        val groups = listOf(
            NavigationGroup(
                name = "片库",
                children = listOf(
                    CatalogLink("热门", "https://getav.live/zh/hot"),
                    CatalogLink("有码", "https://getav.live/zh/censored"),
                    CatalogLink("新品上架", "https://getav.live/zh/new-releases"),
                    CatalogLink("联系", "https://getav.live/zh/contact"),
                    CatalogLink("反馈建议", "https://getav.live/zh/feedback")
                )
            ),
            NavigationGroup(name = "Cookie 政策", url = "https://getav.live/zh/cookie-policy"),
            NavigationGroup(name = "内容政策", url = "https://getav.live/zh/content-policy")
        )
        val filtered = DiscoverNavigationHelper.displayedNavigationGroups(groups)
        assertEquals(1, filtered.size)
        assertEquals(listOf("新品上架"), filtered[0].children.map { it.name })
        assertTrue(DiscoverNavigationHelper.isActorsDirectoryUrl("https://getav.live/zh/stars"))
        assertTrue(DiscoverNavigationHelper.isTagsDirectoryUrl("https://getav.live/zh/genres"))
        assertTrue(DiscoverNavigationHelper.isTagsDirectoryUrl("https://getav.live/zh/studios"))
        assertTrue(DiscoverNavigationHelper.isTagsDirectoryUrl("https://getav.live/zh/series"))
        assertTrue(DiscoverNavigationHelper.isTagsDirectoryUrl("https://getav.live/zh/codes"))
        assertFalse(DiscoverNavigationHelper.isActorsDirectoryUrl("https://getav.live/zh/stars/alice"))
    }

    @Test
    fun filmSource_buildsRefererAndOriginAccordingToPolicy() {
        val source = FilmSource(
            url = "https://cdn.example.net/v/master.m3u8",
            page = "https://getav.live/zh/videos/dldss-604",
            userAgent = "UA",
            referrerPolicy = "strict-origin-when-cross-origin",
            cors = true
        )
        assertEquals("https://getav.live/", source.buildReferer("https://cdn.example.net/v/master.m3u8"))
        assertEquals("https://getav.live/zh/videos/dldss-604", source.buildReferer("https://getav.live/api/m3u8"))
        assertEquals("https://getav.live", source.buildOriginHeader("https://cdn.example.net/v/master.m3u8"))
        assertNull(source.buildOriginHeader("https://getav.live/api/m3u8"))
    }
}
