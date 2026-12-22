package com.stridewell.app.ui.main.recap

import com.stridewell.app.model.CycleGoalType
import com.stridewell.app.model.CycleRecap
import com.stridewell.app.model.DidNotRaceReason
import com.stridewell.app.model.GoalCompletion
import com.stridewell.app.model.RaceResult
import com.stridewell.app.model.RaceResultResponse
import com.stridewell.app.model.RecapBiggestWeek
import com.stridewell.app.model.RecapFitness
import com.stridewell.app.model.RecapLongRuns
import com.stridewell.app.model.RecapStatus
import com.stridewell.app.model.RecapVolume
import com.stridewell.app.model.RecapWeek
import com.stridewell.app.model.Run
import com.stridewell.app.util.UnitSystem
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecapPresentationTest {

    private val ready = RecapPreviewData.ready

    // MARK: - Labels

    @Test
    fun completionLabel_isPlanCompleteUnlessTheGoalWasRun() {
        assertEquals("Goal Completed", completionLabel(RaceResult.detected))
        assertEquals("Goal Completed", completionLabel(RaceResult.manual))
        assertEquals("Goal Completed", completionLabel(null))
        assertEquals("Plan Complete", completionLabel(RaceResult.pending))
        assertEquals("Plan Complete", completionLabel(RaceResult.did_not_race))
    }

    @Test
    fun widgetContent_pendingAsksForTheResult() {
        val content = GoalCompletion(cycle_id = "c", race_result = RaceResult.pending).widgetContent()
        assertEquals("Plan Complete", content.label)
        assertEquals("How did race day go?", content.headline)
        assertEquals("Add your result to finish your recap.", content.message)
        assertEquals("Add race result", content.actionLabel)
    }

    @Test
    fun widgetContent_completedUsesServerCopy() {
        val content = GoalCompletion(
            cycle_id = "c",
            race_result = RaceResult.detected,
            headline = "You crushed it.",
            message = "You finished in 1:36:12."
        ).widgetContent()
        assertEquals("Goal Completed", content.label)
        assertEquals("You crushed it.", content.headline)
        assertEquals("You finished in 1:36:12.", content.message)
        assertEquals("View goal recap", content.actionLabel)
    }

    @Test
    fun dateLine_usesRaceDateAndPlanWeeks() {
        assertEquals("March 7, 2026 \u00b7 10-week plan", ready.dateLine(Locale.US))
    }

    @Test
    fun dateLine_withoutStats_derivesWeeksFromTheCycleDates() {
        val recap = CycleRecap(
            cycle_id = "c",
            goal_type = CycleGoalType.fitness,
            start_date = "2026-01-05",
            end_date = "2026-03-01"
        )
        assertEquals("March 1, 2026 \u00b7 8-week plan", recap.dateLine(Locale.US))
    }

    @Test
    fun title_fallsBackToTheGoalType() {
        assertEquals("Lake Sammamish Half Marathon", ready.title())
        assertEquals("Base building", CycleRecap(cycle_id = "c", goal_type = CycleGoalType.base_building).title())
    }

    // MARK: - Race result

    @Test
    fun marginLabel_readsUnderOverOrOnGoal() {
        assertEquals("3:48 under goal", marginLabel(228))
        assertEquals("1:02 over goal", marginLabel(-62))
        assertEquals("1:00:05 under goal", marginLabel(3_605))
        assertEquals("Right on goal", marginLabel(0))
    }

    @Test
    fun finishTimeSeconds_acceptsOnlyWhatTheServerAccepts() {
        assertEquals(5_772, finishTimeSeconds("1", "36", "12"))
        assertEquals(2_710, finishTimeSeconds("", "45", "10"))
        assertEquals(60, finishTimeSeconds("0", "1", ""))
        assertEquals(172_800, finishTimeSeconds("48", "0", "0"))
        assertNull(finishTimeSeconds("", "", ""))
        assertNull(finishTimeSeconds("0", "0", "59"))
        assertNull(finishTimeSeconds("48", "0", "1"))
        assertNull(finishTimeSeconds("1", "60", "0"))
        assertNull(finishTimeSeconds("1", "a", "0"))
    }

    @Test
    fun didNotRaceTitle_namesTheReason() {
        assertEquals("Race postponed", didNotRaceTitle(DidNotRaceReason.postponed))
        assertEquals("Race skipped", didNotRaceTitle(DidNotRaceReason.skipped))
        assertEquals("Did not finish", didNotRaceTitle(DidNotRaceReason.dnf))
    }

    @Test
    fun raceRunCandidates_putsRunsNearRaceDayFirstAndDropsOtherSports() {
        fun run(id: String, start: String, sport: String = "run") = Run(
            id = id, provider = "strava", sport_type = sport, start_time = start,
            distance_m = 10_000.0, duration_s = 3_000, elevation_gain_m = 0.0
        )
        val runs = listOf(
            run("latest", "2026-03-15T12:00:00Z"),
            run("day_after", "2026-03-08T12:00:00Z"),
            run("race", "2026-03-07T12:00:00Z"),
            run("ride", "2026-03-07T12:00:00Z", sport = "ride"),
            run("two_before", "2026-03-05T12:00:00Z"),
            run("old", "2026-02-20T12:00:00Z"),
            run("race", "2026-03-07T12:00:00Z")
        )

        val candidates = raceRunCandidates(runs, "2026-03-07")

        assertEquals(listOf("race", "day_after", "two_before"), candidates.aroundRaceDay.map { it.id })
        assertEquals(listOf("latest", "old"), candidates.other.map { it.id })
    }

    @Test
    fun raceRunCandidates_withoutARaceDate_listsEverythingNewestFirst() {
        val candidates = raceRunCandidates(RecapPreviewData.runs, raceDate = null)
        assertTrue(candidates.aroundRaceDay.isEmpty())
        assertEquals(listOf("run_recovery", "run_race", "run_shakeout"), candidates.other.map { it.id })
    }

    @Test
    fun withRecorded_appliesTheResultAheadOfTheRebuiltStats() {
        val pending = RecapPreviewData.resultPending
        val recorded = pending.withRecorded(
            RaceResultResponse(
                cycle_id = "cyc_preview",
                race_result = RaceResult.manual,
                finish_time_s = 5_900,
                goal_met = true,
                recap_status = RecapStatus.pending,
                headline = "You crushed it.",
                message = "You finished in 1:38:20."
            )
        )

        assertEquals(RaceResult.manual, recorded.race_result)
        assertEquals(RecapStatus.pending, recorded.status)
        assertEquals(5_900, recorded.stats?.goal?.finish_time_s)
        assertEquals(100, recorded.stats?.goal?.margin_s)
        assertEquals("You crushed it.", recorded.headline)
        assertNull(recorded.narrative)
        assertEquals(CoachReviewState.Writing, recorded.coachReviewState())
        assertEquals(279.7, recorded.stats?.goal?.avg_pace_s_per_km ?: 0.0, 0.0)
        assertEquals(RaceCard.Finished, recorded.raceCard())
    }

    @Test
    fun racePace_matchesTheServerRounding() {
        assertEquals(279.7, racePace(5_900, 21_097.5) ?: 0.0, 0.0)
        assertEquals(300.0, racePace(3_000, 10_000.0) ?: 0.0, 0.0)
        assertNull(racePace(5_900, null))
        assertNull(racePace(5_900, 0.0))
        assertNull(racePace(0, 21_097.5))
    }

    // MARK: - Race card

    @Test
    fun raceCard_followsTheResultAndTheRebuild() {
        assertEquals(RaceCard.Entry, RecapPreviewData.resultPending.raceCard())
        assertEquals(RaceCard.DidNotRace, RecapPreviewData.postponed.raceCard())
        assertEquals(RaceCard.Finished, RecapPreviewData.ready.raceCard())
        assertEquals(RaceCard.Finished, RecapPreviewData.writing.raceCard())
        assertNull(RecapPreviewData.nonRace.raceCard())
    }

    @Test
    fun raceCard_waitsForTheRebuiltStats() {
        assertEquals(RaceCard.Loading, RecapPreviewData.rebuilding.raceCard())
        assertEquals(RaceCard.Loading, RecapPreviewData.building.raceCard())
        assertEquals(RaceCard.Finished, RecapPreviewData.rebuilding.copy(status = RecapStatus.failed).raceCard())
    }

    // MARK: - Plan in numbers

    @Test
    fun biggestWeekValue_namesTheWeekNumber() {
        val volume = ready.stats!!.volume
        assertEquals("38.2 mi (week 8)", biggestWeekValue(volume, UnitSystem.IMPERIAL))
        assertEquals("61.5 km (week 8)", biggestWeekValue(volume, UnitSystem.METRIC))
        assertNull(biggestWeekValue(RecapVolume(), UnitSystem.METRIC))
    }

    @Test
    fun planDistanceLabel_saysPlanWhenThereWasExtraRunning() {
        assertEquals("Plan distance", planDistanceLabel(RecapVolume(plan_distance_m = 100.0, extra_distance_m = 5.0)))
        assertEquals("Total distance", planDistanceLabel(RecapVolume(plan_distance_m = 100.0)))
    }

    @Test
    fun streakValue_countsWorkouts() {
        assertEquals("1 workout", streakValue(1))
        assertEquals("23 workouts", streakValue(23))
    }

    // MARK: - Weekly chart

    @Test
    fun recapChartWeeks_labelsRaceWeekAndTapersAfterThePeak() {
        val weeks = recapChartWeeks(ready.stats!!.volume.weekly, raceDate = "2026-03-07", raceWasRun = true)

        assertEquals(10, weeks.size)
        assertEquals((1..9).map { "$it" } + "Race", weeks.map { it.label })
        assertTrue(weeks.last().isRaceWeek)
        assertEquals(listOf(8, 9), weeks.indices.filter { weeks[it].isTaper })
    }

    @Test
    fun recapChartWeeks_withoutARaceHasNoTaperOrRaceLabel() {
        val nonRace = recapChartWeeks(ready.stats!!.volume.weekly, raceDate = null, raceWasRun = false)
        assertFalse(nonRace.any { it.isTaper || it.isRaceWeek })

        val notRun = recapChartWeeks(ready.stats!!.volume.weekly, raceDate = "2026-03-07", raceWasRun = false)
        assertEquals("10", notRun.last().label)
    }

    @Test
    fun weeklyChartTitle_describesTheBuild() {
        val weekly = ready.stats!!.volume.weekly
        assertEquals("Built from 21 to 38 miles a week.", weeklyChartTitle(weekly, UnitSystem.IMPERIAL))
        assertEquals("Built from 34 to 61 km a week.", weeklyChartTitle(weekly, UnitSystem.METRIC))

        val flat = listOf(RecapWeek("2026-01-05", 10_000.0), RecapWeek("2026-01-12", 10_000.0))
        assertEquals("Averaged 10 km a week.", weeklyChartTitle(flat, UnitSystem.METRIC))
        assertNull(weeklyChartTitle(emptyList(), UnitSystem.METRIC))
    }

    // MARK: - Fitness

    @Test
    fun fitnessRows_showStartAndEndInTheAthletesUnits() {
        val stats = ready.stats!!
        val imperial = fitnessRows(stats.fitness, stats.long_runs, UnitSystem.IMPERIAL)
        assertEquals(listOf("Threshold pace", "Easy pace", "Longest run"), imperial.map { it.label })
        assertEquals("8:04 \u2192 7:31 /mi", imperial[0].value)
        assertEquals("6.0 \u2192 12.0 mi", imperial[2].value)

        val metric = fitnessRows(stats.fitness, stats.long_runs, UnitSystem.METRIC)
        assertEquals("5:01 \u2192 4:40 /km", metric[0].value)
        assertEquals("9.7 \u2192 19.3 km", metric[2].value)
    }

    @Test
    fun fitnessRows_skipWhatIsUnknown() {
        val rows = fitnessRows(
            RecapFitness(easy_pace_end_s_per_km = 360.0),
            RecapLongRuns(),
            UnitSystem.METRIC
        )
        assertEquals(listOf(FitnessRow("Easy pace", "6:00 /km")), rows)
    }

    @Test
    fun fitnessTitle_followsThePaceChanges() {
        val longRuns = RecapLongRuns(first_m = 8_000.0, longest_m = 16_000.0)
        assertEquals("Faster at every effort.", fitnessTitle(ready.stats!!.fitness, longRuns))
        assertEquals(
            "Faster where it counts.",
            fitnessTitle(RecapFitness(300.0, 290.0, 360.0, 365.0), longRuns)
        )
        assertEquals("Built your endurance.", fitnessTitle(RecapFitness(), longRuns))
        assertEquals("Where your fitness landed.", fitnessTitle(RecapFitness(), RecapLongRuns()))
    }

    // MARK: - Coach's review

    @Test
    fun coachReviewState_coversEveryRecapState() {
        assertEquals(CoachReviewState.Review, RecapPreviewData.ready.coachReviewState())
        assertEquals(CoachReviewState.AwaitingResult, RecapPreviewData.resultPending.coachReviewState())
        assertEquals(CoachReviewState.Writing, RecapPreviewData.writing.coachReviewState())
        assertEquals(CoachReviewState.Fallback, RecapPreviewData.narrativeFailed.coachReviewState())
        assertEquals(
            CoachReviewState.Fallback,
            ready.copy(status = RecapStatus.failed, narrative = null).coachReviewState()
        )
    }

    @Test
    fun askCoachPrompt_matchesTheGoal() {
        assertEquals("Want to talk about race day?", askCoachPrompt(ready).first)
        assertEquals("Want to talk about this block?", askCoachPrompt(RecapPreviewData.nonRace).first)
    }

    @Test
    fun biggestWeek_missingFromTheSeries_showsTheDistanceOnly() {
        val volume = RecapVolume(biggest_week = RecapBiggestWeek("2026-01-05", 16_093.44))
        assertEquals("10.0 mi", biggestWeekValue(volume, UnitSystem.IMPERIAL))
    }

    // MARK: - Ended early

    @Test
    fun endedEarly_hasItsOwnHeaderAndNoRaceResult() {
        val ended = RecapPreviewData.endedEarly
        assertEquals("Goal ended early", ended.kicker())
        assertEquals("Jun 1 - Jul 5, 2026 - 5 weeks", ended.dateLine(java.util.Locale.US))
        assertNull(ended.raceCard())
        // Its race was never run, whatever the server says about the result.
        assertNull(ended.copy(race_result = RaceResult.pending).raceCard())
        assertEquals("Goal Completed", RecapPreviewData.ready.kicker())
    }

    @Test
    fun endedEarly_countsDaysForAShortGoal() {
        fun line(end: String) =
            RecapPreviewData.endedEarly.copy(end_date = end, stats = null).dateLine(java.util.Locale.US)
        assertEquals("Jun 1 - Jun 9, 2026 - 9 days", line("2026-06-09"))
        assertEquals("Jun 1 - Jun 1, 2026 - 1 day", line("2026-06-01"))
        assertEquals("Jun 1 - Jun 14, 2026 - 2 weeks", line("2026-06-14"))
    }

    @Test
    fun endedEarly_chartAndFitnessTitles() {
        assertEquals("Five weeks of running.", endedWeeksTitle(5))
        assertEquals("One week of running.", endedWeeksTitle(1))
        assertEquals("14 weeks of running.", endedWeeksTitle(14))
        assertNull(endedWeeksTitle(0))

        val stats = requireNotNull(RecapPreviewData.endedEarly.stats)
        assertEquals("Faster than you started.", fitnessTitle(stats.fitness, stats.long_runs, endedEarly = true))
        assertEquals("Built your endurance.", fitnessTitle(RecapFitness(), stats.long_runs, endedEarly = true))
        val mixed = stats.fitness.copy(threshold_pace_end_s_per_km = 310.0)
        assertEquals("Faster where it counts.", fitnessTitle(mixed, stats.long_runs, endedEarly = true))
    }
}
