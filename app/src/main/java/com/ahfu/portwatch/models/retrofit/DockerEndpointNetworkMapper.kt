package com.ahfu.portwatch.models.retrofit

import com.ahfu.portwatch.models.DockerEndpoint
import com.ahfu.portwatch.util.EntityMapper

object DockerEndpointNetworkMapper : EntityMapper<PortainerEndpoint, DockerEndpoint> {
    override fun mapFromEntity(entity: PortainerEndpoint): DockerEndpoint {
        return DockerEndpoint(id = entity.id, name = entity.name, url = entity.url)
    }

    // this will never be used
    override fun mapToEntity(domainModel: DockerEndpoint): PortainerEndpoint {
        return PortainerEndpoint(id = domainModel.id,
            name = domainModel.name,
            url = domainModel.url,
            type = 0)
    }

    fun mapFromRetrofitModel(entities: PEndpointsResponse): List<DockerEndpoint> {
        return entities.map {
            mapFromEntity(it)
        }
    }
}