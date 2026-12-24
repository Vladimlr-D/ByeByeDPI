package io.github.romanvht.byedpi.benchmark

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal object BenchmarkReport {
    private const val MANIFEST = "manifest.json"
    private const val CHECKSUMS = "SHA256SUMS.txt"
    private val payloadNames = setOf("scenario.netest", "effective_plan.json", "capabilities.json", "summary.json",
        "test_results.json", "evidence.json", "timeline.jsonl", "performance.csv", "report.html", "comparison.json", "measurements.csv", "device.json")

    fun archive(snapshot: BenchmarkSnapshot, compact: Boolean = false, baseline: BenchmarkSnapshot? = null): ByteArray {
        check(snapshot.terminal)
        val scenario = snapshot.originalScenarioUtf8?.toByteArray() ?: json(redactedScenario(snapshot))
        if (snapshot.originalScenarioUtf8 != null) check(scenario.benchmarkHash() == snapshot.scenarioHash)
        val plan = effectivePlan(snapshot)
        val capabilities = snapshot.capabilitiesJson?.toByteArray() ?: BenchmarkRegistry.export(snapshot.build)
        val facts = snapshot.localFacts()
        val summary = mapOf(
            "schemaVersion" to 1, "runId" to snapshot.runId, "runStatus" to snapshot.state.name.lowercase(),
            "partial" to (snapshot.state != BenchmarkState.COMPLETED || snapshot.results.any { it.status == Verdict.ABORTED }),
            "scenarioHash" to snapshot.scenarioHash, "effectivePlanHash" to plan.benchmarkHash(),
            "capabilitiesHash" to capabilities.benchmarkHash(), "build" to snapshot.build,
            "startedAtUtc" to snapshot.startedAtUtc, "endedAtUtc" to snapshot.endedAtUtc, "contexts" to snapshot.results.mapNotNull { result ->
                result.contextId?.let { id ->
                    mapOf("contextId" to id, "networkType" to "offline", "operatorAlias" to null,
                        "routeId" to "loopback-socks", "strategyId" to "controlled-relative-args", "profileId" to "local-control",
                        "catalogVersion" to null, "verifiedRoute" to (result.status == Verdict.PASS))
                }
            },
            "counts" to snapshot.counts(), "results" to snapshot.results, "metrics" to snapshot.metrics,
            "warnings" to snapshot.warnings + listOfNotNull("REGISTRY_SNAPSHOT_UNAVAILABLE".takeIf { snapshot.capabilitiesJson == null }),
        ) + if (facts.planned > 0) mapOf("localFunctionalObservations" to facts.exported()) else emptyMap()
        val omitTimeline = compact || !snapshot.plan.report.logs
        val files = linkedMapOf(
            "scenario.netest" to scenario, "effective_plan.json" to plan, "capabilities.json" to capabilities,
            "summary.json" to json(summary), "test_results.json" to json(snapshot.results),
            "evidence.json" to json(snapshot.raw), "report.html" to html(snapshot),
        )
        snapshot.device?.let { files["device.json"] = json(mapOf("schemaVersion" to 1, "snapshot" to it)) }
        if (!omitTimeline) files["timeline.jsonl"] = snapshot.events.joinToString("\n", postfix = "\n") {
            benchmarkJson.toJson(it)
        }.toByteArray()
        if (!compact && snapshot.metrics.isNotEmpty()) files["performance.csv"] = performanceCsv(snapshot)
        if (!compact && snapshot.plan.report.rawMeasurements && snapshot.results.any { it.contextId != null }) {
            files["measurements.csv"] = measurementsCsv(snapshot)
        }
        baseline?.let { files["comparison.json"] = json(compare(it, snapshot)) }
        files[MANIFEST] = json(mapOf(
            "schemaVersion" to 1, "runId" to snapshot.runId, "build" to snapshot.build,
            "startedAtUtc" to snapshot.startedAtUtc, "endedAtUtc" to snapshot.endedAtUtc,
            "runStatus" to summary["runStatus"], "partial" to summary["partial"], "compact" to compact,
            "scenarioHash" to snapshot.scenarioHash, "effectivePlanHash" to plan.benchmarkHash(),
            "scenarioRedacted" to (snapshot.originalScenarioUtf8 == null), "scenarioRepresentationHash" to scenario.benchmarkHash(),
            "scenarioIdentity" to if (snapshot.originalScenarioUtf8 == null) "R6_POSITIONAL_ALIAS_V1" else "ORIGINAL_UTF8_V1",
            "deviceSnapshot" to if (snapshot.device != null) "device.json" else "DEVICE_METADATA_UNAVAILABLE",
            "diagnosticSessionId" to snapshot.diagnosticSessionId,
            "files" to files.map { (name, bytes) -> mapOf("path" to name, "sizeBytes" to bytes.size, "sha256" to bytes.benchmarkHash()) },
            "unavailable" to mapOf("measurements.csv" to when {
                files.containsKey("measurements.csv") -> "INCLUDED"
                snapshot.raw.any { it.testId == "resources.catalog-audit.v1" } -> "DIRECT_CATALOG_OBSERVATIONS_IN_EVIDENCE"
                snapshot.results.any { it.contextId != null } -> "OMITTED_LOCAL_LOOPBACK_IN_EVIDENCE"
                else -> "NO_NETWORK_PROBES"
            }, "engine_events.jsonl" to "ATTEMPTS_AND_WORKER_EVIDENCE_RECORDED_SEPARATELY",
                "memory_events.jsonl" to "ISOLATED_ASSERTIONS_IN_EVIDENCE", "exceptions.txt" to "RAW_STACKS_EXCLUDED_FOR_PRIVACY",
                "screenshots" to "SCREENSHOTS_EXCLUDED_FOR_PRIVACY", "timeline.jsonl" to if (omitTimeline) "OMITTED" else "INCLUDED",
                "performance.csv" to if (files.containsKey("performance.csv")) "INCLUDED" else "OMITTED"),
        ))
        files[CHECKSUMS] = files.entries.joinToString("\n", postfix = "\n") { (name, bytes) ->
            "${bytes.benchmarkHash()}  $name"
        }.toByteArray()
        val limit = snapshot.plan.budgets.maxReportBytes
        if (files.values.sumOf { it.size.toLong() } > limit) throw BenchmarkBlocked("REPORT_QUOTA")
        val archive = ByteArrayOutputStream().use { output ->
            ZipOutputStream(output).use { zip ->
                files.forEach { (name, bytes) ->
                    zip.putNextEntry(ZipEntry(name).apply { time = 0L })
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            output.toByteArray()
        }
        if (archive.size > limit) throw BenchmarkBlocked("REPORT_QUOTA")
        check(verify(archive))
        return archive
    }

    private fun redactedScenario(snapshot: BenchmarkSnapshot): BenchmarkScenario {
        val added = snapshot.adaptiveDiagnostics.map(BenchmarkDiagnostic::stepId).toSet()
        return snapshot.plan.copy(steps = snapshot.plan.steps.filterNot { it.id in added })
    }

    private fun effectivePlan(snapshot: BenchmarkSnapshot, includeDiagnostics: Boolean = true): ByteArray {
        val added = snapshot.adaptiveDiagnostics.map(BenchmarkDiagnostic::stepId).toSet()
        return json(mapOf(
            "scenario" to if (includeDiagnostics) snapshot.plan else redactedScenario(snapshot),
            "selectedStepIds" to if (includeDiagnostics) snapshot.selectedStepIds else snapshot.selectedStepIds?.minus(added),
            "adaptiveDiagnostics" to if (includeDiagnostics) snapshot.adaptiveDiagnostics else emptyList<BenchmarkDiagnostic>(),
        ))
    }

    fun compare(before: BenchmarkSnapshot, after: BenchmarkSnapshot): Map<String, Any> {
        val differences = buildList {
            if (before.scenarioHash != after.scenarioHash) add("SCENARIO")
            if (effectivePlan(before, includeDiagnostics = false).benchmarkHash() !=
                effectivePlan(after, includeDiagnostics = false).benchmarkHash()
            ) add("EFFECTIVE_PLAN")
            if (before.build.coreVersion != after.build.coreVersion) add("CORE")
            if (before.build.scoringVersion != after.build.scoringVersion) add("SCORING")
            if (before.build.memoryVersion != after.build.memoryVersion) add("MEMORY")
            if (!before.terminal || !after.terminal) add("ACTIVE_RUN")
        }
        val baseline = before.results.associateBy(BenchmarkResult::stepId)
        val current = after.results.associateBy(BenchmarkResult::stepId)
        val previousEvidence = before.raw.associateBy(BenchmarkEvidence::recordId)
        val currentEvidence = after.raw.associateBy(BenchmarkEvidence::recordId)
        val rows = (baseline.keys + current.keys).map { id ->
            val old = baseline[id]
            val now = current[id]
            val oldEvidence = old?.attempts?.lastOrNull()?.attemptId?.let(previousEvidence::get)
            val newEvidence = now?.attempts?.lastOrNull()?.attemptId?.let(currentEvidence::get)
            fun identity(evidence: BenchmarkEvidence?) = evidence?.metadata?.get("controlId") ?: evidence?.fixture
            val fixtureSame = identity(oldEvidence) == identity(newEvidence)
            val comparable = differences.isEmpty() && old != null && now != null &&
                old.action == now.action && old.actionVersion == now.actionVersion && fixtureSame &&
                old.assertions.map { it.testId to it.testVersion } == now.assertions.map { it.testId to it.testVersion }
            mapOf("stepId" to id, "before" to old?.status, "after" to now?.status, "comparable" to comparable,
                "transition" to if (comparable) "${old?.status}_TO_${now?.status}" else null,
                "reason" to if (comparable) null else when {
                    old == null -> "NEW_STEP"
                    now == null -> "MISSING_STEP"
                    differences.isNotEmpty() -> "DIFFERENT_CONTEXT"
                    else -> "DIFFERENT_OBSERVATIONS"
                })
        }
        return mapOf("baselineRunId" to before.runId, "baselineHash" to json(before).benchmarkHash(),
            "runId" to after.runId, "mismatches" to differences, "results" to rows)
    }

    fun verify(bytes: ByteArray): Boolean = runCatching {
        requireCompleteZip(bytes, BenchmarkRunner.REPORT_HARD_LIMIT)
        val files = linkedMapOf<String, ByteArray>()
        var expanded = 0
        ZipInputStream(bytes.inputStream()).use { source ->
            while (true) {
                val entry = source.nextEntry ?: break
                val name = entry.name
                require(!entry.isDirectory && (name in payloadNames || name == MANIFEST || name == CHECKSUMS))
                require(name !in files)
                val entryBytes = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    expanded += count
                    require(expanded <= BenchmarkRunner.REPORT_HARD_LIMIT)
                    entryBytes.write(buffer, 0, count)
                }
                files[name] = entryBytes.toByteArray()
            }
        }
        fun read(name: String) = files.getValue(name).toString(StandardCharsets.UTF_8)
        val sum = files.filterKeys { it != CHECKSUMS }.map { (name, payload) -> "${payload.benchmarkHash()}  $name" }
        require(read(CHECKSUMS).lineSequence().filter(String::isNotEmpty).toList().sorted() == sum.sorted())
        val manifest = JsonParser.parseString(read(MANIFEST)).asJsonObject
        val directory = manifest.getAsJsonArray("files").map { it.asJsonObject }
        require(directory.size == files.size - 2)
        require(directory.map { it.string("path") }.toSet() == files.keys - setOf(MANIFEST, CHECKSUMS))
        for (row in directory) {
            val actual = files.getValue(row.string("path"))
            require(actual.benchmarkHash() == row.string("sha256") && actual.size == row.get("sizeBytes").asInt)
        }
        val summary = JsonParser.parseString(read("summary.json")).asJsonObject
        val results = JsonParser.parseString(read("test_results.json")).asJsonArray
        val evidence = JsonParser.parseString(read("evidence.json")).asJsonArray
        require(summary.getAsJsonArray("results") == results)
        require(summary.string("effectivePlanHash") == files.getValue("effective_plan.json").benchmarkHash())
        require(summary.string("capabilitiesHash") == files.getValue("capabilities.json").benchmarkHash())
        require(manifest.string("scenarioRepresentationHash") == files.getValue("scenario.netest").benchmarkHash())
        require(summary.string("scenarioHash") == manifest.string("scenarioHash"))
        if (!manifest.flag("scenarioRedacted")) require(summary.string("scenarioHash") == files.getValue("scenario.netest").benchmarkHash())
        val effective = JsonParser.parseString(read("effective_plan.json")).asJsonObject
        val plan = effective.getAsJsonObject("scenario")
        val steps = plan.getAsJsonArray("steps").map { it.asJsonObject.string("id") }
        val origin = BenchmarkScenarioCodec.decode(files.getValue("scenario.netest").inputStream()).scenario
        val adaptive = effective.getAsJsonArray("adaptiveDiagnostics")?.map { it.asJsonObject }.orEmpty()
        require(adaptive.size <= 1 && adaptive.all { it.string("parentStepId") in origin.steps.map(BenchmarkStep::id) })
        require(steps == origin.steps.map(BenchmarkStep::id) + adaptive.map { it.string("stepId") })
        require(results.map { it.asJsonObject.string("stepId") }.sorted() == steps.sorted())
        val counts = summary.getAsJsonObject("counts")
        require(results.size() == counts.get("planned").asInt)
        val refs = evidence.associate { it.asJsonObject.string("recordId") to it.asJsonObject.string("testId") }
        require(refs.size == evidence.size())
        files["timeline.jsonl"]?.let {
            read("timeline.jsonl").lineSequence().filter(String::isNotEmpty).forEachIndexed { index, entry ->
                val event = JsonParser.parseString(entry).asJsonObject
                require(event.get("seq").asInt == index + 1 && event.string("runId") == summary.string("runId"))
            }
        }
        for (verdict in Verdict.entries) require(counts.get(verdict.name).asInt ==
            results.count { it.asJsonObject.string("status") == verdict.name })
        for (item in results) {
            val result = item.asJsonObject
            val assertions = result.getAsJsonArray("assertions")
            if (result.string("status") == Verdict.PASS.name) require(assertions.size() > 0 &&
                assertions.all { it.asJsonObject.string("status") == Verdict.PASS.name })
            if (result.string("status") != Verdict.PASS.name) require(result.string("reasonCode").isNotBlank())
            for (assertion in assertions.map { it.asJsonObject }) {
                val found = assertion.getAsJsonArray("evidence")
                require(found.size() > 0 && found.all {
                    it.asJsonObject.string("path") == "evidence.json" &&
                        refs[it.asJsonObject.string("recordId")] == assertion.string("testId")
                })
                val verdict = assertion.string("status")
                if (verdict == Verdict.PASS.name || verdict == Verdict.FAIL.name) {
                    require((assertion.get("expected") == assertion.get("actual")) == (verdict == Verdict.PASS.name))
                }
            }
        }
        true
    }.getOrDefault(false)

    fun verifyTestArchive(): Observation {
        val imported = sampleReportScenario()
        val step = imported.steps.single()
        val fixedTime = benchmarkUtc(0)
        val report = BenchmarkSnapshot("report-control", BenchmarkState.ABORTED, imported,
            json(imported).benchmarkHash(), BenchmarkBuild("internal-control", null, null, null, null, null, null),
            fixedTime, fixedTime, listOf(step.result(Verdict.SKIPPED, "CONTROL_PARTIAL")))
        val clean = archive(report)
        val changed = clean.take(clean.size / 2).toByteArray()
        val actual = mapOf("valid" to verify(clean), "truncatedAccepted" to verify(changed))
        return Observation("benchmark.report.v1", benchmarkJson.toJsonTree(mapOf("valid" to true, "truncatedAccepted" to false)),
            benchmarkJson.toJsonTree(actual), benchmarkJson.toJsonTree(mapOf("reportHash" to clean.benchmarkHash(),
                "changedHash" to changed.benchmarkHash(), "fixture" to "partial-report-v1")))
    }

    private fun sampleReportScenario() = BenchmarkScenario(1, "report-control", 1, "Report control", "quick", true, false,
        BenchmarkBudgets(60, 0, 0, 1_048_576),
        listOf(BenchmarkStep("step-1", BenchmarkCapability.REPORT.id, 1, JsonObject(), 20, emptyList())),
        BenchmarkOptions(true, false, false, false, false))

    private fun html(snapshot: BenchmarkSnapshot): ByteArray = buildString {
        append("<!doctype html><html lang=\"en\"><meta charset=\"utf-8\"><title>NetEvolve benchmark</title>")
        append("<h1>NetEvolve App Benchmark</h1><p>")
        append(escape(snapshot.state.name))
        append("</p><table><thead><tr><th>Step</th><th>Action</th><th>Result</th><th>Reason</th></tr></thead><tbody>")
        for (row in snapshot.results) {
            append("<tr>")
            for (text in listOf(row.stepId, row.action, row.status.name, row.reasonCode.orEmpty())) {
                append("<td>").append(escape(text)).append("</td>")
            }
            append("</tr>")
        }
        append("</tbody></table>")
        val facts = snapshot.localFacts()
        if (facts.planned > 0) {
            append("<h2>Local functional observations</h2>")
            append("<p>App-owned fixtures only, not verification of an external service. ")
            append("A control PASS means the expected observation was detected, including deliberately damaged or incomplete data.</p>")
            append("<p>Observed: ${facts.observed}/${facts.planned}; successful: ${facts.succeeded}; failed: ${facts.failed}; ")
            append("not measured: ${facts.missing}; invalid: ${facts.invalid}; blocked: ${facts.blocked}. ")
            append("The denominator includes unselected and unobserved checks.</p>")
            append("<table><thead><tr><th>Step</th><th>Local control</th><th>Control verdict</th><th>Observation</th><th>Observed outcome</th><th>Received / expected bytes</th><th>Reason</th></tr></thead><tbody>")
            for (row in facts.rows) {
                val control = listOfNotNull(row.action, row.expectedBytes?.let { "${it / 1024} KiB" }, row.control).joinToString(" · ")
                val bytes = row.expectedBytes?.let { "${row.receivedBytes?.toString() ?: "—"} / $it" } ?: "—"
                val status = when (row.status) {
                    LocalFactStatus.MEASURED_SUCCESS -> "Observed successfully"
                    LocalFactStatus.MEASURED_FAILURE -> "Observed unsuccessfully"
                    LocalFactStatus.NOT_MEASURED -> "Not measured"
                    LocalFactStatus.INVALID -> "Invalid evidence"
                    LocalFactStatus.BLOCKED -> "Blocked"
                }
                append("<tr>")
                for (value in listOf(row.stepId, control, row.controlVerdict?.name ?: "—", status,
                    row.observedOutcome ?: "—", bytes, row.reasonCode.orEmpty())) {
                    append("<td>").append(escape(value)).append("</td>")
                }
                append("</tr>")
            }
            append("</tbody></table>")
        }
        append("</html>")
    }.toByteArray()

    private fun measurementsCsv(snapshot: BenchmarkSnapshot) = buildString {
        appendLine("runId,stepId,attemptId,probeId,contextId,targetId,method,stage,responseCode,latencyMs,timeoutMs,validity,reasonCode,routeId,workerId,timestampUtc,elapsedMs")
        val evidence = snapshot.raw.associateBy(BenchmarkEvidence::recordId)
        for (result in snapshot.results) {
            val context = result.contextId ?: continue
            for (attempt in result.attempts) {
                val record = evidence[attempt.attemptId]?.fixture?.asJsonObject ?: continue
                val event = snapshot.events.lastOrNull { it.attemptId == attempt.attemptId }
                fun field(key: String) = record.get(key)?.takeUnless { it.isJsonNull }?.asString.orEmpty()
                appendLine(listOf(snapshot.runId, result.stepId, attempt.attemptId, "${attempt.attemptId}-probe",
                    context, field("targetId"), field("method"), "SOCKS_HTTP", field("httpStatus"), field("latencyMs"),
                    field("timeoutMs"), field("probeSucceeded"), field("failure"), "loopback-socks", field("workerPid"),
                    event?.timestampUtc, event?.elapsedMs).joinToString(",") { it?.toString().orEmpty() })
            }
        }
    }.toByteArray()

    private fun performanceCsv(snapshot: BenchmarkSnapshot) = buildString {
        appendLine("runId,stepId,contextId,elapsedMs,metricId,value,unit,source,scope,missingReason")
        for (metric in snapshot.metrics) appendLine(listOf(snapshot.runId, "", "", snapshot.events.lastOrNull()?.elapsedMs,
            metric.metricId, metric.value, metric.unit, metric.source, metric.scope, metric.missingReason)
            .joinToString(",") { it?.toString().orEmpty() })
    }.toByteArray()

    private fun escape(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;")

    private fun json(value: Any) = benchmarkJson.toJson(value).toByteArray()
}

internal fun requireCompleteZip(bytes: ByteArray, maxBytes: Int) {
    require(bytes.size in 22..maxBytes)
    val end = bytes.size - 22
    val trailer = java.nio.ByteBuffer.wrap(bytes, end, 22).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    require(trailer.int == 0x06054b50)
    trailer.position(end + 12)
    val directorySize = trailer.int.toLong()
    val directoryOffset = trailer.int.toLong()
    require(directorySize > 0 && directoryOffset > 0 && directorySize + directoryOffset == end.toLong())
    require(trailer.short.toInt() == 0)
}
