package io.github.tanzhenglian.getav.android.data

import android.content.Context
import android.util.Log
import io.github.tanzhenglian.getav.android.model.Film
import io.github.tanzhenglian.getav.android.model.NavigationGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

@Serializable
data class HomeSnapshotData(
    val films: List<Film>,
    val navigationGroups: List<NavigationGroup>? = null
)

object HomeSnapshot {
    const val COUNT = 12
    private const val FILE_NAME = "HomeFirstScreen.json"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val writeVersion = AtomicLong(0L)
    private lateinit var snapshotFile: File

    fun init(context: Context) {
        snapshotFile = File(context.applicationContext.cacheDir, FILE_NAME)
    }

    suspend fun load(): HomeSnapshotData? = withContext(Dispatchers.IO) {
        if (!::snapshotFile.isInitialized || !snapshotFile.exists()) return@withContext null
        runCatching {
            json.decodeFromString<HomeSnapshotData>(snapshotFile.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    fun save(films: List<Film>, navigationGroups: List<NavigationGroup> = emptyList()) {
        if (!::snapshotFile.isInitialized) return
        val front = films.take(COUNT)
        if (front.isEmpty()) return
        val version = writeVersion.incrementAndGet()
        val payload = HomeSnapshotData(
            films = front,
            navigationGroups = navigationGroups.ifEmpty { null }
        )
        ioExecutor.execute {
            if (writeVersion.get() != version) return@execute
            runCatching {
                val encoded = json.encodeToString(payload)
                if (writeVersion.get() != version) return@execute
                val tmp = File(snapshotFile.parentFile, "$FILE_NAME.tmp")
                tmp.writeText(encoded, Charsets.UTF_8)
                if (writeVersion.get() != version) {
                    tmp.delete()
                    return@execute
                }
                if (!tmp.renameTo(snapshotFile)) {
                    snapshotFile.writeText(encoded, Charsets.UTF_8)
                    tmp.delete()
                }
            }.onFailure { err ->
                Log.w("HomeSnapshot", "Failed to save home snapshot: ${err.message}")
            }
        }
    }

    suspend fun fileSizeBytes(): Long = withContext(Dispatchers.IO) {
        if (!::snapshotFile.isInitialized || !snapshotFile.exists()) 0L else snapshotFile.length()
    }

    fun clear() {
        if (!::snapshotFile.isInitialized) return
        val version = writeVersion.incrementAndGet()
        ioExecutor.execute {
            if (writeVersion.get() != version) return@execute
            runCatching {
                if (snapshotFile.exists()) snapshotFile.delete()
            }
        }
    }
}
