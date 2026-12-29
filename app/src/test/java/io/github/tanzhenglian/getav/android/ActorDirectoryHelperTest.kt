package io.github.tanzhenglian.getav.android

import io.github.tanzhenglian.getav.android.data.ActorDirectoryHelper
import io.github.tanzhenglian.getav.android.model.CatalogLink
import org.junit.Assert.assertEquals
import org.junit.Test

class ActorDirectoryHelperTest {

    private val pinyinMap = mapOf(
        "彩月七绪" to "cai yue qi xu",
        "田中柠檬" to "tian zhong ning meng",
        "枫花恋" to "feng hua lian",
        "有栖花绯" to "you qi hua fei",
        "与田凛" to "yu tian lin",
        "三上悠亚" to "san shang you ya",
        "AIKA" to "AIKA",
        "123测试" to "123 ce shi"
    )

    private val fakeRomanizer: (String) -> String = { name ->
        pinyinMap[name] ?: name
    }

    private val fakeScriptConverter: (String, String) -> String = { mode, text ->
        when (mode) {
            "Hant-Hans" -> text.replace("緒", "绪").replace("楓", "枫").replace("亞", "亚")
            "Hans-Hant" -> text.replace("绪", "緒").replace("枫", "楓").replace("亚", "亞")
            else -> text
        }
    }

    private val sampleActors = listOf(
        CatalogLink("田中柠檬", "https://getav.live/zh/stars/664"),
        CatalogLink("有栖花绯", "https://getav.live/zh/stars/588"),
        CatalogLink("AIKA", "https://getav.live/zh/stars/1"),
        CatalogLink("彩月七绪", "https://getav.live/zh/stars/1991"),
        CatalogLink("与田凛", "https://getav.live/zh/stars/673"),
        CatalogLink("枫花恋", "https://getav.live/zh/stars/443"),
        CatalogLink("三上悠亚", "https://getav.live/zh/stars/999"),
        CatalogLink("123测试", "https://getav.live/zh/stars/888")
    )

    @Test
    fun filterAndGroupBySurname_sortsAtoZWithHashLast() {
        val groups = ActorDirectoryHelper.filterAndGroupBySurname(
            actors = sampleActors,
            query = "",
            romanizer = fakeRomanizer,
            scriptConverter = fakeScriptConverter
        )

        assertEquals(listOf("A", "C", "F", "S", "T", "Y", "#"), groups.map { it.letter })
        assertEquals(listOf("有栖花绯", "与田凛"), groups.first { it.letter == "Y" }.actors.map { it.name })
        assertEquals(listOf("123测试"), groups.first { it.letter == "#" }.actors.map { it.name })
    }

    @Test
    fun filterAndSort_matchesChineseTraditionalPinyinAndInitials() {
        // 繁体搜索命中简体演员名
        val tradHits = ActorDirectoryHelper.filterAndSort(
            actors = sampleActors,
            query = "三上悠亞",
            sortBySurname = true,
            romanizer = fakeRomanizer,
            scriptConverter = fakeScriptConverter
        )
        assertEquals(listOf("三上悠亚"), tradHits.map { it.name })

        // 拼音全拼搜索
        val pinyinHits = ActorDirectoryHelper.filterAndSort(
            actors = sampleActors,
            query = "tianzhong",
            sortBySurname = true,
            romanizer = fakeRomanizer,
            scriptConverter = fakeScriptConverter
        )
        assertEquals(listOf("田中柠檬"), pinyinHits.map { it.name })

        // 拼音首字母搜索
        val initialHits = ActorDirectoryHelper.filterAndSort(
            actors = sampleActors,
            query = "ssyy",
            sortBySurname = true,
            romanizer = fakeRomanizer,
            scriptConverter = fakeScriptConverter
        )
        assertEquals(listOf("三上悠亚"), initialHits.map { it.name })

        // 单字母按姓氏首字母匹配
        val singleLetterHits = ActorDirectoryHelper.filterAndSort(
            actors = sampleActors,
            query = "y",
            sortBySurname = true,
            romanizer = fakeRomanizer,
            scriptConverter = fakeScriptConverter
        )
        assertEquals(listOf("有栖花绯", "与田凛"), singleLetterHits.map { it.name })
    }

    @Test
    fun filterAndSort_preservesDefaultOrderWhenSortBySurnameDisabled() {
        val defaultOrder = ActorDirectoryHelper.filterAndSort(
            actors = sampleActors,
            query = "",
            sortBySurname = false,
            romanizer = fakeRomanizer,
            scriptConverter = fakeScriptConverter
        )
        assertEquals(sampleActors.map { it.name }, defaultOrder.map { it.name })
    }

    @Test
    fun buildIndex_avoidsRepeatedRomanizationAcrossKeystrokes() {
        var calls = 0
        val countingRomanizer: (String) -> String = { name ->
            calls++
            fakeRomanizer(name)
        }
        val indexed = ActorDirectoryHelper.buildIndex(
            actors = sampleActors,
            romanizer = countingRomanizer,
            scriptConverter = fakeScriptConverter
        )
        assertEquals(sampleActors.size, calls)

        // 连续多次键入过滤不应再次调用 romanizer
        val r1 = ActorDirectoryHelper.filterAndGroupIndexed(indexed, "s", scriptConverter = fakeScriptConverter)
        val r2 = ActorDirectoryHelper.filterAndGroupIndexed(indexed, "ss", scriptConverter = fakeScriptConverter)
        val r3 = ActorDirectoryHelper.filterAndGroupIndexed(indexed, "ssyy", scriptConverter = fakeScriptConverter)
        assertEquals(sampleActors.size, calls)
        assertEquals(listOf("三上悠亚"), r1.flatMap { it.actors }.map { it.name })
        assertEquals(listOf("三上悠亚"), r2.flatMap { it.actors }.map { it.name })
        assertEquals(listOf("三上悠亚"), r3.flatMap { it.actors }.map { it.name })
    }
}
