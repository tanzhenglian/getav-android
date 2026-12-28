package io.github.tanzhenglian.getav.android.data

import android.content.Context
import android.content.SharedPreferences
import android.icu.text.Transliterator
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.model.PlayerPreferences
import io.github.tanzhenglian.getav.android.model.SearchScript
import io.github.tanzhenglian.getav.android.model.WatchEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

object SearchScriptHelper {
    private val toTraditional: Transliterator? by lazy {
        runCatching { Transliterator.getInstance("Hans-Hant") }.getOrNull()
    }
    private val toSimplified: Transliterator? by lazy {
        runCatching { Transliterator.getInstance("Hant-Hans") }.getOrNull()
    }

    private val collectionSegments = setOf(
        "genre", "genres", "tag", "tags", "category", "categories", "label", "labels", "search"
    )

    fun defaultConverter(mode: String, input: String): String {
        val transliterator = when (mode) {
            "Hans-Hant" -> toTraditional
            "Hant-Hans" -> toSimplified
            else -> null
        }
        return runCatching { transliterator?.transliterate(input) ?: input }.getOrDefault(input)
    }

    fun terms(
        script: SearchScript,
        keyword: String,
        converter: (String, String) -> String = ::defaultConverter
    ): Pair<String, String?> {
        return when (script) {
            SearchScript.TRADITIONAL -> converter("Hans-Hant", keyword) to null
            SearchScript.SIMPLIFIED -> converter("Hant-Hans", keyword) to null
            SearchScript.SIMPLIFIED_THEN_TRADITIONAL -> {
                val simplified = converter("Hant-Hans", keyword)
                val traditional = converter("Hans-Hant", keyword)
                simplified to if (traditional == simplified) null else traditional
            }
        }
    }

    fun collectionUrls(
        script: SearchScript,
        rawUrl: String,
        converter: (String, String) -> String = ::defaultConverter
    ): Pair<String, String?> {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return rawUrl to null

        fun variants(keyword: String, replacing: (String) -> String?): Pair<String, String?> {
            val (firstTerm, fallbackTerm) = terms(script, keyword, converter)
            val first = if (firstTerm == keyword) rawUrl else replacing(firstTerm) ?: rawUrl
            val fallback = fallbackTerm?.let { term ->
                if (term == keyword) rawUrl else replacing(term)
            }
            return first to fallback
        }

        val rawPath = uri.rawPath ?: return rawUrl to null
        val segments = rawPath.split('/').toMutableList()
        val lastNonEmptyIndex = segments.indexOfLast { it.isNotEmpty() }
        if (lastNonEmptyIndex < 0) return rawUrl to null

        if (segments[lastNonEmptyIndex].lowercase(Locale.ROOT) == "search" && !uri.rawQuery.isNullOrEmpty()) {
            val queryParts = uri.rawQuery.split('&').map { pair ->
                val eq = pair.indexOf('=')
                if (eq >= 0) pair.substring(0, eq) to pair.substring(eq + 1) else pair to ""
            }
            val fieldIndex = queryParts.indexOfFirst { (k, v) ->
                (k == "q" || k == "keyword") && v.isNotEmpty()
            }
            if (fieldIndex >= 0) {
                val keyword = decodeComponent(queryParts[fieldIndex].second)
                return variants(keyword) { term ->
                    val updatedQuery = queryParts.mapIndexed { idx, (k, v) ->
                        if (idx == fieldIndex) "$k=${encodeQueryValue(term)}"
                        else if (v.isEmpty()) k else "$k=$v"
                    }.joinToString("&")
                    rebuildUri(uri, rawPath = rawPath, rawQuery = updatedQuery)
                }
            }
        }

        if (lastNonEmptyIndex > 0 && segments[lastNonEmptyIndex - 1].lowercase(Locale.ROOT) in collectionSegments) {
            val keyword = decodeComponent(segments[lastNonEmptyIndex])
            return variants(keyword) { term ->
                val encoded = encodePathSegment(term)
                val updated = segments.toMutableList()
                updated[lastNonEmptyIndex] = encoded
                rebuildUri(uri, rawPath = updated.joinToString("/"), rawQuery = uri.rawQuery)
            }
        }
        return rawUrl to null
    }

