package com.dokeraj.androtainer

import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.dokeraj.androtainer.adapter.AlertsAdapter
import com.dokeraj.androtainer.databinding.FragmentAlertsOverviewBinding
import com.dokeraj.androtainer.dialogs.ThresholdDialog
import com.dokeraj.androtainer.globalvars.GlobalApp
import com.dokeraj.androtainer.globalvars.MonitorStore
import dagger.hilt.android.AndroidEntryPoint

/**
 * Every configured alert in one place.
 *
 * Alerts were previously reachable only by navigating to a specific container's
 * details screen and opening the Alerts dialog, so there was no way to see what
 * you had set, or to find and remove one without remembering the container.
 */
@AndroidEntryPoint
class AlertsOverviewFragment : Fragment(R.layout.fragment_alerts_overview) {

    private var _binding: FragmentAlertsOverviewBinding? = null
    private val binding get() = _binding!!
    private var adapter: AlertsAdapter? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentAlertsOverviewBinding.bind(view)

        binding.tbAlerts.navigationIcon =
            ContextCompat.getDrawable(requireContext(), R.drawable.ic_back)
        binding.tbAlerts.setNavigationOnClickListener { findNavController().popBackStack() }

        adapter = AlertsAdapter(
            onEdit = { threshold ->
                ThresholdDialog(threshold.containerName)
                    .show(parentFragmentManager, "thresholdDialog")
            },
            onRemove = { threshold ->
                val remaining = MonitorStore.readThresholds(requireContext())
                    .filterNot { it.containerName.equals(threshold.containerName, true) }
                MonitorStore.writeThresholds(requireContext(), remaining)
                (activity as MainActiviy).syncMonitorWork()
                refresh()
            })

        binding.rvAlerts.layoutManager = LinearLayoutManager(requireContext())
        binding.rvAlerts.adapter = adapter

        bindStateSwitches()
    }

    private fun bindStateSwitches() {
        val act = activity as MainActiviy
        val settings = (act.application as GlobalApp).appSettings

        binding.swStateAlerts.isChecked = settings?.stateAlertsEnabled ?: true
        binding.swNotifyExit.isChecked = settings?.notifyOnUnexpectedExit ?: true
        binding.swNotifyUnhealthy.isChecked = settings?.notifyOnUnhealthy ?: true
        binding.swNotifyCleanExit.isChecked = settings?.notifyOnCleanExit ?: false
        applySwitchEnablement()

        binding.swStateAlerts.setOnCheckedChangeListener { _, on ->
            act.setGlobalAppSettings(stateAlertsEnabled = on)
            applySwitchEnablement()
            act.syncMonitorWork()
            if (on) act.requestNotificationPermissionIfNeeded()
        }
        binding.swNotifyExit.setOnCheckedChangeListener { _, on ->
            act.setGlobalAppSettings(notifyOnUnexpectedExit = on)
            applySwitchEnablement()
        }
        binding.swNotifyUnhealthy.setOnCheckedChangeListener { _, on ->
            act.setGlobalAppSettings(notifyOnUnhealthy = on)
        }
        binding.swNotifyCleanExit.setOnCheckedChangeListener { _, on ->
            act.setGlobalAppSettings(notifyOnCleanExit = on)
        }
    }

    /** The sub-options only mean anything while the master switch is on. */
    private fun applySwitchEnablement() {
        val master = binding.swStateAlerts.isChecked
        binding.swNotifyExit.isEnabled = master
        binding.swNotifyUnhealthy.isEnabled = master
        binding.swNotifyCleanExit.isEnabled = master && binding.swNotifyExit.isChecked
    }

    override fun onResume() {
        super.onResume()
        // The edit dialog writes straight to the store, so re-read on the way back.
        refresh()
    }

    private fun refresh() {
        val alerts = MonitorStore.readThresholds(requireContext())
            .sortedBy { it.containerName.lowercase() }
        adapter?.submitList(alerts)
        binding.llAlertsEmpty.visibility = if (alerts.isEmpty()) View.VISIBLE else View.GONE
        binding.rvAlerts.visibility = if (alerts.isEmpty()) View.GONE else View.VISIBLE
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.rvAlerts.adapter = null
        adapter = null
        _binding = null
    }
}
