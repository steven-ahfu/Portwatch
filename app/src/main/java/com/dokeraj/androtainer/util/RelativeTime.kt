package com.dokeraj.androtainer.util

import java.util.concurrent.TimeUnit

/**
 * Short "3d ago" style age for a unix timestamp.
 *
 * Deliberately not android.text.format.DateUtils: that produces sentence-length
 * strings ("3 days ago") that do not fit a metadata row alongside three other
 * facts.
 */
object RelativeTime {

    fun short(epochSeconds: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val deltaMs = nowMillis - epochSeconds * 1000
        if (deltaMs < 0) return "now"

        val minutes = TimeUnit.MILLISECONDS.toMinutes(deltaMs)
        if (minutes < 1) return "now"
        if (minutes < 60) return "${minutes}m ago"

        val hours = TimeUnit.MILLISECONDS.toHours(deltaMs)
        if (hours < 24) return "${hours}h ago"

        val days = TimeUnit.MILLISECONDS.toDays(deltaMs)
        if (days < 31) return "${days}d ago"
        if (days < 365) return "${days / 30}mo ago"
        return "${days / 365}y ago"
    }
}
