package com.stridewell.app.model

import kotlinx.serialization.Serializable

/** The athlete's next goal: after a completed one, or in place of the current one. */
@Serializable
enum class NextChoice { race, fitness, maintain }

@Serializable
enum class NextPlanStatus { none, building, ready, failed, confirmed, superseded }

/** `POST /cycles/next`. Null fields are left out of the body. */
@Serializable
data class NextPlanRequest(
    val choice: NextChoice,
    val race_date: String? = null,               // "YYYY-MM-DD", race only
    val race_distance_m: Double? = null,         // race only
    val goal_time_s: Int? = null,                // race only, optional
    val race_name: String? = null,               // race only, optional
    val same_race: Boolean? = null               // race only: moves the current race to a new date or goal time
) {
    companion object {
        const val MIN_GOAL_TIME_S = 600
        const val MAX_GOAL_TIME_S = 172_800
        const val MAX_RACE_NAME_LENGTH = 100
        /** A race date may be at most this many days after the athlete's today. */
        const val MAX_RACE_LEAD_DAYS = 365L

        fun race(date: String, distanceM: Double, goalTimeS: Int? = null, name: String? = null) =
            NextPlanRequest(
                choice = NextChoice.race,
                race_date = date,
                race_distance_m = distanceM,
                goal_time_s = goalTimeS,
                race_name = name?.trim()?.takeIf { it.isNotEmpty() }
            )

        /** Without [goalTimeS] the race has no goal time any more. The server keeps the race name. */
        fun sameRace(date: String, distanceM: Double, goalTimeS: Int? = null) =
            NextPlanRequest(
                choice = NextChoice.race,
                race_date = date,
                race_distance_m = distanceM,
                goal_time_s = goalTimeS,
                same_race = true
            )

        fun fitness() = NextPlanRequest(choice = NextChoice.fitness)
        fun maintain() = NextPlanRequest(choice = NextChoice.maintain)
    }
}

/** 202 `{ choice, request_id, status: 'building' }` or 200 `{ choice: 'maintain', status: 'recorded' }`. */
@Serializable
data class NextPlanChoiceResponse(
    val choice: NextChoice,
    val request_id: String? = null,
    val status: String? = null
)

/** `GET /cycles/next/status`: the latest race or fitness request. */
@Serializable
data class NextPlanStatusResponse(
    val status: NextPlanStatus = NextPlanStatus.none,
    val request_id: String? = null,
    val choice: NextChoice? = null,
    val plan_version_id: String? = null,         // set only when ready or confirmed
    val cycle_id: String? = null,
    val created_at: String? = null,
    val same_race: Boolean? = null,
    val race_date: String? = null,               // the requested race, null for fitness
    val race_distance_m: Double? = null,
    val race_name: String? = null,
    val goal_time_s: Int? = null
)

val NextPlanStatusResponse.isSameRace: Boolean
    get() = same_race == true

/** The request behind this status, to send again after a failed build. Null when it cannot be rebuilt. */
fun NextPlanStatusResponse.asRequest(): NextPlanRequest? = when (choice) {
    NextChoice.race -> {
        val date = race_date
        val distanceM = race_distance_m
        when {
            date == null || distanceM == null -> null
            isSameRace -> NextPlanRequest.sameRace(date, distanceM, goal_time_s)
            else -> NextPlanRequest.race(date, distanceM, goal_time_s, race_name)
        }
    }
    NextChoice.fitness -> NextPlanRequest.fitness()
    NextChoice.maintain, null -> null
}

@Serializable
data class ConfirmNextPlanRequest(val plan_version_id: String)

@Serializable
data class ConfirmNextPlanResponse(
    val status: String? = null,
    val cycle_id: String? = null,
    val plan_version_id: String? = null
)

/** `POST /cycles/{id}/end`. [plan_version_id] is the easy running plan that starts now. */
@Serializable
data class EndGoalResponse(
    val cycle_id: String? = null,
    val status: CycleStatus? = null,
    val recovery_cycle_id: String? = null,
    val plan_version_id: String? = null
)
