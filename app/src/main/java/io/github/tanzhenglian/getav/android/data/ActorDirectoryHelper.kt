package io.github.tanzhenglian.getav.android.data

import android.icu.text.Transliterator
import io.github.tanzhenglian.getav.android.model.CatalogLink
import io.github.tanzhenglian.getav.android.model.SearchScript
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class ActorLetterGroup(
    val letter: String,
    val actors: List<CatalogLink>
)

data class IndexedActor(
    val actor: CatalogLink,
    val letter: String,
    val sortKey: String,
    val compactPinyin: String,
    val initials: String,
    val lowerName: String,
    val simplifiedName: String
)

/**
 * 演员目录辅助工具：支持按姓氏拼音/拉丁首字母排序分组，以及中文（简繁）、英文、拼音与首字母即时搜索。
 * 拆分预索引与过滤阶段，避免输入搜索词时在主线程重复调用 ICU Transliterator。
 */
object ActorDirectoryHelper {
    private const val MAX_CACHE_ENTRIES = 4096
    private val transliteratorLock = Any()
    private val romanizeCache = ConcurrentHashMap<String, String>()
    private val simplifiedCache = ConcurrentHashMap<String, String>()

    private val latinTransliterator: Transliterator? by lazy {
        runCatching {
            Transliterator.getInstance("Han-Latin; Any-Latin; NFD; [:Nonspacing Mark:] Remove; NFC")
        }.getOrNull()
    }

    fun defaultRomanizer(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""
        romanizeCache[trimmed]?.let { return it }
        val result = runCatching {
            val trans = latinTransliterator ?: return@runCatching trimmed
            synchronized(transliteratorLock) {
                trans.transliterate(trimmed)
            }
        }.getOrDefault(trimmed)
        if (romanizeCache.size >= MAX_CACHE_ENTRIES) {
            romanizeCache.clear()
        }
        romanizeCache[trimmed] = result
        return result
    }

    private fun cachedToSimplified(
        input: String,
        scriptConverter: (String, String) -> String
    ): String {
        if (scriptConverter !== SearchScriptHelper::defaultConverter) {
            return scriptConverter("Hant-Hans", input)
        }
        simplifiedCache[input]?.let { return it }
        val converted = scriptConverter("Hant-Hans", input)
        if (simplifiedCache.size >= MAX_CACHE_ENTRIES) {
            simplifiedCache.clear()
        }
        simplifiedCache[input] = converted
        return converted
    }

    fun surnameInitial(
        name: String,
        romanizer: (String) -> String = ::defaultRomanizer
    ): String {
        val romanized = normalizeRomanized(romanizer(name))
        val firstAscii = romanized.firstOrNull()?.takeIf { it in 'a'..'z' }
        return firstAscii?.uppercaseChar()?.toString() ?: "#"
    }

    fun isPureAsciiQuery(query: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return false
        var hasLetter = false
        for (ch in trimmed) {
            if (ch.code >= 128) return false
            if (ch in 'a'..'z' || ch in 'A'..'Z') hasLetter = true
        }
        return hasLetter
    }

    fun buildIndex(
        actors: List<CatalogLink>,
        romanizer: (String) -> String = ::defaultRomanizer,
        scriptConverter: (String, String) -> String = SearchScriptHelper::defaultConverter
    ): List<IndexedActor> {
        return actors.map { actor ->
            val romanized = normalizeRomanized(romanizer(actor.name))
            val firstAscii = romanized.firstOrNull()?.takeIf { it in 'a'..'z' }
            val letter = firstAscii?.uppercaseChar()?.toString() ?: "#"
            val tokens = romanized.split(' ').filter { it.isNotEmpty() }
            val initials = buildString {
                for (token in tokens) {
                    val ch = token.firstOrNull { it in 'a'..'z' || it in '0'..'9' }
                    if (ch != null) append(ch)
                }
            }
            val compactPinyin = tokens.joinToString("")
            val lowerName = actor.name.lowercase(Locale.ROOT)
            val simplifiedName = cachedToSimplified(actor.name, scriptConverter).lowercase(Locale.ROOT)
            val sortKey = compactPinyin.ifEmpty { lowerName }
            IndexedActor(
                actor = actor,
                letter = letter,
                sortKey = sortKey,
                compactPinyin = compactPinyin,
                initials = initials,
                lowerName = lowerName,
                simplifiedName = simplifiedName
            )
        }
    }

