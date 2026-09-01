package com.dokeraj.androtainer.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.dokeraj.androtainer.R
import com.dokeraj.androtainer.databinding.AlertCardItemBinding
import com.dokeraj.androtainer.models.ContainerThreshold

class AlertsAdapter(
    private val onEdit: (ContainerThreshold) -> Unit,
    private val onRemove: (ContainerThreshold) -> Unit,
) : ListAdapter<ContainerThreshold, AlertsAdapter.AlertViewHolder>(DIFF) {

    class AlertViewHolder(val binding: AlertCardItemBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AlertViewHolder =
        AlertViewHolder(AlertCardItemBinding.inflate(
            LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: AlertViewHolder, position: Int) {
        val item = getItem(position)
        val ctx = holder.itemView.context

        holder.binding.tvAlertName.text = item.containerName

        // Only name the limits that are actually set - a blank field means "no
        // alert on this metric", not zero.
        val parts = buildList {
            item.cpuPct?.let { add(ctx.getString(R.string.alerts_cpu_summary, it)) }
            item.memMib?.let { add(ctx.getString(R.string.alerts_mem_summary, it)) }
        }
        holder.binding.tvAlertSummary.text = parts.joinToString("  ·  ")

        holder.binding.btnAlertEdit.setOnClickListener { onEdit(item) }
        holder.binding.btnAlertRemove.setOnClickListener { onRemove(item) }
        holder.binding.cardAlert.setOnClickListener { onEdit(item) }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<ContainerThreshold>() {
            override fun areItemsTheSame(a: ContainerThreshold, b: ContainerThreshold) =
                a.containerName == b.containerName

            override fun areContentsTheSame(a: ContainerThreshold, b: ContainerThreshold) = a == b
        }
    }
}
