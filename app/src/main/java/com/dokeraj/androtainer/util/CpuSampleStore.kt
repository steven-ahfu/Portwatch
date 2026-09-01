package com.dokeraj.androtainer.util

import com.dokeraj.androtainer.models.CpuSample
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The last raw CPU counters seen per container, so [StatsCalculator] can measure
 * over the poll interval instead of Docker's ~1s window.
 *
 * In memory only — a baseline older than [StatsCalculator.MAX_WINDOW_MS] is
 * rejected anyway, so there is nothing here worth persisting. Application-scoped
 * rather than per-screen so moving between the list and the details page does
 * not throw the baseline away and drop back to the noisy daemon window.
 *
 * Concurrent by construction: a sweep fetches many containers at once, and the
 * monitor worker can be sampling in the background at the same time.
 */
@Singleton
class CpuSampleStore @Inject constructor() {

    private val samples = ConcurrentHashMap<String, CpuSample>()

    fun previous(containerId: String): CpuSample? = samples[containerId]

    fun put(containerId: String, sample: CpuSample) {
        samples[containerId] = sample
    }

    /** Forget containers that are gone, so recreated ones cannot accumulate. */
    fun retain(containerIds: Set<String>) {
        if (containerIds.isEmpty()) samples.clear()
        else samples.keys.retainAll(containerIds)
    }
}
