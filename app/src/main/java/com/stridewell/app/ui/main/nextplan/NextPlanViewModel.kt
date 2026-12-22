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
import com.stridewell.app.model.GoalSummary
import com.stridewell.app.model.NextChoice
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.model.NextPlanStatusResponse
import com.stridewell.app.model.PlanVersionResponse
import com.stridewell.app.model.asRequest
import com.stridewell.app.model.hasActiveGoal
import com.stridewell.app.model.isSameRace
import com.stridewell.app.model.recoveringFromCycleId
import com.stridewell.app.navigation.NextPlanEntry
import com.stridewell.app.navigation.Route
import com.stridewell.app.util.Polling
import com.stridewell.app.util.UnitSystem
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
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
 * Setting up the next goal, or changing or ending the current one: choose, race goal, build,
 * reveal and confirm. A new plan is applied only when the athlete confirms it.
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
        /** The current goal could not be loaded. */
        data class LoadError(val message: String) : Stage
        /** "What's next?", after a goal. */
        data class Choose(val options: WhatsNextState) : Stage
        /** "Your goal", during one. */
        data class ChangeGoal(val state: ChangeGoalState) : Stage
        data class Race(val form: RaceGoalForm, val submitting: Boolean = false, val error: String? = null) : Stage
        /**
         * [starting] while the choice is being sent; [error] when sending it failed, or when
         * [checkFailed], when the build's status could not be read several times in a row.
         * [notice] is the server's reason for showing a build that was already running.
         */
        data class Building(
            val starting: Boolean = false,
            val error: String? = null,
            val checkFailed: Boolean = false,
            val kind: BuildKind = BuildKind.NextGoal,
            val notice: String? = null
        ) : Stage
        data class Failed(
            val message: String,
            val choice: NextChoice?,
            val kind: BuildKind = BuildKind.NextGoal
        ) : Stage
        data object RevealLoading : Stage
        /** [planVersionId] is null when the plan's status could not be read. */
        data class RevealError(val message: String, val planVersionId: String?) : Stage
        /** [switchSentence] says what the plan does to the current goal; null without one. */
        data class Reveal(
            val plan: PlanVersionResponse,
            val confirming: Boolean = false,
            val confirmError: String? = null,
            val kind: BuildKind = BuildKind.NextGoal,
            val switchSentence: String? = null
        ) : Stage
        data class Unavailable(val message: String, val title: String? = null) : Stage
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
    private var change: ChangeGoalState? = null
    private var raceForm = RaceGoalForm()
    private var currentRaceForm: RaceGoalForm? = null
    private var lastRequest: NextPlanRequest? = null
    private var lastStatus: NextPlanStatusResponse? = null
    private var kind = BuildKind.NextGoal
    private var statusFailures = 0

    private val activeGoal: GoalSummary?
        get() = source.goalSummary.value?.takeIf { it.hasActiveGoal }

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
                    if (stage.isPolling) setStage(Stage.Building(error = STATUS_UNREACHABLE, checkFailed = true, kind = kind))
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
                is ChoiceOutcome.NotEligible -> unavailable(NOT_ELIGIBLE)
                is ChoiceOutcome.Rejected -> showOptions(error = outcome.message)
                is ChoiceOutcome.Failed -> showOptions(error = outcome.message)
                is ChoiceOutcome.Started -> showOptions()
            }
        }
    }

    // MARK: - Current goal

    fun selectChange(option: GoalChange) = updateChange { it.copy(selected = option, error = null) }

    fun continueWithChange() {
        val state = change ?: return
        if (state.ending) return
        when (state.selection) {
            GoalChange.MoveRace -> openRaceFromOptions(currentRaceForm ?: currentRaceForm(state.goal))
            GoalChange.NewRace -> openRaceFromOptions(raceForm)
            GoalChange.Fitness -> start(NextPlanRequest.fitness())
        }
    }

    private fun openRaceFromOptions(form: RaceGoalForm) {
        raceFromOptions = true
        setRace(form)
    }

    fun askToEndGoal() = updateChange { it.copy(confirmingEnd = true, error = null) }

    fun keepTraining() = updateChange { if (it.ending) it else it.copy(confirmingEnd = false) }

    fun endGoal() {
        val state = change ?: return
        val cycleId = state.goal.cycle_id
        if (state.ending || cycleId.isNullOrBlank()) return
        updateChange { it.copy(ending = true) }
        viewModelScope.launch {
            when (val result = source.endGoal(cycleId)) {
                is ApiResult.Success -> _events.send(Event.Close)
                is ApiResult.Error -> {
                    updateChange { it.copy(ending = false, confirmingEnd = false) }
                    when (result.status) {
                        404, 409 -> {
                            source.refreshGoalSummary()
                            goalChanged(result.message)
                        }
                        0 -> updateChange { it.copy(error = result.message) }
                        else -> updateChange { it.copy(error = GENERIC_ERROR) }
                    }
                }
            }
        }
    }

    private fun updateChange(transform: (ChangeGoalState) -> ChangeGoalState) {
        val current = change?.takeIf { stage is Stage.ChangeGoal } ?: return
        val next = transform(current)
        change = next
        setStage(Stage.ChangeGoal(next))
    }

    /** The server refused because the goal is not what this flow thought it was. */
    private fun goalChanged(message: String) {
        if (activeGoal != null) {
            showOptions(error = message)
        } else {
            setStage(Stage.Unavailable(CHOOSE_ON_PLAN_TAB, title = NO_ACTIVE_GOAL))
        }
    }

    // MARK: - Race goal

    fun updateRace(transform: (RaceGoalForm) -> RaceGoalForm) {
        val current = stage as? Stage.Race ?: return
        if (current.submitting) return
        setRace(transform(current.form).copy(edited = true))
    }

    /** Keeps [form] for the race it is about, so leaving and returning does not lose it. */
    private fun setRace(form: RaceGoalForm, submitting: Boolean = false, error: String? = null) {
        if (form.currentRace != null) currentRaceForm = form else raceForm = form
        setStage(Stage.Race(form, submitting = submitting, error = error))
    }

    fun submitRace() {
        val current = stage as? Stage.Race ?: return
        if (current.submitting) return
        when (val check = current.form.check(today())) {
            is RaceGoalCheck.Invalid -> setStage(current.copy(error = check.message))
            is RaceGoalCheck.Valid -> start(check.request, form = current.form)
        }
    }

    // MARK: - Build

    /** Sends a race or fitness choice. From the race [form], errors stay on the form. */
    private fun start(request: NextPlanRequest, form: RaceGoalForm? = null) {
        val duringGoal = activeGoal != null
        lastRequest = request
        kind = buildKind(source.goalSummary.value, sameRace = request.same_race == true)
        onChoiceSent()
        if (form != null) setRace(form, submitting = true) else setStage(Stage.Building(starting = true, kind = kind))
        viewModelScope.launch {
            when (val outcome = source.submitChoice(request)) {
                is ChoiceOutcome.Started, ChoiceOutcome.Recorded -> {
                    change = change?.copy(buildFailed = false, failedRequest = null)
                    setStage(Stage.Building(kind = kind))
                }
                is ChoiceOutcome.InProgress -> follow(outcome.status, notice = outcome.message.takeIf { duringGoal })
                is ChoiceOutcome.NotEligible ->
                    if (duringGoal) goalChanged(outcome.message) else unavailable(NOT_ELIGIBLE)
                is ChoiceOutcome.Rejected -> startFailed(request, outcome.message, form)
                is ChoiceOutcome.Failed -> startFailed(request, outcome.message, form)
            }
        }
    }

    private fun startFailed(request: NextPlanRequest, message: String, form: RaceGoalForm?) {
        val raceForm = form ?: raceGoalForm(request, activeGoal)
        if (raceForm != null) {
            setRace(raceForm, error = message)
        } else {
            setStage(Stage.Building(error = message, kind = kind))
        }
    }

    /** Try again after a failed start, a failed build or a plan that would not load. */
    fun retry() {
        when (val current = stage) {
            is Stage.Building -> when {
                current.checkFailed -> setStage(Stage.Building(kind = kind))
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
            is Stage.LoadError -> viewModelScope.launch {
                setStage(Stage.Loading)
                resumeOrChoose()
            }
            is Stage.ChangeGoal -> current.state.failedRequest?.let { if (!current.state.ending) start(it) }
            else -> Unit
        }
    }

    /** Moves to the stage [status] calls for. */
    private suspend fun follow(status: NextPlanStatusResponse, notice: String? = null) {
        lastStatus = status
        kind = buildKind(source.goalSummary.value, sameRace = status.isSameRace)
        when (val progress = status.progress()) {
            BuildProgress.Building -> setStage(Stage.Building(kind = kind, notice = notice))
            is BuildProgress.Ready -> loadReveal(progress.planVersionId)
            BuildProgress.Failed -> showFailed(status)
            is BuildProgress.Confirmed -> finishConfirmed(progress.planVersionId)
            BuildProgress.Gone -> unavailable(REPLACED)
        }
    }

    private fun showFailed(status: NextPlanStatusResponse) {
        lastRequest = status.asRequest() ?: lastRequest
        setStage(Stage.Failed(BUILD_FAILED, status.choice, kind))
    }

    // MARK: - Reveal and confirm

    /** Loads the plan with the current goal, which decides how the reveal ends. */
    private suspend fun loadReveal(planVersionId: String) {
        setStage(Stage.RevealLoading)
        val result = coroutineScope {
            val refresh = async { source.refreshGoalSummary() }
            source.planVersion(planVersionId).also { refresh.await() }
        }
        val status = lastStatus ?: NextPlanStatusResponse()
        val summary = source.goalSummary.value
        when {
            result is ApiResult.Error -> setStage(Stage.RevealError(result.message, planVersionId))
            summary == null -> setStage(Stage.RevealError(GOAL_NOT_LOADED, planVersionId))
            result is ApiResult.Success -> {
                kind = buildKind(summary, sameRace = status.isSameRace)
                setStage(
                    Stage.Reveal(
                        plan = result.data,
                        kind = kind,
                        switchSentence = activeGoal?.let { switchSentence(it, status) }
                    )
                )
            }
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
        if (status != null) lastStatus = status
        when (val progress = status?.progress()) {
            is BuildProgress.Ready -> if (progress.planVersionId == reveal.plan.plan_version_id) {
                setStage(reveal.copy(confirming = false, confirmError = error.message))
            } else {
                loadReveal(progress.planVersionId)
                (stage as? Stage.Reveal)?.let { setStage(it.copy(confirmError = PLAN_CHANGED)) }
            }
            is BuildProgress.Confirmed -> finishConfirmed(progress.planVersionId ?: reveal.plan.plan_version_id)
            BuildProgress.Building, BuildProgress.Failed -> follow(status)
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
            is Stage.ChangeGoal -> if (!current.state.ending) close()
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
        val result = coroutineScope {
            val refresh = async { source.refreshGoalSummary() }
            source.status().also { refresh.await() }
        }
        val status = (result as? ApiResult.Success)?.data
        if (source.goalSummary.value == null) {
            setStage(Stage.LoadError((result as? ApiResult.Error)?.message ?: GOAL_NOT_LOADED))
            return
        }
        when (status?.progress()) {
            BuildProgress.Building, is BuildProgress.Ready -> follow(status)
            BuildProgress.Failed -> {
                val goal = activeGoal
                when {
                    goal == null -> showOptions(error = LAST_BUILD_FAILED)
                    isRecentFailure(status, today()) -> {
                        change = ChangeGoalState(goal, buildFailed = true, failedRequest = status.asRequest())
                        showOptions()
                    }
                    else -> showOptions()
                }
            }
            else -> showOptions()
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
        lastStatus = status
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
            is Stage.Race -> if (!current.submitting && current.form.currentRace == null) {
                setStage(current.copy(form = raceForm))
            }
            else -> Unit
        }
    }

    // MARK: - Helpers

    /** "Your goal" during a goal, "What's next?" after one. */
    private fun showOptions(error: String? = null) {
        val goal = activeGoal
        if (goal == null) {
            change = null
            options = options.copy(error = error ?: options.error)
            setStage(Stage.Choose(options))
            return
        }
        val state = (change ?: ChangeGoalState(goal)).copy(goal = goal, error = error)
        change = state
        setStage(Stage.ChangeGoal(state))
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
        const val NO_ACTIVE_GOAL = "No active goal"
        const val CHOOSE_ON_PLAN_TAB = "Choose your next goal on the Plan tab."
        const val REPLACED = "This plan was replaced by a newer choice."
        const val CANNOT_START = "This plan can't be started anymore."
        const val PLAN_CHANGED = "Your plan was updated. Take a look, then start it."
        const val GOAL_NOT_LOADED = "We couldn't load your goal. Check your connection and try again."
        const val STATUS_UNREACHABLE = "We couldn't check on your plan. Check your connection and try again."
    }
}
