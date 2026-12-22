package com.stridewell.app.model

import com.stridewell.app.api.appJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PastPlanTest {

    private fun decode(json: String): PastPlansResponse = appJson.decodeFromString(json)

    @Test
    fun completedRace_decodesEveryField() {
        val plan = decode(
            """{"cycles":[{"cycle_id":"cyc_1","status":"completed","goal_type":"race","goal_label":"Lake Sammamish Half",
               "goal_race_date":"2026-12-13","goal_race_distance_m":21097.5,"start_date":"2026-10-05","end_date":"2026-12-13",
               "completed_at":"2026-12-13 18:00:00+00","outcome_label":"Finished in 1:36:12","race_result":"detected",
               "finish_time_s":5772,"goal_met":true,"recap_status":"ready","distance_m":502115,"runs":48}]}"""
        ).cycles.single()

        assertEquals(CycleStatus.completed, plan.status)
        assertEquals("Finished in 1:36:12", plan.outcome_label)
        assertEquals(502_115.0, plan.distance_m!!, 0.0)
        assertTrue(plan.hasRecap)
        assertFalse(plan.isRecapPending)
    }

    @Test
    fun endedGoalWithoutNumbers_decodes() {
        val plan = decode(
            """{"cycles":[{"cycle_id":"cyc_1","status":"ended_early","goal_type":"race","goal_label":"Seattle 10K",
               "outcome_label":"Ended early","race_result":null,"goal_met":null,"recap_status":"pending","distance_m":null,"runs":null}]}"""
        ).cycles.single()

        assertEquals(CycleStatus.ended_early, plan.status)
        assertTrue(plan.isRecapPending)
        assertNull(plan.distance_m)
    }

    @Test
    fun unknownValuesAndFields_doNotLoseTheList() {
        val plans = decode(
            """{"cycles":[{"cycle_id":"a","status":"archived","goal_type":"ultra","outcome_label":"Paused for now",
               "race_result":"disputed","recap_status":"rebuilding","new_field":{"x":1}},{"cycle_id":"b"}],"next":null}"""
        ).cycles

        assertEquals(listOf("a", "b"), plans.map { it.cycle_id })
        assertNull(plans[0].status)
        assertNull(plans[0].goal_type)
        assertNull(plans[0].race_result)
        assertEquals("Paused for now", plans[0].outcome_label)
        // A recap exists whatever state it is in.
        assertTrue(plans[0].hasRecap)
        assertFalse(plans[1].hasRecap)
    }

    @Test
    fun emptyList_decodes() {
        assertTrue(decode("""{"cycles":[]}""").cycles.isEmpty())
    }
}
