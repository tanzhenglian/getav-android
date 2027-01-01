package io.github.tanzhenglian.getav.android.cast

import android.util.Log
import android.webkit.CookieManager
import io.github.tanzhenglian.getav.android.web.FilmSource
import io.github.tanzhenglian.getav.android.web.MultiChannelOkHttpPool
import io.github.tanzhenglian.getav.android.web.VideoDiskCache
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal data class CastRelayEndpoints(
    val mediaUrl: String,
    val mimeType: String,
    val subtitleUrl: String?
)

internal data class UpstreamStreamResponse(
    val statusCode: Int,
    val contentType: String?,
    val contentLength: Long,
    val contentRange: String?,
    val acceptRanges: String?,
    val finalUrl: String,
    val bodyStream: InputStream?,
    private val closer: Closeable? = null
) : Closeable {
    override fun close() {
        runCatching { bodyStream?.close() }
        runCatching { closer?.close() }
    }
}

internal interface CastUpstreamFetcher {
    fun fetch(
        url: String,
        source: FilmSource,
        method: String,
        rangeHeader: String?
    ): UpstreamStreamResponse
}

/**
 * 默认上游拉流器：复用多通道 OkHttp 连接池、WebView Cookie 与本地视频磁盘缓存，
 * 避免电视直连 CDN 缺少 Referer/Cookie 导致 403，同时让电视享受 4 通道 CDN 加速。
 */
internal class MultiChannelCastUpstreamFetcher(
    private val diskCache: VideoDiskCache?
) : CastUpstreamFetcher {
    override fun fetch(
        url: String,
        source: FilmSource,
        method: String,
        rangeHeader: String?
    ): UpstreamStreamResponse {
        val isGet = method.equals("GET", ignoreCase = true)
        val isPlaylist = isLikelyPlaylistUrl(url)
        if (isGet && rangeHeader == null && diskCache != null) {
            if (isPlaylist) {
                diskCache.readManifest(url)?.let { bytes ->
                    return UpstreamStreamResponse(
                        statusCode = 200,
                        contentType = MIME_HLS,
                        contentLength = bytes.size.toLong(),
                        contentRange = null,
                        acceptRanges = "bytes",
                        finalUrl = url,
                        bodyStream = ByteArrayInputStream(bytes)
                    )
                }
            } else if (isCacheableSegmentUrl(url)) {
                diskCache.readSegment(url)?.let { bytes ->
                    return UpstreamStreamResponse(
                        statusCode = 200,
                        contentType = guessContentType(url),
                        contentLength = bytes.size.toLong(),
                        contentRange = null,
                        acceptRanges = "bytes",
                        finalUrl = url,
                        bodyStream = ByteArrayInputStream(bytes)
                    )
                }
            }
        }

        val slot = MultiChannelOkHttpPool.nextChannelIndex()
        val client = MultiChannelOkHttpPool.clientAt(slot)
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", source.userAgent)
            .header("Accept", "*/*")
        source.buildReferer(url)?.let { builder.header("Referer", it) }
        source.buildOriginHeader(url)?.let { builder.header("Origin", it) }
        val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
        if (!cookie.isNullOrBlank()) {
            builder.header("Cookie", cookie)
        }
        if (!rangeHeader.isNullOrBlank()) {
            builder.header("Range", rangeHeader)
        }
        if (method.equals("HEAD", ignoreCase = true)) {
            builder.head()
        } else {
            builder.get()
        }

        val call: Call = client.newCall(builder.build())
        val response: Response = call.execute()
        val body = response.body
        val rawStream = if (method.equals("HEAD", ignoreCase = true)) null else body?.byteStream()
        val length = body?.contentLength() ?: response.header("Content-Length")?.toLongOrNull() ?: -1L
        val finalUrl = response.request.url.toString()

        // 命中普通全量分片时边流式透传边异步写入磁盘缓存（不阻塞电视首字节输出）
        val shouldCacheSegment = isGet && rangeHeader == null && response.code == 200 &&
            diskCache != null && !isPlaylist && isCacheableSegmentUrl(url) &&
            length in 1L..MAX_CACHE_SEGMENT_BYTES
        val wrappedStream = if (shouldCacheSegment && rawStream != null) {
            CachingPassthroughInputStream(rawStream, MAX_CACHE_SEGMENT_BYTES) { cached ->
                diskCache?.writeSegmentAsync(url, cached)
            }
        } else {
            rawStream
        }

        return UpstreamStreamResponse(
            statusCode = response.code,
            contentType = response.header("Content-Type"),
            contentLength = length,
            contentRange = response.header("Content-Range"),
            acceptRanges = response.header("Accept-Ranges"),
            finalUrl = finalUrl,
            bodyStream = wrappedStream,
            closer = Closeable {
                runCatching { response.close() }
                runCatching { call.cancel() }
            }
        )
    }

    private fun isLikelyPlaylistUrl(url: String): Boolean {
        val path = runCatching { URI(url).path.orEmpty().lowercase(Locale.ROOT) }.getOrDefault("")
        return path.endsWith(".m3u8") || path.endsWith("/index.txt")
    }

    private fun isCacheableSegmentUrl(url: String): Boolean {
        val path = runCatching { URI(url).path.orEmpty().lowercase(Locale.ROOT) }.getOrDefault("")
        return path.endsWith(".ts") || path.endsWith(".m4s") || path.endsWith(".jpeg") ||
            path.endsWith(".jpg") || path.endsWith(".png") || path.endsWith(".webp") ||
            path.endsWith(".aac")
    }

    companion object {
        private const val MAX_CACHE_SEGMENT_BYTES = 8 * 1024 * 1024
        private const val MIME_HLS = "application/vnd.apple.mpegurl"
    }
}

