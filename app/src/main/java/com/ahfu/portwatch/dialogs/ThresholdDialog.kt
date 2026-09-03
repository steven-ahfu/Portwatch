package com.ahfu.portwatch.dialogs

import android.app.Dialog
import android.os.Bundle
import androidx.fragment.app.DialogFragment
import com.ahfu.portwatch.MainActiviy
import com.ahfu.portwatch.R
import com.ahfu.portwatch.databinding.FragmentThresholdDialogBinding
import com.ahfu.portwatch.globalvars.GlobalApp
import com.ahfu.portwatch.globalvars.MonitorStore
import com.ahfu.portwatch.models.ContainerThreshold
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

/**
 * Per-container CPU/memory alert thresholds.
 *
 * Built on MaterialAlertDialogBuilder so it gets the M3 shape, scrim and button
 * layout instead of a hand-rolled panel. When the caller knows the container's
 * current usage it is passed in, and used two ways: as the field placeholder,
 * and to derive a suggested limit — picking a number out of the air is the part
 * people get stuck on.
 */
class ThresholdDialog(
    private val containerName: String,
    private val currentCpuPct: Double? = null,
    private val currentMemMib: Double? = null,
) : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val binding = FragmentThresholdDialogBinding.inflate(layoutInflater)
        val globActivity = requireActivity() as MainActiviy
        val globalVars = globActivity.application as GlobalApp

        val existing = MonitorStore.readThresholds(requireContext())
            .firstOrNull { it.containerName.equals(containerName, ignoreCase = true) }
        existing?.cpuPct?.let { binding.etCpuThreshold.setText(trimNumber(it)) }
        existing?.memMib?.let { binding.etMemThreshold.setText(trimNumber(it)) }

        // Suggestions: comfortably above what it uses now, so a normal day does
        // not page you, but low enough to catch a runaway.
        val cpuSuggestion = suggestCpu(currentCpuPct)
        val memSuggestion = suggestMem(currentMemMib)

        binding.tilCpu.helperText = if (currentCpuPct != null)
            getString(R.string.alerts_cpu_helper, currentCpuPct, cpuSuggestion)
        else getString(R.string.alerts_cpu_helper_nostats, cpuSuggestion)
        binding.tilCpu.isHelperTextEnabled = true
        /**
         * placeholderText, not a hint on the EditText.
         *
         * TextInputLayout owns its child's hint to drive the floating label, so
         * assigning one to the child drew the suggestion straight through the
         * label - "Memory limit" prefilled with 1152 rendered as "M52nory
         * limit". A placeholder shows inside the box only while it is empty,
         * which is what this was for.
         */
        binding.tilCpu.placeholderText = cpuSuggestion.toString()

        binding.tilMem.helperText = if (currentMemMib != null && memSuggestion != null)
            getString(R.string.alerts_mem_helper, currentMemMib, memSuggestion)
        else getString(R.string.alerts_mem_helper_nostats)
        binding.tilMem.isHelperTextEnabled = true
        memSuggestion?.let { binding.tilMem.placeholderText = it.toString() }

        val currentInterval = globalVars.appSettings?.monitorIntervalMinutes ?: 15
        binding.actvMonitorInterval.setText(
            String.format(Locale.US, "%d min", currentInterval), false)

        val builder = MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.alerts_title, containerName))
            .setView(binding.root)
            .setNegativeButton(R.string.cancel) { d, _ -> d.dismiss() }
            .setPositiveButton(R.string.save) { _, _ ->
                val cpu = binding.etCpuThreshold.text?.toString()?.toDoubleOrNull()
                val mem = binding.etMemThreshold.text?.toString()?.toDoubleOrNull()

                val others = MonitorStore.readThresholds(requireContext())
                    .filterNot { it.containerName.equals(containerName, ignoreCase = true) }
                // both blank is the same as removing the alert
                val updated = if (cpu != null || mem != null)
                    others + ContainerThreshold(containerName, cpuPct = cpu, memMib = mem)
                else others
                MonitorStore.writeThresholds(requireContext(), updated)

                val picked = binding.actvMonitorInterval.text?.toString()
                    ?.takeWhile { c -> c.isDigit() }?.toIntOrNull() ?: currentInterval
                globActivity.setGlobalAppSettings(monitorIntervalMinutes = picked)

                globActivity.syncMonitorWork()
                globActivity.requestNotificationPermissionIfNeeded()
            }

        if (existing != null) {
            builder.setNeutralButton(R.string.alerts_remove) { _, _ ->
                val remaining = MonitorStore.readThresholds(requireContext())
                    .filterNot { it.containerName.equals(containerName, ignoreCase = true) }
                MonitorStore.writeThresholds(requireContext(), remaining)
                globActivity.syncMonitorWork()
            }
        }

        return builder.create()
    }

    /** Headroom over current usage, floored at 50% and capped at 95%. */
    private fun suggestCpu(current: Double?): Int {
        val base = current ?: 0.0
        return ceil(max(50.0, base * 2.0)).toInt().coerceAtMost(95)
    }

    /** ~1.5x current, rounded to a friendly 64 MiB step. */
    private fun suggestMem(current: Double?): Int? {
        if (current == null || current <= 0.0) return null
        val target = max(128.0, current * 1.5)
        return (ceil(target / 64.0) * 64).toInt()
    }

    private fun trimNumber(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString()
        else value.toString()
}
