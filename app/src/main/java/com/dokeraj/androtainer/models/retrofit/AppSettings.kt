package com.dokeraj.androtainer.models.retrofit

import com.dokeraj.androtainer.models.KontainerFilterPref
import com.dokeraj.androtainer.models.KontainerSortField
import com.dokeraj.androtainer.models.KontainerStateFilter
import com.dokeraj.androtainer.models.StackSortField
import com.dokeraj.androtainer.models.StackStateFilter

/** New fields are nullable for Gson backward-compat with persisted legacy JSON;
 * nulls are normalized to defaults in MainActiviy.initializeGlobalVar(). */
data class AppSettings(
    val kontainerFilter: KontainerFilterPref,
    val searchTermVisibility: Boolean,
    val sortField: KontainerSortField? = null,
    val sortAscending: Boolean? = null,
    val stateFilters: List<KontainerStateFilter>? = null,
    val monitorIntervalMinutes: Int? = null,
    /** compose project names to keep; empty = every stack */
    val stackFilters: List<String>? = null,
    /** show only containers that have a threshold alert configured */
    val alertsOnly: Boolean? = null,
    /** master switch for exit/unhealthy notifications */
    val stateAlertsEnabled: Boolean? = null,
    val notifyOnUnexpectedExit: Boolean? = null,
    val notifyOnUnhealthy: Boolean? = null,
    /** include exits with code 0; off by default, a clean stop is not news */
    val notifyOnCleanExit: Boolean? = null,
    /** draw a CPU/memory trend behind list cards */
    val cardCharts: Boolean? = null,
    /** derive the palette from the wallpaper on Android 12+ */
    val dynamicColor: Boolean? = null,
    /** stack list: its own sort/filter, kept apart from the container list's */
    val stackSortField: StackSortField? = null,
    val stackSortAscending: Boolean? = null,
    val stackStateFilters: List<StackStateFilter>? = null,
)
