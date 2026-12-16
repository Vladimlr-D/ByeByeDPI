package io.github.romanvht.byedpi.benchmark

import io.github.romanvht.byedpi.lab.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.InetAddress

internal const val CATALOG_AUDIT_PROBE_LIMIT = 64
internal const val CATALOG_AUDIT_DEADLINE_MS = 3000
internal const val CATALOG_AUDIT_PARALLELISM = 4

/** Frozen public diagnostic inputs, not an automatically promoted catalog. */
private val factoryRootHosts = """
youtube.com
www.youtube.com
m.youtube.com
youtu.be
youtubei.googleapis.com
jnn-pa.googleapis.com
signaler-pa.youtube.com
i.ytimg.com
i9.ytimg.com
yt3.ggpht.com
yt3.googleusercontent.com
manifest.googlevideo.com
rr1---sn-4axm-n8vs.googlevideo.com
rr1---sn-gvnuxaxjvh-o8ge.googlevideo.com
rr1---sn-ug5onuxaxjvh-p3ul.googlevideo.com
rr4---sn-q4flrnsl.googlevideo.com
rr1---sn-8ph2xajvh-5xge.googlevideo.com
rr4---sn-jvhnu5g-c35d.googlevideo.com
rr14---sn-n8v7kn7r.googlevideo.com
rr16---sn-axq7sn76.googlevideo.com
rr2---sn-hgn7ynek.googlevideo.com
rr1---sn-xguxaxjvh-gufl.googlevideo.com
yt4.ggpht.com
oauth2.googleapis.com
returnyoutubedislikeapi.com
sponsor.ajay.app
dearrow-thumb.ajay.app
raw.githubusercontent.com
api.aisloplist.com
""".trim().lines()

internal enum class CatalogServiceProfile(val asset: String, val genericCategory: String) {
    YOUTUBE_MORPHE("proxytest_youtube_universal.sites", "youtube_universal"),
    TELEGRAM("proxytest_telegram_universal.sites", "telegram_universal"),
    DISCORD("proxytest_discord_universal.sites", "discord_universal"),
}

private val telegramRootHosts = """
t.me
telegram.me
telegram.dog
telegra.ph
telesco.pe
telegram.org
web.telegram.org
webk.telegram.org
api.telegram.org
cdn.telegram.org
comments.telegram.org
my.telegram.org
core.telegram.org
oauth.telegram.org
pluto.web.telegram.org
venus.web.telegram.org
aurora.web.telegram.org
vesta.web.telegram.org
flora.web.telegram.org
""".trim().lines()
private val discordRootHosts = """
discord.com
discord.gg
discordapp.com
gateway.discord.gg
cdn.discordapp.com
media.discordapp.net
images-ext-1.discordapp.net
images-ext-2.discordapp.net
stable.dl2.discordapp.net
dis.gd
""".trim().lines()

internal data class CatalogAuditTarget(val id: String, val url: String, val category: String, val kind: String,
                                       val profile: CatalogServiceProfile? = null) {
    fun resource() = ResearchResource(url, category)
}

/** The trusted profile selects its own complete, pinned asset. User-entered
 * URLs and service names cannot activate a profile or introduce audit traffic. */
internal fun catalogAuditTargets(assetText: String, profile: CatalogServiceProfile = CatalogServiceProfile.YOUTUBE_MORPHE): List<CatalogAuditTarget> {
    if (profile != CatalogServiceProfile.YOUTUBE_MORPHE) {
        val pinned = when (profile) {
            CatalogServiceProfile.TELEGRAM -> telegramRootHosts
            CatalogServiceProfile.DISCORD -> discordRootHosts
            else -> error("Unsupported profile")
        }
        if (assetText.trimEnd('\r', '\n').lines() != pinned)
            throw BenchmarkBlocked("CATALOG_AUDIT_ASSET_MISMATCH")
        return pinned.mapIndexed { index, host ->
            CatalogAuditTarget("root-" + (index + 1), "https://" + host + "/", profile.genericCategory, "FACTORY_ROOT", profile)
        }
    }
    if (assetText.trimEnd('\r', '\n').lines() != factoryRootHosts)
        throw BenchmarkBlocked("CATALOG_AUDIT_ASSET_MISMATCH")
    val roots = factoryRootHosts.mapIndexed { index, host ->
        val ordinal = index + 1
        val category = when (ordinal) {
            8, 9, 10, 11, 23 -> "images"
            in 12..22 -> "video"
            in 24..27 -> "morphe-extra"
            28, 29 -> "morphe-support"
            else -> "core"
        }
        CatalogAuditTarget("root-" + ordinal, "https://" + host + "/", category, "FACTORY_ROOT", profile)
    }
    return (roots + youtubePublicPathTargets()).also { check(it.size * 2 == CATALOG_AUDIT_PROBE_LIMIT) }
}

