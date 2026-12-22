package com.stridewell.app.ui.main.recap

import com.stridewell.app.api.ApiResult
import com.stridewell.app.data.RecapSource
import com.stridewell.app.model.CycleRecap
import com.stridewell.app.model.NextChoice
import com.stridewell.app.model.NextPlanChoiceResponse
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.model.NextPlanStatus
import com.stridewell.app.model.RaceResult
import com.stridewell.app.model.RaceResultRequest
import com.stridewell.app.model.RaceResultResponse
import com.stridewell.app.model.RecapStatus
import com.stridewell.app.model.Run
import com.stridewell.app.ui.main.recap.GoalRecapViewModel.Candidates
import com.stridewell.app.ui.main.recap.GoalRecapViewModel.Content
import com.stridewell.app.ui.main.recap.GoalRecapViewModel.EntryMode
import com.stridewell.app.ui.main.nextplan.ActiveBuild
import com.stridewell.app.ui.main.nextplan.FakeNextPlanSource
import com.stridewell.app.ui.main.nextplan.NextPlanViewModel
import com.stridewell.app.ui.main.nextplan.activeGoalSummary
import com.stridewell.app.ui.main.nextplan.recoveringSummary
import com.stridewell.app.ui.main.nextplan.status
import com.stridewell.app.util.UnitSystem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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

