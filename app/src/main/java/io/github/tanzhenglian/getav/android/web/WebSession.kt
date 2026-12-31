package io.github.tanzhenglian.getav.android.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.tanzhenglian.getav.android.data.Site
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.ByteArrayInputStream
import java.util.Locale
import kotlin.coroutines.resume

enum class ContentRuleProfile {
    CATALOG,
    DETAIL,
    NONE
}

data class SniffedHlsRequest(
    val url: String,
    val referer: String?,
    val origin: String?,
    val userAgent: String?
)

/**
 * 封装 Android WebView 的会话基类，提供：
 * - DOCUMENT_START_SCRIPT（不支持时自动退回 onPageFinished 补注）
 * - iOS messageHandlers 桥接
 * - 抓取态子资源拦截（图片/字体/媒体/广告），Cloudflare 验证态即时放行
 * - 全框架 HLS (.m3u8) 请求嗅探（覆盖主文档与跨域 iframe）
 */
open class WebSession(
    protected val appContext: Context,
    var entryUrl: String,
    private val autoplay: Boolean = false,
    private val ruleProfile: ContentRuleProfile = ContentRuleProfile.CATALOG,
    private val injectCatalogExtractor: Boolean = true,
    private val injectMediaObservers: Boolean = false,
    lazy: Boolean = false,
    private val extraAllowedHosts: List<String> = emptyList()
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var storage: WebView? = null
    @Volatile
    protected var rulesBypassedForGate: Boolean = false
    @Volatile
    var isDestroyed: Boolean = false
        private set
    @Volatile
    var hasCommittedDocument: Boolean = false
        protected set
    @Volatile
    var isPageLoading: Boolean = false
        protected set
    @Volatile
    var mainFrameLoadFailed: Boolean = false
        protected set
    @Volatile
    var currentUrl: String? = null
        protected set

    private val _hasWebViewFlow = MutableStateFlow(false)
    val hasWebViewFlow: StateFlow<Boolean> = _hasWebViewFlow.asStateFlow()

    val hasWebView: Boolean get() = storage != null

    val webView: WebView
        get() {
            storage?.let { return it }
            val created = createWebView()
            storage = created
            _hasWebViewFlow.value = true
            onWebViewCreated(created)
            return created
        }

    init {
        if (!lazy) {
            runOnMainSync { webView }
        }
    }

    var onShowCustomView: ((android.view.View?, WebChromeClient.CustomViewCallback?) -> Unit)? = null
    var onHideCustomView: (() -> Unit)? = null
    var onExternalMainFrameUrl: ((String) -> Boolean)? = null

    protected open fun onWebViewCreated(webView: WebView) {}
    protected open fun onNavigationStarted(url: String?) {}
    protected open fun onNavigationCommitted(url: String?) {}
    protected open fun onNavigationFinished(url: String?) {}
    protected open fun onNavigationFailed(description: String, isNetworkError: Boolean) {}
    protected open fun onMainFrameHttpError(statusCode: Int, url: String?) {}
    protected open fun onPageReadyMessage(url: String) {}
    protected open fun onFilmRecommendationsMessage(path: String) {}
    protected open fun onFilmFrameMessage(slot: String) {}
    protected open fun onHlsRequestSniffed(request: SniffedHlsRequest) {}

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(): WebView {
        val wv = WebView(appContext.applicationContext)
        wv.setBackgroundColor(Color.BLACK)
        wv.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

        val settings = wv.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = !autoplay
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.cacheMode = WebSettings.LOAD_DEFAULT

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(wv, true)

        wv.addJavascriptInterface(JsBridge(), "__missavBridge")

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            val origins = setOf("*")
            WebViewCompat.addDocumentStartJavaScript(wv, ScriptAssets.bridgeShimJs, origins)
            if (injectCatalogExtractor) {
                WebViewCompat.addDocumentStartJavaScript(
                    wv,
                    "window.__missavExtract = (${ScriptAssets.catalogJs});",
                    origins
                )
            }
            if (injectMediaObservers) {
                WebViewCompat.addDocumentStartJavaScript(wv, ScriptAssets.playlistObserverJs, origins)
                WebViewCompat.addDocumentStartJavaScript(wv, ScriptAssets.filmMediaJs, origins)
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(msg: android.webkit.ConsoleMessage): Boolean {
                if (msg.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) {
                    Log.e("GetAV", "JS ConsoleError: ${msg.message()} (${msg.sourceId()}:${msg.lineNumber()})")
                }
                return super.onConsoleMessage(msg)
            }

            override fun onShowCustomView(view: android.view.View?, callback: CustomViewCallback?) {
                onShowCustomView?.invoke(view, callback) ?: super.onShowCustomView(view, callback)
            }

            override fun onHideCustomView() {
                onHideCustomView?.invoke() ?: super.onHideCustomView()
            }
        }
        wv.webViewClient = SessionWebViewClient()
        return wv
    }

    private inner class JsBridge {
        @JavascriptInterface
        fun onPageReady(url: String) {
            mainHandler.post {
                if (!isDestroyed) onPageReadyMessage(url)
            }
        }

        @JavascriptInterface
        fun onFilmRecommendations(path: String) {
            mainHandler.post {
                if (!isDestroyed) onFilmRecommendationsMessage(path)
            }
        }

        @JavascriptInterface
        fun onFilmFrame(slot: String) {
            mainHandler.post {
                if (!isDestroyed) onFilmFrameMessage(slot)
            }
        }

        @JavascriptInterface
        fun onFetchResult(requestId: String, payloadJson: String) {
            SiteFetcher.completeRequest(requestId, payloadJson)
        }
    }

    private inner class SessionWebViewClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val target = request.url?.toString() ?: return true
            if (isCloudflareUrl(target)) return false
            val allowedByExtra = extraAllowedHosts.any {
                io.github.tanzhenglian.getav.android.data.SiteRules.matchesHost(target, it)
            }
            if (allowedByExtra) return false
            if (onExternalMainFrameUrl?.invoke(target) == true) return true
            return !Site.allows(target)
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (isDestroyed) return
            isPageLoading = true
            hasCommittedDocument = false
            mainFrameLoadFailed = false
            currentUrl = url
            onNavigationStarted(url)
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            if (isDestroyed) return
            hasCommittedDocument = true
            currentUrl = url ?: view.url
            injectFallbackScriptsIfNeeded(view)
            onNavigationCommitted(currentUrl)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (isDestroyed) return
            isPageLoading = false
            hasCommittedDocument = true
            currentUrl = url ?: view.url
            CookieManager.getInstance().flush()
            injectFallbackScriptsIfNeeded(view)
            onNavigationFinished(currentUrl)
        }

        override fun onReceivedHttpError(
            view: WebView,
            request: WebResourceRequest,
            errorResponse: WebResourceResponse
        ) {
            if (isDestroyed || !request.isForMainFrame) return
            onMainFrameHttpError(errorResponse.statusCode, request.url?.toString())
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError
        ) {
            if (isDestroyed || !request.isForMainFrame) return
            Log.e("GetAV", "WebSession onReceivedError url=${request.url} code=${error.errorCode} desc=${error.description}")
            isPageLoading = false
            mainFrameLoadFailed = true
            val code = error.errorCode
            val isNetwork = code in setOf(
                ERROR_HOST_LOOKUP,
                ERROR_CONNECT,
                ERROR_TIMEOUT,
                ERROR_IO,
                ERROR_PROXY_AUTHENTICATION,
                ERROR_FAILED_SSL_HANDSHAKE
            )
            val description = error.description?.toString()?.takeIf { it.isNotBlank() }
                ?: "网络请求失败（错误码 $code）"
            onNavigationFailed(description, isNetwork)
        }

        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest
        ): WebResourceResponse? {
            if (isDestroyed) return null
            val url = request.url?.toString() ?: return null
            val lower = url.lowercase(Locale.ROOT)

            if (injectMediaObservers && isCandidateHlsUrl(url)) {
                val headers = request.requestHeaders ?: emptyMap()
                val referer = headers.entries.firstOrNull { it.key.equals("referer", true) }?.value
                val origin = headers.entries.firstOrNull { it.key.equals("origin", true) }?.value
                val ua = headers.entries.firstOrNull { it.key.equals("user-agent", true) }?.value
                onHlsRequestSniffed(
                    SniffedHlsRequest(
                        url = url,
                        referer = referer,
                        origin = origin,
                        userAgent = ua
                    )
                )
            }

            if (request.isForMainFrame || rulesBypassedForGate || ruleProfile == ContentRuleProfile.NONE) {
                return null
            }
            if (isCloudflareUrl(lower)) {
                return null
            }
            if (shouldBlockSubresource(request.url, lower)) {
                return if (isImageSubresource(request.url)) transparentGifResponse() else emptyBlockedResponse()
            }
            return null
        }
    }

    private fun injectFallbackScriptsIfNeeded(view: WebView) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        view.evaluateJavascript(ScriptAssets.bridgeShimJs, null)
        if (injectCatalogExtractor) {
            view.evaluateJavascript(
                "if (typeof window.__missavExtract !== 'function') { window.__missavExtract = (${ScriptAssets.catalogJs}); }",
                null
            )
        }
        if (injectMediaObservers) {
            view.evaluateJavascript(
                "if (typeof window.__missavObservedHLS !== 'function') { ${ScriptAssets.playlistObserverJs} }",
                null
            )
            view.evaluateJavascript(
                "if (!window.missavFilm) { ${ScriptAssets.filmMediaJs} }",
                null
            )
        }
    }

    private fun shouldBlockSubresource(uri: Uri?, lowerUrl: String): Boolean {
        val path = uri?.path?.lowercase(Locale.ROOT).orEmpty()
        val host = uri?.host?.lowercase(Locale.ROOT).orEmpty()

        if (BLOCKED_AD_HOST_FRAGMENTS.any { host.contains(it) }) {
            return true
        }
        if (FONT_EXTENSIONS.any { path.endsWith(it) } && !path.contains("/cdn/assets/deliveries/")) {
            return true
        }
        if (IMAGE_EXTENSIONS.any { path.endsWith(it) }) {
            return true
        }
        if (ruleProfile == ContentRuleProfile.CATALOG && MEDIA_EXTENSIONS.any { path.endsWith(it) }) {
            return true
        }
        return false
    }

    private fun isCandidateHlsUrl(rawUrl: String): Boolean {
        val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        if (scheme != "https" && scheme != "http") return false
        val path = uri.path?.lowercase(Locale.ROOT).orEmpty()
        if (!path.endsWith(".m3u8")) return false
        return !UNWANTED_MEDIA_REGEX.containsMatchIn(path)
    }

    private fun isCloudflareUrl(lowerUrl: String): Boolean {
        return lowerUrl.contains("challenges.cloudflare.com") ||
            lowerUrl.contains("cloudflare.com") ||
            lowerUrl.contains("/cdn-cgi/challenge-platform/") ||
            lowerUrl.contains("turnstile")
    }

    private fun isImageSubresource(uri: Uri?): Boolean {
        val path = uri?.path?.lowercase(Locale.ROOT).orEmpty()
        return IMAGE_EXTENSIONS.any { path.endsWith(it) } || path.contains("/_next/image")
    }

    private fun transparentGifResponse(): WebResourceResponse {
        return WebResourceResponse(
            "image/gif",
            null,
            200,
            "OK",
            mapOf("Cache-Control" to "public, max-age=3600"),
            ByteArrayInputStream(TRANSPARENT_GIF_BYTES)
        )
    }

    private fun emptyBlockedResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            204,
            "No Content",
            emptyMap(),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    open fun loadUrl(url: String, ignoreCache: Boolean = false) {
        if (isDestroyed) return
        mainHandler.post {
            if (isDestroyed) return@post
            val wv = webView
            wv.settings.cacheMode = if (ignoreCache) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            hasCommittedDocument = false
            isPageLoading = true
            wv.loadUrl(url)
        }
    }

    open fun open(ignoreCache: Boolean = false) {
        loadUrl(entryUrl, ignoreCache = ignoreCache)
    }

    fun stopLoading() {
        mainHandler.post {
            storage?.stopLoading()
            isPageLoading = false
        }
    }

    fun unloadToBlank() {
        mainHandler.post {
            val wv = storage ?: return@post
            wv.stopLoading()
            wv.loadUrl("about:blank")
            isPageLoading = false
            hasCommittedDocument = false
        }
    }

    suspend fun evaluateJsString(script: String): String? = withContext(Dispatchers.Main.immediate) {
        if (isDestroyed || storage == null) return@withContext null
        suspendCancellableCoroutine { cont: CancellableContinuation<String?> ->
            val wv = storage
            if (wv == null || isDestroyed) {
                cont.resume(null)
                return@suspendCancellableCoroutine
            }
            wv.evaluateJavascript(script) { raw ->
                if (!cont.isActive) return@evaluateJavascript
                val decoded = decodeJsEvaluationResult(raw)
                cont.resume(decoded)
            }
        }
    }

    open fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        mainHandler.post {
            storage?.let { wv ->
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.removeJavascriptInterface("__missavBridge")
                wv.destroy()
            }
            storage = null
            _hasWebViewFlow.value = false
        }
    }

    private fun runOnMainSync(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val IMAGE_EXTENSIONS = listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".svg", ".avif", ".ico", ".bmp")
        private val TRANSPARENT_GIF_BYTES = byteArrayOf(
            0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00, 0x01, 0x00, 0x80.toByte(), 0x00, 0x00,
            0x00, 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x21, 0xF9.toByte(),
            0x04, 0x01, 0x00, 0x00, 0x00, 0x00, 0x2C, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01,
            0x00, 0x00, 0x02, 0x02, 0x44, 0x01, 0x00, 0x3B
        )
        private val FONT_EXTENSIONS = listOf(".woff", ".woff2", ".ttf", ".otf", ".eot")
        private val MEDIA_EXTENSIONS = listOf(".mp4", ".webm", ".m3u8", ".ts", ".m4s", ".mp3", ".aac")
        private val BLOCKED_AD_HOST_FRAGMENTS = listOf(
            "doubleclick.net",
            "googlesyndication.com",
            "googletagmanager.com",
            "google-analytics.com",
            "exoclick.com",
            "juicyads.com",
            "trafficjunky",
            "popads.net",
            "popcash.net",
            "adsterra",
            "stripchat",
            "chaturbate",
            "camsk5.com"
        )
        private val UNWANTED_MEDIA_REGEX = Regex(
            "(?:^|[/._-])(preview|trailer|thumbnail|ads?|preroll|vast|banner|promo)(?:[/._-]|$)",
            RegexOption.IGNORE_CASE
        )

        fun decodeJsEvaluationResult(raw: String?): String? {
            if (raw == null || raw == "null" || raw == "undefined") return null
            val element = runCatching { json.parseToJsonElement(raw) }.getOrNull()
            return if (element is JsonPrimitive) {
                element.contentOrNull
            } else {
                raw
            }
        }
    }
}
