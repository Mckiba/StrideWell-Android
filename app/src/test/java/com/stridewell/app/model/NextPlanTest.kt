package com.stridewell.app.model

import com.stridewell.app.api.appJson
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NextPlanTest {

    private fun status(json: String): NextPlanStatusResponse = appJson.decodeFromString(json)

    @Test
    fun sameRaceBody_hasTheFlagAndLeavesOutARemovedGoalTime() {
        assertEquals(
            """{"choice":"race","race_date":"2027-05-16","race_distance_m":42195.0,"goal_time_s":13500,"same_race":true}""",
            appJson.encodeToString(NextPlanRequest.sameRace("2027-05-16", 42_195.0, 13_500))
        )
        assertEquals(
            """{"choice":"race","race_date":"2027-05-02","race_distance_m":42195.0,"same_race":true}""",
            appJson.encodeToString(NextPlanRequest.sameRace("2027-05-02", 42_195.0))
        )
    }

    @Test
    fun differentRaceAndFitnessBodies_haveNoSameRaceFlag() {
        assertFalse("same_race" in appJson.encodeToString(NextPlanRequest.race("2027-05-16", 10_000.0, name = "City 10K")))
        assertEquals("""{"choice":"fitness"}""", appJson.encodeToString(NextPlanRequest.fitness()))
    }

    @Test
    fun status_readsTheRequestedRace() {
        val status = status(
            """{"status":"ready","request_id":"req_1","choice":"race","plan_version_id":"pv_2","cycle_id":"cyc_1",
               "created_at":"2026-12-21T10:00:00.000Z","same_race":true,"race_date":"2027-05-16",
               "race_distance_m":42195,"race_name":null,"goal_time_s":13500}"""
        )
        assertTrue(status.isSameRace)
        assertEquals("2027-05-16", status.race_date)
        assertEquals(13_500, status.goal_time_s)
        assertEquals(NextPlanRequest.sameRace("2027-05-16", 42_195.0, 13_500), status.asRequest())
    }

    @Test
    fun status_withoutRaceFieldsOrWithUnknownValues_decodes() {
        assertFalse(status("""{"status":"none"}""").isSameRace)
        val unknown = status("""{"status":"some_future_status","choice":"some_future_choice","same_race":null}""")
        assertEquals(NextPlanStatus.none, unknown.status)
        assertNull(unknown.choice)
        assertNull(unknown.asRequest())
    }

    @Test
    fun failedRequest_isRebuiltFromTheStatus() {
        fun failed(choice: NextChoice, race: NextPlanStatusResponse = NextPlanStatusResponse()) =
            race.copy(status = NextPlanStatus.failed, choice = choice).asRequest()

        assertEquals(NextPlanRequest.fitness(), failed(NextChoice.fitness))
        assertEquals(
            NextPlanRequest.race("2027-06-20", 21_097.0, 6_000, "Lakeside Half"),
            failed(
                NextChoice.race,
                NextPlanStatusResponse(
                    same_race = false, race_date = "2027-06-20", race_distance_m = 21_097.0,
                    race_name = "Lakeside Half", goal_time_s = 6_000
                )
            )
        )
        // Without its race there is nothing to send again.
        assertNull(failed(NextChoice.race))
    }

    @Test
    fun endedGoal_decodes() {
        val response: EndGoalResponse = appJson.decodeFromString(
            """{"cycle_id":"cyc_1","status":"ended_early","recovery_cycle_id":"cyc_2","plan_version_id":"pv_3"}"""
        )
        assertEquals(CycleStatus.ended_early, response.status)
        assertEquals("pv_3", response.plan_version_id)
    }
}
