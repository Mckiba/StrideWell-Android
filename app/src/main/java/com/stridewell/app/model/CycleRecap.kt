package com.stridewell.app.model

import kotlinx.serialization.Serializable

@Serializable
enum class RecapStatus { pending, ready, failed }

@Serializable
enum class DidNotRaceReason { postponed, skipped, dnf }

/** `GET /cycles/{id}/recap`. All distances in metres, times in seconds, paces in s/km. */
@Serializable
data class CycleRecap(
    val cycle_id: String,
    val status: RecapStatus? = null,
    val cycle_status: CycleStatus? = null,
    val goal_label: String? = null,
    val goal_type: CycleGoalType? = null,
    val start_date: String? = null,              // "YYYY-MM-DD"
    val end_date: String? = null,                // "YYYY-MM-DD"
    val completed_at: String? = null,
    val race_result: RaceResult? = null,         // null for non-race goals
    val did_not_race_reason: DidNotRaceReason? = null,
    val headline: String? = null,
    val message: String? = null,
    val stats: RecapStats? = null,               // null until the build job has computed it
    val narrative: RecapNarrative? = null,       // null while the result is pending or when generation failed
    val seen_at: String? = null,
    val dismissed_at: String? = null
)

@Serializable
data class RecapStats(
    val goal: RecapGoalStats,
    val period: RecapPeriod,
    val volume: RecapVolume,
    val consistency: RecapConsistency,
    val long_runs: RecapLongRuns,
    val fitness: RecapFitness,
    val adjustments: RecapAdjustments
)

@Serializable
data class RecapGoalStats(
    val label: String? = null,
    val goal_type: CycleGoalType? = null,
    val race_date: String? = null,
    val distance_m: Double? = null,
    val goal_time_s: Int? = null,
    val race_result: RaceResult? = null,
    val did_not_race_reason: DidNotRaceReason? = null,
    val finish_time_s: Int? = null,
    val goal_met: Boolean? = null,
    val margin_s: Int? = null,                   // goal time minus finish time; positive is under goal
    val avg_pace_s_per_km: Double? = null,
    val goal_pace_s_per_km: Double? = null,
    val splits: List<RecapSplit> = emptyList(),
    val negative_split: Boolean? = null
)

@Serializable
data class RecapSplit(
    val lap: Int,
    val distance_m: Double,
    val duration_s: Int,
    val pace_s_per_km: Double
)

@Serializable
data class RecapPeriod(
    val start_date: String,
    val end_date: String,
    val weeks: Int
)

@Serializable
data class RecapVolume(
    val total_distance_m: Double = 0.0,
    val plan_distance_m: Double = 0.0,           // the figure on the home card and widget
    val extra_distance_m: Double = 0.0,
    val total_time_s: Int = 0,
    val runs: Int = 0,
    val elevation_gain_m: Double = 0.0,
    val weekly: List<RecapWeek> = emptyList(),
    val biggest_week: RecapBiggestWeek? = null
)

@Serializable
data class RecapWeek(
    val week_start: String,
    val distance_m: Double,
    val plan_distance_m: Double = 0.0
)

@Serializable
data class RecapBiggestWeek(
    val week_start: String,
    val distance_m: Double
)

@Serializable
data class RecapConsistency(
    val planned_sessions: Int = 0,
    val completed_sessions: Int = 0,
    val completion_rate: Double? = null,         // 0..1
    val longest_streak: Int = 0,                 // planned sessions completed in a row
    val weeks_on_target: Int = 0
)

@Serializable
data class RecapLongRuns(
    val first_m: Double? = null,
    val longest_m: Double? = null
)

@Serializable
data class RecapFitness(
    val threshold_pace_start_s_per_km: Double? = null,
    val threshold_pace_end_s_per_km: Double? = null,
    val easy_pace_start_s_per_km: Double? = null,
    val easy_pace_end_s_per_km: Double? = null
)

@Serializable
data class RecapAdjustments(
    val count: Int = 0,
    val by_trigger: Map<String, Int> = emptyMap()
)

@Serializable
data class RecapNarrative(
    val headline: String,
    val summary: String,
    val went_well: List<String> = emptyList(),
    val to_work_on: List<String> = emptyList(),
    val carry_forward: List<String> = emptyList(),
    val next_step_suggestion: NextStepSuggestion? = null
)

@Serializable
data class NextStepSuggestion(
    val choice: String,                          // "race" | "fitness" | "maintain"
    val reason: String
)

/** `POST /cycles/{id}/race-result`. Exactly one field is set; null fields are left out of the body. */
@Serializable
data class RaceResultRequest(
    val run_id: String? = null,
    val finish_time_s: Int? = null,
    val did_not_race: DidNotRaceReason? = null
) {
    companion object {
        const val MIN_FINISH_TIME_S = 60
        const val MAX_FINISH_TIME_S = 172_800

        fun linkedRun(runId: String) = RaceResultRequest(run_id = runId)
        fun finishTime(seconds: Int) = RaceResultRequest(finish_time_s = seconds)
        fun didNotRace(reason: DidNotRaceReason) = RaceResultRequest(did_not_race = reason)
    }
}

@Serializable
data class RaceResultResponse(
    val cycle_id: String,
    val race_result: RaceResult? = null,
    val did_not_race_reason: DidNotRaceReason? = null,
    val finish_time_s: Int? = null,
    val goal_met: Boolean? = null,
    val recap_status: RecapStatus? = null,
    val headline: String? = null,
    val message: String? = null
)
