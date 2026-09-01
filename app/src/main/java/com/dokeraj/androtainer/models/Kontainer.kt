package com.dokeraj.androtainer.models

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class Kontainer(
    val id: String,
    val name: String,
    val status: String,
    val state: ContainerStateType,
    val created: Long,
    val pulledImage: String,
    val maintainerInfo: MaintainerInfo,
    val hostConfig: HostConfig,
    val mounts: List<Mount>,
    val ports: List<Port>,
    val health: HealthState = HealthState.NONE,
    /**
     * Compose project this container belongs to, from the
     * com.docker.compose.project label. Null for anything started outside
     * Compose - Portainer itself, one-off `docker run` containers - which must
     * bucket under "(no stack)" rather than disappearing.
     *
     * Stored as the extracted value rather than the whole label map: Kontainer
     * is Parcelable and travels through Safe Args, so it stays cheap.
     */
    val stackName: String? = null,
): Parcelable


enum class ContainerStateType {
    RUNNING,
    EXITED,
    TRANSITIONING,
    ERRORED,
    CREATED,
    RESTARTING,
    PAUSED
}

enum class HealthState {
    HEALTHY,
    UNHEALTHY,
    STARTING,
    NONE
}

enum class ContainerActionType {
    START, STOP
}

@Parcelize
data class HostConfig(val networkMode: String) : Parcelable

@Parcelize
data class Mount(
    val source: String,
    val destination: String,
    val type: String,
) : Parcelable


@Parcelize
data class Port(
    var privatePort: String,
    var publicPort: String?,
    var type: String,
) : Parcelable

@Parcelize
data class MaintainerInfo(
    var maintainer: String?,
    var url: String?,
) : Parcelable