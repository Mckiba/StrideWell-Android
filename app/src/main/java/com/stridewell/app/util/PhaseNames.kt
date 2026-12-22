package com.stridewell.app.util

import java.util.Locale

/** The training phase as a title: "build" is "Build phase". Null when there is no phase. */
fun phaseName(label: String?): String? {
    val phase = label?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return when (phase.lowercase(Locale.ROOT)) {
        "base" -> "Base building"
        "build" -> "Build phase"
        "peak" -> "Peak phase"
        "taper" -> "Taper"
        "return_to_running" -> "Return to running"
        "general_fitness" -> "General fitness"
        "recovery" -> "Recovery"
        else -> phase.replace('_', ' ').replaceFirstChar { it.uppercase(Locale.ROOT) }
    }
}
