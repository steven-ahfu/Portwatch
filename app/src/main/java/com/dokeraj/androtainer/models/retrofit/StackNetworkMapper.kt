package com.dokeraj.androtainer.models.retrofit

import com.dokeraj.androtainer.models.Stack
import com.dokeraj.androtainer.models.StackEnvEntry
import javax.inject.Inject

class StackNetworkMapper @Inject constructor() {

    fun mapFromEntity(entity: PStackResponse): Stack = Stack(
        id = entity.id,
        name = entity.name,
        endpointId = entity.endpointId,
        // Portainer encodes status as 1 = active, 2 = inactive.
        isActive = entity.status == 1,
        isSwarm = entity.type == 1,
        gitUrl = entity.gitConfig?.url,
        gitBranch = entity.gitConfig?.referenceName
            ?.removePrefix("refs/heads/")
            ?.takeIf { it.isNotBlank() },
        gitCredentialId = entity.gitConfig?.authentication?.gitCredentialId ?: 0,
        updateDate = entity.updateDate,
        env = entity.env.orEmpty().map { StackEnvEntry(it.name, it.value) },
    )

    fun mapFromEntityList(entities: List<PStackResponse>): List<Stack> =
        entities.map { mapFromEntity(it) }
}
