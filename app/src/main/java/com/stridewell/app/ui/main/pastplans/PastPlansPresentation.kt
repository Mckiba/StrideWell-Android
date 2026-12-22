package com.stridewell.app.ui.main.pastplans

import com.stridewell.app.model.PastPlan
import com.stridewell.app.model.RaceResult
import com.stridewell.app.model.hasRecap
import com.stridewell.app.model.isRecapPending
import com.stridewell.app.ui.main.recap.goalTitle
import com.stridewell.app.util.DateUtils
import com.stridewell.app.util.FormatUtils
import com.stridewell.app.util.UnitSystem

// Display rules for the past plans list. Pure, unit tested.

data class PastPlanRow(
    val cycleId: String,
    val title: String,
    /** "Oct 5 - Dec 13, 2026" */
    val dates: String?,
    /** The server's words for how it went: "Finished in 1:36:12, goal met" */
    val outcome: String?,
    /** The race result is missing. It is added on the recap. */
    val needsResult: Boolean,
    /** "312 mi, 48 runs" */
    val totals: String?,
    val opensRecap: Boolean
)

fun pastPlanRow(plan: PastPlan, unitSystem: UnitSystem) = PastPlanRow(
    cycleId = plan.cycle_id,
    title = goalTitle(plan.goal_label, plan.goal_type),
    dates = DateUtils.dayRange(plan.start_date, plan.end_date),
    outcome = outcome(plan),
    needsResult = plan.race_result == RaceResult.pending && plan.hasRecap,
    totals = totals(plan, unitSystem),
    opensRecap = plan.hasRecap
)

private fun outcome(plan: PastPlan): String? {
    val label = plan.outcome_label?.takeIf { it.isNotBlank() }
    return when {
        plan.goal_met != true -> label
        label == null -> "Goal met"
        else -> "$label, goal met"
    }
}

private fun totals(plan: PastPlan, unitSystem: UnitSystem): String? {
    val distance = plan.distance_m
    if (distance == null) {
        val unit = if (unitSystem == UnitSystem.IMPERIAL) "miles" else "kilometers"
        return "Adding up your $unit".takeIf { plan.isRecapPending }
    }
    val runs = plan.runs?.let { if (it == 1) "1 run" else "$it runs" }
    return listOfNotNull(FormatUtils.roundedDistance(distance, unitSystem), runs).joinToString(", ")
}
