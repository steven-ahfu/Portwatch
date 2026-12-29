package com.ahfu.portwatch.viewmodels

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ahfu.portwatch.R
import com.ahfu.portwatch.models.HealthState
import com.ahfu.portwatch.models.ContainerActionType
import com.ahfu.portwatch.repositories.RestartResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import com.ahfu.portwatch.models.ContainerStateType
import com.ahfu.portwatch.models.Kontainer
import com.ahfu.portwatch.models.KontainerInspectInfo
import com.ahfu.portwatch.models.KontainerStats
import com.ahfu.portwatch.repositories.DockerListerRepo
import com.ahfu.portwatch.util.DataState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DockerListerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dockerListerRepo: DockerListerRepo,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val _dataState: MutableLiveData<DataState<List<Kontainer>>> = MutableLiveData()
    private var currentList: List<Kontainer> = listOf()
    private val restarting = mutableSetOf<String>()
    private val restartMessages = Channel<Pair<String, RestartResult>>(Channel.BUFFERED)
    val restartResults = restartMessages.receiveAsFlow()

    fun isRestarting(id: String): Boolean = id in restarting

    private suspend fun restart(event: MainStateEvent.RestartKontejneri) {
        val id = event.containerId
        val original = currentList.firstOrNull { it.id == id } ?: return
        if (!restarting.add(id)) return
        try {
            currentList = currentList.map {
                if (it.id != id) it else it.copy(
                    state = ContainerStateType.RESTARTING,
                    status = context.getString(R.string.restart_pending),
                )
            }
            _dataState.value = DataState.CardLoading(currentList, currentList.indexOfFirst { it.id == id })
            val result = dockerListerRepo.restartContainer(event.jwt, event.url, event.isUsingApiKey)
            val index = currentList.indexOfFirst { it.id == id }
            if (index < 0) return
            val updated = when (result.outcome) {
                RestartResult.Outcome.RESTARTED -> original.copy(
                    state = ContainerStateType.RUNNING,
                    status = context.getString(R.string.restart_recent),
                    health = when (result.inspect?.healthStatus) {
                        "healthy" -> HealthState.HEALTHY
                        "unhealthy" -> HealthState.UNHEALTHY
                        "starting" -> HealthState.STARTING
                        else -> HealthState.NONE
                    },
                )
                RestartResult.Outcome.STOPPED -> original.copy(
                    state = ContainerStateType.EXITED,
                    status = context.getString(R.string.restart_stopped),
                    health = HealthState.NONE,
                )
                RestartResult.Outcome.UNCONFIRMED -> original.copy(
                    state = ContainerStateType.ERRORED,
                    status = context.getString(R.string.restart_unknown),
                )
                else -> original
            }
            currentList = currentList.map { if (it.id == id) updated else it }
            _dataState.value = if (result.outcome == RestartResult.Outcome.RESTARTED)
                DataState.CardSuccess(currentList, index)
            else DataState.CardError(currentList, index, feedbackHandled = true)
            restartMessages.send(original.name to result)
        } finally {
            restarting.remove(id)
        }
    }

    val dataState: LiveData<DataState<List<Kontainer>>>
        get() = _dataState

    /** live stats per container id — a SEPARATE stream so the details fragment's
     * pop-on-Success observer of [dataState] is never falsely triggered */
    private val _statsState: MutableLiveData<Map<String, KontainerStats>> = MutableLiveData()
    val statsState: LiveData<Map<String, KontainerStats>>
        get() = _statsState

    /**
     * Fires once a whole stats sweep has landed, carrying the ids that actually
     * produced a reading in it.
     *
     * [statsState] fires per container, so a sweep of 40 containers emits 40
     * times. Work that costs the same whether one reading changed or all of them
     * — persisting the history blob, re-sorting a CPU-sorted list — belongs here
     * instead, once per sweep.
     *
     * The ids matter because [statsState] deliberately keeps readings a sweep
     * did not refresh: those are fine to keep showing, but recording them again
     * would draw a flat line through a period nothing was actually sampled.
     */
    private val _statsSweepDone: MutableLiveData<Set<String>> = MutableLiveData()
    val statsSweepDone: LiveData<Set<String>>
        get() = _statsSweepDone

    /** In-flight sweep, cancelled before a new one so two never interleave. */
    private var statsJob: Job? = null

    /** details-page extras (stats + inspect) — also a separate stream */
    private val _detailExtras:
            MutableLiveData<DataState<Pair<KontainerStats?, KontainerInspectInfo?>>> =
        MutableLiveData()
    val detailExtras: LiveData<DataState<Pair<KontainerStats?, KontainerInspectInfo?>>>
        get() = _detailExtras

    @OptIn(ExperimentalCoroutinesApi::class)
    fun setStateEvent(mainStateEvent: MainStateEvent) {
        viewModelScope.launch {
            when (mainStateEvent) {
                is MainStateEvent.GetKontejneri ->
                    dockerListerRepo.getDocContainers(mainStateEvent.jwt,
                        mainStateEvent.url,
                        mainStateEvent.isUsingApiKey)
                        .onEach { dlDataState ->
                            when (dlDataState) {
                                is DataState.Success -> {
                                    currentList = dlDataState.data
                                    _dataState.value = dlDataState
                                }
                                is DataState.Error -> {
                                    _dataState.value = dlDataState
                                }
                                is DataState.Loading -> {
                                    _dataState.value = dlDataState
                                }

                                else -> {}
                            }
                        }.launchIn(viewModelScope)


                is MainStateEvent.StartStopKontejneri -> {
                    /** card actions are id-based: the RecyclerView position indexes the FILTERED
                     * list, so it must never be used to mutate the full currentList */
                    val itemIndex =
                        currentList.indexOfFirst { it.id == mainStateEvent.containerId }
                    dockerListerRepo.startStopDokerContainer(mainStateEvent.jwt,
                        mainStateEvent.url,
                        mainStateEvent.isUsingApiKey,
                        itemIndex)
                        .onEach { ssDataState ->
                            when (ssDataState) {

                                is DataState.CardLoading -> {
                                    /** change the state and status to transitioning */
                                    val modifiedKontainers: List<Kontainer> =
                                        currentList.map { itemToChange ->
                                            if (itemToChange.id == mainStateEvent.containerId)
                                                itemToChange.copy(status = if (mainStateEvent.containerActionType == ContainerActionType.START) "Starting" else "Exiting",
                                                    state = ContainerStateType.TRANSITIONING)
                                            else
                                                itemToChange
                                        }

                                    currentList = modifiedKontainers
                                    /** result back to View */
                                    _dataState.value = DataState.CardLoading(modifiedKontainers,
                                        ssDataState.itemIndex)
                                }

                                is DataState.CardSuccess -> {
                                    val modifiedKontainers: List<Kontainer> =
                                        currentList.map { itemToChange ->
                                            if (itemToChange.id == mainStateEvent.containerId)
                                                itemToChange.copy(status = if (mainStateEvent.containerActionType == ContainerActionType.START) "Started just now" else "Exited just now",
                                                    state = if (mainStateEvent.containerActionType == ContainerActionType.START) ContainerStateType.RUNNING else ContainerStateType.EXITED)
                                            else
                                                itemToChange
                                        }

                                    currentList = modifiedKontainers
                                    /** result back to View */
                                    _dataState.value = DataState.CardSuccess(
                                        modifiedKontainers, ssDataState.itemIndex)
                                }
                                is DataState.CardError -> {
                                    val modifiedKontainers: List<Kontainer> =
                                        currentList.map { curItem ->
                                            if (curItem.id == mainStateEvent.containerId)
                                                curItem.copy(status = "Refresh by swiping down",
                                                    state = ContainerStateType.ERRORED)
                                            else
                                                curItem
                                        }

                                    currentList = modifiedKontainers
                                    /** result back to View */
                                    _dataState.value = DataState.CardError(modifiedKontainers,
                                        itemIndex)
                                }
                                else -> {}
                            }

                        }.launchIn(viewModelScope)
                }

                is MainStateEvent.RestartKontejneri -> restart(mainStateEvent)

                is MainStateEvent.InitializeView -> {
                    currentList = mainStateEvent.lista
                    _dataState.value = DataState.Success(mainStateEvent.lista)
                }

                is MainStateEvent.DeleteContaier -> {
                    dockerListerRepo.deleteContainer(mainStateEvent.jwt,
                        mainStateEvent.url,
                        mainStateEvent.isUsingApiKey,
                        mainStateEvent.selectedItem)
                        .onEach { ssState ->
                            when (ssState) {

                                is DataState.DeleteLoading -> {
                                    /** result back to View */
                                    _dataState.value =
                                        DataState.DeleteLoading(currentList, ssState.item)
                                }

                                is DataState.DeleteSuccess -> {
                                    val modifiedKontainers: List<Kontainer> =
                                        currentList.filterNot { i ->
                                            i.id == ssState.item.id
                                        }

                                    currentList = modifiedKontainers
                                    /** result back to View */
                                    _dataState.value = DataState.Success(modifiedKontainers)
                                }
                                is DataState.Error -> {
                                    /** result back to View */
                                    _dataState.value = DataState.Error(ssState.exception)
                                }

                                else -> {}
                            }
                        }.launchIn(viewModelScope)
                }

                is MainStateEvent.SetNone -> {
                    _dataState.value = DataState.None
                }
                is MainStateEvent.SetSuccess -> {
                    _dataState.value = DataState.Success(currentList)
                }

                is MainStateEvent.GetStats -> {
                    /**
                     * Readings are kept across sweeps and overwritten in place as
                     * each one lands. Clearing the map first — which this used to
                     * do — flashed every card back to its "CPU —  MEM —"
                     * placeholder for as long as the sweep took, several seconds
                     * out of every poll.
                     *
                     * Only containers that are no longer running are dropped;
                     * those genuinely have no reading to show.
                     */
                    statsJob?.cancel()

                    val runningIds = currentList
                        .filter { it.state == ContainerStateType.RUNNING }
                        .map { it.id }
                        .toSet()
                    _statsState.value =
                        (_statsState.value ?: emptyMap()).filterKeys { it in runningIds }

                    val sampled = mutableSetOf<String>()
                    statsJob = dockerListerRepo.getStatsBatch(mainStateEvent.jwt,
                        mainStateEvent.urlTemplate,
                        mainStateEvent.isUsingApiKey,
                        currentList)
                        .onEach { (containerId, stats) ->
                            sampled += containerId
                            _statsState.value =
                                (_statsState.value ?: emptyMap()) + (containerId to stats)
                        }
                        .onCompletion { cause ->
                            if (cause == null) _statsSweepDone.value = sampled.toSet()
                        }
                        .launchIn(viewModelScope)
                }

                is MainStateEvent.GetContainerExtras -> {
                    dockerListerRepo.getContainerDetailExtras(mainStateEvent.jwt,
                        mainStateEvent.containerId,
                        mainStateEvent.statsUrl,
                        mainStateEvent.inspectUrl,
                        mainStateEvent.isUsingApiKey)
                        .onEach { extras ->
                            _detailExtras.value = extras
                        }.launchIn(viewModelScope)
                }

                is MainStateEvent.PauseKontejneri -> {
                    val itemIndex =
                        currentList.indexOfFirst { it.id == mainStateEvent.containerId }
                    dockerListerRepo.pauseUnpauseContainer(mainStateEvent.jwt,
                        mainStateEvent.url,
                        mainStateEvent.isUsingApiKey,
                        itemIndex)
                        .onEach { pDataState ->
                            when (pDataState) {
                                is DataState.CardLoading -> {
                                    val modifiedKontainers: List<Kontainer> =
                                        currentList.map { itemToChange ->
                                            if (itemToChange.id == mainStateEvent.containerId)
                                                itemToChange.copy(
                                                    status = if (mainStateEvent.isPause) "Pausing" else "Unpausing",
                                                    state = ContainerStateType.TRANSITIONING)
                                            else
                                                itemToChange
                                        }
                                    currentList = modifiedKontainers
                                    _dataState.value = DataState.CardLoading(modifiedKontainers,
                                        pDataState.itemIndex)
                                }
                                is DataState.CardSuccess -> {
                                    val modifiedKontainers: List<Kontainer> =
                                        currentList.map { itemToChange ->
                                            if (itemToChange.id == mainStateEvent.containerId)
                                                itemToChange.copy(
                                                    status = if (mainStateEvent.isPause) "Paused just now" else "Started just now",
                                                    state = if (mainStateEvent.isPause) ContainerStateType.PAUSED else ContainerStateType.RUNNING)
                                            else
                                                itemToChange
                                        }
                                    currentList = modifiedKontainers
                                    _dataState.value = DataState.CardSuccess(
                                        modifiedKontainers, pDataState.itemIndex)
                                }
                                is DataState.CardError -> {
                                    val modifiedKontainers: List<Kontainer> =
                                        currentList.map { curItem ->
                                            if (curItem.id == mainStateEvent.containerId)
                                                curItem.copy(status = "Refresh by swiping down",
                                                    state = ContainerStateType.ERRORED)
                                            else
                                                curItem
                                        }
                                    currentList = modifiedKontainers
                                    _dataState.value = DataState.CardError(modifiedKontainers,
                                        itemIndex)
                                }
                                else -> {}
                            }
                        }.launchIn(viewModelScope)
                }
            }
        }
    }
}

