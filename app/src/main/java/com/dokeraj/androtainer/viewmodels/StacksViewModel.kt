package com.dokeraj.androtainer.viewmodels

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dokeraj.androtainer.models.Stack
import com.dokeraj.androtainer.repositories.StacksRepo
import com.dokeraj.androtainer.util.DataState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Stack list state.
 *
 * Its own ViewModel rather than more branches in DockerListerViewModel: that one
 * is activity-scoped and the details screen pops itself on any Success from its
 * dataState, so emitting stack results there would navigate the user backwards.
 */
@HiltViewModel
class StacksViewModel @Inject constructor(
    private val repo: StacksRepo,
) : ViewModel() {

    private val _dataState: MutableLiveData<DataState<List<Stack>>> = MutableLiveData()
    val dataState: LiveData<DataState<List<Stack>>> get() = _dataState

    private var currentList: List<Stack> = listOf()

    fun setStateEvent(event: StackStateEvent) {
        viewModelScope.launch {
            when (event) {
                is StackStateEvent.GetStacks -> {
                    repo.getStacks(event.jwt, event.url, event.isUsingApiKey)
                        .onEach { state ->
                            if (state is DataState.Success) currentList = state.data
                            _dataState.value = state
                        }
                        .launchIn(viewModelScope)
                }

                is StackStateEvent.Redeploy -> {
                    val index = currentList.indexOfFirst { it.id == event.stackId }
                    repo.redeployStack(
                        jwt = event.jwt,
                        isUsingApiKey = event.isUsingApiKey,
                        stackUrl = event.stackUrl,
                        stackFileUrl = event.stackFileUrl,
                        gitRedeployUrl = event.gitRedeployUrl,
                        updateUrl = event.updateUrl,
                        endpointId = event.endpointId,
                        itemIndex = index,
                        pullImage = event.pullImage)
                        .onEach { state -> _dataState.value = withList(state) }
                        .launchIn(viewModelScope)
                }

                is StackStateEvent.StartStop -> {
                    val index = currentList.indexOfFirst { it.id == event.stackId }
                    repo.startStopStack(
                        event.jwt, event.url, event.isUsingApiKey, event.endpointId, index)
                        .onEach { state -> _dataState.value = withList(state) }
                        .launchIn(viewModelScope)
                }

                is StackStateEvent.SetNone -> _dataState.value = DataState.None
            }
        }
    }

    /**
     * The repo emits card states carrying an empty list by convention; the
     * ViewModel owns the real one and merges it back in.
     */
    private fun withList(state: DataState<List<Stack>>): DataState<List<Stack>> = when (state) {
        is DataState.CardLoading -> DataState.CardLoading(currentList, state.itemIndex)
        is DataState.CardSuccess -> DataState.CardSuccess(currentList, state.itemIndex)
        is DataState.CardError -> DataState.CardError(currentList, state.itemIndex)
        else -> state
    }
}

sealed class StackStateEvent {
    data class GetStacks(
        val jwt: String?,
        val url: String,
        val isUsingApiKey: Boolean,
    ) : StackStateEvent()

    data class Redeploy(
        val jwt: String?,
        val isUsingApiKey: Boolean,
        val stackId: Int,
        val endpointId: Int,
        val stackUrl: String,
        val stackFileUrl: String,
        val gitRedeployUrl: String,
        val updateUrl: String,
        /** re-pull images before recreating; false is the plain recreate */
        val pullImage: Boolean = true,
    ) : StackStateEvent()

    data class StartStop(
        val jwt: String?,
        val url: String,
        val isUsingApiKey: Boolean,
        val stackId: Int,
        val endpointId: Int,
    ) : StackStateEvent()

    object SetNone : StackStateEvent()
}
