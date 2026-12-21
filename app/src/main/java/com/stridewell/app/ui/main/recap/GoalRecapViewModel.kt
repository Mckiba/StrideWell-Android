package com.stridewell.app.ui.main.recap

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stridewell.app.api.ApiResult
import com.stridewell.app.data.RecapRepository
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class GoalRecapViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val recapRepository: RecapRepository,
    settingsRepository: SettingsRepository,
    @Named("chatEntryMessage") private val chatEntryMessageFlow: MutableStateFlow<String?>
) : ViewModel() {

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

    val cycleId: String = savedStateHandle.get<String>(Route.GoalRecap.argCycleId).orEmpty()

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    /** The result this screen recorded, shown until the rebuilt stats include it. */
    private var recorded: RaceResultResponse? = null
    private var seenSent = false

    init {
        viewModelScope.launch {
            settingsRepository.unitSystem.collect { unit -> _uiState.update { it.copy(unitSystem = unit) } }
        }
        load()
    }

    fun load() {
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
        viewModelScope.launch {
            _uiState.update { it.copy(candidates = Candidates.Loading) }
            val raceDate = recap.stats?.goal?.race_date ?: recap.end_date
            val candidates = when (val result = recapRepository.raceRunCandidates(raceDate)) {
                is ApiResult.Success -> Candidates.Loaded(raceRunCandidates(result.data, raceDate))
                is ApiResult.Error -> Candidates.Error(result.message)
            }
            _uiState.update { it.copy(candidates = candidates) }
        }
    }

    fun submit(request: RaceResultRequest) {
        if (_uiState.value.submitting) return
        viewModelScope.launch {
            _uiState.update { it.copy(submitting = true, entryError = null) }
            when (val result = recapRepository.recordRaceResult(cycleId, request)) {
                is ApiResult.Success -> {
                    recorded = result.data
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
        when (val result = recapRepository.recap(cycleId)) {
            is ApiResult.Success -> {
                val recap = mergeRecorded(result.data)
                _uiState.update { it.copy(content = Content.Loaded(recap)) }
                if (!seenSent && recap.seen_at == null) {
                    seenSent = true
                    recapRepository.markSeen(cycleId)
                }
            }
            is ApiResult.Error -> if (showErrors || _uiState.value.recap == null) {
                _uiState.update {
                    it.copy(content = if (result.status == 404) Content.NotFound else Content.Error(result.message))
                }
            }
        }
    }

    /** Keeps the recorded result on screen while the server is still rebuilding the stats. */
    private fun mergeRecorded(recap: CycleRecap): CycleRecap {
        val local = recorded ?: return recap
        if (recap.stats?.goal?.race_result != RaceResult.pending || recap.race_result == RaceResult.pending) {
            recorded = null
            return recap
        }
        return recap.withRecorded(local)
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
        avg_pace_s_per_km = null,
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
