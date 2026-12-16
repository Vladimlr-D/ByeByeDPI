package io.github.romanvht.byedpi.benchmark

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import io.github.romanvht.byedpi.lab.ResearchDirectConnection
import io.github.romanvht.byedpi.lab.ResearchDirectHttpSample
import io.github.romanvht.byedpi.lab.ResearchProbeClient
import java.io.IOException
import java.net.InetSocketAddress
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicReference

internal suspend fun verifyCatalogAudit(context: Context,
                                        profile: CatalogServiceProfile = CatalogServiceProfile.YOUTUBE_MORPHE): Observation {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) throw BenchmarkBlocked("WORKER_CONTEXT_UNAVAILABLE")
    requireIdleWorkerBenchmark(context)
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: throw BenchmarkBlocked("CATALOG_AUDIT_NETWORK_UNAVAILABLE")
    val network = manager.activeNetwork ?: throw BenchmarkBlocked("CATALOG_AUDIT_NETWORK_UNAVAILABLE")
    val initial = manager.getNetworkCapabilities(network) ?: throw BenchmarkBlocked("CATALOG_AUDIT_NETWORK_UNAVAILABLE")
    fun usable(caps: NetworkCapabilities) = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    if (!usable(initial)) throw BenchmarkBlocked("VPN_OR_RESEARCH_ACTIVE")
    fun routeType(caps: NetworkCapabilities) = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
        else -> "OTHER"
    }
    val type = routeType(initial)
    fun current(): Boolean = runCatching {
        requireIdleWorkerBenchmark(context)
        val caps = manager.getNetworkCapabilities(network)
        manager.activeNetwork == network && caps != null && usable(caps) && routeType(caps) == type
    }.getOrDefault(false)
    val targets = catalogAuditTargets(context.assets.open(profile.asset).bufferedReader().use { it.readText() }, profile)
    val client = ResearchProbeClient(0)
    val result = collectCatalogAudit(targets, ::current) { target, round ->
        val detail = AtomicReference<String?>(null)
        val direct = ResearchDirectConnection { socket, host, port, remainingMs ->
            detail.set("DIRECT_DNS_PENDING")
            val addresses = try { network.getAllByName(host) } catch (error: UnknownHostException) {
                detail.set("DIRECT_DNS_FAILURE")
                throw error
            }
            if (addresses.isEmpty() || addresses.any { !catalogAuditPublicAddress(it) }) {
                detail.set("DIRECT_DNS_NONPUBLIC_OR_EMPTY")
                throw IOException("Rejected address class")
            }
            detail.set("DIRECT_TCP_CONNECT_PENDING")
            network.bindSocket(socket)
            // One address per trial, no hidden extra connection or route fallback.
            socket.connect(InetSocketAddress(addresses.first(), port), remainingMs())
            detail.set(null)
        }
        val sample = AtomicReference<ResearchDirectHttpSample?>(null)
        val observer: ((ResearchDirectHttpSample) -> Unit)? =
            if (catalogResourceContentContract(target) != null) ({ sample.set(it) }) else null
        val probe = client.measureDirectResource(target.resource(), CATALOG_AUDIT_DEADLINE_MS, direct, observer)
        catalogAuditSample(target, round, probe, detail.get(), sample.getAndSet(null))
    }
    return catalogAuditObservation(targets, result, type)
}
