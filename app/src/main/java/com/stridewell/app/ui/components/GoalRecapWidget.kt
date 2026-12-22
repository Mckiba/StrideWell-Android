package com.stridewell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stridewell.app.model.GoalCompletion
import com.stridewell.app.model.RaceResult
import com.stridewell.app.model.RecapStatus
import com.stridewell.app.ui.main.recap.widgetContent
import com.stridewell.app.ui.theme.CornerRadius
import com.stridewell.app.ui.theme.SofiaSansFamily
import com.stridewell.app.ui.theme.Spacing
import com.stridewell.app.ui.theme.StridewellTheme

/**
 * Home card shown after a goal's training cycle completes: "View goal recap", or
 * "Add race result" while the race result is pending. The close control hides it.
 */
@Composable
fun GoalRecapWidget(
    completion: GoalCompletion,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val content = completion.widgetContent()
    val shape = RoundedCornerShape(CornerRadius.md)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 8.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.08f),
                spotColor = Color.Black.copy(alpha = 0.12f)
            )
            .background(MaterialTheme.colorScheme.surface, shape)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            Text(
                text = content.label,
                modifier = Modifier.padding(end = Spacing.lg),
                style = widgetStyle(FontWeight.Bold, 12.sp, 16.sp),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = content.headline,
                style = widgetStyle(FontWeight.Bold, 24.sp, 28.sp),
                color = MaterialTheme.colorScheme.onSurface
            )
            content.message?.let {
                Text(
                    text = it,
                    style = widgetStyle(FontWeight.Normal, 14.sp, 18.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.height(Spacing.sm))
            Button(
                onClick = onOpen,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp),
                shape = RoundedCornerShape(CornerRadius.sm),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.sm)
            ) {
                Text(
                    text = content.actionLabel,
                    style = widgetStyle(FontWeight.SemiBold, 15.sp, 20.sp)
                )
            }
        }

        IconButton(
            onClick = onDismiss,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = Spacing.xs, y = -Spacing.xs)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Dismiss",
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
        }
    }
}

private fun widgetStyle(weight: FontWeight, size: TextUnit, lineHeight: TextUnit) =
    TextStyle(
        fontFamily = SofiaSansFamily,
        fontWeight = weight,
        fontSize = size,
        lineHeight = lineHeight
    )

// MARK: - Previews

private val previewCompleted = GoalCompletion(
    cycle_id = "cyc_preview",
    completed_at = "2026-03-07 18:00:00+00",
    recap_status = RecapStatus.ready,
    race_result = RaceResult.detected,
    finish_time_s = 5_772,
    goal_met = true,
    headline = "You crushed it.",
    message = "You finished in 1:36:12, 3:48 under your goal.",
    distance_m = 458_985.0,
    dismissed = false
)

private val previewPending = previewCompleted.copy(
    recap_status = RecapStatus.pending,
    race_result = RaceResult.pending,
    finish_time_s = null,
    goal_met = null,
    headline = "How did race day go?",
    message = "Add your result to finish your recap."
)

private val previewPostponed = previewCompleted.copy(
    race_result = RaceResult.did_not_race,
    finish_time_s = null,
    goal_met = null,
    headline = "Race postponed.",
    message = "Your training block is done. Pick a new race date when you are ready."
)

@Composable
private fun GoalRecapWidgetPreviewFrame(vararg completions: GoalCompletion, darkTheme: Boolean = false) {
    StridewellTheme(darkTheme = darkTheme) {
        Column(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            completions.forEach { GoalRecapWidget(completion = it, onOpen = {}, onDismiss = {}) }
        }
    }
}

@Preview(name = "Completed")
@Composable
private fun GoalRecapWidgetCompletedPreview() {
    GoalRecapWidgetPreviewFrame(previewCompleted)
}

@Preview(name = "Result pending")
@Composable
private fun GoalRecapWidgetPendingPreview() {
    GoalRecapWidgetPreviewFrame(previewPending)
}

@Preview(name = "Did not race, non-race block")
@Composable
private fun GoalRecapWidgetOtherPreview() {
    GoalRecapWidgetPreviewFrame(
        previewPostponed,
        previewCompleted.copy(
            race_result = null,
            finish_time_s = null,
            headline = "Block complete.",
            message = "8 weeks of training in the books."
        )
    )
}

@Preview(name = "Dark, narrow", widthDp = 320)
@Composable
private fun GoalRecapWidgetDarkPreview() {
    GoalRecapWidgetPreviewFrame(previewCompleted, previewPending, darkTheme = true)
}
