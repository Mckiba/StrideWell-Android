package com.stridewell.app.ui.main.nextplan

import com.stridewell.app.api.ApiResult
import com.stridewell.app.data.NextPlanSource
import com.stridewell.app.model.CycleRecap
import com.stridewell.app.model.DidNotRaceReason
import com.stridewell.app.model.NextChoice
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.model.NextPlanStatus
import com.stridewell.app.model.NextPlanStatusResponse
import com.stridewell.app.ui.main.recap.awaitsRaceResult
import com.stridewell.app.ui.onboarding.guided.standardRaceDistances
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

// "What's next" rules shared by the recap section and the next-plan flow. Pure, unit tested.

data class NextOption(val choice: NextChoice, val title: String, val subtitle: String)

val nextOptions = listOf(
    NextOption(
        NextChoice.race,
        "Train for a new race",
        "Pick a distance and date. Your next plan starts from the fitness you just built."
    ),
    NextOption(
        NextChoice.fitness,
        "Keep building fitness",
        "An 8-week block to lock in this fitness, no race required."
    ),
    NextOption(
        NextChoice.maintain,
        "Recover and maintain",
        "Easy running for now. Choose your next goal when you are ready."
    )
)

/** A race or fitness plan the athlete already asked for. */
enum class ActiveBuild { Building, Ready }

/** The options, the coach's pick and what the athlete has done with them. */
data class WhatsNextState(
    val suggestion: NextChoice? = null,
    val suggestionReason: String? = null,
    val resultPending: Boolean = false,
    val selected: NextChoice? = null,
    val submitting: Boolean = false,
    val maintainRecorded: Boolean = false,
    val error: String? = null,
    val activeBuild: ActiveBuild? = null,
    val choosingAgain: Boolean = false
) {
    /** The athlete's pick, else the coach's. Nothing is picked for them while the race result is pending. */
    val selection: NextChoice?
        get() = selected ?: suggestion.takeUnless { resultPending }

    val showsOptions: Boolean
        get() = activeBuild == null || choosingAgain

    val showsMaintainConfirmation: Boolean
        get() = maintainRecorded && selection == NextChoice.maintain

    val canContinue: Boolean
        get() = selection != null && !submitting
}

/** Takes the coach's suggestion and the race result state from [recap]. */
fun WhatsNextState.withRecap(recap: CycleRecap?): WhatsNextState {
    val pending = recap?.awaitsRaceResult == true
    val next = recap?.narrative?.next_step_suggestion
    val choice = next?.choice?.let(::parseNextChoice).takeUnless { pending }
    return copy(
        suggestion = choice,
        suggestionReason = next?.reason?.trim()?.takeIf { choice != null && it.isNotEmpty() },
        resultPending = pending
    )
}

fun parseNextChoice(raw: String?): NextChoice? =
    NextChoice.entries.firstOrNull { it.name == raw?.trim()?.lowercase(Locale.ROOT) }

fun whatsNextSubtitle(state: WhatsNextState): String {
    if (state.resultPending) {
        return "Pick a direction now, or wait for your coach's suggestion once your race is in."
    }
    val suggestion = state.suggestion ?: return "Pick what comes next. You can change course any time."
    val lead = state.suggestionReason?.let(::sentence) ?: when (suggestion) {
        NextChoice.race -> "Your coach suggests a new race while this fitness is fresh."
        NextChoice.fitness -> "Your coach suggests another block to build on this fitness."
        NextChoice.maintain -> "Your coach suggests easy running for now."
    }
    return "$lead You can change course any time."
}

const val MAINTAIN_CONFIRMATION =
    "Got it. Keep running easy, and your coach will check in about what's next in two weeks."

internal fun sentence(text: String): String =
    if (text.last() in ".!?") text else "$text."

// MARK: - Build status

sealed interface BuildProgress {
    data object Building : BuildProgress
    data class Ready(val planVersionId: String) : BuildProgress
    data object Failed : BuildProgress
    data class Confirmed(val planVersionId: String?) : BuildProgress
    /** No request, or it was replaced by a newer one. */
    data object Gone : BuildProgress
}

fun NextPlanStatusResponse.progress(): BuildProgress = when (status) {
    NextPlanStatus.building -> BuildProgress.Building
    // Ready always carries its plan; without one, keep waiting.
    NextPlanStatus.ready -> plan_version_id?.takeIf { it.isNotBlank() }
        ?.let { BuildProgress.Ready(it) } ?: BuildProgress.Building
    NextPlanStatus.failed -> BuildProgress.Failed
    NextPlanStatus.confirmed -> BuildProgress.Confirmed(plan_version_id)
    NextPlanStatus.superseded, NextPlanStatus.none -> BuildProgress.Gone
}