    private fun decodeComponent(raw: String): String {
        return runCatching {
            URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        }.getOrDefault(raw)
    }

    private fun encodeQueryValue(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
    }

    fun encodePathSegment(value: String): String {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val isUnreserved = (c in 'A'.code..'Z'.code) ||
                (c in 'a'.code..'z'.code) ||
                (c in '0'.code..'9'.code) ||
                c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
            if (isUnreserved) {
                sb.append(c.toChar())
            } else {
                sb.append(String.format(Locale.US, "%%%02X", c))
            }
        }
        return sb.toString()
    }

    private fun rebuildUri(uri: URI, rawPath: String, rawQuery: String?): String? {
        return runCatching {
            val authority = uri.rawAuthority ?: return null
            val sb = StringBuilder()
            sb.append(uri.scheme).append("://").append(authority).append(rawPath)
            if (!rawQuery.isNullOrEmpty()) {
                sb.append('?').append(rawQuery)
            }
            if (!uri.rawFragment.isNullOrEmpty()) {
                sb.append('#').append(uri.rawFragment)
            }
            sb.toString()
        }.getOrNull()
    }
}

class FilmLibrary(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val persistExecutor = Executors.newSingleThreadExecutor()
    private val persistVersions = ConcurrentHashMap<String, AtomicLong>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _favorites = MutableStateFlow(loadList<Film>(KEY_FAVORITES))
    val favorites: StateFlow<List<Film>> = _favorites.asStateFlow()

    private val _history = MutableStateFlow(loadList<WatchEntry>(KEY_HISTORY))
    val history: StateFlow<List<WatchEntry>> = _history.asStateFlow()

    private val _searchHistory = MutableStateFlow(loadList<String>(KEY_SEARCH_HISTORY))
    val searchHistory: StateFlow<List<String>> = _searchHistory.asStateFlow()

    private val _remembersHistory = MutableStateFlow(prefs.getBoolean(KEY_REMEMBERS_HISTORY, true))
    val remembersHistory: StateFlow<Boolean> = _remembersHistory.asStateFlow()

    private val _searchScript = MutableStateFlow(SearchScript.fromKey(prefs.getString(KEY_SEARCH_SCRIPT, null)))
    val searchScript: StateFlow<SearchScript> = _searchScript.asStateFlow()

    private val _cardPreviews = MutableStateFlow(prefs.getBoolean(KEY_CARD_PREVIEWS, true))
    val cardPreviews: StateFlow<Boolean> = _cardPreviews.asStateFlow()

    private val _playerRate = MutableStateFlow(
        prefs.getFloat(KEY_PLAYER_RATE, 1.0f).toDouble().let { stored ->
            if (stored in PlayerPreferences.rates) stored else 1.0
        }
    )
    val playerRate: StateFlow<Double> = _playerRate.asStateFlow()

    private inline fun <reified T> loadList(key: String): List<T> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<T>>(raw) }.getOrDefault(emptyList())
    }

    fun contains(film: Film): Boolean = _favorites.value.any { it.libraryKey == film.libraryKey }

    fun toggleFavorite(film: Film) {
        val current = _favorites.value
        val updated = if (current.any { it.libraryKey == film.libraryKey }) {
            current.filterNot { it.libraryKey == film.libraryKey }
        } else {
            listOf(film) + current
        }
        _favorites.value = updated
        persistAsync(KEY_FAVORITES) { json.encodeToString(updated) }
    }

    fun resumeTime(film: Film): Double {
        if (!_remembersHistory.value) return 0.0
        return _history.value.firstOrNull { it.id == film.libraryKey }?.resumeTime ?: 0.0
    }

    fun recordWatch(film: Film, seconds: Double, duration: Double) {
        if (!_remembersHistory.value || !seconds.isFinite() || seconds < 0.0) return
        val filtered = _history.value.filterNot { it.id == film.libraryKey }
        val updated = (listOf(WatchEntry(film = film, seconds = seconds, duration = duration)) + filtered)
            .take(100)
        _history.value = updated
        persistAsync(KEY_HISTORY) { json.encodeToString(updated) }
    }

    fun clearHistory() {
        _history.value = emptyList()
        persistAsync(KEY_HISTORY) { "[]" }
    }

    fun setRemembersHistory(enabled: Boolean) {
        _remembersHistory.value = enabled
        prefs.edit().putBoolean(KEY_REMEMBERS_HISTORY, enabled).apply()
    }

    fun setSearchScript(script: SearchScript) {
        _searchScript.value = script
        prefs.edit().putString(KEY_SEARCH_SCRIPT, script.key).apply()
    }

    fun setCardPreviews(enabled: Boolean) {
        _cardPreviews.value = enabled
        prefs.edit().putBoolean(KEY_CARD_PREVIEWS, enabled).apply()
    }

    fun setPlayerRate(rate: Double) {
        val valid = if (rate in PlayerPreferences.rates) rate else 1.0
        _playerRate.value = valid
        prefs.edit().putFloat(KEY_PLAYER_RATE, valid.toFloat()).apply()
    }

    fun recordSearch(keyword: String) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        val others = _searchHistory.value.filterNot { it.equals(trimmed, ignoreCase = true) }
        val updated = (listOf(trimmed) + others).take(30)
        _searchHistory.value = updated
        persistAsync(KEY_SEARCH_HISTORY) { json.encodeToString(updated) }
    }

    fun removeSearch(keyword: String) {
        val updated = _searchHistory.value.filterNot { it == keyword }
        _searchHistory.value = updated
        persistAsync(KEY_SEARCH_HISTORY) { json.encodeToString(updated) }
    }

    fun clearSearchHistory() {
        _searchHistory.value = emptyList()
        persistAsync(KEY_SEARCH_HISTORY) { "[]" }
    }

    fun updateMetadata(films: List<Film>) {
        if (films.isEmpty()) return
        val favs = _favorites.value
        val hist = _history.value
        if (favs.isEmpty() && hist.isEmpty()) return

        val incoming = LinkedHashMap<String, Film>(films.size)
        for (film in films) {
            incoming.putIfAbsent(film.libraryKey, film)
        }
        fun refresh(film: Film): Film {
            val current = incoming[film.libraryKey] ?: return film
            return film.copy(
                title = if (current.title != current.code) current.title else film.title,
                badges = current.badges,
                duration = current.duration,
                cover = current.cover ?: film.cover,
                preview = current.preview ?: film.preview
            )
        }
        val updatedFavs = favs.map(::refresh)
        if (updatedFavs != favs) {
            _favorites.value = updatedFavs
            persistAsync(KEY_FAVORITES) { json.encodeToString(updatedFavs) }
        }
        val updatedHist = hist.map { entry -> entry.copy(film = refresh(entry.film)) }
        if (updatedHist != hist) {
            _history.value = updatedHist
            persistAsync(KEY_HISTORY) { json.encodeToString(updatedHist) }
        }
    }

    private fun persistAsync(key: String, encode: () -> String) {
        val counter = persistVersions.computeIfAbsent(key) { AtomicLong(0L) }
        val version = counter.incrementAndGet()
        persistExecutor.execute {
            if (counter.get() != version) return@execute
            val encoded = runCatching(encode).getOrNull() ?: return@execute
            if (counter.get() != version) return@execute
            prefs.edit().putString(key, encoded).apply()
        }
    }

    companion object {
        private const val PREFS_NAME = "getav_film_library"
        private const val KEY_FAVORITES = "library.favorites"
        private const val KEY_HISTORY = "library.history"
        private const val KEY_SEARCH_HISTORY = "library.searchHistory"
        private const val KEY_REMEMBERS_HISTORY = "library.remembersHistory"
        private const val KEY_SEARCH_SCRIPT = "library.searchScript"
        private const val KEY_CARD_PREVIEWS = "library.cardPreviews"
        private const val KEY_PLAYER_RATE = "player.rate"
    }
}
