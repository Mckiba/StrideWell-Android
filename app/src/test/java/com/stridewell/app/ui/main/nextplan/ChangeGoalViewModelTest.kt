package com.stridewell.app.ui.main.nextplan

import com.stridewell.app.api.ApiResult
import com.stridewell.app.model.NextChoice
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.model.NextPlanStatus
import com.stridewell.app.model.NextPlanStatusResponse
import com.stridewell.app.navigation.NextPlanEntry
import com.stridewell.app.ui.main.nextplan.NextPlanViewModel.Event
import com.stridewell.app.ui.main.nextplan.NextPlanViewModel.Stage
import com.stridewell.app.util.UnitSystem
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The flow during a goal: changing it, switching plans and ending it. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChangeGoalViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val goal = raceGoalSummary()
    private val source = FakeNextPlanSource(goal)
    private val today = LocalDate.of(2027, 3, 17)
    private val events = mutableListOf<Event>()
    private val originalLocale = Locale.getDefault()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        Locale.setDefault(Locale.US)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        Locale.setDefault(originalLocale)
    }

    private fun TestScope.viewModel(entry: NextPlanEntry = NextPlanEntry.choose, requestId: String? = null): NextPlanViewModel {
        val vm = NextPlanViewModel(
            entry = entry,
            cycleId = null,
            requestId = requestId,
            source = source,
            recapSource = StubRecapSource(),
            unitSystem = flowOf(UnitSystem.IMPERIAL),
            today = { today }
        )
        backgroundScope.launch { vm.events.collect { events += it } }
        backgroundScope.launch { vm.pollWhileBuilding() }
        runCurrent()
        return vm
    }

    private val NextPlanViewModel.stage: Stage get() = uiState.value.stage
    private val NextPlanViewModel.change: ChangeGoalState get() = (stage as Stage.ChangeGoal).state

    private fun moved(status: NextPlanStatus, planVersionId: String? = null) = NextPlanStatusResponse(
        status = status,
        request_id = "req_1",
        choice = NextChoice.race,
        plan_version_id = planVersionId,
        same_race = true,
        race_date = "2027-05-16",
        race_distance_m = 42_195.0,
        goal_time_s = 13_500
    )

    // MARK: - Options

    @Test
    fun duringAGoal_theFlowOpensOnYourGoal() = runTest(dispatcher) {
        val vm = viewModel()

        assertEquals(ChangeGoalState(goal), vm.change)
        assertEquals(1, source.refreshCalls)
        vm.back()
        runCurrent()
        assertEquals(listOf(Event.Close), events)
    }

    @Test
    fun afterAnEndedGoal_theFlowOpensOnWhatsNext() = runTest(dispatcher) {
        source.goalSummary.value = recoveringAfterEndedGoal()
        assertTrue(viewModel().stage is Stage.Choose)
    }

    @Test
    fun aGoalThatCannotBeLoaded_offersAnotherTry() = runTest(dispatcher) {
        source.goalSummary.value = null
        source.statusReplies += ApiResult.Error(0, "No internet connection. Please check your network.")
        val vm = viewModel()
        assertEquals(Stage.LoadError("No internet connection. Please check your network."), vm.stage)

        source.summaryOnRefresh = goal
        source.statusReplies += ApiResult.Success(NextPlanStatusResponse())
        vm.retry()
        runCurrent()
        assertEquals(goal, vm.change.goal)
    }

    @Test
    fun movingTheRace_sendsTheSameRaceWithItsNewDate() = runTest(dispatcher) {
        val vm = viewModel()
        vm.continueWithChange()

        val form = (vm.stage as Stage.Race).form
        assertEquals(LocalDate.of(2027, 5, 2), form.date)
        assertEquals("Vancouver Marathon", form.currentRace?.name)

        source.chooseReplies += started(choice = NextChoice.race)
        vm.updateRace { it.copy(date = LocalDate.of(2027, 5, 16)) }
        vm.submitRace()
        runCurrent()

        assertEquals(NextPlanRequest.sameRace("2027-05-16", 42_195.0, 13_500), source.chooseRequests.single())
        assertEquals(Stage.Building(kind = BuildKind.SameRace), vm.stage)
    }

    @Test
    fun anUnchangedRace_showsTheServersReasonOnTheForm() = runTest(dispatcher) {
        val vm = viewModel()
        vm.continueWithChange()
        source.chooseReplies += ApiResult.Error(400, "Change the race date or goal time to rebuild the plan")
        vm.submitRace()
        runCurrent()

        val stage = vm.stage as Stage.Race
        assertEquals("Change the race date or goal time to rebuild the plan", stage.error)
        assertEquals("Vancouver Marathon", stage.form.currentRace?.name)
    }

    @Test
    fun aDifferentRace_startsFromAnEmptyForm() = runTest(dispatcher) {
        val vm = viewModel()
        vm.selectChange(GoalChange.MoveRace)
        vm.continueWithChange()
        vm.updateRace { it.copy(date = LocalDate.of(2027, 5, 16)) }
        vm.back()
        vm.selectChange(GoalChange.NewRace)
        vm.continueWithChange()

        assertEquals(RaceGoalForm(), (vm.stage as Stage.Race).form)

        // Each race keeps its own form.
        vm.back()
        vm.selectChange(GoalChange.MoveRace)
        vm.continueWithChange()
        assertEquals(LocalDate.of(2027, 5, 16), (vm.stage as Stage.Race).form.date)
    }

    @Test
    fun fitness_buildsAPlanThatReplacesTheGoal() = runTest(dispatcher) {
        val vm = viewModel()
        source.chooseReplies += started()
        vm.selectChange(GoalChange.Fitness)
        vm.continueWithChange()
        runCurrent()

        assertEquals(listOf(NextPlanRequest.fitness()), source.chooseRequests)
        assertEquals(Stage.Building(kind = BuildKind.ReplacesGoal), vm.stage)
    }

    // MARK: - Conflicts

    @Test
    fun aRunningBuild_opensWithTheServersReason() = runTest(dispatcher) {
        val vm = viewModel()
        source.chooseReplies += ApiResult.Error(409, "A plan is already being built")
        source.statusReplies += ApiResult.Success(moved(NextPlanStatus.building))
        vm.selectChange(GoalChange.Fitness)
        vm.continueWithChange()
        runCurrent()

        assertEquals(Stage.Building(kind = BuildKind.SameRace, notice = "A plan is already being built"), vm.stage)
    }

    @Test
    fun aGoalChangedElsewhere_showsTheServersReason() = runTest(dispatcher) {
        val vm = viewModel()
        source.chooseReplies += ApiResult.Error(409, "This is not the race the current plan is for")
        source.summaryOnRefresh = goal.copy(goal_label = "Seattle Marathon")
        vm.continueWithChange()
        vm.submitRace()
        runCurrent()

        assertEquals("This is not the race the current plan is for", vm.change.error)
        assertEquals("Seattle Marathon", vm.change.goal.goal_label)
    }

    @Test
    fun aGoalEndedElsewhere_leadsToThePlanTab() = runTest(dispatcher) {
        val vm = viewModel()
        source.chooseReplies += ApiResult.Error(409, "This is not the race the current plan is for")
        source.summaryOnRefresh = recoveringAfterEndedGoal()
        vm.continueWithChange()
        vm.submitRace()
        runCurrent()

        assertEquals(Stage.Unavailable("Choose your next goal on the Plan tab.", title = "No active goal"), vm.stage)
    }

    // MARK: - Failed builds

    @Test
    fun failedBuild_canBeSentAgainAfterARelaunch() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(moved(NextPlanStatus.failed))
        val vm = viewModel()
        assertTrue(vm.change.buildFailed)
        assertNull(vm.change.error)

        source.chooseReplies += started(choice = NextChoice.race)
        source.statusReplies += ApiResult.Success(moved(NextPlanStatus.building))
        vm.retry()
        runCurrent()

        assertEquals(NextPlanRequest.sameRace("2027-05-16", 42_195.0, 13_500), source.chooseRequests.single())
        assertEquals(Stage.Building(kind = BuildKind.SameRace), vm.stage)
    }

    @Test
    fun anOldFailedBuild_isNotOfferedAgain() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(
            moved(NextPlanStatus.failed).copy(created_at = "2027-03-01 09:00:00.123+00")
        )
        val vm = viewModel()
        assertFalse(vm.change.buildFailed)
        assertNull(vm.change.failedRequest)
    }

    @Test
    fun aBuildThatFailsWhileOpen_keepsTheSameRequest() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(moved(NextPlanStatus.building))
        val vm = viewModel()
        source.statusReplies += ApiResult.Success(moved(NextPlanStatus.failed))
        advanceTimeBy(3_000)
        runCurrent()
        assertEquals(Stage.Failed(NextPlanViewModel.BUILD_FAILED, NextChoice.race, BuildKind.SameRace), vm.stage)

        // A refused retry leads to the form for that race.
        source.chooseReplies += ApiResult.Error(400, "The race date must be after today and within a year")
        vm.retry()
        runCurrent()
        assertEquals(NextPlanRequest.sameRace("2027-05-16", 42_195.0, 13_500), source.chooseRequests.single())
        val stage = vm.stage as Stage.Race
        assertEquals(LocalDate.of(2027, 5, 16), stage.form.date)
        assertEquals("The race date must be after today and within a year", stage.error)
    }

    // MARK: - Reveal

    @Test
    fun aReadyPlan_saysWhatSwitchingDoesAfterARelaunch() = runTest(dispatcher) {
        source.goalSummary.value = null
        source.summaryOnRefresh = goal
        source.statusReplies += ApiResult.Success(moved(NextPlanStatus.ready, planVersionId = "pv_9"))
        val vm = viewModel()

        assertEquals(
            Stage.Reveal(
                planVersion("pv_9"),
                kind = BuildKind.SameRace,
                switchSentence = "Your race moves to May 16. The 5 weeks you have trained still count."
            ),
            vm.stage
        )
    }

    @Test
    fun aReadyPlanFromAPush_saysWhatSwitchingDoes() = runTest(dispatcher) {
        source.goalSummary.value = null
        source.summaryOnRefresh = goal
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_9", requestId = "req_7"))
        val vm = viewModel(NextPlanEntry.reveal, requestId = "req_7")

        assertEquals("Vancouver Marathon ends here and moves to past plans.", (vm.stage as Stage.Reveal).switchSentence)
    }

    @Test
    fun aReadyPlan_isNotShownWithoutTheGoalItReplaces() = runTest(dispatcher) {
        source.goalSummary.value = null
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_9", requestId = "req_7"))
        val vm = viewModel(NextPlanEntry.reveal, requestId = "req_7")
        assertEquals(Stage.RevealError(NextPlanViewModel.GOAL_NOT_LOADED, "pv_9"), vm.stage)

        source.summaryOnRefresh = goal
        vm.retry()
        runCurrent()
        assertTrue(vm.stage is Stage.Reveal)
    }

    @Test
    fun choosingSomethingElse_returnsToYourGoal() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(moved(NextPlanStatus.ready, planVersionId = "pv_9"))
        val vm = viewModel()
        vm.chooseSomethingElse()
        assertEquals(goal, vm.change.goal)
    }

    // MARK: - Ending

    @Test
    fun endingTheGoal_asksFirstThenClosesTheScreen() = runTest(dispatcher) {
        val vm = viewModel()
        vm.askToEndGoal()
        assertTrue(vm.change.confirmingEnd)
        vm.keepTraining()
        assertFalse(vm.change.confirmingEnd)
        assertTrue(source.endRequests.isEmpty())

        vm.askToEndGoal()
        vm.endGoal()
        vm.endGoal()
        assertTrue(vm.change.ending)
        vm.back()
        runCurrent()

        assertEquals(listOf("cyc_1"), source.endRequests)
        assertEquals(listOf(Event.Close), events)
    }

    @Test
    fun endingOffline_staysOnTheScreenWithTheError() = runTest(dispatcher) {
        source.endReply = ApiResult.Error(0, "No internet connection. Please check your network.")
        val vm = viewModel()
        vm.askToEndGoal()
        vm.endGoal()
        runCurrent()

        assertEquals("No internet connection. Please check your network.", vm.change.error)
        assertFalse(vm.change.confirmingEnd)
        assertFalse(vm.change.ending)
        assertTrue(events.isEmpty())
    }

    @Test
    fun endingAGoalThatEndedElsewhere_leadsToThePlanTab() = runTest(dispatcher) {
        source.endReply = ApiResult.Error(409, "This goal is not active")
        val vm = viewModel()
        source.summaryOnRefresh = recoveringSummary()
        vm.askToEndGoal()
        vm.endGoal()
        runCurrent()

        assertEquals(Stage.Unavailable("Choose your next goal on the Plan tab.", title = "No active goal"), vm.stage)
    }
}
