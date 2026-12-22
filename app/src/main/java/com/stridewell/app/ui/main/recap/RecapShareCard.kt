package com.stridewell.app.ui.main.recap

import com.stridewell.app.model.CycleRecap
import com.stridewell.app.model.RaceResult
import com.stridewell.app.model.RecapFitness
import com.stridewell.app.model.RecapStats
import com.stridewell.app.util.DateUtils
import com.stridewell.app.util.FormatUtils
import com.stridewell.app.util.UnitSystem
import kotlin.math.roundToInt

// What the share image says, from the recap's stats alone. Pure, unit tested.

data class ShareCardContent(
    val style: Style,
    /** "Goal completed", "Block complete" or "Plan complete", in the corner. */
    val status: String,
    /** The finish time, or the distance trained. */
    val hero: String,
    val subline: String?,
    val name: String,
    val date: String?,
    val bars: List<Bar>,
    val stats: List<Stat>
) {
    enum class Style { Race, Distance }
    enum class BarKind { Week, Taper, RaceWeek }

    /** [fraction] of the biggest week. */
    data class Bar(val fraction: Float, val kind: BarKind)
    data class Stat(val value: String, val label: String)
}

/** A completed goal can be shared once its result and numbers are in. */
val CycleRecap.canShare: Boolean
    get() = stats != null && !endedEarly && !awaitsRaceResult && raceCard() != RaceCard.Loading

fun shareCardContent(recap: CycleRecap, unitSystem: UnitSystem): ShareCardContent? {
    val stats = recap.stats?.takeIf { recap.canShare } ?: return null
    val finishTime = stats.goal.finish_time_s
        ?.takeIf { recap.isRace && recap.race_result != RaceResult.did_not_race }
    return if (finishTime != null) {
        raceContent(recap, stats, finishTime, unitSystem)
    } else {
        distanceContent(recap, stats, unitSystem)
    }
}

private fun raceContent(recap: CycleRecap, stats: RecapStats, finishTime: Int, unitSystem: UnitSystem): ShareCardContent {
    val goal = stats.goal
    val raceDate = goal.race_date ?: recap.end_date ?: stats.period.end_date
    return ShareCardContent(
        style = ShareCardContent.Style.Race,
        status = "Goal completed",
        hero = FormatUtils.formatRaceTime(finishTime),
        subline = goal.margin_s?.takeIf { goal.goal_met == true && it >= 0 }?.let(::marginLabel),
        name = recap.title(),
        date = DateUtils.parseDay(raceDate)?.let { DateUtils.monthDayYear(it, month = "MMMM") },
        bars = shareBars(stats, raceDate),
        stats = listOfNotNull(
            weeksStat(stats),
            ShareCardContent.Stat(FormatUtils.roundedDistance(stats.volume.plan_distance_m, unitSystem), "trained"),
            runsStat(stats),
            goal.avg_pace_s_per_km?.let {
                ShareCardContent.Stat(FormatUtils.pace(it, unitSystem).substringBefore(" "), "per ${unitName(unitSystem)}")
            }
        )
    )
}

private fun distanceContent(recap: CycleRecap, stats: RecapStats, unitSystem: UnitSystem): ShareCardContent {
    val weeks = countOf(stats.period.weeks, "week")
    return ShareCardContent(
        style = ShareCardContent.Style.Distance,
        status = when {
            !recap.isRace -> "Block complete"
            recap.race_result == RaceResult.did_not_race -> "Plan complete"
            else -> "Goal completed"
        },
        hero = FormatUtils.roundedDistance(stats.volume.plan_distance_m, unitSystem),
        subline = if (recap.isRace) "$weeks of training" else "$weeks of building fitness",
        name = recap.title(),
        date = DateUtils.dayRange(
            recap.start_date ?: stats.period.start_date,
            recap.end_date ?: stats.period.end_date,
            month = "MMMM"
        ),
        bars = shareBars(stats, raceDate = null),
        stats = listOfNotNull(
            weeksStat(stats),
            runsStat(stats),
            stats.volume.biggest_week?.let {
                ShareCardContent.Stat(FormatUtils.roundedDistance(it.distance_m, unitSystem), "biggest week")
            },
            easyPaceGain(stats.fitness, unitSystem)?.let {
                ShareCardContent.Stat("$it sec", "faster per ${unitName(unitSystem)}")
            }
        )
    )
}

/** One bar per week. A race's taper and race week stand out; other goals have neither. */
private fun shareBars(stats: RecapStats, raceDate: String?): List<ShareCardContent.Bar> {
    val weeks = recapChartWeeks(stats.volume.weekly, raceDate, raceWasRun = raceDate != null)
    val peak = weeks.maxOfOrNull { it.distanceM }?.takeIf { it > 0 } ?: return emptyList()
    return weeks.map { week ->
        ShareCardContent.Bar(
            fraction = (week.distanceM / peak).toFloat(),
            kind = when {
                week.isRaceWeek -> ShareCardContent.BarKind.RaceWeek
                week.isTaper -> ShareCardContent.BarKind.Taper
                else -> ShareCardContent.BarKind.Week
            }
        )
    }
}

private fun weeksStat(stats: RecapStats) =
    ShareCardContent.Stat("${stats.period.weeks}", if (stats.period.weeks == 1) "week" else "weeks")

private fun runsStat(stats: RecapStats) =
    ShareCardContent.Stat("${stats.volume.runs}", if (stats.volume.runs == 1) "run" else "runs")

/** Seconds per mile or km gained on easy runs, or null without a gain. */
private fun easyPaceGain(fitness: RecapFitness, unitSystem: UnitSystem): Int? {
    val start = fitness.easy_pace_start_s_per_km ?: return null
    val end = fitness.easy_pace_end_s_per_km ?: return null
    val kmPerUnit = if (unitSystem == UnitSystem.IMPERIAL) 1.609344 else 1.0
    return ((start - end) * kmPerUnit).roundToInt().takeIf { it > 0 }
}

private fun unitName(unitSystem: UnitSystem): String =
    if (unitSystem == UnitSystem.IMPERIAL) "mile" else "km"
