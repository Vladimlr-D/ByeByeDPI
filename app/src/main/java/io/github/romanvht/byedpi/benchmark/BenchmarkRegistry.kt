package io.github.romanvht.byedpi.benchmark

import androidx.annotation.Keep
import com.google.gson.JsonObject
import java.io.InputStream

@Keep
internal data class BenchmarkBuild(
    val versionName: String,
    val versionCode: Int?,
    val commit: String?,
    val apkSha256: String?,
    val coreVersion: String?,
    val scoringVersion: String?,
    val memoryVersion: String?,
)

internal enum class EvidenceLevel { FIXTURE, INTEGRATION, LIVE, MANUAL, DEVELOPER }
internal enum class SafetyClass { SANDBOX_ONLY, LIVE_READ_ONLY, RUNTIME_CONSENT, MANUAL, EXTERNAL }

internal sealed class BenchmarkParam {
    abstract val schema: Map<String, Any>
    abstract fun validate(params: JsonObject, key: String)

    data class Choice(val values: List<String>) : BenchmarkParam() {
        override val schema = mapOf("type" to "string", "enum" to values)
        override fun validate(params: JsonObject, key: String) = guard(params.string(key) in values, "PARAMETER_VALUE")
    }

    data class Number(val range: IntRange) : BenchmarkParam() {
        override val schema = mapOf("type" to "integer", "minimum" to range.first, "maximum" to range.last)
        override fun validate(params: JsonObject, key: String) { params.int(key, range) }
    }

    data object Flag : BenchmarkParam() {
        override val schema = mapOf("type" to "boolean")
        override fun validate(params: JsonObject, key: String) { params.flag(key) }
    }
}

