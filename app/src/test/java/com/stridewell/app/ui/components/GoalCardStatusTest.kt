package com.stridewell.app.ui.components

import com.stridewell.app.model.GoalCompletion
import com.stridewell.app.model.GoalSummary
import com.stridewell.app.model.RaceResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GoalCardStatusTest {

    private fun summary(
        goalType: String = "race",
        daysUntilEnd: Int? = null,
        isFinalWeek: Boolean? = null,
        completion: GoalCompletion? = null
    ) = GoalSummary(
        goal_type = goalType,
        plan_start_date = "2025-12-28",
        horizon_days = 70,
        weeks_elapsed = 9,
        weeks_remaining = 1,
        runs_completed = 34,
        runs_planned_to_date = 36,
        distance_completed_m = 438_000.0,
        days_until_end = daysUntilEnd,
        is_final_week = isFinalWeek,
        completion = completion
    )

    private fun completed(result: RaceResult?, finishTimeS: Int? = null) =
        summary(completion = GoalCompletion(race_result = result, finish_time_s = finishTimeS)).cardStatus()

    @Test
    fun activeGoal_hasNoStatus() {
        assertNull(summary().cardStatus())
        assertNull(summary(daysUntilEnd = 7, isFinalWeek = false).cardStatus())
    }

    @Test
    fun raceFinalWeek_countsDownToRaceDay() {
        fun status(days: Int) = summary(daysUntilEnd = days, isFinalWeek = true).cardStatus()
        assertEquals(GoalCardStatus("Race week", "6 days"), status(6))
        assertEquals(GoalCardStatus("Race week", "1 day"), status(1))
        assertEquals(GoalCardStatus("Race week", "Race day"), status(0))
    }

    @Test
    fun nonRaceFinalWeek_countsDownToLastDay() {
        fun status(days: Int) = summary("fitness", daysUntilEnd = days, isFinalWeek = true).cardStatus()
        assertEquals(GoalCardStatus("Final week", "6 days"), status(6))
        assertEquals(GoalCardStatus("Final week", "1 day"), status(1))
        assertEquals(GoalCardStatus("Final week", "Last day"), status(0))
    }

    @Test
    fun finalResult_showsFinishTime() {
        val expected = GoalCardStatus("Complete", "Finish Time: 1:36:12")
        assertEquals(expected, completed(RaceResult.detected, 5_772))
        assertEquals(expected, completed(RaceResult.manual, 5_772))
        assertEquals(GoalCardStatus("Complete", "Finish Time: 45:10"), completed(RaceResult.detected, 2_710))
        assertEquals(GoalCardStatus("Complete", "Finish Time: --"), completed(RaceResult.manual))
    }

    @Test
    fun pendingResult_hasNoFinishTimeYet() {
        assertEquals(
            GoalCardStatus("Result pending", "Finish Time: --", highlighted = false),
            completed(RaceResult.pending)
        )
    }

    @Test
    fun completionWithoutARace_showsOnlyThePill() {
        assertEquals(GoalCardStatus("Complete"), completed(null))
        assertEquals(GoalCardStatus("Complete"), completed(RaceResult.did_not_race))
    }

    @Test
    fun completion_takesPrecedenceOverFinalWeek() {
        val status = summary(
            daysUntilEnd = 0,
            isFinalWeek = true,
            completion = GoalCompletion(race_result = RaceResult.pending)
        ).cardStatus()
        assertEquals("Result pending", status?.label)
    }
}
