package io.github.romanvht.byedpi.lab

/**
 * Sample for the diagnostic journal only; never used for scoring or admission.
 * Preserve all worker/protocol faults when the budget permits. Then prefer distinct
 * resource/outcome groups instead of spending the remainder on identical early HTTP
 * failures. Exported completion ordinals retain their original meaning.
 */
internal fun selectResearchDiagnosticProbes(
    probes: List<ResearchProbe>, limit: Int = 24,
): List<IndexedValue<ResearchProbe>> {
    require(limit in 0..24)
    if (probes.size <= limit) return probes.withIndex().toList()
    if (limit == 0) return emptyList()
    val indexed = probes.withIndex().toList()
    val (protocol, other) = indexed.partition {
        it.value.failure == ProbeFailure.SOCKS || it.value.failure == ProbeFailure.IO
    }
    val chosen = LinkedHashSet<Int>()
    // A rare greeting/connect error must not be hidden by earlier destination errors.
    protocol.take(limit).forEach { chosen.add(it.index) }
    // Preserve representative destination failures AND successes across resources.
    val distinct = other.distinctBy {
        val p = it.value
        DiagnosticSampleKey(p.url, p.category, p.failure, p.pathStage, p.statusCode,
            p.socksReplyCode, p.transportDetail, p.success)
    }
    for (row in distinct) {
        if (chosen.size == limit) break
        chosen.add(row.index)
    }
    // Use remaining capacity for additional observations, prioritizing failed probes.
    for (row in other.sortedBy { it.value.success }) {
        if (chosen.size == limit) break
        chosen.add(row.index)
    }
    return chosen.sorted().map { indexed[it] }
}

private data class DiagnosticSampleKey(
    val resource: String,
    val category: String,
    val failure: ProbeFailure?,
    val stage: ResearchPathStage?,
    val status: Int?,
    val socksReply: Int?,
    val detail: String?,
    val success: Boolean,
)
