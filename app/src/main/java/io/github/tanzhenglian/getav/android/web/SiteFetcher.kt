package io.github.tanzhenglian.getav.android.web

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import io.github.tanzhenglian.getav.android.data.Site
import io.github.tanzhenglian.getav.android.data.SiteRules
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.lang.ref.WeakReference
import java.net.URI
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

sealed class JsonFetchOutcome {
    data class Data(val body: String) : JsonFetchOutcome()
    data class NeedsWebSession(val reason: String) : JsonFetchOutcome()
    data class HttpError(val code: Int) : JsonFetchOutcome()
    data class Failed(val message: String) : JsonFetchOutcome()
}

/**
 * 复用已通过验证的 WebView 同源会话，以轻量 fetch + DOMParser 抓取列表、目录、详情页以及 `/api/stars` JSON 接口。
 */
object SiteFetcher {
    @Serializable
    data class FetchPayload(
        val raw: String,
        val url: String
    )

    @Serializable
    private data class JsonBridgePayload(
        val status: Int = 0,
        val contentType: String = "",
        val body: String = "",
        val error: String? = null
    )

    data class Result(
        val raw: String,
        val finalUrl: String
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val pending = ConcurrentHashMap<String, CompletableDeferred<String?>>()

    @Volatile
    private var anchorRef: WeakReference<WebView>? = null

    @Volatile
    private var anchorUrl: String? = null

    fun register(anchor: WebView, currentUrl: String?) {
        anchorRef = WeakReference(anchor)
        anchorUrl = currentUrl
    }

    fun registerIfNeeded(anchor: WebView, currentUrl: String?) {
        if (anchorRef?.get() == null) {
            anchorRef = WeakReference(anchor)
            anchorUrl = currentUrl
        }
    }

    fun unregister(anchor: WebView) {
        if (anchorRef?.get() === anchor) {
            anchorRef = null
            anchorUrl = null
        }
    }

    val isAvailable: Boolean
        get() {
            val wv = anchorRef?.get() ?: return false
            val current = anchorUrl ?: return false
            return Site.allows(current) && wv.isAttachedToWindow
        }

    fun completeRequest(requestId: String, payloadJson: String) {
        pending.remove(requestId)?.complete(payloadJson.takeIf { it.isNotEmpty() && it != "null" })
    }

    suspend fun fetchAndExtract(url: String, mode: String): Result? {
        val webView = anchorRef?.get() ?: return null
        val originUrl = anchorUrl ?: return null
        if (!Site.allows(originUrl) || !Site.allows(url)) return null
        if (SiteRules.origin(originUrl) != SiteRules.origin(url)) return null

        val requestId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<String?>()
        pending[requestId] = deferred

        val targetArg = json.encodeToString(url)
        val modeArg = json.encodeToString(mode)
        val hostsArg = json.encodeToString(Site.allowedHosts)
        val reqIdArg = json.encodeToString(requestId)

        val script = """
            (async function() {
              var reqId = $reqIdArg;
              var targetURL = $targetArg;
              var mode = $modeArg;
              var allowedHosts = $hostsArg;
              var finish = function(val) {
                try { window.__missavBridge && window.__missavBridge.onFetchResult(reqId, val ? JSON.stringify(val) : ""); } catch (e) {}
              };
              if (typeof window.__missavExtract !== 'function') { finish(null); return; }
              var controller = new AbortController();
              var timer = setTimeout(function() { controller.abort(); }, 4500);
              try {
                var response = await fetch(targetURL, {
                  credentials: 'include',
                  redirect: 'follow',
                  cache: 'no-cache',
                  signal: controller.signal
                });
                if (!response.ok) { finish(null); return; }
                var contentType = (response.headers.get('content-type') || '').toLowerCase();
                if (contentType.indexOf('html') === -1) { finish(null); return; }
                var html = await response.text();
                if (!html || html.length < 128) { finish(null); return; }
                var doc = new DOMParser().parseFromString(html, 'text/html');
                var finalURL = response.url || targetURL;
                var raw = window.__missavExtract(mode, doc, finalURL, allowedHosts);
                finish({ raw: raw, url: finalURL });
              } catch (e) {
                finish(null);
              } finally {
                clearTimeout(timer);
              }
            })();
        """.trimIndent()

        mainHandler.post {
            runCatching {
                webView.evaluateJavascript(script, null)
            }.onFailure {
                pending.remove(requestId)?.complete(null)
            }
        }

        val payloadStr = withTimeoutOrNull(5500L) {
            deferred.await()
        }
        pending.remove(requestId)
        if (payloadStr.isNullOrEmpty()) return null
        val payload = runCatching { json.decodeFromString<FetchPayload>(payloadStr) }.getOrNull() ?: return null
        if (!Site.allows(payload.url)) return null
        return Result(raw = payload.raw, finalUrl = payload.url)
    }

    /**
     * 通过已建立同源会话的 WebView 执行 JSON 请求；支持跨镜像域名自动退回相对路径，并准确区分会话缺失与真实网络错误。
     */
    suspend fun fetchJson(
        url: String,
        preferredWebView: WebView? = null,
        preferredUrl: String? = null,
        timeoutMs: Long = 12_000L
    ): JsonFetchOutcome {
        if (!Site.allows(url)) {
            return JsonFetchOutcome.Failed("不支持的请求地址")
        }

        val candidates = mutableListOf<Pair<WebView, String>>()
        if (preferredWebView != null && !preferredUrl.isNullOrBlank() && preferredWebView.isAttachedToWindow) {
            candidates.add(preferredWebView to preferredUrl)
        }
        val anchorWv = anchorRef?.get()
        val anchorCur = anchorUrl
        if (anchorWv != null && !anchorCur.isNullOrBlank() &&
            anchorWv.isAttachedToWindow && candidates.none { it.first === anchorWv }
        ) {
            candidates.add(anchorWv to anchorCur)
        }

        var bestOutcome: JsonFetchOutcome? = null
        for ((webView, originUrl) in candidates) {
            val fetchTarget = sameOriginFetchTarget(url, originUrl) ?: continue
            // 若 WebView 尚未挂载或仍在加载，短暂等待一次以避免抢跑 Cloudflare Cookie
            if (webView.progress in 1..99) {
                repeat(8) {
                    if (webView.progress >= 100) return@repeat
                    delay(150L)
                }
            }
            val outcome = fetchJsonViaWebView(webView, fetchTarget, timeoutMs)
            when (outcome) {
                is JsonFetchOutcome.Data, is JsonFetchOutcome.HttpError -> return outcome
                is JsonFetchOutcome.Failed -> {
                    if (outcome.message.contains("超时")) return outcome
                    bestOutcome = outcome
                }
                is JsonFetchOutcome.NeedsWebSession -> {
                    if (bestOutcome is JsonFetchOutcome.Failed) continue
                    bestOutcome = outcome
                }
            }
        }

        return bestOutcome ?: JsonFetchOutcome.NeedsWebSession("尚未建立站点会话")
    }

    internal fun sameOriginFetchTarget(targetUrl: String, originUrl: String): String? {
        if (!Site.allows(originUrl)) return null
        val originUri = runCatching { URI(originUrl) }.getOrNull() ?: return null
        val targetUri = runCatching { URI(targetUrl) }.getOrNull() ?: return null
        if (!originUri.scheme.equals("https", ignoreCase = true)) return null
        val originHost = originUri.host?.lowercase(Locale.ROOT) ?: return null
        val targetHost = targetUri.host?.lowercase(Locale.ROOT) ?: return null
        if (originHost == targetHost && originUri.port == targetUri.port) {
            return targetUrl
        }
        val path = targetUri.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
        val query = targetUri.rawQuery
        return if (query.isNullOrEmpty()) path else "$path?$query"
    }

    private suspend fun fetchJsonViaWebView(
        webView: WebView,
        target: String,
        timeoutMs: Long
    ): JsonFetchOutcome {
        val requestId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<String?>()
        pending[requestId] = deferred

        val effectiveTimeoutMs = maxOf(4_000L, timeoutMs)
        val targetArg = json.encodeToString(target)
        val reqIdArg = json.encodeToString(requestId)

        val script = """
            (async function() {
              var reqId = $reqIdArg;
              var targetURL = $targetArg;
              var finish = function(val) {
                try { window.__missavBridge && window.__missavBridge.onFetchResult(reqId, JSON.stringify(val)); } catch (e) {}
              };
              var controller = new AbortController();
              var timer = setTimeout(function() { controller.abort(); }, $effectiveTimeoutMs);
              try {
                var response = await fetch(targetURL, {
                  credentials: 'include',
                  redirect: 'follow',
                  cache: 'default',
                  headers: { 'Accept': 'application/json' },
                  signal: controller.signal
                });
                var contentType = (response.headers.get('content-type') || '').toLowerCase();
                var body = await response.text();
                finish({ status: response.status, contentType: contentType, body: body });
              } catch (err) {
                var name = err && err.name ? String(err.name) : '';
                var msg = err && err.message ? String(err.message) : String(err || 'fetch_failed');
                finish({ error: name === 'AbortError' ? 'timeout' : msg });
              } finally {
                clearTimeout(timer);
              }
            })();
        """.trimIndent()

        mainHandler.post {
            runCatching {
                webView.evaluateJavascript(script, null)
            }.onFailure { err ->
                pending.remove(requestId)?.complete(null)
                err.hashCode()
            }
        }

        val payloadStr = withTimeoutOrNull(effectiveTimeoutMs + 1500L) {
            deferred.await()
        }
        pending.remove(requestId)
        if (payloadStr.isNullOrEmpty()) {
            return JsonFetchOutcome.Failed("请求超时，请检查网络后重试")
        }
        val payload = runCatching {
            json.decodeFromString<JsonBridgePayload>(payloadStr)
        }.getOrNull() ?: return JsonFetchOutcome.Failed("站点接口返回空结果")

        val err = payload.error
        if (!err.isNullOrEmpty()) {
            return if (err == "timeout") {
                JsonFetchOutcome.Failed("请求超时，请检查网络后重试")
            } else {
                JsonFetchOutcome.Failed("网络请求失败（$err）")
            }
        }
        return classifyJsonResponse(payload.status, payload.contentType, payload.body)
    }

    internal fun classifyJsonResponse(
        status: Int,
        contentType: String,
        body: String
    ): JsonFetchOutcome {
        val lowerType = contentType.lowercase(Locale.ROOT)
        if (status in 200..299) {
            if (lowerType.contains("json")) {
                return JsonFetchOutcome.Data(body)
            }
            val prefix = body.take(64).trim()
            if (prefix.startsWith("{") || prefix.startsWith("[")) {
                return JsonFetchOutcome.Data(body)
            }
            val lowerPrefix = prefix.lowercase(Locale.ROOT)
            if (lowerType.contains("html") || lowerPrefix.startsWith("<!doctype") || lowerPrefix.startsWith("<html")) {
                return JsonFetchOutcome.NeedsWebSession("返回 HTML 验证页")
            }
            return JsonFetchOutcome.Failed("接口返回非 JSON 数据")
        }
        if (status == 403 || status == 503) {
            return JsonFetchOutcome.NeedsWebSession("HTTP $status")
        }
        if (status > 0) {
            return JsonFetchOutcome.HttpError(status)
        }
        return JsonFetchOutcome.Failed("站点返回异常响应")
    }
}
