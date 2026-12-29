package io.github.tanzhenglian.getav.android

import android.app.Application
import android.webkit.WebView
import io.github.tanzhenglian.getav.android.data.ActorDirectoryCache
import io.github.tanzhenglian.getav.android.data.CoverCache
import io.github.tanzhenglian.getav.android.data.FilmLibrary
import io.github.tanzhenglian.getav.android.data.HomeSnapshot
import io.github.tanzhenglian.getav.android.data.Site
import io.github.tanzhenglian.getav.android.model.CatalogPage
import io.github.tanzhenglian.getav.android.web.CatalogSession
import io.github.tanzhenglian.getav.android.web.ScriptAssets

class GetAVApplication : Application() {
    lateinit var filmLibrary: FilmLibrary
        private set
    lateinit var homeCatalog: CatalogSession
        private set

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        Site.init(this)
        HomeSnapshot.init(this)
        ActorDirectoryCache.init(this)
        CoverCache.init(this)
        ScriptAssets.init(this)
        filmLibrary = FilmLibrary(this)
        homeCatalog = CatalogSession(
            context = this,
            url = Site.homeUrl,
            page = CatalogPage.HOME
        ).also { it.bootstrapHome() }
    }
}
