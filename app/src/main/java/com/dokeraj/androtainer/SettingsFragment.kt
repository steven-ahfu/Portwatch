package com.dokeraj.androtainer

import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.dokeraj.androtainer.databinding.FragmentSettingsBinding
import com.dokeraj.androtainer.globalvars.GlobalApp
import com.dokeraj.androtainer.globalvars.StatsHistoryStore
import dagger.hilt.android.AndroidEntryPoint

/**
 * App-level settings.
 *
 * The app had none: the only preference surface was a per-container alert
 * dialog, which is also where the global poll interval was hiding.
 */
@AndroidEntryPoint
class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentSettingsBinding.bind(view)

        val act = activity as MainActiviy
        val globalVars = act.application as GlobalApp
        val settings = globalVars.appSettings

        binding.tbSettings.navigationIcon =
            ContextCompat.getDrawable(requireContext(), R.drawable.ic_back)
        binding.tbSettings.setNavigationOnClickListener { findNavController().popBackStack() }

        binding.swCardCharts.isChecked = settings?.cardCharts ?: true
        binding.swCardCharts.setOnCheckedChangeListener { _, on ->
            act.setGlobalAppSettings(cardCharts = on)
        }

        // Material You needs API 31. Below that the curated palette is all there
        // is, so say so rather than offering a switch that does nothing.
        val dynamicAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        binding.swDynamicColor.isEnabled = dynamicAvailable
        binding.swDynamicColor.isChecked = dynamicAvailable && (settings?.dynamicColor ?: true)
        if (!dynamicAvailable) {
            binding.tvDynamicColorBody.setText(R.string.settings_dynamic_color_unavailable)
        }
        binding.swDynamicColor.setOnCheckedChangeListener { _, on ->
            act.setGlobalAppSettings(dynamicColor = on)
            // The palette is bound at Activity creation, so it only changes on a
            // recreate. Doing it here means the user sees the result immediately
            // instead of wondering whether the switch worked.
            act.recreate()
        }

        binding.btnClearHistory.setOnClickListener {
            StatsHistoryStore.clear(requireContext())
            refreshHistorySize()
        }

        refreshHistorySize()
    }

    private fun refreshHistorySize() {
        val tracked = StatsHistoryStore.read(requireContext()).size
        binding.tvHistorySize.text =
            resources.getQuantityString(R.plurals.settings_history_size, tracked, tracked)
        binding.btnClearHistory.isEnabled = tracked > 0
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
