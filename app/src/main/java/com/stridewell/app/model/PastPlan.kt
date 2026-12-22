package com.stridewell.app.model

import kotlinx.serialization.Serializable

/** `GET /cycles?status=completed`: finished and ended goals, newest first. */
@Serializable
data class PastPlansResponse(val cycles: List<PastPlan> = emptyList())

@Serializable
data class PastPlan(
    val cycle_id: String,
    val status: CycleStatus? = null,
    val goal_type: CycleGoalType? = null,
    val goal_label: String? = null,
    val goal_race_date: String? = null,          // "YYYY-MM-DD"
    val goal_race_distance_m: Double? = null,
    val start_date: String? = null,              // "YYYY-MM-DD"
    val end_date: String? = null,                // "YYYY-MM-DD"
    val completed_at: String? = null,
    val outcome_label: String? = null,           // server copy, shown as is
    val race_result: RaceResult? = null,
    val finish_time_s: Int? = null,
    val goal_met: Boolean? = null,
    val recap_status: String? = null,            // null when there is no recap; any other value has one
    val distance_m: Double? = null,              // null until the recap is ready
    val runs: Int? = null
)

val PastPlan.hasRecap: Boolean
    get() = recap_status != null

val PastPlan.isRecapPending: Boolean
    get() = recap_status == RecapStatus.pending.name
