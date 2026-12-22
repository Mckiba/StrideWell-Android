package com.stridewell.app.ui.main.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stridewell.app.model.NextPlanStatus
import com.stridewell.app.model.NextPlanStatusResponse
import com.stridewell.app.ui.main.nextplan.GoalRow
import com.stridewell.app.ui.main.nextplan.goalRow
import com.stridewell.app.ui.main.nextplan.previewFitnessGoal
import com.stridewell.app.ui.main.nextplan.previewRaceGoal
import com.stridewell.app.ui.theme.CornerRadius
import com.stridewell.app.ui.theme.SofiaSansFamily
import com.stridewell.app.ui.theme.Spacing
import com.stridewell.app.ui.theme.StridewellTheme

/** Ways into the current goal, left out when there is none, and into past plans. */
@Composable
fun PlanGoalCard(
    goal: GoalRow?,
    onOpenGoal: () -> Unit,
    onOpenPastPlans: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(CornerRadius.md),
        tonalElevation = 2.dp,
        shadowElevation = 2.dp
    ) {
        Column {
            if (goal != null) {
                CardRow(
                    kicker = "Your goal",
                    title = goal.title,
                    subtitle = goal.subtitle,
                    action = goal.action,
                    onClick = onOpenGoal
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Spacing.md),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )
            }
            CardRow(
                title = "Past plans",
                subtitle = "Your finished goals and their recaps",
                onClick = onOpenPastPlans
            )
        }
    }
}

/** Ends with [action], or with a chevron without one. */
@Composable
private fun CardRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    kicker: String? = null,
    action: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm + Spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            kicker?.let {
                Text(
                    text = it.uppercase(),
                    style = cardStyle(FontWeight.SemiBold, 12.sp, 16.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = title,
                style = cardStyle(FontWeight.Bold, 16.sp, 20.sp),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = cardStyle(FontWeight.Normal, 14.sp, 18.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (action != null) {
            Text(
                text = action,
                style = cardStyle(FontWeight.Medium, 16.sp, 20.sp),
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun cardStyle(weight: FontWeight, size: TextUnit, lineHeight: TextUnit) = TextStyle(
    fontFamily = SofiaSansFamily,
    fontWeight = weight,
    fontSize = size,
    lineHeight = lineHeight
)

// MARK: - Previews

@Composable
private fun CardPreviewFrame(goal: GoalRow?, darkTheme: Boolean = false) {
    StridewellTheme(darkTheme = darkTheme) {
        Box(modifier = Modifier.background(MaterialTheme.colorScheme.background).padding(Spacing.md)) {
            PlanGoalCard(goal = goal, onOpenGoal = {}, onOpenPastPlans = {})
        }
    }
}

private fun previewStatus(status: NextPlanStatus, sameRace: Boolean) =
    NextPlanStatusResponse(status = status, plan_version_id = "pv_1", same_race = sameRace)

@Preview(name = "Race goal")
@Composable
private fun PlanGoalCardPreview() = CardPreviewFrame(goalRow(previewRaceGoal, null))

@Preview(name = "Race goal, dark")
@Composable
private fun PlanGoalCardDarkPreview() = CardPreviewFrame(goalRow(previewRaceGoal, null), darkTheme = true)

@Preview(name = "Fitness block, large font", fontScale = 1.6f)
@Composable
private fun PlanGoalCardFitnessPreview() = CardPreviewFrame(goalRow(previewFitnessGoal, null))

@Preview(name = "Updated plan building")
@Composable
private fun PlanGoalCardBuildingPreview() =
    CardPreviewFrame(goalRow(previewRaceGoal, previewStatus(NextPlanStatus.building, sameRace = true)))

@Preview(name = "Next plan ready")
@Composable
private fun PlanGoalCardReadyPreview() =
    CardPreviewFrame(goalRow(previewRaceGoal, previewStatus(NextPlanStatus.ready, sameRace = false)))

@Preview(name = "No active goal")
@Composable
private fun PlanGoalCardNoGoalPreview() = CardPreviewFrame(goal = null)
