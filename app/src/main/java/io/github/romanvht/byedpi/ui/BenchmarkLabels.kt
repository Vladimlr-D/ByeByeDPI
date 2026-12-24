package io.github.romanvht.byedpi.ui

import android.content.Context
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.benchmark.BenchmarkCapability
import io.github.romanvht.byedpi.benchmark.BenchmarkResult
import io.github.romanvht.byedpi.benchmark.BenchmarkStep
import io.github.romanvht.byedpi.benchmark.EvidenceLevel
import io.github.romanvht.byedpi.benchmark.EvolutionComparisonMode

internal fun Context.benchmarkTitle(step: BenchmarkStep?, action: String? = step?.action): String {
    val capability = BenchmarkCapability.entries.firstOrNull { it.id == action }
    val label = when (capability) {
        BenchmarkCapability.MORPHE_CALIBRATION -> R.string.r11_owner_playback_title
        BenchmarkCapability.TRANSFER_INTEGRITY -> when (step?.params?.get("control")?.asString) {
            "COMPLETE" -> R.string.local_transfer_complete
            "TRUNCATED" -> R.string.local_transfer_truncated
            "CORRUPTED" -> R.string.local_transfer_corrupted
            else -> R.string.local_transfer_title
        }
        BenchmarkCapability.IMAGE_READBACK -> when (step?.params?.get("control")?.asString) {
            "MATCH" -> R.string.r11_bt20_match
            "DIFFERENT" -> R.string.r11_bt20_different
            "TRUNCATED" -> R.string.r11_bt20_truncated
            else -> R.string.r11_bt20_image
        }
        BenchmarkCapability.TEXT_READBACK -> when (step?.params?.get("control")?.asString) {
            "MATCH" -> R.string.r11_bt19_match
            "DIFFERENT" -> R.string.r11_bt19_different
            else -> R.string.r11_bt19_text
        }
        BenchmarkCapability.SCORING -> R.string.r10_benchmark_scoring
        BenchmarkCapability.EVIDENCE_GATE -> R.string.r10_benchmark_evidence_gate
        BenchmarkCapability.PAIRED_SCORING -> R.string.r10_benchmark_paired_scoring
        BenchmarkCapability.EVOLUTION_CONTRACT -> R.string.r10_benchmark_evolution_contract
        BenchmarkCapability.EVOLUTION_EXECUTION, BenchmarkCapability.EVOLUTION_EXPANDED -> R.string.r10_benchmark_evolution_execution
        BenchmarkCapability.WHITELIST -> R.string.r10_benchmark_whitelist
        BenchmarkCapability.ISOLATION -> R.string.r10_benchmark_isolation
        BenchmarkCapability.REPORT -> R.string.r10_benchmark_report
        BenchmarkCapability.CRASH_CAPSULE -> R.string.r10_benchmark_crash_capsule
        BenchmarkCapability.CHECKPOINT -> R.string.r10_benchmark_checkpoint
        BenchmarkCapability.JOURNAL -> R.string.r10_benchmark_journal
        BenchmarkCapability.MEMORY -> R.string.r10_benchmark_memory
        BenchmarkCapability.PAIRED_MEMORY -> R.string.r10_benchmark_paired_memory
        BenchmarkCapability.DNS -> R.string.r10_benchmark_dns
        BenchmarkCapability.PARSER -> R.string.r10_benchmark_parser
        BenchmarkCapability.RECOVERY -> R.string.r10_benchmark_recovery
        BenchmarkCapability.LISTENER -> R.string.r10_benchmark_listener
        BenchmarkCapability.WORKER_ISOLATION -> R.string.r10_benchmark_worker_isolation
        BenchmarkCapability.MANUAL_WORKER_ISOLATION -> R.string.r10_benchmark_manual_worker_isolation
        BenchmarkCapability.LOCAL_NONCE -> R.string.r10_bt18_nonce
        BenchmarkCapability.RESEARCH_LOOPBACK -> when (step?.params?.get("mode")?.asString) {
            "ANALYZE" -> R.string.r10_benchmark_research_analyze
            "CREATE" -> R.string.r10_benchmark_research_create
            "IMPROVE" -> R.string.r10_benchmark_research_improve
            else -> R.string.r8_bt04
        }
        BenchmarkCapability.CATALOG_AUDIT -> R.string.r10_catalog_youtube
        BenchmarkCapability.CATALOG_TELEGRAM -> R.string.r10_catalog_telegram
        BenchmarkCapability.CATALOG_DISCORD -> R.string.r10_catalog_discord
        BenchmarkCapability.ROUTE -> R.string.r10_benchmark_route
        BenchmarkCapability.MONITOR -> R.string.r10_benchmark_monitor
        BenchmarkCapability.MORPHE -> R.string.r10_benchmark_morphe
        BenchmarkCapability.DOQ -> R.string.r10_benchmark_doq
        null -> R.string.r10_benchmark_unknown
    }
    return when (capability) {
        BenchmarkCapability.EVOLUTION_CONTRACT, BenchmarkCapability.EVOLUTION_EXECUTION, BenchmarkCapability.EVOLUTION_EXPANDED -> {
            val mode = step?.params?.get("mode")?.takeIf { it.isJsonPrimitive }?.asString
            val variant = when (EvolutionComparisonMode.entries.find { it.name == mode }) {
                EvolutionComparisonMode.VERSION -> R.string.r10_benchmark_version
                EvolutionComparisonMode.LEARNED -> R.string.r10_benchmark_learned
                EvolutionComparisonMode.CROSS_NETWORK -> R.string.r10_benchmark_cross_network
                EvolutionComparisonMode.ABLATION -> R.string.r10_benchmark_ablation
                null -> R.string.r10_benchmark_unknown
            }
            val stress = step?.params?.get("stress")?.takeIf { it.isJsonPrimitive }?.asString
            val suffix = if (capability == BenchmarkCapability.EVOLUTION_EXPANDED && stress != null && stress != "CLEAN") " · $stress" else ""
            getString(label, getString(variant)) + suffix
        }
        BenchmarkCapability.TRANSFER_INTEGRITY -> {
            val size = step?.params?.get("size")?.takeIf { it.isJsonPrimitive }?.asString
            val kib = when (size) { "KIB16" -> 16; "KIB24" -> 24; else -> null }
            if (kib != null) getString(label, kib) else getString(R.string.local_transfer_title)
        }
        BenchmarkCapability.LOCAL_NONCE -> {
            val level = step?.params?.get("levelId")?.takeIf { it.isJsonPrimitive }?.asString
            val profile = step?.params?.get("profileId")?.takeIf { it.isJsonPrimitive }?.asString
            if (level != null && profile != null) getString(R.string.r10_benchmark_worker_count, getString(label), level) + " · $profile" else getString(label)
        }
        BenchmarkCapability.WORKER_ISOLATION, BenchmarkCapability.MANUAL_WORKER_ISOLATION -> {
            val level = step?.params?.get("levelId")?.takeIf { it.isJsonPrimitive }?.asString
            level?.let { getString(R.string.r10_benchmark_worker_count, getString(label), it) } ?: getString(label)
        }
        else -> getString(label)
    }
}

internal fun Context.benchmarkEvidence(result: BenchmarkResult): String {
    val levels = result.assertions.orEmpty().mapNotNull { it.level }.distinct()
    if (levels.isEmpty()) return getString(R.string.r10_benchmark_none)
    val names = levels.joinToString(" / ") { level ->
        val label = when (level) {
            EvidenceLevel.FIXTURE -> R.string.r10_benchmark_fixture_label
            EvidenceLevel.INTEGRATION -> R.string.r10_benchmark_integration_label
            EvidenceLevel.LIVE -> R.string.r10_benchmark_live_label
            EvidenceLevel.MANUAL -> R.string.r10_benchmark_manual_label
            EvidenceLevel.DEVELOPER -> R.string.r10_benchmark_developer_label
        }
        "${getString(label)} (${level.name})"
    }
    return getString(R.string.r10_benchmark_level, names)
}
