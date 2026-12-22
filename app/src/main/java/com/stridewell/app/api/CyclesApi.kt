package com.stridewell.app.api

import com.stridewell.app.model.ConfirmNextPlanRequest
import com.stridewell.app.model.ConfirmNextPlanResponse
import com.stridewell.app.model.CycleRecap
import com.stridewell.app.model.EndGoalResponse
import com.stridewell.app.model.NextPlanChoiceResponse
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.model.NextPlanStatusResponse
import com.stridewell.app.model.PastPlansResponse
import com.stridewell.app.model.RaceResultRequest
import com.stridewell.app.model.RaceResultResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface CyclesApi {

    /** Completed goals and goals ended early, newest first. */
    @GET("cycles")
    suspend fun pastPlans(@Query("status") status: String = "completed"): Response<PastPlansResponse>

    /** Ends the active goal and starts an easy running plan. 404 unknown cycle, 409 not active. */
    @POST("cycles/{id}/end")
    suspend fun endGoal(@Path("id") cycleId: String): Response<EndGoalResponse>

    /** 404 when the cycle has no recap. */
    @GET("cycles/{id}/recap")
    suspend fun recap(@Path("id") cycleId: String): Response<CycleRecap>

    /** 204. */
    @POST("cycles/{id}/recap/seen")
    suspend fun markRecapSeen(@Path("id") cycleId: String): Response<Unit>

    /** 204. Hides the home goal widget. */
    @POST("cycles/{id}/recap/dismiss")
    suspend fun dismissRecap(@Path("id") cycleId: String): Response<Unit>

    /** 400 invalid body, 404, 409 result already recorded or not a race, 422 run not found. */
    @POST("cycles/{id}/race-result")
    suspend fun recordRaceResult(
        @Path("id") cycleId: String,
        @Body body: RaceResultRequest
    ): Response<RaceResultResponse>

    /**
     * 202 for race and fitness (a build starts), 200 for maintain. 400 invalid body, or an invalid or
     * unchanged race date. 409 no goal to change or follow, or a build is running. 503 not queued.
     */
    @POST("cycles/next")
    suspend fun chooseNext(@Body body: NextPlanRequest): Response<NextPlanChoiceResponse>

    @GET("cycles/next/status")
    suspend fun nextStatus(): Response<NextPlanStatusResponse>

    /** 400 missing id or not the ready version, 404 no request, 409 not ready or the goal changed meanwhile. */
    @POST("cycles/next/confirm")
    suspend fun confirmNext(@Body body: ConfirmNextPlanRequest): Response<ConfirmNextPlanResponse>
}
