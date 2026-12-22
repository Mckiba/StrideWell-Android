package com.stridewell.app.model

import com.stridewell.app.util.DateUtils
import java.util.Calendar
import kotlinx.serialization.Serializable
import kotlin.math.ceil

@Serializable
enum class CycleKind { goal, recovery }

@Serializable
enum class CycleStatus { active, completed, ended_early }

@Serializable
enum class CycleGoalType { race, fitness, base_building, return_to_running }

@Serializable
enum class RaceResult { detected, manual, pending, did_not_race }

/** Present once the goal's training cycle has finished. */
@Serializable
data class GoalCompletion(
    val cycle_id: String? = null,
    val completed_at: String? = null,            // Postgres timestamp, e.g. "2026-02-15 18:00:00+00"
    val recap_status: RecapStatus? = null,       // null when the cycle has no recap
    val race_result: RaceResult? = null,         // null for non-race goals
    val finish_time_s: Int? = null,
    val goal_met: Boolean? = null,
    val headline: String? = null,
    val message: String? = null,
    val distance_m: Double? = null,
    val dismissed: Boolean? = null               // true once the widget is closed, or 14 days after completion
)

/** The completion to show in the home goal widget, or null when there is none to show. */
fun GoalSummary.visibleCompletion(): GoalCompletion? =
    completion?.takeIf { it.dismissed != true && !it.cycle_id.isNullOrBlank() }

/**
 * The completion whose recap the goal card opens, or null when the card should not open one.
 * Ignores `dismissed`: once the widget is closed, the card is the way back to the recap.
 */
fun GoalSummary.recapCompletion(): GoalCompletion? =
    completion?.takeIf { it.recap_status != null && !it.cycle_id.isNullOrBlank() }

/** True while the athlete is on the recovery cycle that follows a completed goal. */
val GoalSummary.isRecovering: Boolean
    get() = cycle_kind == CycleKind.recovery

/** True while the athlete trains for a goal, which can then be changed or ended. */
val GoalSummary.hasActiveGoal: Boolean
    get() = cycle_kind == CycleKind.goal

/**
 * The completed goal the current recovery cycle follows. Null when not recovering, or when
 * recovering after a goal that was ended early.
 */
fun GoalSummary.recoveringFromCycleId(): String? {
    if (!isRecovering) return null
    val completedCycleId = cycle_id.takeIf { cycle_status == CycleStatus.completed }
    return (completion?.cycle_id ?: completedCycleId)?.takeIf { it.isNotBlank() }
}

@Serializable
data class GoalSummary(
    val goal_type: String,                       // "race" | "fitness"
    val goal_race_date: String? = null,          // "YYYY-MM-DD" — null for fitness goals
    val goal_race_distance_m: Double? = null,    // null for fitness goals
    val goal_race_distance_label: String? = null,// server-formatted, e.g. "10K"
    val plan_start_date: String,
    val horizon_days: Int,
    val weeks_elapsed: Int,
    val weeks_remaining: Int,
    val runs_completed: Int,
    val runs_planned_to_date: Int,
    val distance_completed_m: Double,            // plan-attributable distance only

    // Training cycle. Null when the user has no cycle or the server predates cycles.
    val cycle_id: String? = null,
    val cycle_kind: CycleKind? = null,
    val cycle_status: CycleStatus? = null,
    val cycle_goal_type: CycleGoalType? = null,
    val goal_label: String? = null,              // e.g. "Lake Sammamish Half"
    val goal_time_s: Int? = null,
    val end_date: String? = null,                // "YYYY-MM-DD"
    val days_until_end: Int? = null,             // 0 on the end day and after completion
    val is_final_week: Boolean? = null,
    val completion: GoalCompletion? = null
)

fun GoalSummary.goalName(): String {
    goal_label?.takeIf { it.isNotBlank() }?.let { return it }
    goal_race_distance_label?.takeIf { it.isNotEmpty() }?.let { return it }
    val distance = goal_race_distance_m ?: return "Training Goal"
    return when {
        distance < 5500 -> "5K"
        distance < 9000 -> "8K"
        distance < 11000 -> "10K"
        distance < 16000 -> "15K"
        distance < 19000 -> "10 Mile"
        distance < 23000 -> "Half Marathon"
        distance < 38000 -> "30K"
        else -> "Marathon"
    }
}

fun GoalSummary.totalWeeks(): Int =
    ceil(horizon_days / 7.0).toInt()

fun GoalSummary.weeksCompleted(): Int = weeks_elapsed

/** The plan week the athlete is in, counted from 1. */
fun GoalSummary.currentWeekNumber(): Int =
    (weeks_elapsed + 1).coerceIn(1, maxOf(totalWeeks(), 1))

fun GoalSummary.formattedRaceDate(): String? {
    val date = goal_race_date?.let(DateUtils::parse) ?: return null
    val calendar = Calendar.getInstance().apply { time = date }
    val month = java.text.SimpleDateFormat("MMMM", java.util.Locale.getDefault()).format(date)
    val day = calendar.get(Calendar.DAY_OF_MONTH)
    return "$month ${ordinal(day)}"
}

private fun ordinal(day: Int): String {
    if (day in 11..13) return "${day}th"
    return when (day % 10) {
        1 -> "${day}st"
        2 -> "${day}nd"
        3 -> "${day}rd"
        else -> "${day}th"
    }
}
