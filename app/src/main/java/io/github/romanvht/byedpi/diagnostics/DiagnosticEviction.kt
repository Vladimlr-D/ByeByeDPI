package io.github.romanvht.byedpi.diagnostics

/**
 * Equivalent to stable sorting by the original three retention priorities.
 * Protect the first and last event, discard routine events first, then old
 * boundaries, then the newest boundary of each kind. Preserve chronological
 * order within every tier. Two linear passes; no comparison sort.
 */
internal fun diagnosticEvictionOrder(events: List<DiagnosticEvent>, boundaryKinds: Set<DiagnosticKind>): List<Int> {
    if (events.size <= 2) return emptyList()
    val newest = mutableMapOf<DiagnosticKind, Int>()
    for (index in events.indices.reversed()) {
        val kind = events[index].kind
        if (kind in boundaryKinds) newest.putIfAbsent(kind, index)
    }
    val ordinary = ArrayList<Int>(events.size - 2)
    val old = ArrayList<Int>()
    val recent = ArrayList<Int>()
    for (index in 1 until events.lastIndex) {
        val kind = events[index].kind
        when {
            kind !in boundaryKinds -> ordinary.add(index)
            newest[kind] != index -> old.add(index)
            else -> recent.add(index)
        }
    }
    ordinary.addAll(old)
    ordinary.addAll(recent)
    return ordinary
}
