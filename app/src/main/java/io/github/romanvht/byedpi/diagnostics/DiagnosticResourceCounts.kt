package io.github.romanvht.byedpi.diagnostics

import androidx.annotation.Keep
import io.github.romanvht.byedpi.lab.ResearchProbe
import io.github.romanvht.byedpi.lab.ResearchResource
import io.github.romanvht.byedpi.lab.ProbeFailure

internal const val DIAGNOSTIC_RESOURCE_LIMIT = 128

/** A public asset match, or an anonymous ordinal in the frozen run plan. */
@Keep
internal data class DiagnosticResourceIdentity(val ordinal: Int, val catalogRef: String? = null)

@Keep
internal data class DiagnosticResourceCounts(
    val identity: DiagnosticResourceIdentity,
    val observed: Long = 0,
    val successful: Long = 0,
    val http400: Long = 0,
    val http404: Long = 0,
    val redirects: Long = 0,
    val otherHttp: Long = 0,
    val withoutHttpStatus: Long = 0,
    val socksFailures: Long = 0,
) {
    fun plus(other: DiagnosticResourceCounts): DiagnosticResourceCounts {
        require(identity.ordinal == other.identity.ordinal)
        return DiagnosticResourceCounts(
            // Catalog discovery may finish after the first batch; a later exact
            // public match can attribute that same frozen ordinal.
            identity.copy(catalogRef = when {
                identity.catalogRef == null -> other.identity.catalogRef
                other.identity.catalogRef == null || identity.catalogRef == other.identity.catalogRef -> identity.catalogRef
                else -> null
            }),
            observed + other.observed, successful + other.successful,
            http400 + other.http400, http404 + other.http404, redirects + other.redirects,
            otherHttp + other.otherHttp, withoutHttpStatus + other.withoutHttpStatus,
            socksFailures + other.socksFailures,
        )
    }

    fun sanitized(): DiagnosticResourceCounts? {
        if (identity.ordinal !in 1..DIAGNOSTIC_RESOURCE_LIMIT || observed <= 0 ||
            listOf(successful, http400, http404, redirects, otherHttp, withoutHttpStatus, socksFailures).any { it !in 0..observed } ||
            observed > Int.MAX_VALUE ||
            http400 + http404 + redirects + otherHttp + withoutHttpStatus != observed) return null
        return copy(identity = identity.copy(catalogRef = identity.catalogRef?.takeIf {
            it.matches(Regex("(youtube|telegram|discord|instagram|speedtest|cloudflare)_universal-[1-9][0-9]{0,4}"))
        }))
    }
}

internal fun diagnosticResourceIdentities(
    resources: List<ResearchResource>,
    publicCatalog: Map<ResearchResource, String>,
): Map<ResearchResource, DiagnosticResourceIdentity> = buildMap {
    resources.take(DIAGNOSTIC_RESOURCE_LIMIT).forEachIndexed { index, resource ->
        putIfAbsent(resource, DiagnosticResourceIdentity(index + 1, publicCatalog[resource]))
    }
}

/** All completed probes, not the 24-row detail sample. */
internal fun diagnosticResourceCounts(
    probes: List<ResearchProbe>, identities: Map<ResearchResource, DiagnosticResourceIdentity>,
): List<DiagnosticResourceCounts> =
    probes.groupBy { identities[ResearchResource(it.url, it.category)] }.mapNotNull { (identity, rows) ->
        if (identity == null) return@mapNotNull null
        fun count(predicate: (ResearchProbe) -> Boolean) = rows.count(predicate).toLong()
        DiagnosticResourceCounts(identity, rows.size.toLong(), count { it.success },
            count { it.statusCode == 400 }, count { it.statusCode == 404 },
            count { it.statusCode in 300..399 },
            count { it.statusCode != null && it.statusCode !in 300..399 && it.statusCode != 400 && it.statusCode != 404 },
            count { it.statusCode == null }, count { it.failure == ProbeFailure.SOCKS })
    }.sortedBy { it.identity.ordinal }
