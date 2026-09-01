package com.dokeraj.androtainer

import com.dokeraj.androtainer.models.CpuSample
import com.dokeraj.androtainer.models.retrofit.PContainerStatsResponse
import com.dokeraj.androtainer.util.StatsCalculator
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class StatsCalculatorTest {

    private val now = 1_700_000_000_000L

    private fun statsJson(
        cpuTotal: Long,
        precpuTotal: Long,
        systemCpu: Long?,
        precpuSystem: Long?,
        onlineCpus: Int?,
        percpu: List<Long>? = null,
        memUsage: Long? = null,
        memLimit: Long? = null,
        inactiveFile: Long? = null,
    ): PContainerStatsResponse {
        val json = """
        {
          "cpu_stats": {
            "cpu_usage": {"total_usage": $cpuTotal ${percpu?.let { ""","percpu_usage": $it""" } ?: ""}},
            ${systemCpu?.let { """"system_cpu_usage": $it,""" } ?: ""}
            ${onlineCpus?.let { """"online_cpus": $it""" } ?: """"online_cpus": null"""}
          },
          "precpu_stats": {
            "cpu_usage": {"total_usage": $precpuTotal},
            ${precpuSystem?.let { """"system_cpu_usage": $it""" } ?: """"system_cpu_usage": null"""}
          },
          "memory_stats": {
            ${memUsage?.let { """"usage": $it,""" } ?: ""}
            ${memLimit?.let { """"limit": $it,""" } ?: ""}
            "stats": {${inactiveFile?.let { """"inactive_file": $it""" } ?: ""}}
          }
        }
        """.trimIndent()
        return Gson().fromJson(json, PContainerStatsResponse::class.java)
    }

    /** A container's first read, with nothing yet to measure it against. */
    private fun firstRead(dto: PContainerStatsResponse) =
        StatsCalculator.calculate(dto, previous = null, nowMillis = now)

    // ---- daemon window (first read of a container) --------------------------

    @Test
    fun `computes cpu pct and mem from live-verified reference sample`() {
        // Golden values from PORTAINER_API_REFERENCE: immich_server returned
        // cpu%=2.15, mem_used=479.9 MiB, limit=19852.1 MiB (usage - inactive_file)
        val memUsed = (479.9 * 1048576).toLong()
        val inactive = (100.0 * 1048576).toLong()
        val dto = statsJson(
            cpuTotal = 1_021_500_000L,
            precpuTotal = 1_000_000_000L,
            systemCpu = 5_000_000_000L,
            precpuSystem = 4_000_000_000L,
            onlineCpus = 1,
            memUsage = memUsed + inactive,
            memLimit = (19852.1 * 1048576).toLong(),
            inactiveFile = inactive)

        val stats = firstRead(dto)!!
        assertEquals(2.15, stats.cpuPct, 0.001)
        assertEquals(479.9, stats.memUsedMib, 0.1)
        assertEquals(19852.1, stats.memLimitMib, 0.1)
        assertEquals(479.9 / 19852.1 * 100.0, stats.memPct, 0.01)
    }

    @Test
    fun `missing online_cpus falls back to percpu list size`() {
        val dto = statsJson(
            cpuTotal = 200L, precpuTotal = 100L,
            systemCpu = 2000L, precpuSystem = 1000L,
            onlineCpus = null,
            percpu = listOf(50L, 50L, 50L, 50L))
        // (100/1000) * 4 * 100 = 40%
        assertEquals(40.0, firstRead(dto)!!.cpuPct, 0.001)
    }

    @Test
    fun `missing percpu and online_cpus falls back to one core`() {
        val dto = statsJson(
            cpuTotal = 200L, precpuTotal = 100L,
            systemCpu = 2000L, precpuSystem = 1000L,
            onlineCpus = null)
        assertEquals(10.0, firstRead(dto)!!.cpuPct, 0.001)
    }

    // ---- readings that must not be shown ------------------------------------

    @Test
    fun `zeroed precpu on a first read yields no reading`() {
        // The 106% bug: a daemon with no earlier read of its own sends a zeroed
        // precpu block. Subtracting zero turns the container's whole lifetime
        // into the delta, so an idle container reports its lifetime average as
        // though it were current usage.
        val dto = statsJson(
            cpuTotal = 400_872_309_877_463L, precpuTotal = 0L,
            systemCpu = 17_098_010_330_000_000L, precpuSystem = 0L,
            onlineCpus = 4)
        assertNull(firstRead(dto))
    }

    @Test
    fun `zero system delta yields no reading`() {
        val dto = statsJson(
            cpuTotal = 500L, precpuTotal = 100L,
            systemCpu = 1000L, precpuSystem = 1000L,
            onlineCpus = 4)
        assertNull(firstRead(dto))
    }

    @Test
    fun `missing system_cpu_usage yields no reading`() {
        val dto = statsJson(
            cpuTotal = 200L, precpuTotal = 100L,
            systemCpu = null, precpuSystem = null,
            onlineCpus = 1, memUsage = 1048576L)
        assertNull(firstRead(dto))
    }

    @Test
    fun `counter reset between polls yields no reading`() {
        // Container restarted: its cumulative usage went backwards.
        val previous = CpuSample(
            totalUsage = 9_000L, systemUsage = 100_000L, onlineCpus = 4,
            takenAtMillis = now - 15_000L)
        val dto = statsJson(
            cpuTotal = 50L, precpuTotal = 0L,
            systemCpu = 160_000L, precpuSystem = 0L,
            onlineCpus = 4)
        assertNull(StatsCalculator.calculate(dto, previous, now))
    }

    // ---- poll window (the reading actually shown) ---------------------------

    @Test
    fun `poll window is preferred over the daemon window`() {
        // Daemon window says 80%; over the poll interval it is 10%.
        val previous = CpuSample(
            totalUsage = 1_000L, systemUsage = 10_000L, onlineCpus = 4,
            takenAtMillis = now - 15_000L)
        val dto = statsJson(
            cpuTotal = 2_000L, precpuTotal = 1_800L,
            systemCpu = 50_000L, precpuSystem = 49_000L,
            onlineCpus = 4)

        // poll: (1000/40000) * 4 * 100 = 10; daemon: (200/1000) * 4 * 100 = 80
        assertEquals(10.0, StatsCalculator.calculate(dto, previous, now)!!.cpuPct, 0.001)
    }

    @Test
    fun `poll window averages a burst the daemon window reports as a spike`() {
        // Regression for the jumping cards, in the user's own numbers.
        //
        // A container on a 4-core host idles at 0.2% and spends one second of a
        // 15s interval burning 1.06 cores. Docker's own window happens to land
        // on that second and reports 106%; the next poll misses it and reports
        // 0.2% again. Averaged over the interval the app actually sampled, the
        // same burst is a steady 7.3%.
        val previous = CpuSample(
            totalUsage = 500_000_000_000L,
            systemUsage = 1_000_000_000_000L,
            onlineCpus = 4,
            takenAtMillis = now - 15_000L)

        val idleNanos = 2_000_000L * 14          // 0.2% of one core, 14 seconds
        val burstNanos = 1_060_000_000L          // 1.06 cores, one second
        val cpuTotal = previous.totalUsage + burstNanos + idleNanos
        val systemCpu = previous.systemUsage + 60_000_000_000L  // 15s x 4 cores

        val dto = statsJson(
            cpuTotal = cpuTotal,
            // the daemon's own second happens to be the burst
            precpuTotal = cpuTotal - burstNanos,
            systemCpu = systemCpu,
            precpuSystem = systemCpu - 4_000_000_000L,
            onlineCpus = 4)

        // What the card used to show, and what made it look broken.
        assertEquals(106.0, firstRead(dto)!!.cpuPct, 0.01)

        // What it shows now.
        assertEquals(7.25, StatsCalculator.calculate(dto, previous, now)!!.cpuPct, 0.01)
    }

    @Test
    fun `stale previous sample falls back to the daemon window`() {
        // App was backgrounded; averaging over that gap describes nothing useful.
        val previous = CpuSample(
            totalUsage = 100L, systemUsage = 1_000L, onlineCpus = 1,
            takenAtMillis = now - StatsCalculator.MAX_WINDOW_MS - 1)
        val dto = statsJson(
            cpuTotal = 200L, precpuTotal = 100L,
            systemCpu = 2000L, precpuSystem = 1000L,
            onlineCpus = 1)
        assertEquals(10.0, StatsCalculator.calculate(dto, previous, now)!!.cpuPct, 0.001)
    }

    @Test
    fun `window shorter than the minimum falls back to the daemon window`() {
        val previous = CpuSample(
            totalUsage = 100L, systemUsage = 1_000L, onlineCpus = 1,
            takenAtMillis = now - (StatsCalculator.MIN_WINDOW_MS - 1))
        val dto = statsJson(
            cpuTotal = 200L, precpuTotal = 100L,
            systemCpu = 2000L, precpuSystem = 1000L,
            onlineCpus = 1)
        assertEquals(10.0, StatsCalculator.calculate(dto, previous, now)!!.cpuPct, 0.001)
    }

    @Test
    fun `core count change falls back to the daemon window`() {
        val previous = CpuSample(
            totalUsage = 100L, systemUsage = 1_000L, onlineCpus = 8,
            takenAtMillis = now - 15_000L)
        val dto = statsJson(
            cpuTotal = 200L, precpuTotal = 100L,
            systemCpu = 2000L, precpuSystem = 1000L,
            onlineCpus = 1)
        assertEquals(10.0, StatsCalculator.calculate(dto, previous, now)!!.cpuPct, 0.001)
    }

    @Test
    fun `cpu pct is capped at every core the host has`() {
        val dto = statsJson(
            cpuTotal = 1_000_000L, precpuTotal = 1L,
            systemCpu = 1_001L, precpuSystem = 1L,
            onlineCpus = 2)
        assertEquals(200.0, firstRead(dto)!!.cpuPct, 0.001)
    }

    // ---- the monitor worker's window ---------------------------------------

    @Test
    fun `a caller can measure across a much longer window than the default`() {
        // The worker samples 15 minutes apart, which the screen-oriented default
        // ceiling would reject outright.
        val fifteenMin = 15 * 60 * 1000L
        val previous = CpuSample(
            totalUsage = 1_000_000_000L, systemUsage = 10_000_000_000L, onlineCpus = 4,
            takenAtMillis = now - fifteenMin)
        val dto = statsJson(
            cpuTotal = previous.totalUsage + 3_600_000_000L,
            precpuTotal = 1_000L,
            systemCpu = previous.systemUsage + 3_600_000_000_000L,
            precpuSystem = 1L,
            onlineCpus = 4)

        assertNull(StatsCalculator.calculate(dto, previous, now, allowDaemonWindow = false))

        val stats = StatsCalculator.calculate(dto, previous, now,
            maxWindowMillis = 2 * fifteenMin, allowDaemonWindow = false)
        // (3.6e9 / 3.6e12) * 4 * 100 = 0.4%
        assertEquals(0.4, stats!!.cpuPct, 0.001)
    }

    @Test
    fun `the daemon window can be refused outright`() {
        // A threshold alert must not be decided by a random one-second slice, so
        // the worker takes no reading at all rather than that fallback.
        val dto = statsJson(
            cpuTotal = 200L, precpuTotal = 100L,
            systemCpu = 2000L, precpuSystem = 1000L,
            onlineCpus = 1)

        assertEquals(10.0, firstRead(dto)!!.cpuPct, 0.001)
        assertNull(StatsCalculator.calculate(dto, previous = null, nowMillis = now,
            allowDaemonWindow = false))
    }

    @Test
    fun `memory is readable without any cpu window`() {
        val dto = statsJson(
            cpuTotal = 200L, precpuTotal = 0L,
            systemCpu = 2000L, precpuSystem = 0L,
            onlineCpus = 1,
            memUsage = 3 * 1048576L, inactiveFile = 1048576L)

        // No CPU figure is available at all...
        assertNull(StatsCalculator.calculate(dto, null, now, allowDaemonWindow = false))
        // ...but a memory threshold can still be checked this run.
        assertEquals(2.0, StatsCalculator.memoryUsedMib(dto), 0.001)
    }

    // ---- baseline bookkeeping ----------------------------------------------

    @Test
    fun `raw sample is available even when no reading can be computed`() {
        // Otherwise a container whose first read has an unusable precpu block
        // never acquires a baseline, and so never produces a reading at all.
        val dto = statsJson(
            cpuTotal = 900L, precpuTotal = 0L,
            systemCpu = 5_000L, precpuSystem = 0L,
            onlineCpus = 4)
        assertNull(firstRead(dto))

        val sample = StatsCalculator.rawSample(dto, now)
        assertNotNull(sample)
        assertEquals(900L, sample!!.totalUsage)
        assertEquals(5_000L, sample.systemUsage)
        assertEquals(4, sample.onlineCpus)
        assertEquals(now, sample.takenAtMillis)
    }

    // ---- memory -------------------------------------------------------------

    @Test
    fun `missing inactive_file uses raw usage`() {
        val dto = statsJson(
            cpuTotal = 200L, precpuTotal = 100L,
            systemCpu = 2000L, precpuSystem = 1000L,
            onlineCpus = 1,
            memUsage = 1048576L, memLimit = 2097152L)
        val stats = firstRead(dto)!!
        assertEquals(1.0, stats.memUsedMib, 0.001)
        assertEquals(50.0, stats.memPct, 0.001)
    }

    @Test
    fun `zero or absent limit yields zero mem pct`() {
        val dto = statsJson(
            cpuTotal = 200L, precpuTotal = 100L,
            systemCpu = 2000L, precpuSystem = 1000L,
            onlineCpus = 1, memUsage = 1048576L)
        assertEquals(0.0, firstRead(dto)!!.memPct, 0.0)
    }

    @Test
    fun `inactive_file is excluded from used memory`() {
        val dto = statsJson(
            cpuTotal = 200L, precpuTotal = 100L,
            systemCpu = 2000L, precpuSystem = 1000L,
            onlineCpus = 1,
            memUsage = 3 * 1048576L, memLimit = 10 * 1048576L, inactiveFile = 1048576L)
        assertEquals(2.0, firstRead(dto)!!.memUsedMib, 0.001)
    }
}
