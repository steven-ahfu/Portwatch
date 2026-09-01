package com.dokeraj.androtainer

import android.os.Bundle
import android.text.util.Linkify
import android.view.View
import androidx.activity.addCallback
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.dokeraj.androtainer.buttons.BtnDeleteContainer
import com.dokeraj.androtainer.databinding.FragmentDockerContainerDetailsBinding
import com.dokeraj.androtainer.dialogs.ThresholdDialog
import com.dokeraj.androtainer.globalvars.GlobalApp
import com.dokeraj.androtainer.models.ContainerActionType
import com.dokeraj.androtainer.models.ContainerStateType
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.dokeraj.androtainer.globalvars.StatsHistoryStore
import com.dokeraj.androtainer.models.HealthState
import com.dokeraj.androtainer.util.PortFormatter
import com.dokeraj.androtainer.util.StatusFormatter
import java.text.SimpleDateFormat
import java.util.Date
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.dokeraj.androtainer.models.Kontainer
import com.dokeraj.androtainer.models.KontainerInspectInfo
import com.dokeraj.androtainer.models.KontainerStats
import com.dokeraj.androtainer.models.logos.Logo
import com.dokeraj.androtainer.models.logos.Logos
import com.dokeraj.androtainer.util.DataState
import com.dokeraj.androtainer.viewmodels.DockerListerViewModel
import com.dokeraj.androtainer.viewmodels.MainStateEvent
import com.google.gson.Gson
import coil.load
import dagger.hilt.android.AndroidEntryPoint
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.Markwon
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.linkify.LinkifyPlugin
import java.time.Instant.ofEpochSecond
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale.getDefault

@AndroidEntryPoint
class DockerContainerDetailsFragment : Fragment(R.layout.fragment_docker_container_details) {

    private val args: DockerContainerDetailsFragmentArgs by navArgs()

    /** last sample, so the alerts dialog can show current usage and suggest limits */
    private var latestStats: KontainerStats? = null
    private var _binding: FragmentDockerContainerDetailsBinding? = null
    private val binding get() = _binding!!
    var isDeletingNow: Boolean = false
    private var isActionInFlight: Boolean = false
    private var currentState: ContainerStateType = ContainerStateType.ERRORED

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentDockerContainerDetailsBinding.bind(view)


        /** how to instantiate a viewModel object*/
        val model = ViewModelProvider(requireActivity()).get(DockerListerViewModel::class.java)

        val selectedContainer: Kontainer = args.dContainer

        binding.tbContainerDetails.navigationIcon =
            ContextCompat.getDrawable(requireActivity(), R.drawable.ic_back)

        val btnDeleteState =
            BtnDeleteContainer(requireContext(), binding.btnContainerDelete)

        val globActivity: MainActiviy = (activity as MainActiviy?)!!
        val globalVars: GlobalApp = (globActivity.application as GlobalApp)

        binding.tvContainerDetailsTitle.text = selectedContainer.name
        binding.tvContainerDetailsEndpointName.text = globalVars.currentUser!!.currentEndpoint.name

        setContainerDetails(selectedContainer)

        val allLogos: Logos =
            Gson().fromJson<Logos>(getString(R.string.allServicesLogos), Logos::class.java)

