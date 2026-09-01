package com.dokeraj.androtainer.util

import com.dokeraj.androtainer.models.StackSortField
import com.dokeraj.androtainer.models.StackStateFilter
import com.dokeraj.androtainer.models.StackWithContainers
import java.util.Locale

/**
 * Pure sorting + multi-select filtering for the stack list.
 *
 * Deliberately mirrors [KontainerListOrganizer] rather than generalising with
 * it: the two lists share no field beyond the name, and one shared organiser
 * would be a type parameter plus a selector lambda for every single comparison.
 */
object StackListOrganizer {

    /**
     * Which filter buckets a stack falls into.
     *
     * A stack can satisfy more than one - unhealthy and partial commonly travel
     * together - so filtering asks "does the row match any selected bucket"
     * rather than mapping each row to a single state.
     */
    private fun bucketsOf(item: StackWithContainers): Set<StackStateFilter> {
        val buckets = mutableSetOf<StackStateFilter>()
        if (item.stack == null) buckets += StackStateFilter.UNMANAGED
        if (item.stack != null && !item.stack.isActive) buckets += StackStateFilter.INACTIVE
        if (item.unhealthyCount > 0) buckets += StackStateFilter.UNHEALTHY
        when {
            item.totalCount == 0 -> Unit
            item.runningCount == 0 -> buckets += StackStateFilter.STOPPED
            item.runningCount < item.totalCount -> buckets += StackStateFilter.PARTIAL
            else -> buckets += StackStateFilter.RUNNING
        }
        return buckets
    }

    /** empty [filters] = show all; multiple selections combine with OR */
    fun filter(
        list: List<StackWithContainers>,
        filters: Set<StackStateFilter>,
        searchTerm: String?,
    ): List<StackWithContainers> = list.filter { item ->
        val matchesFilter = filters.isEmpty() || bucketsOf(item).any { it in filters }

        // Substring, same as the container search: compose project names share
        // long prefixes far more often than they share endings.
        val matchesSearch = searchTerm?.let {
            item.name.lowercase(Locale.getDefault()).contains(it)
        } ?: true

        matchesFilter && matchesSearch
    }

    fun sort(
        list: List<StackWithContainers>,
        field: StackSortField,
        ascending: Boolean,
    ): List<StackWithContainers> {
        val byName = compareBy<StackWithContainers> { it.name.lowercase(Locale.getDefault()) }

        val sorted = when (field) {
            StackSortField.NAME -> list.sortedWith(byName)
            StackSortField.CONTAINERS -> list.sortedWith(compareBy<StackWithContainers> {
                it.totalCount
            }.then(byName))
            StackSortField.RUNNING -> list.sortedWith(compareBy<StackWithContainers> {
                it.runningCount
            }.then(byName))
            // Unmanaged compose projects have no deploy timestamp at all; they
            // stay at the end in either direction rather than claiming 1970.
            StackSortField.UPDATED -> return list.sortedWith(
                compareBy<StackWithContainers> { (it.stack?.updateDate ?: 0L) <= 0L }
                    .thenComparator { a, b ->
                        val cmp = (a.stack?.updateDate ?: 0L).compareTo(b.stack?.updateDate ?: 0L)
                        if (ascending) cmp else -cmp
                    }
                    .then(byName))
        }

        return if (ascending) sorted else sorted.reversed()
    }
}
