package com.dokeraj.androtainer.models

import com.dokeraj.androtainer.globalvars.StatsHistoryStore

/**
 * Persisted CPU/memory series for one container.
 *
 * Gson-serialized, so the fields are plain and nullable-tolerant: entries
 * written by an older build must still deserialize. `lastSlot` is the epoch
 * second divided by the slot size, which keeps the JSON small and makes gap
 * detection a subtraction.
 */
data class StatsSeries(
    var lastSlot: Long = 0L,
    var cpu: MutableList<Float> = mutableListOf(),
    var mem: MutableList<Float> = mutableListOf(),
) {
    /**
     * Append one sample at [slot]. Slots between the last sample and this one
     * are filled with NaN so a gap in collection renders as a gap rather than
     * silently compressing the time axis.
     */
    fun append(slot: Long, cpuPct: Double, memMib: Double) {
        if (cpu.isEmpty()) {
            lastSlot = slot
        } else {
            when {
                slot == lastSlot -> {
                    // same slot: keep the most recent reading
                    cpu[cpu.lastIndex] = cpuPct.toFloat()
                    mem[mem.lastIndex] = memMib.toFloat()
                    return
                }
                slot < lastSlot -> return // clock went backwards; ignore
                else -> {
                    val gap = (slot - lastSlot - 1).coerceAtMost(StatsHistoryStore.MAX_SLOTS.toLong())
                    repeat(gap.toInt()) {
                        cpu.add(Float.NaN)
                        mem.add(Float.NaN)
                    }
                    lastSlot = slot
                }
            }
        }
        cpu.add(cpuPct.toFloat())
        mem.add(memMib.toFloat())

        while (cpu.size > StatsHistoryStore.MAX_SLOTS) cpu.removeAt(0)
        while (mem.size > StatsHistoryStore.MAX_SLOTS) mem.removeAt(0)
    }

    fun toHistory(): StatsHistory = StatsHistory(cpu.toList(), mem.toList())
}

/** Immutable view handed to the UI. */
data class StatsHistory(
    val cpu: List<Float>,
    val mem: List<Float>,
) {
    val hasCpu: Boolean get() = cpu.count { !it.isNaN() } >= 2
    val hasMem: Boolean get() = mem.count { !it.isNaN() } >= 2

    /** Minutes of wall-clock the series spans, for the chart caption. */
    val spanMinutes: Int
        get() = (maxOf(cpu.size, mem.size) * StatsHistoryStore.SLOT_SECONDS / 60).toInt()

    companion object {
        val EMPTY = StatsHistory(emptyList(), emptyList())
    }
}
