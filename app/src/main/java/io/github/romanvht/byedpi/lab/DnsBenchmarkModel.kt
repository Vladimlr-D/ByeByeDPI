package io.github.romanvht.byedpi.lab

import java.net.URI
import java.util.UUID

internal enum class DnsAddressFamily { IPV4, IPV6, AUTOMATIC }
internal enum class DnsProviderCategory { GLOBAL, REGIONAL, FILTERING, PRIVATE, CUSTOM }
internal enum class DnsQueryType(val code: Int) { A(1), AAAA(28) }
internal enum class DnsOutcome { ADDRESS, NODATA, NXDOMAIN, RCODE, TIMEOUT, CERTIFICATE, TRANSPORT, MALFORMED }
internal enum class DnsRouteType { WIFI, CELLULAR, ETHERNET, VPN, OTHER }
internal enum class DnsRunStatus { RUNNING, COMPLETED, STOPPED, NETWORK_CHANGED, FAILED }

internal data class DnsEndpoint(
    val id: String,
    val provider: String,
    val transport: DnsTransport,
    val endpoint: String = "",
    val family: DnsAddressFamily = DnsAddressFamily.AUTOMATIC,
    val tlsHostname: String? = null,
    val categories: Set<DnsProviderCategory> = setOf(DnsProviderCategory.GLOBAL),
    val major: Boolean = true,
    val firstAddress: Boolean = true,
) {
    companion object {
        fun custom(transport: DnsTransport, value: String, tlsHostname: String): DnsEndpoint? {
            val text = value.trim()
            val family = if (transport == DnsTransport.DOH) {
                val url = runCatching { URI(text) }.getOrNull()
                if (url?.scheme != "https" || url.host == null || url.userInfo != null || url.fragment != null ||
                    url.port !in -1..65535 || url.port == 0) return null
                DnsAddressFamily.AUTOMATIC
            } else {
                if (transport !in setOf(DnsTransport.UDP, DnsTransport.TCP, DnsTransport.DOT)) return null
                numericDnsFamily(text) ?: return null
            }
            val hostname = tlsHostname.trim().let {
                if (transport == DnsTransport.DOT) dnsBenchmarkDomain(it) ?: return null
                else null
            }
            return DnsEndpoint(
                UUID.randomUUID().toString(), text, transport, text, family, hostname,
                setOf(DnsProviderCategory.CUSTOM), major = false,
            )
        }

        private fun numericDnsFamily(input: String): DnsAddressFamily? {
            if (input.matches(Regex("[0-9.]+")) &&
                input.split('.').let { parts -> parts.size == 4 && parts.all {
                    it.isNotEmpty() && (it.length == 1 || it.first() != '0') && it.toIntOrNull() in 0..255
                } }) return DnsAddressFamily.IPV4
            if (':' in input && input.matches(Regex("[A-Fa-f0-9:]+")) &&
                runCatching { java.net.InetAddress.getByName(input) is java.net.Inet6Address }.getOrDefault(false)) {
                return DnsAddressFamily.IPV6
            }
            return null
        }
    }
}

internal object DnsBenchmarkCatalog {
    private fun plain(
        provider: String, key: String, addresses: List<String>, tls: String?, doh: String?,
        categories: Set<DnsProviderCategory> = setOf(DnsProviderCategory.GLOBAL),
        major: Boolean = true,
    ): List<DnsEndpoint> = buildList {
        val families = mutableSetOf<DnsAddressFamily>()
        for ((index, address) in addresses.withIndex()) {
            val family = if (':' in address) DnsAddressFamily.IPV6 else DnsAddressFamily.IPV4
            val first = families.add(family)
            val transports = listOf(DnsTransport.UDP, DnsTransport.TCP) +
                if (tls != null) listOf(DnsTransport.DOT) else emptyList()
            for (transport in transports) {
                add(DnsEndpoint(
                    "${key}_${transport.name}_$index", provider, transport, address, family,
                    if (transport == DnsTransport.DOT) tls else null, categories, major, first,
                ))
            }
        }
        if (doh != null) add(DnsEndpoint("${key}_DOH", provider, DnsTransport.DOH, doh, categories = categories, major = major))
    }

    val endpoints = listOf(DnsEndpoint("android_system", "Android", DnsTransport.SYSTEM)) +
        plain("Cloudflare", "cloudflare", listOf("1.1.1.1", "1.0.0.1", "2606:4700:4700::1111"),
            "cloudflare-dns.com", "https://cloudflare-dns.com/dns-query") +
        plain("Google", "google", listOf("8.8.8.8", "8.8.4.4", "2001:4860:4860::8888"),
            "dns.google", "https://dns.google/dns-query") +
        plain("Quad9", "quad9", listOf("9.9.9.9", "149.112.112.112", "2620:fe::fe"),
            "dns.quad9.net", "https://dns.quad9.net/dns-query",
            setOf(DnsProviderCategory.GLOBAL, DnsProviderCategory.FILTERING, DnsProviderCategory.PRIVATE)) +
        plain("Quad9 Unfiltered", "quad9_unfiltered", listOf("9.9.9.10"), "dns10.quad9.net", null) +
        plain("Mullvad", "mullvad", listOf("194.242.2.2"), "dns.mullvad.net", null,
            setOf(DnsProviderCategory.PRIVATE), major = false) +
        plain("NextDNS", "nextdns", listOf("45.90.28.0"), "dns.nextdns.io", null,
            setOf(DnsProviderCategory.PRIVATE), major = false) +
        plain("AdGuard", "adguard", listOf("94.140.14.14", "94.140.15.15", "2a10:50c0::ad1:ff"),
            "dns.adguard-dns.com", "https://dns.adguard-dns.com/dns-query", setOf(DnsProviderCategory.FILTERING)) +
        plain("Yandex", "yandex", listOf("77.88.8.8", "77.88.8.1"), null, null,
            setOf(DnsProviderCategory.REGIONAL), major = false)

