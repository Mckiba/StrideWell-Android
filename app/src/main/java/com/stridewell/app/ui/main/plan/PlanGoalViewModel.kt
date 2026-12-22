package com.stridewell.app.ui.main.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stridewell.app.api.ApiResult
import com.stridewell.app.data.NextPlanRepository
import com.stridewell.app.data.NextPlanSource
import com.stridewell.app.model.NextPlanStatusResponse
import com.stridewell.app.model.hasActiveGoal
import com.stridewell.app.ui.main.nextplan.ActiveBuild
import com.stridewell.app.ui.main.nextplan.GoalRow
import com.stridewell.app.ui.main.nextplan.activeBuild
import com.stridewell.app.ui.main.nextplan.goalRow
import com.stridewell.app.util.Polling
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The "Your goal" row on the Plan tab: the goal, or the plan the athlete asked for instead. */
@HiltViewModel
class PlanGoalViewModel internal constructor(private val source: NextPlanSource) : ViewModel() {

    @Inject
    constructor(nextPlanRepository: NextPlanRepository) : this(source = nextPlanRepository)

    private val requested = MutableStateFlow<NextPlanStatusResponse?>(null)
    private val refreshes = MutableStateFlow(0)

    /** Null while there is no active goal. */
    val row: StateFlow<GoalRow?> =
        combine(source.goalSummary, requested, ::goalRow)
            .stateIn(viewModelScope, SharingStarted.Eagerly, goalRow(source.goalSummary.value, null))

    init {
        viewModelScope.launch { source.planReplaced.collect { requested.value = null } }
    }

    /**
     * Reads the requested plan during a goal and checks it with a backoff while it builds. Call
     * from the tab while it is visible.
     */
    suspend fun followRequestedPlan() {
        source.goalSummary
            .map { summary -> summary?.cycle_id.takeIf { summary?.hasActiveGoal == true } }
            .distinctUntilChanged()
            .combine(refreshes) { activeCycleId, _ -> activeCycleId }
            .collectLatest { activeCycleId ->
                if (activeCycleId == null) {
                    requested.value = null
                    return@collectLatest
                }
                if (check()) return@collectLatest
                Polling.exponentialBackoff(initialMs = POLL_INITIAL_MS, maxMs = POLL_MAX_MS, stepMs = POLL_STEP_MS) {
                    check()
                }
            }
    }

    /** Checks the requested plan again, and keeps following it when it is being built. */
    fun refresh() {
        refreshes.update { it + 1 }
    }

    /** True once the status is known and no build is running. */
    private suspend fun check(): Boolean {
        val status = (source.status() as? ApiResult.Success)?.data ?: return false
        requested.value = status
        return status.activeBuild() != ActiveBuild.Building
    }

    companion object {
        const val POLL_INITIAL_MS = 3_000L
        const val POLL_STEP_MS = 3_000L
        const val POLL_MAX_MS = 30_000L
    }
}
