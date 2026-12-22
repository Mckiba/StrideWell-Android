package com.stridewell.app.model

import com.stridewell.app.api.appJson
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CycleRecapTest {

    private val statsJson = """
        {
          "goal": {
            "label": "Lake Sammamish Half", "goal_type": "race", "race_date": "2026-03-07",
            "distance_m": 21097.5, "goal_time_s": 6000, "race_result": "detected",
            "did_not_race_reason": null, "finish_time_s": 5772, "goal_met": true, "margin_s": 228,
            "avg_pace_s_per_km": 273.6, "goal_pace_s_per_km": 284.4,
            "splits": [{ "lap": 1, "distance_m": 1000, "duration_s": 275, "pace_s_per_km": 275 }],
            "negative_split": true
          },
          "period": { "start_date": "2025-12-29", "end_date": "2026-03-07", "weeks": 10 },
          "volume": {
            "total_distance_m": 466300, "plan_distance_m": 458985, "extra_distance_m": 7315,
            "total_time_s": 153998, "runs": 46, "elevation_gain_m": 2140,
            "weekly": [
              { "week_start": "2025-12-29", "distance_m": 33796, "plan_distance_m": 33796 },
              { "week_start": "2026-01-05", "distance_m": 39429, "plan_distance_m": 38000 }
            ],
            "biggest_week": { "week_start": "2026-01-05", "distance_m": 39429 }
          },
          "consistency": {
            "planned_sessions": 48, "completed_sessions": 44, "completion_rate": 0.9167,
            "longest_streak": 23, "weeks_on_target": 9
          },
          "long_runs": { "first_m": 9656, "longest_m": 19312 },
          "fitness": {
            "threshold_pace_start_s_per_km": 301, "threshold_pace_end_s_per_km": 280.5,
            "easy_pace_start_s_per_km": null, "easy_pace_end_s_per_km": 361
          },
          "adjustments": { "count": 3, "by_trigger": { "deviation": 2, "reflection": 1 } }
        }
    """

    private val narrativeJson = """
        {
          "headline": "Consistency got you to the line.",
          "summary": "You finished 44 of 48 workouts.",
          "went_well": ["Every long run done."],
          "to_work_on": ["Tempo days started too fast."],
          "carry_forward": ["Start tempo runs easy."],
          "next_step_suggestion": { "choice": "race", "reason": "Your fitness is fresh." }
        }
    """

    private fun recapJson(status: String, raceResult: String, stats: String, narrative: String) = """
        {
          "cycle_id": "cyc_1", "status": "$status", "goal_label": "Lake Sammamish Half",
          "goal_type": "race", "start_date": "2025-12-29", "end_date": "2026-03-07",
          "completed_at": "2026-03-07T18:00:00.000Z", "race_result": $raceResult,
          "did_not_race_reason": null, "headline": "You crushed it.",
          "message": "You finished in 1:36:12, 3:48 under your goal.",
          "stats": $stats, "narrative": $narrative, "seen_at": null, "dismissed_at": null
        }
    """

    @Test
    fun readyRecap_decodesStatsAndNarrative() {
        val recap = appJson.decodeFromString<CycleRecap>(recapJson("ready", "\"detected\"", statsJson, narrativeJson))

        assertEquals(RecapStatus.ready, recap.status)
        assertEquals(CycleGoalType.race, recap.goal_type)
        assertEquals(RaceResult.detected, recap.race_result)
        val stats = requireNotNull(recap.stats)
        assertEquals(5772, stats.goal.finish_time_s)
        assertEquals(228, stats.goal.margin_s)
        assertEquals(1, stats.goal.splits.size)
        assertEquals(10, stats.period.weeks)
        assertEquals(458_985.0, stats.volume.plan_distance_m, 0.0)
        assertEquals(2, stats.volume.weekly.size)
        assertEquals("2026-01-05", stats.volume.biggest_week?.week_start)
        assertNull(stats.fitness.easy_pace_start_s_per_km)
        assertEquals(mapOf("deviation" to 2, "reflection" to 1), stats.adjustments.by_trigger)
        assertEquals("race", recap.narrative?.next_step_suggestion?.choice)
        assertEquals(listOf("Every long run done."), recap.narrative?.went_well)
    }

    @Test
    fun pendingRecap_withoutStatsOrNarrative_decodes() {
        val recap = appJson.decodeFromString<CycleRecap>(recapJson("pending", "\"pending\"", "null", "null"))

        assertEquals(RecapStatus.pending, recap.status)
        assertEquals(RaceResult.pending, recap.race_result)
        assertNull(recap.stats)
        assertNull(recap.narrative)
    }

    @Test
    fun nonRaceRecap_withNullRaceResult_decodes() {
        val recap = appJson.decodeFromString<CycleRecap>(recapJson("failed", "null", "null", "null"))

        assertEquals(RecapStatus.failed, recap.status)
        assertNull(recap.race_result)
    }

    @Test
    fun completionRecapStatus_decodesAsEnum() {
        val completion = appJson.decodeFromString<GoalCompletion>(
            """{ "cycle_id": "cyc_1", "recap_status": "ready", "race_result": "manual", "dismissed": true }"""
        )
        assertEquals(RecapStatus.ready, completion.recap_status)
        assertEquals(true, completion.dismissed)
    }

    @Test
    fun raceResultRequest_sendsExactlyOneField() {
        assertEquals("""{"run_id":"run_1"}""", appJson.encodeToString(RaceResultRequest.linkedRun("run_1")))
        assertEquals("""{"finish_time_s":5772}""", appJson.encodeToString(RaceResultRequest.finishTime(5772)))
        assertEquals(
            """{"did_not_race":"dnf"}""",
            appJson.encodeToString(RaceResultRequest.didNotRace(DidNotRaceReason.dnf))
        )
    }

    @Test
    fun raceResultResponse_decodes() {
        val response = appJson.decodeFromString<RaceResultResponse>(
            """
            {
              "cycle_id": "cyc_1", "race_result": "did_not_race", "did_not_race_reason": "postponed",
              "finish_time_s": null, "goal_met": null, "recap_status": "pending",
              "headline": "Race postponed.", "message": "Your training block is done."
            }
            """
        )
        assertEquals(RaceResult.did_not_race, response.race_result)
        assertEquals(DidNotRaceReason.postponed, response.did_not_race_reason)
        assertEquals(RecapStatus.pending, response.recap_status)
        assertTrue(response.finish_time_s == null)
    }

    @Test
    fun endedGoal_decodesItsStatus_andUnknownStatusesAreIgnored() {
        fun status(value: String): CycleStatus? =
            appJson.decodeFromString<CycleRecap>("""{"cycle_id":"cyc_1","status":"ready","cycle_status":$value}""").cycle_status

        assertEquals(CycleStatus.ended_early, status("\"ended_early\""))
        assertEquals(CycleStatus.completed, status("\"completed\""))
        assertNull(status("\"some_future_status\""))
        assertNull(status("null"))
    }
}
