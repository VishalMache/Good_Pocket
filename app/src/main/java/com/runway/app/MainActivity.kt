package com.runway.app

import android.content.Intent
import android.os.Bundle
import com.runway.app.ui.isDarkTheme
import com.runway.app.ui.Appearance
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.SideEffect
import androidx.compose.material3.MaterialTheme
import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.runway.app.ui.AppRoot
import com.runway.app.ui.RunwayTheme

class MainActivity : ComponentActivity() {
    /** A screen requested by a notification or the widget. */
    private var requestedRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Appearance.load(this)
        com.runway.app.online.Online.load(this)
        if (savedInstanceState == null) requestedRoute = intent.getStringExtra(EXTRA_ROUTE)
        setContent {
            RunwayTheme {
                // Status bar icons and the window behind follow the app's theme, not only the phone's.
                val dark = isDarkTheme()
                val background = MaterialTheme.colorScheme.background.toArgb()
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                    window.setBackgroundDrawable(ColorDrawable(background))
                }
                AppRoot(application as RunwayApp, requestedRoute) { requestedRoute = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requestedRoute = intent.getStringExtra(EXTRA_ROUTE)
    }

    companion object {
        const val EXTRA_ROUTE = "route"
    }
}