internal fun youtubePublicPathTargets(): List<CatalogAuditTarget> {
    val profile = CatalogServiceProfile.YOUTUBE_MORPHE
    return listOf(
        CatalogAuditTarget("candidate-embed", "https://www.youtube.com/embed/M7lc1UVf-VE", "core", "PUBLIC_PATH_SAMPLE", profile),
        CatalogAuditTarget("candidate-thumbnail", "https://i.ytimg.com/vi/M7lc1UVf-VE/hqdefault.jpg", "images", "PUBLIC_PATH_SAMPLE", profile),
        CatalogAuditTarget("candidate-votes", "https://returnyoutubedislikeapi.com/votes?videoId=$CATALOG_RYD_VIDEO_ID", "morphe-extra", "PUBLIC_PATH_SAMPLE", profile)
    )
}

/** Conservative global-unicast guard, not a DNS or route attestation. */
internal fun catalogAuditPublicAddress(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
        address.isSiteLocalAddress || address.isMulticastAddress) return false
    val b = address.address.map { it.toInt() and 255 }
    return when (b.size) {
        4 -> {
            val a = b[0]; val second = b[1]; val third = b[2]
            a in 1..223 && a !in setOf(10, 127) &&
                !(a == 100 && second in 64..127) && !(a == 169 && second == 254) &&
                !(a == 172 && second in 16..31) &&
                !(a == 192 && (second == 168 || second == 0 && third in setOf(0, 2) ||
                    second == 88 && third == 99)) &&
                !(a == 198 && (second in 18..19 || second == 51 && third == 100)) &&
                !(a == 203 && second == 0 && third == 113)
        }
        16 -> b[0] in 0x20..0x3f &&
            !(b[0] == 0x20 && b[1] == 0x01 && (b[2] <= 1 || b[2] == 0x0d && b[3] == 0xb8)) &&
            !(b[0] == 0x20 && b[1] == 0x02) &&
            !(b[0] == 0x3f && b[1] == 0xff)
        else -> false
    }
}

internal data class CatalogAuditSample(
    val targetId: String, val round: Int, val status: Int?, val sampleObserved: Boolean,
    val failure: String?, val stage: String?, val detail: String?, val elapsedMs: Long,
    val httpReadBytes: Int, val executionValid: Boolean,
    val contentCheck: String = "NOT_CHECKED",
    val probeDetail: String? = null,
    val contractId: String? = null,
    val httpOutcome: ResourceHttpOutcome? = null,
)

internal fun catalogAuditSample(target: CatalogAuditTarget, round: Int, probe: ResearchProbe,
                                directDetail: String? = null,
                                httpSample: ResearchDirectHttpSample? = null): CatalogAuditSample {
    val contract = catalogResourceContentContract(target)
    val assessment = assessDirectHttpResource(target.resource(), probe, CATALOG_AUDIT_DEADLINE_MS,
        directDetail, httpSample, contract)
    return CatalogAuditSample(target.id, round, probe.statusCode, assessment.sampleObserved,
        probe.failure?.name, probe.pathStage?.name, directDetail ?: probe.transportDetail,
        probe.elapsedMs, probe.bytes, assessment.executionValid, assessment.contentCheck, probe.transportDetail,
        contract?.id, assessment.outcome)
}

internal fun catalogAuditClassification(rows: List<CatalogAuditSample>): String = when {
    rows.any { !it.executionValid } -> "INVALID_EXECUTION"
    rows.size != 2 || rows.map { it.targetId }.distinct().size != 1 ||
        rows.map { it.round }.toSet() != setOf(1, 2) -> "INCOMPLETE"
    rows.all { it.sampleObserved } -> "REPEATABLE_HTTP_SAMPLE"
    rows.all { it.failure == "HTTP_STATUS" && it.status != null } &&
        rows.map { it.status }.distinct().size == 1 -> "REPEATABLE_HTTP_STATUS_REJECTION"
    rows.none { it.sampleObserved } && rows.map {
        // Timer and socket timeout can race without changing the network phase.
        val detail = if (it.failure == "TIMEOUT" && it.detail in setOf("PROBE_DEADLINE", "SOCKET_TIMEOUT"))
            "TIMEOUT" else it.detail
        Triple(it.failure, it.stage, detail)
    }.distinct().size == 1 ->
        "REPEATABLE_FAILURE"
    else -> "MIXED_OBSERVATIONS"
}

internal data class CatalogAuditCollection(val samples: List<CatalogAuditSample>, val routeChecksPassed: Boolean)

