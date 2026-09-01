package com.dokeraj.androtainer.util

import java.util.Locale

/**
 * Docker packs several facts into one human status string
 * ("Up 3 hours (unhealthy)", "Exited (137) 5 minutes ago"). The card renders
 * those as separate elements - an uptime line and a state chip - so they have
 * to come back apart first.
 */
object StatusFormatter {

    private val HEALTH_SUFFIX = Regex("""\s*\((healthy|unhealthy|health: starting)\)""")
    private val EXIT_PARENS = Regex("""^Exited \(\d+\)\s*""", RegexOption.IGNORE_CASE)
    private val EXIT_CODE = Regex("""Exited \((\d+)\)""")

    /** Status with the health suffix removed, sentence-cased for display. */
    fun uptimeLine(status: String): String =
        HEALTH_SUFFIX.replace(status, "")
            // The state chip carries the exit code, so drop it here rather than
            // rendering "Exited (0) 6 months ago" next to an "exited 0" chip.
            .let { EXIT_PARENS.replace(it, "Exited ") }
            .trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }

    /** Exit code out of an "Exited (137) ..." status, or null when absent. */
    fun exitCode(status: String): Int? =
        EXIT_CODE.find(status)?.groupValues?.get(1)?.toIntOrNull()

    /**
     * Compact CPU/memory for the card's metadata row. Memory is shown in MiB
     * without the percentage: the percentage is of the host limit, which is
     * rarely what you want at a glance and doubles the width of the row.
     */
    fun cardStats(cpuPct: Double, memUsedMib: Double): String =
        String.format(Locale.US, "CPU %.1f%%    MEM %.0f MiB", cpuPct, memUsedMib)

    /** Placeholder while a running container's first sample is in flight. */
    const val STATS_PENDING = "CPU —    MEM —"
}
