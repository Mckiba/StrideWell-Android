package com.stridewell.app.ui.main.pastplans

import com.stridewell.app.model.CycleGoalType
import com.stridewell.app.model.CycleStatus
import com.stridewell.app.model.PastPlan
import com.stridewell.app.model.RaceResult
import com.stridewell.app.util.UnitSystem
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PastPlansPresentationTest {

    private val originalLocale = Locale.getDefault()

    private val half = PastPlan(
        cycle_id = "cyc_1",
        status = CycleStatus.completed,
        goal_type = CycleGoalType.race,
        goal_label = "Lake Sammamish Half",
        start_date = "2026-10-05",
        end_date = "2026-12-13",
        outcome_label = "Finished in 1:36:12",
        race_result = RaceResult.detected,
        goal_met = true,
        recap_status = "ready",
        distance_m = 502_115.0,
        runs = 48
    )

    @Before
    fun setUp() = Locale.setDefault(Locale.US)

    @After
    fun tearDown() = Locale.setDefault(originalLocale)

    private fun row(plan: PastPlan, unit: UnitSystem = UnitSystem.IMPERIAL) = pastPlanRow(plan, unit)

    @Test
    fun metGoal_hasEveryLine() {
        assertEquals(
            PastPlanRow(
                cycleId = "cyc_1",
                title = "Lake Sammamish Half",
                dates = "Oct 5 - Dec 13, 2026",
                outcome = "Finished in 1:36:12, goal met",
                needsResult = false,
                totals = "312 mi, 48 runs",
                opensRecap = true
            ),
            row(half)
        )
    }

    @Test
    fun outcome_saysGoalMetOnlyWhenItWas() {
        assertEquals("Finished in 1:36:12", row(half.copy(goal_met = false)).outcome)
        assertEquals("Finished in 1:36:12", row(half.copy(goal_met = null)).outcome)
        assertEquals("Goal met", row(half.copy(outcome_label = null)).outcome)
    }

    @Test
    fun needsResult_onlyWhileItIsMissingAndThereIsARecap() {
        assertFalse(row(half).needsResult)
        assertFalse(row(half.copy(goal_met = null, race_result = RaceResult.did_not_race)).needsResult)
        val pending = half.copy(goal_met = null, race_result = RaceResult.pending)
        assertTrue(row(pending).needsResult)
        assertFalse(row(pending.copy(recap_status = null)).needsResult)
    }

    @Test
    fun totals_followTheUnitsAndTheRecap() {
        assertEquals("502 km, 48 runs", row(half, UnitSystem.METRIC).totals)
        assertEquals("3.1 mi, 1 run", row(half.copy(distance_m = 5_000.0, runs = 1)).totals)

        val counting = half.copy(distance_m = null, runs = null, recap_status = "pending")
        assertEquals("Adding up your miles", row(counting).totals)
        assertEquals("Adding up your kilometers", row(counting, UnitSystem.METRIC).totals)
        assertNull(row(counting.copy(recap_status = "failed")).totals)
        assertNull(row(counting.copy(recap_status = null)).totals)
    }

    @Test
    fun recap_opensWheneverThereIsOne() {
        assertTrue(row(half.copy(recap_status = "pending")).opensRecap)
        assertTrue(row(half.copy(recap_status = "some_future_status")).opensRecap)
        assertFalse(row(half.copy(recap_status = null)).opensRecap)
    }

    @Test
    fun unknownOutcomesAreShownAsTheyAre_andMissingFieldsLeftOut() {
        assertEquals("Paused for now", row(half.copy(outcome_label = "Paused for now", goal_met = null)).outcome)
        val bare = row(PastPlan(cycle_id = "x", goal_type = CycleGoalType.fitness))
        assertEquals("Fitness", bare.title)
        assertNull(bare.dates)
        assertNull(bare.outcome)
        assertNull(bare.totals)
    }
}