/** One bounded audit. A context change or execution fault stops further waves. */
internal suspend fun collectCatalogAudit(
    targets: List<CatalogAuditTarget>, routeCurrent: () -> Boolean,
    measure: suspend (CatalogAuditTarget, Int) -> CatalogAuditSample,
): CatalogAuditCollection {
    require(targets.isNotEmpty() && targets.size * 2 <= CATALOG_AUDIT_PROBE_LIMIT &&
        targets.map { it.id }.distinct().size == targets.size && targets.map { it.profile }.distinct().size == 1)
    val rows = mutableListOf<CatalogAuditSample>()
    for (round in 1..2) {
        for (wave in targets.chunked(CATALOG_AUDIT_PARALLELISM)) {
            if (!routeCurrent()) return CatalogAuditCollection(rows, false)
            val batch = coroutineScope { wave.map { target -> async {
                measure(target, round).also { check(it.targetId == target.id && it.round == round) }
            } }.awaitAll() }
            rows += batch
            if (!routeCurrent()) return CatalogAuditCollection(rows, false)
            if (batch.any { !it.executionValid }) return CatalogAuditCollection(rows, true)
        }
    }
    return CatalogAuditCollection(rows, routeCurrent())
}

internal fun catalogAuditObservation(targets: List<CatalogAuditTarget>, result: CatalogAuditCollection,
                                     routeType: String): Observation {
    val byTarget = targets.map { target ->
        val samples = result.samples.filter { it.targetId == target.id }
        mapOf("target" to target, "observations" to samples, "classification" to catalogAuditClassification(samples),
            "functionalQualification" to "UNQUALIFIED", "eligibleForStrategyEvidence" to false)
    }
    val expectedPairs = targets.flatMap { target -> (1..2).map { target.id to it } }.toSet()
    val receivedPairs = result.samples.map { it.targetId to it.round }
    val distinctPairs = receivedPairs.toSet()
    val planned = targets.size * 2
    val missingPairs = expectedPairs - distinctPairs
    val unexpectedPairs = distinctPairs - expectedPairs
    val duplicateCount = receivedPairs.size - distinctPairs.size
    val exactCoverage = expectedPairs.size == planned && missingPairs.isEmpty() &&
        unexpectedPairs.isEmpty() && duplicateCount == 0
    val validRows = result.samples.filter { it.executionValid }
    val summary = mapOf(
        "plannedSamples" to planned,
        "receivedSamples" to result.samples.size,
        "validExecutionSamples" to validRows.size,
        "invalidExecutionSamples" to (result.samples.size - validRows.size),
        "missingTargetRounds" to missingPairs.size,
        "unexpectedTargetRounds" to unexpectedPairs.size,
        "duplicateTargetRounds" to duplicateCount,
        "exactCoverage" to exactCoverage,
        "httpStatusObserved" to validRows.count { it.status != null },
        "httpSamplesObserved" to validRows.count { it.sampleObserved },
        "httpOutcomeCounts" to validRows.groupingBy { it.httpOutcome?.name ?: "UNSPECIFIED" }.eachCount(),
        "contentCheckCounts" to validRows.groupingBy { it.contentCheck }.eachCount(),
        "targetClassificationCounts" to targets.groupingBy { target ->
            catalogAuditClassification(result.samples.filter { it.targetId == target.id })
        }.eachCount(),
        "networkFailureAttribution" to "UNDETERMINED",
    )
    val profile = targets.map { it.profile }.distinct().single()
    val expected = mapOf("samples" to planned, "routeChecksPassed" to true,
        "validExecution" to true, "uniqueTargetRounds" to planned, "exactTargetRoundCoverage" to true,
        "eligibleForStrategyEvidence" to false)
    val actual = mapOf("samples" to result.samples.size, "routeChecksPassed" to result.routeChecksPassed,
        "validExecution" to result.samples.all { it.executionValid },
        "uniqueTargetRounds" to distinctPairs.size, "exactTargetRoundCoverage" to exactCoverage,
        "eligibleForStrategyEvidence" to false)
    return Observation("resources.catalog-audit.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
        benchmarkJson.toJsonTree(mapOf("catalogVersion" to if (profile == CatalogServiceProfile.YOUTUBE_MORPHE) YOUTUBE_CATALOG_VERSION else 1,
            "serviceProfile" to (profile?.name ?: "GENERIC"), "auditContractRevision" to 4, "summary" to summary,
            "attribution" to if (profile == CatalogServiceProfile.YOUTUBE_MORPHE)
                mapOf("Return YouTube Dislike" to "https://returnyoutubedislike.com") else emptyMap<String, String>(),
            "targetSetSha256" to benchmarkJson.toJson(targets).toByteArray().benchmarkHash(),
            "networkType" to routeType, "routeChecksPassed" to result.routeChecksPassed,
            "requestContract" to "GET_RANGE_0_2047_NO_REDIRECT_PRODUCTION_PARSER",
            "referenceRouteVerified" to false, "functionalQualification" to "UNQUALIFIED",
            "eligibleForStrategyEvidence" to false, "targets" to byTarget)),
        metadata = mapOf("scope" to "DIRECT_NETWORK_DIAGNOSTIC_ONLY", "workingMemoryWritten" to false,
            "strategyApplied" to false, "networkProbePerformed" to result.samples.isNotEmpty()))
}
