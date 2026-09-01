package com.dokeraj.androtainer.models

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * A Portainer stack, plus the containers resolved to it client-side.
 *
 * Portainer's stack object does not list its containers: the only link is the
 * com.docker.compose.project label on each container, so membership is derived
 * rather than fetched.
 */
@Parcelize
data class Stack(
    val id: Int,
    val name: String,
    val endpointId: Int,
    val isActive: Boolean,
    val isSwarm: Boolean,
    val gitUrl: String?,
    val gitBranch: String?,
    val gitCredentialId: Int,
    val updateDate: Long,
    val env: List<StackEnvEntry>,
) : Parcelable {
    /** Git-backed stacks redeploy by pulling; file-backed ones re-send the compose file. */
    val isGitBacked: Boolean get() = !gitUrl.isNullOrBlank()
}

@Parcelize
data class StackEnvEntry(val name: String, val value: String) : Parcelable

/** A stack with its resolved members, for the list. */
data class StackWithContainers(
    val stack: Stack?,
    val name: String,
    val containers: List<Kontainer>,
) {
    val runningCount: Int get() = containers.count { it.state == ContainerStateType.RUNNING }
    val totalCount: Int get() = containers.size
    val unhealthyCount: Int get() = containers.count { it.health == HealthState.UNHEALTHY }

    /** Published ports across the whole stack, deduplicated. */
    val publishedPorts: List<String>
        get() = containers.flatMap { c -> c.ports.mapNotNull { it.publicPort } }
            .filter { it.isNotBlank() }.distinct().sortedBy { it.toIntOrNull() ?: 0 }

    val networks: List<String>
        get() = containers.map { it.hostConfig.networkMode }.filter { it.isNotBlank() }.distinct()

    /** Distinct images in the stack - a rough measure of how many services it runs. */
    val imageCount: Int
        get() = containers.map { it.pulledImage.substringBefore(":") }.distinct().size
}
