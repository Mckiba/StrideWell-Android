package com.stridewell.app.model

import kotlinx.serialization.Serializable

@Serializable
enum class DecisionTrigger {
    new_activity, missed_workout, reflection_submitted,
    user_requested_recalc, fatigue_flag, injury_flag, onboarding,
    fitness_profile_updated, block_review_drift, block_review_replan,
    modified_workout, cycle_completed, maintenance_extended,
    next_goal, goal_updated, goal_ended,

    /** Any trigger this version does not know. Never sent by the server. */
    unknown
}

@Serializable
data class SignalsUsed(
    val fatigue_trend: String? = null,
    val injury_risk_level: String? = null,
    val compliance_rate: Double? = null,
    val intake_confidence: String? = null,
    val strava_connected: Boolean? = null
)

@Serializable
data class DecisionRecord(
    val decision_id: String,
    val user_id: String,
    val created_at: String,
    // The default is what coerceInputValues falls back to for an unrecognized value.
    val trigger: DecisionTrigger = DecisionTrigger.unknown,
    val from_plan_version_id: String? = null,
    val to_plan_version_id: String,
    val diff_summary: List<String>,
    val rationale_bullets: List<String>,
    val signals_used: SignalsUsed? = null,
    val guardrails_applied: List<String>? = null
)

@Serializable
data class LatestDecisionResponse(
    val decision_record: DecisionRecord
)
