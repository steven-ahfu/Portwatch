package com.dokeraj.androtainer

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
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
import com.dokeraj.androtainer.util.NotificationHelper
import com.dokeraj.androtainer.util.RelativeTime
import com.dokeraj.androtainer.util.ThresholdEvaluator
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
        bindDelivery()
    }

    /**
     * The "can anything actually reach me" panel.
     *
     * A test notification is the only honest answer to that question: it walks
     * the exact path a real alert takes - channel, permission, and the OS-level
     * app toggle - so a silent phone here means the problem is delivery, not the
     * thresholds below.
     */
    private fun bindDelivery() {
        val act = activity as MainActiviy

        /*
         * Ask for the notification permission on the way in.
         *
         * It was previously only requested when saving a threshold or flipping
         * the state-alerts switch, so anyone who read this screen without
         * touching either had never been asked - and on Android 13+ that means
         * every alert the app posts is dropped on the floor in silence. This is
         * the notifications screen; asking here is as in-context as it gets. The
         * launcher is a no-op once the prompt has been answered.
         */
        act.requestNotificationPermissionIfNeeded()

        binding.btnAlertsTest.setOnClickListener {
            // Say nothing was sent when nothing was sent. Claiming success and
            // then delivering silence is the failure mode this panel exists for.
            if (!NotificationHelper.canNotify(requireContext())) {
                act.requestNotificationPermissionIfNeeded()
                refreshDelivery()
                act.showGenericSnack(requireContext(), requireView(),
                    getString(R.string.alerts_blocked),
                    R.color.md_theme_onError, R.color.status_unhealthy)
                return@setOnClickListener
            }
            NotificationHelper.notify(requireContext(),
                ThresholdEvaluator.Alert(
                    key = "test",
                    title = getString(R.string.alerts_test_title),
                    message = getString(R.string.alerts_test_body)),
                NotificationHelper.CHANNEL_STATE)
            act.showGenericSnack(requireContext(), requireView(),
                getString(R.string.alerts_test_sent),
                R.color.md_theme_onError, R.color.status_running)
            refreshDelivery()
        }

        binding.btnAlertsEnable.setOnClickListener {
            /*
             * Straight to system settings rather than re-firing the runtime
             * prompt. That prompt is offered once and never again, and it does
             * not cover the other way alerts get blocked - the app muted wholesale
             * in system settings. This page fixes both. The one-tap prompt is
             * still offered by the test button and by the state-alerts switch,
             * for anyone who has simply not been asked yet.
             */
            try {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName))
            } catch (e: ActivityNotFoundException) {
                act.showGenericSnack(requireContext(), requireView(),
                    getString(R.string.alerts_blocked),
                    R.color.md_theme_onError, R.color.status_unhealthy)
            }
        }
    }

    private fun refreshDelivery() {
        val blocked = !NotificationHelper.canNotify(requireContext())
        binding.tvAlertsBlocked.visibility = if (blocked) View.VISIBLE else View.GONE
        binding.btnAlertsEnable.visibility = if (blocked) View.VISIBLE else View.GONE

        val lastRun = MonitorStore.readLastRunMillis(requireContext())
        binding.tvAlertsLastCheck.text =
            if (lastRun <= 0L) getString(R.string.alerts_last_check_never)
            else getString(R.string.alerts_last_check, RelativeTime.short(lastRun / 1000))

        val globalVars = (activity as MainActiviy).application as GlobalApp
        val interval = globalVars.appSettings?.monitorIntervalMinutes ?: 15
        binding.tvAlertsInterval.text =
            getString(R.string.alerts_check_every, interval.coerceAtLeast(15))

        // A password login carries an ~8h Portainer token and the worker does not
        // re-authenticate, so alerts really do stop overnight. Say so, rather than
        // letting it read as the notifications being broken.
        val usingApiKey = globalVars.currentUser?.isUsingApiKey ?: false
        binding.tvAlertsJwt.visibility = if (usingApiKey) View.GONE else View.VISIBLE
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
        // Also on the way back from system notification settings.
        refreshDelivery()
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
