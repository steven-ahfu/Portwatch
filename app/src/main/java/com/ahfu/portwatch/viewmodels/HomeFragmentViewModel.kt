package com.ahfu.portwatch.viewmodels

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ahfu.portwatch.models.Kontainer
import com.ahfu.portwatch.repositories.DockerListerRepo
import com.ahfu.portwatch.util.DataState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeFragmentViewModel @Inject constructor(
    private val dockerListerRepo: DockerListerRepo,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val _dataState: MutableLiveData<DataState<List<Kontainer>>> = MutableLiveData()

    val dataState: LiveData<DataState<List<Kontainer>>>
        get() = _dataState

    @OptIn(ExperimentalCoroutinesApi::class)
    fun setStateEvent(homeMainStateEvent: HomeMainStateEvent) {
        viewModelScope.launch {
            when (homeMainStateEvent) {
                is HomeMainStateEvent.GetosKontejneri ->
                    dockerListerRepo.getDocContainers(homeMainStateEvent.jwt,
                        homeMainStateEvent.url,
                        homeMainStateEvent.isUsingApiKey)
                        .onEach { dataState ->
                            _dataState.value = dataState
                        }.launchIn(viewModelScope)
            }
        }
    }
}

sealed class HomeMainStateEvent {
    data class GetosKontejneri(val jwt: String?, val url: String, val isUsingApiKey: Boolean) :
        HomeMainStateEvent()
}