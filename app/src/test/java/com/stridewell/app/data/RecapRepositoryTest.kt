package com.stridewell.app.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.stridewell.app.api.ApiResult
import com.stridewell.app.api.CyclesApi
import com.stridewell.app.api.PlanApi
import com.stridewell.app.api.RunsApi
import com.stridewell.app.api.appJson
import com.stridewell.app.model.RaceResultRequest
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit

/** Home reads goal-summary, so recording a race result must leave it current. */
class RecapRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var dataDir: File
    private val dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var planRepository: PlanRepository
    private lateinit var repository: RecapRepository

    private val goalSummaryJson = """
        {
          "goal_type": "race", "goal_race_date": "2026-03-07", "plan_start_date": "2025-12-28",
          "horizon_days": 70, "weeks_elapsed": 10, "weeks_remaining": 0, "runs_completed": 38,
          "runs_planned_to_date": 41, "distance_completed_m": 458985.0, "cycle_id": "cyc_1",
          "completion": { "cycle_id": "cyc_1", "recap_status": "pending", "race_result": "manual", "finish_time_s": 5900 }
        }
    """

    private val raceResultJson = """
        {
          "cycle_id": "cyc_1", "race_result": "manual", "did_not_race_reason": null, "finish_time_s": 5900,
          "goal_met": true, "recap_status": "pending", "headline": "You crushed it.", "message": "You finished in 1:38:20."
        }
    """

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        dataDir = Files.createTempDirectory("recap-repository").toFile()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(OkHttpClient())
            .addConverterFactory(appJson.asConverterFactory("application/json".toMediaType()))
            .build()
        val dataStore = PreferenceDataStoreFactory.create(scope = dataStoreScope) {
            File(dataDir, "plan.preferences_pb")
        }
        planRepository = PlanRepository(retrofit.create(PlanApi::class.java), dataStore)
        repository = RecapRepository(
            cyclesApi = retrofit.create(CyclesApi::class.java),
            runsApi = retrofit.create(RunsApi::class.java),
            planRepository = planRepository
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        dataStoreScope.cancel()
        dataDir.deleteRecursively()
    }

    /** The next request's path, or null when none arrives. */
    private fun nextPath(): String? = server.takeRequest(5, TimeUnit.SECONDS)?.path

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Test
    fun recordedResult_refreshesGoalSummary() = runBlocking {
        server.enqueue(json(raceResultJson))
        server.enqueue(json(goalSummaryJson))

        val result = repository.recordRaceResult("cyc_1", RaceResultRequest.finishTime(5_900))

        assertEquals(5_900, (result as ApiResult.Success).data.finish_time_s)
        assertEquals("/cycles/cyc_1/race-result", nextPath())
        assertEquals("/plan/goal-summary", nextPath())
        assertEquals(5_900, planRepository.goalSummary.value?.completion?.finish_time_s)
    }

    @Test
    fun alreadyRecordedResult_refreshesGoalSummary() = runBlocking {
        server.enqueue(json("""{"error":"Race result already recorded"}""", code = 409))
        server.enqueue(json(goalSummaryJson))

        val result = repository.recordRaceResult("cyc_1", RaceResultRequest.finishTime(5_900))

        assertEquals(409, (result as ApiResult.Error).status)
        assertEquals("/cycles/cyc_1/race-result", nextPath())
        assertEquals("/plan/goal-summary", nextPath())
        assertEquals(5_900, planRepository.goalSummary.value?.completion?.finish_time_s)
    }

    @Test
    fun rejectedResult_leavesGoalSummaryAlone() = runBlocking {
        server.enqueue(json("""{"error":"Send exactly one of run_id, finish_time_s or did_not_race"}""", code = 400))

        val result = repository.recordRaceResult("cyc_1", RaceResultRequest.finishTime(5_900))

        assertEquals(400, (result as ApiResult.Error).status)
        assertEquals(1, server.requestCount)
        assertNull(planRepository.goalSummary.value)
    }

    // MARK: - Past plans

    private val pastPlansJson = """{"cycles":[{"cycle_id":"cyc_1","outcome_label":"Block complete","recap_status":"ready"}]}"""

    @Test
    fun pastPlans_asksForFinishedGoals() = runBlocking {
        server.enqueue(json(pastPlansJson))
        val result = repository.pastPlans() as ApiResult.Success
        assertEquals("/cycles?status=completed", nextPath())
        assertEquals("cyc_1", result.data.plans.single().cycle_id)
        assertEquals(false, result.data.fromCache)
    }

    @Test
    fun pastPlans_offlineServesTheSavedListUntilSignOut() = runBlocking {
        server.enqueue(json(pastPlansJson))
        repository.pastPlans()
        server.shutdown()

        val offline = repository.pastPlans() as ApiResult.Success
        assertEquals("cyc_1", offline.data.plans.single().cycle_id)
        assertEquals(true, offline.data.fromCache)

        planRepository.reset()
        assertEquals(0, (repository.pastPlans() as ApiResult.Error).status)
    }

    @Test
    fun pastPlans_aServerErrorIsNotHiddenBehindTheSavedList() = runBlocking {
        server.enqueue(json(pastPlansJson))
        repository.pastPlans()
        server.enqueue(json("""{"error":"Internal error"}""", code = 500))
        assertEquals(ApiResult.Error(500, "Internal error"), repository.pastPlans())
    }
}
