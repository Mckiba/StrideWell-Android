package com.stridewell.app.ui.main.nextplan

import com.stridewell.app.api.ApiResult
import com.stridewell.app.data.NextPlanSource
import com.stridewell.app.data.RecapSource
import com.stridewell.app.model.ConfirmNextPlanResponse
import com.stridewell.app.model.CycleKind
import com.stridewell.app.model.CycleRecap
import com.stridewell.app.model.CycleStatus
import com.stridewell.app.model.EndGoalResponse
import com.stridewell.app.model.GoalCompletion
import com.stridewell.app.model.GoalSummary
import com.stridewell.app.model.NextChoice
import com.stridewell.app.model.NextPlanChoiceResponse
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.model.NextPlanStatus
import com.stridewell.app.model.NextPlanStatusResponse
import com.stridewell.app.model.PlanSource
import com.stridewell.app.model.PlanVersionResponse
import com.stridewell.app.model.RaceResultRequest
import com.stridewell.app.model.RaceResultResponse
import com.stridewell.app.model.RecapStatus
import com.stridewell.app.model.Run
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** Goal-summary while recovering after [cycleId]. */
internal fun recoveringSummary(cycleId: String = "cyc_1") = goalSummary(
    cycleId = cycleId,
    kind = CycleKind.recovery,
    completion = GoalCompletion(cycle_id = cycleId, recap_status = RecapStatus.ready)
)

/** Goal-summary once a new goal is active. */
internal fun activeGoalSummary(cycleId: String = "cyc_2") = goalSummary(cycleId = cycleId, kind = CycleKind.goal)

/** Week 6 of 12 for a marathon on 2 May 2027. */
internal fun raceGoalSummary() = previewRaceGoal

/** Recovery after a goal was ended early: its own cycle, with no completed goal behind it. */
internal fun recoveringAfterEndedGoal() = goalSummary(cycleId = "cyc_easy", kind = CycleKind.recovery)
    .copy(cycle_status = CycleStatus.active, goal_label = "Easy maintenance")

private fun goalSummary(cycleId: String, kind: CycleKind, completion: GoalCompletion? = null) = GoalSummary(
    goal_type = "race",
    plan_start_date = "2026-10-01",
    horizon_days = 70,
    weeks_elapsed = 10,
    weeks_remaining = 0,
    runs_completed = 38,
    runs_planned_to_date = 41,
    distance_completed_m = 458_985.0,
    cycle_id = cycleId,
    cycle_kind = kind,
    cycle_status = if (kind == CycleKind.goal) CycleStatus.active else CycleStatus.completed,
    completion = completion
)

internal fun planVersion(id: String) = PlanVersionResponse(
    plan_version_id = id,
    source = PlanSource.architect,
    start_date = "2026-12-22",
    horizon_days = 56,
    weeks = emptyList()
)

internal fun status(
    status: NextPlanStatus,
    planVersionId: String? = null,
    requestId: String = "req_1",
    choice: NextChoice = NextChoice.fitness
) = NextPlanStatusResponse(
    status = status,
    request_id = requestId,
    choice = choice,
    plan_version_id = planVersionId,
    cycle_id = "cyc_next"
)

internal fun started(choice: NextChoice = NextChoice.fitness, requestId: String = "req_1") =
    ApiResult.Success(NextPlanChoiceResponse(choice = choice, request_id = requestId, status = "building"))

internal class FakeNextPlanSource(summary: GoalSummary? = null) : NextPlanSource {

    override val goalSummary = MutableStateFlow(summary)

    /** Applied by the next refresh when set. */
    var summaryOnRefresh: GoalSummary? = null
    var refreshCalls = 0

    val chooseRequests = mutableListOf<NextPlanRequest>()
    val chooseReplies = ArrayDeque<ApiResult<NextPlanChoiceResponse>>()

    /** Replies in order; the last one repeats. */
    val statusReplies = ArrayDeque<ApiResult<NextPlanStatusResponse>>()
    private var lastStatus: ApiResult<NextPlanStatusResponse> = ApiResult.Success(NextPlanStatusResponse())
    var statusCalls = 0

    val versionRequests = mutableListOf<String>()
    val versionReplies = ArrayDeque<ApiResult<PlanVersionResponse>>()

    val confirmRequests = mutableListOf<String>()
    var confirmReply: ApiResult<ConfirmNextPlanResponse> =
        ApiResult.Success(ConfirmNextPlanResponse(status = "confirmed", cycle_id = "cyc_next"))

    val reloads = mutableListOf<String>()

    val endRequests = mutableListOf<String>()
    var endReply: ApiResult<EndGoalResponse> =
        ApiResult.Success(EndGoalResponse(status = CycleStatus.ended_early, plan_version_id = "pv_easy"))

    override val planReplaced = MutableSharedFlow<Unit>()

    override suspend fun endGoal(cycleId: String): ApiResult<EndGoalResponse> {
        endRequests += cycleId
        if (endReply is ApiResult.Success) goalSummary.value = recoveringAfterEndedGoal()
        return endReply
    }

    override suspend fun refreshGoalSummary() {
        refreshCalls++
        summaryOnRefresh?.let { goalSummary.value = it }
    }

    override suspend fun choose(request: NextPlanRequest): ApiResult<NextPlanChoiceResponse> {
        chooseRequests += request
        return checkNotNull(chooseReplies.removeFirstOrNull()) { "Unexpected choice ${request.choice}" }
    }

    override suspend fun status(): ApiResult<NextPlanStatusResponse> {
        statusCalls++
        statusReplies.removeFirstOrNull()?.let { lastStatus = it }
        return lastStatus
    }

    override suspend fun planVersion(planVersionId: String): ApiResult<PlanVersionResponse> {
        versionRequests += planVersionId
        return versionReplies.removeFirstOrNull()
            ?: ApiResult.Success(com.stridewell.app.ui.main.nextplan.planVersion(planVersionId))
    }

    override suspend fun confirm(planVersionId: String): ApiResult<ConfirmNextPlanResponse> {
        confirmRequests += planVersionId
        val reply = confirmReply
        if (reply is ApiResult.Success) reloadPlan(planVersionId)
        return reply
    }

    override suspend fun reloadPlan(planVersionId: String) {
        reloads += planVersionId
        goalSummary.value = activeGoalSummary()
    }
}

/** Serves one recap, or 404 without one. */
internal class StubRecapSource(var recap: CycleRecap? = null) : RecapSource {
    var recapCalls = 0

    override suspend fun recap(cycleId: String): ApiResult<CycleRecap> {
        recapCalls++
        return recap?.let { ApiResult.Success(it) } ?: ApiResult.Error(404, "Recap not found")
    }

    override suspend fun markSeen(cycleId: String): ApiResult<Unit> = ApiResult.Success(Unit)

    override suspend fun recordRaceResult(cycleId: String, request: RaceResultRequest): ApiResult<RaceResultResponse> =
        ApiResult.Error(500, "not used")

    override suspend fun raceRunCandidates(raceDate: String?): ApiResult<List<Run>> = ApiResult.Success(emptyList())
}
