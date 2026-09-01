package com.dokeraj.androtainer.models.retrofit

import com.google.gson.annotations.SerializedName

/**
 * Portainer stack. Note the casing traps in this API:
 *   - the stack object itself is PascalCase (Id, Name, Status)
 *   - PUT /stacks/{id}          takes PascalCase   (StackFileContent, Env, Prune)
 *   - PUT /stacks/{id}/git/redeploy takes lowercase (env, prune, pullImage, ...)
 * They are genuinely different shapes, which is why there are two body classes.
 */
data class PStackResponse(
    @SerializedName("Id") val id: Int = -1,
    @SerializedName("Name") val name: String = "",
    /** 1 = swarm, 2 = compose */
    @SerializedName("Type") val type: Int = 2,
    @SerializedName("EndpointId") val endpointId: Int = -1,
    /** 1 = active, 2 = inactive */
    @SerializedName("Status") val status: Int = 1,
    @SerializedName("UpdateDate") val updateDate: Long = 0L,
    @SerializedName("Env") val env: List<PStackEnv>? = null,
    @SerializedName("GitConfig") val gitConfig: PStackGitConfig? = null,
)

class PStacksResponse : ArrayList<PStackResponse>()

data class PStackEnv(
    @SerializedName("name") val name: String = "",
    @SerializedName("value") val value: String = "",
)

data class PStackGitConfig(
    @SerializedName("URL") val url: String? = null,
    @SerializedName("ReferenceName") val referenceName: String? = null,
    @SerializedName("Authentication") val authentication: PStackGitAuth? = null,
)

data class PStackGitAuth(
    @SerializedName("GitCredentialID") val gitCredentialId: Int = 0,
)

/** GET /api/stacks/{id}/file */
data class PStackFileResponse(
    @SerializedName("StackFileContent") val stackFileContent: String = "",
)

/**
 * PUT /api/stacks/{id}/git/redeploy - lowercase keys.
 *
 * env must be echoed back from the stack detail response: sending an empty list
 * wipes the stack's environment. Likewise the git credential id, without which
 * a private repo fails with a repository-authentication error.
 */
data class GitRedeployBody(
    @SerializedName("env") val env: List<PStackEnv>,
    @SerializedName("prune") val prune: Boolean = false,
    @SerializedName("pullImage") val pullImage: Boolean = true,
    @SerializedName("repositoryAuthentication") val repositoryAuthentication: Boolean = false,
    @SerializedName("repositoryGitCredentialID") val repositoryGitCredentialID: Int = 0,
)

/** PUT /api/stacks/{id} - PascalCase keys. */
data class StackUpdateBody(
    @SerializedName("StackFileContent") val stackFileContent: String,
    @SerializedName("Env") val env: List<PStackEnv>,
    @SerializedName("Prune") val prune: Boolean = false,
    @SerializedName("PullImage") val pullImage: Boolean = true,
)
