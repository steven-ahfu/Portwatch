package com.dokeraj.androtainer.interfaces

import com.dokeraj.androtainer.models.retrofit.PContainerInspectResponse
import com.dokeraj.androtainer.models.retrofit.PContainerStatsResponse
import com.dokeraj.androtainer.models.retrofit.PContainersResponse
import com.dokeraj.androtainer.models.retrofit.GitRedeployBody
import com.dokeraj.androtainer.models.retrofit.PStackFileResponse
import com.dokeraj.androtainer.models.retrofit.PStackResponse
import com.dokeraj.androtainer.models.retrofit.PStacksResponse
import com.dokeraj.androtainer.models.retrofit.StackUpdateBody
import retrofit2.Response
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Query
import retrofit2.http.Url

interface KontainerRetrofit {
    @GET
    suspend fun listDockerContainers(
        @Header("Authorization") auth: String?,
        @Url fullPath: String,
        @Query("all") paramAll: Int,
    ): PContainersResponse

    @GET
    suspend fun listDockerContainersApiKey(
        @Header("X-API-Key") auth: String?,
        @Url fullPath: String,
        @Query("all") paramAll: Int,
    ): PContainersResponse

    @POST
    suspend fun startStopContainer(
        @Header("Authorization") auth: String?,
        @Url fullPath: String,
    ): Response<Unit>

    @POST
    suspend fun startStopContainerApiKey(
        @Header("X-API-Key") auth: String?,
        @Url fullPath: String,
    ): Response<Unit>

    @POST
    suspend fun restartContainer(
        @Header("Authorization") auth: String?,
        @Url fullPath: String,
    ): Response<Unit>

    @POST
    suspend fun restartContainerApiKey(
        @Header("X-API-Key") auth: String?,
        @Url fullPath: String,
    ): Response<Unit>

    @DELETE
    suspend fun deleteDockerContainer(
        @Header("Authorization") auth: String?,
        @Url fullPath: String,
        @Query("force") force: Boolean,
        @Query("v") deleteVolumes: Int,
    ): Response<Unit>

    @DELETE
    suspend fun deleteDockerContainerApiKey(
        @Header("X-API-Key") auth: String?,
        @Url fullPath: String,
        @Query("force") force: Boolean,
        @Query("v") deleteVolumes: Int,
    ): Response<Unit>

    /** one-sample live stats: always call with stream=false (precpu populated by daemon) */
    @GET
    suspend fun getContainerStats(
        @Header("Authorization") auth: String?,
        @Url fullPath: String,
        @Query("stream") stream: Boolean,
    ): PContainerStatsResponse

    @GET
    suspend fun getContainerStatsApiKey(
        @Header("X-API-Key") auth: String?,
        @Url fullPath: String,
        @Query("stream") stream: Boolean,
    ): PContainerStatsResponse

    @GET
    suspend fun inspectContainer(
        @Header("Authorization") auth: String?,
        @Url fullPath: String,
    ): PContainerInspectResponse

    @GET
    suspend fun inspectContainerApiKey(
        @Header("X-API-Key") auth: String?,
        @Url fullPath: String,
    ): PContainerInspectResponse

    @POST
    suspend fun pauseUnpauseContainer(
        @Header("Authorization") auth: String?,
        @Url fullPath: String,
    ): Response<Unit>

    @POST
    suspend fun pauseUnpauseContainerApiKey(
        @Header("X-API-Key") auth: String?,
        @Url fullPath: String,
    ): Response<Unit>


    /* ===================== Stacks =====================
     * endpointId is a QUERY parameter here, not a path segment - the /api/stacks
     * routes sit outside /api/endpoints/{id}/, unlike every other call in this
     * interface. And the git redeploy is a PUT, not a POST.
     */

    @GET
    suspend fun listStacks(
        @Header("Authorization") auth: String?,
        @Url fullPath: String,
    ): PStacksResponse

    @GET
    suspend fun listStacksApiKey(
        @Header("X-API-Key") auth: String?,
        @Url fullPath: String,
    ): PStacksResponse

    @GET
    suspend fun getStack(
        @Header("Authorization") auth: String?,
        @Url fullPath: String,
    ): PStackResponse

    @GET
    suspend fun getStackApiKey(
        @Header("X-API-Key") auth: String?,
        @Url fullPath: String,
    ): PStackResponse

    @GET
    suspend fun getStackFile(
        @Header("Authorization") auth: String?,
        @Url fullPath: String,
    ): PStackFileResponse

    @GET
    suspend fun getStackFileApiKey(
        @Header("X-API-Key") auth: String?,
        @Url fullPath: String,
    ): PStackFileResponse

    @POST
    suspend fun startStopStack(
        @Header("Authorization") auth: String?,
        @Url fullPath: String,
        @Query("endpointId") endpointId: Int,
    ): Response<Unit>

    @POST
    suspend fun startStopStackApiKey(
        @Header("X-API-Key") auth: String?,
        @Url fullPath: String,
        @Query("endpointId") endpointId: Int,
    ): Response<Unit>

    @PUT
    suspend fun redeployGitStack(
        @Header("Authorization") auth: String?,
        @Url fullPath: String,
        @Query("endpointId") endpointId: Int,
        @Body body: GitRedeployBody,
    ): Response<Unit>

    @PUT
    suspend fun redeployGitStackApiKey(
        @Header("X-API-Key") auth: String?,
        @Url fullPath: String,
        @Query("endpointId") endpointId: Int,
        @Body body: GitRedeployBody,
    ): Response<Unit>

    @PUT
    suspend fun updateStack(
        @Header("Authorization") auth: String?,
        @Url fullPath: String,
        @Query("endpointId") endpointId: Int,
        @Body body: StackUpdateBody,
    ): Response<Unit>

    @PUT
    suspend fun updateStackApiKey(
        @Header("X-API-Key") auth: String?,
        @Url fullPath: String,
        @Query("endpointId") endpointId: Int,
        @Body body: StackUpdateBody,
    ): Response<Unit>
}
