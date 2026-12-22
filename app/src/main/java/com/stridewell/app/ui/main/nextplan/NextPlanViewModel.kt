package com.stridewell.app.ui.main.nextplan

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stridewell.app.api.ApiResult
import com.stridewell.app.data.NextPlanRepository
import com.stridewell.app.data.NextPlanSource
import com.stridewell.app.data.RecapRepository
import com.stridewell.app.data.RecapSource
import com.stridewell.app.data.SettingsRepository
import com.stridewell.app.model.CycleRecap
import com.stridewell.app.model.NextChoice
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.model.NextPlanStatusResponse
import com.stridewell.app.model.PlanVersionResponse
import com.stridewell.app.model.recoveringFromCycleId
import com.stridewell.app.navigation.NextPlanEntry
import com.stridewell.app.navigation.Route
import com.stridewell.app.util.Polling
import com.stridewell.app.util.UnitSystem
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The "What's next" flow: choose, race goal, build, reveal and confirm. A new goal plan is
 * applied only when the athlete confirms it.
 */
@HiltViewModel
class NextPlanViewModel internal constructor(
    private val entry: NextPlanEntry,
    cycleId: String?,
    private val requestId: String?,
    private val source: NextPlanSource,
    private val recapSource: RecapSource,
    unitSystem: Flow<UnitSystem>,
    private val today: () -> LocalDate = LocalDate::now,
    /** True when this entry already sent its choice before the process was recreated. */
    restored: Boolean = false,
    private val onChoiceSent: () -> Unit = {}
) : ViewModel() {

    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        nextPlanRepository: NextPlanRepository,
        recapRepository: RecapRepository,
        settingsRepository: SettingsRepository
    ) : this(
        entry = NextPlanEntry.from(savedStateHandle.get<String>(Route.NextPlan.argEntry)),
        cycleId = savedStateHandle.get<String>(Route.NextPlan.argCycleId),
        requestId = savedStateHandle.get<String>(Route.NextPlan.argRequestId),
        source = nextPlanRepository,
        recapSource = recapRepository,
        unitSystem = settingsRepository.unitSystem,
        restored = savedStateHandle.get<Boolean>(KEY_CHOICE_SENT) == true,
        onChoiceSent = { savedStateHandle[KEY_CHOICE_SENT] = true }
    )

    sealed interface Stage {
        data object Loading : Stage
        data class Choose(val options: WhatsNextState) : Stage
        data class Race(val form: RaceGoalForm, val submitting: Boolean = false, val error: String? = null) : Stage
        /**
         * [starting] while the choice is being sent; [error] when sending it failed, or when
         * [checkFailed], when the build's status could not be read several times in a row.
         */
        data class Building(
            val starting: Boolean = false,
            val error: String? = null,
            val checkFailed: Boolean = false
        ) : Stage
        data class Failed(val message: String, val choice: NextChoice?) : Stage
        data object RevealLoading : Stage
        /** [planVersionId] is null when the plan's status could not be read. */
        data class RevealError(val message: String, val planVersionId: String?) : Stage
        data class Reveal(
            val plan: PlanVersionResponse,
            val confirming: Boolean = false,
            val confirmError: String? = null
        ) : Stage
        data class Unavailable(val message: String) : Stage
    }

    enum class Event { Close, ExitToHome }

    data class UiState(
        val stage: Stage = Stage.Loading,
        val unitSystem: UnitSystem = UnitSystem.METRIC
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _events = Channel<Event>(Channel.BUFFERED)
    val events: Flow<Event> = _events.receiveAsFlow()

    private val stage: Stage get() = _uiState.value.stage

    private val recapCycleId: String? =
        cycleId?.trim()?.takeIf { it.isNotEmpty() } ?: source.goalSummary.value?.recoveringFromCycleId()

    private var recap: CycleRecap? = null
    private var options = WhatsNextState()
    private var raceForm = RaceGoalForm()
    private var lastRequest: NextPlanRequest? = null
    private var statusFailures = 0

    /** True when the race form was opened from the options, so back returns to them. */
    private var raceFromOptions = false

    init {
        viewModelScope.launch {
            unitSystem.collect { unit -> _uiState.update { it.copy(unitSystem = unit) } }
        }
        recapCycleId?.let { id -> viewModelScope.launch { loadRecap(id) } }
        when {
            entry == NextPlanEntry.reveal -> viewModelScope.launch { openReadyPlan() }
            restored || entry == NextPlanEntry.choose -> viewModelScope.launch { resumeOrChoose() }
            entry == NextPlanEntry.race -> setStage(Stage.Race(raceForm))
            entry == NextPlanEntry.fitness -> start(NextPlanRequest.fitness())
        }
    }

    // MARK: - Polling

    /**
     * Checks the build with a backoff while it runs. Call from the screen while it is visible;
     * it stops on its own once the plan is ready or the build failed.
     */
    suspend fun pollWhileBuilding() {
        _uiState
            .map { it.stage.isPolling }
            .distinctUntilChanged()
            .collectLatest { polling ->
                if (!polling) return@collectLatest
                statusFailures = 0
                Polling.exponentialBackoff(initialMs = POLL_INITIAL_MS, maxMs = POLL_MAX_MS, stepMs = POLL_STEP_MS) {
                    checkBuild()
                }
            }
    }

    private val Stage.isPolling: Boolean
        get() = this is Stage.Building && !starting && error == null

    /**
     * True once the build has left `building`. The follow-up is launched on its own: the stage
     * change it makes ends this poll, which would otherwise cancel it.
     */
    private suspend fun checkBuild(): Boolean {
        val status = when (val result = source.status()) {
            is ApiResult.Success -> result.data
            is ApiResult.Error -> {
                if (++statusFailures < MAX_STATUS_FAILURES) return false
                viewModelScope.launch {
                    if (stage.isPolling) setStage(Stage.Building(error = STATUS_UNREACHABLE, checkFailed = true))
                }
                return true
            }
        }
        statusFailures = 0
        if (status.progress() == BuildProgress.Building) return false
        viewModelScope.launch { if (stage.isPolling) follow(status) }
        return true
    }

    // MARK: - Options

    fun select(choice: NextChoice) {
        options = options.copy(selected = choice, error = null)
        showOptions()
    }

    /** Continue on the options: race opens the form, fitness starts a build, maintain is recorded here. */
    fun continueWithSelection() {
        when (options.selection) {
            NextChoice.race -> {
                raceFromOptions = true
                setStage(Stage.Race(raceForm))
            }
            NextChoice.fitness -> start(NextPlanRequest.fitness())
            NextChoice.maintain -> recordMaintain()
            null -> Unit
        }
    }

    private fun recordMaintain() {
        if (options.submitting) return
        options = options.copy(submitting = true, error = null)
        showOptions()
        viewModelScope.launch {
            val outcome = source.submitChoice(NextPlanRequest.maintain())
            options = options.copy(submitting = false)
            when (outcome) {
                ChoiceOutcome.Recorded -> {
                    options = options.copy(maintainRecorded = true)
                    showOptions()
                }
                is ChoiceOutcome.InProgress -> follow(outcome.status)
                ChoiceOutcome.NotEligible -> unavailable(NOT_ELIGIBLE)
                is ChoiceOutcome.Rejected -> showOptions(error = outcome.message)
                is ChoiceOutcome.Failed -> showOptions(error = outcome.message)
                is ChoiceOutcome.Started -> showOptions()
            }
        }
    }

    // MARK: - Race goal

    fun updateRace(transform: (RaceGoalForm) -> RaceGoalForm) {
        val current = stage as? Stage.Race ?: return
        if (current.submitting) return
        raceForm = transform(raceForm).copy(edited = true)
        setStage(Stage.Race(raceForm))
    }

    fun submitRace() {
        val current = stage as? Stage.Race ?: return
        if (current.submitting) return
        when (val check = raceForm.check(today())) {
            is RaceGoalCheck.Invalid -> setStage(current.copy(error = check.message))
            is RaceGoalCheck.Valid -> start(check.request, fromForm = true)
        }
    }

    // MARK: - Build

    /** Sends a race or fitness choice. From the race form, errors stay on the form. */
    private fun start(request: NextPlanRequest, fromForm: Boolean = false) {
        lastRequest = request
        onChoiceSent()
        setStage(if (fromForm) Stage.Race(raceForm, submitting = true) else Stage.Building(starting = true))
        viewModelScope.launch {
            when (val outcome = source.submitChoice(request)) {
                is ChoiceOutcome.Started -> setStage(Stage.Building())
                is ChoiceOutcome.InProgress -> follow(outcome.status)
                ChoiceOutcome.NotEligible -> unavailable(NOT_ELIGIBLE)
                is ChoiceOutcome.Rejected -> startFailed(request, outcome.message, fromForm)
                is ChoiceOutcome.Failed -> startFailed(request, outcome.message, fromForm)
                ChoiceOutcome.Recorded -> setStage(Stage.Building())
            }
        }
    }

    private fun startFailed(request: NextPlanRequest, message: String, fromForm: Boolean) {
        if (fromForm || request.choice == NextChoice.race) {
            setStage(Stage.Race(raceForm, error = message))
        } else {
            setStage(Stage.Building(error = message))
        }
    }

    /** Try again after a failed start, a failed build or a plan that would not load. */
    fun retry() {
        when (val current = stage) {
            is Stage.Building -> when {
                current.checkFailed -> setStage(Stage.Building())
                current.error != null -> start(lastRequest ?: NextPlanRequest.fitness())
            }
            is Stage.Failed -> {
                val request = lastRequest
                when {
                    request != null -> start(request)
                    current.choice == NextChoice.race -> {
                        raceFromOptions = false
                        setStage(Stage.Race(raceForm))
                    }
                    else -> start(NextPlanRequest.fitness())
                }
            }
            is Stage.RevealError -> viewModelScope.launch {
                current.planVersionId?.let { loadReveal(it) } ?: openReadyPlan()
            }
            else -> Unit
        }
    }

    /** Moves to the stage [status] calls for. */
    private suspend fun follow(status: NextPlanStatusResponse) {
        when (val progress = status.progress()) {
            BuildProgress.Building -> setStage(Stage.Building())
            is BuildProgress.Ready -> loadReveal(progress.planVersionId)
            BuildProgress.Failed -> setStage(Stage.Failed(BUILD_FAILED, status.choice))
            is BuildProgress.Confirmed -> finishConfirmed(progress.planVersionId)
            BuildProgress.Gone -> unavailable(REPLACED)
        }
    }

    // MARK: - Reveal and confirm

    private suspend fun loadReveal(planVersionId: String) {
        setStage(Stage.RevealLoading)
        when (val result = source.planVersion(planVersionId)) {
            is ApiResult.Success -> setStage(Stage.Reveal(result.data))
            is ApiResult.Error -> setStage(Stage.RevealError(result.message, planVersionId))
        }
    }

    fun confirm() {
        val reveal = stage as? Stage.Reveal ?: return
        if (reveal.confirming) return
        setStage(reveal.copy(confirming = true, confirmError = null))
        viewModelScope.launch {
            when (val result = source.confirm(reveal.plan.plan_version_id)) {
                is ApiResult.Success -> _events.send(Event.ExitToHome)
                is ApiResult.Error -> afterConfirmError(reveal, result)
            }
        }
    }

    /** A refused confirm usually means the plan changed underneath; the status says how. */
    private suspend fun afterConfirmError(reveal: Stage.Reveal, error: ApiResult.Error) {
        if (error.status !in CONFIRM_CONFLICTS) {
            val message = if (error.status == 0) error.message else GENERIC_ERROR
            setStage(reveal.copy(confirming = false, confirmError = message))
            return
        }
        val status = (source.status() as? ApiResult.Success)?.data
        when (val progress = status?.progress()) {
            is BuildProgress.Ready -> if (progress.planVersionId == reveal.plan.plan_version_id) {
                setStage(reveal.copy(confirming = false, confirmError = error.message))
            } else {
                loadReveal(progress.planVersionId)
                (stage as? Stage.Reveal)?.let { setStage(it.copy(confirmError = PLAN_CHANGED)) }
            }
            is BuildProgress.Confirmed -> finishConfirmed(progress.planVersionId ?: reveal.plan.plan_version_id)
            BuildProgress.Building -> setStage(Stage.Building())
            BuildProgress.Failed -> setStage(Stage.Failed(BUILD_FAILED, status.choice))
            BuildProgress.Gone, null -> unavailable(CANNOT_START)
        }
    }

    /** The plan was confirmed elsewhere: bring the app's plan up to date and go home. */
    private suspend fun finishConfirmed(planVersionId: String?) {
        if (planVersionId != null) source.reloadPlan(planVersionId) else source.refreshGoalSummary()
        _events.send(Event.ExitToHome)
    }

    fun chooseSomethingElse() {
        if ((stage as? Stage.Reveal)?.confirming == true) return
        raceFromOptions = false
        showOptions()
    }

    // MARK: - Navigation

    /** Back: the race form returns to the options it came from; everything else closes the flow. */
    fun back() {
        when (val current = stage) {
            is Stage.Race -> when {
                current.submitting -> Unit
                raceFromOptions -> {
                    raceFromOptions = false
                    showOptions()
                }
                else -> close()
            }
            is Stage.Reveal -> if (!current.confirming) close()
            else -> close()
        }
    }

    fun exitToHome() {
        viewModelScope.launch { _events.send(Event.ExitToHome) }
    }

    private fun close() {
        viewModelScope.launch { _events.send(Event.Close) }
    }

    // MARK: - Entry

    private suspend fun resumeOrChoose() {
        when (val result = source.status()) {
            is ApiResult.Success -> when (result.data.progress()) {
                BuildProgress.Building, is BuildProgress.Ready -> follow(result.data)
                BuildProgress.Failed -> showOptions(error = LAST_BUILD_FAILED)
                else -> showOptions()
            }
            is ApiResult.Error -> showOptions()
        }
    }

    /** The push's plan when it is still the ready one; otherwise Home. */
    private suspend fun openReadyPlan() {
        setStage(Stage.Loading)
        val status = when (val result = source.status()) {
            is ApiResult.Success -> result.data
            is ApiResult.Error -> {
                setStage(Stage.RevealError(result.message, planVersionId = null))
                return
            }
        }
        val ready = status.progress() as? BuildProgress.Ready
        val sameRequest = requestId.isNullOrBlank() || status.request_id == requestId
        if (ready != null && sameRequest) loadReveal(ready.planVersionId) else _events.send(Event.ExitToHome)
    }

    private suspend fun loadRecap(cycleId: String) {
        val loaded = (recapSource.recap(cycleId) as? ApiResult.Success)?.data ?: return
        recap = loaded
        options = options.withRecap(loaded)
        if (!raceForm.edited) raceGoalPrefill(loaded)?.let { raceForm = it }
        when (val current = stage) {
            is Stage.Choose -> setStage(Stage.Choose(options))
            is Stage.Race -> if (!current.submitting) setStage(current.copy(form = raceForm))
            else -> Unit
        }
    }

    // MARK: - Helpers

    private fun showOptions(error: String? = options.error) {
        options = options.copy(error = error)
        setStage(Stage.Choose(options))
    }

    private suspend fun unavailable(message: String) {
        source.refreshGoalSummary()
        setStage(Stage.Unavailable(message))
    }

    private fun setStage(stage: Stage) {
        _uiState.update { it.copy(stage = stage) }
    }

    companion object {
        private const val KEY_CHOICE_SENT = "next_plan_choice_sent"
        const val POLL_INITIAL_MS = 3_000L
        const val POLL_STEP_MS = 2_000L
        const val POLL_MAX_MS = 10_000L
        const val MAX_STATUS_FAILURES = 3
        private val CONFIRM_CONFLICTS = setOf(400, 404, 409)

        const val BUILD_FAILED = "Your coach couldn't build this plan. Please try again."
        const val LAST_BUILD_FAILED = "Your last plan couldn't be built. Choose again to try once more."
        const val NOT_ELIGIBLE = "You're no longer between goals, so there's nothing to set up here."
        const val REPLACED = "This plan was replaced by a newer choice."
        const val CANNOT_START = "This plan can't be started anymore."
        const val PLAN_CHANGED = "Your plan was updated. Take a look, then start it."
        const val STATUS_UNREACHABLE = "We couldn't check on your plan. Check your connection and try again."
    }
}
