package com.dokeraj.androtainer

import com.dokeraj.androtainer.util.LogCursor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class LogCursorTest {

    private val fmt = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneOffset.UTC)
    private fun render(i: Instant) = fmt.format(i)

    /**
     * Docker frames non-TTY output with an 8-byte header per chunk. The control
     * bytes are stripped as non-printable, but the malformed remainder decodes
     * to U+FFFD - a symbol, not a control character - which survives and is what
     * `clean` drops. Reproducing that here keeps the test honest about what the
     * parser actually receives.
     */
    private fun wire(line: String) = "�$line"

    private fun parse(line: String, showTs: Boolean = false) =
        LogCursor.parse(LogCursor.clean(wire(line))!!, showTs, ::render)

    // ---------------- cleaning ----------------

    @Test
    fun `ansi escapes and the stream header are stripped`() {
        val cleaned = LogCursor.clean(wire("[32m2026-07-21T10:21:55Z hello[0m"))
        assertEquals("2026-07-21T10:21:55Z hello", cleaned)
    }

    @Test
    fun `blank lines are dropped`() {
        assertNull(LogCursor.clean(""))
        assertNull(LogCursor.clean(wire("")))
        assertNull(LogCursor.clean(wire("   ")))
    }

    // ---------------- parsing ----------------

    @Test
    fun `timestamp is split on the first space not a fixed width`() {
        // RFC3339Nano trims trailing zeros, so the prefix is NOT always 30 chars.
        val short = parse("2026-07-21T10:21:55Z started")
        val long = parse("2026-07-21T10:21:55.123456789Z started")

        assertEquals("started", short.logLine)
        assertEquals("started", long.logLine)
        assertEquals(short.epochSec, long.epochSec)
    }

    @Test
    fun `message containing spaces survives intact`() {
        val item = parse("2026-07-21T10:21:55Z GET /api/albums 200 in 41 ms")
        assertEquals("GET /api/albums 200 in 41 ms", item.logLine)
    }

    @Test
    fun `timestamp is rendered when the chip is on`() {
        val item = parse("2026-07-21T10:21:55Z hello", showTs = true)
        assertEquals("10:21:55 - hello", item.logLine)
    }

    @Test
    fun `an unparseable prefix leaves the line untouched`() {
        val item = parse("not-a-timestamp hello world")
        assertEquals("not-a-timestamp hello world", item.logLine)
        assertEquals(0L, item.epochSec)
    }

    // ---------------- merging / de-duplication ----------------

    @Test
    fun `first fetch establishes the cursor`() {
        val incoming = listOf(
            parse("2026-07-21T10:00:00Z a"),
            parse("2026-07-21T10:00:05Z b"))

        val r = LogCursor.merge(emptyList(), incoming, emptySet(), 1000, 0L)

        assertEquals(2, r.items.size)
        assertEquals(Instant.parse("2026-07-21T10:00:05Z").epochSecond, r.sinceEpochSec)
        assertEquals(setOf("2026-07-21T10:00:05Z b"), r.overlapKeys)
    }

    @Test
    fun `lines re-delivered inside the cursor second are dropped`() {
        val first = LogCursor.merge(emptyList(), listOf(
            parse("2026-07-21T10:00:00Z a"),
            parse("2026-07-21T10:00:05Z b")), emptySet(), 1000, 0L)

        // `since` is inclusive, so the daemon sends "b" again alongside "c".
        val second = LogCursor.merge(first.items, listOf(
            parse("2026-07-21T10:00:05Z b"),
            parse("2026-07-21T10:00:09Z c")), first.overlapKeys, 1000, first.sinceEpochSec)

        assertEquals(listOf("a", "b", "c"), second.items.map { it.logLine })
    }

    @Test
    fun `two distinct lines in the same second are both kept`() {
        val first = LogCursor.merge(emptyList(), listOf(
            parse("2026-07-21T10:00:05Z b1")), emptySet(), 1000, 0L)

        val second = LogCursor.merge(first.items, listOf(
            parse("2026-07-21T10:00:05Z b1"),
            parse("2026-07-21T10:00:05Z b2")), first.overlapKeys, 1000, first.sinceEpochSec)

        assertEquals(listOf("b1", "b2"), second.items.map { it.logLine })
        // both now guard the next poll
        assertEquals(2, second.overlapKeys.size)
    }

    @Test
    fun `a genuinely repeated message is not collapsed`() {
        // Same text, different second: a service logging the same line twice is
        // normal and both must survive.
        val first = LogCursor.merge(emptyList(), listOf(
            parse("2026-07-21T10:00:00Z tick")), emptySet(), 1000, 0L)
        val second = LogCursor.merge(first.items, listOf(
            parse("2026-07-21T10:00:01Z tick")), first.overlapKeys, 1000, first.sinceEpochSec)

        assertEquals(listOf("tick", "tick"), second.items.map { it.logLine })
    }

    @Test
    fun `an empty poll leaves the cursor untouched`() {
        val first = LogCursor.merge(emptyList(), listOf(
            parse("2026-07-21T10:00:05Z b")), emptySet(), 1000, 0L)

        val second = LogCursor.merge(first.items, emptyList(), first.overlapKeys, 1000,
            first.sinceEpochSec)

        assertEquals(first.sinceEpochSec, second.sinceEpochSec)
        assertEquals(first.overlapKeys, second.overlapKeys)
        assertEquals(1, second.items.size)
    }

    @Test
    fun `nothing but re-delivered lines leaves the cursor untouched`() {
        val first = LogCursor.merge(emptyList(), listOf(
            parse("2026-07-21T10:00:05Z b")), emptySet(), 1000, 0L)

        val second = LogCursor.merge(first.items, listOf(
            parse("2026-07-21T10:00:05Z b")), first.overlapKeys, 1000, first.sinceEpochSec)

        assertEquals(first.sinceEpochSec, second.sinceEpochSec)
        assertEquals(1, second.items.size)
    }

    @Test
    fun `the window is capped to the requested line count`() {
        var r = LogCursor.merge(emptyList(), (0 until 10).map {
            parse("2026-07-21T10:00:%02dZ line%d".format(it, it))
        }, emptySet(), 1000, 0L)

        r = LogCursor.merge(r.items, listOf(parse("2026-07-21T10:01:00Z newest")),
            r.overlapKeys, 5, r.sinceEpochSec)

        assertEquals(5, r.items.size)
        assertEquals("newest", r.items.last().logLine)
        assertTrue(r.items.none { it.logLine == "line0" })
    }

    @Test
    fun `untimestamped output does not reset the cursor to the beginning`() {
        // Otherwise every poll would refetch the whole log from time zero.
        val first = LogCursor.merge(emptyList(), listOf(
            parse("2026-07-21T10:00:05Z b")), emptySet(), 1000, 0L)

        val second = LogCursor.merge(first.items, listOf(
            parse("no-timestamp-here")), first.overlapKeys, 1000, first.sinceEpochSec)

        assertEquals(first.sinceEpochSec, second.sinceEpochSec)
    }
}
