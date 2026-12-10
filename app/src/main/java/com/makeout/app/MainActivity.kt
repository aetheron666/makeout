package com.makeout.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.makeout.app.ads.AdConsentManager
import com.makeout.app.core.datastore.LocalPreferences
import com.makeout.app.core.datastore.PreferencesStore
import com.makeout.app.core.designsystem.AppThemeMode
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutTheme
import com.makeout.app.domain.repository.AuthRepository
import com.makeout.app.feature.notifications.PushRegistrar
import com.makeout.app.navigation.MakeOutApp
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var pushRegistrar: PushRegistrar

    @Inject
    lateinit var authRepository: AuthRepository

    @Inject
    lateinit var preferencesStore: PreferencesStore

    @Inject
    lateinit var adConsentManager: AdConsentManager

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            // The appearance preference is observed as Compose state, so a theme
            // switch repaints every visible surface immediately — no restart, no
            // navigation reset.
            val preferences by preferencesStore.preferences
                .collectAsStateWithLifecycle(initialValue = LocalPreferences())
            val darkTheme = when (preferences.themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }
            MakeOutTheme(darkTheme = darkTheme) {
                // Status/navigation bar icon contrast follows the app's theme,
                // not just the system default used at activity creation.
                val palette = LocalMakeOutPalette.current
                val view = LocalView.current
                SideEffect {
                    WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = !palette.dark
                        isAppearanceLightNavigationBars = !palette.dark
                    }
                }
                MakeOutApp()
            }
        }
        lifecycleScope.launch {
            if (authRepository.currentUserId() != null) {
                runCatching { pushRegistrar.sync() }
            }
        }
        // Consent is refreshed every launch. It never blocks the UI: the ad SDK
        // simply stays uninitialised until the flow permits ad requests.
        runCatching { adConsentManager.refresh(this@MainActivity) {} }
    }
}
