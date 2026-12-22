package com.stridewell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity

private const val LARGE_TEXT_MIN_FONT_SCALE = 1.15f

/** True when the phone's font size calls for the roomier layout. */
@Composable
fun isLargeText(): Boolean = LocalDensity.current.fontScale > LARGE_TEXT_MIN_FONT_SCALE
