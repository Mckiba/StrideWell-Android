package com.stridewell.app.ui.main

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stridewell.app.model.DecisionRecord
import com.stridewell.app.model.Run
import com.stridewell.app.model.StormCondition
import com.stridewell.app.ui.background.heatmap.HeatmapViewModel
import com.stridewell.app.ui.background.weather.ResidueView
import com.stridewell.app.ui.background.weather.StormContents
import com.stridewell.app.ui.background.weather.WeatherViewModel
import com.stridewell.app.ui.main.activities.ActivitiesScreen
import com.stridewell.app.ui.main.activities.AllActivitiesScreen
import com.stridewell.app.ui.main.chat.ChatViewModel
import com.stridewell.app.ui.main.home.HomeScreen
import com.stridewell.app.ui.main.chat.ChatScreen
import com.stridewell.app.ui.main.plan.PlanScreen
import com.stridewell.app.ui.main.settings.SettingsScreen
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect

enum class MainTab(
    val label: String,
    val icon: ImageVector
) {
    Home("Home", Icons.Default.Home),
    Plan("Plan", Icons.Default.DateRange),
    Chat("Chat", Icons.Default.Edit),
    Activities("Activities", Icons.AutoMirrored.Filled.List),
    Settings("Settings", Icons.Default.Settings),
    // Rendered as the separate glass circle beside the tab pill, not inside it.
    Search("Search", Icons.Default.Search)
}

@Composable
fun MainContainerScreen(
    onOpenPlanChange: (DecisionRecord?) -> Unit,
    onNavigateToRunDetail: (String) -> Unit,
    onOpenGoalRecap: (String) -> Unit,
    onChooseNextGoal: (cycleId: String?) -> Unit,
    onOpenPastPlans: () -> Unit,
    onOpenFitnessProfile: () -> Unit,
    onOpenWeeklySummary: () -> Unit,
    notificationDeepLinkFlow: MutableStateFlow<String?>,
    chatEntryMessageFlow: MutableStateFlow<String?>,
    chatViewModel: ChatViewModel,
    modifier: Modifier = Modifier
) {
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.Home) }
    val context = LocalContext.current
    val heatmapViewModel: HeatmapViewModel = hiltViewModel()
    val weatherViewModel: WeatherViewModel = hiltViewModel()
    val hazeState = remember { HazeState() }

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val weatherState by weatherViewModel.uiState.collectAsStateWithLifecycle()
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasLocationPermission = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
    }

    LaunchedEffect(Unit) {
        notificationDeepLinkFlow.collect { deepLink ->
            when (deepLink) {
                "chat" -> {
                    selectedTab = MainTab.Chat
                    notificationDeepLinkFlow.value = null
                }
                "home" -> {
                    selectedTab = MainTab.Home
                    notificationDeepLinkFlow.value = null
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        chatEntryMessageFlow.collect { message ->
            if (message.isNullOrBlank()) return@collect
            chatViewModel.sendInitialMessage(message)
            selectedTab = MainTab.Chat
            chatEntryMessageFlow.value = null
        }
    }

    LaunchedEffect(Unit) {
        if (!hasLocationPermission) {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        } else {
            heatmapViewModel.setLocationPermissionGranted(true)
            weatherViewModel.fetchIfNeeded(true)
        }
    }

    LaunchedEffect(hasLocationPermission) {
        heatmapViewModel.setLocationPermissionGranted(hasLocationPermission)
        weatherViewModel.fetchIfNeeded(hasLocationPermission)
    }

    // hazeSource and hazeEffect must be SIBLINGS inside a Box — not parent/child.
    // hazeSource is on the content Box: it captures the full-screen render (heatmap,
    // cards, etc.) right up to the edges, including the area behind the nav bar.
    // GlassNavBar (hazeEffect) is a sibling overlaid on top — it reads those pixels
    // and blurs them through the frosted pill shape.
    Box(modifier = modifier.fillMaxSize()) {

        // ── Content (hazeSource) ──────────────────────────────────────────────────
        // Fills the full screen with no bottom padding — screens draw into the region
        // behind the nav bar so the glass has real pixels to blur.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
        ) {
            when (selectedTab) {
                MainTab.Home -> HomeScreen(
                    onOpenPlanChange = onOpenPlanChange,
                    onOpenChatWithMessage = { message ->
                        chatViewModel.sendInitialMessage(message)
                        selectedTab = MainTab.Chat
                    },
                    onNavigateToRunDetail = onNavigateToRunDetail,
                    onOpenGoalRecap = onOpenGoalRecap,
                    hasLocationPermission = hasLocationPermission,
                    heatmapViewModel = heatmapViewModel,
                    weatherViewModel = weatherViewModel,
                    modifier = Modifier
                )
                MainTab.Plan -> PlanScreen(
                    onOpenPlanChange = { onOpenPlanChange(null) },
                    onOpenWeeklySummary = onOpenWeeklySummary,
                    onNavigateToRunDetail = onNavigateToRunDetail,
                    onChooseNextGoal = onChooseNextGoal,
                    onOpenPastPlans = onOpenPastPlans,
                    hasLocationPermission = hasLocationPermission,
                    heatmapViewModel = heatmapViewModel,
                    modifier = Modifier
                )
                MainTab.Chat -> ChatScreen(
                    hasLocationPermission = hasLocationPermission,
                    heatmapViewModel = heatmapViewModel,
                    viewModel = chatViewModel,
                    modifier = Modifier
                )
                MainTab.Activities -> ActivitiesScreen(
                    onNavigateToDetail = onNavigateToRunDetail,
                    hasLocationPermission = hasLocationPermission,
                    heatmapViewModel = heatmapViewModel,
                    weatherViewModel = weatherViewModel,
                    modifier = Modifier
                )
                MainTab.Settings -> SettingsScreen(
                    onOpenFitnessProfile = onOpenFitnessProfile,
                    hasLocationPermission = hasLocationPermission,
                    heatmapViewModel = heatmapViewModel,
                    weatherViewModel = weatherViewModel,
                    modifier = Modifier
                )
                MainTab.Search -> AllActivitiesScreen(
                    onNavigateToDetail = onNavigateToRunDetail,
                    hasLocationPermission = hasLocationPermission,
                    heatmapViewModel = heatmapViewModel,
                    weatherViewModel = weatherViewModel,
                    modifier = Modifier
                )
            }
        }

        // ── Weather residue ───────────────────────────────────────────────────────
        if (weatherState.activeCondition != StormCondition.CLEAR) {
            val type = if (weatherState.activeCondition == StormCondition.RAIN) {
                StormContents.RAIN
            } else {
                StormContents.SNOW
            }
            val strength = if (type == StormContents.RAIN) 250f else 150f
            ResidueView(
                type = type,
                strength = strength,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(120.dp)
            )
        }

        // ── Glass nav bar (hazeEffect sibling) ───────────────────────────────────
        GlassNavBar(
            selectedTab = selectedTab,
            onTabSelected = { selectedTab = it },
            hazeState = hazeState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}
