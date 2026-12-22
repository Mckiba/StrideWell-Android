package com.stridewell.app.ui.main.plan

import com.stridewell.app.api.ApiResult
import com.stridewell.app.model.NextPlanStatus
import com.stridewell.app.ui.main.nextplan.FakeNextPlanSource
import com.stridewell.app.ui.main.nextplan.raceGoalSummary
import com.stridewell.app.ui.main.nextplan.recoveringSummary
import com.stridewell.app.ui.main.nextplan.status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlanGoalViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val source = FakeNextPlanSource(raceGoalSummary())

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.visibleViewModel(): PlanGoalViewModel {
        val vm = PlanGoalViewModel(source)
        backgroundScope.launch { vm.followRequestedPlan() }
        runCurrent()
        return vm
    }

    private val PlanGoalViewModel.title: String? get() = row.value?.title

    @Test
    fun duringAGoal_theRowFollowsTheRequestedPlan() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.building))
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_2"))
        val vm = visibleViewModel()
        assertEquals("Your next plan is being built", vm.title)

        advanceTimeBy(3_000)
        runCurrent()
        assertEquals("Your next plan is ready", vm.title)

        // Nothing left to wait for.
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(2, source.statusCalls)
    }

    @Test
    fun withoutARequest_theRowIsTheGoal() = runTest(dispatcher) {
        val vm = visibleViewModel()
        assertEquals("Vancouver Marathon", vm.title)
        assertEquals(1, source.statusCalls)
    }

    @Test
    fun aFailedStatusCheck_isTriedAgain() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Error(0, "No internet connection. Please check your network.")
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_2"))
        val vm = visibleViewModel()
        assertEquals("Vancouver Marathon", vm.title)

        advanceTimeBy(3_000)
        runCurrent()
        assertEquals("Your next plan is ready", vm.title)
    }

    @Test
    fun whileRecovering_thereIsNoRowAndNoCheck() = runTest(dispatcher) {
        source.goalSummary.value = recoveringSummary()
        val vm = visibleViewModel()
        assertNull(vm.row.value)
        assertEquals(0, source.statusCalls)
    }

    @Test
    fun aConfirmedPlan_clearsTheReadyRow() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_2"))
        val vm = visibleViewModel()
        assertEquals("Your next plan is ready", vm.title)

        source.planReplaced.emit(Unit)
        runCurrent()
        assertEquals("Vancouver Marathon", vm.title)
    }

    @Test
    fun refresh_findsAPlanRequestedElsewhereAndFollowsIt() = runTest(dispatcher) {
        val vm = visibleViewModel()
        assertEquals("Vancouver Marathon", vm.title)

        source.statusReplies += ApiResult.Success(status(NextPlanStatus.building))
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_2"))
        vm.refresh()
        runCurrent()
        assertEquals("Your next plan is being built", vm.title)

        advanceTimeBy(3_000)
        runCurrent()
        assertEquals("Your next plan is ready", vm.title)
        assertEquals(3, source.statusCalls)
    }

    @Test
    fun aFailedRefresh_keepsTheRow() = runTest(dispatcher) {
        source.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_2"))
        val vm = visibleViewModel()
        source.statusReplies += ApiResult.Error(0, "No internet connection. Please check your network.")
        vm.refresh()
        runCurrent()
        assertEquals("Your next plan is ready", vm.title)
    }

    @Test
    fun refreshWhileRecovering_checksNothing() = runTest(dispatcher) {
        source.goalSummary.value = recoveringSummary()
        val vm = visibleViewModel()
        vm.refresh()
        runCurrent()
        assertEquals(0, source.statusCalls)
    }
}
