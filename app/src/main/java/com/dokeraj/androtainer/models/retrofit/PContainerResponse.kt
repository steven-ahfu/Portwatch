package com.dokeraj.androtainer.models.retrofit

import com.google.gson.annotations.SerializedName

data class PContainerResponse(
    @SerializedName("Id") val id: String,
    @SerializedName("Names") val names: List<String>,
    @SerializedName("Status") val status: String,
    @SerializedName("State") val state: String,
    @SerializedName("Created") val created: Long,
    @SerializedName("Image") val pulledImage: String,
    /**
     * The whole label map, not just maintainer/url.
     *
     * This was previously deserialized into the 2-field MaintainerInfo class,
     * which silently discarded every other label - including
     * com.docker.compose.project, the ONLY link between a container and its
     * stack. Keep it a raw map; maintainer/url are derived in NetworkMapper.
     */
    @SerializedName("Labels") val labels: Map<String, String>? = null,
    @SerializedName("HostConfig") val hostConfig: HostConfig,
    @SerializedName("Mounts") val mounts: List<Mount>,
    @SerializedName("Ports") val ports: List<Port>,
)

data class HostConfig(@SerializedName("NetworkMode") var networkMode: String)

class Mount(
    @SerializedName("Source") var source: String,
    @SerializedName("Destination") var destination: String,
    @SerializedName("Type") var type: String,
)

class Port(
    @SerializedName("PrivatePort") var privatePort: String,
    @SerializedName("PublicPort") var publicPort: String?,
    @SerializedName("Type") var type: String,
)

class MaintainerInfo(
    @SerializedName("maintainer") var maintainer: String?,
    @SerializedName("url") var url: String?,
)

/** Docker Compose writes these onto every container it creates. */
object DockerLabels {
    const val COMPOSE_PROJECT = "com.docker.compose.project"
    const val COMPOSE_SERVICE = "com.docker.compose.service"
    const val MAINTAINER = "maintainer"
    const val URL = "url"
}