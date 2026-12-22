package com.stridewell.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhaseNamesTest {

    @Test
    fun knownPhases_haveTheirOwnNames() {
        val names = mapOf(
            "base" to "Base building",
            "build" to "Build phase",
            "peak" to "Peak phase",
            "taper" to "Taper",
            "return_to_running" to "Return to running",
            "general_fitness" to "General fitness",
            "recovery" to "Recovery"
        )
        names.forEach { (label, name) -> assertEquals(name, phaseName(label)) }
    }

    @Test
    fun caseDoesNotMatter() {
        assertEquals("Recovery", phaseName("Recovery"))
        assertEquals("Build phase", phaseName("BUILD"))
        assertEquals("Return to running", phaseName("Return_To_Running"))
    }

    @Test
    fun unknownPhases_readAsWords() {
        assertEquals("Speed block", phaseName("speed_block"))
        assertEquals("Race week", phaseName("Race week"))
    }

    @Test
    fun noPhase_hasNoName() {
        assertNull(phaseName(null))
        assertNull(phaseName(""))
        assertNull(phaseName("  "))
    }
}
