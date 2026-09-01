package com.dokeraj.androtainer.models

/**
 * Raw CPU counters from one stats read, kept so the *next* read can be measured
 * against it.
 *
 * Docker hands back a `precpu_stats` block covering its own ~1 second sampling
 * window. Holding on to the counters ourselves lets the app measure over the
 * poll interval instead, which is what makes the live numbers sit still — see
 * [com.dokeraj.androtainer.util.StatsCalculator].
 */
data class CpuSample(
    val totalUsage: Long,
    val systemUsage: Long,
    val onlineCpus: Int,
    val takenAtMillis: Long,
)
