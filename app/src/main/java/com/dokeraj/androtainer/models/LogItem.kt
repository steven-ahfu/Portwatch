package com.dokeraj.androtainer.models

/**
 * One log line.
 *
 * [raw] keeps the server's own text (timestamp prefix included) because it is
 * both the de-duplication key for the overlap window and the source the display
 * string is re-derived from when the timestamp chip is toggled. [epochSec] is
 * the cursor Docker is asked to resume from.
 */
data class LogItem(
    val logLine: String,
    val raw: String = logLine,
    val epochSec: Long = 0L,
)
