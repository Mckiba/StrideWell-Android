package com.stridewell.app.data

import com.stridewell.app.api.ApiResult
import com.stridewell.app.api.CyclesApi
import com.stridewell.app.api.RunsApi
import com.stridewell.app.model.CycleRecap
import com.stridewell.app.model.PastPlan
import com.stridewell.app.model.RaceResultRequest
import com.stridewell.app.model.RaceResultResponse
import com.stridewell.app.model.RecentRunsResponse
import com.stridewell.app.model.Run
import com.stridewell.app.util.DateUtils
import java.io.IOException
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import retrofit2.Response

/** What the goal recap screen reads and records. */
interface RecapSource {
    suspend fun recap(cycleId: String): ApiResult<CycleRecap>
    suspend fun markSeen(cycleId: String): ApiResult<Unit>
    suspend fun recordRaceResult(cycleId: String, request: RaceResultRequest): ApiResult<RaceResultResponse>
    suspend fun raceRunCandidates(raceDate: String?): ApiResult<List<Run>>
}

/** The past plans to list, and whether they come from the copy saved on this device. */
data class PastPlans(val plans: List<PastPlan>, val fromCache: Boolean = false)

/** What the past plans list reads. */
interface PastPlansSource {
    /** Falls back to the saved list when offline. */
    suspend fun pastPlans(): ApiResult<PastPlans>
}

/** Past plans, goal recap, race result and widget lifetime for a completed training cycle. */
@Singleton
class RecapRepository @Inject constructor(
    private val cyclesApi: CyclesApi,
    private val runsApi: RunsApi,
    private val planRepository: PlanRepository
) : RecapSource, PastPlansSource {

    companion object {
        /** Days either side of race day whose runs are offered first when linking a run. */
        const val RACE_WINDOW_DAYS = 3
        private const val CANDIDATE_LIMIT = 20
    }

    override suspend fun pastPlans(): ApiResult<PastPlans> =
        when (val result = safeCall { cyclesApi.pastPlans() }) {
            is ApiResult.Success -> {
                planRepository.savePastPlans(result.data.cycles)
                ApiResult.Success(PastPlans(result.data.cycles))
            }
            is ApiResult.Error -> {
                val saved = if (result.status == 0) planRepository.savedPastPlans() else null
                saved?.let { ApiResult.Success(PastPlans(it, fromCache = true)) } ?: result
            }
        }

    override suspend fun recap(cycleId: String): ApiResult<CycleRecap> =
        safeCall { cyclesApi.recap(cycleId) }

    override suspend fun markSeen(cycleId: String): ApiResult<Unit> =
        safeCallUnit { cyclesApi.markRecapSeen(cycleId) }

    /** Hides the home widget straight away and restores it when the server refuses. */
    suspend fun dismiss(cycleId: String): ApiResult<Unit> {
        planRepository.setCompletionDismissed(cycleId, dismissed = true)
        val result = safeCallUnit { cyclesApi.dismissRecap(cycleId) }
        if (result is ApiResult.Error && result.status != 404) {
            planRepository.setCompletionDismissed(cycleId, dismissed = false)
        }
        return result
    }

    /**
     * Records the race result, then refreshes goal-summary so the home card and widget follow.
     * A 409 means the result was already recorded elsewhere, so goal-summary is refreshed then too.
     */
    override suspend fun recordRaceResult(cycleId: String, request: RaceResultRequest): ApiResult<RaceResultResponse> {
        val result = safeCall { cyclesApi.recordRaceResult(cycleId, request) }
        if (result is ApiResult.Success || (result as? ApiResult.Error)?.status == 409) {
            planRepository.refreshGoalSummary()
        }
        return result
    }

    /**
     * Runs to offer for "Link a run": the runs around [raceDate] and the most recent runs.
     * Fails only when both requests fail.
     */
    override suspend fun raceRunCandidates(raceDate: String?): ApiResult<List<Run>> = coroutineScope {
        val window = raceDate?.let(::raceWindow)
        val aroundRace = window?.let { (from, to) ->
            async { safeCall { runsApi.recent(limit = CANDIDATE_LIMIT, dateFrom = from, dateTo = to) } }
        }
        val recent = async { safeCall { runsApi.recent(limit = CANDIDATE_LIMIT) } }

        val results = listOfNotNull(aroundRace?.await(), recent.await())
        val runs = results.filterIsInstance<ApiResult.Success<RecentRunsResponse>>()
            .flatMap { it.data.runs }
        if (runs.isEmpty()) {
            results.filterIsInstance<ApiResult.Error>().firstOrNull()?.let { return@coroutineScope it }
        }
        ApiResult.Success(runs.distinctBy { it.id })
    }

    private fun raceWindow(raceDate: String): Pair<String, String>? {
        val date = DateUtils.parse(raceDate) ?: return null
        fun shifted(days: Int): String {
            val cal = Calendar.getInstance().apply {
                time = date
                add(Calendar.DAY_OF_MONTH, days)
            }
            return DateUtils.format(cal.time)
        }
        return shifted(-RACE_WINDOW_DAYS) to shifted(RACE_WINDOW_DAYS)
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

    private suspend fun safeCallUnit(call: suspend () -> Response<Unit>): ApiResult<Unit> {
        return try {
            val response = call()
            if (response.isSuccessful) {
                ApiResult.Success(Unit)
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