fun NextPlanStatusResponse.activeBuild(): ActiveBuild? = when (progress()) {
    BuildProgress.Building -> ActiveBuild.Building
    is BuildProgress.Ready -> ActiveBuild.Ready
    else -> null
}

// MARK: - Choosing

sealed interface ChoiceOutcome {
    /** A race or fitness build started. */
    data class Started(val requestId: String?) : ChoiceOutcome
    /** Maintain was recorded. */
    data object Recorded : ChoiceOutcome
    /** A build is already running or waiting for confirmation; [message] is the server's explanation. */
    data class InProgress(val status: NextPlanStatusResponse, val message: String) : ChoiceOutcome
    /** The goal the request was for has changed meanwhile; [message] is the server's explanation. */
    data class NotEligible(val message: String) : ChoiceOutcome
    /** The server refused the request; [message] is its explanation. */
    data class Rejected(val message: String) : ChoiceOutcome
    data class Failed(val message: String) : ChoiceOutcome
}

const val GENERIC_ERROR = "Something went wrong. Please try again."

/**
 * Posts [request] and says what happened. A 409 is either a running build, which the flow
 * resumes, or a goal the athlete has moved on from; the status tells them apart.
 */
suspend fun NextPlanSource.submitChoice(request: NextPlanRequest): ChoiceOutcome =
    when (val result = choose(request)) {
        is ApiResult.Success ->
            if (request.choice == NextChoice.maintain) ChoiceOutcome.Recorded
            else ChoiceOutcome.Started(result.data.request_id)
        is ApiResult.Error -> when (result.status) {
            0 -> ChoiceOutcome.Failed(result.message)
            400 -> ChoiceOutcome.Rejected(result.message.ifBlank { "Check your choice and try again." })
            409 -> afterConflict(result)
            503 -> ChoiceOutcome.Failed("Couldn't start building your plan. Please try again.")
            else -> ChoiceOutcome.Failed(GENERIC_ERROR)
        }
    }

private suspend fun NextPlanSource.afterConflict(conflict: ApiResult.Error): ChoiceOutcome =
    when (val status = status()) {
        is ApiResult.Success -> if (status.data.activeBuild() != null) {
            ChoiceOutcome.InProgress(status.data, conflict.message)
        } else {
            refreshGoalSummary()
            ChoiceOutcome.NotEligible(conflict.message)
        }
        is ApiResult.Error -> ChoiceOutcome.Failed(conflict.message)
    }

// MARK: - Race goal form

private val isoDate: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

const val DEFAULT_RACE_DISTANCE_M = 21_097.0

data class RaceGoalForm(
    val distanceM: Double = DEFAULT_RACE_DISTANCE_M,
    /** A prefilled distance that is not one of the standard ones, offered as its own option. */
    val customDistanceM: Double? = null,
    val date: LocalDate? = null,
    val hours: String = "",
    val minutes: String = "",
    val seconds: String = "",
    val name: String = "",
    /** True once the athlete has changed anything, so a late prefill leaves the form alone. */
    val edited: Boolean = false,
    /** Set when the form moves the current goal's race, whose name and distance stay as they are. */
    val currentRace: CurrentRace? = null
)

/** The race of the current goal. [distanceLabel] is null when the goal has no distance yet. */
data class CurrentRace(val name: String, val distanceLabel: String?)

sealed interface RaceGoalCheck {
    data class Valid(val request: NextPlanRequest) : RaceGoalCheck
    data class Invalid(val message: String) : RaceGoalCheck
}

/** The latest race date the server accepts. */
fun latestRaceDate(today: LocalDate): LocalDate = today.plusDays(NextPlanRequest.MAX_RACE_LEAD_DAYS)

fun isValidRaceDate(date: LocalDate, today: LocalDate): Boolean =
    date.isAfter(today) && !date.isAfter(latestRaceDate(today))

/** An optional target time as entered. */
sealed interface GoalTime {
    data object Empty : GoalTime
    data class Valid(val seconds: Int) : GoalTime
    data object Invalid : GoalTime
}

