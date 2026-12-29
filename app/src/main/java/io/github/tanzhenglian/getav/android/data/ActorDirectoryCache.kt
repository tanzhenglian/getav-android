package io.github.tanzhenglian.getav.android.data

import android.content.Context
import android.util.Log
import io.github.tanzhenglian.getav.android.model.CatalogLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * 演员目录本地持久化缓存：按（排序/A-Z + 筛选）分视图存储，支持 12 小时增量检查与无损合并。
 */
object ActorDirectoryCache {
    const val INCREMENTAL_CHECK_INTERVAL_MS: Long = 12L * 60L * 60L * 1000L
    private const val MAX_ENTRIES = 16
    private const val FILE_NAME = "GetAVActorCache.json"

    @Serializable
    data class Item(
        val id: String,
        val name: String,
        val avatar: String? = null
    )

    @Serializable
    data class Entry(
        val key: String,
        val total: Int,
        val totalPages: Int,
        val loadedPages: Int,
        val loadedPageNumbers: List<Int>? = null,
        val isComplete: Boolean,
        val lastCheckedAtMs: Long,
        val savedAtMs: Long,
        val items: List<Item>
    ) {
        fun needsIncrementalCheck(nowMs: Long = System.currentTimeMillis()): Boolean {
            return nowMs - lastCheckedAtMs >= INCREMENTAL_CHECK_INTERVAL_MS
        }

        fun resolvedLoadedPageSet(): Set<Int> {
            val saved = loadedPageNumbers?.filter { it >= 1 }
            if (!saved.isNullOrEmpty()) return saved.toSet()
            if (loadedPages > 0) return (1..loadedPages).toSet()
            return emptySet()
        }

        fun materializedActors(host: String): List<CatalogLink> {
            return items.mapNotNull { StarsApiClient.catalogLink(it.id, it.name, it.avatar, host) }
        }
    }

    @Serializable
    private data class StoreFile(
        val entries: MutableMap<String, Entry> = LinkedHashMap()
    )

