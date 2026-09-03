package com.ahfu.portwatch.di

import com.ahfu.portwatch.interfaces.KontainerRetrofit
import com.ahfu.portwatch.models.retrofit.NetworkMapper
import com.ahfu.portwatch.models.retrofit.StatsNetworkMapper
import com.ahfu.portwatch.models.retrofit.StackNetworkMapper
import com.ahfu.portwatch.repositories.DockerListerRepo
import com.ahfu.portwatch.repositories.StacksRepo
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@InstallIn(SingletonComponent::class)
@Module
object RepositoryModule {

    @Singleton
    @Provides
    fun provideDockerListerRepository(
        kontainerRetrofit: KontainerRetrofit,
        networkMapper: NetworkMapper,
        statsNetworkMapper: StatsNetworkMapper,
    ): DockerListerRepo {
        return DockerListerRepo(kontainerRetrofit, networkMapper, statsNetworkMapper)
    }

    @Singleton
    @Provides
    fun provideStacksRepository(
        kontainerRetrofit: KontainerRetrofit,
        stackNetworkMapper: StackNetworkMapper,
    ): StacksRepo {
        return StacksRepo(kontainerRetrofit, stackNetworkMapper)
    }
}