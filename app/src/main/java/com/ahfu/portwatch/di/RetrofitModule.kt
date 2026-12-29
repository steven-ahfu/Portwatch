package com.ahfu.portwatch.di

import com.ahfu.portwatch.interfaces.KontainerRetrofit
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object RetrofitModule {

    @Singleton
    @Provides
    fun provideGsonBuilder(): Gson {
        return GsonBuilder().create()
    }

    @Singleton
    @Provides
    fun provideOkHttpClient():OkHttpClient {
        // Every call goes to the one Portainer host, and the default cap of 5
        // requests per host throttled the stats sweep below its own concurrency
        // limit. Raised to match MAX_CONCURRENT_STATS so the semaphore in
        // DockerListerRepo is the limit that actually applies.
        val dispatcher = Dispatcher().apply { maxRequestsPerHost = 16 }

        return OkHttpClient().newBuilder().readTimeout(45, TimeUnit.SECONDS)
            .connectTimeout(45, TimeUnit.SECONDS)
            .dispatcher(dispatcher)
            .addInterceptor { chain ->
                val request = chain.request()
                // A restart waits for both graceful shutdown and startup.
                if (request.method == "POST" && request.url.encodedPath.endsWith("/restart")) {
                    chain.withReadTimeout(150, TimeUnit.SECONDS).proceed(request)
                } else chain.proceed(request)
            }
            .build()
    }

    @Singleton
    @Provides
    fun provideRetrofit(gson: Gson, okHttpClient: OkHttpClient): Retrofit.Builder {
        return Retrofit.Builder().baseUrl("http://dummywebsite.com")
            .addConverterFactory(GsonConverterFactory.create(gson))
            .client(okHttpClient)
    }

    @Singleton
    @Provides
    fun provideKontainerService(retrofit: Retrofit.Builder): KontainerRetrofit {
        return retrofit.build().create(KontainerRetrofit::class.java)
    }

}
