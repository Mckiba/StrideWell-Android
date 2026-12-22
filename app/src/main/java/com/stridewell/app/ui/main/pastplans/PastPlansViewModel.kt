package com.stridewell.app.ui.main.pastplans

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stridewell.app.api.ApiResult
import com.stridewell.app.data.PastPlansSource
import com.stridewell.app.data.RecapRepository
import com.stridewell.app.data.SettingsRepository
import com.stridewell.app.model.PastPlan
import com.stridewell.app.model.isRecapPending
import com.stridewell.app.util.Polling
import com.stridewell.app.util.UnitSystem
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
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
class PastPlansViewModel internal constructor(
    private val source: PastPlansSource,
    unitSystem: Flow<UnitSystem>
) : ViewModel() {

    @Inject
    constructor(recapRepository: RecapRepository, settingsRepository: SettingsRepository) : this(
        source = recapRepository,
        unitSystem = settingsRepository.unitSystem
    )

    sealed interface Content {
        data object Loading : Content
        data class Error(val message: String) : Content
        /** [offline] when the list is the copy saved on this device. */
        data class Loaded(val plans: List<PastPlan>, val offline: Boolean = false) : Content
    }

    data class UiState(
        val content: Content = Content.Loading,
        val refreshing: Boolean = false,
        val unitSystem: UnitSystem = UnitSystem.METRIC
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    /** Only the newest load is applied. */
    private var generation = 0

    init {
        viewModelScope.launch {
            unitSystem.collect { unit -> _uiState.update { it.copy(unitSystem = unit) } }
        }
    }

    /**
     * Loads the list, then checks again with a backoff while a recap is being built. Call from
     * the screen each time it becomes visible.
     */
    suspend fun loadAndFollow() {
        load()
        _uiState
            .map { state -> (state.content as? Content.Loaded)?.plans.orEmpty().any { it.isRecapPending } }
            .distinctUntilChanged()
            .collectLatest { pending ->
                if (!pending) return@collectLatest
                Polling.exponentialBackoff(initialMs = 3_000L, maxMs = 20_000L, stepMs = 3_000L) {
                    load()
                    false
                }
            }
    }

    fun retry() {
        viewModelScope.launch {
            _uiState.update { it.copy(content = Content.Loading) }
            load()
        }
    }

    fun pullToRefresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(refreshing = true) }
            load()
            _uiState.update { it.copy(refreshing = false) }
        }
    }

    /** A list already on screen stays when a later load fails. */
    private suspend fun load() {
        val requested = ++generation
        val result = source.pastPlans()
        if (requested != generation) return
        _uiState.update { state ->
            when (result) {
                is ApiResult.Success -> state.copy(content = Content.Loaded(result.data.plans, offline = result.data.fromCache))
                is ApiResult.Error ->
                    if (state.content is Content.Loaded) state else state.copy(content = Content.Error(result.message))
            }
        }
    }
}
