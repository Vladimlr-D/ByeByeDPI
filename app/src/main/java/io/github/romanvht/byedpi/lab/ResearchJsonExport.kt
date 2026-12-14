package io.github.romanvht.byedpi.lab

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject

/** Export-time diagnostic only. Counts describe execution records in this snapshot.
 * A strict route receipt witnesses a batch, never an application session.
 */
private fun ResearchReport.functionalEvidenceShadow(): JsonObject {
    val receipts = measurements.mapNotNull { row ->
        if (isManual || row.phase == ResearchPhase.MANUAL || row.probes.isEmpty() ||
            row.expectedResources != plan.resources) null else row.attestedExternalRoute(this)
    }
    val identifiers = receipts.flatMap { listOf(it.task.attemptId) + it.controlIds() }
        .groupingBy { it }.eachCount()
    val unique = receipts.count { proof ->
        (listOf(proof.task.attemptId) + proof.controlIds()).all { identifiers[it] == 1 }
    }
    return JsonObject().apply {
        addProperty("revision", 2)
        addProperty("status", "NOT_MEASURED")
        addProperty("reason", "NO_QUALIFIED_APPLICATION_ADAPTER")
        addProperty("recordedBatches", measurements.size)
        addProperty("uniqueStrictRouteReceipts", unique)
        addProperty("replayedStrictRouteReceipts", receipts.size - unique)
        addProperty("qualifiedApplicationSessions", 0)
    }
}

internal fun exportResearchJson(report: ResearchReport): String {
    val writer = GsonBuilder().serializeNulls().create()
    val json = writer.toJsonTree(report).asJsonObject
    json.remove("memoryEpoch")
    val policy = report.plan.expert ?: ResearchExpert()
    json.add("networkAssessmentPolicy", writer.toJsonTree(policy))
    json.addProperty("adaptiveScoringVersion", ADAPTIVE_SCORING_VERSION)
    json.add("networkAssessments", writer.toJsonTree(report.measurements.map(report::assessment)))
    json.add("pairedDecisions", writer.toJsonTree(report.pairedDecisions()))
    json.add("functionalEvidenceShadow", report.functionalEvidenceShadow())
    json.add("functionalStability", com.google.gson.JsonNull.INSTANCE)
    json.add("throughput", com.google.gson.JsonNull.INSTANCE)
    return writer.toJson(json)
}