        val logoToDisplay: Logo? = allLogos.find { logo ->
            logo.names.any { lName ->
                lName.lowercase(getDefault()) in selectedContainer.pulledImage.lowercase(getDefault())
            }
        }

        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, true) {
            // Only allow to go back to docker lister only when we get any kind of response from the API (or timeout)
            if (isDeletingNow)
                globActivity.showGenericSnack(requireContext(),
                    requireView(),
                    "Please wait until the ${selectedContainer.name} is deleted",
                    R.color.md_theme_surfaceContainerHigh,
                    R.color.md_theme_primary)
            else if (isActionInFlight)
                globActivity.showGenericSnack(requireContext(),
                    requireView(),
                    "Please wait for the current action to finish",
                    R.color.md_theme_surfaceContainerHigh,
                    R.color.md_theme_primary)
            else
                model.setStateEvent(MainStateEvent.SetSuccess)
        }

        currentState = selectedContainer.state
        initActionButtons(model, globalVars, selectedContainer)
        // Poll while this screen is visible. A single fetch on entry can never
        // build a trend, and the background worker only runs every 15 min.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    fetchDetailExtras(model, globalVars, selectedContainer)
                    delay(STATS_POLL_MS)
                }
            }
        }
        subscribeDetailExtrasObserver(model)

        logoToDisplay?.let {
            binding.ivContainerLogo.load(it.url) {
                size(it.width, it.height)
            }
        }

        // on nav button back clicked set the global var that the swiperRefresh should be turned on
        binding.tbContainerDetails.setNavigationOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }

        /**
         * Deleting used to happen on a bare long-press with no confirmation, and
         * the request always sends force=true and v=1 - so a stray long-press
         * destroyed a running container AND its volumes silently. It now takes an
         * explicit, clearly worded confirmation, and the destructive action is
         * not the default button.
         */
        fun confirmDelete() {
            val body = buildString {
                append(getString(R.string.delete_container_body))
                if (currentState == ContainerStateType.RUNNING) {
                    append(" ")
                    append(getString(R.string.delete_container_running))
                }
            }

            val dialog = MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.delete_container_title, selectedContainer.name))
                .setMessage(body)
                .setNegativeButton(R.string.cancel) { d, _ -> d.dismiss() }
                .setPositiveButton(R.string.delete_container_confirm) { d, _ ->
                    d.dismiss()
                    val fullUrl =
                        getString(R.string.removeDockerContainer).replace("{baseUrl}",
                            globalVars.currentUser!!.serverUrl.removeSuffix("/"))
                            .replace("{containerId}", selectedContainer.id)
                            .replace("{endpointId}",
                                globalVars.currentUser!!.currentEndpoint.id.toString())

                    model.setStateEvent(MainStateEvent.DeleteContaier(
                        globalVars.currentUser!!.jwt!!,
                        fullUrl,
                        globalVars.currentUser!!.isUsingApiKey,
                        selectedContainer))
                }
                .show()

            // Destructive confirm reads in the error role, and is not pre-focused.
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.apply {
                setTextColor(MaterialColors.getColor(this,
                    androidx.appcompat.R.attr.colorError))
            }
        }

        binding.btnContainerDelete.root.setOnClickListener { confirmDelete() }
        binding.btnContainerDelete.root.setOnLongClickListener {
            confirmDelete()
            true
        }

        subscribeObserver(model, globActivity, btnDeleteState)
    }

    private fun subscribeObserver(
        dataViewModel: DockerListerViewModel,
        mainActivity: MainActiviy,
        btnDeleteState: BtnDeleteContainer,
    ) {
        dataViewModel.dataState.observe(viewLifecycleOwner, { ds ->
            when (ds) {
                is DataState.Success<List<Kontainer>> -> {
                    isDeletingNow = false

                    findNavController().popBackStack()
                }
                is DataState.Error -> {
                    isDeletingNow = false
                    btnDeleteState.changeBtnState(true)

                    mainActivity.showGenericSnack(requireContext(),
                        requireView(),
                        "Error deleting container! Please try again.",
                        R.color.md_theme_onError,
                        R.color.status_unhealthy)
                }
                is DataState.DeleteLoading -> {
                    isDeletingNow = true
                    btnDeleteState.changeBtnState(false)
                    binding.tvBtnRemoveContainerDescription.visibility = View.GONE
                }
                /** page-triggered start/stop/restart/pause round-trips — do NOT pop */
                is DataState.CardLoading -> {
                    isActionInFlight = true
                    setActionButtonsEnabled(false)
                }
                is DataState.CardSuccess -> {
                    isActionInFlight = false
                    ds.data.firstOrNull { it.id == args.dContainer.id }?.let { updated ->
                        currentState = updated.state
                    }
                    refreshActionButtons()
                }
                is DataState.CardError -> {
                    isActionInFlight = false
                    refreshActionButtons()
                    mainActivity.showGenericSnack(requireContext(),
                        requireView(),
                        "Action failed! Refresh the list and try again.",
                        R.color.md_theme_onError,
                        R.color.status_unhealthy)
                }
                is DataState.None -> {
                }

                else -> {}
            }
        })
    }

    /** wire start/stop, restart and pause/unpause; urls built from the strings.xml templates */
    private fun initActionButtons(
        model: DockerListerViewModel,
        globalVars: GlobalApp,
        selectedContainer: Kontainer,
    ) {
        fun actionUrl(template: Int, action: String? = null): String =
            getString(template)
                .replace("{baseUrl}", globalVars.currentUser!!.serverUrl.removeSuffix("/"))
                .replace("{containerId}", selectedContainer.id)
                .replace("{endpointId}", globalVars.currentUser!!.currentEndpoint.id.toString())
                .let { if (action != null) it.replace("{actionType}", action).replace("{pauseAction}", action) else it }

        refreshActionButtons()

        binding.btnActionStartStop.setOnClickListener {
            val actionType = if (currentState == ContainerStateType.RUNNING)
                ContainerActionType.STOP else ContainerActionType.START
            model.setStateEvent(MainStateEvent.StartStopKontejneri(
                jwt = globalVars.currentUser!!.jwt!!,
                url = actionUrl(R.string.StartStopContainer,
                    actionType.name.lowercase(getDefault())),
                isUsingApiKey = globalVars.currentUser!!.isUsingApiKey,
                containerId = selectedContainer.id,
                containerActionType = actionType))
        }

        binding.btnActionRestart.setOnClickListener {
            model.setStateEvent(MainStateEvent.RestartKontejneri(
                jwt = globalVars.currentUser!!.jwt!!,
                url = actionUrl(R.string.RestartContainer),
                isUsingApiKey = globalVars.currentUser!!.isUsingApiKey,
                containerId = selectedContainer.id))
        }

        binding.btnActionPause.setOnClickListener {
            val isPause = currentState != ContainerStateType.PAUSED
            model.setStateEvent(MainStateEvent.PauseKontejneri(
                jwt = globalVars.currentUser!!.jwt!!,
                url = actionUrl(R.string.pauseUnpauseContainer,
                    if (isPause) "pause" else "unpause"),
                isUsingApiKey = globalVars.currentUser!!.isUsingApiKey,
                containerId = selectedContainer.id,
                isPause = isPause))
        }

        binding.btnActionAlerts.setOnClickListener {
            ThresholdDialog(selectedContainer.name, latestStats?.cpuPct, latestStats?.memUsedMib)
                .show(parentFragmentManager, "Container Thresholds")
        }
    }

    private fun setActionButtonsEnabled(enabled: Boolean) {
        binding.btnActionStartStop.isEnabled = enabled
        binding.btnActionRestart.isEnabled = enabled
        binding.btnActionPause.isEnabled = enabled
    }

    /** labels/enabled states follow the container's current state */
    private fun refreshActionButtons() {
        when (currentState) {
            ContainerStateType.RUNNING -> {
                binding.btnActionStartStop.text = getString(R.string.action_stop)
                binding.btnActionPause.text = getString(R.string.action_pause)
                setActionButtonsEnabled(true)
            }
            ContainerStateType.PAUSED -> {
                binding.btnActionStartStop.text = getString(R.string.action_stop)
                binding.btnActionPause.text = getString(R.string.action_unpause)
                setActionButtonsEnabled(true)
                binding.btnActionStartStop.isEnabled = false
                binding.btnActionRestart.isEnabled = false
            }
            ContainerStateType.EXITED, ContainerStateType.CREATED -> {
                binding.btnActionStartStop.text = getString(R.string.action_start)
                binding.btnActionPause.text = getString(R.string.action_pause)
                setActionButtonsEnabled(true)
                binding.btnActionRestart.isEnabled = false
                binding.btnActionPause.isEnabled = false
            }
            else -> {
                // transitioning / restarting / errored
                binding.btnActionStartStop.text = getString(R.string.action_start)
                binding.btnActionPause.text = getString(R.string.action_pause)
                setActionButtonsEnabled(false)
            }
        }
    }

    /** stats (running only) + inspect for this page — flows through detailExtras */
    private companion object {
        /** Matches StatsHistoryStore.SLOT_SECONDS so one poll fills one slot. */
        const val STATS_POLL_MS = 30_000L
    }

    private fun fetchDetailExtras(
        model: DockerListerViewModel,
        globalVars: GlobalApp,
        selectedContainer: Kontainer,
    ) {
        fun url(template: Int): String = getString(template)
            .replace("{baseUrl}", globalVars.currentUser!!.serverUrl.removeSuffix("/"))
            .replace("{containerId}", selectedContainer.id)
            .replace("{endpointId}", globalVars.currentUser!!.currentEndpoint.id.toString())

        model.setStateEvent(MainStateEvent.GetContainerExtras(
            jwt = globalVars.currentUser!!.jwt!!,
            statsUrl = if (selectedContainer.state == ContainerStateType.RUNNING)
                url(R.string.getContainerStats) else null,
            inspectUrl = url(R.string.inspectContainer),
            isUsingApiKey = globalVars.currentUser!!.isUsingApiKey))
    }

    private fun subscribeDetailExtrasObserver(model: DockerListerViewModel) {
        model.detailExtras.observe(viewLifecycleOwner, { ds ->
            when (ds) {
                is DataState.Loading -> {
                    binding.liStatsLoading.visibility = View.VISIBLE
                }
                is DataState.Success -> {
                    binding.liStatsLoading.visibility = View.GONE
                    renderStats(ds.data.first, ds.data.second)
                }
                is DataState.Error -> {
                    binding.liStatsLoading.visibility = View.GONE
                    renderStats(null, null)
                }
                else -> {}
            }
        })
    }

    /** Push the latest sample plus the persisted series into the two charts. */
    private fun renderStats(stats: KontainerStats?, inspect: KontainerInspectInfo?) {
        binding.tvFactRestarts.text =
            inspect?.restartCount?.toString() ?: getString(R.string.fact_none)

        latestStats = stats

        if (stats != null) {
            binding.tvCpuValue.text = String.format(getDefault(), "%.1f%%", stats.cpuPct)
            binding.tvMemValue.text = String.format(getDefault(), "%.0f MiB", stats.memUsedMib)
            binding.tvMemSub.text =
                getString(R.string.mem_of_limit, stats.memLimitMib, stats.memPct)

            // Persist so the trend survives leaving the screen and app restarts.
            StatsHistoryStore.record(requireContext(),
                mapOf(args.dContainer.id to (stats.cpuPct to stats.memUsedMib)))
        } else {
            binding.tvCpuValue.text = getString(R.string.fact_none)
            binding.tvMemValue.text = getString(R.string.fact_none)
            binding.tvMemSub.text = ""
        }

        val history = StatsHistoryStore.readFor(requireContext(), args.dContainer.id)
        // A chart with one sample is a blank band; hide it until there is a line.
        binding.sparkCpu.visibility = if (history.hasCpu) View.VISIBLE else View.GONE
        binding.sparkMem.visibility = if (history.hasMem) View.VISIBLE else View.GONE
        binding.sparkCpu.setSeries(history.cpu,
            MaterialColors.getColor(binding.sparkCpu, com.google.android.material.R.attr.colorTertiary),
            100f)
        binding.sparkMem.setSeries(history.mem,
            MaterialColors.getColor(binding.sparkMem, com.google.android.material.R.attr.colorSecondary))
        binding.tvStatsSpan.text =
            if (history.spanMinutes >= 2) getString(R.string.stats_span, history.spanMinutes)
            else getString(R.string.stats_span_short)
    }

    /**
     * Bind the structured facts.
     *
     * Was one Markwon-rendered string of "### Heading" + bullet lines, which
     * rendered a debug dump. Short comparable facts go in the two-column grid;
     * long ones (image, ports, mounts) get their own full-width card.
     */
    private fun setContainerDetails(container: Kontainer) {
        binding.tvFactState.text = container.state.name.lowercase(getDefault())
        binding.tvFactHealth.text = when (container.health) {
            HealthState.NONE -> getString(R.string.fact_none)
            else -> container.health.name.lowercase(getDefault())
        }
        binding.tvFactHealth.setTextColor(
            MaterialColors.getColor(binding.tvFactHealth, when (container.health) {
                HealthState.UNHEALTHY -> androidx.appcompat.R.attr.colorError
                else -> com.google.android.material.R.attr.colorOnSurface
            }))

        binding.tvFactUptime.text = StatusFormatter.uptimeLine(container.status)
        binding.tvFactNetwork.text = container.hostConfig.networkMode
        binding.tvFactStack.text = container.stackName ?: getString(R.string.fact_none)
        binding.tvFactCreated.text = SimpleDateFormat("yyyy-MM-dd HH:mm", getDefault())
            .format(Date(container.created * 1000))
        binding.tvFactId.text = container.id.take(12)
        binding.tvFactImage.text = container.pulledImage

        val maintainer = container.maintainerInfo.maintainer
        if (maintainer.isNullOrBlank()) {
            binding.tvFactMaintainer.visibility = View.GONE
        } else {
            binding.tvFactMaintainer.visibility = View.VISIBLE
            binding.tvFactMaintainer.text = maintainer
        }

        val ports = PortFormatter.formatDetailed(container.ports)
        binding.tvFactPorts.text =
            if (ports.isEmpty()) getString(R.string.fact_no_ports) else ports.joinToString("\n")

        val mounts = container.mounts.filter { it.type == "bind" }
            .map { "${it.source}  →  ${it.destination}" }
            .distinct()
        binding.tvFactMounts.text =
            if (mounts.isEmpty()) getString(R.string.fact_no_mounts) else mounts.joinToString("\n")
    }
}