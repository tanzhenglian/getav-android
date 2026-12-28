package io.github.tanzhenglian.getav.android

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.tanzhenglian.getav.android.ui.screens.GetAVAppRoot
import io.github.tanzhenglian.getav.android.ui.theme.GetAVTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        val app = application as GetAVApplication
        setContent {
            GetAVTheme {
                GetAVAppRoot(
                    homeCatalog = app.homeCatalog,
                    library = app.filmLibrary
                )
            }
        }
    }
}
