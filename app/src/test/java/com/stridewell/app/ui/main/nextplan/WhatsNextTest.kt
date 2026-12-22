package com.stridewell.app.ui.main.nextplan

import com.stridewell.app.api.ApiResult
import com.stridewell.app.model.NextChoice
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.model.NextPlanStatus
import com.stridewell.app.model.NextPlanStatusResponse
import com.stridewell.app.model.NextStepSuggestion
import com.stridewell.app.ui.main.recap.RecapPreviewData
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsNextTest {

    private val today = LocalDate.of(2026, 12, 21)

    // MARK: - Options

    @Test
    fun fitnessOption_isAnEightWeekBlock() {
        assertEquals(
            "An 8-week block to lock in this fitness, no race required.",
            nextOptions.single { it.choice == NextChoice.fitness }.subtitle
        )
    }

    @Test
    fun coachsPick_isPreselectedUntilTheAthleteChooses() {
        val state = WhatsNextState().withRecap(RecapPreviewData.ready)

        assertEquals(NextChoice.race, state.suggestion)
        assertEquals(NextChoice.race, state.selection)
        assertEquals(NextChoice.maintain, state.copy(selected = NextChoice.maintain).selection)
    }

    @Test
    fun pendingResult_preselectsNothing() {
        val state = WhatsNextState().withRecap(RecapPreviewData.resultPending)

        assertTrue(state.resultPending)
        assertNull(state.selection)
        assertFalse(state.canContinue)
        assertEquals(
            "Pick a direction now, or wait for your coach's suggestion once your race is in.",
            whatsNextSubtitle(state)
        )
    }

    @Test
    fun suggestion_isReadCaseInsensitively_andUnknownChoicesAreIgnored() {
        val withChoice = { choice: String ->
            RecapPreviewData.ready.copy(
                narrative = RecapPreviewData.ready.narrative!!.copy(next_step_suggestion = NextStepSuggestion(choice, "Because."))
            )
        }
        assertEquals(NextChoice.fitness, WhatsNextState().withRecap(withChoice(" Fitness ")).suggestion)
        assertNull(WhatsNextState().withRecap(withChoice("marathon")).suggestion)
    }

    @Test
    fun subtitle_leadsWithTheCoachsReason() {
        val state = WhatsNextState(suggestion = NextChoice.race, suggestionReason = "Your fitness is fresh")
        assertEquals("Your fitness is fresh. You can change course any time.", whatsNextSubtitle(state))
        assertEquals(
            "Pick what comes next. You can change course any time.",
            whatsNextSubtitle(WhatsNextState())
        )
    }

    @Test
    fun maintainConfirmation_replacesContinueOnlyWhileMaintainIsSelected() {
        val recorded = WhatsNextState(selected = NextChoice.maintain, maintainRecorded = true)
        assertTrue(recorded.showsMaintainConfirmation)
        assertFalse(recorded.copy(selected = NextChoice.race).showsMaintainConfirmation)
    }

    @Test
    fun readyPlan_hidesTheOptionsUntilTheAthleteChoosesAgain() {
        val ready = WhatsNextState(activeBuild = ActiveBuild.Ready)
        assertFalse(ready.showsOptions)
        assertTrue(ready.copy(choosingAgain = true).showsOptions)
    }

    // MARK: - Status

    @Test
    fun progress_mapsEveryStatus() {
        fun of(status: NextPlanStatus, id: String? = null) = NextPlanStatusResponse(status = status, plan_version_id = id).progress()
        assertEquals(BuildProgress.Building, of(NextPlanStatus.building))
        assertEquals(BuildProgress.Ready("pv_1"), of(NextPlanStatus.ready, "pv_1"))
        assertEquals(BuildProgress.Building, of(NextPlanStatus.ready))
        assertEquals(BuildProgress.Failed, of(NextPlanStatus.failed))
        assertEquals(BuildProgress.Confirmed("pv_1"), of(NextPlanStatus.confirmed, "pv_1"))
        assertEquals(BuildProgress.Gone, of(NextPlanStatus.superseded))
        assertEquals(BuildProgress.Gone, of(NextPlanStatus.none))
    }

    // MARK: - Choice errors

    @Test
    fun submitChoice_mapsErrors() = runBlocking {
        val source = FakeNextPlanSource(recoveringSummary())

        source.chooseReplies += ApiResult.Error(400, "Invalid choice")
        assertEquals(ChoiceOutcome.Rejected("Invalid choice"), source.submitChoice(NextPlanRequest.fitness()))

        source.chooseReplies += ApiResult.Error(503, "Could not start building the plan, try again")
        assertEquals(
            ChoiceOutcome.Failed("Couldn't start building your plan. Please try again."),
            source.submitChoice(NextPlanRequest.fitness())
        )

        source.chooseReplies += ApiResult.Error(0, "No internet connection. Please check your network.")
        assertEquals(
            ChoiceOutcome.Failed("No internet connection. Please check your network."),
            source.submitChoice(NextPlanRequest.fitness())
        )

        source.chooseReplies += ApiResult.Error(500, "boom")
        assertEquals(ChoiceOutcome.Failed(GENERIC_ERROR), source.submitChoice(NextPlanRequest.fitness()))
    }

    @Test
    fun submitChoice_conflictWithAFailedStatusRead_keepsTheServerMessage() = runBlocking {
        val source = FakeNextPlanSource(recoveringSummary())
        source.chooseReplies += ApiResult.Error(409, "A plan is already being built")
        source.statusReplies += ApiResult.Error(0, "No internet connection. Please check your network.")

        assertEquals(
            ChoiceOutcome.Failed("A plan is already being built"),
            source.submitChoice(NextPlanRequest.maintain())
        )
    }

    @Test
    fun submitChoice_successDependsOnTheChoice() = runBlocking {
        val source = FakeNextPlanSource(recoveringSummary())
        source.chooseReplies += started(requestId = "req_4")
        assertEquals(ChoiceOutcome.Started("req_4"), source.submitChoice(NextPlanRequest.fitness()))
    }

    // MARK: - Race goal

    @Test
    fun raceDate_mustBeAfterTodayAndWithinAYear() {
        assertFalse(isValidRaceDate(today, today))
        assertTrue(isValidRaceDate(today.plusDays(1), today))
        assertTrue(isValidRaceDate(today.plusDays(365), today))
        assertFalse(isValidRaceDate(today.plusDays(366), today))
    }

    @Test
    fun goalTime_acceptsTenMinutesToFortyEightHours() {
        assertEquals(GoalTime.Empty, goalTime("", " ", ""))
        assertEquals(GoalTime.Valid(600), goalTime("", "10", ""))
        assertEquals(GoalTime.Invalid, goalTime("", "9", "59"))
        assertEquals(GoalTime.Valid(5_400), goalTime("1", "30", "00"))
        assertEquals(GoalTime.Invalid, goalTime("1", "60", "00"))
        assertEquals(GoalTime.Valid(172_800), goalTime("48", "", ""))
        assertEquals(GoalTime.Invalid, goalTime("48", "", "1"))
    }

    @Test
    fun raceGoal_buildsTheRequestWithoutEmptyFields() {
        val form = RaceGoalForm(distanceM = 5_000.0, date = today.plusDays(30), name = "   ")
        val request = (form.check(today) as RaceGoalCheck.Valid).request

        assertEquals(NextPlanRequest(choice = NextChoice.race, race_date = "2027-01-20", race_distance_m = 5_000.0), request)
    }

    @Test
    fun raceGoal_rejectsAnInvalidTargetTime() {
        val form = RaceGoalForm(date = today.plusDays(30), minutes = "75")
        assertEquals(RaceGoalCheck.Invalid(GOAL_TIME_HINT), form.check(today))
    }

    @Test
    fun prefill_onlyForAPostponedRace() {
        assertNull(raceGoalPrefill(RecapPreviewData.ready))

        val form = raceGoalPrefill(RecapPreviewData.postponed)!!
        assertEquals(21_097.0, form.distanceM, 0.0)
        assertNull(form.customDistanceM)
        assertEquals("1", form.hours)
        assertEquals("40", form.minutes)
        assertEquals("00", form.seconds)
        assertEquals("Lake Sammamish Half Marathon", form.name)
        assertNull(form.date)
        assertFalse(form.edited)
    }

    @Test
    fun prefill_keepsAnUnusualDistanceAsItsOwnOption() {
        val recap = RecapPreviewData.postponed.copy(
            goal_label = "15K",
            stats = RecapPreviewData.postponed.stats!!.let { it.copy(goal = it.goal.copy(distance_m = 15_000.0, goal_time_s = null)) }
        )
        val form = raceGoalPrefill(recap)!!

        assertEquals(15_000.0, form.distanceM, 0.0)
        assertEquals(15_000.0, form.customDistanceM!!, 0.0)
        assertEquals("", form.hours)
        assertEquals("", form.name)
    }

    @Test
    fun raceName_skipsTheLabelAnUnnamedRaceGets() {
        assertNull(raceName("Half marathon", 21_097.5))
        assertNull(raceName("Marathon", 42_195.0))
        assertNull(raceName("12.0 km", 12_000.0))
        assertNull(raceName("Race", null))
        assertEquals("Lake Sammamish Half", raceName(" Lake Sammamish Half ", 21_097.5))
    }
}
