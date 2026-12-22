package com.stridewell.app.ui.main.recap

import com.stridewell.app.model.CycleGoalType
import com.stridewell.app.model.CycleRecap
import com.stridewell.app.model.CycleStatus
import com.stridewell.app.model.DidNotRaceReason
import com.stridewell.app.model.NextStepSuggestion
import com.stridewell.app.model.RaceResult
import com.stridewell.app.model.RecapAdjustments
import com.stridewell.app.model.RecapBiggestWeek
import com.stridewell.app.model.RecapConsistency
import com.stridewell.app.model.RecapFitness
import com.stridewell.app.model.RecapGoalStats
import com.stridewell.app.model.RecapLongRuns
import com.stridewell.app.model.RecapNarrative
import com.stridewell.app.model.RecapPeriod
import com.stridewell.app.model.RecapStats
import com.stridewell.app.model.RecapStatus
import com.stridewell.app.model.RecapVolume
import com.stridewell.app.model.RecapWeek
import com.stridewell.app.model.Run

/** Sample recaps for previews. */
internal object RecapPreviewData {

    private val weeklyMiles = listOf(21.0, 24.5, 27.0, 23.0, 30.5, 33.5, 36.0, 38.2, 29.0, 19.6)

    private val weekly = weeklyMiles.mapIndexed { index, miles ->
        val day = 29 + index * 7
        val (month, dom) = when {
            day <= 31 -> 12 to day
            day <= 62 -> 1 to day - 31
            day <= 90 -> 2 to day - 62
            else -> 3 to day - 90
        }
        val year = if (month == 12) 2025 else 2026
        RecapWeek(
            week_start = "%04d-%02d-%02d".format(year, month, dom),
            distance_m = miles * 1609.344,
            plan_distance_m = miles * 1609.344
        )
    }

    private val endedWeekly = listOf("2026-06-01", "2026-06-08", "2026-06-15", "2026-06-22", "2026-06-29")
        .zip(listOf(10.0, 12.0, 14.0, 13.0, 12.0)) { start, miles ->
            RecapWeek(week_start = start, distance_m = miles * 1609.344, plan_distance_m = miles * 1609.344)
        }

    private val stats = RecapStats(
        goal = RecapGoalStats(
            label = "Lake Sammamish Half Marathon",
            goal_type = CycleGoalType.race,
            race_date = "2026-03-07",
            distance_m = 21_097.5,
            goal_time_s = 6_000,
            race_result = RaceResult.detected,
            finish_time_s = 5_772,
            goal_met = true,
            margin_s = 228,
            avg_pace_s_per_km = 273.6,
            goal_pace_s_per_km = 284.4
        ),
        period = RecapPeriod(start_date = "2025-12-29", end_date = "2026-03-07", weeks = 10),
        volume = RecapVolume(
            total_distance_m = 466_300.0,
            plan_distance_m = 458_985.0,
            extra_distance_m = 7_315.0,
            total_time_s = 153_998,
            runs = 46,
            elevation_gain_m = 2_140.0,
            weekly = weekly,
            biggest_week = RecapBiggestWeek(week_start = weekly[7].week_start, distance_m = weekly[7].distance_m)
        ),
        consistency = RecapConsistency(
            planned_sessions = 48,
            completed_sessions = 44,
            completion_rate = 0.92,
            longest_streak = 23,
            weeks_on_target = 9
        ),
        long_runs = RecapLongRuns(first_m = 9_656.0, longest_m = 19_312.0),
        fitness = RecapFitness(
            threshold_pace_start_s_per_km = 301.0,
            threshold_pace_end_s_per_km = 280.5,
            easy_pace_start_s_per_km = 379.0,
            easy_pace_end_s_per_km = 361.0
        ),
        adjustments = RecapAdjustments(count = 3, by_trigger = mapOf("deviation" to 2, "reflection" to 1))
    )

    private val narrative = RecapNarrative(
        headline = "Consistency got you to the line.",
        summary = "You finished 44 of 48 workouts and never skipped a long run. That steady volume is why race pace still felt controlled late in the race.",
        went_well = listOf(
            "Every long run done, building from 6 to 12 miles.",
            "Even pacing on race day. Your last 5K was your fastest."
        ),
        to_work_on = listOf("Tempo days started too fast. Holding back early will pay off in the next block."),
        carry_forward = listOf("Start tempo runs at the bottom of the pace range."),
        next_step_suggestion = NextStepSuggestion(choice = "race", reason = "Your fitness is fresh.")
    )

    val ready = CycleRecap(
        cycle_id = "cyc_preview",
        status = RecapStatus.ready,
        goal_label = "Lake Sammamish Half Marathon",
        goal_type = CycleGoalType.race,
        start_date = "2025-12-29",
        end_date = "2026-03-07",
        completed_at = "2026-03-07 18:00:00+00",
        race_result = RaceResult.detected,
        headline = "You crushed it.",
        message = "You finished in 1:36:12, 3:48 under your goal.",
        stats = stats,
        narrative = narrative,
        seen_at = "2026-03-08 09:00:00+00"
    )

