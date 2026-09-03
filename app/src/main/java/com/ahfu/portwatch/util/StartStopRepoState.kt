package com.ahfu.portwatch.util

sealed class StartStopRepoState {
    object Success: StartStopRepoState()
    object Error: StartStopRepoState()
    object Loading: StartStopRepoState()
}