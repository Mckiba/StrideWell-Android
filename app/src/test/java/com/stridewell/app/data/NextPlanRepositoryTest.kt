package com.stridewell.app.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.stridewell.app.api.ApiResult
import com.stridewell.app.api.CyclesApi
import com.stridewell.app.api.PlanApi
import com.stridewell.app.api.appJson
import com.stridewell.app.model.CycleKind
import com.stridewell.app.model.NextChoice
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.model.NextPlanStatus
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
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit

/** The server rejects unknown fields, and confirm must leave the app on the new plan. */
class NextPlanRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var dataDir: File
    private val dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var planRepository: PlanRepository
    private lateinit var repository: NextPlanRepository

    private val activeGoalJson = """
        {
          "goal_type": "race", "goal_race_date": "2027-04-10", "plan_start_date": "2026-12-22",
          "horizon_days": 110, "weeks_elapsed": 0, "weeks_remaining": 16, "runs_completed": 0,
          "runs_planned_to_date": 0, "distance_completed_m": 0.0, "cycle_id": "cyc_2", "cycle_kind": "goal",
          "cycle_status": "active"
        }
    """

    private fun weekJson(start: String) = """
        { "start_date": "$start", "end_date": "$start", "plan_version_id": "pv_new", "days": [] }
    """

    private val todayJson = """{ "date": "2026-12-22", "workout": { "type": "rest", "label": "Rest Day" } }"""

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        dataDir = Files.createTempDirectory("next-plan-repository").toFile()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(OkHttpClient())
            .addConverterFactory(appJson.asConverterFactory("application/json".toMediaType()))
            .build()
        val dataStore = PreferenceDataStoreFactory.create(scope = dataStoreScope) {
            File(dataDir, "plan.preferences_pb")
        }
        planRepository = PlanRepository(retrofit.create(PlanApi::class.java), dataStore)
        repository = NextPlanRepository(retrofit.create(CyclesApi::class.java), planRepository)
    }

    @After
    fun tearDown() {
        server.shutdown()
        dataStoreScope.cancel()
        dataDir.deleteRecursively()
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun takeRequest(): RecordedRequest = requireNotNull(server.takeRequest(5, TimeUnit.SECONDS))

    @Test
    fun maintain_sendsOnlyTheChoice() = runBlocking {
        server.enqueue(json("""{"choice":"maintain","status":"recorded"}"""))

        val result = repository.choose(NextPlanRequest.maintain())

        assertEquals(NextChoice.maintain, (result as ApiResult.Success).data.choice)
        val request = takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/cycles/next", request.path)
        assertEquals("""{"choice":"maintain"}""", request.body.readUtf8())
    }

    @Test
    fun race_sendsItsFieldsAndLeavesOutEmptyOnes() = runBlocking {
        server.enqueue(json("""{"choice":"race","request_id":"req_1","status":"building"}""", code = 202))

        val result = repository.choose(NextPlanRequest.race(date = "2027-04-10", distanceM = 21_097.0))

        assertEquals("req_1", (result as ApiResult.Success).data.request_id)
        assertEquals(
            """{"choice":"race","race_date":"2027-04-10","race_distance_m":21097.0}""",
            takeRequest().body.readUtf8()
        )
    }

    @Test
    fun conflict_carriesTheServerMessage() = runBlocking {
        server.enqueue(json("""{"error":"A plan is already being built"}""", code = 409))

        val result = repository.choose(NextPlanRequest.fitness())

        assertEquals(ApiResult.Error(409, "A plan is already being built"), result)
    }

    @Test
    fun status_readsNoneAndReady() = runBlocking {
        server.enqueue(json("""{"status":"none"}"""))
        server.enqueue(
            json(
                """{"request_id":"req_1","choice":"fitness","status":"ready","plan_version_id":"pv_1",
                   "cycle_id":"cyc_2","created_at":"2026-12-21T10:00:00Z"}"""
            )
        )

        assertEquals(NextPlanStatus.none, (repository.status() as ApiResult.Success).data.status)
        val ready = (repository.status() as ApiResult.Success).data
        assertEquals(NextPlanStatus.ready, ready.status)
        assertEquals("pv_1", ready.plan_version_id)
    }

    @Test
    fun confirm_reloadsThePlanAndGoalSummary() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/cycles/next/confirm" ->
                        json("""{"status":"confirmed","cycle_id":"cyc_2","plan_version_id":"pv_new"}""")
                    path == "/plan/today" -> json(todayJson)
                    path.startsWith("/plan/week") -> json(weekJson(path.substringAfter("start=")))
                    path == "/plan/goal-summary" -> json(activeGoalJson)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val result = repository.confirm("pv_new")

        assertEquals("pv_new", (result as ApiResult.Success).data.plan_version_id)
        assertEquals(CycleKind.goal, planRepository.goalSummary.value?.cycle_kind)
        assertNull(planRepository.goalSummary.value?.completion)
        assertEquals("pv_new", planRepository.currentWeek.value?.plan_version_id)
        assertEquals("pv_new", planRepository.currentPlanVersionId.value)
        // The athlete made this change, so no "plan updated" banner.
        assertEquals("pv_new", planRepository.lastSeenPlanVersionId.value)
        assertEquals(5, server.requestCount)
    }

    @Test
    fun refusedConfirm_leavesThePlanAlone() = runBlocking {
        server.enqueue(json("""{"error":"The plan is not ready to confirm"}""", code = 409))

        val result = repository.confirm("pv_new")

        assertEquals(ApiResult.Error(409, "The plan is not ready to confirm"), result)
        assertEquals(1, server.requestCount)
        assertNull(planRepository.goalSummary.value)
    }

    @Test
    fun endGoal_postsTheCycleAndReloadsThePlan() = runBlocking {
        val recoveryJson = activeGoalJson.replace("\"cycle_kind\": \"goal\"", "\"cycle_kind\": \"recovery\"")
        val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                requests += "${request.method} ${path.substringBefore('?')}"
                return when {
                    path.startsWith("/cycles/") ->
                        json("""{"cycle_id":"cyc_2","status":"ended_early","recovery_cycle_id":"cyc_3","plan_version_id":"pv_new"}""")
                    path.startsWith("/plan/goal-summary") -> json(recoveryJson)
                    path.startsWith("/plan/today") -> json(todayJson)
                    else -> json(weekJson(path.substringAfter("start=").substringBefore('&')))
                }
            }
        }

        val result = repository.endGoal("cyc_2")

        assertEquals("cyc_3", (result as ApiResult.Success).data.recovery_cycle_id)
        assertEquals("POST /cycles/cyc_2/end", requests.first())
        assertEquals(5, requests.size)
        assertEquals(CycleKind.recovery, planRepository.goalSummary.value?.cycle_kind)
        assertEquals("pv_new", planRepository.currentWeek.value?.plan_version_id)
        assertEquals("pv_new", planRepository.lastSeenPlanVersionId.value)
        assertEquals("2026-12-22", planRepository.todayPlanDay.value?.date)
    }

    @Test
    fun refusedEnd_carriesTheServerMessageAndReloadsNothing() = runBlocking {
        server.enqueue(json("""{"error":"This goal is not active"}""", code = 409))
        assertEquals(ApiResult.Error(409, "This goal is not active"), repository.endGoal("cyc_2"))
        assertEquals(1, server.requestCount)
    }
}
