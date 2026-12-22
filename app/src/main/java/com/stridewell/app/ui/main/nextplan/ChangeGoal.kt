package com.stridewell.app.ui.main.nextplan

import com.stridewell.app.model.CycleGoalType
import com.stridewell.app.model.GoalSummary
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.model.NextPlanStatusResponse
import com.stridewell.app.model.currentWeekNumber
import com.stridewell.app.model.goalName
import com.stridewell.app.model.hasActiveGoal
import com.stridewell.app.model.isSameRace
import com.stridewell.app.model.totalWeeks
import com.stridewell.app.util.DateUtils
import com.stridewell.app.util.FormatUtils
import com.stridewell.app.util.UnitSystem
import java.time.LocalDate
import java.time.temporal.ChronoUnit

// Rules for changing or ending the current goal. Pure, unit tested.

enum class GoalChange { MoveRace, NewRace, Fitness }

data class GoalChangeOption(val change: GoalChange, val title: String, val subtitle: String)

val GoalSummary.isRaceGoal: Boolean
    get() = (cycle_goal_type?.let { it == CycleGoalType.race }) ?: (goal_type == "race")

fun goalChangeOptions(goal: GoalSummary): List<GoalChangeOption> {
    // Past plans leave out a goal without runs.
    val ending = if (goal.runs_completed > 0) " This goal moves to past plans." else ""
    return listOfNotNull(
        GoalChangeOption(
            GoalChange.MoveRace,
            "Move the date or goal time",
            "Same race. Your plan is rebuilt from today, and the weeks you have done still count."
        ).takeIf { goal.isRaceGoal },
        GoalChangeOption(
            GoalChange.NewRace,
            "Train for a different race",
            "Pick a race and get a new plan.$ending"
        ),
        GoalChangeOption(
            GoalChange.Fitness,
            if (goal.isRaceGoal) "Build fitness instead" else "Start a new 8-week block",
            "An 8-week block with no race.$ending"
        )
    )
}

/** The "Your goal" screen. */
data class ChangeGoalState(
    val goal: GoalSummary,
    val selected: GoalChange? = null,
    val error: String? = null,
    /** The request behind a build that failed, to send again. */
    val failedRequest: NextPlanRequest? = null,
    /** True after a failed build, also when its request is not known. */
    val buildFailed: Boolean = false,
    val confirmingEnd: Boolean = false,
    val ending: Boolean = false
) {
    val options: List<GoalChangeOption> = goalChangeOptions(goal)

    val selection: GoalChange
        get() = selected?.takeIf { pick -> options.any { it.change == pick } } ?: options.first().change
}

/** What a requested plan is for, which decides the flow's wording. */
enum class BuildKind {
    /** The next goal, after the last one ended. */
    NextGoal,
    /** A goal that replaces the current one. */
    ReplacesGoal,
    /** The current race with a new date or goal time. */
    SameRace
}

fun buildKind(summary: GoalSummary?, sameRace: Boolean): BuildKind = when {
    summary?.hasActiveGoal != true -> BuildKind.NextGoal
    sameRace -> BuildKind.SameRace
    else -> BuildKind.ReplacesGoal
}

/** The status keeps returning the last failed build, so an old one is no longer offered. */
fun isRecentFailure(status: NextPlanStatusResponse, today: LocalDate): Boolean {
    val requested = DateUtils.parseDay(status.created_at) ?: return true
    return ChronoUnit.DAYS.between(requested, today) <= FAILED_BUILD_DAYS
}

private const val FAILED_BUILD_DAYS = 3

const val CURRENT_PLAN_UNCHANGED = "Your current plan is unchanged."

fun buildingTitle(kind: BuildKind): String =
    if (kind == BuildKind.SameRace) "Updating your plan" else "Building your next plan"

/** [notice] is the server's reason for showing a build that was already running. */
fun buildingMessage(kind: BuildKind, notice: String?): String {
    val reason = notice?.let(::sentence)
    if (kind == BuildKind.NextGoal) {
        val lead = reason ?: "Your coach is building on everything from your last block."
        return "$lead You can leave this screen, and we'll let you know when it's ready."
    }
    return listOfNotNull(
        reason,
        "Your current plan stays until you confirm the new one. This can take a minute.",
        "You can close this screen and we'll let you know when it's ready."
    ).joinToString(" ")
}

fun buildFailedTitle(kind: BuildKind): String =
    if (kind == BuildKind.NextGoal) "Your next plan wasn't built" else "We couldn't build your plan"

fun buildFailedMessage(kind: BuildKind): String =
    if (kind == BuildKind.NextGoal) "Nothing has changed in your current plan." else CURRENT_PLAN_UNCHANGED

fun revealTitle(kind: BuildKind): String =
    if (kind == BuildKind.SameRace) "Your updated plan" else "Your next plan"

// MARK: - Goal header

