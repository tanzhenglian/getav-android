package io.github.tanzhenglian.getav.android

import io.github.tanzhenglian.getav.android.data.SearchScriptHelper
import io.github.tanzhenglian.getav.android.model.SearchScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchScriptTest {

    private val stubConverter: (String, String) -> String = { mode, input ->
        when (mode) {
            "Hans-Hant" -> input.replace("无码", "無碼").replace("字幕", "字幕")
            "Hant-Hans" -> input.replace("無碼", "无码")
            else -> input
        }
    }

    @Test
    fun terms_simplifiedThenTraditionalProducesFallbackWhenDifferent() {
        val (first, fallback) = SearchScriptHelper.terms(
            SearchScript.SIMPLIFIED_THEN_TRADITIONAL,
            "無碼",
            stubConverter
        )
        assertEquals("无码", first)
        assertEquals("無碼", fallback)

        val (sameFirst, sameFallback) = SearchScriptHelper.terms(
            SearchScript.SIMPLIFIED_THEN_TRADITIONAL,
            "DLDSS-604",
            stubConverter
        )
        assertEquals("DLDSS-604", sameFirst)
        assertNull(sameFallback)
    }

    @Test
    fun collectionUrls_rewritesQueryAndPathSegments() {
        val (qFirst, qFallback) = SearchScriptHelper.collectionUrls(
            SearchScript.SIMPLIFIED_THEN_TRADITIONAL,
            "https://getav.live/zh/search?q=%E7%84%A1%E7%A2%BC",
            stubConverter
        )
        assertEquals("https://getav.live/zh/search?q=%E6%97%A0%E7%A0%81", qFirst)
        assertEquals("https://getav.live/zh/search?q=%E7%84%A1%E7%A2%BC", qFallback)

        val (pFirst, pFallback) = SearchScriptHelper.collectionUrls(
            SearchScript.SIMPLIFIED_THEN_TRADITIONAL,
            "https://getav.live/zh/genres/%E7%84%A1%E7%A2%BC",
            stubConverter
        )
        assertEquals("https://getav.live/zh/genres/%E6%97%A0%E7%A0%81", pFirst)
        assertEquals("https://getav.live/zh/genres/%E7%84%A1%E7%A2%BC", pFallback)
    }
}
