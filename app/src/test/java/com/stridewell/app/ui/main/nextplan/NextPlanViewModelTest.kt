package com.stridewell.app.ui.main.nextplan

import com.stridewell.app.api.ApiResult
import com.stridewell.app.model.ConfirmNextPlanResponse
import com.stridewell.app.model.NextChoice
import com.stridewell.app.model.NextPlanChoiceResponse
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.model.NextPlanStatus
import com.stridewell.app.navigation.NextPlanEntry
import com.stridewell.app.ui.main.nextplan.NextPlanViewModel.Event
import com.stridewell.app.ui.main.nextplan.NextPlanViewModel.Stage
import com.stridewell.app.ui.main.recap.RecapPreviewData
import com.stridewell.app.util.UnitSystem
import java.time.LocalDate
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NextPlanViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val source = FakeNextPlanSource(recoveringSummary())
    private val recaps = StubRecapSource(RecapPreviewData.ready.copy(cycle_id = "cyc_1"))
    private val today = LocalDate.of(2026, 12, 21)
    private val events = mutableListOf<Event>()
    private var choiceSent = false

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(
        entry: NextPlanEntry,
        requestId: String? = null,
        restored: Boolean = false,
        poll: Boolean = true
    ): NextPlanViewModel {
        val vm = NextPlanViewModel(
            entry = entry,
            cycleId = "cyc_1",
            requestId = requestId,
            source = source,
            recapSource = recaps,
            unitSystem = flowOf(UnitSystem.METRIC),
            today = { today },
            restored = restored,
            onChoiceSent = { choiceSent = true }
        )
        backgroundScope.launch { vm.events.collect { events += it } }
        if (poll) backgroundScope.launch { vm.pollWhileBuilding() }
        runCurrent()
        return vm
    }

    private val NextPlanViewModel.stage: Stage get() = uiState.value.stage

    /** Runs everything due within the next [ms]. */
    private fun TestScope.wait(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    // MARK: - Fitness and polling

    @Test
    fun fitness_postsTheChoiceAndPollsWithBackoffUntilReady() = runTest(dispatcher) {
        source.chooseReplies += started()
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.building))
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.building))
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_9"))
        val vm = viewModel(NextPlanEntry.fitness)

        assertEquals(listOf(NextPlanRequest.fitness()), source.chooseRequests)
        assertTrue(choiceSent)
        assertEquals(Stage.Building(), vm.stage)

        wait(2_999)
        assertEquals(0, source.statusCalls)
        wait(1)
        assertEquals(1, source.statusCalls)
        // The delay grows by 2 s each time.
        wait(4_999)
        assertEquals(1, source.statusCalls)
        wait(1)
        assertEquals(2, source.statusCalls)
        wait(7_000)
        assertEquals(3, source.statusCalls)

        assertEquals(Stage.Reveal(planVersion("pv_9")), vm.stage)
        assertEquals(listOf("pv_9"), source.versionRequests)

        // Polling stops once the plan is ready.
        wait(60_000)
        assertEquals(3, source.statusCalls)
    }

    @Test
    fun polling_keepsGoingThroughStatusErrors() = runTest(dispatcher) {
        source.chooseReplies += started()
        source.statusReplies += ApiResult.Error(0, "No internet connection. Please check your network.")
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_9"))
        val vm = viewModel(NextPlanEntry.fitness)

        wait(3_000)
        assertEquals(Stage.Building(), vm.stage)
        wait(5_000)
        assertEquals(Stage.Reveal(planVersion("pv_9")), vm.stage)
    }

    @Test
    fun polling_stopsAfterRepeatedStatusErrors_andRetryResumes() = runTest(dispatcher) {
        val offline = ApiResult.Error(0, "No internet connection. Please check your network.")
        source.chooseReplies += started()
        repeat(3) { source.statusReplies += offline }
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_9"))
        val vm = viewModel(NextPlanEntry.fitness)

        wait(15_000) // checks at 3s, 8s and 15s all fail
        assertEquals(
            Stage.Building(error = NextPlanViewModel.STATUS_UNREACHABLE, checkFailed = true),
            vm.stage
        )
        wait(60_000)
        assertEquals(3, source.statusCalls)

        vm.retry()
        wait(3_000)
        assertEquals(Stage.Reveal(planVersion("pv_9")), vm.stage)
        // Retry checks again rather than sending the choice a second time.
        assertEquals(1, source.chooseRequests.size)
    }

    @Test
    fun polling_runsOnlyWhileTheScreenCollects() = runTest(dispatcher) {
        source.chooseReplies += started()
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.building))
        val vm = viewModel(NextPlanEntry.fitness, poll = false)

        wait(60_000)
        assertEquals(0, source.statusCalls)

        val job = backgroundScope.launch { vm.pollWhileBuilding() }
        wait(3_000)
        assertEquals(1, source.statusCalls)
        job.cancel()
        wait(60_000)
        assertEquals(1, source.statusCalls)
    }

    @Test
    fun failedBuild_retryPostsTheSameChoiceAgain() = runTest(dispatcher) {
        source.chooseReplies += started()
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.failed))
        val vm = viewModel(NextPlanEntry.fitness)

        wait(3_000)
        assertEquals(Stage.Failed(NextPlanViewModel.BUILD_FAILED, NextChoice.fitness), vm.stage)

        source.chooseReplies += started(requestId = "req_2")
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.building, requestId = "req_2"))
        vm.retry()
        runCurrent()

        assertEquals(listOf(NextPlanRequest.fitness(), NextPlanRequest.fitness()), source.chooseRequests)
        assertEquals(Stage.Building(), vm.stage)
    }

    @Test
    fun unavailableQueue_showsTheErrorWithRetry() = runTest(dispatcher) {
        source.chooseReplies += ApiResult.Error(503, "Could not start building the plan, try again")
        val vm = viewModel(NextPlanEntry.fitness)

        val stage = vm.stage as Stage.Building
        assertEquals("Couldn't start building your plan. Please try again.", stage.error)
        wait(60_000)
        assertEquals(0, source.statusCalls)

        source.chooseReplies += started()
        vm.retry()
        runCurrent()
        assertEquals(2, source.chooseRequests.size)
        assertEquals(Stage.Building(), vm.stage)
    }

    // MARK: - Conflicts and resume

    @Test
    fun conflictWhileBuilding_resumesTheRunningBuild() = runTest(dispatcher) {
        source.chooseReplies += ApiResult.Error(409, "A plan is already being built")
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.building, choice = NextChoice.race))
        val vm = viewModel(NextPlanEntry.fitness)

        assertEquals(Stage.Building(), vm.stage)
        assertEquals(1, source.statusCalls)
    }

    @Test
    fun conflictAfterTheBuildFinished_opensTheReadyPlan() = runTest(dispatcher) {
        source.chooseReplies += ApiResult.Error(409, "A plan is already being built")
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_3"))
        val vm = viewModel(NextPlanEntry.fitness)

        assertEquals(Stage.Reveal(planVersion("pv_3")), vm.stage)
    }

    @Test
    fun conflictWhenNoLongerRecovering_isUnavailableAndRefreshesGoalSummary() = runTest(dispatcher) {
        source.chooseReplies += ApiResult.Error(409, "There is no completed goal to follow")
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.confirmed, planVersionId = "pv_1"))
        source.summaryOnRefresh = activeGoalSummary()
        val vm = viewModel(NextPlanEntry.fitness)

        assertEquals(Stage.Unavailable(NextPlanViewModel.NOT_ELIGIBLE), vm.stage)
        assertTrue(source.refreshCalls > 0)

        vm.exitToHome()
        runCurrent()
        assertEquals(listOf(Event.ExitToHome), events)
    }

    @Test
    fun choose_resumesABuildingPlan() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.building))
        val vm = viewModel(NextPlanEntry.choose)

        assertEquals(Stage.Building(), vm.stage)
        assertTrue(source.chooseRequests.isEmpty())
    }

    @Test
    fun choose_resumesAReadyPlan() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_5"))
        val vm = viewModel(NextPlanEntry.choose)

        assertEquals(Stage.Reveal(planVersion("pv_5")), vm.stage)
    }

    @Test
    fun choose_withNothingRequested_showsTheOptionsWithTheCoachsPick() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.none))
        val vm = viewModel(NextPlanEntry.choose)

        val options = (vm.stage as Stage.Choose).options
        assertEquals(NextChoice.race, options.suggestion)
        assertEquals(NextChoice.race, options.selection)
    }

    @Test
    fun choose_afterAFailedBuild_saysSoOnTheOptions() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.failed))
        val vm = viewModel(NextPlanEntry.choose)

        assertEquals(NextPlanViewModel.LAST_BUILD_FAILED, (vm.stage as Stage.Choose).options.error)
    }

    @Test
    fun restoredEntry_resumesInsteadOfSendingTheChoiceAgain() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_5"))
        val vm = viewModel(NextPlanEntry.fitness, restored = true)

        assertTrue(source.chooseRequests.isEmpty())
        assertEquals(Stage.Reveal(planVersion("pv_5")), vm.stage)
    }

    // MARK: - Options

    @Test
    fun options_maintainIsRecordedInPlace() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.none))
        val vm = viewModel(NextPlanEntry.choose)
        source.chooseReplies += ApiResult.Success(NextPlanChoiceResponse(choice = NextChoice.maintain, status = "recorded"))

        vm.select(NextChoice.maintain)
        vm.continueWithSelection()
        runCurrent()

        assertEquals(listOf(NextPlanRequest.maintain()), source.chooseRequests)
        val options = (vm.stage as Stage.Choose).options
        assertTrue(options.showsMaintainConfirmation)
        assertTrue(events.isEmpty())
    }

    @Test
    fun options_raceOpensTheFormAndBackReturnsToTheOptions() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.none))
        val vm = viewModel(NextPlanEntry.choose)

        vm.continueWithSelection()
        assertTrue(vm.stage is Stage.Race)

        vm.back()
        assertTrue(vm.stage is Stage.Choose)
        assertTrue(events.isEmpty())

        vm.back()
        runCurrent()
        assertEquals(listOf(Event.Close), events)
    }

    // MARK: - Race goal

    @Test
    fun race_checksTheDateBeforeSending() = runTest(dispatcher) {
        val vm = viewModel(NextPlanEntry.race)

        vm.submitRace()
        assertEquals("Pick a race date.", (vm.stage as Stage.Race).error)

        vm.updateRace { it.copy(date = today) }
        vm.submitRace()
        assertEquals("Pick a race date after today.", (vm.stage as Stage.Race).error)

        vm.updateRace { it.copy(date = today.plusDays(366)) }
        vm.submitRace()
        assertEquals("Pick a race date within the next year.", (vm.stage as Stage.Race).error)
        assertTrue(source.chooseRequests.isEmpty())
    }

    @Test
    fun race_showsTheServersRejection() = runTest(dispatcher) {
        val vm = viewModel(NextPlanEntry.race)
        source.chooseReplies += ApiResult.Error(400, "The race date must be after today and within a year")

        vm.updateRace { it.copy(date = today.plusDays(1), distanceM = 10_000.0) }
        vm.submitRace()
        runCurrent()

        val stage = vm.stage as Stage.Race
        assertEquals("The race date must be after today and within a year", stage.error)
        assertFalse(stage.submitting)
        assertEquals(
            NextPlanRequest.race(date = "2026-12-22", distanceM = 10_000.0),
            source.chooseRequests.single()
        )
    }

    @Test
    fun race_sendsTheGoalThenBuilds() = runTest(dispatcher) {
        val vm = viewModel(NextPlanEntry.race)
        source.chooseReplies += started(choice = NextChoice.race)

        vm.updateRace {
            it.copy(date = today.plusWeeks(12), distanceM = 42_195.0, hours = "3", minutes = "30", name = "  City Marathon ")
        }
        vm.submitRace()
        runCurrent()

        assertEquals(
            NextPlanRequest.race(date = "2027-03-15", distanceM = 42_195.0, goalTimeS = 12_600, name = "City Marathon"),
            source.chooseRequests.single()
        )
        assertEquals(Stage.Building(), vm.stage)
    }

    @Test
    fun race_prefillsAPostponedRace() = runTest(dispatcher) {
        recaps.recap = RecapPreviewData.postponed.copy(cycle_id = "cyc_1")
        val vm = viewModel(NextPlanEntry.race)

        val form = (vm.stage as Stage.Race).form
        assertEquals(21_097.0, form.distanceM, 0.0)
        assertEquals(Triple("1", "40", "00"), Triple(form.hours, form.minutes, form.seconds))
        assertEquals("Lake Sammamish Half Marathon", form.name)
        assertEquals(null, form.date)
    }

    @Test
    fun race_failedBuildRetryPostsTheSameRace() = runTest(dispatcher) {
        val vm = viewModel(NextPlanEntry.race)
        source.chooseReplies += started(choice = NextChoice.race)
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.failed, choice = NextChoice.race))
        vm.updateRace { it.copy(date = today.plusWeeks(8)) }
        vm.submitRace()
        runCurrent()
        wait(3_000)
        assertTrue(vm.stage is Stage.Failed)

        source.chooseReplies += started(choice = NextChoice.race, requestId = "req_2")
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.building, requestId = "req_2"))
        vm.retry()
        runCurrent()

        assertEquals(2, source.chooseRequests.size)
        assertEquals(source.chooseRequests[0], source.chooseRequests[1])
    }

    // MARK: - Reveal and confirm

    @Test
    fun confirm_postsThePlanAndReturnsHome() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_5"))
        val vm = viewModel(NextPlanEntry.choose)

        vm.confirm()
        runCurrent()

        assertEquals(listOf("pv_5"), source.confirmRequests)
        assertEquals(listOf("pv_5"), source.reloads)
        assertEquals(listOf(Event.ExitToHome), events)
    }

    @Test
    fun confirmConflict_withANewerReadyPlan_showsThatPlan() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_5"))
        val vm = viewModel(NextPlanEntry.choose)
        source.confirmReply = ApiResult.Error(400, "plan_version_id does not match the ready plan")
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_6", requestId = "req_2"))

        vm.confirm()
        runCurrent()

        assertEquals(Stage.Reveal(planVersion("pv_6"), confirmError = NextPlanViewModel.PLAN_CHANGED), vm.stage)
        assertTrue(events.isEmpty())
    }

    @Test
    fun confirmConflict_alreadyConfirmed_reloadsAndReturnsHome() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_5"))
        val vm = viewModel(NextPlanEntry.choose)
        source.confirmReply = ApiResult.Error(409, "The plan is not ready to confirm")
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.confirmed, planVersionId = "pv_5"))

        vm.confirm()
        runCurrent()

        assertEquals(listOf("pv_5"), source.reloads)
        assertEquals(listOf(Event.ExitToHome), events)
    }

    @Test
    fun confirmOffline_keepsThePlanWithTheError() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_5"))
        val vm = viewModel(NextPlanEntry.choose)
        source.confirmReply = ApiResult.Error(0, "No internet connection. Please check your network.")

        vm.confirm()
        runCurrent()

        assertEquals(
            Stage.Reveal(planVersion("pv_5"), confirmError = "No internet connection. Please check your network."),
            vm.stage
        )
    }

    @Test
    fun confirm_ignoresASecondTapWhileConfirming() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_5"))
        source.confirmReply = ApiResult.Success(ConfirmNextPlanResponse(status = "confirmed", plan_version_id = "pv_5"))
        val vm = viewModel(NextPlanEntry.choose)

        vm.confirm()
        vm.confirm()
        runCurrent()

        assertEquals(1, source.confirmRequests.size)
    }

    // MARK: - Push

    @Test
    fun push_opensTheReadyPlan() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_5", requestId = "req_7"))
        val vm = viewModel(NextPlanEntry.reveal, requestId = "req_7")

        assertEquals(Stage.Reveal(planVersion("pv_5")), vm.stage)
        assertTrue(events.isEmpty())
    }

    @Test
    fun push_forARequestNoLongerReady_goesHome() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.confirmed, planVersionId = "pv_5", requestId = "req_7"))
        viewModel(NextPlanEntry.reveal, requestId = "req_7")

        assertEquals(listOf(Event.ExitToHome), events)
        assertTrue(source.versionRequests.isEmpty())
    }

    @Test
    fun push_forAnOlderRequest_goesHome() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_8", requestId = "req_8"))
        viewModel(NextPlanEntry.reveal, requestId = "req_7")

        assertEquals(listOf(Event.ExitToHome), events)
    }
}
