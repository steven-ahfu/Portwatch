package com.ahfu.portwatch

import android.os.Bundle
import android.os.SystemClock
import android.text.util.Linkify
import android.view.View
import androidx.activity.addCallback
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.ahfu.portwatch.databinding.FragmentDockerContainerDetailsBinding
import com.ahfu.portwatch.dialogs.ThresholdDialog
import com.ahfu.portwatch.globalvars.GlobalApp
import com.ahfu.portwatch.models.ContainerActionType
import com.ahfu.portwatch.models.ContainerStateType
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.ahfu.portwatch.globalvars.StatsHistoryStore
import com.ahfu.portwatch.models.HealthState
import com.ahfu.portwatch.util.PortFormatter
import com.ahfu.portwatch.util.StatusFormatter
import java.text.SimpleDateFormat
import java.util.Date
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.ahfu.portwatch.models.Kontainer
import com.ahfu.portwatch.models.KontainerInspectInfo
import com.ahfu.portwatch.models.KontainerStats
import com.ahfu.portwatch.models.logos.Logo
import com.ahfu.portwatch.models.logos.Logos
import com.ahfu.portwatch.util.DataState
import com.ahfu.portwatch.viewmodels.DockerListerViewModel
import com.ahfu.portwatch.viewmodels.MainStateEvent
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

    /** last inspect result, held so a failed poll does not blank the facts */
    private var latestInspect: KontainerInspectInfo? = null

    /** false only until the first poll lands, which is the one worth a spinner */
    private var hasStatsResult: Boolean = false
    private var _binding: FragmentDockerContainerDetailsBinding? = null
    private val binding get() = _binding!!
    var isDeletingNow: Boolean = false
    private var isActionInFlight: Boolean = false
    private var currentState: ContainerStateType = ContainerStateType.ERRORED

    /** Poll inspect hard until this moment, so an action's transition is visible. */
    private var actionWatchUntil: Long = 0L

    /** When the poll loop should next hit the network; 0 means "right now". */
    private var nextFetchAt: Long = 0L

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentDockerContainerDetailsBinding.bind(view)


        /** how to instantiate a viewModel object*/
        val model = ViewModelProvider(requireActivity()).get(DockerListerViewModel::class.java)

        val selectedContainer: Kontainer = args.dContainer

        binding.tbContainerDetails.navigationIcon =
            ContextCompat.getDrawable(requireActivity(), R.drawable.ic_back)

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
            else if (isActionInFlight && !model.isRestarting(selectedContainer.id))
                globActivity.showGenericSnack(requireContext(),
                    requireView(),
                    "Please wait for the current action to finish",
                    R.color.md_theme_surfaceContainerHigh,
                    R.color.md_theme_primary)
            else
                model.setStateEvent(MainStateEvent.SetSuccess)
        }

        currentState = selectedContainer.state
        isActionInFlight = model.isRestarting(selectedContainer.id)
        initActionButtons(model, globalVars, selectedContainer)
        // Poll while this screen is visible. A single fetch on entry can never
        // build a trend, and the background worker only runs every 15 min.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    val now = SystemClock.elapsedRealtime()
                    if (now >= nextFetchAt) {
                        fetchDetailExtras(model, globalVars, selectedContainer)
                        nextFetchAt = now + if (now < actionWatchUntil)
                            ACTION_POLL_MS else STATS_POLL_MS
                    }
                    delay(POLL_TICK_MS)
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

        subscribeObserver(model, globActivity)
    }

    private fun subscribeObserver(
        dataViewModel: DockerListerViewModel,
        mainActivity: MainActiviy,
    ) {
        dataViewModel.dataState.observe(viewLifecycleOwner, { ds ->
            when (ds) {
                is DataState.Success<List<Kontainer>> -> {
                    isDeletingNow = false

                    findNavController().popBackStack()
                }
                is DataState.Error -> {
                    isDeletingNow = false

                    mainActivity.showGenericSnack(requireContext(),
                        requireView(),
                        "Error deleting container! Please try again.",
                        R.color.md_theme_onError,
                        R.color.status_unhealthy)
                }
                is DataState.DeleteLoading -> {
                    isDeletingNow = true
                }
                /** page-triggered start/stop/restart/pause round-trips — do NOT pop */
                is DataState.CardLoading -> {
                    if (ds.data.getOrNull(ds.itemIndex)?.id != args.dContainer.id) return@observe
                    isActionInFlight = true
                    actionWatchUntil = SystemClock.elapsedRealtime() + ACTION_WATCH_MS
                    // Fetch on the next tick rather than waiting out the
                    // current interval, or the transition is over unseen.
                    nextFetchAt = 0L
                    binding.liContainerAction.visibility = View.VISIBLE
                    setActionButtonsEnabled(false)
                }
                is DataState.CardSuccess -> {
                    if (ds.data.getOrNull(ds.itemIndex)?.id != args.dContainer.id) return@observe
                    nextFetchAt = 0L
                    isActionInFlight = false
                    binding.liContainerAction.visibility = View.GONE
                    ds.data.firstOrNull { it.id == args.dContainer.id }?.let { updated ->
                        currentState = updated.state
                        /**
                         * The fact grid is otherwise rendered once, when the
                         * page opens. Without re-rendering it here, STATE,
                         * HEALTH, UPTIME and RESTARTS stay frozen at their
                         * pre-action values after a start/stop/restart — the
                         * container visibly restarts and the page still claims
                         * it has been up for six days.
                         */
                        setContainerDetails(updated)
                    }
                    refreshActionButtons()
                }
                is DataState.CardError -> {
                    val updated = ds.data.getOrNull(ds.itemIndex) ?: return@observe
                    if (updated.id != args.dContainer.id) return@observe
                    nextFetchAt = 0L
                    if (ds.feedbackHandled) {
                        currentState = updated.state
                        setContainerDetails(updated)
                    }
                    isActionInFlight = false
                    binding.liContainerAction.visibility = View.GONE
                    refreshActionButtons()
                    if (ds.feedbackHandled) return@observe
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

        binding.btnActionLogs.setOnClickListener {
            /**
             * dataState is shared with the list screen and this fragment pops
             * itself on Success, so park it on None first: coming back from the
             * log view re-observes and would otherwise replay whatever was left
             * there and bounce the user out.
             */
            model.setStateEvent(MainStateEvent.SetNone)
            findNavController().navigate(
                DockerContainerDetailsFragmentDirections
                    .actionDockerContainerDetailsFragmentToDockerLogging(
                        selectedContainer.id,
                        selectedContainer.name))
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
        binding.btnActionLogs.isEnabled = enabled
        binding.btnActionAlerts.isEnabled = enabled
    }

    /** labels/enabled states follow the container's current state */
    private fun refreshActionButtons() {
        if (isActionInFlight) {
            binding.liContainerAction.visibility = View.VISIBLE
            setActionButtonsEnabled(false)
            return
        }
        val actionInProgress = currentState == ContainerStateType.TRANSITIONING ||
            currentState == ContainerStateType.RESTARTING
        binding.liContainerAction.visibility = if (actionInProgress) View.VISIBLE else View.GONE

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
                /**
                 * transitioning / restarting / errored.
                 *
                 * The labels are deliberately left alone. A restarting
                 * container is still running, so flipping "Stop" to "Start"
                 * misreported the state, and because these buttons are
                 * wrap_content inside a MaterialButtonGroup the shorter label
                 * also resized the button and shuffled the whole row mid-tap.
                 */
                setActionButtonsEnabled(false)
            }
        }
    }

    /** stats (running only) + inspect for this page — flows through detailExtras */
    private companion object {
        /**
         * Also the window CPU is averaged over, since each poll measures against
         * the previous one's counters. Two polls land in one
         * StatsHistoryStore.SLOT_SECONDS slot and the newer overwrites the
         * older, so the trend keeps its 30s resolution while the live figure
         * updates twice as often.
         */
        const val STATS_POLL_MS = 15_000L

        /**
         * While a start/stop/restart settles, 15s is far too slow to ever show
         * the transition — a restart is over before the next poll lands. Inspect
         * is the only live view of the container during that window, so it is
         * polled hard for [ACTION_WATCH_MS] after an action and then falls back
         * to the normal cadence.
         */
        const val ACTION_POLL_MS = 1_500L
        const val ACTION_WATCH_MS = 20_000L

        /**
         * The loop wakes on this tick and consults [nextFetchAt] rather than
         * sleeping for the whole interval: an action starting mid-wait can then
         * pull the next poll forward instead of being ignored until a 15s
         * delay() that is already in flight finally returns.
         */
        const val POLL_TICK_MS = 250L

        /**
         * Axis floors. Below these the chart is scaling to noise: a container
         * drifting between 0.3% and 0.5% would otherwise be drawn as a mountain
         * range. A genuinely idle container reports 0.0% and still draws flat,
         * so this does not manufacture activity.
         */
        const val CPU_MIN_AXIS = 3f
        const val MEM_MIN_AXIS = 64f

        fun peakOf(values: List<Float>): Float =
            values.filter { !it.isNaN() }.maxOrNull() ?: 0f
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
            containerId = selectedContainer.id,
            statsUrl = if (selectedContainer.state == ContainerStateType.RUNNING)
                url(R.string.getContainerStats) else null,
            inspectUrl = url(R.string.inspectContainer),
            isUsingApiKey = globalVars.currentUser!!.isUsingApiKey))
    }

    private fun subscribeDetailExtrasObserver(model: DockerListerViewModel) {
        model.detailExtras.observe(viewLifecycleOwner, { ds ->
            when (ds) {
                is DataState.Loading -> {
                    // Only until the first result. The screen re-polls every
                    // STATS_POLL_MS, and putting the spinner back over a panel
                    // that already has figures made it blink on a loop.
                    if (!hasStatsResult) binding.liStatsLoading.visibility = View.VISIBLE
                }
                is DataState.Success -> {
                    hasStatsResult = true
                    binding.liStatsLoading.visibility = View.GONE
                    val sample = ds.data.first
                    renderStats(
                        sample ?: keptStats(),
                        ds.data.second ?: latestInspect,
                        isFreshSample = sample != null)
                }
                is DataState.Error -> {
                    // A poll that failed says nothing about the container; hold
                    // the last reading rather than resetting the panel to "—".
                    hasStatsResult = true
                    binding.liStatsLoading.visibility = View.GONE
                    renderStats(keptStats(), latestInspect, isFreshSample = false)
                }
                else -> {}
            }
        })
    }

    /**
     * The reading to fall back on when a poll comes back empty.
     *
     * A running container with no sample this round means the read failed or
     * could not be trusted, not that it stopped using CPU — so the previous
     * figures stand. A container that is not running has genuinely nothing to
     * report, and "—" is the honest answer there.
     */
    private fun keptStats(): KontainerStats? =
        latestStats.takeIf { currentState == ContainerStateType.RUNNING }

    /**
     * Push the latest sample plus the persisted series into the two charts.
     *
     * [isFreshSample] is false when [stats] is a reading carried over from an
     * earlier poll. It stays on screen, but is not written to the history again:
     * a period that was never sampled should read as a gap in the trend, not as
     * a flat line at the last known value.
     */
    private fun renderStats(
        stats: KontainerStats?,
        inspect: KontainerInspectInfo?,
        isFreshSample: Boolean = true,
    ) {
        binding.tvFactRestarts.text =
            inspect?.restartCount?.toString() ?: getString(R.string.fact_none)

        /**
         * The action round-trip reports success optimistically and never
         * refetches the list, so without this the STATE field keeps showing
         * whatever was true when the page opened. Inspect is polled through the
         * transition, so its status is the live one.
         */
        inspect?.status?.let { live ->
            binding.tvFactState.text = live
            val settled = when (live.lowercase(getDefault())) {
                "running" -> ContainerStateType.RUNNING
                "exited", "dead" -> ContainerStateType.EXITED
                "paused" -> ContainerStateType.PAUSED
                "created" -> ContainerStateType.CREATED
                "restarting" -> ContainerStateType.RESTARTING
                else -> ContainerStateType.TRANSITIONING
            }
            if (settled != currentState) {
                currentState = settled
                refreshActionButtons()
            }
            // Nothing left to watch once it has settled.
            if (!isActionInFlight && settled != ContainerStateType.RESTARTING &&
                settled != ContainerStateType.TRANSITIONING) {
                actionWatchUntil = 0L
            }
        }

        latestStats = stats
        latestInspect = inspect

        if (stats != null) {
            binding.tvCpuValue.text = String.format(getDefault(), "%.1f%%", stats.cpuPct)
            binding.tvMemValue.text = String.format(getDefault(), "%.0f MiB", stats.memUsedMib)
            binding.tvMemSub.text =
                getString(R.string.mem_of_limit, stats.memLimitMib, stats.memPct)

            // Persist so the trend survives leaving the screen and app restarts.
            if (isFreshSample) {
                StatsHistoryStore.record(requireContext(),
                    mapOf(args.dContainer.id to (stats.cpuPct to stats.memUsedMib)))
            }
        } else {
            binding.tvCpuValue.text = getString(R.string.fact_none)
            binding.tvMemValue.text = getString(R.string.fact_none)
            binding.tvMemSub.text = ""
        }

        val history = StatsHistoryStore.readFor(requireContext(), args.dContainer.id)
        // A chart with one sample is a blank band; hide it until there is a line.
        binding.sparkCpu.visibility = if (history.hasCpu) View.VISIBLE else View.GONE
        binding.sparkMem.visibility = if (history.hasMem) View.VISIBLE else View.GONE
        /**
         * A fixed 0-100 axis pinned every real container flat against the
         * bottom edge: a service idling at 0.4% drew a straight line on the
         * baseline under an inch of dead space. Scale to the series peak with
         * headroom, floored so an idle container still reads as flat instead of
         * having its noise amplified to full height.
         */
        binding.sparkCpu.setSeries(history.cpu,
            MaterialColors.getColor(binding.sparkCpu, com.google.android.material.R.attr.colorTertiary),
            maxOf(peakOf(history.cpu) * 1.25f, CPU_MIN_AXIS))
        binding.sparkMem.setSeries(history.mem,
            MaterialColors.getColor(binding.sparkMem, com.google.android.material.R.attr.colorSecondary),
            maxOf(peakOf(history.mem) * 1.25f, MEM_MIN_AXIS))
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
