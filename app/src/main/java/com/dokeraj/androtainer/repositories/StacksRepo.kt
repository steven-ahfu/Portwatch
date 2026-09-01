package com.dokeraj.androtainer.repositories

import com.dokeraj.androtainer.interfaces.KontainerRetrofit
import com.dokeraj.androtainer.models.Stack
import com.dokeraj.androtainer.models.retrofit.GitRedeployBody
import com.dokeraj.androtainer.models.retrofit.PStackEnv
import com.dokeraj.androtainer.models.retrofit.StackNetworkMapper
import com.dokeraj.androtainer.models.retrofit.StackUpdateBody
import com.dokeraj.androtainer.util.DataState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Stack listing and redeploy.
 *
 * Kept separate from DockerListerRepo, which is already the app's largest class
 * and is entirely container-scoped. Emission shape matches it exactly so the
 * ViewModel layer behaves the same: Loading, then Success or Error, with errors
 * swallowed into state rather than thrown.
 */
class StacksRepo(
    private val retrofit: KontainerRetrofit,
    private val mapper: StackNetworkMapper,
) {

    suspend fun getStacks(
        jwt: String?,
        url: String,
        isUsingApiKey: Boolean,
    ): Flow<DataState<List<Stack>>> = flow {
        emit(DataState.Loading)
        try {
            val response = if (!isUsingApiKey) retrofit.listStacks(jwt, url)
            else retrofit.listStacksApiKey(jwt, url)
            emit(DataState.Success(mapper.mapFromEntityList(response).sortedBy { it.name }))
        } catch (e: Exception) {
            emit(DataState.Error(e))
        }
    }

    /**
     * Redeploy one stack, at [itemIndex] in the visible list.
     *
     * The request body is rebuilt from a fresh GET of the stack rather than from
     * whatever the list returned: `Env` must be echoed back verbatim or the
     * stack's environment is wiped, and a private git repo needs the credential
     * id that only the detail response carries.
     *
     * @param pullImage re-pull every service image before recreating. Off is the
     *   cheap redeploy - it recreates from what is already on the host, which is
     *   what you want after an env change and is a great deal faster on a stack
     *   of large images. On is how you actually pick up a new `:latest`.
     */
    suspend fun redeployStack(
        jwt: String?,
        isUsingApiKey: Boolean,
        stackUrl: String,
        stackFileUrl: String,
        gitRedeployUrl: String,
        updateUrl: String,
        endpointId: Int,
        itemIndex: Int,
        pullImage: Boolean = true,
    ): Flow<DataState<List<Stack>>> = flow {
        emit(DataState.CardLoading(listOf<Stack>(), itemIndex))
        try {
            val detail = if (!isUsingApiKey) retrofit.getStack(jwt, stackUrl)
            else retrofit.getStackApiKey(jwt, stackUrl)

            val env: List<PStackEnv> = detail.env.orEmpty()
            val gitUrl = detail.gitConfig?.url

            val response = if (!gitUrl.isNullOrBlank()) {
                val credentialId = detail.gitConfig?.authentication?.gitCredentialId ?: 0
                val body = GitRedeployBody(
                    env = env,
                    prune = false,
                    pullImage = pullImage,
                    repositoryAuthentication = credentialId > 0,
                    repositoryGitCredentialID = credentialId)
                if (!isUsingApiKey)
                    retrofit.redeployGitStack(jwt, gitRedeployUrl, endpointId, body)
                else
                    retrofit.redeployGitStackApiKey(jwt, gitRedeployUrl, endpointId, body)
            } else {
                // File-backed stack: re-send the compose file we already have.
                val file = if (!isUsingApiKey) retrofit.getStackFile(jwt, stackFileUrl)
                else retrofit.getStackFileApiKey(jwt, stackFileUrl)
                val body = StackUpdateBody(
                    stackFileContent = file.stackFileContent,
                    env = env,
                    prune = false,
                    pullImage = pullImage)
                if (!isUsingApiKey) retrofit.updateStack(jwt, updateUrl, endpointId, body)
                else retrofit.updateStackApiKey(jwt, updateUrl, endpointId, body)
            }

            // Redeploy answers 200 with the stack object, unlike the container
            // actions which answer 204.
            if (!response.isSuccessful) emit(DataState.CardError(listOf<Stack>(), itemIndex))
            else emit(DataState.CardSuccess(listOf<Stack>(), itemIndex))
        } catch (e: Exception) {
            emit(DataState.CardError(listOf<Stack>(), itemIndex))
        }
    }

    suspend fun startStopStack(
        jwt: String?,
        url: String,
        isUsingApiKey: Boolean,
        endpointId: Int,
        itemIndex: Int,
    ): Flow<DataState<List<Stack>>> = flow {
        emit(DataState.CardLoading(listOf<Stack>(), itemIndex))
        try {
            val response = if (!isUsingApiKey)
                retrofit.startStopStack(jwt, url, endpointId)
            else
                retrofit.startStopStackApiKey(jwt, url, endpointId)
            if (!response.isSuccessful) emit(DataState.CardError(listOf<Stack>(), itemIndex))
            else emit(DataState.CardSuccess(listOf<Stack>(), itemIndex))
        } catch (e: Exception) {
            emit(DataState.CardError(listOf<Stack>(), itemIndex))
        }
    }
}
