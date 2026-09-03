package com.dokeraj.androtainer.util

import com.dokeraj.androtainer.globalvars.StatsHistoryStore
import com.dokeraj.androtainer.models.StatsHistory
import com.dokeraj.androtainer.models.StatsSeries

/**
 * Sums per-container series into one series for a whole stack.
 *
 * Containers are sampled independently, so their buffers end at different slots
 * and can have different lengths. Values are therefore keyed by their absolute
 * slot number before being added, rather than by position in the array - zipping
 * by index would silently add a container's 10:00 sample to another's 10:05.
 *
 * A container with no sample in a slot contributes nothing to it. That is the
 * right reading for a stack total: a container that was down was genuinely
 * using no CPU.
 */
object StatsAggregator {

    /** Absolute slot of element [index] in [series]. */
    private fun slotAt(series: StatsSeries, index: Int): Long =
        series.lastSlot - (series.cpu.size - 1 - index)

    fun aggregate(
        seriesById: Map<String, StatsSeries>,
        containerIds: Collection<String>,
    ): StatsHistory {
        val present = containerIds.mapNotNull { seriesById[it] }
            .filter { it.cpu.isNotEmpty() }
        if (present.isEmpty()) return StatsHistory.EMPTY

        val newest = present.maxOf { it.lastSlot }
        val oldest = maxOf(
            present.minOf { s -> s.lastSlot - (s.cpu.size - 1) },
            newest - StatsHistoryStore.MAX_SLOTS + 1)
        if (oldest > newest) return StatsHistory.EMPTY

        val width = (newest - oldest + 1).toInt()
        val cpu = FloatArray(width)
        val mem = FloatArray(width)
        val seenCpu = BooleanArray(width)
        val seenMem = BooleanArray(width)

        for (series in present) {
            series.cpu.indices.forEach { i ->
                val slot = slotAt(series, i)
                val at = (slot - oldest).toInt()
                if (at !in 0 until width) return@forEach

                val c = series.cpu.getOrNull(i)
                val m = series.mem.getOrNull(i)
                if (c != null && !c.isNaN()) {
                    cpu[at] += c
                    seenCpu[at] = true
                }
                if (m != null && !m.isNaN()) {
                    mem[at] += m
                    seenMem[at] = true
                }
            }
        }

        // Slots where no container reported stay gaps rather than reading as a
        // stack that briefly dropped to zero.
        return StatsHistory(
            cpu = cpu.mapIndexed { i, v -> if (seenCpu[i]) v else Float.NaN },
            mem = mem.mapIndexed { i, v -> if (seenMem[i]) v else Float.NaN },
        )
    }
}
