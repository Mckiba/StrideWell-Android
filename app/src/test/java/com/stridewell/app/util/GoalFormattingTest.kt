package com.stridewell.app.util

import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class GoalFormattingTest {

    private val originalLocale = Locale.getDefault()

    @Before
    fun setUp() = Locale.setDefault(Locale.US)

    @After
    fun tearDown() = Locale.setDefault(originalLocale)

    @Test
    fun roundedDistance_isWholeFromTenUp() {
        fun miles(value: Double) = FormatUtils.roundedDistance(value * 1609.344, UnitSystem.IMPERIAL)
        assertEquals("312 mi", miles(312.4))
        assertEquals("10 mi", miles(9.96))
        assertEquals("9.9 mi", miles(9.94))
        assertEquals("3.4 mi", miles(3.4))
        assertEquals("1 mi", miles(1.0))
        assertEquals("0 mi", miles(0.0))
        assertEquals("98 km", FormatUtils.roundedDistance(98_170.0, UnitSystem.METRIC))
    }

    @Test
    fun dayRange_namesTheYearOnceUnlessItChanges() {
        assertEquals("Oct 5 - Dec 13, 2026", DateUtils.dayRange("2026-10-05", "2026-12-13"))
        assertEquals("Nov 2, 2026 - Jan 10, 2027", DateUtils.dayRange("2026-11-02", "2027-01-10"))
        assertEquals("August 3 - September 27, 2026", DateUtils.dayRange("2026-08-03", "2026-09-27", month = "MMMM"))
        assertEquals("Dec 13, 2026", DateUtils.dayRange(null, "2026-12-13"))
        assertNull(DateUtils.dayRange(null, "soon"))
    }

    @Test
    fun parseDay_ignoresATimeAfterTheDate() {
        assertEquals("May 2, 2027", DateUtils.parseDay("2027-05-02T00:00:00.000Z")?.let { DateUtils.monthDayYear(it) })
    }
}
