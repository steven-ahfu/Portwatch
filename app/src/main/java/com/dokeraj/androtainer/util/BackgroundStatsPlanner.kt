package com.dokeraj.androtainer.util

import com.dokeraj.androtainer.models.ContainerStateType
import com.dokeraj.androtainer.models.ContainerThreshold
import com.dokeraj.androtainer.models.Kontainer

/**
 * Selects background metric targets independently from alert configuration.
 *
 * Thresholds enrich a target with alert policy; they never decide whether its
 * utilization history is collected.
 */
object BackgroundStatsPlanner {

    data class Target(
        val container: Kontainer,
        val threshold: ContainerThreshold?,
    )

    fun plan(
        containers: List<Kontainer>,
        thresholds: List<ContainerThreshold>,
    ): List<Target> {
        val thresholdByName = thresholds.associateBy { it.containerName.lowercase() }
        return containers
            .asSequence()
            .filter { it.state == ContainerStateType.RUNNING }
            .map { Target(it, thresholdByName[it.name.lowercase()]) }
            .toList()
    }
}
