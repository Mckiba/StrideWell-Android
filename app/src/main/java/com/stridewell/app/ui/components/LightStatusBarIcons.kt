package com.stridewell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.staticCompositionLocalOf

/** How many screens on show asked for light status bar icons. Two overlap during a transition. */
val LocalLightStatusBarRequests = staticCompositionLocalOf { mutableIntStateOf(0) }

/** Keeps the status bar icons light while a screen that is dark in both themes is shown. */
@Composable
fun LightStatusBarIcons() {
    val requests = LocalLightStatusBarRequests.current
    DisposableEffect(requests) {
        requests.intValue++
        onDispose { requests.intValue-- }
    }
}
