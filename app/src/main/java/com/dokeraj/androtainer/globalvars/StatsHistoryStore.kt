package com.dokeraj.androtainer.globalvars

import android.content.Context
import androidx.core.content.edit
import com.dokeraj.androtainer.models.StatsHistory
import com.dokeraj.androtainer.models.StatsSeries
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken

/**
 * Rolling CPU/memory history per container, so the details screen can draw a
 * trend instead of a single instantaneous number.
 *
 * Backed by SharedPreferences + Gson to match [MonitorStore]; the app has no
 * database and 120 compact samples per container does not justify adding one. Written by
 * both the foreground poller and StatsMonitorWorker, so history keeps
 * accumulating while the app is closed.
 *
 * Samples are stored newest-last in a fixed-size window. Slots are time-indexed
 * rather than append-only: a gap in sampling leaves a hole rather than
 * compressing the x-axis and implying continuous data that was never collected.
 */
object StatsHistoryStore {

    /** 120 slots x 30s = 60 minutes: enough for 15-30 minute background samples. */
    const val SLOT_SECONDS = 30L
    const val MAX_SLOTS = 120
    private const val EVICT_AFTER_SECONDS = 4 * 60 * 60L

    private val TYPE = object : TypeToken<MutableMap<String, StatsSeries>>() {}.type

    /**
     * Gaps in sampling are stored as NaN (see [StatsSeries.append]), and stock
     * Gson throws IllegalArgumentException rather than writing one - so the first
     * gap crashed the app on save. Allow the special values it is asked to store.
     */
    private val gson: Gson = GsonBuilder().serializeSpecialFloatingPointValues().create()

    fun read(context: Context): MutableMap<String, StatsSeries> {
        val prefs = context.getSharedPreferences(PermaVals.SP_DB, Context.MODE_PRIVATE)
        val json = prefs.getString(PermaVals.STATS_HISTORY, null) ?: return mutableMapOf()
        return try {
            gson.fromJson<MutableMap<String, StatsSeries>>(json, TYPE) ?: mutableMapOf()
        } catch (e: Exception) {
            mutableMapOf()
        }
    }

    fun readFor(context: Context, containerId: String): StatsHistory {
        val series = read(context)[containerId] ?: return StatsHistory.EMPTY
        return series.toHistory()
    }

    private fun write(context: Context, map: Map<String, StatsSeries>) {
        val prefs = context.getSharedPreferences(PermaVals.SP_DB, Context.MODE_PRIVATE)
        prefs.edit { putString(PermaVals.STATS_HISTORY, gson.toJson(map)) }
    }

    /**
     * Record one sample per container. [samples] maps container id to
     * (cpuPct, memUsedMib).
     */
    @Synchronized
    fun record(
        context: Context,
        samples: Map<String, Pair<Double, Double>>,
        nowEpochSec: Long = System.currentTimeMillis() / 1000,
    ) {
        if (samples.isEmpty()) return
        val map = read(context)
        val slot = nowEpochSec / SLOT_SECONDS

        samples.forEach { (id, sample) ->
            val series = map[id] ?: StatsSeries()
            series.append(slot, sample.first, sample.second)
            map[id] = series
        }

        // Drop containers we have not seen in a while, so removed containers do
        // not accumulate in prefs forever.
        val cutoff = (nowEpochSec - EVICT_AFTER_SECONDS) / SLOT_SECONDS
        map.entries.removeAll { it.value.lastSlot < cutoff }

        write(context, map)
    }

    fun clear(context: Context) {
        val prefs = context.getSharedPreferences(PermaVals.SP_DB, Context.MODE_PRIVATE)
        prefs.edit { remove(PermaVals.STATS_HISTORY) }
    }
}
