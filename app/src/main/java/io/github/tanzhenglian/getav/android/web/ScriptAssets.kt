package io.github.tanzhenglian.getav.android.web

import android.content.Context

object ScriptAssets {
    lateinit var catalogJs: String
        private set
    lateinit var filmMediaJs: String
        private set
    lateinit var playlistObserverJs: String
        private set

    fun init(context: Context) {
        if (::catalogJs.isInitialized) return
        val assets = context.applicationContext.assets
        catalogJs = assets.open("Catalog.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
        filmMediaJs = assets.open("FilmMedia.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
        playlistObserverJs = assets.open("PlaylistObserver.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    /**
     * 桥接 iOS WKWebView 的 window.webkit.messageHandlers 到 Android JavascriptInterface，
     * 保证复用的 Catalog.js / FilmMedia.js / PlaylistObserver.js 零改动运行。
     */
    val bridgeShimJs: String = """
        (function() {
          if (typeof Element !== "undefined" && !Element.prototype.checkVisibility) {
            Element.prototype.checkVisibility = function(options) {
              if (!this.isConnected) return false;
              var checkOpacity = !!(options && (options.opacityProperty || options.checkOpacity));
              var checkVis = !!(options && (options.visibilityProperty || options.checkVisibilityCSS));
              if (!this.offsetWidth && !this.offsetHeight && this.getClientRects().length === 0) return false;
              for (var el = this; el && el.nodeType === 1; el = el.parentElement) {
                var st = getComputedStyle(el);
                if (st.display === "none") return false;
                if (checkVis && (st.visibility === "hidden" || st.visibility === "collapse")) return false;
                if (checkOpacity && parseFloat(st.opacity) === 0) return false;
              }
              return true;
            };
          }
          if (window.__missavAndroidShim) return;
          window.__missavAndroidShim = true;
          window.webkit = window.webkit || {};
          window.webkit.messageHandlers = window.webkit.messageHandlers || {};
          window.webkit.messageHandlers.pageReady = {
            postMessage: function(val) {
              try { window.__missavBridge && window.__missavBridge.onPageReady(String(val || "")); } catch (e) {}
            }
          };
          window.webkit.messageHandlers.filmRecommendations = {
            postMessage: function(val) {
              try { window.__missavBridge && window.__missavBridge.onFilmRecommendations(String(val || "")); } catch (e) {}
            }
          };
          window.webkit.messageHandlers.filmFrame = {
            postMessage: function(val) {
              try { window.__missavBridge && window.__missavBridge.onFilmFrame(String(val || "")); } catch (e) {}
            }
          };
          document.addEventListener("DOMContentLoaded", function() {
            try { window.webkit.messageHandlers.pageReady.postMessage(location.href); } catch (e) {}
          });
        })();
    """.trimIndent()
}
