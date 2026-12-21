package com.stridewell.app.api

import com.stridewell.app.model.CycleRecap
import com.stridewell.app.model.RaceResultRequest
import com.stridewell.app.model.RaceResultResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

interface CyclesApi {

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
}
