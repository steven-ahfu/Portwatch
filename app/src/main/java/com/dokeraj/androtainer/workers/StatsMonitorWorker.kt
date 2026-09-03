package com.dokeraj.androtainer.workers

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dokeraj.androtainer.R
import com.dokeraj.androtainer.globalvars.MonitorStore
import com.dokeraj.androtainer.globalvars.StatsHistoryStore
import com.dokeraj.androtainer.interfaces.KontainerRetrofit
import com.dokeraj.androtainer.models.HealthState
import com.dokeraj.androtainer.models.StateAlertMode
import com.dokeraj.androtainer.models.Kontainer
import com.dokeraj.androtainer.models.CpuSample
import com.dokeraj.androtainer.models.retrofit.NetworkMapper
import com.dokeraj.androtainer.util.BackgroundStatsPlanner
import com.dokeraj.androtainer.util.NotificationHelper
import com.dokeraj.androtainer.util.StatsCalculator
import com.dokeraj.androtainer.util.ThresholdEvaluator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Instant

/**
 * Periodic background poll: persists utilization for every running container
 * and posts local notifications when a configured threshold is exceeded.
 * Scheduled via MainActiviy.syncMonitorWork().
 *
 * Alert CPU is measured across the gap since the previous run, using counters
 * kept in [MonitorStore.readCpuBaselines]. An alert therefore means "this
 * container averaged this much for the whole interval". Docker's one-second
 * window is only allowed to seed history on a first read; it never decides
 * whether to wake someone with a threshold notification.
 *
 * This worker keeps its own baselines rather than sharing the foreground's
 * CpuSampleStore. That store is in memory, does not survive the worker's
 * process, and holds samples seconds old — measuring against one would collapse
 * the window back to the noise this is avoiding.
 */
