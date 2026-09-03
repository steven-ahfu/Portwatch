package com.ahfu.portwatch.models.retrofit

import com.ahfu.portwatch.models.ContainerStateType
import com.ahfu.portwatch.models.HealthState
import com.ahfu.portwatch.models.HostConfig
import com.ahfu.portwatch.models.Kontainer
import com.ahfu.portwatch.models.MaintainerInfo
import com.ahfu.portwatch.models.Mount
import com.ahfu.portwatch.models.Port
import com.ahfu.portwatch.util.EntityMapper
import java.util.Locale.getDefault
import javax.inject.Inject

class NetworkMapper @Inject constructor() : EntityMapper<PContainerResponse, Kontainer> {
    override fun mapFromEntity(entity: PContainerResponse): Kontainer {
        val state: ContainerStateType = try {
            ContainerStateType.valueOf(entity.state.uppercase(getDefault()))
        } catch (e: IllegalArgumentException) {
            ContainerStateType.ERRORED
        }

        val health: HealthState = when {
            entity.status.contains("(healthy)") -> HealthState.HEALTHY
            entity.status.contains("(unhealthy)") -> HealthState.UNHEALTHY
            entity.status.contains("(health: starting)") -> HealthState.STARTING
            else -> HealthState.NONE
        }

        val labels: Map<String, String> = entity.labels.orEmpty()

        val maintainerInfo: MaintainerInfo =
            MaintainerInfo(maintainer = labels[DockerLabels.MAINTAINER],
                url = labels[DockerLabels.URL])

        val hostConfig: HostConfig = HostConfig(networkMode = entity.hostConfig.networkMode)

        val mounts: List<Mount> = entity.mounts.map { mnt ->
            Mount(source = mnt.source, destination = mnt.destination, type = mnt.type)
        }

        val ports: List<Port> = entity.ports.map { pt ->
            Port(privatePort = pt.privatePort, publicPort = pt.publicPort, type = pt.type)
        }

        return Kontainer(
            id = entity.id,
            /** Verbatim. Docker names are lowercase and case-sensitive, and the
             * old title-casing both misrepresented them and stopped them matching
             * the lowercase com.docker.compose.project label. */
            name = entity.names[0].drop(1).trim(),
            status = entity.status,
            state = state,
            created = entity.created,
            pulledImage = entity.pulledImage,
            maintainerInfo = maintainerInfo,
            hostConfig = hostConfig,
            mounts = mounts,
            ports = ports,
            health = health,
            stackName = labels[DockerLabels.COMPOSE_PROJECT]?.takeIf { it.isNotBlank() }
        )
    }

    override fun mapToEntity(domainModel: Kontainer): PContainerResponse {

        val labels: Map<String, String> = buildMap {
            domainModel.maintainerInfo.maintainer?.let { put(DockerLabels.MAINTAINER, it) }
            domainModel.maintainerInfo.url?.let { put(DockerLabels.URL, it) }
            domainModel.stackName?.let { put(DockerLabels.COMPOSE_PROJECT, it) }
        }

        val hostConfig: com.ahfu.portwatch.models.retrofit.HostConfig =
            com.ahfu.portwatch.models.retrofit.HostConfig(networkMode = domainModel.hostConfig.networkMode)

        val mount: List<com.ahfu.portwatch.models.retrofit.Mount> =
            domainModel.mounts.map { mnt ->
                com.ahfu.portwatch.models.retrofit.Mount(source = mnt.source,
                    destination = mnt.destination,
                    type = mnt.type)
            }

        val ports: List<com.ahfu.portwatch.models.retrofit.Port> =
            domainModel.ports.map { pt ->
                com.ahfu.portwatch.models.retrofit.Port(privatePort = pt.privatePort,
                    publicPort = pt.publicPort,
                    type = pt.type)
            }

        return PContainerResponse(
            id = domainModel.id,
            names = listOf(domainModel.name),
            status = domainModel.status,
            state = domainModel.state.name,
            created = domainModel.created,
            pulledImage = domainModel.pulledImage,
            labels = labels,
            hostConfig = hostConfig,
            mounts = mount,
            ports = ports
        )
    }

    fun mapFromEntityList(entities: PContainersResponse): List<Kontainer> {
        return entities.map {
            mapFromEntity(it)
        }
    }
}