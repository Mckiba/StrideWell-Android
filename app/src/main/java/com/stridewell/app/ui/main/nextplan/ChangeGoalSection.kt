package com.stridewell.app.ui.main.nextplan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stridewell.app.model.CycleGoalType
import com.stridewell.app.model.CycleKind
import com.stridewell.app.model.CycleStatus
import com.stridewell.app.model.GoalSummary
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.model.goalName
import com.stridewell.app.ui.components.PrimaryButton
import com.stridewell.app.ui.main.recap.RecapBodyText
import com.stridewell.app.ui.main.recap.RecapCard
import com.stridewell.app.ui.main.recap.RecapSectionLabel
import com.stridewell.app.ui.main.recap.RecapSectionTitle
import com.stridewell.app.ui.main.recap.RecapStatTile
import com.stridewell.app.ui.theme.SofiaSansFamily
import com.stridewell.app.ui.theme.Spacing
import com.stridewell.app.ui.theme.StridewellTheme
import com.stridewell.app.util.FormatUtils
import com.stridewell.app.util.UnitSystem

/** "Your goal": where the athlete is, the ways to change it, and ending it. */
@Composable
fun ChangeGoalSection(
    state: ChangeGoalState,
    unitSystem: UnitSystem,
    onSelect: (GoalChange) -> Unit,
    onContinue: () -> Unit,
    onRetryFailed: () -> Unit,
    onEndGoal: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        GoalHeader(state.goal)
        GoalStats(state.goal, unitSystem)
        if (state.buildFailed) {
            BuildFailedCard(onRetry = onRetryFailed.takeIf { state.failedRequest != null })
        }

        Column(
            modifier = Modifier.padding(top = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            RecapSectionTitle("What would you like to change?")
            RecapBodyText("You keep your current plan until you confirm a new one.")
        }

        Column(
            modifier = Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm + Spacing.xs)
        ) {
            state.options.forEach { option ->
                NextOptionCard(
                    title = option.title,
                    subtitle = option.subtitle,
                    selected = state.selection == option.change,
                    enabled = !state.ending,
                    onClick = { onSelect(option.change) }
                )
            }
        }

        state.error?.let {
            Text(
                text = it,
                style = goalStyle(FontWeight.Normal, 14.sp, 18.sp),
                color = MaterialTheme.colorScheme.error
            )
        }

        PrimaryButton(text = "Continue", onClick = onContinue, enabled = !state.ending)
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TextButton(
                onClick = onEndGoal,
                enabled = !state.ending,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Text("End this goal", style = goalStyle(FontWeight.SemiBold, 17.sp, 22.sp))
            }
        }
    }
}

