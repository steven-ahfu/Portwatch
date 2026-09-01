package com.dokeraj.androtainer.util

import com.dokeraj.androtainer.models.LogItem
import java.time.Instant

/**
 * Incremental log fetching.
 *
 * The viewer used to re-download the whole tail (up to 5000 lines) on every
 * poll. Docker's `since` parameter lets it ask only for what arrived after the
 * newest line it already holds.
 *
 * Two things make that safe:
 *
 *  - The cursor is the newest line's **own server timestamp**, not the client
 *    clock, so it cannot drift against the daemon and skip lines.
 *  - `since` is inclusive at second granularity, so every line sharing the
 *    cursor second is re-delivered on the next poll. Those are dropped by
 *    matching against [MergeResult.overlapKeys], which holds exactly the lines
 *    already stored at that second.
 *
 * Extracted from the fragment so this can be tested: silent duplication on
 * every refresh is the obvious failure mode and it is invisible until a log is
 * scrolled back through.
 */
object LogCursor {

    // The ESC prefix matters: without it this would eat any literal "[32m"
    // occurring in ordinary log text.
    private val ANSI = Regex("\u001B\\[[;\\d]*m")
    private val NON_PRINTABLE = Regex("\\p{C}")

    data class MergeResult(
        val items: List<LogItem>,
        val sinceEpochSec: Long,
        val overlapKeys: Set<String>,
    )

    /**
     * Clean one raw response line.
     *
     * Returns null for blanks. The leading byte is dropped because Docker's
     * multiplexed stream header leaks one character into each line.
     */
    fun clean(rawResponseLine: String): String? {
        val stripped = NON_PRINTABLE.replace(ANSI.replace(rawResponseLine, ""), "")
        val body = stripped.drop(1)
        return body.ifBlank { null }
    }

    /**
     * Split a cleaned line into its timestamp and message.
     *
     * Splits on the first space rather than taking a fixed 30 characters:
     * Docker emits RFC3339Nano and trims trailing zeros, so the prefix is not a
     * fixed width and a fixed slice cuts into the message.
     *
     * @param render formats the parsed instant when timestamps are being shown.
     */
    fun parse(
        cleanedLine: String,
        showTimestamp: Boolean,
        render: (Instant) -> String,
    ): LogItem {
        val cut = cleanedLine.indexOf(' ')
        if (cut <= 0) return LogItem(cleanedLine, cleanedLine, 0L)

        val stamp = cleanedLine.substring(0, cut)
        val message = cleanedLine.substring(cut + 1)
        val instant = try {
            Instant.parse(stamp)
        } catch (e: Exception) {
            null
        } ?: return LogItem(cleanedLine, cleanedLine, 0L)

        val display = if (showTimestamp) "${render(instant)} - $message" else message
        return LogItem(display, cleanedLine, instant.epochSecond)
    }

    /**
     * Fold a freshly fetched batch into what is already held.
     *
     * @param cap keeps memory bounded to the user's chosen line count.
     */
    fun merge(
        existing: List<LogItem>,
        incoming: List<LogItem>,
        overlapKeys: Set<String>,
        cap: Int,
        previousSince: Long,
    ): MergeResult {
        val fresh = incoming.filterNot { it.raw in overlapKeys }
        val merged = (existing + fresh).takeLast(cap)

        if (fresh.isEmpty()) {
            return MergeResult(merged, previousSince, overlapKeys)
        }

        val newest = merged.maxOfOrNull { it.epochSec } ?: 0L
        if (newest <= 0L) {
            // Untimestamped lines cannot advance the cursor; keep the old one so
            // the next poll does not silently restart from the beginning.
            return MergeResult(merged, previousSince, overlapKeys)
        }

        return MergeResult(
            items = merged,
            sinceEpochSec = newest,
            overlapKeys = merged.filter { it.epochSec == newest }.map { it.raw }.toSet(),
        )
    }
}