sealed class MainStateEvent {
    data class GetKontejneri(val jwt: String?, val url: String, val isUsingApiKey: Boolean) :
        MainStateEvent()

    data class StartStopKontejneri(
        val jwt: String?,
        val url: String,
        val isUsingApiKey: Boolean,
        val containerId: String,
        val containerActionType: ContainerActionType,
    ) : MainStateEvent()

    data class RestartKontejneri(
        val jwt: String?,
        val url: String,
        val isUsingApiKey: Boolean,
        val containerId: String,
    ) : MainStateEvent()

    data class InitializeView(val lista: List<Kontainer>) : MainStateEvent()

    data class DeleteContaier(
        val jwt: String?,
        val url: String,
        val isUsingApiKey: Boolean,
        val selectedItem: Kontainer,
    ) :
        MainStateEvent()

    object SetNone : MainStateEvent()
    object SetSuccess : MainStateEvent()

    /** batch stats for all running containers; urlTemplate keeps {containerId} */
    data class GetStats(
        val jwt: String?,
        val urlTemplate: String,
        val isUsingApiKey: Boolean,
    ) : MainStateEvent()

    /** stats + inspect for the details page; statsUrl null when not running */
    data class GetContainerExtras(
        val jwt: String?,
        val containerId: String,
        val statsUrl: String?,
        val inspectUrl: String,
        val isUsingApiKey: Boolean,
    ) : MainStateEvent()

    data class PauseKontejneri(
        val jwt: String?,
        val url: String,
        val isUsingApiKey: Boolean,
        val containerId: String,
        val isPause: Boolean,
    ) : MainStateEvent()
}
