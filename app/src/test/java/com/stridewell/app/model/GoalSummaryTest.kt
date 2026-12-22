package com.stridewell.app.model

import com.stridewell.app.api.appJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalSummaryTest {

    private val baseFields = """
        "goal_type": "race",
        "goal_race_date": "2026-03-07",
        "goal_race_distance_m": 21097.5,
        "goal_race_distance_label": "Half marathon",
        "plan_start_date": "2025-12-28",
        "horizon_days": 70,
        "weeks_elapsed": 10,
        "weeks_remaining": 0,
        "runs_completed": 38,
        "runs_planned_to_date": 41,
        "distance_completed_m": 458985.0
    """

    private fun decode(extraFields: String = ""): GoalSummary =
        appJson.decodeFromString("{$baseFields$extraFields}")

    @Test
    fun responseWithoutCycleFields_decodes() {
        val summary = decode()
        assertNull(summary.cycle_id)
        assertNull(summary.is_final_week)
        assertNull(summary.completion)
        assertEquals("Half marathon", summary.goalName())
    }

    @Test
    fun responseWithNullCycleFields_decodes() {
        val summary = decode(
            """,
            "cycle_id": null, "cycle_kind": null, "cycle_status": null, "cycle_goal_type": null,
            "goal_label": null, "goal_time_s": null, "end_date": null, "days_until_end": null,
            "is_final_week": false, "completion": null
            """
        )
        assertNull(summary.cycle_kind)
        assertNull(summary.completion)
        assertEquals("Half marathon", summary.goalName())
    }

    @Test
    fun completedCycle_decodesEveryField() {
        val summary = decode(
            """,
            "cycle_id": "cyc_1", "cycle_kind": "recovery", "cycle_status": "completed",
            "cycle_goal_type": "race", "goal_label": "Lake Sammamish Half", "goal_time_s": 6000,
            "end_date": "2026-03-07", "days_until_end": 0, "is_final_week": false,
            "completion": {
              "cycle_id": "cyc_1", "completed_at": "2026-03-07 18:00:00+00", "recap_status": null,
              "race_result": "detected", "finish_time_s": 5772, "goal_met": true,
              "headline": "You crushed it.",
              "message": "You finished in 1:36:12, 3:48 under your goal.",
              "distance_m": 458985.0, "dismissed": false
            }
            """
        )
        assertEquals(CycleKind.recovery, summary.cycle_kind)
        assertEquals(CycleStatus.completed, summary.cycle_status)
        assertEquals(CycleGoalType.race, summary.cycle_goal_type)
        assertEquals("Lake Sammamish Half", summary.goalName())
        assertEquals(
            GoalCompletion(
                cycle_id = "cyc_1",
                completed_at = "2026-03-07 18:00:00+00",
                recap_status = null,
                race_result = RaceResult.detected,
                finish_time_s = 5772,
                goal_met = true,
                headline = "You crushed it.",
                message = "You finished in 1:36:12, 3:48 under your goal.",
                distance_m = 458985.0,
                dismissed = false
            ),
            summary.completion
        )
    }

    @Test
    fun unrecognizedCycleValues_decodeToNull() {
        val summary = decode(
            """, "cycle_kind": "taper", "cycle_status": "paused", "completion": {"race_result": "dnf"}"""
        )
        assertNull(summary.cycle_kind)
        assertNull(summary.cycle_status)
        assertEquals(GoalCompletion(), summary.completion)
    }

    // MARK: - Goal card opens the recap

    private fun withCompletion(completion: String): GoalSummary = decode(
        """, "cycle_id": "cyc_1", "cycle_status": "completed", "is_final_week": false, "completion": $completion"""
    )

    @Test
    fun goalCard_opensADismissedReadyRecap() {
        val summary = withCompletion("""{ "cycle_id": "cyc_1", "recap_status": "ready", "dismissed": true }""")
        assertEquals("cyc_1", summary.recapCompletion()?.cycle_id)
        assertNull(summary.visibleCompletion())
    }

    @Test
    fun goalCard_opensARecapAwaitingTheRaceResult() {
        val summary = withCompletion(
            """{ "cycle_id": "cyc_1", "recap_status": "pending", "race_result": "pending", "dismissed": false }"""
        )
        assertEquals("cyc_1", summary.recapCompletion()?.cycle_id)
    }

    @Test
    fun goalCard_staysInertWithoutARecap() {
        assertNull(withCompletion("""{ "cycle_id": "cyc_1", "recap_status": null }""").recapCompletion())
        assertNull(withCompletion("""{ "recap_status": "ready" }""").recapCompletion())
    }

    @Test
    fun goalCard_staysInertDuringTheFinalWeek() {
        val summary = decode(""", "cycle_id": "cyc_1", "cycle_status": "active", "is_final_week": true, "completion": null""")
        assertTrue(summary.is_final_week == true)
        assertNull(summary.recapCompletion())
    }

    @Test
    fun recoveringFrom_isTheCompletedGoalOnly() {
        val completed = decode(""", "cycle_id": "cyc_1", "cycle_kind": "recovery", "cycle_status": "completed" """)
        assertEquals("cyc_1", completed.recoveringFromCycleId())

        // After a goal is ended early, the summary describes the recovery cycle itself.
        val ended = decode(""", "cycle_id": "cyc_2", "cycle_kind": "recovery", "cycle_status": "active", "completion": null """)
        assertTrue(ended.isRecovering)
        assertNull(ended.recoveringFromCycleId())
    }

    @Test
    fun currentWeekNumber_countsFromOneAndStopsAtTheLastWeek() {
        fun week(elapsed: Int) = decode().copy(weeks_elapsed = elapsed).currentWeekNumber()
        assertEquals(1, week(0))
        assertEquals(6, week(5))
        assertEquals(10, week(10))
    }
}
