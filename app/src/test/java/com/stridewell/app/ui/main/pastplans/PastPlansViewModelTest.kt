package com.stridewell.app.ui.main.pastplans

import com.stridewell.app.api.ApiResult
import com.stridewell.app.data.PastPlans
import com.stridewell.app.data.PastPlansSource
import com.stridewell.app.model.PastPlan
import com.stridewell.app.ui.main.pastplans.PastPlansViewModel.Content
import com.stridewell.app.util.UnitSystem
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
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PastPlansViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val ready = PastPlan(cycle_id = "cyc_1", recap_status = "ready", distance_m = 10_000.0, runs = 2)
    private val pending = ready.copy(recap_status = "pending", distance_m = null, runs = null)
    private val offline = ApiResult.Error(0, "No internet connection. Please check your network.")

    private val replies = ArrayDeque<ApiResult<PastPlans>>()
    private var calls = 0
    private val source = object : PastPlansSource {
        private var last: ApiResult<PastPlans> = ApiResult.Success(PastPlans(emptyList()))
        override suspend fun pastPlans(): ApiResult<PastPlans> {
            calls++
            replies.removeFirstOrNull()?.let { last = it }
            return last
        }
    }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun loaded(vararg plans: PastPlan, fromCache: Boolean = false) =
        ApiResult.Success(PastPlans(plans.toList(), fromCache))

    private fun TestScope.visibleViewModel(): PastPlansViewModel {
        val vm = PastPlansViewModel(source, flowOf(UnitSystem.METRIC))
        assertEquals(Content.Loading, vm.uiState.value.content)
        backgroundScope.launch { vm.loadAndFollow() }
        runCurrent()
        return vm
    }

    private val PastPlansViewModel.content: Content get() = uiState.value.content

    @Test
    fun loadsTheList_andStopsThere() = runTest(dispatcher) {
        replies += loaded(ready)
        val vm = visibleViewModel()
        assertEquals(Content.Loaded(listOf(ready)), vm.content)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(1, calls)
    }

    @Test
    fun noPlans_isAnEmptyList() = runTest(dispatcher) {
        assertEquals(Content.Loaded(emptyList()), visibleViewModel().content)
    }

    @Test
    fun aRecapBeingBuilt_isCheckedUntilItsNumbersAreIn() = runTest(dispatcher) {
        replies += loaded(pending)
        replies += loaded(pending)
        replies += loaded(ready)
        val vm = visibleViewModel()
        assertEquals(Content.Loaded(listOf(pending)), vm.content)

        advanceTimeBy(9_000)
        runCurrent()
        assertEquals(Content.Loaded(listOf(ready)), vm.content)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(3, calls)
    }

    @Test
    fun offlineWithoutASavedList_showsTheErrorAndRetries() = runTest(dispatcher) {
        replies += offline
        val vm = visibleViewModel()
        assertEquals(Content.Error(offline.message), vm.content)

        replies += loaded(ready)
        vm.retry()
        runCurrent()
        assertEquals(Content.Loaded(listOf(ready)), vm.content)
    }

    @Test
    fun aSavedList_isMarkedOffline() = runTest(dispatcher) {
        replies += loaded(ready, fromCache = true)
        assertEquals(Content.Loaded(listOf(ready), offline = true), visibleViewModel().content)
    }

    @Test
    fun aFailedRefresh_keepsTheList() = runTest(dispatcher) {
        replies += loaded(ready)
        val vm = visibleViewModel()
        replies += ApiResult.Error(500, "Internal error")
        vm.pullToRefresh()
        runCurrent()
        assertEquals(Content.Loaded(listOf(ready)), vm.content)
        assertFalse(vm.uiState.value.refreshing)
    }
}