    fun filterIndexed(
        indexed: List<IndexedActor>,
        query: String,
        sortBySurname: Boolean,
        searchScript: SearchScript = SearchScript.SIMPLIFIED_THEN_TRADITIONAL,
        scriptConverter: (String, String) -> String = SearchScriptHelper::defaultConverter
    ): List<CatalogLink> {
        val filtered = filterOnly(indexed, query, searchScript, scriptConverter)
        val ordered = if (sortBySurname) sortIndexed(filtered) else filtered
        return ordered.map { it.actor }
    }

    fun filterAndGroupIndexed(
        indexed: List<IndexedActor>,
        query: String,
        searchScript: SearchScript = SearchScript.SIMPLIFIED_THEN_TRADITIONAL,
        scriptConverter: (String, String) -> String = SearchScriptHelper::defaultConverter
    ): List<ActorLetterGroup> {
        val sorted = sortIndexed(filterOnly(indexed, query, searchScript, scriptConverter))
        if (sorted.isEmpty()) return emptyList()
        val grouped = LinkedHashMap<String, MutableList<CatalogLink>>()
        for (item in sorted) {
            grouped.getOrPut(item.letter) { mutableListOf() }.add(item.actor)
        }
        return grouped.map { (letter, list) -> ActorLetterGroup(letter = letter, actors = list) }
    }

    fun filterAndSort(
        actors: List<CatalogLink>,
        query: String,
        sortBySurname: Boolean,
        searchScript: SearchScript = SearchScript.SIMPLIFIED_THEN_TRADITIONAL,
        romanizer: (String) -> String = ::defaultRomanizer,
        scriptConverter: (String, String) -> String = SearchScriptHelper::defaultConverter
    ): List<CatalogLink> {
        val indexed = buildIndex(actors, romanizer, scriptConverter)
        return filterIndexed(indexed, query, sortBySurname, searchScript, scriptConverter)
    }

    fun filterAndGroupBySurname(
        actors: List<CatalogLink>,
        query: String,
        searchScript: SearchScript = SearchScript.SIMPLIFIED_THEN_TRADITIONAL,
        romanizer: (String) -> String = ::defaultRomanizer,
        scriptConverter: (String, String) -> String = SearchScriptHelper::defaultConverter
    ): List<ActorLetterGroup> {
        val indexed = buildIndex(actors, romanizer, scriptConverter)
        return filterAndGroupIndexed(indexed, query, searchScript, scriptConverter)
    }

    private fun filterOnly(
        indexed: List<IndexedActor>,
        query: String,
        searchScript: SearchScript,
        scriptConverter: (String, String) -> String
    ): List<IndexedActor> {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty()) return indexed

        val (primaryTerm, fallbackTerm) = SearchScriptHelper.terms(
            script = searchScript,
            keyword = trimmedQuery,
            converter = scriptConverter
        )
        val queryCandidates = LinkedHashSet<String>().apply {
            add(trimmedQuery.lowercase(Locale.ROOT))
            if (primaryTerm.isNotBlank()) add(primaryTerm.lowercase(Locale.ROOT))
            if (!fallbackTerm.isNullOrBlank()) add(fallbackTerm.lowercase(Locale.ROOT))
        }
        val asciiQuery = normalizeCompactAscii(trimmedQuery)

        return indexed.filter { item ->
            val directHit = queryCandidates.any { q ->
                item.lowerName.contains(q) || item.simplifiedName.contains(q)
            }
            if (directHit) return@filter true
            if (asciiQuery.isEmpty()) return@filter false
            if (asciiQuery.length == 1) {
                item.letter.equals(asciiQuery, ignoreCase = true)
            } else {
                item.compactPinyin.contains(asciiQuery) || item.initials.startsWith(asciiQuery)
            }
        }
    }

    private fun sortIndexed(items: List<IndexedActor>): List<IndexedActor> {
        return items.sortedWith(
            compareBy<IndexedActor> { if (it.letter == "#") 1 else 0 }
                .thenBy { it.letter }
                .thenBy { it.sortKey }
                .thenBy { it.actor.name }
        )
    }

    private fun normalizeRomanized(raw: String): String {
        val sb = StringBuilder(raw.length)
        var lastWasSpace = true
        for (ch in raw.lowercase(Locale.ROOT)) {
            when {
                ch in 'a'..'z' || ch in '0'..'9' -> {
                    sb.append(ch)
                    lastWasSpace = false
                }
                !lastWasSpace -> {
                    sb.append(' ')
                    lastWasSpace = true
                }
            }
        }
        return sb.toString().trim()
    }

    private fun normalizeCompactAscii(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw.lowercase(Locale.ROOT)) {
            if (ch in 'a'..'z' || ch in '0'..'9') sb.append(ch)
        }
        return sb.toString()
    }
}