    /** Race result pending: stats only, no narrative. */
    val resultPending = ready.copy(
        status = RecapStatus.ready,
        race_result = RaceResult.pending,
        headline = "How did race day go?",
        message = "Add your result to finish your recap.",
        stats = stats.copy(
            goal = stats.goal.copy(
                race_result = RaceResult.pending,
                finish_time_s = null,
                goal_met = null,
                margin_s = null,
                avg_pace_s_per_km = null
            )
        ),
        narrative = null
    )

    /** Ready, but the coach's review could not be written. */
    val narrativeFailed = ready.copy(narrative = null)

    /** Reopened after the result was saved, before the stats are rebuilt. */
    val rebuilding = resultPending.copy(
        status = RecapStatus.pending,
        race_result = RaceResult.manual,
        headline = "You crushed it.",
        message = "You finished in 1:36:12, 3:48 under your goal."
    )

    /** Result just recorded; the review is being written. */
    val writing = ready.copy(status = RecapStatus.pending, narrative = null)

    val postponed = resultPending.copy(
        race_result = RaceResult.did_not_race,
        did_not_race_reason = DidNotRaceReason.postponed,
        headline = "Race postponed.",
        message = "Your training block is done. Pick a new race date when you are ready."
    )

    val nonRace = ready.copy(
        goal_label = "Base building",
        goal_type = CycleGoalType.base_building,
        start_date = "2026-01-05",
        end_date = "2026-03-01",
        race_result = null,
        headline = "Block complete.",
        message = "8 weeks of training in the books.",
        stats = stats.copy(
            goal = RecapGoalStats(label = "Base building", goal_type = CycleGoalType.base_building),
            period = RecapPeriod(start_date = "2026-01-05", end_date = "2026-03-01", weeks = 8),
            volume = stats.volume.copy(
                extra_distance_m = 0.0,
                weekly = weekly.take(8),
                biggest_week = RecapBiggestWeek(weekly[7].week_start, weekly[7].distance_m)
            )
        )
    )

    /** Ended by the athlete after five weeks: numbers only. */
    val endedEarly = ready.copy(
        cycle_status = CycleStatus.ended_early,
        goal_label = "Seattle 10K",
        start_date = "2026-06-01",
        end_date = "2026-07-05",
        race_result = null,
        headline = null,
        message = null,
        narrative = null,
        stats = stats.copy(
            goal = RecapGoalStats(
                label = "Seattle 10K",
                goal_type = CycleGoalType.race,
                race_date = "2026-08-09",
                distance_m = 10_000.0
            ),
            period = RecapPeriod(start_date = "2026-06-01", end_date = "2026-07-05", weeks = 5),
            volume = RecapVolume(
                total_distance_m = 98_170.0,
                plan_distance_m = 98_170.0,
                total_time_s = 34_080,
                runs = 14,
                weekly = endedWeekly,
                biggest_week = RecapBiggestWeek(endedWeekly[2].week_start, endedWeekly[2].distance_m)
            ),
            consistency = RecapConsistency(
                planned_sessions = 20,
                completed_sessions = 14,
                completion_rate = 0.7,
                longest_streak = 6,
                weeks_on_target = 3
            ),
            long_runs = RecapLongRuns(first_m = 6_437.0, longest_m = 9_978.0),
            fitness = RecapFitness(
                threshold_pace_start_s_per_km = 301.4,
                threshold_pace_end_s_per_km = 297.1,
                easy_pace_start_s_per_km = 360.5,
                easy_pace_end_s_per_km = 353.0
            )
        )
    )

    /** First build still running: no stats yet. */
    val building = ready.copy(status = RecapStatus.pending, stats = null, narrative = null)

    val runs = listOf(
        Run(
            id = "run_race",
            provider = "strava",
            sport_type = "run",
            title = "Lake Sammamish Half",
            start_time = "2026-03-07T16:02:00Z",
            distance_m = 21_180.0,
            duration_s = 5_772,
            avg_pace_s_per_km = 272.5,
            elevation_gain_m = 58.0
        ),
        Run(
            id = "run_shakeout",
            provider = "strava",
            sport_type = "run",
            title = "Shakeout",
            start_time = "2026-03-06T15:30:00Z",
            distance_m = 4_830.0,
            duration_s = 1_740,
            avg_pace_s_per_km = 360.2,
            elevation_gain_m = 12.0
        ),
        Run(
            id = "run_recovery",
            provider = "strava",
            sport_type = "run",
            title = "Recovery jog",
            start_time = "2026-03-11T14:10:00Z",
            distance_m = 6_440.0,
            duration_s = 2_480,
            avg_pace_s_per_km = 385.0,
            elevation_gain_m = 20.0
        )
    )
}