@HiltWorker
class StatsMonitorWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val kontainerRetrofit: KontainerRetrofit,
    private val networkMapper: NetworkMapper,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val thresholds = MonitorStore.readThresholds(applicationContext)
        val settings = MonitorStore.readAppSettings(applicationContext)
        val stateAlertsOn = settings?.stateAlertsEnabled ?: true

        val credential = MonitorStore.readCurrentCredential(applicationContext)
            ?: return Result.success()

        val state = MonitorStore.readAlertState(applicationContext)
        val now = Instant.now().epochSecond
        val nowMillis = System.currentTimeMillis()

        /**
         * Periodic work is scheduled at a *minimum* interval — Doze and batching
         * push runs out further. Allowing twice the interval lets a run whose
         * fetch failed still be measured against on the next one, while
         * discarding a baseline so old that averaging across it would describe
         * the container's morning rather than its present.
         */
        val intervalMinutes = (settings?.monitorIntervalMinutes ?: 15).coerceAtLeast(15)
        val maxWindowMillis = intervalMinutes * 2L * 60_000L

        val baselines = MonitorStore.readCpuBaselines(applicationContext)
        val updatedBaselines: MutableMap<String, CpuSample> = baselines.toMutableMap()
        val sampledIds = mutableSetOf<String>()

        /** JWT users whose session expired get one cooldown-gated nudge and a
         * graceful skip — background re-login with a password is deliberately
         * out of scope. API-key credentials never expire (sentinel semantics). */
        if (!MonitorStore.isCredentialUsable(credential)) {
            if (!credential.isUsingApiKey) {
                staleAuthAlert(state, now)?.let { NotificationHelper.notify(applicationContext, it) }
                MonitorStore.writeAlertState(applicationContext, state)
            }
            return Result.success()
        }

        return try {
            val baseUrl = credential.serverUrl.removeSuffix("/")
            val endpointId = credential.currentEndpoint.id.toString()
            val listUrl = applicationContext.getString(R.string.getDockerContainers)
                .replace("{baseUrl}", baseUrl)
                .replace("{endpointId}", endpointId)

            val response = if (!credential.isUsingApiKey)
                kontainerRetrofit.listDockerContainers(credential.jwt, listUrl, 1)
            else
                kontainerRetrofit.listDockerContainersApiKey(credential.jwt, listUrl, 1)

            val containers: List<Kontainer> = networkMapper.mapFromEntityList(response)
            val modeByName = thresholds.associate {
                it.containerName.lowercase() to (it.stateAlertMode ?: StateAlertMode.DEFAULT)
            }

            for (container in containers) {
                val mode = modeByName[container.name.lowercase()] ?: StateAlertMode.DEFAULT
                val stateAlertsForThis = when (mode) {
                    StateAlertMode.ALWAYS -> true
                    StateAlertMode.NEVER -> false
                    StateAlertMode.DEFAULT -> stateAlertsOn
                }

                if (stateAlertsForThis && (settings?.notifyOnUnhealthy != false)) {
                    ThresholdEvaluator.evaluateHealthTransition(
                        container.name,
                        container.health == HealthState.UNHEALTHY,
                        container.status,
                        state,
                        now)?.let {
                        NotificationHelper.notify(applicationContext, it,
                            NotificationHelper.CHANNEL_STATE)
                    }
                }

                if (stateAlertsForThis && (settings?.notifyOnUnexpectedExit != false)) {
                    ThresholdEvaluator.evaluateStateTransition(
                        container.name,
                        container.state.name,
                        container.status,
                        state,
                        now,
                        notifyOnCleanExit = settings?.notifyOnCleanExit ?: false)?.let {
                        NotificationHelper.notify(applicationContext, it,
                            NotificationHelper.CHANNEL_STATE)
                    }
                }

            }

            val targets = BackgroundStatsPlanner.plan(containers, thresholds)
            val historySamples = mutableMapOf<String, Pair<Double, Double>>()

            for ((container, threshold) in targets) {

                val statsUrl = applicationContext.getString(R.string.getContainerStats)
                    .replace("{baseUrl}", baseUrl)
                    .replace("{endpointId}", endpointId)
                    .replace("{containerId}", container.id)

                // Attempted, so keep its existing baseline even if the fetch
                // fails: the run after next can then measure across both gaps.
                sampledIds += container.id

                val dto = try {
                    if (!credential.isUsingApiKey)
                        kontainerRetrofit.getContainerStats(credential.jwt, statsUrl, false)
                    else
                        kontainerRetrofit.getContainerStatsApiKey(credential.jwt, statsUrl, false)
                } catch (e: Exception) {
                    continue // one container failing must not kill the poll
                }

                // Alerts use the long poll-to-poll CPU window. History may use
                // Docker's short window on the first run so opening the app does
                // not need to wait through two WorkManager intervals.
                val alertCpuPct = StatsCalculator.calculate(
                    dto,
                    previous = baselines[container.id],
                    nowMillis = nowMillis,
                    maxWindowMillis = maxWindowMillis,
                    allowDaemonWindow = false)?.cpuPct
                val historyStats = StatsCalculator.calculate(
                    dto,
                    previous = baselines[container.id],
                    nowMillis = nowMillis,
                    maxWindowMillis = maxWindowMillis,
                    allowDaemonWindow = true)
                val memUsedMib = StatsCalculator.memoryUsedMib(dto)

                historySamples[container.id] =
                    (historyStats?.cpuPct ?: Double.NaN) to memUsedMib

                StatsCalculator.rawSample(dto, nowMillis)
                    ?.let { updatedBaselines[container.id] = it }

                if (threshold != null) {
                    ThresholdEvaluator.evaluate(
                        name = container.name,
                        cpuPct = alertCpuPct,
                        memUsedMib = memUsedMib,
                        threshold = threshold,
                        state = state,
                        nowEpochSec = now)
                        .forEach { NotificationHelper.notify(applicationContext, it) }
                }
            }

            if (historySamples.isNotEmpty()) {
                StatsHistoryStore.record(applicationContext, historySamples, now)
            }

            // Drop stopped/deleted containers so stale baselines cannot
            // accumulate in prefs. Every running target remains eligible even
            // when it has no alert threshold.
            updatedBaselines.keys.retainAll(sampledIds)
            MonitorStore.writeCpuBaselines(applicationContext, updatedBaselines)

            MonitorStore.writeAlertState(applicationContext, state)
            // Only after the list call came back: the alerts screen shows this as
            // "last background check", and a run that never reached Portainer is
            // not a check that proves anything.
            MonitorStore.writeLastRunMillis(applicationContext, nowMillis)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    private fun staleAuthAlert(
        state: com.dokeraj.androtainer.models.AlertState,
        now: Long,
    ): ThresholdEvaluator.Alert? {
        val key = "auth:stale"
        val last = state.lastAlertEpochByKey[key] ?: 0L
        if (now - last < ThresholdEvaluator.DEFAULT_COOLDOWN_SEC) return null
        state.lastAlertEpochByKey[key] = now
        return ThresholdEvaluator.Alert(key,
            "Container monitoring paused",
            "Your Portainer session expired — open AndroTainer and log in to resume threshold alerts.")
    }

    companion object {
        const val UNIQUE_WORK_NAME = "stats-monitor"
    }
}