@OptIn(ExperimentalCoroutinesApi::class)
class GoalRecapViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val source = FakeRecapSource()
    private val chatEntry = MutableStateFlow<String?>(null)
    private val nextSource = FakeNextPlanSource()

    /** Awaiting a race result: old stats, no narrative. */
    private val awaitingResult = RecapPreviewData.resultPending.copy(cycle_id = "cyc_1", seen_at = null)

    /** What the server answers once the finish time below is saved. */
    private val recordedResponse = RaceResultResponse(
        cycle_id = "cyc_1",
        race_result = RaceResult.manual,
        finish_time_s = 5_900,
        goal_met = true,
        recap_status = RecapStatus.pending,
        headline = "You crushed it.",
        message = "You finished in 1:38:20, 1:40 under your goal."
    )

    /** The recap while the server rebuilds it: the new result, the old stats. */
    private val rebuilding = awaitingResult.copy(
        status = RecapStatus.pending,
        race_result = RaceResult.manual,
        headline = recordedResponse.headline,
        message = recordedResponse.message
    )

    /** The rebuilt recap. */
    private val rebuilt = RecapPreviewData.ready.copy(
        cycle_id = "cyc_1",
        race_result = RaceResult.manual,
        stats = RecapPreviewData.ready.stats!!.copy(
            goal = RecapPreviewData.ready.stats!!.goal.copy(
                race_result = RaceResult.manual,
                finish_time_s = 5_900,
                margin_s = 100
            )
        )
    )

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(cycleId: String = "cyc_1") =
        GoalRecapViewModel(cycleId, source, nextSource, flowOf(UnitSystem.METRIC), chatEntry)

    private val GoalRecapViewModel.recap: CycleRecap get() = requireNotNull(uiState.value.recap)

    /** Loads [initial], then records a finish time. */
    private fun TestScope.recordedViewModel(initial: CycleRecap = awaitingResult): GoalRecapViewModel {
        source.reply(initial)
        val vm = viewModel()
        runCurrent()
        source.recordReply = ApiResult.Success(recordedResponse)
        vm.submit(RaceResultRequest.finishTime(5_900))
        runCurrent()
        return vm
    }

    // MARK: - Route

    @Test
    fun blankCycleId_showsNotFoundWithoutCallingTheServer() = runTest(dispatcher) {
        val vm = viewModel(cycleId = "  ")
        vm.load()
        vm.submit(RaceResultRequest.finishTime(5_900))
        runCurrent()

        assertEquals(Content.NotFound, vm.uiState.value.content)
        assertEquals(0, source.recapCalls)
        assertEquals(0, source.recordCalls)
    }

    @Test
    fun missingRecap_showsNotFound() = runTest(dispatcher) {
        source.enqueue(ApiResult.Error(404, "Recap not found"))
        val vm = viewModel()
        runCurrent()

        assertEquals(Content.NotFound, vm.uiState.value.content)
    }

    // MARK: - Seen

    @Test
    fun recap_isMarkedSeenOnce() = runTest(dispatcher) {
        source.reply(awaitingResult)
        source.reply(awaitingResult)
        val vm = viewModel()
        runCurrent()
        vm.load()
        runCurrent()

        assertEquals(2, source.recapCalls)
        assertEquals(1, source.markSeenCalls)
    }

    @Test
    fun recapAlreadySeen_isNotMarkedAgain() = runTest(dispatcher) {
        source.reply(awaitingResult.copy(seen_at = "2026-03-08 09:00:00+00"))
        viewModel()
        runCurrent()

        assertEquals(0, source.markSeenCalls)
    }

    @Test
    fun failedMarkSeen_isRetriedOnTheNextFetch() = runTest(dispatcher) {
        repeat(3) { source.reply(awaitingResult) }
        source.markSeenReplies.addLast(ApiResult.Error(0, "offline"))
        val vm = viewModel()
        runCurrent()
        assertEquals(1, source.markSeenCalls)

        vm.load()
        runCurrent()
        assertEquals(2, source.markSeenCalls)

        vm.load()
        runCurrent()
        assertEquals(2, source.markSeenCalls)
    }

    // MARK: - Polling

    @Test
    fun polling_stopsOnceTheRecapIsReady() = runTest(dispatcher) {
        source.reply(RecapPreviewData.writing)
        source.reply(RecapPreviewData.writing)
        source.reply(RecapPreviewData.ready)
        val vm = viewModel()
        runCurrent()
        val polling = launch { vm.pollWhilePending() }

        advanceTimeBy(2_001)
        assertEquals(2, source.recapCalls)
        assertEquals(RecapStatus.pending, vm.recap.status)

        advanceTimeBy(5_001)
        assertEquals(3, source.recapCalls)
        assertEquals(RecapStatus.ready, vm.recap.status)

        advanceTimeBy(60_000)
        assertEquals(3, source.recapCalls)
        polling.cancel()
    }

    @Test
    fun polling_stopsWhenCancelled() = runTest(dispatcher) {
        source.reply(RecapPreviewData.writing)
        val vm = viewModel()
        runCurrent()
        val polling = launch { vm.pollWhilePending() }
        runCurrent()

        polling.cancel()
        advanceTimeBy(60_000)

        assertEquals(1, source.recapCalls)
    }

    // MARK: - Request order

    @Test
    fun olderResponse_doesNotReplaceANewerOne() = runTest(dispatcher) {
        val first = source.gate()
        val second = source.gate()
        val vm = viewModel()
        runCurrent()
        vm.load()
        runCurrent()

        second.complete(ApiResult.Success(RecapPreviewData.ready))
        runCurrent()
        first.complete(ApiResult.Error(500, "Server error"))
        runCurrent()

        assertEquals(Content.Loaded(RecapPreviewData.ready), vm.uiState.value.content)
    }

    @Test
    fun fetchStartedBeforeSubmit_doesNotUndoTheRecordedResult() = runTest(dispatcher) {
        source.reply(awaitingResult)
        val vm = viewModel()
        runCurrent()
        val inFlight = source.gate()
        vm.load()
        runCurrent()

        source.recordReply = ApiResult.Success(recordedResponse)
        vm.submit(RaceResultRequest.finishTime(5_900))
        runCurrent()
        inFlight.complete(ApiResult.Success(awaitingResult))
        runCurrent()

        assertEquals(RaceResult.manual, vm.recap.race_result)
        assertEquals(5_900, vm.recap.stats?.goal?.finish_time_s)
        assertEquals(RecapStatus.pending, vm.recap.status)
    }

    // MARK: - Recorded result

    @Test
    fun submit_showsTheResultAndClosesTheEntry() = runTest(dispatcher) {
        source.reply(awaitingResult)
        val vm = viewModel()
        runCurrent()
        vm.openEntry(EntryMode.FinishTime)
        source.recordReply = ApiResult.Success(recordedResponse)
        vm.submit(RaceResultRequest.finishTime(5_900))
        runCurrent()

        assertEquals(listOf(RaceResultRequest.finishTime(5_900)), source.recordRequests)
        assertNull(vm.uiState.value.entryMode)
        assertFalse(vm.uiState.value.submitting)
        assertEquals(5_900, vm.recap.stats?.goal?.finish_time_s)
        assertEquals(100, vm.recap.stats?.goal?.margin_s)
        assertEquals(279.7, vm.recap.stats?.goal?.avg_pace_s_per_km ?: 0.0, 0.0)
        assertEquals(RaceCard.Finished, vm.recap.raceCard())
        assertEquals(CoachReviewState.Writing, vm.recap.coachReviewState())
    }

    @Test
    fun recapFromBeforeTheResultWasSaved_keepsTheResultAndStaysPending() = runTest(dispatcher) {
        val vm = recordedViewModel(initial = awaitingResult)
        source.reply(awaitingResult)
        vm.load()
        runCurrent()

        assertEquals(RaceResult.manual, vm.recap.race_result)
        assertEquals(5_900, vm.recap.stats?.goal?.finish_time_s)
        assertEquals(RecapStatus.pending, vm.recap.status)
        assertEquals("You crushed it.", vm.recap.headline)
    }

    @Test
    fun recordedResult_staysUntilTheStatsAreRebuilt() = runTest(dispatcher) {
        val vm = recordedViewModel()
        source.reply(rebuilding)
        vm.load()
        runCurrent()
        assertEquals(5_900, vm.recap.stats?.goal?.finish_time_s)
        assertEquals(RecapStatus.pending, vm.recap.status)
        assertEquals(RaceCard.Finished, vm.recap.raceCard())

        source.reply(rebuilt)
        vm.load()
        runCurrent()
        assertEquals(rebuilt, vm.recap)

        source.reply(rebuilt.copy(stats = null))
        vm.load()
        runCurrent()
        assertNull(vm.recap.stats)
    }

    @Test
    fun failedRebuild_keepsTheResultAndStopsPolling() = runTest(dispatcher) {
        val vm = recordedViewModel()
        source.reply(rebuilding.copy(status = RecapStatus.failed))
        vm.load()
        runCurrent()

        assertEquals(RecapStatus.failed, vm.recap.status)
        assertEquals(5_900, vm.recap.stats?.goal?.finish_time_s)
        assertEquals(RaceCard.Finished, vm.recap.raceCard())
        assertEquals(CoachReviewState.Fallback, vm.recap.coachReviewState())
    }

    @Test
    fun conflict_showsTheMessageAndRefetches() = runTest(dispatcher) {
        source.reply(awaitingResult)
        source.reply(rebuilt)
        val vm = viewModel()
        runCurrent()
        vm.openEntry(EntryMode.FinishTime)
        source.recordReply = ApiResult.Error(409, "Race result already recorded")
        vm.submit(RaceResultRequest.finishTime(5_900))
        runCurrent()

        assertEquals("Your race result is already recorded.", vm.uiState.value.entryError)
        assertFalse(vm.uiState.value.submitting)
        assertEquals(2, source.recapCalls)
        assertEquals(rebuilt, vm.recap)
    }

    @Test
    fun submitErrors_mapToMessages() = runTest(dispatcher) {
        source.reply(awaitingResult)
        val vm = viewModel()
        runCurrent()
        val messages = listOf(400, 404, 422, 500).associateWith { status ->
            source.recordReply = ApiResult.Error(status, "error")
            vm.submit(RaceResultRequest.finishTime(5_900))
            runCurrent()
            vm.uiState.value.entryError
        }

        assertEquals(
            mapOf(
                400 to "Check the result and try again.",
                404 to "This recap is no longer available.",
                422 to "We couldn't find that run. Pick another one.",
                500 to "Something went wrong. Please try again."
            ),
            messages
        )
        assertEquals(RaceResult.pending, vm.recap.race_result)
    }

    // MARK: - Link a run

    @Test
    fun linkRun_loadsRunsAroundTheRaceDate() = runTest(dispatcher) {
        source.reply(awaitingResult)
        source.candidatesReply = ApiResult.Success(RecapPreviewData.runs)
        val vm = viewModel()
        runCurrent()
        vm.openEntry(EntryMode.LinkRun)
        runCurrent()

        assertEquals(listOf<String?>("2026-03-07"), source.candidateDates)
        val loaded = vm.uiState.value.candidates as Candidates.Loaded
        assertEquals(listOf("run_race", "run_shakeout"), loaded.runs.aroundRaceDay.map { it.id })

        vm.openEntry(EntryMode.LinkRun)
        runCurrent()
        assertEquals(1, source.candidateDates.size)
    }

    @Test
    fun linkRun_reloadReplacesAnEarlierRequest() = runTest(dispatcher) {
        source.reply(awaitingResult)
        val vm = viewModel()
        runCurrent()
        val first = CompletableDeferred<ApiResult<List<Run>>>()
        source.candidatesGate = first
        vm.loadCandidates()
        runCurrent()

        source.candidatesGate = null
        source.candidatesReply = ApiResult.Error(0, "offline")
        vm.loadCandidates()
        runCurrent()
        first.complete(ApiResult.Success(RecapPreviewData.runs))
        runCurrent()

        assertEquals(Candidates.Error("offline"), vm.uiState.value.candidates)
    }

    // MARK: - Ask your coach

    @Test
    fun askCoach_handsThePromptToChat() = runTest(dispatcher) {
        source.reply(awaitingResult)
        val vm = viewModel()
        runCurrent()
        vm.askCoach()

        assertEquals("Let's talk about my race.", chatEntry.value)
    }

    // MARK: - What's next

    private val readyRecap = RecapPreviewData.ready.copy(cycle_id = "cyc_1")

    @Test
    fun whatsNext_showsOnlyOnTheRecoveryAfterThisGoal() = runTest(dispatcher) {
        source.reply(readyRecap)
        nextSource.goalSummary.value = recoveringSummary("cyc_other")
        val vm = viewModel()
        runCurrent()
        assertFalse(vm.uiState.value.showsWhatsNext)

        nextSource.goalSummary.value = recoveringSummary("cyc_1")
        runCurrent()
        assertTrue(vm.uiState.value.showsWhatsNext)

        // Confirming the next plan makes a new goal active.
        nextSource.goalSummary.value = activeGoalSummary()
        runCurrent()
        assertFalse(vm.uiState.value.showsWhatsNext)
    }

    @Test
    fun whatsNext_preselectsTheCoachsPick_butNothingWhileTheResultIsPending() = runTest(dispatcher) {
        nextSource.goalSummary.value = recoveringSummary("cyc_1")
        source.reply(readyRecap)
        val ready = viewModel()
        runCurrent()
        assertEquals(NextChoice.race, ready.uiState.value.whatsNext.selection)

        source.reply(awaitingResult)
        val pending = viewModel()
        runCurrent()
        assertNull(pending.uiState.value.whatsNext.selection)
        assertTrue(pending.uiState.value.whatsNext.resultPending)
    }

    @Test
    fun maintain_isRecordedInPlace() = runTest(dispatcher) {
        nextSource.goalSummary.value = recoveringSummary("cyc_1")
        source.reply(readyRecap)
        val vm = viewModel()
        runCurrent()
        nextSource.chooseReplies += ApiResult.Success(NextPlanChoiceResponse(choice = NextChoice.maintain, status = "recorded"))

        vm.selectNext(NextChoice.maintain)
        vm.recordMaintain()
        runCurrent()

        assertEquals(listOf(NextPlanRequest.maintain()), nextSource.chooseRequests)
        assertTrue(vm.uiState.value.whatsNext.showsMaintainConfirmation)
        assertTrue(vm.uiState.value.showsWhatsNext)
    }

    @Test
    fun maintainWhileABuildRuns_showsTheBuild() = runTest(dispatcher) {
        nextSource.goalSummary.value = recoveringSummary("cyc_1")
        source.reply(readyRecap)
        val vm = viewModel()
        runCurrent()
        nextSource.chooseReplies += ApiResult.Error(409, "A plan is already being built")
        nextSource.statusReplies += ApiResult.Success(status(NextPlanStatus.building))

        vm.selectNext(NextChoice.maintain)
        vm.recordMaintain()
        runCurrent()

        val state = vm.uiState.value.whatsNext
        assertEquals(ActiveBuild.Building, state.activeBuild)
        assertFalse(state.showsOptions)
        assertNull(state.error)
    }

    @Test
    fun refresh_findsAReadyPlan_andChooseAgainShowsTheOptions() = runTest(dispatcher) {
        nextSource.goalSummary.value = recoveringSummary("cyc_1")
        source.reply(readyRecap)
        val vm = viewModel()
        runCurrent()
        nextSource.statusReplies += ApiResult.Success(status(NextPlanStatus.ready, planVersionId = "pv_1"))

        vm.refreshNextPlan()
        runCurrent()
        assertEquals(1, nextSource.refreshCalls)
        assertEquals(ActiveBuild.Ready, vm.uiState.value.whatsNext.activeBuild)
        assertFalse(vm.uiState.value.whatsNext.showsOptions)

        vm.chooseAgain()
        assertTrue(vm.uiState.value.whatsNext.showsOptions)
    }

    @Test
    fun refresh_afterAFailedBuild_saysSo() = runTest(dispatcher) {
        nextSource.goalSummary.value = recoveringSummary("cyc_1")
        source.reply(readyRecap)
        val vm = viewModel()
        runCurrent()
        nextSource.statusReplies += ApiResult.Success(status(NextPlanStatus.failed))

        vm.refreshNextPlan()
        runCurrent()

        assertEquals(NextPlanViewModel.LAST_BUILD_FAILED, vm.uiState.value.whatsNext.error)
        assertNull(vm.uiState.value.whatsNext.activeBuild)
    }

    @Test
    fun refresh_whenNotRecovering_skipsTheStatus() = runTest(dispatcher) {
        nextSource.goalSummary.value = activeGoalSummary()
        source.reply(readyRecap)
        val vm = viewModel()
        runCurrent()

        vm.refreshNextPlan()
        runCurrent()

        assertEquals(0, nextSource.statusCalls)
    }

    // MARK: - Past plans and sharing

    private fun recapViewModel(
        fromPastPlans: Boolean = false,
        images: RecapImageSource = RecapImageSource { _, _ -> null }
    ) = GoalRecapViewModel("cyc_1", source, nextSource, flowOf(UnitSystem.IMPERIAL), chatEntry, fromPastPlans, images)

    @Test
    fun fromPastPlans_hidesWhatsNextButTakesAMissingResult() = runTest(dispatcher) {
        nextSource.goalSummary.value = recoveringSummary("cyc_1")
        source.reply(awaitingResult)
        val vm = recapViewModel(fromPastPlans = true)
        runCurrent()
        assertFalse(vm.uiState.value.showsWhatsNext)

        source.recordReply = ApiResult.Success(recordedResponse)
        vm.submit(RaceResultRequest.finishTime(5_900))
        runCurrent()
        assertEquals(RaceResult.manual, vm.recap.race_result)
    }

    @Test
    fun share_drawsTheCardOnceAndOpensTheSheet() = runTest(dispatcher) {
        source.reply(rebuilt)
        val drawn = mutableListOf<ShareCardContent>()
        val vm = recapViewModel(images = RecapImageSource { content, cycleId -> drawn += content; "content://recap/$cycleId" })
        val opened = mutableListOf<String>()
        backgroundScope.launch { vm.shareImages.collect { opened += it } }
        runCurrent()

        vm.share()
        vm.share()
        assertTrue(vm.uiState.value.share.preparing)
        runCurrent()

        assertEquals("1:38:20", drawn.single().hero)
        assertEquals(listOf("content://recap/cyc_1"), opened)
        assertEquals(GoalRecapViewModel.ShareState(), vm.uiState.value.share)
    }

    @Test
    fun share_saysWhenTheImageCouldNotBeMade() = runTest(dispatcher) {
        source.reply(rebuilt)
        val vm = recapViewModel()
        runCurrent()
        vm.share()
        runCurrent()
        assertEquals(GoalRecapViewModel.SHARE_FAILED, vm.uiState.value.share.error)
    }

    @Test
    fun share_doesNothingWhileTheResultIsMissing() = runTest(dispatcher) {
        source.reply(awaitingResult)
        val vm = recapViewModel()
        runCurrent()
        vm.share()
        runCurrent()
        assertEquals(GoalRecapViewModel.ShareState(), vm.uiState.value.share)
    }
}

