package com.stridewell.app.ui.onboarding.guided

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stridewell.app.ui.components.LightStatusBarIcons
import com.stridewell.app.ui.theme.InterFamily
import com.stridewell.app.ui.theme.Spacing

/**
 * Shared layout for the guided intake screens: full-bleed photo, a title pinned to the top,
 * and an [ExpandableSheetScaffold] holding the screen's structured controls above the chat.
 *
 * @param autoExpand expands the sheet while the coach is thinking (phase == Waiting).
 * @param chat receives an `onInteract` callback fired on input focus to expand the sheet.
 */
@Composable
fun GuidedScreenScaffold(
    title: String,
    @DrawableRes imageRes: Int,
    autoExpand: Boolean,
    structuredInputs: @Composable ColumnScope.() -> Unit,
    chat: @Composable ColumnScope.(onInteract: () -> Unit) -> Unit
) {
    ExpandableSheetScaffold(
        autoExpand = autoExpand,
        background = { GuidedBackdrop(title = title, imageRes = imageRes) },
        sheetContent = { onInteract ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.md, vertical = Spacing.sm)
            ) {
                structuredInputs()
            }
            chat(onInteract)
        }
    )
}

/**
 * Full-bleed photo with [title] pinned to the top over a dark fade. Shared with the next-race form,
 * which passes [titleTopInset] to keep the title clear of its back button.
 */
@Composable
internal fun BoxScope.GuidedBackdrop(title: String, @DrawableRes imageRes: Int, titleTopInset: Dp = 0.dp) {
    LightStatusBarIcons()
    Image(
        painter = painterResource(imageRes),
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop
    )
    Text(
        text = title,
        color = Color.White,
        fontFamily = InterFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 50.sp,
        lineHeight = 54.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .titleFade()
            .statusBarsPadding()
            .padding(top = titleTopInset)
            .padding(horizontal = Spacing.sm)
            .padding(top = Spacing.lg)
    )
}

/** How far the fade reaches below the title. */
private val TITLE_FADE_HEIGHT = 150.dp

/** Darkens the photo behind the title so white text stays readable, then fades out below it. */
private fun Modifier.titleFade() = drawBehind {
    val fade = TITLE_FADE_HEIGHT.toPx()
    drawRect(
        brush = Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.5f),
            0.25f to Color.Black.copy(alpha = 0.42f),
            0.5f to Color.Black.copy(alpha = 0.25f),
            0.75f to Color.Black.copy(alpha = 0.08f),
            1f to Color.Transparent,
            startY = size.height,
            endY = size.height + fade
        ),
        size = Size(size.width, size.height + fade)
    )
}
