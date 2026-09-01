package com.dokeraj.androtainer.models

/** field to sort the stack list by */
enum class StackSortField {
    NAME,
    CONTAINERS,
    RUNNING,
    UPDATED,
}

/**
 * Multi-select state filters for the stack list; empty selection = show all.
 *
 * These are the same buckets the card badge already reports, so a filter selects
 * exactly what the user can see written on the row - rather than introducing a
 * second, competing vocabulary for the same states.
 */
enum class StackStateFilter {
    RUNNING,
    PARTIAL,
    STOPPED,
    UNHEALTHY,
    INACTIVE,
    UNMANAGED,
}
