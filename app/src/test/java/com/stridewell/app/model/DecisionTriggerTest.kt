package com.stridewell.app.model

import com.stridewell.app.api.appJson
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class DecisionTriggerTest {

    private fun response(trigger: String) = """
        {
          "decision_record": {
            "decision_id": "dec_1",
            "user_id": "user_1",
            "created_at": "2026-02-15T18:00:00.000Z",
            "trigger": $trigger,
            "from_plan_version_id": "pv_1",
            "to_plan_version_id": "pv_2",
            "diff_summary": ["Moved the long run to Sunday"],
            "rationale_bullets": ["You asked for a lighter Saturday"],
            "signals_used": null,
            "guardrails_applied": null
          }
        }
    """

    private fun decode(trigger: String): DecisionRecord =
        appJson.decodeFromString<LatestDecisionResponse>(response(trigger)).decision_record

    @Test
    fun everyServerTrigger_decodesToItsOwnValue() {
        val serverTriggers = listOf(
            "new_activity", "missed_workout", "reflection_submitted", "user_requested_recalc",
            "fatigue_flag", "injury_flag", "fitness_profile_updated", "onboarding",
            "block_review_drift", "block_review_replan", "modified_workout",
            "cycle_completed", "maintenance_extended",
            "next_goal", "goal_updated", "goal_ended"
        )
        serverTriggers.forEach { trigger ->
            assertEquals(trigger, decode("\"$trigger\"").trigger.name)
        }
    }

    @Test
    fun unrecognizedTrigger_fallsBackAndKeepsTheDecision() {
        val record = decode("\"some_future_trigger\"")
        assertEquals(DecisionTrigger.unknown, record.trigger)
        assertEquals("pv_2", record.to_plan_version_id)
        assertEquals(listOf("Moved the long run to Sunday"), record.diff_summary)
    }

    @Test
    fun nullTrigger_fallsBack() {
        assertEquals(DecisionTrigger.unknown, decode("null").trigger)
    }

    /** The decision is passed between screens as JSON written and read with the default [Json]. */
    @Test
    fun unrecognizedTrigger_survivesTheNavigationRoundTrip() {
        val record = decode("\"some_future_trigger\"")
        val encoded = Json.encodeToString(DecisionRecord.serializer(), record)
        assertEquals(record, Json.decodeFromString(DecisionRecord.serializer(), encoded))
    }
}
