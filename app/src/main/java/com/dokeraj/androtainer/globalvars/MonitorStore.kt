package com.dokeraj.androtainer.globalvars

import android.content.Context
import androidx.core.content.edit
import com.dokeraj.androtainer.models.AlertState
import com.dokeraj.androtainer.models.ContainerThreshold
import com.dokeraj.androtainer.models.CpuSample
import com.dokeraj.androtainer.models.Credential
import com.dokeraj.androtainer.models.retrofit.AppSettings
import com.dokeraj.androtainer.models.CredentialDeserializer
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import java.time.Instant

/** SharedPreferences-backed store for threshold monitoring — usable from both the
 * UI and StatsMonitorWorker (which runs without MainActiviy/GlobalApp hydration). */
object MonitorStore {

    fun readThresholds(context: Context): List<ContainerThreshold> {
        val prefs = context.getSharedPreferences(PermaVals.SP_DB, Context.MODE_PRIVATE)
        val json = prefs.getString(PermaVals.CONTAINER_THRESHOLDS, null) ?: return emptyList()
        return try {
            Gson().fromJson(json, Array<ContainerThreshold>::class.java).toList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun writeThresholds(context: Context, thresholds: List<ContainerThreshold>) {
        val prefs = context.getSharedPreferences(PermaVals.SP_DB, Context.MODE_PRIVATE)
        prefs.edit { putString(PermaVals.CONTAINER_THRESHOLDS, Gson().toJson(thresholds)) }
    }

    /** AppSettings straight from prefs; the worker has no hydrated GlobalApp. */
    fun readAppSettings(context: Context): AppSettings? {
        val prefs = context.getSharedPreferences(PermaVals.SP_DB, Context.MODE_PRIVATE)
        val json = prefs.getString(PermaVals.APP_SETTINGS, null) ?: return null
        return try {
            Gson().fromJson(json, AppSettings::class.java)
        } catch (e: Exception) {
            null
        }
    }

    private val CPU_BASELINE_TYPE =
        object : TypeToken<MutableMap<String, CpuSample>>() {}.type

    /**
     * Raw CPU counters from the previous worker run, keyed by container id.
     *
     * On disk rather than in memory because the worker's process does not
     * survive between runs — and the whole span it does not survive is exactly
     * what the next run needs to measure across. Reading CPU from a single
     * sample would mean judging a threshold on Docker's one-second slice, which
     * for a bursty container is as likely to read 0.2% as 106%.
     */
    fun readCpuBaselines(context: Context): Map<String, CpuSample> {
        val prefs = context.getSharedPreferences(PermaVals.SP_DB, Context.MODE_PRIVATE)
        val json = prefs.getString(PermaVals.CPU_BASELINES, null) ?: return emptyMap()
        return try {
            Gson().fromJson<MutableMap<String, CpuSample>>(json, CPU_BASELINE_TYPE)
                ?: emptyMap()
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun writeCpuBaselines(context: Context, baselines: Map<String, CpuSample>) {
        val prefs = context.getSharedPreferences(PermaVals.SP_DB, Context.MODE_PRIVATE)
        prefs.edit { putString(PermaVals.CPU_BASELINES, Gson().toJson(baselines)) }
    }

    fun readAlertState(context: Context): AlertState {
        val prefs = context.getSharedPreferences(PermaVals.SP_DB, Context.MODE_PRIVATE)
        val json = prefs.getString(PermaVals.ALERT_STATE, null) ?: return AlertState()
        return try {
            Gson().fromJson(json, AlertState::class.java)
        } catch (e: Exception) {
            AlertState()
        }
    }

    fun writeAlertState(context: Context, state: AlertState) {
        val prefs = context.getSharedPreferences(PermaVals.SP_DB, Context.MODE_PRIVATE)
        prefs.edit { putString(PermaVals.ALERT_STATE, Gson().toJson(state)) }
    }

    /**
     * When the background monitor last completed a poll.
     *
     * Written by the worker and read by the alerts screen: without it there is
     * no way to tell "nothing has gone wrong" from "nothing has ever run", which
     * is the only question that matters when someone doubts their notifications.
     */
    fun readLastRunMillis(context: Context): Long {
        val prefs = context.getSharedPreferences(PermaVals.SP_DB, Context.MODE_PRIVATE)
        return prefs.getLong(PermaVals.MONITOR_LAST_RUN, 0L)
    }

    fun writeLastRunMillis(context: Context, millis: Long) {
        val prefs = context.getSharedPreferences(PermaVals.SP_DB, Context.MODE_PRIVATE)
        prefs.edit { putLong(PermaVals.MONITOR_LAST_RUN, millis) }
    }

    /** replicates MainActiviy.initializeGlobalVar(): freshest persisted credential
     * (max lastActivity), read through the tolerant CredentialDeserializer */
    fun readCurrentCredential(context: Context): Credential? {
        val prefs = context.getSharedPreferences(PermaVals.SP_DB, Context.MODE_PRIVATE)
        val usersStr = prefs.getString(PermaVals.USERS_CREDENTIALS, null) ?: return null
        return try {
            val gson = GsonBuilder()
                .registerTypeAdapter(Credential::class.java, CredentialDeserializer())
                .create()
            gson.fromJson(usersStr, Array<Credential>::class.java)
                .filter { it.lastActivity != null }
                .maxByOrNull { it.lastActivity!! }
        } catch (e: Exception) {
            null
        }
    }

    /** JWT validity per the MainActiviy.isJwtValid() sentinel semantics:
     * API-key users: valid while jwtValidUntil == 0L (the "hack" sentinel);
     * JWT users: valid while now < jwtValidUntil */
    fun isCredentialUsable(credential: Credential): Boolean {
        if (credential.jwt == null) return false
        return if (credential.isUsingApiKey)
            credential.jwtValidUntil == 0L
        else
            credential.jwtValidUntil?.let {
                Instant.now().isBefore(Instant.ofEpochMilli(it))
            } == true
    }
}
