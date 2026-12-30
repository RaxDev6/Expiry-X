package com.expiryx

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.expiryx.core.FirebaseAuthManager
import com.expiryx.core.RealtimeSyncClient
import com.expiryx.core.SessionManager
import com.expiryx.notifications.NotificationDeepLink
import com.expiryx.ui.navigation.ExpiryXAppRoot
import com.expiryx.ui.theme.ExpiryXTheme
import com.expiryx.ui.theme.ThemeMode
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var sessionManager: SessionManager

    @Inject
    lateinit var firebaseAuthManager: FirebaseAuthManager

    @Inject
    lateinit var realtimeSyncClient: RealtimeSyncClient

    private val pendingNotificationLink = MutableStateFlow<Pair<String?, String?>?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Permission result respected by ExpiryXFirebaseMessagingService & ExpirySyncWorker */ }

    private val lifecycleObserver = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_START -> realtimeSyncClient.onAppForeground()
            Lifecycle.Event.ON_STOP -> realtimeSyncClient.onAppBackground()
            else -> Unit
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(lifecycleObserver)
        requestNotificationPermissionIfNeeded()
        handleDeepLinkIntent(intent)
        enableEdgeToEdge()
        setContent {
            val themeMode by sessionManager.themeModeFlow.collectAsState(initial = ThemeMode.SYSTEM)
            val deepLink by pendingNotificationLink.collectAsState()
            ExpiryXTheme(themeMode = themeMode) {
                ExpiryXAppRoot(
                    sessionManager = sessionManager,
                    firebaseAuthManager = firebaseAuthManager,
                    pendingNotificationLink = deepLink,
                    onConsumeNotificationLink = { pendingNotificationLink.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        val refType = intent?.getStringExtra(NotificationDeepLink.EXTRA_REF_TYPE)
        val refId = intent?.getStringExtra(NotificationDeepLink.EXTRA_REF_ID)
        if (!refType.isNullOrBlank() || !refId.isNullOrBlank()) {
            pendingNotificationLink.value = refType to refId
            intent?.removeExtra(NotificationDeepLink.EXTRA_REF_TYPE)
            intent?.removeExtra(NotificationDeepLink.EXTRA_REF_ID)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onDestroy() {
        lifecycle.removeObserver(lifecycleObserver)
        super.onDestroy()
    }
}
