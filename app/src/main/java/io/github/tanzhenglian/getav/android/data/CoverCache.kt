package io.github.tanzhenglian.getav.android.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import android.webkit.CookieManager
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.fetch.SourceFetchResult
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.Options
import io.github.tanzhenglian.getav.android.model.CatalogLink
import io.github.tanzhenglian.getav.android.model.Film
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import org.aomedia.avif.android.AvifDecoder
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

object CoverCache {
    private const val IMAGE_CACHE_DIR = "GetAVImageCache"
    private const val DISK_CACHE_MAX_BYTES = 180L * 1024L * 1024L
    private const val MEMORY_CACHE_MAX_BYTES = 64L * 1024L * 1024L
    private const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private lateinit var appContext: Context
    private lateinit var cacheDir: File
    lateinit var imageLoader: ImageLoader
        private set

    private val _cacheEpoch = AtomicLong(0L)
    val cacheEpoch: Long get() = _cacheEpoch.get()

    fun init(context: Context) {
        appContext = context.applicationContext
        cacheDir = File(appContext.cacheDir, IMAGE_CACHE_DIR)

        val imageDispatcher = Dispatcher().apply {
            maxRequests = 8
            maxRequestsPerHost = 2
        }
        val okHttp = OkHttpClient.Builder()
            .dispatcher(imageDispatcher)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request()
                val targetUrl = req.url.toString()
                val cookie = runCatching {
                    CookieManager.getInstance().getCookie(targetUrl)
                }.getOrNull()
                val builder = req.newBuilder()
                    .header("Accept", "image/avif,image/webp,image/jpeg,image/png,image/*,*/*;q=0.8")
                    .header("Referer", "https://${Site.activeHost}/")
                    .header("User-Agent", DEFAULT_USER_AGENT)
                if (!cookie.isNullOrEmpty()) {
                    builder.header("Cookie", cookie)
                }
                chain.proceed(builder.build())
            }
            .build()

        imageLoader = ImageLoader.Builder(appContext)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { okHttp }))
                add(AvifImageDecoderFactory())
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizeBytes(MEMORY_CACHE_MAX_BYTES)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.toOkioPath())
                    .maxSizeBytes(DISK_CACHE_MAX_BYTES)
                    .build()
            }
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .build()
    }

    fun prefetchFilms(films: List<Film>, limit: Int = 8) {
        if (!::imageLoader.isInitialized) return
        films.take(limit).forEach { film ->
            val url = film.cover ?: return@forEach
            val request = ImageRequest.Builder(appContext)
                .data(url)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .build()
            imageLoader.enqueue(request)
        }
    }

    fun prefetchPortraits(directory: List<CatalogLink>, limit: Int = 10) {
        if (!::imageLoader.isInitialized) return
        directory.take(limit).forEach { item ->
            val url = item.portrait ?: return@forEach
            val request = ImageRequest.Builder(appContext)
                .data(url)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .build()
            imageLoader.enqueue(request)
        }
    }

    suspend fun cacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        val imageBytes = if (::cacheDir.isInitialized) directorySize(cacheDir) else 0L
        val snapshotBytes = HomeSnapshot.fileSizeBytes()
        val actorBytes = ActorDirectoryCache.fileSizeBytes()
        imageBytes + snapshotBytes + actorBytes
    }

    suspend fun clearAllCaches() = withContext(Dispatchers.IO) {
        _cacheEpoch.incrementAndGet()
        if (::imageLoader.isInitialized) {
            imageLoader.memoryCache?.clear()
            imageLoader.diskCache?.clear()
        }
        HomeSnapshot.clear()
        ActorDirectoryCache.clear()
        ActorsDirectoryStore.clearMemoryCache()
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { file ->
            if (file.isFile) total += file.length()
        }
        return total
    }

    /**
     * 使用官方 AOMedia libavif (libdav1d) 解码全部 AVIF 封面图（含 AV1 High / yuv444p 与 10-bit），
     * 解决系统 ImageDecoder 不支持 High Profile (MA1A) AVIF 的问题并兼容 Android 10+。
     */
    private class AvifImageDecoderFactory : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader
        ): Decoder? {
            if (!isAvif(result.mimeType, result.source)) return null
            return AvifImageDecoder(result.source)
        }

        private fun isAvif(mimeType: String?, source: ImageSource): Boolean {
            if (mimeType?.equals("image/avif", ignoreCase = true) == true) return true
            val peek = source.source().peek()
            if (!peek.request(12)) return false
            val header = peek.buffer.copy().readByteArray(12)
            // ISO BMFF ftyp box: bytes 4..7 == "ftyp", bytes 8..11 == "avif" / "avis"
            return header[4] == 'f'.code.toByte() &&
                header[5] == 't'.code.toByte() &&
                header[6] == 'y'.code.toByte() &&
                header[7] == 'p'.code.toByte() &&
                header[8] == 'a'.code.toByte() &&
                header[9] == 'v'.code.toByte() &&
                header[10] == 'i'.code.toByte()
        }
    }

    private class AvifImageDecoder(
        private val source: ImageSource
    ) : Decoder {
        override suspend fun decode(): DecodeResult = withContext(Dispatchers.IO) {
            val bytes = source.source().use { it.readByteArray() }
            if (bytes.isEmpty()) throw IOException("Empty AVIF payload")

            val directBuffer = ByteBuffer.allocateDirect(bytes.size)
            directBuffer.put(bytes)
            directBuffer.rewind()

            val info = AvifDecoder.Info()
            if (AvifDecoder.getInfo(directBuffer, bytes.size, info) &&
                info.width in 1..8192 &&
                info.height in 1..8192
            ) {
                val bitmap = Bitmap.createBitmap(info.width, info.height, Bitmap.Config.ARGB_8888)
                directBuffer.rewind()
                if (AvifDecoder.decode(directBuffer, bytes.size, bitmap, 1)) {
                    return@withContext DecodeResult(
                        image = bitmap.asImage(),
                        isSampled = false
                    )
                }
                bitmap.recycle()
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                directBuffer.rewind()
                val imgSource = ImageDecoder.createSource(directBuffer)
                val bitmap = ImageDecoder.decodeBitmap(imgSource) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                return@withContext DecodeResult(
                    image = bitmap.asImage(),
                    isSampled = false
                )
            }
            throw IOException("Failed to decode AVIF image")
        }
    }
}
