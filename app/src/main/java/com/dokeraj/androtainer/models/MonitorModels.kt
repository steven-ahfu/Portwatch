package com.dokeraj.androtainer.models

/** User-set alert thresholds, keyed by container NAME (ids change on recreate).
 * A null metric means "no threshold for this metric". */
data class ContainerThreshold(
    val containerName: String,
    val cpuPct: Double? = null,
    val memMib: Double? = null,
    /** null (legacy JSON) behaves as [StateAlertMode.DEFAULT] */
    val stateAlertMode: StateAlertMode? = null,
)

/**
 * Whether this container reports exits and health flips.
 *
 * DEFAULT follows the global switches, so turning state alerts off in one place
 * silences everything that has not deliberately opted in or out.
 */
enum class StateAlertMode { DEFAULT, ALWAYS, NEVER }

/** Worker-side alerting state, persisted between polls (watchdog.py port):
 * per-key cooldown timestamps, CPU sustain streaks and health transitions. */
data class AlertState(
    val lastAlertEpochByKey: MutableMap<String, Long> = mutableMapOf(),
    val cpuStreakByName: MutableMap<String, Int> = mutableMapOf(),
    val lastUnhealthyByName: MutableMap<String, Boolean> = mutableMapOf(),
    /** last observed docker state per container, for exit detection */
    val lastStateByName: MutableMap<String, String> = mutableMapOf(),
)
