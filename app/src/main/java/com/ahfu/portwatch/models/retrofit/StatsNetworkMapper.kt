package com.ahfu.portwatch.models.retrofit

import com.ahfu.portwatch.models.KontainerInspectInfo
import com.ahfu.portwatch.models.KontainerStats
import com.ahfu.portwatch.util.CpuSampleStore
import com.ahfu.portwatch.util.StatsCalculator
import javax.inject.Inject

class StatsNetworkMapper @Inject constructor(
    private val cpuSamples: CpuSampleStore,
) {
    /**
     * Null when the read yields no CPU figure worth showing — see
     * [StatsCalculator.calculate]. Callers skip a null sample and leave whatever
     * the card already shows in place.
     *
     * [containerId] keys the raw counters that the next read is measured
     * against, which is what turns the daemon's jumpy one-second sample into a
     * steady average over the poll interval.
     */
    fun mapStats(containerId: String, entity: PContainerStatsResponse): KontainerStats? {
        val now = System.currentTimeMillis()
        val stats = StatsCalculator.calculate(entity, cpuSamples.previous(containerId), now)
        StatsCalculator.rawSample(entity, now)?.let { cpuSamples.put(containerId, it) }
        return stats
    }

    /** Drop baselines for containers that no longer exist. */
    fun retainCpuSamples(containerIds: Set<String>) = cpuSamples.retain(containerIds)

    fun mapInspect(entity: PContainerInspectResponse): KontainerInspectInfo =
        KontainerInspectInfo(
            healthStatus = entity.state?.health?.status,
            failingStreak = entity.state?.health?.failingStreak,
            oomKilled = entity.state?.oomKilled ?: false,
            exitCode = entity.state?.exitCode,
            restartCount = entity.restartCount ?: 0,
            startedAt = entity.state?.startedAt,
            status = entity.state?.status)
}