@Composable
private fun GoalHeader(goal: GoalSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        RecapSectionLabel("Your goal")
        Text(
            text = goal.goalName(),
            style = goalStyle(FontWeight.Bold, 32.sp, 38.sp),
            color = MaterialTheme.colorScheme.onSurface
        )
        goalHeaderLine(goal)?.let {
            Text(
                text = it,
                style = goalStyle(FontWeight.Normal, 17.sp, 22.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun GoalStats(goal: GoalSummary, unitSystem: UnitSystem) {
    RecapCard {
        Row(modifier = Modifier.fillMaxWidth()) {
            RecapStatTile(goalWeekValue(goal), "Week", Modifier.weight(1f))
            RecapStatTile(FormatUtils.roundedDistance(goal.distance_completed_m, unitSystem), "So far", Modifier.weight(1f))
            RecapStatTile("${goal.runs_completed}", "Runs", Modifier.weight(1f))
        }
    }
}

/** The last requested change was not built. [onRetry] sends the same request again. */
@Composable
private fun BuildFailedCard(onRetry: (() -> Unit)?) {
    RecapCard {
        Text(
            text = buildFailedTitle(BuildKind.ReplacesGoal),
            style = goalStyle(FontWeight.SemiBold, 17.sp, 22.sp),
            color = MaterialTheme.colorScheme.onSurface
        )
        RecapBodyText(CURRENT_PLAN_UNCHANGED)
        if (onRetry != null) {
            // No side padding, so the label lines up with the text above.
            TextButton(onClick = onRetry, contentPadding = PaddingValues(0.dp)) { Text("Try again") }
        }
    }
}

/** Confirms ending the goal. Stays open while the goal is being ended. */
@Composable
fun EndGoalDialog(state: ChangeGoalState, unitSystem: UnitSystem, onKeepTraining: () -> Unit, onEndGoal: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeepTraining,
        title = { Text("End this goal?") },
        text = { Text(endGoalMessage(state.goal, unitSystem)) },
        confirmButton = {
            TextButton(onClick = onEndGoal, enabled = !state.ending) {
                if (state.ending) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text("End goal", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onKeepTraining, enabled = !state.ending) { Text("Keep training") }
        }
    )
}

/** The end of the reveal during a goal: what switching does, then the confirm action. */
@Composable
fun SwitchPlanCard(
    sentence: String,
    confirming: Boolean,
    error: String?,
    onConfirm: () -> Unit,
    onChooseAgain: () -> Unit,
    modifier: Modifier = Modifier
) {
    RecapCard(modifier = modifier) {
        RecapSectionTitle("Ready to switch?")
        RecapBodyText(sentence)
        error?.let {
            Text(
                text = it,
                style = goalStyle(FontWeight.Normal, 14.sp, 18.sp),
                color = MaterialTheme.colorScheme.error
            )
        }
        PrimaryButton(
            text = "Use this plan",
            onClick = onConfirm,
            modifier = Modifier.padding(top = Spacing.sm),
            isLoading = confirming
        )
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TextButton(onClick = onChooseAgain, enabled = !confirming) { Text("Choose something else") }
        }
    }
}

private fun goalStyle(weight: FontWeight, size: TextUnit, lineHeight: TextUnit) = TextStyle(
    fontFamily = SofiaSansFamily,
    fontWeight = weight,
    fontSize = size,
    lineHeight = lineHeight
)

// MARK: - Previews

internal val previewRaceGoal = GoalSummary(
    goal_type = "race",
    goal_race_date = "2027-05-02",
    goal_race_distance_m = 42_195.0,
    goal_race_distance_label = "Marathon",
    plan_start_date = "2027-02-08",
    horizon_days = 84,
    weeks_elapsed = 5,
    weeks_remaining = 7,
    runs_completed = 22,
    runs_planned_to_date = 24,
    distance_completed_m = 238_183.0,
    cycle_id = "cyc_1",
    cycle_kind = CycleKind.goal,
    cycle_status = CycleStatus.active,
    cycle_goal_type = CycleGoalType.race,
    goal_label = "Vancouver Marathon",
    goal_time_s = 13_500,
    end_date = "2027-05-02",
    days_until_end = 48,
    is_final_week = false
)

internal val previewFitnessGoal = previewRaceGoal.copy(
    goal_type = "fitness",
    goal_race_date = null,
    goal_race_distance_m = null,
    goal_race_distance_label = null,
    horizon_days = 56,
    weeks_elapsed = 1,
    runs_completed = 5,
    distance_completed_m = 28_160.0,
    cycle_goal_type = CycleGoalType.fitness,
    goal_label = "Fitness",
    goal_time_s = null
)

@Composable
private fun ChangeGoalPreviewFrame(
    state: ChangeGoalState,
    unitSystem: UnitSystem = UnitSystem.IMPERIAL,
    darkTheme: Boolean = false
) {
    StridewellTheme(darkTheme = darkTheme) {
        Box(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(Spacing.md + Spacing.xs)
        ) {
            ChangeGoalSection(state, unitSystem, onSelect = {}, onContinue = {}, onRetryFailed = {}, onEndGoal = {})
            if (state.confirmingEnd) EndGoalDialog(state, unitSystem, onKeepTraining = {}, onEndGoal = {})
        }
    }
}

@Preview(name = "Race goal", heightDp = 900)
@Composable
private fun ChangeGoalRacePreview() = ChangeGoalPreviewFrame(ChangeGoalState(previewRaceGoal))

@Preview(name = "Race goal, dark", heightDp = 900)
@Composable
private fun ChangeGoalDarkPreview() =
    ChangeGoalPreviewFrame(ChangeGoalState(previewRaceGoal, selected = GoalChange.Fitness), darkTheme = true)

@Preview(name = "Race goal, large font", heightDp = 1500, fontScale = 1.6f)
@Composable
private fun ChangeGoalLargeFontPreview() = ChangeGoalPreviewFrame(ChangeGoalState(previewRaceGoal))

@Preview(name = "Fitness block, metric", heightDp = 800)
@Composable
private fun ChangeGoalFitnessPreview() =
    ChangeGoalPreviewFrame(ChangeGoalState(previewFitnessGoal), unitSystem = UnitSystem.METRIC)

@Preview(name = "Last change not built", heightDp = 1100)
@Composable
private fun ChangeGoalBuildFailedPreview() = ChangeGoalPreviewFrame(
    ChangeGoalState(
        previewRaceGoal,
        buildFailed = true,
        failedRequest = NextPlanRequest.sameRace("2027-05-16", 42_195.0, 13_500)
    )
)

@Preview(name = "Server error", heightDp = 950)
@Composable
private fun ChangeGoalErrorPreview() =
    ChangeGoalPreviewFrame(ChangeGoalState(previewRaceGoal, error = "This goal is not active"))

@Preview(name = "End this goal", heightDp = 900)
@Composable
private fun EndGoalPreview() = ChangeGoalPreviewFrame(ChangeGoalState(previewRaceGoal, confirmingEnd = true))

@Preview(name = "Ending the goal", heightDp = 900)
@Composable
private fun EndingGoalPreview() =
    ChangeGoalPreviewFrame(ChangeGoalState(previewRaceGoal, confirmingEnd = true, ending = true))

@Composable
private fun SwitchPreviewFrame(sentence: String, error: String? = null, confirming: Boolean = false, darkTheme: Boolean = false) {
    StridewellTheme(darkTheme = darkTheme) {
        Box(modifier = Modifier.background(MaterialTheme.colorScheme.background).padding(Spacing.md)) {
            SwitchPlanCard(sentence, confirming, error, onConfirm = {}, onChooseAgain = {})
        }
    }
}

@Preview(name = "Switch, same race")
@Composable
private fun SwitchSameRacePreview() =
    SwitchPreviewFrame("Your race moves to May 16. The 5 weeks you have trained still count.")

@Preview(name = "Switch, new goal, dark")
@Composable
private fun SwitchNewGoalPreview() =
    SwitchPreviewFrame("Vancouver Marathon ends here and moves to past plans.", darkTheme = true)

@Preview(name = "Switch, error")
@Composable
private fun SwitchErrorPreview() =
    SwitchPreviewFrame("Your goal time is now 3:45:00. The 5 weeks you have trained still count.", error = GENERIC_ERROR)

@Preview(name = "Switch, confirming")
@Composable
private fun SwitchConfirmingPreview() =
    SwitchPreviewFrame("Your plan no longer has a goal time. The 5 weeks you have trained still count.", confirming = true)