private class CachingPassthroughInputStream(
    private val delegate: InputStream,
    private val maxBytes: Int,
    private val onComplete: (ByteArray) -> Unit
) : InputStream() {
    private val buffer = ByteArrayOutputStream()
    private var overflowed = false
    private var delivered = false

    override fun read(): Int {
        val value = delegate.read()
        if (value == -1) {
            finishIfEligible()
        } else if (!overflowed) {
            if (buffer.size() < maxBytes) {
                buffer.write(value)
            } else {
                overflowed = true
            }
        }
        return value
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = delegate.read(b, off, len)
        if (n == -1) {
            finishIfEligible()
        } else if (n > 0 && !overflowed) {
            if (buffer.size() + n <= maxBytes) {
                buffer.write(b, off, n)
            } else {
                overflowed = true
            }
        }
        return n
    }

    override fun close() {
        delegate.close()
    }

    private fun finishIfEligible() {
        if (!delivered && !overflowed && buffer.size() > 0) {
            delivered = true
            onComplete(buffer.toByteArray())
        }
    }
}

/**
 * 轻量级局域网 HTTP 媒体中继服务：
 * - 离线目录模式：把手机私有目录里的 `index.m3u8` / `seg-*.ts` / `key*.bin` / `subtitle.vtt` 安全映射给局域网电视；
 * - 在线片源模式：把 HLS 播放列表重写为绝对中继 URL（带单次会话随机 token + 白名单 ID，绝不开放任意代理），
 *   后端自动携带 Referer / Origin / UA / Cookie 并复用 4 通道连接池和磁盘缓存。
 */