    val quick = endpoints.filter { it.id in setOf("cloudflare_UDP_0", "google_UDP_0", "quad9_UDP_0") }.map { it.id }

    private val researchIds = setOf("cloudflare_DOT_0", "google_DOT_0", "quad9_unfiltered_DOT_0", "mullvad_DOT_0", "nextdns_DOT_0")
    val researchCategories = setOf(DnsProviderCategory.GLOBAL, DnsProviderCategory.PRIVATE, DnsProviderCategory.REGIONAL)

    fun research(domains: List<String>) = DnsBenchmarkConfig(
        endpoints.filter { it.id in researchIds }, domains, listOf(DnsQueryType.A), 20, 3000, 1, 2,
    )
}

internal data class DnsBenchmarkConfig(
    val endpoints: List<DnsEndpoint>,
    val domains: List<String>,
    val types: List<DnsQueryType>,
    val repeats: Int,
    val timeoutMs: Int,
    val parallelism: Int,
    val warmups: Int,
) {
    val plannedMain: Long get() = combinations * repeats
    val plannedWarmup: Long get() = combinations * warmups
    private val combinations: Long get() = endpoints.size.toLong() * domains.size * types.size

    val valid: Boolean get() = endpoints.isNotEmpty() && domains.isNotEmpty() && types.isNotEmpty() &&
        repeats in 1..50 && timeoutMs in 300..15_000 && parallelism in 1..24 && warmups in 0..10 &&
        (plannedMain + plannedWarmup) <= MAX_QUERIES &&
        endpoints.none { it.transport == DnsTransport.DOQ }

    fun queries(warmup: Boolean): Sequence<DnsProbeTask> = sequence {
        val count = if (warmup) warmups else repeats
        for (attempt in 1..count) {
            for (type in types) {
                for (domain in domains) for (endpoint in endpoints) {
                    yield(DnsProbeTask(endpoint, domain, type, attempt, warmup))
                }
            }
        }
    }

    companion object {
        const val MAX_QUERIES = 50_000
    }
}

internal data class DnsProbeTask(
    val endpoint: DnsEndpoint,
    val domain: String,
    val type: DnsQueryType,
    val attempt: Int,
    val warmup: Boolean,
)

internal data class DnsObservation(
    val endpointId: String,
    val domain: String,
    val type: DnsQueryType,
    val attempt: Int,
    val warmup: Boolean,
    val outcome: DnsOutcome,
    val elapsedMs: Long,
    val rcode: Int? = null,
    val detail: String? = null,
)

internal data class DnsRoute(
    val transport: DnsRouteType,
    val carrier: String?,
    val appMode: String?,
)

internal data class DnsBenchmarkRun(
    val timestamp: Long,
    val route: DnsRoute,
    val config: DnsBenchmarkConfig,
    val observations: List<DnsObservation> = emptyList(),
    val status: DnsRunStatus = DnsRunStatus.RUNNING,
)

@androidx.annotation.Keep
internal data class DnsRunEvidence(val startedAtMs: Long, val execution: DnsRunStatus, val sampled: Int,
    val capturedAtMs: Long, val terminalSaved: Boolean?) {
    companion object {
        @Volatile var current: DnsRunEvidence? = null
            private set

        fun capture(run: DnsBenchmarkRun, terminalSaved: Boolean? = null) {
            current = DnsRunEvidence(run.timestamp, run.status, run.observations.count { !it.warmup },
                System.currentTimeMillis(), terminalSaved)
        }
    }
}

internal data class DnsSummary(
    val measurements: List<DnsObservation>,
) {
    val addresses = measurements.filter { it.outcome == DnsOutcome.ADDRESS }
    val protocolResponses = measurements.count {
        it.outcome in setOf(DnsOutcome.ADDRESS, DnsOutcome.NODATA, DnsOutcome.NXDOMAIN, DnsOutcome.RCODE)
    }
    val latency = DnsStatistics.from(addresses.map { it.elapsedMs })
    val reliability: Double? get() = measurements.takeUnless { it.isEmpty() }?.let {
        addresses.size.toDouble() / it.size
    }

    companion object {
        fun measured(observations: List<DnsObservation>): DnsSummary = DnsSummary(observations.filterNot { it.warmup })
    }
}

internal fun DnsBenchmarkRun.toCsv(): String = buildString {
    fun csv(value: Any?): String {
        val content = value?.toString().orEmpty()
        return if (content.any { ch -> ch in ",\"\r\n" }) "\""+content.replace("\"", "\"\"")+"\"" else content
    }
    appendLine("started_at_ms,route,carrier,resolver,provider,endpoint,address_family,transport,domain,query_type,attempt,warmup,outcome,latency_ms,rcode,detail")
    val endpointMap = config.endpoints.associateBy { it.id }
    for (sample in observations) {
        val endpoint = endpointMap.getValue(sample.endpointId)
        appendLine(listOf(timestamp, route.transport, route.carrier, endpoint.id, endpoint.provider, endpoint.endpoint,
            endpoint.family, endpoint.transport, sample.domain, sample.type, sample.attempt, sample.warmup,
            sample.outcome, sample.elapsedMs, sample.rcode, sample.detail).joinToString(",") { csv(it) })
    }
}
