package com.ahfu.portwatch.adapter

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.navigation.fragment.NavHostFragment.Companion.findNavController
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.ahfu.portwatch.DockerListerFragment
import com.ahfu.portwatch.DockerListerFragmentDirections
import com.ahfu.portwatch.R
import com.ahfu.portwatch.databinding.DockerCardItemBinding
import com.ahfu.portwatch.globalvars.GlobalApp
import com.ahfu.portwatch.models.ContainerActionType
import com.ahfu.portwatch.models.ContainerStateType
import com.ahfu.portwatch.models.HealthState
import com.ahfu.portwatch.models.StatsSeries
import com.ahfu.portwatch.view.SparklineView
import com.google.android.material.color.MaterialColors
import com.ahfu.portwatch.models.Kontainer
import com.ahfu.portwatch.models.KontainerStats
import com.ahfu.portwatch.util.PortFormatter
import com.ahfu.portwatch.util.StatusFormatter
import com.google.android.material.card.MaterialCardView
import com.ahfu.portwatch.viewmodels.DockerListerViewModel
import com.ahfu.portwatch.viewmodels.MainStateEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import java.util.Locale

class DockerContainerAdapter(
    private val baseUrl: String,
    private val jwt: String,
    private val isUsingApiKey: Boolean,
    private val endpointId: Int,
    private val globalApp: GlobalApp,
    private val context: Context,
    /** Null when hosted somewhere other than the container list (e.g. a stack page). */
    private val frag: DockerListerFragment?,
    private val dataViewModel: DockerListerViewModel,
    /** Overrides navigation when the adapter is not hosted by the lister. */
    private val onOpenContainer: ((Kontainer) -> Unit)? = null,
    /** Redundant on a stack page, where every row belongs to the same stack. */
    private val showStackTag: Boolean = true,
) : ListAdapter<Kontainer, DockerContainerAdapter.ContainerViewHolder>(KontainerDiffCallback()) {

    private var statsById: Map<String, KontainerStats> = emptyMap()
    private var alertNames: Set<String> = emptySet()
    private var history: Map<String, StatsSeries> = emptyMap()
    private var chartsEnabled: Boolean = true

    /**
     * Trend data for the background charts.
     *
     * Passed in wholesale rather than read per-bind: the history lives in
     * SharedPreferences as one JSON blob, and deserializing it 70 times per
     * scroll frame would be indefensible.
     */
    fun updateHistory(series: Map<String, StatsSeries>, enabled: Boolean) {
        if (series == history && enabled == chartsEnabled) return
        history = series
        chartsEnabled = enabled
        notifyItemRangeChanged(0, itemCount, PAYLOAD_CHART)
    }

    /** Lowercased names of containers with a threshold alert configured. */
    fun updateAlerts(names: Set<String>) {
        if (names == alertNames) return
        alertNames = names
        notifyItemRangeChanged(0, itemCount, PAYLOAD_ALERTS)
    }

    /** push fresh stats and rebind only the stats line (payload avoids card flicker) */
    fun updateStats(stats: Map<String, KontainerStats>) {
        if (stats == statsById) return
        statsById = stats
        notifyItemRangeChanged(0, itemCount, PAYLOAD_STATS)
    }

    override fun onBindViewHolder(
        holder: ContainerViewHolder,
        position: Int,
        payloads: MutableList<Any>,
    ) {
        if (payloads.contains(PAYLOAD_STATS)) {
            bindStats(holder, getItem(position))
        } else if (payloads.contains(PAYLOAD_ALERTS)) {
            bindAlert(holder, getItem(position))
        } else if (payloads.contains(PAYLOAD_CHART)) {
            bindChart(holder, getItem(position))
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    private fun bindStats(holder: ContainerViewHolder, item: Kontainer) {
        if (item.state != ContainerStateType.RUNNING) {
            holder.cardStatsView.visibility = View.GONE
            return
        }
        holder.cardStatsView.visibility = View.VISIBLE
        val stats = statsById[item.id]
        holder.cardStatsView.text = if (stats != null)
            StatusFormatter.cardStats(stats.cpuPct, stats.memUsedMib)
        else
            StatusFormatter.STATS_PENDING
    }

    /**
     * Ports are bound independently of the stats row on purpose: stats are
     * hidden for anything not running, but a stopped container's port map is
     * still worth seeing when you are working out what it was serving.
     */
    private fun bindChart(holder: ContainerViewHolder, item: Kontainer) {
        val series = history[item.id]?.toHistory()
        val show = chartsEnabled && series != null && series.hasCpu
        holder.chartView.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return

        holder.chartView.setBackgroundMode(true)
        // A fixed 0-100 axis pinned every real container flat against the bottom
        // edge - hosts idle in single-digit CPU, so the trend was drawn but
        // unreadable. Scale to the series peak with headroom instead, floored at
        // CHART_MIN_AXIS so an idle container still reads as flat rather than
        // having its noise amplified to full height.
        fun peak(values: List<Float>) = values.filter { !it.isNaN() }.maxOrNull() ?: 0f

        // CPU and memory share the box on their own axes, in two colours: the
        // pair is what tells you whether a busy container is working or leaking.
        val plots = mutableListOf(
            SparklineView.Series(
                series.cpu,
                MaterialColors.getColor(holder.chartView, androidx.appcompat.R.attr.colorPrimary),
                maxOf(peak(series.cpu) * 1.25f, CHART_MIN_AXIS)))
        if (series.hasMem) {
            plots += SparklineView.Series(
                series.mem,
                MaterialColors.getColor(
                    holder.chartView, com.google.android.material.R.attr.colorSecondary),
                maxOf(peak(series.mem) * 1.25f, CHART_MIN_MEM_AXIS))
        }
        holder.chartView.setSeries(plots)
    }

    private fun bindAlert(holder: ContainerViewHolder, item: Kontainer) {
        val configured = item.name.lowercase(Locale.US) in alertNames
        holder.alertBellView.visibility = if (configured) View.VISIBLE else View.GONE
    }

    private fun bindPorts(holder: ContainerViewHolder, item: Kontainer) {
        val text = PortFormatter.format(item.ports)
        holder.cardPortsView.text = text.orEmpty()
        holder.cardPortsView.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ContainerViewHolder {
        val binding = DockerCardItemBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ContainerViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ContainerViewHolder, position: Int) {
        val currentItem: Kontainer = getItem(position)

        holder.dockerNameView.text = currentItem.name

        bindState(holder, currentItem)

        holder.cardHolderLayout.setOnClickListener {
            dataViewModel.setStateEvent(MainStateEvent.SetNone)
            val open = onOpenContainer
            if (open != null) {
                open(currentItem)
            } else if (frag != null) {
                findNavController(frag).navigate(
                    DockerListerFragmentDirections
                        .actionDockerListerFragmentToDockerContainerDetailsFragment(currentItem))
            }
        }

        val actionInProgress = currentItem.state == ContainerStateType.TRANSITIONING ||
            currentItem.state == ContainerStateType.RESTARTING
        holder.cardHolderLayout.setOnLongClickListener(if (actionInProgress) null else View.OnLongClickListener {
            showContainerActions(holder.cardHolderLayout, currentItem)
            true
        })
        holder.cardHolderLayout.isLongClickable = !actionInProgress

        if (actionInProgress) {
            holder.cardHolderLayout.tooltipText = context.getString(R.string.container_action_in_progress)
        } else {
            holder.cardHolderLayout.tooltipText = null
        }

        bindStats(holder, currentItem)
        bindPorts(holder, currentItem)
        bindAlert(holder, currentItem)
        bindChart(holder, currentItem)
    }

    class ContainerViewHolder(binding: DockerCardItemBinding) : RecyclerView.ViewHolder(binding.root) {
        val dockerNameView: TextView = binding.etDockerName
        val dockerStatusView: TextView = binding.etDockerStatus
        val cardHolderLayout: MaterialCardView = binding.cardHolderLayout
        val stateRailView: View = binding.vStateRail
        val stateChipView: TextView = binding.tvStateChip
        val cardStatsView: TextView = binding.tvCardStats
        val cardPortsView: TextView = binding.tvCardPorts
        val stackTagView: TextView = binding.tvStackTag
        val alertBellView: ImageView = binding.ivAlertBell
        val chartView: SparklineView = binding.sparkCard
        val busyIndicator = binding.liContainerBusy
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun callStartStopContainer(
        containerId: String,
        actionType: ContainerActionType,
    ) {
        val fullUrl = context.getString(R.string.StartStopContainer)
            .replace("{baseUrl}", baseUrl.removeSuffix("/"))
            .replace("{containerId}", containerId)
            .replace("{actionType}", actionType.name.lowercase(Locale.US))
            .replace("{endpointId}", endpointId.toString())

        dataViewModel.setStateEvent(MainStateEvent.StartStopKontejneri(jwt = jwt,
            url = fullUrl,
            isUsingApiKey = isUsingApiKey,
            containerId = containerId,
            containerActionType = actionType))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun callRestartContainer(
        containerId: String,
    ) {
        val fullUrl = context.getString(R.string.RestartContainer)
            .replace("{baseUrl}", baseUrl.removeSuffix("/"))
            .replace("{containerId}", containerId)
            .replace("{endpointId}", endpointId.toString())

        dataViewModel.setStateEvent(MainStateEvent.RestartKontejneri(jwt = jwt,
            url = fullUrl,
            isUsingApiKey = isUsingApiKey,
            containerId = containerId))
    }

    private fun callPauseContainer(containerId: String, isPause: Boolean) {
        val action = if (isPause) "pause" else "unpause"
        val fullUrl = context.getString(R.string.pauseUnpauseContainer)
            .replace("{baseUrl}", baseUrl.removeSuffix("/"))
            .replace("{containerId}", containerId)
            .replace("{pauseAction}", action)
            .replace("{endpointId}", endpointId.toString())

        dataViewModel.setStateEvent(MainStateEvent.PauseKontejneri(
            jwt = jwt,
            url = fullUrl,
            isUsingApiKey = isUsingApiKey,
            containerId = containerId,
            isPause = isPause,
        ))
    }

    private fun showContainerActions(anchor: View, container: Kontainer) {
        val popupContext = ContextThemeWrapper(
            context,
            R.style.ThemeOverlay_Portwatch_PopupMenu,
        )
        val popup = PopupMenu(popupContext, anchor)
        when (container.state) {
            ContainerStateType.RUNNING -> {
                popup.menu.add(0, MENU_START_STOP, 0, R.string.action_stop)
                popup.menu.add(0, MENU_RESTART, 1, R.string.action_restart)
                popup.menu.add(0, MENU_PAUSE, 2, R.string.action_pause)
            }
            ContainerStateType.PAUSED ->
                popup.menu.add(0, MENU_PAUSE, 0, R.string.action_unpause)
            ContainerStateType.EXITED, ContainerStateType.CREATED ->
                popup.menu.add(0, MENU_START_STOP, 0, R.string.action_start)
            else -> Unit
        }
        popup.menu.add(0, MENU_LOGS, 10, R.string.action_open_logs)

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_START_STOP -> callStartStopContainer(
                    container.id,
                    if (container.state == ContainerStateType.RUNNING)
                        ContainerActionType.STOP else ContainerActionType.START,
                )
                MENU_RESTART -> callRestartContainer(container.id)
                MENU_PAUSE -> callPauseContainer(
                    container.id,
                    container.state != ContainerStateType.PAUSED,
                )
                MENU_LOGS -> {
                    // Only reachable from the container list; the stack page
                    // hosts this adapter without a lister destination to route from.
                    frag?.let { f ->
                        findNavController(f).navigate(
                            DockerListerFragmentDirections.actionDockerListerFragmentToDockerLogging(
                                container.id,
                                container.name,
                            ))
                    }
                }
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
        popup.show()
    }

    /**
     * State visuals for one card: the rail color, and an optional chip.
     *
     * A container with no healthcheck gets no chip - the rail already says it
     * is running, and a chip on every single row is noise.
     */
    private data class StateVisual(
        val railColor: Int,
        val chipLabel: String?,
        val chipBackground: Int = 0,
        val chipForeground: Int = 0,
    )

    private fun visualFor(item: Kontainer): StateVisual = when (item.state) {
        ContainerStateType.RUNNING -> when (item.health) {
            HealthState.UNHEALTHY -> StateVisual(R.color.status_unhealthy, "unhealthy",
                R.color.status_unhealthy_container, R.color.status_on_unhealthy_container)
            HealthState.STARTING -> StateVisual(R.color.status_unhealthy, "starting",
                R.color.status_unhealthy_container, R.color.status_on_unhealthy_container)
            HealthState.HEALTHY -> StateVisual(R.color.status_running, "healthy",
                R.color.status_running_container, R.color.status_on_running_container)
            HealthState.NONE -> StateVisual(R.color.status_running, null)
        }
        ContainerStateType.EXITED -> StateVisual(R.color.status_exited,
            StatusFormatter.exitCode(item.status)?.let { "exited $it" } ?: "exited",
            R.color.status_exited_container, R.color.status_on_exited_container)
        ContainerStateType.ERRORED -> StateVisual(R.color.status_exited, "error",
            R.color.status_exited_container, R.color.status_on_exited_container)
        ContainerStateType.CREATED -> StateVisual(R.color.status_created, "created",
            R.color.status_created_container, R.color.status_on_created_container)
        ContainerStateType.PAUSED -> StateVisual(R.color.status_paused, "paused",
            R.color.status_paused_container, R.color.status_on_paused_container)
        ContainerStateType.RESTARTING -> StateVisual(R.color.status_unhealthy, "restarting",
            R.color.status_unhealthy_container, R.color.status_on_unhealthy_container)
        ContainerStateType.TRANSITIONING -> StateVisual(R.color.status_paused, "working",
            R.color.status_paused_container, R.color.status_on_paused_container)
    }

    private fun bindState(holder: ContainerViewHolder, item: Kontainer) {
        val visual = visualFor(item)
        val actionInProgress = item.state == ContainerStateType.TRANSITIONING ||
            item.state == ContainerStateType.RESTARTING

        holder.stateRailView.backgroundTintList =
            ContextCompat.getColorStateList(context, visual.railColor)
        holder.busyIndicator.visibility = if (actionInProgress) View.VISIBLE else View.GONE

        holder.dockerStatusView.text = StatusFormatter.uptimeLine(item.status)

        // Compose project, when the container came from a stack.
        if (item.stackName.isNullOrBlank() || !showStackTag) {
            holder.stackTagView.visibility = View.GONE
        } else {
            holder.stackTagView.visibility = View.VISIBLE
            holder.stackTagView.text = item.stackName
        }

        if (visual.chipLabel == null) {
            holder.stateChipView.visibility = View.GONE
        } else {
            holder.stateChipView.visibility = View.VISIBLE
            holder.stateChipView.text = visual.chipLabel
            holder.stateChipView.backgroundTintList =
                ContextCompat.getColorStateList(context, visual.chipBackground)
            holder.stateChipView.setTextColor(
                ContextCompat.getColor(context, visual.chipForeground))
        }
    }

    fun areItemsInTransitioningState(): Boolean {
        return currentList.any { pCont -> pCont.state == ContainerStateType.TRANSITIONING }
    }

    companion object {
        private const val PAYLOAD_STATS = "payload_stats"
        private const val PAYLOAD_ALERTS = "payload_alerts"
        private const val PAYLOAD_CHART = "payload_chart"

        /**
         * Lowest CPU% the card trend will scale to.
         *
         * Containers on a normal host live at 1-3% CPU, so the axis floor decides
         * whether that range is readable at all: at 10f a 1% container is a tenth
         * of the card height and looks idle. At 3f, 1% fills a third and 2% two
         * thirds, which is the point of the chart. A truly idle container sits at
         * 0.0% and still draws flat, so this does not manufacture activity.
         */
        private const val CHART_MIN_AXIS = 3f

        /** Same idea as [CHART_MIN_AXIS], in MiB. */
        private const val CHART_MIN_MEM_AXIS = 64f
        private const val MENU_START_STOP = 1
        private const val MENU_RESTART = 2
        private const val MENU_PAUSE = 3
        private const val MENU_LOGS = 4
    }
}

class KontainerDiffCallback : DiffUtil.ItemCallback<Kontainer>() {
    override fun areItemsTheSame(oldItem: Kontainer, newItem: Kontainer): Boolean = oldItem.id == newItem.id
    override fun areContentsTheSame(oldItem: Kontainer, newItem: Kontainer): Boolean = oldItem == newItem
}
