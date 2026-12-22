package com.stridewell.app.ui.main.recap

import com.stridewell.app.data.RecapRepository
import com.stridewell.app.model.CycleGoalType
import com.stridewell.app.model.CycleRecap
import com.stridewell.app.model.CycleStatus
import com.stridewell.app.model.DidNotRaceReason
import com.stridewell.app.model.GoalCompletion
import com.stridewell.app.model.RaceResult
import com.stridewell.app.model.RaceResultRequest
import com.stridewell.app.model.RecapFitness
import com.stridewell.app.model.RecapLongRuns
import com.stridewell.app.model.RecapStatus
import com.stridewell.app.model.RecapVolume
import com.stridewell.app.model.RecapWeek
import com.stridewell.app.model.Run
import com.stridewell.app.util.DateUtils
import com.stridewell.app.util.FormatUtils
import com.stridewell.app.util.UnitSystem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// Display rules for the goal recap and the home goal widget. Pure functions, unit tested.

/** True while the athlete still has to tell us how the race went. */
val CycleRecap.awaitsRaceResult: Boolean
    get() = race_result == RaceResult.pending

val CycleRecap.isRace: Boolean
    get() = (goal_type ?: stats?.goal?.goal_type) == CycleGoalType.race

/** The athlete ended this goal before its end date: numbers only, no race result or coach's review. */
val CycleRecap.endedEarly: Boolean
    get() = cycle_status == CycleStatus.ended_early

enum class RaceCard { Entry, DidNotRace, Loading, Finished }

/**
 * What the race result card shows, or null for goals without a race or ended early. A result the server
 * already has reaches the stats only when the recap is rebuilt, so the card waits for that.
 */
fun CycleRecap.raceCard(): RaceCard? {
    if (!isRace || endedEarly) return null
    return when (race_result) {
        RaceResult.pending -> RaceCard.Entry
        RaceResult.did_not_race -> RaceCard.DidNotRace
        else -> {
            val goal = stats?.goal
            when {
                goal == null -> RaceCard.Loading
                goal.race_result == RaceResult.pending && status == RecapStatus.pending -> RaceCard.Loading
                else -> RaceCard.Finished
            }
        }
    }
}

/** A goal counts as completed unless the race result is pending or the race was not run. */
private fun goalCompleted(result: RaceResult?): Boolean =
    result != RaceResult.pending && result != RaceResult.did_not_race

/** "Goal completed" or "Plan complete", for the recap overline and widget label. */
fun completionLabel(result: RaceResult?): String =
    if (goalCompleted(result)) "Goal Completed" else "Plan Complete"

// MARK: - Home widget

data class GoalWidgetContent(
    val label: String,
    val headline: String,
    val message: String?,
    val actionLabel: String
)

fun GoalCompletion.widgetContent(): GoalWidgetContent =
    if (race_result == RaceResult.pending) {
        GoalWidgetContent(
            label = completionLabel(race_result),
            headline = headline?.takeIf { it.isNotBlank() } ?: "How did race day go?",
            message = message?.takeIf { it.isNotBlank() } ?: "Add your result to finish your recap.",
            actionLabel = "Add race result"
        )
    } else {
        GoalWidgetContent(
            label = completionLabel(race_result),
            headline = headline?.takeIf { it.isNotBlank() } ?: "Plan complete.",
            message = message?.takeIf { it.isNotBlank() },
            actionLabel = "View goal recap"
        )
    }

// MARK: - Header

/** The recap's overline. */
fun CycleRecap.kicker(): String = if (endedEarly) "Goal ended early" else completionLabel(race_result)

fun CycleRecap.title(): String =
    goalTitle(goal_label?.takeIf { it.isNotBlank() } ?: stats?.goal?.label, goal_type)

/** The goal's label, or a name for its type without one. */
fun goalTitle(label: String?, goalType: CycleGoalType?): String =
    label?.takeIf { it.isNotBlank() }
        ?: when (goalType) {
            CycleGoalType.race -> "Race"
            CycleGoalType.fitness -> "Fitness"
            CycleGoalType.base_building -> "Base building"
            CycleGoalType.return_to_running -> "Return to running"
            null -> "Training plan"
        }

