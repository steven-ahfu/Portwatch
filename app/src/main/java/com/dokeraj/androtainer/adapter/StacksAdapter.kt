package com.dokeraj.androtainer.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.dokeraj.androtainer.R
import com.dokeraj.androtainer.databinding.StackCardItemBinding
import com.dokeraj.androtainer.models.StatsSeries
import com.dokeraj.androtainer.util.StatsAggregator
import com.google.android.material.color.MaterialColors
import com.dokeraj.androtainer.models.StackWithContainers
import com.dokeraj.androtainer.util.RelativeTime

class StacksAdapter(
    private val onOpen: (StackWithContainers) -> Unit,
) : ListAdapter<StackWithContainers, StacksAdapter.StackViewHolder>(DIFF) {

    /** Names of stacks with a redeploy in flight. */
    private var busy: Set<String> = emptySet()
    private var history: Map<String, StatsSeries> = emptyMap()
    private var chartsEnabled: Boolean = true

    fun updateHistory(series: Map<String, StatsSeries>, enabled: Boolean) {
        if (series == history && enabled == chartsEnabled) return
        history = series
        chartsEnabled = enabled
        notifyItemRangeChanged(0, itemCount, PAYLOAD_CHART)
    }

    fun setBusy(names: Set<String>) {
        if (names == busy) return
        busy = names
        notifyItemRangeChanged(0, itemCount, PAYLOAD_BUSY)
    }

    class StackViewHolder(val binding: StackCardItemBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        StackViewHolder(StackCardItemBinding.inflate(
            LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(
        holder: StackViewHolder,
        position: Int,
        payloads: MutableList<Any>,
    ) {
        if (payloads.contains(PAYLOAD_BUSY)) bindBusy(holder, getItem(position))
        else if (payloads.contains(PAYLOAD_CHART)) bindChart(holder, getItem(position))
        else super.onBindViewHolder(holder, position, payloads)
    }

    override fun onBindViewHolder(holder: StackViewHolder, position: Int) {
        val item = getItem(position)
        val ctx = holder.itemView.context
        val b = holder.binding

        b.tvStackName.text = item.name

        b.tvStackSummary.text = buildString {
            append(ctx.getString(R.string.stack_summary, item.runningCount, item.totalCount))
            if (item.unhealthyCount > 0) {
                append("  ·  ")
                append(ctx.getString(R.string.stack_unhealthy_count, item.unhealthyCount))
            }
        }

        /*
         * The badge reports state in every case, including the healthy one. It
         * previously only appeared for exceptions (inactive / git / swarm), so a
         * perfectly running stack showed nothing and read as unlabelled.
         */
        val (badgeText, badgeBg, badgeFg) = when {
            item.stack != null && !item.stack.isActive ->
                Triple(R.string.stack_inactive, R.color.status_paused_container,
                    R.color.status_on_paused_container)
            item.totalCount == 0 ->
                Triple(R.string.stack_no_containers, R.color.status_paused_container,
                    R.color.status_on_paused_container)
            item.unhealthyCount > 0 ->
                Triple(R.string.stack_unhealthy, R.color.status_unhealthy_container,
                    R.color.status_on_unhealthy_container)
            item.runningCount == 0 ->
                Triple(R.string.stack_stopped, R.color.status_exited_container,
                    R.color.status_on_exited_container)
            item.runningCount < item.totalCount ->
                Triple(R.string.stack_partial, R.color.status_unhealthy_container,
                    R.color.status_on_unhealthy_container)
            else ->
                Triple(R.string.stack_running, R.color.status_running_container,
                    R.color.status_on_running_container)
        }
        b.tvStackBadge.visibility = View.VISIBLE
        b.tvStackBadge.text = ctx.getString(badgeText)
        b.tvStackBadge.backgroundTintList = ContextCompat.getColorStateList(ctx, badgeBg)
        b.tvStackBadge.setTextColor(ContextCompat.getColor(ctx, badgeFg))

        val railColor = when {
            item.totalCount == 0 -> R.color.status_paused
            item.runningCount == 0 -> R.color.status_exited
            item.unhealthyCount > 0 || item.runningCount < item.totalCount -> R.color.status_unhealthy
            else -> R.color.status_running
        }
        b.vStackRail.backgroundTintList = ContextCompat.getColorStateList(ctx, railColor)

        // Provenance and shape, now that the badge is spent on state.
        val meta = buildList {
            when {
                item.stack == null -> add(ctx.getString(R.string.stack_unmanaged))
                item.stack.isSwarm -> add(ctx.getString(R.string.stack_swarm))
                item.stack.isGitBacked ->
                    add(item.stack.gitBranch?.let { "git · $it" }
                        ?: ctx.getString(R.string.stack_git))
                else -> add(ctx.getString(R.string.stack_compose))
            }
            item.networks.firstOrNull()?.let { add(it) }
            if (item.imageCount > 0) {
                add(ctx.resources.getQuantityString(
                    R.plurals.stack_images, item.imageCount, item.imageCount))
            }
            item.stack?.updateDate?.takeIf { it > 0 }?.let {
                add(ctx.getString(R.string.stack_updated, RelativeTime.short(it)))
            }
        }
        b.tvStackMeta.text = meta.joinToString("  ·  ")
        b.tvStackMeta.visibility = if (meta.isEmpty()) View.GONE else View.VISIBLE

        val ports = item.publishedPorts
        if (ports.isEmpty()) {
            b.tvStackPorts.visibility = View.GONE
        } else {
            b.tvStackPorts.visibility = View.VISIBLE
            val shown = ports.take(5).joinToString("  ·  ") { ":$it" }
            b.tvStackPorts.text =
                if (ports.size > 5) "$shown  +${ports.size - 5}" else shown
        }

        b.cardStack.setOnClickListener { onOpen(item) }
        bindBusy(holder, item)
        bindChart(holder, item)
    }

    private fun bindChart(holder: StackViewHolder, item: StackWithContainers) {
        // Summed across the stack's members, so the chart answers "how busy is
        // this stack" rather than showing one arbitrary container.
        val series = StatsAggregator.aggregate(history, item.containers.map { it.id })
        val show = chartsEnabled && series.hasCpu
        holder.binding.sparkStack.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return

        holder.binding.sparkStack.setBackgroundMode(true)
        // Self-scaling here: a stack total has no meaningful ceiling.
        holder.binding.sparkStack.setSeries(
            series.cpu,
            MaterialColors.getColor(holder.binding.sparkStack,
                androidx.appcompat.R.attr.colorPrimary))
    }

    private fun bindBusy(holder: StackViewHolder, item: StackWithContainers) {
        holder.binding.piStackBusy.visibility =
            if (item.name in busy) View.VISIBLE else View.GONE
    }

    private companion object {
        const val PAYLOAD_BUSY = "payload_busy"
        const val PAYLOAD_CHART = "payload_chart"

        val DIFF = object : DiffUtil.ItemCallback<StackWithContainers>() {
            override fun areItemsTheSame(a: StackWithContainers, b: StackWithContainers) =
                a.name == b.name

            /**
             * Compares what the row actually renders. Ports are folded into a
             * string because lint flags any list == list inside this method
             * (DiffUtilEquals), and a joined signature says the same thing.
             */
            override fun areContentsTheSame(a: StackWithContainers, b: StackWithContainers) =
                a.stack == b.stack &&
                    a.runningCount == b.runningCount &&
                    a.totalCount == b.totalCount &&
                    a.unhealthyCount == b.unhealthyCount &&
                    a.imageCount == b.imageCount &&
                    a.publishedPorts.joinToString(",") == b.publishedPorts.joinToString(",")
        }
    }
}
