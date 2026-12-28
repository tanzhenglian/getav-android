package io.github.tanzhenglian.getav.android.web

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import io.github.tanzhenglian.getav.android.data.Site
import io.github.tanzhenglian.getav.android.data.SiteRules
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 复用首页已通过验证的 WebView 同源会话，以轻量 fetch + DOMParser 抓取列表、目录和详情页。
 */
object SiteFetcher {
    @Serializable
    data class FetchPayload(
        val raw: String,
        val url: String
    )

    data class Result(
        val raw: String,
        val finalUrl: String
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pending = ConcurrentHashMap<String, CompletableDeferred<String?>>()

    @Volatile
    private var anchorRef: WeakReference<WebView>? = null

    @Volatile
    private var anchorUrl: String? = null

    fun register(anchor: WebView, currentUrl: String?) {
        anchorRef = WeakReference(anchor)
        anchorUrl = currentUrl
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
}
