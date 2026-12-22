package com.stridewell.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stridewell.app.data.ActivityRepository
import com.stridewell.app.data.PlanRepository
import com.stridewell.app.data.SessionTeardown
import com.stridewell.app.data.SettingsRepository
import com.stridewell.app.navigation.StridewellNavHost
import com.stridewell.app.notifications.NEXT_PLAN_DEEP_LINK
import com.stridewell.app.notifications.RECAP_DEEP_LINK
import com.stridewell.app.ui.auth.LaunchViewModel
import com.stridewell.app.ui.components.LocalLightStatusBarRequests
import com.stridewell.app.ui.theme.StridewellTheme
import com.stridewell.app.util.AppTheme
import com.stridewell.app.util.UnitPreference
import com.stridewell.app.util.isDark
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

// Behind the three navigation buttons, as enableEdgeToEdge() draws it by default.
private val NAV_SCRIM_LIGHT = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val NAV_SCRIM_DARK = Color.argb(0x80, 0x1b, 0x1b, 0x1b)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var unauthorizedFlow: MutableSharedFlow<Unit>

    /** Receives the Strava OAuth code from the deep link redirect. */
    @Inject
    @Named("oauthCode")
    lateinit var oauthCodeFlow: MutableStateFlow<String?>

    /** Receives the Apple id_token from the deep link redirect. */
    @Inject
    @Named("appleOAuthToken")
    lateinit var appleOAuthTokenFlow: MutableStateFlow<String?>

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var activityRepository: ActivityRepository

    @Inject
    lateinit var planRepository: PlanRepository

    @Inject
    lateinit var sessionTeardown: SessionTeardown

    /** Receives the deep_link extra from a notification tap. */
    @Inject
    @Named("notificationDeepLink")
    lateinit var notificationDeepLinkFlow: MutableStateFlow<String?>

    /** Receives the cycle id from a "goal recap ready" notification tap. */
    @Inject
    @Named("recapCycleId")
    lateinit var recapCycleIdFlow: MutableStateFlow<String?>

    /** Receives the request id from a "next plan ready" notification tap. */
    @Inject
    @Named("nextPlanRequestId")
    lateinit var nextPlanRequestIdFlow: MutableStateFlow<String?>

    /** Shared event for opening chat with an auto-sent message. */
    @Inject
    @Named("chatEntryMessage")
    lateinit var chatEntryMessageFlow: MutableStateFlow<String?>

    private val launchViewModel: LaunchViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)

        // Hold splash until the launch auth check resolves
        splashScreen.setKeepOnScreenCondition {
            launchViewModel.state.value == LaunchViewModel.LaunchState.Loading
        }

        // A 401 that survived refresh ends the session. StridewellNavHost handles
        // the navigation; the caches have to be cleared here too, or the next
        // account on this device inherits the previous user's data.
        lifecycleScope.launch {
            unauthorizedFlow.collect { sessionTeardown.clear() }
        }

        // Handle deep link if app was cold-started via the OAuth callback or notification tap
        handleOAuthIntent(intent)
        handleNotificationIntent(intent)

        enableEdgeToEdge()

        setContent {
            val appTheme by settingsRepository.appTheme
                .collectAsStateWithLifecycle(initialValue = AppTheme.DEVICE)
            val systemIsDark = isSystemInDarkTheme()

            // Keep the synchronous unit snapshot (read by OnboardingUnits) in sync with the
            // stored preference across the whole app lifetime.
            LaunchedEffect(Unit) {
                settingsRepository.unitSystem.collect { UnitPreference.current = it }
            }

            // The system bar icons follow the app's theme, which can differ from the phone's.
            val darkTheme = appTheme.isDark(systemIsDark)
            val lightStatusBarRequests = remember { mutableIntStateOf(0) }
            val lightStatusBarIcons = darkTheme || lightStatusBarRequests.intValue > 0
            LaunchedEffect(darkTheme, lightStatusBarIcons) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { lightStatusBarIcons },
                    navigationBarStyle = SystemBarStyle.auto(NAV_SCRIM_LIGHT, NAV_SCRIM_DARK) { darkTheme }
                )
            }

            StridewellTheme(darkTheme = darkTheme) {
                val launchState by launchViewModel.state.collectAsStateWithLifecycle()

                CompositionLocalProvider(LocalLightStatusBarRequests provides lightStatusBarRequests) {
                    StridewellNavHost(
                        launchState               = launchState,
                        unauthorizedFlow          = unauthorizedFlow,
                        notificationDeepLinkFlow  = notificationDeepLinkFlow,
                        chatEntryMessageFlow      = chatEntryMessageFlow,
                        recapCycleIdFlow          = recapCycleIdFlow,
                        nextPlanRequestIdFlow     = nextPlanRequestIdFlow,
                    )
                }
            }
        }
    }

    /**
     * Called when the app is already running and the Strava OAuth redirect
     * brings the user back. The deep link intent arrives here as a new intent.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleOAuthIntent(intent)
        handleNotificationIntent(intent)
    }

    // ── Deep link handling ────────────────────────────────────────────────────

    private fun handleNotificationIntent(intent: Intent?) {
        if (intent == null) return

        val deepLink = intent.extras?.getString("deep_link")
        val runId = intent.extras?.getString("run_id")
        val planVersionId = intent.extras?.getString("plan_version_id")
        val summary = intent.extras?.getString("body")
            ?: intent.extras?.getString("gcm.notification.body")
            ?: ""

        if (!runId.isNullOrBlank()) {
            lifecycleScope.launch {
                activityRepository.setLastSyncedRun(runId, summary)
            }
        }
        if (!planVersionId.isNullOrBlank()) {
            planRepository.setCurrentPlanVersionId(planVersionId)
        }
        val cycleId = intent.extras?.getString("cycle_id")
        when {
            deepLink == RECAP_DEEP_LINK && !cycleId.isNullOrBlank() -> recapCycleIdFlow.value = cycleId
            // A recap link without its cycle id has nowhere to go but Home.
            deepLink == RECAP_DEEP_LINK -> notificationDeepLinkFlow.value = "home"
            deepLink == NEXT_PLAN_DEEP_LINK ->
                nextPlanRequestIdFlow.value = intent.extras?.getString("request_id").orEmpty()
            !deepLink.isNullOrBlank() -> notificationDeepLinkFlow.value = deepLink
        }
    }

    private fun handleOAuthIntent(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != "stridewell") return

        when (uri.host) {
            // Strava: stridewell://localhost?code=...
            "localhost" -> {
                val code = uri.getQueryParameter("code") ?: return
                oauthCodeFlow.value = code
            }
            // Apple: stridewell://oauth/apple/callback?id_token=...
            "oauth" -> {
                val path = uri.path ?: return
                if (!path.startsWith("/apple/callback")) return
                val token = uri.getQueryParameter("id_token")
                    ?: uri.fragment
                        ?.split("&")
                        ?.firstOrNull { it.startsWith("id_token=") }
                        ?.removePrefix("id_token=")
                    ?: return
                appleOAuthTokenFlow.value = token
            }
        }
    }
}