/** "March 7, 2026 · 10-week plan", or "Jun 1 - Jul 5, 2026 - 5 weeks" for a goal ended early. */
fun CycleRecap.dateLine(locale: Locale = Locale.getDefault()): String? {
    if (endedEarly) return endedDateLine()
    val dateString = (if (isRace) stats?.goal?.race_date else null) ?: end_date ?: stats?.period?.end_date
    val date = dateString?.let(DateUtils::parse)?.let { SimpleDateFormat("MMMM d, yyyy", locale).format(it) }
    val weeks = planWeeks()?.let { "$it-week plan" }
    return listOfNotNull(date, weeks).takeIf { it.isNotEmpty() }?.joinToString(" \u00b7 ")
}

private fun CycleRecap.planWeeks(): Int? {
    stats?.period?.weeks?.let { return it }
    val days = planDays() ?: return null
    return maxOf(1, (days / 7.0).roundToInt())
}

private fun CycleRecap.planDays(): Int? {
    val start = (start_date ?: stats?.period?.start_date)?.let(DateUtils::parse) ?: return null
    val end = (end_date ?: stats?.period?.end_date)?.let(DateUtils::parse) ?: return null
    return (daysBetween(start, end) + 1).toInt().takeIf { it > 0 }
}

private fun CycleRecap.endedDateLine(): String? {
    val dates = DateUtils.dayRange(start_date ?: stats?.period?.start_date, end_date ?: stats?.period?.end_date)
    val days = planDays()
    // Rounding a few days to a whole week would overstate a goal ended soon after it started.
    val length = if (days != null && days < 14) countOf(days, "day") else planWeeks()?.let { countOf(it, "week") }
    return listOfNotNull(dates, length).takeIf { it.isNotEmpty() }?.joinToString(" - ")
}

/** "1 week", "5 weeks" */
internal fun countOf(count: Int, noun: String): String = if (count == 1) "1 $noun" else "$count ${noun}s"

// MARK: - Race result

/** "3:48 under goal", "1:02 over goal" or "Right on goal". */
fun marginLabel(marginS: Int): String = when {
    marginS > 0 -> "${FormatUtils.formatRaceTime(marginS)} under goal"
    marginS < 0 -> "${FormatUtils.formatRaceTime(-marginS)} over goal"
    else -> "Right on goal"
}

fun didNotRaceTitle(reason: DidNotRaceReason?): String = when (reason) {
    DidNotRaceReason.postponed -> "Race postponed"
    DidNotRaceReason.skipped -> "Race skipped"
    DidNotRaceReason.dnf -> "Did not finish"
    null -> "Did not race"
}

/** Seconds for an entered finish time, or null when it is empty or outside what the server accepts. */
fun finishTimeSeconds(hours: String, minutes: String, seconds: String): Int? {
    fun part(text: String, max: Int?): Int? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0
        val value = trimmed.toIntOrNull() ?: return null
        return value.takeIf { it >= 0 && (max == null || it <= max) }
    }
    val h = part(hours, max = null) ?: return null
    val m = part(minutes, max = 59) ?: return null
    val s = part(seconds, max = 59) ?: return null
    val total = h.toLong() * 3600 + m * 60 + s
    return total.takeIf { it in RaceResultRequest.MIN_FINISH_TIME_S..RaceResultRequest.MAX_FINISH_TIME_S }?.toInt()
}

private val RUN_SPORT_TYPES = setOf("run", "trail_run", "treadmill_run")

data class RaceRunCandidates(
    val aroundRaceDay: List<Run>,
    val other: List<Run>
) {
    val isEmpty: Boolean get() = aroundRaceDay.isEmpty() && other.isEmpty()
}

/**
 * Runs the athlete can link as their race: those within a few days of race day first,
 * closest day first, then the rest newest first. Non-running activities are left out.
 */
