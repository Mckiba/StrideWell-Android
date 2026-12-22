package com.stridewell.app.data

import com.stridewell.app.api.ApiResult
import com.stridewell.app.api.CyclesApi
import com.stridewell.app.model.ConfirmNextPlanRequest
import com.stridewell.app.model.ConfirmNextPlanResponse
import com.stridewell.app.model.EndGoalResponse
import com.stridewell.app.model.GoalSummary
import com.stridewell.app.model.NextPlanChoiceResponse
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.model.NextPlanStatusResponse
import com.stridewell.app.model.PlanVersionResponse
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import retrofit2.Response

/** What the "What's next" and "Your goal" flow reads and records. */
interface NextPlanSource {
    val goalSummary: StateFlow<GoalSummary?>
    /** Emits once a new plan is in place, after confirming one or ending a goal. */
    val planReplaced: Flow<Unit>
    suspend fun refreshGoalSummary()
    suspend fun choose(request: NextPlanRequest): ApiResult<NextPlanChoiceResponse>
    suspend fun status(): ApiResult<NextPlanStatusResponse>
    suspend fun planVersion(planVersionId: String): ApiResult<PlanVersionResponse>
    suspend fun confirm(planVersionId: String): ApiResult<ConfirmNextPlanResponse>
    /** Brings today, the weeks and goal-summary up to date after [planVersionId] became the plan. */
    suspend fun reloadPlan(planVersionId: String)
    /** Ends the active goal and brings the plan state up to date with the easy running plan. */
    suspend fun endGoal(cycleId: String): ApiResult<EndGoalResponse>
}

/** The next goal, or a change to the current one: choose, build, reveal and confirm. */
@Singleton
class NextPlanRepository @Inject constructor(
    private val cyclesApi: CyclesApi,
    private val planRepository: PlanRepository
) : NextPlanSource {

    override val goalSummary: StateFlow<GoalSummary?> = planRepository.goalSummary

    override val planReplaced: Flow<Unit> = planRepository.planReplaced

    override suspend fun refreshGoalSummary() = planRepository.refreshGoalSummary()

    override suspend fun choose(request: NextPlanRequest): ApiResult<NextPlanChoiceResponse> =
        safeCall { cyclesApi.chooseNext(request) }

    override suspend fun status(): ApiResult<NextPlanStatusResponse> =
        safeCall { cyclesApi.nextStatus() }

    /** The first week, as the onboarding reveal shows it. */
    override suspend fun planVersion(planVersionId: String): ApiResult<PlanVersionResponse> =
        planRepository.version(planVersionId, weeks = 1)

    /** Makes the ready plan the athlete's plan, then reloads the plan and goal-summary state. */
    override suspend fun confirm(planVersionId: String): ApiResult<ConfirmNextPlanResponse> {
        val result = safeCall { cyclesApi.confirmNext(ConfirmNextPlanRequest(planVersionId)) }
        if (result is ApiResult.Success) reloadPlan(result.data.plan_version_id ?: planVersionId)
        return result
    }

    override suspend fun reloadPlan(planVersionId: String) = planRepository.reloadForNewPlan(planVersionId)

    override suspend fun endGoal(cycleId: String): ApiResult<EndGoalResponse> {
        val result = safeCall { cyclesApi.endGoal(cycleId) }
        if (result is ApiResult.Success) planRepository.reloadForNewPlan(result.data.plan_version_id)
        return result
    }

    private suspend fun <T> safeCall(call: suspend () -> Response<T>): ApiResult<T> {
        return try {
            val response = call()
            if (response.isSuccessful) {
                val body = response.body()
                if (body != null) ApiResult.Success(body) else ApiResult.Error(response.code(), "Empty response body")
            } else {
                ApiResult.Error(response.code(), response.errorMessage())
            }
        } catch (e: IOException) {
            ApiResult.Error(0, "No internet connection. Please check your network.")
        } catch (e: Exception) {
            ApiResult.Error(-1, e.message ?: "Unknown error")
        }
    }

    private fun Response<*>.errorMessage(): String {
        val body = errorBody()?.string()
        val match = body?.let { Regex(""""(?:message|err|error)"\s*:\s*"([^"]+)"""").find(it) }
        return match?.groupValues?.get(1) ?: body?.takeIf { it.isNotBlank() } ?: message()
    }
}
