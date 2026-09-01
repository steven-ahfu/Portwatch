package com.dokeraj.androtainer.interfaces

import com.dokeraj.androtainer.models.retrofit.Jwt
import com.dokeraj.androtainer.models.retrofit.PEndpointsResponse
import com.dokeraj.androtainer.models.retrofit.PUserResponse
import com.dokeraj.androtainer.models.retrofit.UserCredentials
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Url

interface ApiInterface {
    //@Headers("Content-Type: application/json")
    @POST
    fun loginRequest(@Body userData: UserCredentials, @Url fullPath: String): Call<Jwt>

    @Headers("Content-Type: application/octet-stream")
    @GET
    fun getLog(
        @Url fullPath: String,
        @Header("Authorization") auth: String,
        @Query("since") since: Int,
        @Query("stderr") stderr: Int,
        @Query("stdout") stdout: Int,
        @Query("tail") tail: Int,
        @Query("timestamps") timestamps: Int,
    ): Call<ResponseBody>


    @Headers("Content-Type: application/json")
    @GET
    fun getEnpointId(
        @Url fullPath: String,
        @Header("Authorization") auth: String,
        @Query("limit") limit: Int,
        @Query("start") start: Int,
    ): Call<PEndpointsResponse>

    @Headers("Content-Type: application/json")
    @GET
    fun getCurrentUser(
        @Url fullPath: String,
        @Header("Authorization") auth: String,
    ): Call<PUserResponse>
}