private class FakeRecapSource : RecapSource {

    private val recapReplies = ArrayDeque<CompletableDeferred<ApiResult<CycleRecap>>>()
    var recapCalls = 0

    val markSeenReplies = ArrayDeque<ApiResult<Unit>>()
    var markSeenCalls = 0

    var recordReply: ApiResult<RaceResultResponse> = ApiResult.Error(500, "not set")
    val recordRequests = mutableListOf<RaceResultRequest>()
    val recordCalls: Int get() = recordRequests.size

    var candidatesReply: ApiResult<List<Run>> = ApiResult.Success(emptyList())
    var candidatesGate: CompletableDeferred<ApiResult<List<Run>>>? = null
    val candidateDates = mutableListOf<String?>()

    fun reply(recap: CycleRecap) = enqueue(ApiResult.Success(recap))

    fun enqueue(result: ApiResult<CycleRecap>) {
        recapReplies.addLast(CompletableDeferred(result))
    }

    /** Queues a reply the test completes later. */
    fun gate(): CompletableDeferred<ApiResult<CycleRecap>> =
        CompletableDeferred<ApiResult<CycleRecap>>().also { recapReplies.addLast(it) }

    override suspend fun recap(cycleId: String): ApiResult<CycleRecap> {
        recapCalls++
        return checkNotNull(recapReplies.removeFirstOrNull()) { "Unexpected recap request $recapCalls" }.await()
    }

    override suspend fun markSeen(cycleId: String): ApiResult<Unit> {
        markSeenCalls++
        return markSeenReplies.removeFirstOrNull() ?: ApiResult.Success(Unit)
    }

    override suspend fun recordRaceResult(cycleId: String, request: RaceResultRequest): ApiResult<RaceResultResponse> {
        recordRequests += request
        return recordReply
    }

    override suspend fun raceRunCandidates(raceDate: String?): ApiResult<List<Run>> {
        candidateDates += raceDate
        return candidatesGate?.await() ?: candidatesReply
    }
}
