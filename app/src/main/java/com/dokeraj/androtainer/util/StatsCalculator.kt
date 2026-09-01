package com.dokeraj.androtainer.util

import com.dokeraj.androtainer.models.CpuSample
import com.dokeraj.androtainer.models.KontainerStats
import com.dokeraj.androtainer.models.KontainerStats.Companion.BYTES_PER_MIB
import com.dokeraj.androtainer.models.retrofit.PContainerStatsResponse

/**
 * Docker stats math.
 *
 * `docker stats` derives CPU from `cpu_stats` vs `precpu_stats`, which is the
 * ~1 second window the daemon samples internally. That is an *instantaneous*
 * reading, and as a number to put on a card it is close to useless for a bursty
 * container: polling one real container eight times gave 0.20, 0.19, 0.21,
 * 0.20, 0.18, 0.18, 0.21, then 27.38 — every one of them "correct". On a
 * four-core host the same burst reads well past 100%, which is why cards
 * flickered between 0.2% and 106%.
 *
 * So the preferred window here is the app's own poll interval: two raw counter
 * reads roughly [MIN_WINDOW_MS] apart average the burst over that whole span
 * rather than reporting a random one-second slice of it. Docker's window is
 * kept only as a fallback for the first read of a container, when there is
 * nothing yet to measure against.
 *
 * Memory follows the Portainer UI: `usage - inactive_file`, so reclaimable page
 * cache is not counted as the container's own memory (cgroup v2).
 */
object StatsCalculator {

    /** Shorter than this and the window is no less noisy than Docker's own. */
    const val MIN_WINDOW_MS = 4_000L

    /**
     * Default ceiling on the window: longer than this and the previous counters
     * are stale for a screen that polls every 15s — the app was backgrounded,
     * and the average would describe a span nobody is looking at. Callers that
     * sample on a slower cadence pass their own.
     */
    const val MAX_WINDOW_MS = 120_000L

    /**
     * The figures to display, or null when [dto] yields no CPU reading that can
     * be trusted: counters missing, a counter reset, or a zeroed `precpu_stats`
     * on a first read.
     *
     * Callers drop a null rather than substitute zero. Leaving the previous
     * reading on screen for one more interval beats replacing it with a number
     * that is wrong.
     *
     * @param maxWindowMillis how old [previous] may be and still be measured
     *   against. The foreground default suits a 15s poll; the monitor worker
     *   raises it, because measuring across its whole 15-60 minute gap is the
     *   entire point of the reading it takes.
     * @param allowDaemonWindow whether to fall back to Docker's own ~1s window
     *   when there is no usable baseline. The screens want a number to show, so
     *   they allow it. The worker does not: a threshold alert must not be
     *   decided by a one-second slice.
     */
    fun calculate(
        dto: PContainerStatsResponse,
        previous: CpuSample?,
        nowMillis: Long,
        maxWindowMillis: Long = MAX_WINDOW_MS,
        allowDaemonWindow: Boolean = true,
    ): KontainerStats? {
        val current = rawSample(dto, nowMillis) ?: return null

        val cpuPct = pollWindowCpu(previous, current, maxWindowMillis)
            ?: (if (allowDaemonWindow) daemonWindowCpu(dto, current) else null)
            ?: return null

        return KontainerStats(
            cpuPct = cpuPct,
            memUsedBytes = memoryUsedBytes(dto),
            memLimitBytes = dto.memoryStats?.limit ?: 0L)
    }

    /**
     * Memory needs no window — one sample carries it.
     *
     * Exposed on its own so a caller that could not produce a CPU figure can
     * still act on memory. The worker's first run after a reboot has no CPU
     * baseline, and a memory threshold should not go unchecked for an interval
     * because of that.
     */
    fun memoryUsedMib(dto: PContainerStatsResponse): Double =
        memoryUsedBytes(dto) / BYTES_PER_MIB

    private fun memoryUsedBytes(dto: PContainerStatsResponse): Long {
        val usage = dto.memoryStats?.usage ?: 0L
        val inactiveFile = dto.memoryStats?.stats?.inactiveFile ?: 0L
        return (usage - inactiveFile).coerceAtLeast(0L)
    }

    /**
     * The counters to measure the next read against.
     *
     * Recorded even when [calculate] returned null: a container whose first read
     * has an unusable `precpu_stats` would otherwise never acquire a baseline,
     * and so would never produce a reading at all.
     */
    fun rawSample(dto: PContainerStatsResponse, nowMillis: Long): CpuSample? {
        val cpu = dto.cpuStats ?: return null
        val cpuUsage = cpu.cpuUsage ?: return null
        val totalUsage = cpuUsage.totalUsage ?: return null
        val systemUsage = cpu.systemCpuUsage ?: return null

        val onlineCpus = cpu.onlineCpus
            ?: cpuUsage.percpuUsage?.size?.takeIf { it > 0 }
            ?: 1

        return CpuSample(totalUsage, systemUsage, onlineCpus, nowMillis)
    }

    /** Averaged over the caller's own interval — the reading actually used. */
    private fun pollWindowCpu(
        previous: CpuSample?,
        current: CpuSample,
        maxWindowMillis: Long,
    ): Double? {
        if (previous == null) return null
        // A core going offline mid-window makes the two reads incomparable.
        if (previous.onlineCpus != current.onlineCpus) return null

        val elapsed = current.takenAtMillis - previous.takenAtMillis
        if (elapsed < MIN_WINDOW_MS || elapsed > maxWindowMillis) return null

        return percentage(
            cpuDelta = current.totalUsage - previous.totalUsage,
            systemDelta = current.systemUsage - previous.systemUsage,
            onlineCpus = current.onlineCpus)
    }

    /** Docker's own ~1s window — first read of a container only. */
    private fun daemonWindowCpu(
        dto: PContainerStatsResponse,
        current: CpuSample,
    ): Double? {
        val previous = dto.precpuStats ?: return null
        val previousTotal = previous.cpuUsage?.totalUsage ?: return null
        val previousSystem = previous.systemCpuUsage ?: return null

        // A zeroed precpu block means the daemon had no earlier read of its own.
        // Subtracting zero turns the container's entire lifetime into the
        // "delta" and reports its lifetime average as though it were current —
        // which is how a container sitting at 0.2% reports 106%.
        if (previousTotal <= 0L || previousSystem <= 0L) return null

        return percentage(
            cpuDelta = current.totalUsage - previousTotal,
            systemDelta = current.systemUsage - previousSystem,
            onlineCpus = current.onlineCpus)
    }

    private fun percentage(cpuDelta: Long, systemDelta: Long, onlineCpus: Int): Double? {
        // A negative delta means the counter reset under us — the container
        // restarted between reads. There is no percentage to report for that.
        if (cpuDelta < 0L || systemDelta <= 0L) return null

        val pct = cpuDelta.toDouble() / systemDelta * onlineCpus * 100.0
        if (pct.isNaN() || pct.isInfinite()) return null

        // The host cannot hand a container more than every core it has.
        return pct.coerceIn(0.0, onlineCpus * 100.0)
    }
}
