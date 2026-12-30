package com.expiryx

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.expiryx.core.FirebaseAuthManager
import com.expiryx.core.SessionManager
import com.expiryx.ui.navigation.ExpiryXAppRoot
import com.expiryx.ui.theme.ExpiryXTheme
import com.expiryx.ui.theme.ThemeMode
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var sessionManager: SessionManager

    @Inject
    lateinit var firebaseAuthManager: FirebaseAuthManager

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by sessionManager.themeModeFlow.collectAsState(initial = ThemeMode.SYSTEM)
            ExpiryXTheme(themeMode = themeMode) {
                ExpiryXAppRoot(
                    sessionManager = sessionManager,
                    firebaseAuthManager = firebaseAuthManager
                )
            }
        }
    }
}
