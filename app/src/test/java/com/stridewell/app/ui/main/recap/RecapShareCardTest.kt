package com.stridewell.app.ui.main.recap

import com.stridewell.app.model.CycleRecap
import com.stridewell.app.model.RecapGoalStats
import com.stridewell.app.model.RecapStats
import com.stridewell.app.ui.main.recap.ShareCardContent.BarKind
import com.stridewell.app.ui.main.recap.ShareCardContent.Stat
import com.stridewell.app.ui.main.recap.ShareCardContent.Style
import com.stridewell.app.util.UnitSystem
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RecapShareCardTest {

    private val originalLocale = Locale.getDefault()
    private val race = RecapPreviewData.ready
    private val block = RecapPreviewData.nonRace

    @Before
    fun setUp() = Locale.setDefault(Locale.US)

    @After
    fun tearDown() = Locale.setDefault(originalLocale)

    private fun card(recap: CycleRecap, unit: UnitSystem = UnitSystem.IMPERIAL) = requireNotNull(shareCardContent(recap, unit))

    private fun CycleRecap.withStats(transform: (RecapStats) -> RecapStats) = copy(stats = transform(requireNotNull(stats)))
    private fun CycleRecap.withGoal(transform: (RecapGoalStats) -> RecapGoalStats) = withStats { it.copy(goal = transform(it.goal)) }

    @Test
    fun onlyACompletedGoalWithItsResultAndNumbersCanBeShared() {
        assertTrue(race.canShare)
        assertTrue(block.canShare)
        assertTrue(RecapPreviewData.postponed.canShare)
        assertFalse(RecapPreviewData.endedEarly.canShare)
        assertFalse(RecapPreviewData.resultPending.canShare)
        assertFalse(RecapPreviewData.rebuilding.canShare)
        assertFalse(RecapPreviewData.building.canShare)
        assertNull(shareCardContent(RecapPreviewData.endedEarly, UnitSystem.IMPERIAL))
    }

    @Test
    fun raceWithAFinishTime_leadsWithTheTime() {
        val card = card(race)
        assertEquals(Style.Race, card.style)
        assertEquals("Goal completed", card.status)
        assertEquals("1:36:12", card.hero)
        assertEquals("3:48 under goal", card.subline)
        assertEquals("Lake Sammamish Half Marathon", card.name)
        assertEquals("March 7, 2026", card.date)
        assertEquals(
            listOf(Stat("10", "weeks"), Stat("285 mi", "trained"), Stat("46", "runs"), Stat("7:20", "per mile")),
            card.stats
        )
        assertEquals(listOf(Stat("459 km", "trained"), Stat("4:33", "per km")), card(race, UnitSystem.METRIC).stats.let { listOf(it[1], it[3]) })
    }

    @Test
    fun margin_isLeftOutWhenTheGoalWasMissedOrNotSet() {
        assertNull(card(race.withGoal { it.copy(goal_met = false, margin_s = -60) }).subline)
        assertNull(card(race.withGoal { it.copy(goal_met = null, margin_s = null, goal_time_s = null) }).subline)
    }

    @Test
    fun raceBars_markTheTaperAndRaceWeek() {
        val bars = card(race).bars
        assertEquals(10, bars.size)
        assertEquals(1f, bars[7].fraction)
        assertEquals(List(8) { BarKind.Week } + BarKind.Taper + BarKind.RaceWeek, bars.map { it.kind })
    }

    @Test
    fun fitnessBlock_leadsWithTheDistance() {
        val card = card(block)
        assertEquals(Style.Distance, card.style)
        assertEquals("Block complete", card.status)
        assertEquals("285 mi", card.hero)
        assertEquals("8 weeks of building fitness", card.subline)
        assertEquals("January 5 - March 1, 2026", card.date)
        assertEquals(
            listOf(Stat("8", "weeks"), Stat("46", "runs"), Stat("38 mi", "biggest week"), Stat("29 sec", "faster per mile")),
            card.stats
        )
        assertTrue(card.bars.all { it.kind == BarKind.Week })
    }

    @Test
    fun easyPace_isShownOnlyWhenItGotFaster() {
        fun gain(start: Double?, end: Double?) = card(
            block.withStats { it.copy(fitness = it.fitness.copy(easy_pace_start_s_per_km = start, easy_pace_end_s_per_km = end)) },
            UnitSystem.METRIC
        ).stats.getOrNull(3)

        assertEquals(Stat("9 sec", "faster per km"), gain(360.0, 351.0))
        assertNull(gain(351.0, 360.0))
        assertNull(gain(360.0, 359.8))
        assertNull(gain(null, 351.0))
    }

    @Test
    fun aRaceThatWasNotRun_isAboutTheTraining() {
        val card = card(RecapPreviewData.postponed)
        assertEquals(Style.Distance, card.style)
        assertEquals("Plan complete", card.status)
        assertEquals("10 weeks of training", card.subline)
        assertEquals("December 29, 2025 - March 7, 2026", card.date)
        assertTrue(card.bars.all { it.kind == BarKind.Week })
    }

    @Test
    fun singleWeekAndRun_readAsOne() {
        val card = card(block.withStats { it.copy(period = it.period.copy(weeks = 1), volume = it.volume.copy(runs = 1)) })
        assertEquals("1 week of building fitness", card.subline)
        assertEquals(listOf(Stat("1", "week"), Stat("1", "run")), card.stats.take(2))
    }

    @Test
    fun withoutWeeklyDistances_thereAreNoBars() {
        assertTrue(card(block.withStats { it.copy(volume = it.volume.copy(weekly = emptyList(), biggest_week = null)) }).bars.isEmpty())
    }
}
