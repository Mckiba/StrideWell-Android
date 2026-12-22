package com.stridewell.app.ui.main.nextplan

import com.stridewell.app.model.CycleGoalType
import com.stridewell.app.model.NextChoice
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.model.NextPlanStatus
import com.stridewell.app.model.NextPlanStatusResponse
import com.stridewell.app.util.UnitSystem
import java.time.LocalDate
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ChangeGoalTest {

    private val race = previewRaceGoal
    private val fitness = previewFitnessGoal
    private val originalLocale = Locale.getDefault()

    @Before
    fun setUp() = Locale.setDefault(Locale.US)

    @After
    fun tearDown() = Locale.setDefault(originalLocale)

    // MARK: - Options

    @Test
    fun raceGoal_offersThreeChanges() {
        assertEquals(
            listOf(
                GoalChangeOption(
                    GoalChange.MoveRace,
                    "Move the date or goal time",
                    "Same race. Your plan is rebuilt from today, and the weeks you have done still count."
                ),
                GoalChangeOption(
                    GoalChange.NewRace,
                    "Train for a different race",
                    "Pick a race and get a new plan. This goal moves to past plans."
                ),
                GoalChangeOption(
                    GoalChange.Fitness,
                    "Build fitness instead",
                    "An 8-week block with no race. This goal moves to past plans."
                )
            ),
            goalChangeOptions(race)
        )
    }

    @Test
    fun otherGoals_cannotMoveARace() {
        val options = goalChangeOptions(fitness)
        assertEquals(listOf(GoalChange.NewRace, GoalChange.Fitness), options.map { it.change })
        assertEquals("Start a new 8-week block", options.last().title)
        assertEquals(GoalChange.NewRace, goalChangeOptions(race.copy(cycle_goal_type = CycleGoalType.return_to_running)).first().change)
    }

    @Test
    fun aGoalWithoutRuns_isNotPromisedAPlaceInPastPlans() {
        assertEquals(
            listOf("Pick a race and get a new plan.", "An 8-week block with no race."),
            goalChangeOptions(race.copy(runs_completed = 0)).drop(1).map { it.subtitle }
        )
    }

    @Test
    fun selection_startsOnTheFirstOption() {
        assertEquals(GoalChange.MoveRace, ChangeGoalState(race).selection)
        assertEquals(GoalChange.NewRace, ChangeGoalState(fitness).selection)
        assertEquals(GoalChange.Fitness, ChangeGoalState(race, selected = GoalChange.Fitness).selection)
        assertEquals(GoalChange.NewRace, ChangeGoalState(fitness, selected = GoalChange.MoveRace).selection)
    }

    // MARK: - Header and Plan tab

    @Test
    fun header_hasTheRaceDateAndGoalTime() {
        assertEquals("May 2, 2027 - goal 3:45:00", goalHeaderLine(race))
        assertEquals("May 2, 2027", goalHeaderLine(race.copy(goal_time_s = null)))
        assertNull(goalHeaderLine(fitness))
        assertEquals("6 of 12", goalWeekValue(race))
        assertEquals("2 of 8", goalWeekValue(fitness))
    }

    @Test
    fun goalRow_showsTheGoalUntilAPlanIsRequested() {
        assertEquals(GoalRow("Vancouver Marathon", "May 2 - Week 6 of 12", "Change"), goalRow(race, null))
        assertEquals(GoalRow("Fitness", "Week 2 of 8", "Change"), goalRow(fitness, NextPlanStatusResponse()))
        listOf(NextPlanStatus.failed, NextPlanStatus.confirmed, NextPlanStatus.superseded).forEach {
            assertEquals("Change", goalRow(race, NextPlanStatusResponse(status = it, plan_version_id = "pv_1"))?.action)
        }
    }

    @Test
    fun goalRow_leadsToTheRequestedPlan() {
        fun row(status: NextPlanStatus, sameRace: Boolean?) =
            goalRow(race, NextPlanStatusResponse(status = status, plan_version_id = "pv_1", same_race = sameRace))

        assertEquals("Your updated plan is ready", row(NextPlanStatus.ready, true)?.title)
        assertEquals("Your next plan is ready", row(NextPlanStatus.ready, false)?.title)
        assertEquals("Your next plan is ready", row(NextPlanStatus.ready, null)?.title)
        assertEquals("Your updated plan is being built", row(NextPlanStatus.building, true)?.title)
        assertNull(row(NextPlanStatus.ready, true)?.action)
        assertEquals("Review it before you switch", row(NextPlanStatus.ready, true)?.subtitle)
        assertEquals("We'll let you know when it's ready", row(NextPlanStatus.building, false)?.subtitle)
    }

    @Test
    fun goalRow_isLeftOutWithoutAnActiveGoal() {
        assertNull(goalRow(null, null))
        assertNull(goalRow(recoveringSummary(), null))
        assertNull(goalRow(recoveringAfterEndedGoal(), null))
        assertNull(goalRow(race.copy(cycle_kind = null), null))
    }

    // MARK: - Moving the race

    @Test
    fun currentRaceForm_isFilledInAndSendsTheSameRace() {
        val form = currentRaceForm(race)
        assertEquals(LocalDate.of(2027, 5, 2), form.date)
        assertEquals(Triple("3", "45", "00"), Triple(form.hours, form.minutes, form.seconds))
        assertEquals(CurrentRace("Vancouver Marathon", "Marathon"), form.currentRace)

        val moved = form.copy(date = LocalDate.of(2027, 5, 16)).check(LocalDate.of(2027, 3, 17))
        assertEquals(
            RaceGoalCheck.Valid(NextPlanRequest.sameRace("2027-05-16", 42_195.0, 13_500)),
            moved
        )
        val withoutTime = form.withGoalTime(null).check(LocalDate.of(2027, 3, 17))
        assertEquals(RaceGoalCheck.Valid(NextPlanRequest.sameRace("2027-05-02", 42_195.0)), withoutTime)
    }

    @Test
    fun currentRaceForm_withoutADistance_asksForOne() {
        assertNull(currentRaceForm(race.copy(goal_race_distance_m = null, goal_race_distance_label = null)).currentRace?.distanceLabel)
    }

    @Test
    fun refusedRetry_opensTheFormBehindTheRequest() {
        val moved = raceGoalForm(NextPlanRequest.sameRace("2027-05-16", 42_195.0), race)
        assertEquals(LocalDate.of(2027, 5, 16), moved?.date)
        assertEquals("", moved?.hours)
        assertEquals("Vancouver Marathon", moved?.currentRace?.name)

        val different = raceGoalForm(NextPlanRequest.race("2027-06-20", 25_000.0, 7_200, "Ridge 25K"), race)
        assertEquals(25_000.0, different?.customDistanceM)
        assertEquals("Ridge 25K", different?.name)
        assertNull(different?.currentRace)

        assertNull(raceGoalForm(NextPlanRequest.fitness(), race))
    }

    // MARK: - Switching

    private fun sameRace(date: String? = "2027-05-02", goalTime: Int? = 13_500) = NextPlanStatusResponse(
        status = NextPlanStatus.ready, choice = NextChoice.race, same_race = true, race_date = date, goal_time_s = goalTime
    )

    @Test
    fun switchSentence_forTheSameRace() {
        assertEquals(
            "Your race moves to May 16. The 5 weeks you have trained still count.",
            switchSentence(race, sameRace(date = "2027-05-16"))
        )
        assertEquals(
            "Your goal time is now 3:30:00. The 5 weeks you have trained still count.",
            switchSentence(race, sameRace(goalTime = 12_600))
        )
        assertEquals(
            "Your plan no longer has a goal time. The 5 weeks you have trained still count.",
            switchSentence(race, sameRace(goalTime = null))
        )
    }

    @Test
    fun switchSentence_countsTheWeeksTrained() {
        assertEquals(
            "Your race moves to May 16. The week you have trained still counts.",
            switchSentence(race.copy(weeks_elapsed = 1), sameRace(date = "2027-05-16"))
        )
        assertEquals("Your race moves to May 16.", switchSentence(race.copy(weeks_elapsed = 0), sameRace(date = "2027-05-16")))
    }

    @Test
    fun switchSentence_forAnotherGoal() {
        val fitnessStatus = NextPlanStatusResponse(status = NextPlanStatus.ready, choice = NextChoice.fitness)
        assertEquals("Vancouver Marathon ends here and moves to past plans.", switchSentence(race, fitnessStatus))
        // A goal without runs is not kept.
        assertEquals("Vancouver Marathon ends here.", switchSentence(race.copy(runs_completed = 0), fitnessStatus))
    }

    // MARK: - Ending

    @Test
    fun endMessage_countsWhatStays() {
        assertEquals(
            "Your plan switches to easy running. Your 148 miles stay in past plans.",
            endGoalMessage(race, UnitSystem.IMPERIAL)
        )
        assertEquals(
            "Your plan switches to easy running. Your 238 km stay in past plans.",
            endGoalMessage(race, UnitSystem.METRIC)
        )
        assertEquals(
            "Your plan switches to easy running. Your 1 mile stays in past plans.",
            endGoalMessage(race.copy(runs_completed = 1, distance_completed_m = 1_609.0), UnitSystem.IMPERIAL)
        )
        assertEquals(
            "Your plan switches to easy running.",
            endGoalMessage(race.copy(runs_completed = 0, distance_completed_m = 0.0), UnitSystem.IMPERIAL)
        )
    }

    // MARK: - Wording

    @Test
    fun aFailedBuild_isOfferedAgainForThreeDays() {
        fun recent(createdAt: String?) =
            isRecentFailure(NextPlanStatusResponse(created_at = createdAt), today = LocalDate.of(2026, 12, 21))
        assertTrue(recent("2026-12-21 10:00:00.123+00"))
        assertTrue(recent("2026-12-18 10:00:00.123+00"))
        assertFalse(recent("2026-12-17 10:00:00.123+00"))
        assertTrue(recent(null))
    }

    @Test
    fun buildWording_followsWhatThePlanIsFor() {
        assertEquals(BuildKind.NextGoal, buildKind(recoveringSummary(), sameRace = false))
        assertEquals(BuildKind.NextGoal, buildKind(null, sameRace = true))
        assertEquals(BuildKind.SameRace, buildKind(race, sameRace = true))
        assertEquals(BuildKind.ReplacesGoal, buildKind(race, sameRace = false))

        val building = "Your current plan stays until you confirm the new one. This can take a minute. " +
            "You can close this screen and we'll let you know when it's ready."
        assertEquals("Updating your plan", buildingTitle(BuildKind.SameRace))
        assertEquals("Building your next plan", buildingTitle(BuildKind.ReplacesGoal))
        listOf(BuildKind.SameRace, BuildKind.ReplacesGoal).forEach { kind ->
            assertEquals(building, buildingMessage(kind, notice = null))
            assertEquals(
                "A plan is already being built. $building",
                buildingMessage(kind, notice = "A plan is already being built")
            )
            assertEquals("We couldn't build your plan", buildFailedTitle(kind))
            assertEquals("Your current plan is unchanged.", buildFailedMessage(kind))
        }
    }

    @Test
    fun buildWording_afterAGoalIsItsOwn() {
        assertEquals("Building your next plan", buildingTitle(BuildKind.NextGoal))
        assertEquals(
            "Your coach is building on everything from your last block. " +
                "You can leave this screen, and we'll let you know when it's ready.",
            buildingMessage(BuildKind.NextGoal, notice = null)
        )
        assertEquals("Your next plan wasn't built", buildFailedTitle(BuildKind.NextGoal))
        assertEquals("Nothing has changed in your current plan.", buildFailedMessage(BuildKind.NextGoal))
    }
}