fun raceRunCandidates(runs: List<Run>, raceDate: String?): RaceRunCandidates {
    val race = raceDate?.let(DateUtils::parse)
    val eligible = runs.filter { it.sport_type in RUN_SPORT_TYPES }.distinctBy { it.id }
    val withDay = eligible.map { run ->
        val start = DateUtils.parseISO8601(run.start_time)
        val localDay = start?.let { DateUtils.parse(DateUtils.format(it)) }
        Triple(run, start, if (race != null && localDay != null) abs(daysBetween(race, localDay)) else null)
    }
    val near = withDay
        .filter { (_, _, offset) -> offset != null && offset <= RecapRepository.RACE_WINDOW_DAYS }
        .sortedWith(compareBy<Triple<Run, Date?, Long?>> { it.third }.thenByDescending { it.second })
        .map { it.first }
    val nearIds = near.map { it.id }.toSet()
    val other = withDay
        .filter { it.first.id !in nearIds }
        .sortedByDescending { it.second }
        .map { it.first }
    return RaceRunCandidates(aroundRaceDay = near, other = other)
}

// MARK: - Plan in numbers

/** "38.2 mi (week 8)". */
fun biggestWeekValue(volume: RecapVolume, unit: UnitSystem): String? {
    val biggest = volume.biggest_week ?: return null
    val distance = FormatUtils.distance(biggest.distance_m, unit)
    val index = volume.weekly.indexOfFirst { it.week_start == biggest.week_start }
    return if (index >= 0) "$distance (week ${index + 1})" else distance
}

fun streakValue(sessions: Int): String = if (sessions == 1) "1 workout" else "$sessions workouts"

/** The headline distance is the plan-attributable figure, the same number as the home card. */
fun planDistanceLabel(volume: RecapVolume): String =
    if (volume.extra_distance_m > 0) "Plan distance" else "Total distance"

// MARK: - Weekly chart

data class RecapChartWeek(
    val label: String,
    val distanceM: Double,
    val isTaper: Boolean,
    val isRaceWeek: Boolean
)

/**
 * Bars for the weekly chart. For a race goal the week holding race day is labelled "Race",
 * and the weeks after the biggest week are the taper.
 */
fun recapChartWeeks(
    weekly: List<RecapWeek>,
    raceDate: String?,
    raceWasRun: Boolean
): List<RecapChartWeek> {
    if (weekly.isEmpty()) return emptyList()
    val race = raceDate?.let(DateUtils::parse)
    val raceIndex = if (race == null) -1 else weekly.indexOfFirst { week ->
        val start = DateUtils.parse(week.week_start) ?: return@indexOfFirst false
        daysBetween(start, race) in 0..6
    }
    val peakIndex = weekly.indices.maxByOrNull { weekly[it].distance_m } ?: 0
    return weekly.mapIndexed { index, week ->
        val isRaceWeek = raceWasRun && index == raceIndex
        RecapChartWeek(
            label = if (isRaceWeek) "Race" else "${index + 1}",
            distanceM = week.distance_m,
            isTaper = race != null && index > peakIndex,
            isRaceWeek = isRaceWeek
        )
    }
}

/** "Five weeks of running.", for a goal ended early. */
fun endedWeeksTitle(weeks: Int): String? = when {
    weeks <= 0 -> null
    weeks == 1 -> "One week of running."
    else -> "${WEEK_WORDS.getOrNull(weeks) ?: weeks} weeks of running."
}

