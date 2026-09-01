package com.dokeraj.androtainer.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.dokeraj.androtainer.databinding.LoggingCardItemBinding
import com.dokeraj.androtainer.models.LogItem

/**
 * Log lines.
 *
 * A ListAdapter rather than a plain RecyclerView.Adapter: auto-refresh used to
 * construct a brand-new adapter AND layout manager on every poll, replace the
 * whole list, and force-scroll to the bottom. That made the view flash and made
 * it impossible to read anything above the fold while refresh was on. Diffing
 * keeps identical lines untouched so scroll position survives a refresh.
 */
class LoggingAdapter : ListAdapter<LogItem, LoggingAdapter.LoggingViewHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LoggingViewHolder =
        LoggingViewHolder(LoggingCardItemBinding.inflate(
            LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: LoggingViewHolder, position: Int) {
        holder.tvLogLine.text = getItem(position).logLine
    }

    class LoggingViewHolder(val binding: LoggingCardItemBinding) :
        RecyclerView.ViewHolder(binding.root) {
        val tvLogLine: TextView = binding.tvLoggingItem
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<LogItem>() {
            /*
             * Log lines have no id, and duplicates are normal (a service logging
             * the same line twice). Position-independent identity would collapse
             * them, so identity is the line content and diffing is effectively
             * "what was appended".
             */
            override fun areItemsTheSame(a: LogItem, b: LogItem) = a == b

            override fun areContentsTheSame(a: LogItem, b: LogItem) = a.logLine == b.logLine
        }
    }
}
