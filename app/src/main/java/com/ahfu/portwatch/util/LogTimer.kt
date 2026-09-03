package com.ahfu.portwatch.util

import com.ahfu.portwatch.DockerLogging
import com.ahfu.portwatch.globalvars.GlobalApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class LogTimer : CoroutineScope by MainScope() {

    private lateinit var job: Job

    private fun startCoroutineTimer(
        delayMillis: Long = 0,
        repeatMillis: Long = 0,
        action: () -> Unit,
    ) = launch {
        delay(delayMillis)
        if (repeatMillis > 0) {
            while (true) {
                action()
                delay(repeatMillis)
            }
        } else {
            action()
        }
    }

    fun startTimer(
        logFrag: DockerLogging,
        baseUrl: String,
        endpointId: Int,
        contId: String,
        token: String,
        globalVars: GlobalApp,
        isUsingApiKey: Boolean,
        showTimestamp: Boolean
    ) {
        job =
            startCoroutineTimer(delayMillis = 0, repeatMillis = globalVars.logSettings?.autoRefreshInterval ?: 6000L) {
                launch(Dispatchers.Main) {
                    logFrag.getLogFromRetro(
                        baseUrl,
                        contId,
                        token,
                        endpointId,
                        globalVars.logSettings?.linesCount ?: 100,
                        showTimestamp,
                        isUsingApiKey
                    )
                }
            }
    }

    fun cancelTimer() {
        if (this::job.isInitialized) {
            job.cancel()
        }
    }
}