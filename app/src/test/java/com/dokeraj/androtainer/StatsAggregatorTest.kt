package com.dokeraj.androtainer

import com.dokeraj.androtainer.models.StatsSeries
import com.dokeraj.androtainer.util.StatsAggregator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsAggregatorTest {

    /** Series ending at [lastSlot] with [values] oldest-first. */
    private fun series(lastSlot: Long, vararg values: Float) = StatsSeries(
        lastSlot = lastSlot,
        cpu = values.toMutableList(),
        mem = values.map { it * 10 }.toMutableList(),
    )

    @Test
    fun `no data yields an empty history`() {
        assertEquals(StatsAggregator.aggregate(emptyMap(), listOf("a")).cpu, emptyList<Float>())
        assertFalse(StatsAggregator.aggregate(emptyMap(), listOf("a")).hasCpu)
    }

    @Test
    fun `a single container passes through unchanged`() {
        val r = StatsAggregator.aggregate(mapOf("a" to series(100, 1f, 2f, 3f)), listOf("a"))
        assertEquals(listOf(1f, 2f, 3f), r.cpu)
    }

    @Test
    fun `aligned series are summed slot by slot`() {
        val r = StatsAggregator.aggregate(
            mapOf("a" to series(100, 1f, 2f, 3f), "b" to series(100, 10f, 20f, 30f)),
            listOf("a", "b"))
        assertEquals(listOf(11f, 22f, 33f), r.cpu)
    }

    @Test
    fun `series ending at different slots align by absolute slot not by index`() {
        // "b" is one slot behind. Zipping by index would add b's slot-99 sample
        // to a's slot-100 sample; alignment must be by absolute slot.
        val a = series(100, 1f, 2f, 3f)   // slots 98, 99, 100
        val b = series(99, 10f, 20f)      // slots 98, 99

        val r = StatsAggregator.aggregate(mapOf("a" to a, "b" to b), listOf("a", "b"))

        assertEquals(3, r.cpu.size)
        assertEquals(11f, r.cpu[0])   // 1 + 10 at slot 98
        assertEquals(22f, r.cpu[1])   // 2 + 20 at slot 99
        assertEquals(3f, r.cpu[2])    // only a reported slot 100
    }

    @Test
    fun `a container with no samples contributes nothing`() {
        val r = StatsAggregator.aggregate(
            mapOf("a" to series(100, 5f, 5f)), listOf("a", "stopped"))
        assertEquals(listOf(5f, 5f), r.cpu)
    }

    @Test
    fun `ids that are not in the map are ignored`() {
        val r = StatsAggregator.aggregate(mapOf("a" to series(100, 4f)), listOf("a", "ghost"))
        assertEquals(listOf(4f), r.cpu)
    }

    @Test
    fun `memory is summed alongside cpu`() {
        val r = StatsAggregator.aggregate(
            mapOf("a" to series(100, 1f, 2f), "b" to series(100, 3f, 4f)),
            listOf("a", "b"))
        // series() writes mem as cpu * 10
        assertEquals(listOf(40f, 60f), r.mem)
    }

    @Test
    fun `memory-only background sample does not manufacture zero cpu`() {
        val sample = StatsSeries(
            lastSlot = 100,
            cpu = mutableListOf(Float.NaN),
            mem = mutableListOf(256f),
        )

        val result = StatsAggregator.aggregate(mapOf("a" to sample), listOf("a"))

        assertTrue(result.cpu.single().isNaN())
        assertEquals(256f, result.mem.single())
    }

    @Test
    fun `a slot nobody reported stays a gap rather than reading as zero`() {
        val a = StatsSeries(
            lastSlot = 102,
            cpu = mutableListOf(1f, Float.NaN, 3f),
            mem = mutableListOf(1f, Float.NaN, 3f))

        val r = StatsAggregator.aggregate(mapOf("a" to a), listOf("a"))

        assertEquals(3, r.cpu.size)
        assertTrue(r.cpu[1].isNaN())
        assertEquals(1f, r.cpu[0])
        assertEquals(3f, r.cpu[2])
    }

    @Test
    fun `one container covering a gap in another still sums`() {
        val a = StatsSeries(lastSlot = 101,
            cpu = mutableListOf(1f, Float.NaN), mem = mutableListOf(1f, Float.NaN))
        val b = series(101, 10f, 20f)

        val r = StatsAggregator.aggregate(mapOf("a" to a, "b" to b), listOf("a", "b"))

        assertEquals(11f, r.cpu[0])
        // a had no sample here, so the total is just b - not a gap
        assertEquals(20f, r.cpu[1])
    }

    @Test
    fun `two real points are enough to draw`() {
        assertTrue(StatsAggregator.aggregate(
            mapOf("a" to series(100, 1f, 2f)), listOf("a")).hasCpu)
        assertFalse(StatsAggregator.aggregate(
            mapOf("a" to series(100, 1f)), listOf("a")).hasCpu)
    }
}