internal enum class BenchmarkCapability(
    val id: String,
    val evidenceLevel: EvidenceLevel,
    val safetyClass: SafetyClass,
    val testIds: List<String>,
    val criterionIds: List<String>,
    val params: Map<String, BenchmarkParam> = emptyMap(),
    val reason: String? = null,
    val prerequisites: List<String> = listOf("private-benchmark-store"),
    val timeoutLimit: Int = 60,
) {
    TRANSFER_INTEGRITY("functional.verify_transfer_integrity", EvidenceLevel.FIXTURE, SafetyClass.SANDBOX_ONLY,
        listOf("functional.transfer-integrity.v1"), emptyList(),
        mapOf("size" to BenchmarkParam.Choice(TransferBodySize.entries.map { it.name }),
            "control" to BenchmarkParam.Choice(TransferIntegrityControl.entries.map { it.name })),
        prerequisites = listOf("private-benchmark-store", "local-loopback")),
    IMAGE_READBACK("functional.verify_image_readback", EvidenceLevel.FIXTURE, SafetyClass.SANDBOX_ONLY,
        listOf("functional.image-readback.v1"), emptyList(),
        mapOf("control" to BenchmarkParam.Choice(ImageControl.entries.map { it.name }))),
    TEXT_READBACK("functional.verify_text_readback", EvidenceLevel.FIXTURE, SafetyClass.SANDBOX_ONLY,
        listOf("functional.text-readback.v1"), emptyList(),
        mapOf("control" to BenchmarkParam.Choice(TextControl.entries.map { it.name }))),
    SCORING("scoring.verify_fixture", EvidenceLevel.FIXTURE, SafetyClass.SANDBOX_ONLY,
        listOf("scoring.mixed.v1", "scoring.invalid.v1"), listOf("R6-SCORE-01", "R5-SCORE-FORMULA", "R5-SCORE-VALID"),
        mapOf("fixtureId" to BenchmarkParam.Choice(listOf("scoring-mixed-01", "scoring-invalid-01")))),
    EVIDENCE_GATE("scoring.verify_evidence_gate", EvidenceLevel.FIXTURE, SafetyClass.SANDBOX_ONLY,
        listOf("scoring.evidence-gate.v1"), listOf("R9-004-02", "R8-003-01", "R8-008-01")),
    PAIRED_SCORING("scoring.verify_paired_contract", EvidenceLevel.FIXTURE, SafetyClass.SANDBOX_ONLY,
        listOf("scoring.paired-contract.v1"), listOf("R8-003-05", "R8-003-06", "R8-009-03")),
    EVOLUTION_CONTRACT("evolution.verify_contract", EvidenceLevel.FIXTURE, SafetyClass.SANDBOX_ONLY,
        listOf("evolution.contract.v1"), listOf("R8-012-01", "R8-012-02", "R8-012-03"),
        mapOf("mode" to BenchmarkParam.Choice(EvolutionComparisonMode.entries.map { it.name }))),
    EVOLUTION_EXECUTION("evolution.execute_holdout", EvidenceLevel.FIXTURE, SafetyClass.SANDBOX_ONLY,
        listOf("evolution.research-holdout.v1"), listOf("R8-012-01", "R8-012-02", "R8-012-03"),
        mapOf("mode" to BenchmarkParam.Choice(EvolutionComparisonMode.entries.map { it.name }))),
    EVOLUTION_EXPANDED("evolution.execute_expanded_holdout", EvidenceLevel.FIXTURE, SafetyClass.SANDBOX_ONLY,
        listOf("evolution.research-holdout.v2"), listOf("R8-012-01", "R8-012-02", "R8-012-03"),
        mapOf("mode" to BenchmarkParam.Choice(EvolutionComparisonMode.entries.map { it.name }),
            "stress" to BenchmarkParam.Choice(EvolutionMemoryStress.entries.map { it.name }))),
    WHITELIST("whitelist.verify_fixture", EvidenceLevel.FIXTURE, SafetyClass.SANDBOX_ONLY,
        listOf("whitelist.clear.v1"), listOf("R5-WHITE-FAST"),
        mapOf("fixtureId" to BenchmarkParam.Choice(listOf("whitelist-clear-01")))),
    ISOLATION("benchmark.verify_isolation", EvidenceLevel.INTEGRATION, SafetyClass.SANDBOX_ONLY,
        listOf("benchmark.isolation.v1"), listOf("R6-SANDBOX-01")),
    REPORT("benchmark.verify_report", EvidenceLevel.INTEGRATION, SafetyClass.SANDBOX_ONLY,
        listOf("benchmark.report.v1"), listOf("R6-REPORT-01", "R6-REPORT-03", "R6-REPORT-04")),
    CRASH_CAPSULE("reliability.verify_crash_capsule", EvidenceLevel.INTEGRATION, SafetyClass.SANDBOX_ONLY,
        listOf("reliability.crash-capsule.v1"), listOf("R9-003-01", "R9-005-01")),
    CHECKPOINT("reliability.verify_checkpoint_recovery", EvidenceLevel.INTEGRATION, SafetyClass.SANDBOX_ONLY,
        listOf("reliability.checkpoint-recovery.v1"), listOf("R9-002-02", "R9-005-01")),
    JOURNAL("reliability.verify_journal_recovery", EvidenceLevel.INTEGRATION, SafetyClass.SANDBOX_ONLY,
        listOf("reliability.journal-recovery.v1"), listOf("R9-003-02", "R8-004-13", "R9-005-01")),
    MEMORY("memory.verify_rollback", EvidenceLevel.INTEGRATION, SafetyClass.SANDBOX_ONLY,
        listOf("memory.rollback.v1"), listOf("R6-SANDBOX-02", "R5-MEM-DEDUP", "R5-MEM-ATOMIC")),
    PAIRED_MEMORY("memory.verify_paired_projection", EvidenceLevel.INTEGRATION, SafetyClass.SANDBOX_ONLY,
        listOf("memory.paired-projection.v1"), listOf("R8-008-01", "R8-008-04", "R8-012-03")),
    DNS("dns.verify_statistics", EvidenceLevel.FIXTURE, SafetyClass.SANDBOX_ONLY,
        listOf("dns.statistics.v1"), listOf("R5-DNS-KPI", "R5-DNS-DETAIL")),
    PARSER("engine.verify_parser", EvidenceLevel.FIXTURE, SafetyClass.SANDBOX_ONLY,
        listOf("engine.parser.v1"), listOf("R5-ENGINE-PARSER")),
    RECOVERY("engine.verify_recovery", EvidenceLevel.FIXTURE, SafetyClass.SANDBOX_ONLY,
        listOf("engine.recovery.clear-12.v1", "engine.recovery.single-12.v1",
            "engine.recovery.persistent-12.v1", "engine.recovery.route-loss-12.v1"),
        listOf("R7-001-14", "R7-001-15", "R6-REGRESS-01"),
        mapOf("fixtureId" to BenchmarkParam.Choice(listOf("clear-12", "single-12", "persistent-12", "route-loss-12")))),
    LISTENER("engine.verify_listener", EvidenceLevel.INTEGRATION, SafetyClass.SANDBOX_ONLY,
        listOf("engine.listener.loopback.v1"), listOf("R6-ENGINE-01", "R5-ENGINE-LISTENER"),
        mapOf("profileId" to BenchmarkParam.Choice(listOf("local-control"))),
        prerequisites = listOf("android-dedicated-worker", "vpn-and-research-idle", "local-loopback")),
    WORKER_ISOLATION("engine.verify_worker_isolation", EvidenceLevel.INTEGRATION, SafetyClass.SANDBOX_ONLY,
        listOf("engine.worker-isolation.v1"), listOf("R8-007-01", "R8-007-03", "R8-007-04", "R9-005-01"),
        mapOf("levelId" to BenchmarkParam.Choice(listOf("1", "2", "4", "8"))),
        prerequisites = listOf("android-native-pool", "vpn-and-research-idle", "local-loopback", "previous-bt14-levels"), timeoutLimit = 90),
    MANUAL_WORKER_ISOLATION("engine.verify_manual_worker_isolation", EvidenceLevel.INTEGRATION, SafetyClass.SANDBOX_ONLY,
        listOf("engine.manual-worker-isolation.v1"), listOf("R8-007-01", "R8-007-02", "R8-007-03", "R9-005-01"),
        mapOf("levelId" to BenchmarkParam.Choice((1..8).map(Int::toString))),
        prerequisites = listOf("android-native-pool", "vpn-and-research-idle", "local-loopback"), timeoutLimit = 90),
    LOCAL_NONCE("engine.verify_local_nonce", EvidenceLevel.INTEGRATION, SafetyClass.SANDBOX_ONLY,
        listOf("engine.local-nonce.v1"), listOf("01-A05", "01-A07"),
        mapOf("levelId" to BenchmarkParam.Choice(listOf("1", "8")),
            "profileId" to BenchmarkParam.Choice(LocalNonceBenchmarkProfile.entries.map { it.name })),
        prerequisites = listOf("android-native-pool", "vpn-and-research-idle", "local-loopback"), timeoutLimit = 90),
    RESEARCH_LOOPBACK("engine.verify_research_loopback", EvidenceLevel.INTEGRATION, SafetyClass.SANDBOX_ONLY,
        listOf("engine.research-loopback.v2"), listOf("01-A04", "01-A06", "01-A12"),
        mapOf("mode" to BenchmarkParam.Choice(ResearchLoopbackMode.entries.map { it.name })),
        prerequisites = listOf("android-native-pool", "vpn-and-research-idle", "local-loopback")),
    CATALOG_AUDIT("resources.audit_public_catalog", EvidenceLevel.LIVE, SafetyClass.RUNTIME_CONSENT,
        listOf("resources.catalog-audit.v1"), listOf("01-A12"),
        prerequisites = listOf("explicit-consent", "vpn-and-research-idle", "active-direct-network"),
        timeoutLimit = 120),
    CATALOG_TELEGRAM("resources.audit_telegram_catalog", EvidenceLevel.LIVE, SafetyClass.RUNTIME_CONSENT,
        listOf("resources.catalog-audit.v1"), listOf("01-A12"),
        prerequisites = listOf("explicit-consent", "vpn-and-research-idle", "active-direct-network"),
        timeoutLimit = 120),
    CATALOG_DISCORD("resources.audit_discord_catalog", EvidenceLevel.LIVE, SafetyClass.RUNTIME_CONSENT,
        listOf("resources.catalog-audit.v1"), listOf("01-A12"),
        prerequisites = listOf("explicit-consent", "vpn-and-research-idle", "active-direct-network"),
        timeoutLimit = 120),
    ROUTE("monitor.verify_route", EvidenceLevel.LIVE, SafetyClass.LIVE_READ_ONLY,
        emptyList(), listOf("R5-SCORE-CONTROL"),
        mapOf("profileId" to BenchmarkParam.Choice(listOf("selected-strategy"))), reason = "VERIFIED_ACTIVE_ROUTE_REQUIRED",
        prerequisites = listOf("verified-active-vpn")),
    MONITOR("monitor.collect", EvidenceLevel.LIVE, SafetyClass.LIVE_READ_ONLY,
        emptyList(), listOf("R5-SCORE-MONITOR"),
        mapOf("profileId" to BenchmarkParam.Choice(listOf("selected-strategy")), "durationSeconds" to BenchmarkParam.Number(1..900)),
        reason = "ISOLATED_MONITOR_ADAPTER_UNAVAILABLE", prerequisites = listOf("verified-active-vpn"), timeoutLimit = 3600),
    MORPHE_CALIBRATION("manual.morphe_calibration", EvidenceLevel.MANUAL, SafetyClass.MANUAL,
        listOf(OWNER_PLAYBACK_TEST_ID), emptyList(),
        mapOf("windowSeconds" to BenchmarkParam.Number(240..600)),
        prerequisites = listOf("physical-device", "user-reported-observation"), timeoutLimit = 650),
    MORPHE("manual.morphe_observe", EvidenceLevel.MANUAL, SafetyClass.MANUAL,
        listOf("manual.morphe.user-observation.v1"), listOf("R6-SCORE-02", "R5-SCORE-CONTROL"),
        mapOf("durationSeconds" to BenchmarkParam.Number(1..900), "collectMonitor" to BenchmarkParam.Flag),
        prerequisites = listOf("physical-device", "user-reported-observation", "collectMonitor-true-requires-live-monitor"), timeoutLimit = 3600),
    DOQ("dns.verify_doq", EvidenceLevel.LIVE, SafetyClass.LIVE_READ_ONLY,
        emptyList(), listOf("R5-DNS-TRANSPORT"), reason = "DOQ_TRANSPORT_UNAVAILABLE", prerequisites = listOf("doq-transport"));

    val catalogProfile: CatalogServiceProfile? get() = when (this) {
        CATALOG_AUDIT -> CatalogServiceProfile.YOUTUBE_MORPHE
        CATALOG_TELEGRAM -> CatalogServiceProfile.TELEGRAM
        CATALOG_DISCORD -> CatalogServiceProfile.DISCORD
        else -> null
    }

    val actionVersion = 1
    val supported get() = reason == null
    fun unavailable(value: JsonObject): String? =
        if (this == MORPHE && value.flag("collectMonitor")) "MANUAL_MONITOR_ADAPTER_UNAVAILABLE" else reason

    val probeLimit get() = when (this) {
        LISTENER, TEXT_READBACK, IMAGE_READBACK, TRANSFER_INTEGRITY -> 1
        WORKER_ISOLATION, MANUAL_WORKER_ISOLATION, LOCAL_NONCE -> 16
        RESEARCH_LOOPBACK -> RESEARCH_LOOPBACK_PROBE_LIMIT
        CATALOG_AUDIT -> CATALOG_AUDIT_PROBE_LIMIT
        CATALOG_TELEGRAM -> 38
        CATALOG_DISCORD -> 20
        else -> 0
    }
    val trafficLimit get() = if (this == TRANSFER_INTEGRITY) 32768 else probeLimit * 8192

    fun validate(value: JsonObject, timeout: Int) {
        guard(timeout <= timeoutLimit, "ACTION_TIMEOUT_LIMIT")
        value.keys(*params.keys.toTypedArray())
        params.forEach { (key, parameter) -> parameter.validate(value, key) }
        if (this == EVOLUTION_EXPANDED) {
            val mode = value.string("mode")
            val stress = value.string("stress")
            guard(stress == "CLEAN" || stress == "STALE" && mode == "LEARNED" ||
                stress == "MISLEADING" && mode == "CROSS_NETWORK", "PARAMETER_VALUE")
        }
        if (value.has("durationSeconds")) guard(value.get("durationSeconds").asInt <= timeout, "STEP_DURATION")
    }

    fun exported(): Map<String, Any?> = mapOf(
        "id" to id, "actionVersion" to actionVersion, "supported" to supported, "unavailableReason" to reason,
        "evidenceLevel" to evidenceLevel, "safetyClass" to safetyClass,
        "paramsSchema" to mapOf("type" to "object", "properties" to params.mapValues { it.value.schema },
            "required" to params.keys, "additionalProperties" to false),
        "fixtureIds" to ((params["fixtureId"] as? BenchmarkParam.Choice)?.values ?: emptyList<String>()),
        "testIds" to testIds, "criterionIds" to criterionIds, "prerequisites" to prerequisites,
        "limits" to BenchmarkBudgets(timeoutLimit, probeLimit, trafficLimit, BenchmarkRunner.REPORT_HARD_LIMIT),
    )
}

