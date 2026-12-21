package com.stridewell.app.ui.main.recap

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stridewell.app.api.ApiResult
import com.stridewell.app.data.RecapRepository
import com.stridewell.app.data.RecapSource
import com.stridewell.app.data.SettingsRepository
import com.stridewell.app.model.CycleRecap
import com.stridewell.app.model.RaceResult
import com.stridewell.app.model.RaceResultRequest
import com.stridewell.app.model.RaceResultResponse
import com.stridewell.app.model.RecapStatus
import com.stridewell.app.navigation.Route
import com.stridewell.app.util.Polling
import com.stridewell.app.util.UnitSystem
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class GoalRecapViewModel internal constructor(
    cycleId: String,
    private val recapSource: RecapSource,
    unitSystem: Flow<UnitSystem>,
    private val chatEntryMessageFlow: MutableStateFlow<String?>
) : ViewModel() {

    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        recapRepository: RecapRepository,
        settingsRepository: SettingsRepository,
        @Named("chatEntryMessage") chatEntryMessageFlow: MutableStateFlow<String?>
    ) : this(
        cycleId = savedStateHandle.get<String>(Route.GoalRecap.argCycleId).orEmpty(),
        recapSource = recapRepository,
        unitSystem = settingsRepository.unitSystem,
        chatEntryMessageFlow = chatEntryMessageFlow
    )

    sealed interface Content {
        data object Loading : Content
        data object NotFound : Content
        data class Error(val message: String) : Content
        data class Loaded(val recap: CycleRecap) : Content
    }

    enum class EntryMode { LinkRun, FinishTime, DidNotRace }

    sealed interface Candidates {
        data object Loading : Candidates
        data class Loaded(val runs: RaceRunCandidates) : Candidates
        data class Error(val message: String) : Candidates
    }

    data class UiState(
        val content: Content = Content.Loading,
        val unitSystem: UnitSystem = UnitSystem.METRIC,
        val entryMode: EntryMode? = null,
        val candidates: Candidates = Candidates.Loading,
        val submitting: Boolean = false,
        val entryError: String? = null
    ) {
        val recap: CycleRecap? get() = (content as? Content.Loaded)?.recap
    }

    val cycleId: String = cycleId.trim()
    private val hasCycle = this.cycleId.isNotEmpty()

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    /** The result this screen recorded, shown until the rebuilt stats include it. */
    private var recorded: RaceResultResponse? = null

    /**
     * Bumped by every fetch and by a recorded result. A fetched recap is applied only when
     * nothing newer has started since its request went out.
     */
    private var generation = 0

    private var seenConfirmed = false
    private var markSeenJob: Job? = null
    private var candidatesJob: Job? = null

    init {
        viewModelScope.launch {
            unitSystem.collect { unit -> _uiState.update { it.copy(unitSystem = unit) } }
        }
        if (hasCycle) load() else _uiState.update { it.copy(content = Content.NotFound) }
    }

    fun load() {
        if (!hasCycle) return
        viewModelScope.launch {
            if (_uiState.value.recap == null) _uiState.update { it.copy(content = Content.Loading) }
            fetch(showErrors = true)
        }
    }

    /**
     * Re-fetches the recap with a backoff while it is being built. Call from the screen while it
     * is visible; it stops on its own once the recap is ready or failed.
     */
    suspend fun pollWhilePending() {
        _uiState
            .map { it.recap?.status == RecapStatus.pending }
            .distinctUntilChanged()
            .collectLatest { pending ->
                if (!pending) return@collectLatest
                Polling.exponentialBackoff(initialMs = 2_000L, maxMs = 20_000L, stepMs = 3_000L) {
                    fetch(showErrors = false)
                    _uiState.value.recap?.status != RecapStatus.pending
                }
            }
    }

    fun openEntry(mode: EntryMode) {
        _uiState.update { it.copy(entryMode = mode, entryError = null) }
        if (mode == EntryMode.LinkRun && _uiState.value.candidates !is Candidates.Loaded) loadCandidates()
    }

    fun closeEntry() {
        if (_uiState.value.submitting) return
        _uiState.update { it.copy(entryMode = null, entryError = null) }
    }

    fun loadCandidates() {
        val recap = _uiState.value.recap ?: return
        candidatesJob?.cancel()
        candidatesJob = viewModelScope.launch {
            _uiState.update { it.copy(candidates = Candidates.Loading) }
            val raceDate = recap.stats?.goal?.race_date ?: recap.end_date
            val candidates = when (val result = recapSource.raceRunCandidates(raceDate)) {
                is ApiResult.Success -> Candidates.Loaded(raceRunCandidates(result.data, raceDate))
                is ApiResult.Error -> Candidates.Error(result.message)
            }
            _uiState.update { it.copy(candidates = candidates) }
        }
    }

    fun submit(request: RaceResultRequest) {
        if (!hasCycle || _uiState.value.submitting) return
        viewModelScope.launch {
            _uiState.update { it.copy(submitting = true, entryError = null) }
            when (val result = recapSource.recordRaceResult(cycleId, request)) {
                is ApiResult.Success -> {
                    recorded = result.data
                    generation++
                    _uiState.update { state ->
                        state.copy(
                            content = state.recap?.let { Content.Loaded(it.withRecorded(result.data)) } ?: state.content,
                            submitting = false,
                            entryMode = null
                        )
                    }
                }
                is ApiResult.Error -> {
                    _uiState.update { it.copy(submitting = false, entryError = raceResultErrorMessage(result)) }
                    if (result.status == 409) fetch(showErrors = false)
                }
            }
        }
    }

    /** Hands a prompt to the chat tab; the screen then returns to Main. */
    fun askCoach() {
        val recap = _uiState.value.recap ?: return
        chatEntryMessageFlow.value = askCoachPrompt(recap).second
    }

    private suspend fun fetch(showErrors: Boolean) {
        val requested = ++generation
        val result = recapSource.recap(cycleId)
        if (requested != generation) return
        when (result) {
            is ApiResult.Success -> {
                val recap = mergeRecorded(result.data)
                _uiState.update { it.copy(content = Content.Loaded(recap)) }
                markSeenIfNeeded(recap)
            }
            is ApiResult.Error -> if (showErrors || _uiState.value.recap == null) {
                _uiState.update {
                    it.copy(content = if (result.status == 404) Content.NotFound else Content.Error(result.message))
                }
            }
        }
    }

    /**
     * Keeps the recorded result on screen until a fetched recap carries rebuilt stats that
     * include it. A recap fetched from before the result was saved stays pending, so polling goes on.
     */
    private fun mergeRecorded(recap: CycleRecap): CycleRecap {
        val local = recorded ?: return recap
        if (recap.hasRebuiltResult()) {
            recorded = null
            return recap
        }
        val merged = recap.withRecorded(local)
        if (recap.race_result == RaceResult.pending) return merged
        return merged.copy(status = recap.status, narrative = recap.narrative)
    }

    /** Marks the recap seen once. A failed attempt is retried on the next fetch. */
    private fun markSeenIfNeeded(recap: CycleRecap) {
        if (seenConfirmed || markSeenJob?.isActive == true) return
        if (recap.seen_at != null) {
            seenConfirmed = true
            return
        }
        markSeenJob = viewModelScope.launch {
            val result = recapSource.markSeen(cycleId)
            seenConfirmed = result is ApiResult.Success || (result as? ApiResult.Error)?.status == 404
        }
    }

    private fun raceResultErrorMessage(error: ApiResult.Error): String = when (error.status) {
        0 -> error.message
        400 -> "Check the result and try again."
        404 -> "This recap is no longer available."
        409 -> "Your race result is already recorded."
        422 -> "We couldn't find that run. Pick another one."
        else -> "Something went wrong. Please try again."
    }
}