internal class CastMediaRelayServer(
    private val upstreamFetcher: CastUpstreamFetcher,
    private val diskCache: VideoDiskCache? = null
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var workerPool: ExecutorService? = null

    @Volatile
    private var activeToken: String = ""

    @Volatile
    private var activeLanHost: String = "127.0.0.1"

    @Volatile
    private var activeSource: CastMediaSource? = null

    private val urlIdSeq = AtomicInteger(0)
    private val idToUrl = ConcurrentHashMap<String, String>()
    private val urlToId = ConcurrentHashMap<String, String>()

    val port: Int
        get() = serverSocket?.localPort ?: -1

    @Synchronized
    fun start(lanHost: String, source: CastMediaSource): CastRelayEndpoints {
        ensureListening()
        activeLanHost = lanHost
        activeToken = generateToken()
        activeSource = source
        idToUrl.clear()
        urlToId.clear()
        urlIdSeq.set(0)

        val base = basePrefix()
        return when (source) {
            is CastMediaSource.OfflineDirectory -> {
                val subFile = File(source.movieDir, "subtitle.vtt")
                val subtitleUrl = if (source.hasSubtitle && subFile.isFile && subFile.length() > 0L) {
                    "$base/subtitle.vtt"
                } else {
                    null
                }
                CastRelayEndpoints(
                    mediaUrl = "$base/index.m3u8",
                    mimeType = MIME_HLS,
                    subtitleUrl = subtitleUrl
                )
            }
            is CastMediaSource.OnlineStream -> {
                val subtitleUrl = if (source.preloadedSubtitleBytes != null || !source.subtitleUrl.isNullOrBlank()) {
                    "$base/subtitle.vtt"
                } else {
                    null
                }
                if (source.filmSource.isHls || !source.filmSource.masterPlaylist.isNullOrBlank()) {
                    CastRelayEndpoints(
                        mediaUrl = "$base/index.m3u8",
                        mimeType = MIME_HLS,
                        subtitleUrl = subtitleUrl
                    )
                } else {
                    val id = registerUpstreamUrl(source.filmSource.url)
                    CastRelayEndpoints(
                        mediaUrl = "$base/asset/$id.mp4",
                        mimeType = "video/mp4",
                        subtitleUrl = subtitleUrl
                    )
                }
            }
        }
    }

    @Synchronized
    fun stop() {
        running.set(false)
        activeSource = null
        activeToken = ""
        idToUrl.clear()
        urlToId.clear()
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        workerPool?.shutdownNow()
        workerPool = null
    }

    private fun ensureListening() {
        if (running.get() && serverSocket?.isClosed == false) return
        val socket = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress("0.0.0.0", 0))
        }
        serverSocket = socket
        running.set(true)
        val pool = ThreadPoolExecutor(
            2,
            24,
            30L,
            TimeUnit.SECONDS,
            SynchronousQueue(),
            ThreadFactory { r ->
                Thread(r, "getav-cast-http-worker").apply { isDaemon = true }
            },
            ThreadPoolExecutor.CallerRunsPolicy()
        )
        workerPool = pool
        acceptThread = Thread({
            while (running.get()) {
                val client = try {
                    socket.accept()
                } catch (_: SocketException) {
                    break
                } catch (_: IOException) {
                    if (!running.get()) break else continue
                }
                pool.execute { handleClient(client) }
            }
        }, "getav-cast-http-accept").apply {
            isDaemon = true
            start()
        }
    }

    private fun basePrefix(): String = "http://$activeLanHost:$port/cast/$activeToken"

    private fun registerUpstreamUrl(url: String): String {
        val existing = urlToId[url]
        if (existing != null) return existing
        val id = urlIdSeq.incrementAndGet().toString()
        val raced = urlToId.putIfAbsent(url, id)
        if (raced != null) return raced
        idToUrl[id] = url
        return id
    }

    private fun handleClient(socket: Socket) {
        socket.use { conn ->
            runCatching {
                conn.soTimeout = CLIENT_SO_TIMEOUT_MS
                conn.tcpNoDelay = true
                val input = BufferedInputStream(conn.getInputStream())
                val output = conn.getOutputStream()

                val requestLine = readAsciiLine(input) ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) {
                    writeSimpleResponse(output, 400, "Bad Request", "Bad Request")
                    return
                }
                val method = parts[0].uppercase(Locale.ROOT)
                val rawTarget = parts[1]
                val headers = readHeaders(input)

                if (method != "GET" && method != "HEAD") {
                    writeSimpleResponse(output, 405, "Method Not Allowed", "Method Not Allowed")
                    return
                }

                val pathOnly = rawTarget.substringBefore('?')
                val prefix = "/cast/$activeToken/"
                val token = activeToken
                val currentSource = activeSource
                if (token.isEmpty() || currentSource == null || !pathOnly.startsWith(prefix)) {
                    writeSimpleResponse(output, 404, "Not Found", "Not Found")
                    return
                }

                val subPath = pathOnly.removePrefix(prefix)
                val rangeHeader = headers["range"]
                routeRequest(
                    source = currentSource,
                    subPath = subPath,
                    method = method,
                    rangeHeader = rangeHeader,
                    output = output
                )
            }.onFailure { err ->
                if (err !is SocketException && err !is IOException) {
                    runCatching { Log.w("GetAV", "CastRelay client error: ${err.message}") }
                }
            }
        }
    }

    private fun routeRequest(
        source: CastMediaSource,
        subPath: String,
        method: String,
        rangeHeader: String?,
        output: OutputStream
    ) {
        when (source) {
            is CastMediaSource.OfflineDirectory -> handleOfflineRequest(
                source = source,
                subPath = subPath,
                method = method,
                rangeHeader = rangeHeader,
                output = output
            )
            is CastMediaSource.OnlineStream -> handleOnlineRequest(
                source = source,
                subPath = subPath,
                method = method,
                rangeHeader = rangeHeader,
                output = output
            )
        }
    }

    private fun handleOfflineRequest(
        source: CastMediaSource.OfflineDirectory,
        subPath: String,
        method: String,
        rangeHeader: String?,
        output: OutputStream
    ) {
        when {
            subPath == "index.m3u8" -> {
                val playlistFile = File(source.movieDir, "index.m3u8")
                if (!playlistFile.isFile) {
                    writeSimpleResponse(output, 404, "Not Found", "Playlist Missing")
                    return
                }
                val raw = playlistFile.readText(Charsets.UTF_8)
                val rewritten = rewriteOfflinePlaylist(raw, basePrefix())
                writeBytesResponse(
                    output = output,
                    statusCode = 200,
                    reason = "OK",
                    contentType = MIME_HLS,
                    body = rewritten.toByteArray(Charsets.UTF_8),
                    headOnly = method == "HEAD"
                )
            }
            subPath == "subtitle.vtt" -> {
                val vtt = File(source.movieDir, "subtitle.vtt")
                serveLocalFile(source.movieDir, vtt, MIME_VTT, method, rangeHeader, output)
            }
            subPath.startsWith("file/") -> {
                val rawName = subPath.removePrefix("file/")
                val decoded = runCatching { URLDecoder.decode(rawName, "UTF-8") }.getOrNull()
                if (decoded.isNullOrBlank() || decoded.contains('/') || decoded.contains('\\') || decoded.contains("..")) {
                    writeSimpleResponse(output, 403, "Forbidden", "Forbidden")
                    return
                }
                val target = File(source.movieDir, decoded)
                serveLocalFile(source.movieDir, target, guessContentType(decoded), method, rangeHeader, output)
            }
            else -> writeSimpleResponse(output, 404, "Not Found", "Not Found")
        }
    }

    private fun serveLocalFile(
        rootDir: File,
        file: File,
        contentType: String,
        method: String,
        rangeHeader: String?,
        output: OutputStream
    ) {
        val canonicalRoot = rootDir.canonicalFile
        val canonicalTarget = runCatching { file.canonicalFile }.getOrNull()
        if (canonicalTarget == null ||
            !canonicalTarget.path.startsWith(canonicalRoot.path + File.separator) ||
            !canonicalTarget.isFile
        ) {
            writeSimpleResponse(output, 404, "Not Found", "Not Found")
            return
        }

        val totalLen = canonicalTarget.length()
        val parsedRange = parseByteRange(rangeHeader, totalLen)
        if (rangeHeader != null && parsedRange == null) {
            val headers = buildString {
                append("HTTP/1.1 416 Range Not Satisfiable\r\n")
                append("Content-Range: bytes */$totalLen\r\n")
                append("Content-Length: 0\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(headers.toByteArray(Charsets.ISO_8859_1))
            output.flush()
            return
        }

        val start = parsedRange?.first ?: 0L
        val end = parsedRange?.last ?: (totalLen - 1L).coerceAtLeast(0L)
        val contentLen = if (totalLen == 0L) 0L else (end - start + 1L)
        val statusCode = if (parsedRange != null) 206 else 200
        val reason = if (parsedRange != null) "Partial Content" else "OK"

        val headerText = buildString {
            append("HTTP/1.1 $statusCode $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: $contentLen\r\n")
            append("Accept-Ranges: bytes\r\n")
            if (parsedRange != null) {
                append("Content-Range: bytes $start-$end/$totalLen\r\n")
            }
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headerText.toByteArray(Charsets.ISO_8859_1))
        if (method == "HEAD" || contentLen == 0L) {
            output.flush()
            return
        }

        RandomAccessFile(canonicalTarget, "r").use { raf ->
            raf.seek(start)
            val buf = ByteArray(STREAM_BUFFER_SIZE)
            var remaining = contentLen
            while (remaining > 0L) {
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val read = raf.read(buf, 0, toRead)
                if (read <= 0) break
                output.write(buf, 0, read)
                remaining -= read
            }
        }
        output.flush()
    }

    private fun handleOnlineRequest(
        source: CastMediaSource.OnlineStream,
        subPath: String,
        method: String,
        rangeHeader: String?,
        output: OutputStream
    ) {
        when {
            subPath == "index.m3u8" -> {
                val preferred = source.preferredPlaylistUrl
                if (!preferred.isNullOrBlank()) {
                    serveRewrittenRemotePlaylist(preferred, source.filmSource, method, output)
                } else if (!source.filmSource.masterPlaylist.isNullOrBlank()) {
                    val rewritten = rewriteOnlinePlaylist(
                        rawPlaylist = source.filmSource.masterPlaylist,
                        baseUrl = source.filmSource.url,
                        relayBase = basePrefix(),
                        registerUrl = ::registerUpstreamUrl
                    )
                    writeBytesResponse(
                        output = output,
                        statusCode = 200,
                        reason = "OK",
                        contentType = MIME_HLS,
                        body = rewritten.toByteArray(Charsets.UTF_8),
                        headOnly = method == "HEAD"
                    )
                } else {
                    serveRewrittenRemotePlaylist(source.filmSource.url, source.filmSource, method, output)
                }
            }
            subPath.startsWith("playlist/") -> {
                val id = subPath.removePrefix("playlist/").substringBefore('.')
                val targetUrl = idToUrl[id]
                if (targetUrl == null) {
                    writeSimpleResponse(output, 404, "Not Found", "Unknown Playlist")
                    return
                }
                serveRewrittenRemotePlaylist(targetUrl, source.filmSource, method, output)
            }
            subPath.startsWith("asset/") -> {
                val id = subPath.removePrefix("asset/").substringBefore('.')
                val targetUrl = idToUrl[id]
                if (targetUrl == null) {
                    writeSimpleResponse(output, 404, "Not Found", "Unknown Asset")
                    return
                }
                proxyUpstreamBinary(targetUrl, source.filmSource, method, rangeHeader, output)
            }
            subPath == "subtitle.vtt" -> {
                val preloaded = source.preloadedSubtitleBytes
                if (preloaded != null && preloaded.isNotEmpty()) {
                    writeBytesResponse(
                        output = output,
                        statusCode = 200,
                        reason = "OK",
                        contentType = MIME_VTT,
                        body = preloaded,
                        headOnly = method == "HEAD"
                    )
                    return
                }
                val subUrl = source.subtitleUrl
                if (subUrl.isNullOrBlank()) {
                    writeSimpleResponse(output, 404, "Not Found", "No Subtitle")
                    return
                }
                proxyUpstreamBinary(subUrl, source.filmSource, method, rangeHeader, output, forcedContentType = MIME_VTT)
            }
            else -> writeSimpleResponse(output, 404, "Not Found", "Not Found")
        }
    }

    private fun serveRewrittenRemotePlaylist(
        playlistUrl: String,
        filmSource: FilmSource,
        method: String,
        output: OutputStream
    ) {
        val resp = try {
            upstreamFetcher.fetch(playlistUrl, filmSource, "GET", null)
        } catch (e: IOException) {
            writeSimpleResponse(output, 502, "Bad Gateway", e.message ?: "Upstream Error")
            return
        }
        resp.use { upstream ->
            if (upstream.statusCode !in 200..299) {
                writeSimpleResponse(output, upstream.statusCode, "Upstream Error", "HTTP ${upstream.statusCode}")
                return
            }
            val rawBytes = upstream.bodyStream?.readBytes() ?: ByteArray(0)
            if (rawBytes.isNotEmpty()) {
                diskCache?.writeManifestAsync(playlistUrl, rawBytes)
            }
            val rawText = String(rawBytes, Charsets.UTF_8)
            val rewritten = rewriteOnlinePlaylist(
                rawPlaylist = rawText,
                baseUrl = upstream.finalUrl.ifBlank { playlistUrl },
                relayBase = basePrefix(),
                registerUrl = ::registerUpstreamUrl
            )
            writeBytesResponse(
                output = output,
                statusCode = 200,
                reason = "OK",
                contentType = MIME_HLS,
                body = rewritten.toByteArray(Charsets.UTF_8),
                headOnly = method == "HEAD"
            )
        }
    }

    private fun proxyUpstreamBinary(
        upstreamUrl: String,
        filmSource: FilmSource,
        method: String,
        rangeHeader: String?,
        output: OutputStream,
        forcedContentType: String? = null
    ) {
        val resp = try {
            upstreamFetcher.fetch(upstreamUrl, filmSource, method, rangeHeader)
        } catch (e: IOException) {
            writeSimpleResponse(output, 502, "Bad Gateway", e.message ?: "Upstream Error")
            return
        }
        resp.use { upstream ->
            val contentType = forcedContentType
                ?: upstream.contentType?.takeIf { it.isNotBlank() }
                ?: guessContentType(upstreamUrl)
            val reason = when (upstream.statusCode) {
                200 -> "OK"
                206 -> "Partial Content"
                404 -> "Not Found"
                416 -> "Range Not Satisfiable"
                else -> "Upstream"
            }
            val headerText = buildString {
                append("HTTP/1.1 ${upstream.statusCode} $reason\r\n")
                append("Content-Type: $contentType\r\n")
                if (upstream.contentLength >= 0L) {
                    append("Content-Length: ${upstream.contentLength}\r\n")
                }
                if (!upstream.contentRange.isNullOrBlank()) {
                    append("Content-Range: ${upstream.contentRange}\r\n")
                }
                append("Accept-Ranges: ${upstream.acceptRanges ?: "bytes"}\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(headerText.toByteArray(Charsets.ISO_8859_1))
            if (method == "HEAD") {
                output.flush()
                return
            }
            val stream = upstream.bodyStream
            if (stream != null) {
                val buf = ByteArray(STREAM_BUFFER_SIZE)
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                }
            }
            output.flush()
        }
    }

    private fun writeBytesResponse(
        output: OutputStream,
        statusCode: Int,
        reason: String,
        contentType: String,
        body: ByteArray,
        headOnly: Boolean
    ) {
        val header = buildString {
            append("HTTP/1.1 $statusCode $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.ISO_8859_1))
        if (!headOnly && body.isNotEmpty()) {
            output.write(body)
        }
        output.flush()
    }

    private fun writeSimpleResponse(
        output: OutputStream,
        statusCode: Int,
        reason: String,
        message: String
    ) {
        val body = message.toByteArray(Charsets.UTF_8)
        writeBytesResponse(output, statusCode, reason, "text/plain; charset=utf-8", body, headOnly = false)
    }

    private fun readAsciiLine(input: InputStream): String? {
        val sb = StringBuilder(128)
        var gotAny = false
        while (true) {
            val ch = input.read()
            if (ch == -1) return if (gotAny) sb.toString() else null
            gotAny = true
            if (ch == '\n'.code) break
            if (ch != '\r'.code) {
                sb.append(ch.toChar())
                if (sb.length > MAX_HEADER_LINE_LENGTH) break
            }
        }
        return sb.toString()
    }

    private fun readHeaders(input: InputStream): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        var count = 0
        while (count < MAX_HEADER_COUNT) {
            val line = readAsciiLine(input) ?: break
            if (line.isEmpty()) break
            val sep = line.indexOf(':')
            if (sep > 0) {
                val key = line.substring(0, sep).trim().lowercase(Locale.ROOT)
                val value = line.substring(sep + 1).trim()
                headers[key] = value
            }
            count++
        }
        return headers
    }

    private fun generateToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val CLIENT_SO_TIMEOUT_MS = 15_000
        private const val STREAM_BUFFER_SIZE = 32 * 1024
        private const val MAX_HEADER_LINE_LENGTH = 8192
        private const val MAX_HEADER_COUNT = 64
        internal const val MIME_HLS = "application/vnd.apple.mpegurl"
        internal const val MIME_VTT = "text/vtt; charset=utf-8"

        private val uriAttrRegex = Regex("""(?<![A-Z0-9-])URI="([^"]+)"""")

        internal fun rewriteOfflinePlaylist(rawPlaylist: String, relayBase: String): String {
            val out = StringBuilder(rawPlaylist.length + 256)
            for (rawLine in rawPlaylist.lineSequence()) {
                val trimmed = rawLine.trim()
                when {
                    trimmed.isEmpty() -> continue
                    trimmed.startsWith("#") -> {
                        val rewritten = uriAttrRegex.replace(trimmed) { match ->
                            val fileName = match.groupValues[1].trim()
                            val encoded = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
                            "URI=\"$relayBase/file/$encoded\""
                        }
                        out.append(rewritten).append('\n')
                    }
                    else -> {
                        val encoded = URLEncoder.encode(trimmed, "UTF-8").replace("+", "%20")
                        out.append("$relayBase/file/$encoded").append('\n')
                    }
                }
            }
            return out.toString()
        }

        internal fun rewriteOnlinePlaylist(
            rawPlaylist: String,
            baseUrl: String,
            relayBase: String,
            registerUrl: (String) -> String
        ): String {
            val baseUri = runCatching { URI(baseUrl) }.getOrNull()
            val out = StringBuilder(rawPlaylist.length + 512)
            var nextUriIsVariantPlaylist = false

            for (rawLine in rawPlaylist.lineSequence()) {
                val trimmed = rawLine.trim()
                when {
                    trimmed.isEmpty() -> continue
                    trimmed.startsWith("#") -> {
                        if (trimmed.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                            nextUriIsVariantPlaylist = true
                        }
                        val isMediaTag = trimmed.startsWith("#EXT-X-MEDIA", ignoreCase = true) ||
                            trimmed.startsWith("#EXT-X-I-FRAME-STREAM-INF", ignoreCase = true)
                        val rewritten = uriAttrRegex.replace(trimmed) { match ->
                            val rawUri = match.groupValues[1].trim()
                            val resolved = resolveUrl(baseUri, rawUri) ?: return@replace match.value
                            val id = registerUrl(resolved)
                            val target = if (isMediaTag || looksLikePlaylist(resolved)) {
                                "$relayBase/playlist/$id.m3u8"
                            } else {
                                "$relayBase/asset/$id.${guessExtension(resolved)}"
                            }
                            "URI=\"$target\""
                        }
                        out.append(rewritten).append('\n')
                    }
                    else -> {
                        val resolved = resolveUrl(baseUri, trimmed)
                        if (resolved != null) {
                            val id = registerUrl(resolved)
                            val target = if (nextUriIsVariantPlaylist || looksLikePlaylist(resolved)) {
                                "$relayBase/playlist/$id.m3u8"
                            } else {
                                "$relayBase/asset/$id.${guessExtension(resolved)}"
                            }
                            out.append(target).append('\n')
                        } else {
                            out.append(trimmed).append('\n')
                        }
                        nextUriIsVariantPlaylist = false
                    }
                }
            }
            return out.toString()
        }

        internal fun parseByteRange(rangeHeader: String?, totalLength: Long): LongRange? {
            if (rangeHeader.isNullOrBlank() || totalLength <= 0L) return null
            val trimmed = rangeHeader.trim()
            if (!trimmed.startsWith("bytes=", ignoreCase = true)) return null
            val firstSpec = trimmed.substring(6).substringBefore(',').trim()
            val dash = firstSpec.indexOf('-')
            if (dash < 0) return null
            val startStr = firstSpec.substring(0, dash).trim()
            val endStr = firstSpec.substring(dash + 1).trim()
            return if (startStr.isEmpty()) {
                val suffix = endStr.toLongOrNull() ?: return null
                if (suffix <= 0L) return null
                val start = (totalLength - suffix).coerceAtLeast(0L)
                start..(totalLength - 1L)
            } else {
                val start = startStr.toLongOrNull() ?: return null
                if (start < 0L || start >= totalLength) return null
                val end = if (endStr.isEmpty()) {
                    totalLength - 1L
                } else {
                    val parsedEnd = endStr.toLongOrNull() ?: return null
                    if (parsedEnd < start) return null
                    minOf(parsedEnd, totalLength - 1L)
                }
                start..end
            }
        }

        private fun resolveUrl(baseUri: URI?, raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return trimmed
            }
            return runCatching { baseUri?.resolve(trimmed)?.toASCIIString() }.getOrNull()
        }

        private fun looksLikePlaylist(url: String): Boolean {
            val path = runCatching { URI(url).path.orEmpty().lowercase(Locale.ROOT) }.getOrDefault("")
            return path.endsWith(".m3u8") || path.endsWith("/index.txt")
        }

        private fun guessExtension(url: String): String {
            val path = runCatching { URI(url).path.orEmpty().lowercase(Locale.ROOT) }.getOrDefault("")
            return when {
                path.endsWith(".ts") -> "ts"
                path.endsWith(".m4s") -> "m4s"
                path.endsWith(".mp4") -> "mp4"
                path.endsWith(".key") || path.endsWith(".bin") -> "key"
                path.endsWith(".aac") -> "aac"
                path.endsWith(".vtt") -> "vtt"
                else -> "ts"
            }
        }
    }
}

private fun guessContentType(urlOrName: String): String {
    val clean = urlOrName.substringBefore('?').lowercase(Locale.ROOT)
    return when {
        clean.endsWith(".m3u8") -> CastMediaRelayServer.MIME_HLS
        clean.endsWith(".ts") -> "video/mp2t"
        clean.endsWith(".mp4") || clean.endsWith(".m4s") -> "video/mp4"
        clean.endsWith(".vtt") -> CastMediaRelayServer.MIME_VTT
        clean.endsWith(".key") || clean.endsWith(".bin") -> "application/octet-stream"
        clean.endsWith(".aac") -> "audio/aac"
        else -> "application/octet-stream"
    }
}
