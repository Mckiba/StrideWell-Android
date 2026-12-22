package com.stridewell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stridewell.app.model.GoalCompletion
import com.stridewell.app.model.GoalSummary
import com.stridewell.app.model.RaceResult
import com.stridewell.app.model.formattedRaceDate
import com.stridewell.app.model.goalName
import com.stridewell.app.model.totalWeeks
import com.stridewell.app.model.weeksCompleted
import com.stridewell.app.ui.theme.CornerRadius
import com.stridewell.app.ui.theme.SofiaSansFamily
import com.stridewell.app.ui.theme.Spacing
import com.stridewell.app.ui.theme.StridewellTheme
import com.stridewell.app.util.FormatUtils
import com.stridewell.app.util.UnitSystem

/** Pill and trailing text on the card's date row. */
internal data class GoalCardStatus(
    val label: String,
    val detail: String? = null,
    val highlighted: Boolean = true
)

/** Null while the goal is active and outside its final week. */
internal fun GoalSummary.cardStatus(): GoalCardStatus? {
    completion?.let { return it.cardStatus() }
    if (is_final_week != true) return null

    val isRace = goal_type == "race"
    return GoalCardStatus(
        label = if (isRace) "Race week" else "Final week",
        detail = when (val days = days_until_end) {
            null -> null
            0 -> if (isRace) "Race day" else "Last day"
            1 -> "1 day"
            else -> "$days days"
        }
    )
}

private fun GoalCompletion.cardStatus(): GoalCardStatus = when (race_result) {
    RaceResult.detected, RaceResult.manual -> GoalCardStatus(
        label = "Complete",
        detail = "Finish Time: ${finish_time_s?.let(FormatUtils::formatRaceTime) ?: "--"}"
    )
    RaceResult.pending -> GoalCardStatus(
        label = "Result pending",
        detail = "Finish Time: --",
        highlighted = false
    )
    RaceResult.did_not_race, null -> GoalCardStatus(label = "Complete")
}

