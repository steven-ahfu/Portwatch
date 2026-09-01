package com.dokeraj.androtainer.util

import com.dokeraj.androtainer.models.AlertState
import com.dokeraj.androtainer.models.ContainerThreshold

/**
 * Pure threshold evaluation, ported from the proven watchdog.py logic: memory
 * alerts fire immediately, and every alert key is gated by a cooldown. The
 * evaluator mutates [AlertState]; the caller persists it.
 *
 * The original required a streak of 3 CPU breaches because watchdog.py polled
 * seconds apart and each reading was Docker's own one-second slice — three in a
 * row was how it told a spike from real load. Carried onto a worker that runs
 * every 15 minutes, that same 3 meant no CPU alert could arrive for 45 minutes,
 * and made firing depend on three one-second slices landing above the line.
 *
 * The caller now measures CPU across the whole gap between runs, so a single
 * reading over the threshold already means the container averaged that much for
 * the entire interval. Sustain is therefore 1 by default: the spike protection
 * lives in how the number is measured, not in how long the alert is withheld.
 */
object ThresholdEvaluator {

    data class Alert(val key: String, val title: String, val message: String)

    const val DEFAULT_COOLDOWN_SEC = 1800L
    const val DEFAULT_CPU_SUSTAIN_POLLS = 1

    /**
     * @param cpuPct average over the caller's whole interval, or null when this
     *   run could not measure one (no baseline yet, or the counters reset under
     *   it). A null leaves the streak untouched and raises no CPU alert — an
     *   unreadable run is not evidence either way — while [memUsedMib] is still
     *   evaluated, since memory needs no window.
     */
    fun evaluate(
        name: String,
        cpuPct: Double?,
        memUsedMib: Double,
        threshold: ContainerThreshold,
        state: AlertState,
        nowEpochSec: Long,
        cooldownSec: Long = DEFAULT_COOLDOWN_SEC,
        cpuSustainPolls: Int = DEFAULT_CPU_SUSTAIN_POLLS,
    ): List<Alert> {
        val alerts = mutableListOf<Alert>()

        if (cpuPct != null) threshold.cpuPct?.let { cpuLimit ->
            val streak = if (cpuPct > cpuLimit)
                (state.cpuStreakByName[name] ?: 0) + 1
            else 0
            state.cpuStreakByName[name] = streak

            if (streak >= cpuSustainPolls) {
                fire(state, "cpu:$name", nowEpochSec, cooldownSec) {
                    val runs = if (streak > 1)
                        String.format(java.util.Locale.US, " (%d checks in a row)", streak)
                    else ""
                    Alert(it, "$name: high CPU",
                        String.format(java.util.Locale.US,
                            "CPU averaged %.0f%% since the last check — over your %.0f%% threshold%s",
                            cpuPct, cpuLimit, runs))
                }?.let(alerts::add)
            }
        }

        threshold.memMib?.let { memLimit ->
            if (memUsedMib > memLimit) {
                fire(state, "mem:$name", nowEpochSec, cooldownSec) {
                    Alert(it, "$name: high memory",
                        String.format(java.util.Locale.US,
                            "Memory %.0f MiB is over your %.0f MiB threshold",
                            memUsedMib, memLimit))
                }?.let(alerts::add)
            }
        }

        return alerts
    }

    /** transition-based unhealthy alert (fires only on healthy -> unhealthy) */
    fun evaluateHealthTransition(
        name: String,
        isUnhealthy: Boolean,
        statusText: String,
        state: AlertState,
        nowEpochSec: Long,
        cooldownSec: Long = DEFAULT_COOLDOWN_SEC,
    ): Alert? {
        val was = state.lastUnhealthyByName[name] ?: false
        state.lastUnhealthyByName[name] = isUnhealthy
        if (!isUnhealthy || was) return null
        return fire(state, "health:$name", nowEpochSec, cooldownSec) {
            Alert(it, "$name is unhealthy", "Healthcheck failing: $statusText")
        }
    }

    /**
     * Fire when a container leaves the running state.
     *
     * The exit code is parsed out of the human status string rather than issuing
     * an inspect call per container - the list response already carries it, and
     * inspecting 70 containers every poll to read one integer is not worth it.
     *
     * A clean exit (code 0) is a deliberate stop and stays silent unless asked
     * for; the alert people actually want is the crash.
     */
    fun evaluateStateTransition(
        name: String,
        currentState: String,
        statusText: String,
        state: AlertState,
        nowEpochSec: Long,
        notifyOnCleanExit: Boolean = false,
        cooldownSec: Long = DEFAULT_COOLDOWN_SEC,
    ): Alert? {
        val previous = state.lastStateByName[name]
        state.lastStateByName[name] = currentState

        // First sighting is not a transition - do not alert for every container
        // the first time monitoring runs.
        if (previous == null || previous == currentState) return null
        if (!previous.equals("running", true)) return null

        /*
         * ContainerStateType has no DEAD member: NetworkMapper folds every state
         * it cannot parse - dead, removing - into ERRORED. So the old check for
         * the literal "dead" matched a string the mapper can never produce, and
         * a container that died was silently never reported.
         *
         * Bare ERRORED is too broad to accept on its own, because "removing" is
         * also in there and a container the user is deliberately deleting is not
         * news. The status text separates them: Docker prints "Dead" for the
         * first and "Removal In Progress" for the second.
         */
        val stopped = currentState.equals("exited", true) ||
            (currentState.equals("errored", true) &&
                statusText.trimStart().startsWith("Dead", ignoreCase = true))
        if (!stopped) return null

        val code = EXIT_CODE.find(statusText)?.groupValues?.get(1)?.toIntOrNull()
        if (code == 0 && !notifyOnCleanExit) return null

        return fire(state, "exit:$name", nowEpochSec, cooldownSec) {
            Alert(it,
                "$name stopped",
                if (code != null) "Exited with code $code." else "Container exited.")
        }
    }

    private val EXIT_CODE = Regex("""Exited \((\d+)\)""")

    /** cooldown gate: builds + records the alert only if the key has cooled down */
    private fun fire(
        state: AlertState,
        key: String,
        nowEpochSec: Long,
        cooldownSec: Long,
        build: (String) -> Alert,
    ): Alert? {
        // a key that has never alerted always fires — do not treat "absent" as epoch 0
        val last = state.lastAlertEpochByKey[key]
        if (last != null && nowEpochSec - last < cooldownSec) return null
        state.lastAlertEpochByKey[key] = nowEpochSec
        return build(key)
    }
}