    data class MergeResult(
        val items: List<Item>,
        val insertedCount: Int,
        val updatedCount: Int,
        val reordered: Boolean = false
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val writeVersion = AtomicLong(0L)
    private lateinit var cacheFile: File
    private var cachedStore: StoreFile? = null

    fun init(context: Context) {
        cacheFile = File(context.applicationContext.cacheDir, FILE_NAME)
    }

    fun merge(
        existing: List<Item>,
        incoming: List<Item>,
        prependNew: Boolean,
        reorderIncomingFirst: Boolean = false
    ): MergeResult {
        if (incoming.isEmpty()) {
            return MergeResult(items = existing, insertedCount = 0, updatedCount = 0, reordered = false)
        }
        if (reorderIncomingFirst) {
            val existingById = LinkedHashMap<String, Item>(existing.size)
            existing.forEach { existingById[it.id] = it }

            val leading = ArrayList<Item>(incoming.size)
            val seenIncoming = LinkedHashSet<String>()
            var insertedCount = 0
            var updatedCount = 0

            for (item in incoming) {
                if (!seenIncoming.add(item.id)) continue
                val old = existingById[item.id]
                if (old != null) {
                    val nextName = item.name.ifBlank { old.name }
                    val nextAvatar = item.avatar?.takeIf { it.isNotBlank() } ?: old.avatar
                    if (nextName != old.name || nextAvatar != old.avatar) {
                        updatedCount++
                    }
                    leading.add(old.copy(name = nextName, avatar = nextAvatar))
                } else {
                    insertedCount++
                    leading.add(item)
                }
            }

            val trailing = existing.filter { it.id !in seenIncoming }
            val finalItems = leading + trailing
            val reordered = finalItems.map { it.id } != existing.map { it.id }
            return MergeResult(
                items = finalItems,
                insertedCount = insertedCount,
                updatedCount = updatedCount,
                reordered = reordered
            )
        }

        val merged = existing.toMutableList()
        val indexById = LinkedHashMap<String, Int>(existing.size)
        existing.forEachIndexed { idx, item -> indexById[item.id] = idx }

        val newItems = mutableListOf<Item>()
        val seenNewIds = HashSet<String>()
        var updatedCount = 0

        for (item in incoming) {
            val existingIdx = indexById[item.id]
            if (existingIdx != null) {
                val old = merged[existingIdx]
                val nextName = item.name.ifBlank { old.name }
                val nextAvatar = item.avatar?.takeIf { it.isNotBlank() } ?: old.avatar
                if (nextName != old.name || nextAvatar != old.avatar) {
                    merged[existingIdx] = old.copy(name = nextName, avatar = nextAvatar)
                    updatedCount++
                }
            } else if (seenNewIds.add(item.id)) {
                newItems.add(item)
            }
        }

        val finalItems = if (newItems.isEmpty()) {
            merged
        } else if (prependNew) {
            newItems + merged
        } else {
            merged + newItems
        }

        return MergeResult(
            items = finalItems,
            insertedCount = newItems.size,
            updatedCount = updatedCount,
            reordered = false
        )
    }

    private fun loadStoreOnIo(): StoreFile {
        cachedStore?.let { return it }
        if (!::cacheFile.isInitialized || !cacheFile.exists()) {
            val empty = StoreFile()
            cachedStore = empty
            return empty
        }
        val loaded = runCatching {
            json.decodeFromString<StoreFile>(cacheFile.readText(Charsets.UTF_8))
        }.getOrElse { StoreFile() }
        cachedStore = loaded
        return loaded
    }

    suspend fun loadEntry(key: String): Entry? = withContext(Dispatchers.IO) {
        if (!::cacheFile.isInitialized) return@withContext null
        val future = ioExecutor.submit<Entry?> {
            loadStoreOnIo().entries[key]
        }
        runCatching { future.get() }.getOrNull()
    }

    fun saveEntry(entry: Entry) {
        if (!::cacheFile.isInitialized || entry.items.isEmpty()) return
        val version = writeVersion.incrementAndGet()
        ioExecutor.execute {
            val store = loadStoreOnIo()
            store.entries[entry.key] = entry
            if (store.entries.size > MAX_ENTRIES) {
                val keepKeys = store.entries.values
                    .sortedByDescending { it.savedAtMs }
                    .take(MAX_ENTRIES)
                    .map { it.key }
                    .toSet()
                store.entries.keys.retainAll(keepKeys)
            }
            cachedStore = store
            if (writeVersion.get() != version) return@execute
            runCatching {
                val encoded = json.encodeToString(store)
                if (writeVersion.get() != version) return@execute
                val tmp = File(cacheFile.parentFile, "$FILE_NAME.tmp")
                tmp.writeText(encoded, Charsets.UTF_8)
                if (writeVersion.get() != version) {
                    tmp.delete()
                    return@execute
                }
                if (!tmp.renameTo(cacheFile)) {
                    cacheFile.writeText(encoded, Charsets.UTF_8)
                    tmp.delete()
                }
            }.onFailure { err ->
                Log.w("ActorDirectoryCache", "Failed to persist actor cache: ${err.message}")
            }
        }
    }

    fun clear() {
        val version = writeVersion.incrementAndGet()
        ioExecutor.execute {
            cachedStore = StoreFile()
            if (!::cacheFile.isInitialized) return@execute
            if (writeVersion.get() != version) return@execute
            runCatching {
                if (cacheFile.exists()) cacheFile.delete()
            }
        }
    }

    suspend fun fileSizeBytes(): Long = withContext(Dispatchers.IO) {
        if (!::cacheFile.isInitialized) return@withContext 0L
        val future = ioExecutor.submit<Long> {
            if (cacheFile.exists()) cacheFile.length() else 0L
        }
        runCatching { future.get() }.getOrDefault(0L)
    }
}