/** "May 2, 2027 - goal 3:45:00"; null when the goal has neither a race date nor a goal time. */
fun goalHeaderLine(goal: GoalSummary): String? {
    if (!goal.isRaceGoal) return null
    val date = DateUtils.parseDay(goal.goal_race_date)?.let { DateUtils.monthDayYear(it) }
    val time = goal.goal_time_s?.let(FormatUtils::formatRaceTime)
    return when {
        date != null && time != null -> "$date - goal $time"
        date != null -> date
        time != null -> "Goal $time"
        else -> null
    }
}

/** "6 of 12" */
fun goalWeekValue(goal: GoalSummary): String = "${goal.currentWeekNumber()} of ${maxOf(goal.totalWeeks(), 1)}"

// MARK: - Plan tab

/** The "Your goal" row on the Plan tab. */
data class GoalRow(
    val title: String,
    val subtitle: String,
    /** "Change" for the goal itself; null while the row leads to a requested plan. */
    val action: String?
)

/** Null while there is no active goal; the row is then left out. */
fun goalRow(summary: GoalSummary?, status: NextPlanStatusResponse?): GoalRow? {
    if (summary == null || !summary.hasActiveGoal) return null
    val plan = if (status?.isSameRace == true) "Your updated plan" else "Your next plan"
    return when (status?.activeBuild()) {
        ActiveBuild.Building -> GoalRow("$plan is being built", "We'll let you know when it's ready", action = null)
        ActiveBuild.Ready -> GoalRow("$plan is ready", "Review it before you switch", action = null)
        null -> GoalRow(summary.goalName(), goalRowLine(summary), action = "Change")
    }
}

/** "May 2 - Week 6 of 12", or only the week without a race. */
private fun goalRowLine(goal: GoalSummary): String {
    val week = "Week ${goalWeekValue(goal)}"
    val date = DateUtils.parseDay(goal.goal_race_date)?.takeIf { goal.isRaceGoal } ?: return week
    return "${DateUtils.monthDay(date)} - $week"
}

// MARK: - Moving the race

/** The current race's date and goal time, ready to change. */
fun currentRaceForm(goal: GoalSummary): RaceGoalForm {
    val distance = goal.goal_race_distance_m?.takeIf { it > 0 }
    return RaceGoalForm(
        distanceM = distance ?: DEFAULT_RACE_DISTANCE_M,
        date = DateUtils.parseDay(goal.goal_race_date),
        currentRace = CurrentRace(
            name = goal.goalName(),
            distanceLabel = distance?.let { goal.goal_race_distance_label?.takeIf(String::isNotBlank) ?: FormatUtils.distance(it) }
        )
    ).withGoalTime(goal.goal_time_s)
}

/** The form behind [request], so a refused retry can be corrected. Null for anything but a race. */
fun raceGoalForm(request: NextPlanRequest, goal: GoalSummary?): RaceGoalForm? {
    val distance = request.race_distance_m ?: return null
    val date = DateUtils.parseDay(request.race_date)
    if (request.same_race == true) {
        return goal?.let(::currentRaceForm)?.copy(date = date, distanceM = distance)?.withGoalTime(request.goal_time_s)
    }
    val (standard, custom) = raceDistanceChoice(distance)
    return RaceGoalForm(distanceM = standard ?: distance, customDistanceM = custom, date = date, name = request.race_name.orEmpty())
        .withGoalTime(request.goal_time_s)
}

// MARK: - Switching

/** The sentence under "Ready to switch?": what using the requested plan does to [goal]. */
fun switchSentence(goal: GoalSummary, status: NextPlanStatusResponse): String {
    if (!status.isSameRace) {
        val name = goal.goalName()
        return if (goal.runs_completed > 0) "$name ends here and moves to past plans." else "$name ends here."
    }
    val newDate = DateUtils.parseDay(status.race_date)?.takeIf { it != DateUtils.parseDay(goal.goal_race_date) }
    val goalTime = status.goal_time_s
    val change = when {
        newDate != null -> "Your race moves to ${DateUtils.monthDay(newDate)}."
        goalTime != null -> "Your goal time is now ${FormatUtils.formatRaceTime(goalTime)}."
        else -> "Your plan no longer has a goal time."
    }
    val weeks = when (goal.weeks_elapsed) {
        0 -> null
        1 -> "The week you have trained still counts."
        else -> "The ${goal.weeks_elapsed} weeks you have trained still count."
    }
    return listOfNotNull(change, weeks).joinToString(" ")
}

// MARK: - Ending

/** The alert's message. A goal without runs is not kept in past plans, so nothing is said about them. */
fun endGoalMessage(goal: GoalSummary, unitSystem: UnitSystem): String {
    val switch = "Your plan switches to easy running."
    val distance = FormatUtils.roundedDistanceValue(goal.distance_completed_m, unitSystem)
    if (goal.runs_completed <= 0 || distance == "0") return switch
    val one = distance == "1"
    val unit = when (unitSystem) {
        UnitSystem.IMPERIAL -> if (one) "mile" else "miles"
        UnitSystem.METRIC -> "km"
    }
    return "$switch Your $distance $unit ${if (one) "stays" else "stay"} in past plans."
}
