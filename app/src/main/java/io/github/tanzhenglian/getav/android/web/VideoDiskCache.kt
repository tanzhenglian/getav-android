package io.github.tanzhenglian.getav.android.web

import android.content.Context
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 轻量化磁盘缓存（HLS Manifest 与分片）：
 * - 落盘在应用 `cacheDir/getav-video-cache`，按访问时间 LRU 控容（上限 512MB）；
 * - 写盘异步在后台单线程执行，绝不阻塞播放器读取线程；
 * - 复用历史片源或断点续播时，Manifest（6 小时有效）与已看/已预取分片可毫秒级命中磁盘。
 */
internal class VideoDiskCache internal constructor(
    private val cacheDir: File,
    private val maxDiskBytes: Long = DEFAULT_MAX_DISK_BYTES
) {
    private val ioExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "getav-video-disk-cache").apply { isDaemon = true }
    }
    private val writesSinceTrim = AtomicInteger(0)
    private val lastTouchMs = ConcurrentHashMap<String, Long>()

    init {
        runCatching {
            if (!cacheDir.exists()) cacheDir.mkdirs()
        }
    }

    fun readManifest(url: String): ByteArray? {
        val file = manifestFile(cacheKey(url))
        if (!file.isFile) return null
        val ageMs = System.currentTimeMillis() - file.lastModified()
        if (ageMs > MANIFEST_MAX_AGE_MS || ageMs < 0L) {
            runCatching { file.delete() }
            return null
        }
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        // Manifest 按写入时间严格 6 小时过期，不刷新 lastModified，避免签名过期的播放列表永不失效
        return bytes
    }

    fun invalidateManifest(url: String) {
        val key = cacheKey(url)
        val file = manifestFile(key)
        lastTouchMs.remove(file.name)
        runCatching {
            ioExecutor.execute {
                runCatching { file.delete() }
            }
        }
    }

    fun hasSegment(url: String): Boolean {
        val file = segmentFile(cacheKey(url))
        if (!file.isFile) return false
        val size = file.length()
        return size in 1L..MAX_SINGLE_SEGMENT_BYTES
    }

    fun writeManifestAsync(url: String, bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size > MAX_SINGLE_MANIFEST_BYTES) return
        val copy = bytes.copyOf()
        val key = cacheKey(url)
        runCatching {
            ioExecutor.execute {
                writeAtomically(manifestFile(key), copy)
                maybeTrim()
            }
        }
    }

    fun readSegment(url: String): ByteArray? {
        val file = segmentFile(cacheKey(url))
        if (!file.isFile) return null
        val size = file.length()
        if (size <= 0L || size > MAX_SINGLE_SEGMENT_BYTES) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        touchThrottled(file)
        return bytes
    }

    fun writeSegmentAsync(url: String, bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size > MAX_SINGLE_SEGMENT_BYTES) return
        val copy = bytes.copyOf()
        val key = cacheKey(url)
        runCatching {
            ioExecutor.execute {
                writeAtomically(segmentFile(key), copy)
                maybeTrim()
            }
        }
    }

    fun totalSizeBytes(): Long = runCatching {
        cacheDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".tmp") }
            ?.sumOf { it.length() }
            ?: 0L
    }.getOrDefault(0L)

    fun clearAll() {
        runCatching {
            ioExecutor.submit {
                cacheDir.listFiles()?.forEach { file ->
                    if (file.isFile) {
                        runCatching { file.delete() }
                    }
                }
                lastTouchMs.clear()
                writesSinceTrim.set(0)
            }.get()
        }
    }

    internal fun flushForTest() {
        ioExecutor.submit {}.get()
    }

    private fun manifestFile(key: String): File = File(cacheDir, "$key.m3u8")

    private fun segmentFile(key: String): File = File(cacheDir, "$key.seg")

    private fun writeAtomically(target: File, data: ByteArray) {
        runCatching {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val tmp = File(cacheDir, "${target.name}.tmp")
            tmp.writeBytes(data)
            if (!tmp.renameTo(target)) {
                target.writeBytes(data)
                tmp.delete()
            }
        }
    }

    private fun touchThrottled(file: File) {
        val now = System.currentTimeMillis()
        val key = file.name
        val prev = lastTouchMs[key] ?: 0L
        if (now - prev >= TOUCH_THROTTLE_MS) {
            lastTouchMs[key] = now
            runCatching { file.setLastModified(now) }
        }
    }

    private fun maybeTrim() {
        if (writesSinceTrim.incrementAndGet() < TRIM_EVERY_N_WRITES) return
        writesSinceTrim.set(0)
        trimNow()
    }

    internal fun trimNow() {
        runCatching {
            val files = cacheDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: return
            var total = files.sumOf { it.length() }
            if (total <= maxDiskBytes) return
            val targetBytes = (maxDiskBytes * 0.85).toLong()
            val sorted = files.sortedBy { it.lastModified() }
            for (file in sorted) {
                if (total <= targetBytes) break
                val len = file.length()
                if (file.delete()) {
                    total -= len
                    lastTouchMs.remove(file.name)
                }
            }
        }
    }

    companion object {
        private const val DEFAULT_MAX_DISK_BYTES = 512L * 1024L * 1024L
        private const val MAX_SINGLE_SEGMENT_BYTES = 12 * 1024 * 1024
        private const val MAX_SINGLE_MANIFEST_BYTES = 2 * 1024 * 1024
        private const val MANIFEST_MAX_AGE_MS = 6L * 3600L * 1000L
        private const val TOUCH_THROTTLE_MS = 60_000L
        private const val TRIM_EVERY_N_WRITES = 16

        private val VOLATILE_QUERY_PARAMS = setOf(
            "token", "sig", "signature", "expires", "exp", "e", "md5", "hash", "auth", "hdnts", "policy"
        )

        @Volatile
        private var instance: VideoDiskCache? = null

        fun getInstance(context: Context): VideoDiskCache {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: VideoDiskCache(File(context.applicationContext.cacheDir, "getav-video-cache"))
                    .also { instance = it }
            }
        }

        internal fun cacheKey(rawUrl: String): String {
            val canonical = canonicalizeUrl(rawUrl)
            val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) {
                sb.append(String.format(Locale.ROOT, "%02x", b))
            }
            return sb.toString()
        }

        internal fun canonicalizeUrl(rawUrl: String): String {
            val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return rawUrl
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return rawUrl
            val host = uri.host?.lowercase(Locale.ROOT) ?: return rawUrl
            val isDefaultPort = (scheme == "http" && uri.port == 80) || (scheme == "https" && uri.port == 443)
            val portPart = if (uri.port > 0 && !isDefaultPort) ":${uri.port}" else ""
            val path = uri.rawPath.orEmpty()
            val query = uri.rawQuery
            if (query.isNullOrEmpty()) {
                return "$scheme://$host$portPart$path"
            }
            val kept = query.split('&')
                .filter { it.isNotEmpty() }
                .filterNot { param ->
                    val name = param.substringBefore('=').lowercase(Locale.ROOT)
                    name in VOLATILE_QUERY_PARAMS
                }
                .sorted()
            return if (kept.isEmpty()) {
                "$scheme://$host$portPart$path"
            } else {
                "$scheme://$host$portPart$path?${kept.joinToString("&")}"
            }
        }
    }
}