internal object BenchmarkRegistry {
    const val VERSION = "1.18.0"

    fun find(id: String) = BenchmarkCapability.entries.firstOrNull { it.id == id }

    fun export(build: BenchmarkBuild): ByteArray = benchmarkJson.toJson(mapOf(
        "schemaVersion" to 1, "registryVersion" to VERSION, "build" to build,
        "actions" to BenchmarkCapability.entries.map(BenchmarkCapability::exported),
    )).toByteArray()

    fun builtIn(profile: String, asset: (String) -> InputStream): ImportedBenchmark {
        guard(profile in BenchmarkScenarioCodec.profiles, "PROFILE")
        val smoke = BenchmarkScenarioCodec.decode(asset("01_Fixture_Smoke.netest"))
        val regression = BenchmarkScenarioCodec.decode(asset("02_Core_Regression.netest"))
        val empty = JsonObject()
        fun step(id: String, action: BenchmarkCapability, dependsOn: List<String> = emptyList()) =
            BenchmarkStep(id, action.id, action.actionVersion, empty, 30, dependsOn)
        val offline = smoke.scenario.steps + listOf(
            step("isolation", BenchmarkCapability.ISOLATION),
            step("memory", BenchmarkCapability.MEMORY, listOf("isolation")),
            step("report", BenchmarkCapability.REPORT),
            step("dns", BenchmarkCapability.DNS),
            step("parser", BenchmarkCapability.PARSER),
        )
        val steps = when (profile) {
            "quick", "custom" -> smoke.scenario.steps
            "standard" -> offline
            "full" -> offline + regression.scenario.steps.filter { it.action == BenchmarkCapability.LISTENER.id }
                .map { it.copy(id = "listener", dependsOn = listOf("isolation")) }
            "regression" -> regression.scenario.steps +
                listOf(step("memory", BenchmarkCapability.MEMORY, listOf("T001")), step("parser", BenchmarkCapability.PARSER))
            else -> (1..15).flatMap { cycle -> offline.filter { it.action in setOf(
                BenchmarkCapability.SCORING.id, BenchmarkCapability.WHITELIST.id, BenchmarkCapability.DNS.id,
            ) }.map { it.copy(id = "cycle-$cycle-${it.id}", dependsOn = emptyList()) } }
        }
        val original = smoke.scenario.copy(
            scenarioId = "r6-builtin-$profile-v1", name = profile, profile = profile,
            budgets = BenchmarkBudgets(if (profile == "load") 3600 else 240,
                steps.sumOf { find(it.action)?.probeLimit ?: 0 }, steps.sumOf { find(it.action)?.trafficLimit ?: 0 },
                16 * 1024 * 1024),
            steps = steps,
        )
        return BenchmarkScenarioCodec.decode(benchmarkJson.toJson(original).byteInputStream()).copy(locallyBuilt = true)
    }
}