private fun CycleRecap.hasRebuiltResult(): Boolean {
    val result = stats?.goal?.race_result
    return result != null && result != RaceResult.pending
}

/** Seconds per km over the race distance, to 0.1 s, as the rebuilt stats will have it. */
internal fun racePace(finishS: Int, distanceM: Double?): Double? {
    if (distanceM == null || distanceM <= 0 || finishS <= 0) return null
    return Math.round(finishS / (distanceM / 1000) * 10) / 10.0
}

/** The recap with a just-recorded race result applied, ahead of the rebuilt stats. */
internal fun CycleRecap.withRecorded(result: RaceResultResponse): CycleRecap {
    val goal = stats?.goal
    val finish = result.finish_time_s
    val updatedGoal = goal?.copy(
        race_result = result.race_result,
        did_not_race_reason = result.did_not_race_reason,
        finish_time_s = finish,
        goal_met = result.goal_met,
        margin_s = if (goal.goal_time_s != null && finish != null) goal.goal_time_s - finish else null,
        avg_pace_s_per_km = finish?.let { racePace(it, goal.distance_m) },
        splits = emptyList(),
        negative_split = null
    )
    return copy(
        status = result.recap_status ?: RecapStatus.pending,
        race_result = result.race_result,
        did_not_race_reason = result.did_not_race_reason,
        headline = result.headline ?: headline,
        message = result.message ?: message,
        narrative = null,
        stats = stats?.copy(goal = updatedGoal ?: stats.goal)
    )
}