fun goalTime(hours: String, minutes: String, seconds: String): GoalTime {
    if (listOf(hours, minutes, seconds).all { it.isBlank() }) return GoalTime.Empty
    fun part(text: String, max: Int?): Int? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0
        val value = trimmed.toIntOrNull() ?: return null
        return value.takeIf { it >= 0 && (max == null || it <= max) }
    }
    val h = part(hours, max = null) ?: return GoalTime.Invalid
    val m = part(minutes, max = 59) ?: return GoalTime.Invalid
    val s = part(seconds, max = 59) ?: return GoalTime.Invalid
    val total = h.toLong() * 3600 + m * 60 + s
    return if (total in NextPlanRequest.MIN_GOAL_TIME_S..NextPlanRequest.MAX_GOAL_TIME_S) {
        GoalTime.Valid(total.toInt())
    } else {
        GoalTime.Invalid
    }
}

const val GOAL_TIME_HINT = "Enter a target time between 10:00 and 48:00:00, with minutes and seconds under 60."

fun RaceGoalForm.check(today: LocalDate): RaceGoalCheck {
    val raceDate = date ?: return RaceGoalCheck.Invalid("Pick a race date.")
    if (!raceDate.isAfter(today)) return RaceGoalCheck.Invalid("Pick a race date after today.")
    if (raceDate.isAfter(latestRaceDate(today))) return RaceGoalCheck.Invalid("Pick a race date within the next year.")
    val target = when (val time = goalTime(hours, minutes, seconds)) {
        GoalTime.Empty -> null
        is GoalTime.Valid -> time.seconds
        GoalTime.Invalid -> return RaceGoalCheck.Invalid(GOAL_TIME_HINT)
    }
    if (currentRace != null) {
        return RaceGoalCheck.Valid(
            NextPlanRequest.sameRace(date = raceDate.format(isoDate), distanceM = distanceM, goalTimeS = target)
        )
    }
    val trimmedName = name.trim()
    if (trimmedName.length > NextPlanRequest.MAX_RACE_NAME_LENGTH) {
        return RaceGoalCheck.Invalid("Keep the race name under ${NextPlanRequest.MAX_RACE_NAME_LENGTH} characters.")
    }
    return RaceGoalCheck.Valid(
        NextPlanRequest.race(
            date = raceDate.format(isoDate),
            distanceM = distanceM,
            goalTimeS = target,
            name = trimmedName
        )
    )
}

/**
 * The race to train for again when the completed goal's race was postponed: its distance,
 * target time and name. The date is left for the athlete, since the old one has passed.
 */
fun raceGoalPrefill(recap: CycleRecap): RaceGoalForm? {
    val goal = recap.stats?.goal
    val reason = recap.did_not_race_reason ?: goal?.did_not_race_reason
    if (reason != DidNotRaceReason.postponed) return null
    val distance = goal?.distance_m?.takeIf { it > 0 }
    val (standard, custom) = raceDistanceChoice(distance)
    return RaceGoalForm(
        distanceM = standard ?: distance ?: DEFAULT_RACE_DISTANCE_M,
        customDistanceM = custom,
        name = raceName(recap.goal_label ?: goal?.label, distance).orEmpty()
    ).withGoalTime(goal?.goal_time_s)
}

/** [distanceM] as one of the standard distances, or else as a custom one. */
internal fun raceDistanceChoice(distanceM: Double?): Pair<Double?, Double?> {
    val standard = distanceM?.let { d -> standardRaceDistances.firstOrNull { abs(it.meters - d) < 1.0 } }?.meters
    return standard to distanceM.takeIf { standard == null }
}

fun RaceGoalForm.withGoalTime(seconds: Int?): RaceGoalForm = copy(
    hours = seconds?.let { (it / 3600).toString() }.orEmpty(),
    minutes = seconds?.let { "%02d".format((it % 3600) / 60) }.orEmpty(),
    seconds = seconds?.let { "%02d".format(it % 60) }.orEmpty()
)

/** The goal label when it names the race; null when it is only the label the server gives an unnamed race. */
fun raceName(label: String?, distanceM: Double?): String? {
    val trimmed = label?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val generic = listOfNotNull(unnamedRaceLabel(distanceM), "Race")
    return trimmed.takeUnless { name -> generic.any { it.equals(name, ignoreCase = true) } }
}

private fun unnamedRaceLabel(distanceM: Double?): String? {
    val d = distanceM ?: return null
    return when {
        d <= 5050 -> "5K"
        d in 9900.0..10100.0 -> "10K"
        d in 15000.0..15200.0 -> "15K"
        d in 21000.0..21200.0 -> "Half marathon"
        d in 42100.0..42300.0 -> "Marathon"
        else -> "%.1f km".format(Locale.ROOT, d / 1000)
    }
}