private val WEEK_WORDS =
    listOf("Zero", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven", "Twelve")

/** "Built from 21 to 38 miles a week." */
fun weeklyChartTitle(weekly: List<RecapWeek>, unit: UnitSystem): String? {
    if (weekly.isEmpty()) return null
    val unitWord = if (unit == UnitSystem.IMPERIAL) "miles" else "km"
    val first = FormatUtils.distanceValue(weekly.first().distance_m, unit).roundToLong()
    val peak = FormatUtils.distanceValue(weekly.maxOf { it.distance_m }, unit).roundToLong()
    if (peak > first && first > 0) return "Built from $first to $peak $unitWord a week."
    val average = FormatUtils.distanceValue(weekly.sumOf { it.distance_m } / weekly.size, unit).roundToLong()
    return "Averaged $average $unitWord a week."
}

// MARK: - Fitness gains

data class FitnessRow(val label: String, val value: String)

fun fitnessRows(fitness: RecapFitness, longRuns: RecapLongRuns, unit: UnitSystem): List<FitnessRow> = buildList {
    paceChange(fitness.threshold_pace_start_s_per_km, fitness.threshold_pace_end_s_per_km, unit)
        ?.let { add(FitnessRow("Threshold pace", it)) }
    paceChange(fitness.easy_pace_start_s_per_km, fitness.easy_pace_end_s_per_km, unit)
        ?.let { add(FitnessRow("Easy pace", it)) }
    distanceChange(longRuns.first_m, longRuns.longest_m, unit)
        ?.let { add(FitnessRow("Longest run", it)) }
}

fun fitnessTitle(fitness: RecapFitness, longRuns: RecapLongRuns, endedEarly: Boolean = false): String {
    val paceChanges = listOfNotNull(
        paceDelta(fitness.threshold_pace_start_s_per_km, fitness.threshold_pace_end_s_per_km),
        paceDelta(fitness.easy_pace_start_s_per_km, fitness.easy_pace_end_s_per_km)
    )
    val longRunGrew = (longRuns.longest_m ?: 0.0) > (longRuns.first_m ?: Double.MAX_VALUE)
    return when {
        endedEarly && paceChanges.isNotEmpty() && paceChanges.all { it < 0 } -> "Faster than you started."
        paceChanges.isNotEmpty() && paceChanges.all { it < 0 } -> "Faster at every effort."
        paceChanges.any { it < 0 } -> "Faster where it counts."
        longRunGrew -> "Built your endurance."
        else -> "Where your fitness landed."
    }
}

private fun paceDelta(start: Double?, end: Double?): Double? =
    if (start != null && end != null) end - start else null

/** "8:05 → 7:32 /mi", or the one pace that is known. */
private fun paceChange(start: Double?, end: Double?, unit: UnitSystem): String? = when {
    start != null && end != null ->
        "${FormatUtils.pace(start, unit).substringBefore(" ")} \u2192 ${FormatUtils.pace(end, unit)}"
    end != null -> FormatUtils.pace(end, unit)
    start != null -> FormatUtils.pace(start, unit)
    else -> null
}

/** "6.0 → 12.0 mi", or the one distance that is known. */
private fun distanceChange(start: Double?, end: Double?, unit: UnitSystem): String? = when {
    start != null && end != null ->
        "${FormatUtils.distance(start, unit).substringBefore(" ")} \u2192 ${FormatUtils.distance(end, unit)}"
    end != null -> FormatUtils.distance(end, unit)
    start != null -> FormatUtils.distance(start, unit)
    else -> null
}

// MARK: - Coach's review

enum class CoachReviewState {
    /** The narrative is in. */
    Review,
    /** Written once the athlete adds the race result. */
    AwaitingResult,
    /** The recap is still being built. */
    Writing,
    /** No narrative: show the server's headline and message. */
    Fallback
}

fun CycleRecap.coachReviewState(): CoachReviewState = when {
    narrative != null -> CoachReviewState.Review
    awaitsRaceResult -> CoachReviewState.AwaitingResult
    status == RecapStatus.pending -> CoachReviewState.Writing
    else -> CoachReviewState.Fallback
}

fun askCoachPrompt(recap: CycleRecap): Pair<String, String> =
    if (recap.isRace) {
        "Want to talk about race day?" to "Let's talk about my race."
    } else {
        "Want to talk about this block?" to "Let's talk about my last training block."
    }

private fun daysBetween(from: Date, to: Date): Long =
    ((to.time - from.time) / 86_400_000.0).roundToLong()