@Composable
fun GoalCard(
    summary: GoalSummary,
    unitSystem: UnitSystem,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val cardColor = MaterialTheme.colorScheme.surface
    val progressTrack = MaterialTheme.colorScheme.surfaceVariant
    val totalWeeks = maxOf(summary.totalWeeks(), 1)
    val weeksCompleted = summary.weeksCompleted()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 4.dp,
                shape = RoundedCornerShape(CornerRadius.input),
                ambientColor = Color.Black.copy(alpha = 0.18f),
                spotColor = Color.Black.copy(alpha = 0.24f)
            )
            .background(
                color = cardColor,
                shape = RoundedCornerShape(CornerRadius.input)
            )
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(CornerRadius.input))
                        .clickable(
                            onClickLabel = "open your goal recap",
                            role = Role.Button,
                            onClick = onClick
                        )
                } else {
                    Modifier
                }
            )
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Text(
            text = summary.goalName(),
            style = TextStyle(
                fontFamily = SofiaSansFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                lineHeight = 28.sp
            ),
            color = MaterialTheme.colorScheme.onSurface
        )

        GoalStatusRow(
            date = summary.formattedRaceDate(),
            status = summary.cardStatus()
        )

        Row(modifier = Modifier.fillMaxWidth()) {
            repeat(totalWeeks) { index ->
                Spacer(
                    modifier = Modifier
                        .weight(1f)
                        .height(8.dp)
                        .background(
                            color = if (index < weeksCompleted) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                progressTrack
                            },
                            shape = RoundedCornerShape(4.dp)
                        )
                )
                if (index != totalWeeks - 1) {
                    Spacer(modifier = Modifier.width(4.dp))
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                Text(
                    text = "Weeks Completed",
                    style = goalStatLabelStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "$weeksCompleted/$totalWeeks",
                    style = goalStatValueStyle(),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.width(Spacing.sm))

            Column(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                Text(
                    text = "Distance Completed",
                    style = goalStatLabelStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = FormatUtils.distance(summary.distance_completed_m, unitSystem),
                    style = goalStatValueStyle(),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

/** Date and pill on the left, detail on the right. The detail wraps below when it does not fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalStatusRow(date: String?, status: GoalCardStatus?) {
    if (date == null && status == null) return

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        Row(
            modifier = Modifier.align(Alignment.CenterVertically),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            date?.let {
                Text(
                    text = it,
                    modifier = Modifier.weight(1f, fill = false),
                    style = goalDateStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            status?.let { GoalStatusPill(it) }
        }

        status?.detail?.let {
            Text(
                text = it,
                modifier = Modifier.align(Alignment.CenterVertically),
                style = goalDateStyle(),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun GoalStatusPill(status: GoalCardStatus) {
    val accent = MaterialTheme.colorScheme.primary
    Text(
        text = status.label.uppercase(),
        modifier = Modifier
            .background(
                color = if (status.highlighted) {
                    accent.copy(alpha = 0.12f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                shape = RoundedCornerShape(50)
            )
            .padding(horizontal = Spacing.sm, vertical = 3.dp),
        style = TextStyle(
            fontFamily = SofiaSansFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            lineHeight = 12.sp
        ),
        color = if (status.highlighted) accent else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1
    )
}

private fun goalDateStyle() = TextStyle(
    fontFamily = SofiaSansFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 18.sp,
    lineHeight = 22.sp
)

private fun goalStatLabelStyle() = TextStyle(
    fontFamily = SofiaSansFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 12.sp,
    lineHeight = 16.sp
)

private fun goalStatValueStyle() = TextStyle(
    fontFamily = SofiaSansFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 20.sp,
    lineHeight = 24.sp
)

// MARK: - Previews

private val previewRace = GoalSummary(
    goal_type = "race",
    goal_race_date = "2026-03-07",
    goal_race_distance_m = 21097.5,
    goal_race_distance_label = "Half marathon",
    plan_start_date = "2025-12-28",
    horizon_days = 70,
    weeks_elapsed = 4,
    weeks_remaining = 6,
    runs_completed = 18,
    runs_planned_to_date = 21,
    distance_completed_m = 134_000.0,
    goal_label = "Lake Sammamish Half",
    goal_time_s = 6_000,
    end_date = "2026-03-07",
    days_until_end = 41,
    is_final_week = false
)

private val previewNonRace = GoalSummary(
    goal_type = "fitness",
    plan_start_date = "2026-01-05",
    horizon_days = 56,
    weeks_elapsed = 2,
    weeks_remaining = 6,
    runs_completed = 10,
    runs_planned_to_date = 12,
    distance_completed_m = 64_000.0,
    goal_label = "Base building",
    end_date = "2026-03-01",
    days_until_end = 40,
    is_final_week = false
)

private fun GoalSummary.previewFinalWeek(daysLeft: Int) = copy(
    weeks_elapsed = weeks_elapsed + weeks_remaining - 1,
    weeks_remaining = 1,
    distance_completed_m = 438_000.0,
    days_until_end = daysLeft,
    is_final_week = true
)

private fun GoalSummary.previewCompleted(raceResult: RaceResult?, finishTimeS: Int? = null) = copy(
    weeks_elapsed = weeks_elapsed + weeks_remaining,
    weeks_remaining = 0,
    distance_completed_m = 458_985.0,
    days_until_end = 0,
    completion = GoalCompletion(
        completed_at = "2026-03-07 18:00:00+00",
        race_result = raceResult,
        finish_time_s = finishTimeS
    )
)

@Composable
private fun GoalCardPreviewFrame(vararg summaries: GoalSummary, darkTheme: Boolean = false) {
    StridewellTheme(darkTheme = darkTheme) {
        Column(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            summaries.forEach { GoalCard(summary = it, unitSystem = UnitSystem.IMPERIAL) }
        }
    }
}

@Preview(name = "Active")
@Composable
private fun GoalCardActivePreview() {
    GoalCardPreviewFrame(previewRace, previewNonRace)
}

@Preview(name = "Race final week")
@Composable
private fun GoalCardRaceFinalWeekPreview() {
    GoalCardPreviewFrame(
        previewRace.previewFinalWeek(daysLeft = 6),
        previewRace.previewFinalWeek(daysLeft = 1),
        previewRace.previewFinalWeek(daysLeft = 0)
    )
}

@Preview(name = "Non-race final week")
@Composable
private fun GoalCardNonRaceFinalWeekPreview() {
    GoalCardPreviewFrame(
        previewNonRace.previewFinalWeek(daysLeft = 6),
        previewNonRace.previewFinalWeek(daysLeft = 0)
    )
}

@Preview(name = "Complete with finish time")
@Composable
private fun GoalCardCompletePreview() {
    GoalCardPreviewFrame(previewRace.previewCompleted(RaceResult.detected, finishTimeS = 5_772))
}

@Preview(name = "Result pending")
@Composable
private fun GoalCardResultPendingPreview() {
    GoalCardPreviewFrame(previewRace.previewCompleted(RaceResult.pending))
}

@Preview(name = "Non-race complete")
@Composable
private fun GoalCardNonRaceCompletePreview() {
    GoalCardPreviewFrame(previewNonRace.previewCompleted(raceResult = null))
}

@Preview(name = "Finished, narrow", widthDp = 320)
@Composable
private fun GoalCardNarrowPreview() {
    GoalCardPreviewFrame(
        previewRace.previewCompleted(RaceResult.detected, finishTimeS = 5_772),
        previewRace.previewCompleted(RaceResult.pending)
    )
}

@Preview(name = "Finished, dark")
@Composable
private fun GoalCardDarkPreview() {
    GoalCardPreviewFrame(
        previewRace.previewCompleted(RaceResult.detected, finishTimeS = 5_772),
        previewRace.previewCompleted(RaceResult.pending),
        darkTheme = true
    )
}
