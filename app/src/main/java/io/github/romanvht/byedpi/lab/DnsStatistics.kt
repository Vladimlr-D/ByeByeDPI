package io.github.romanvht.byedpi.lab

import java.net.IDN
import kotlin.math.ceil

internal data class DnsStatistics(val p50Ms: Long, val p95Ms: Long) {
    companion object {
        fun from(latencies: List<Long>): DnsStatistics? {
            if (latencies.isEmpty()) return null
            val sorted = latencies.sorted()
            fun percentile(fraction: Double): Long = sorted[ceil(sorted.size * fraction).toInt() - 1]
            return DnsStatistics(percentile(0.50), percentile(0.95))
        }
    }
}

internal fun dnsBenchmarkDomain(input: String): String? {
    val ascii = try {
        IDN.toASCII(input.trim().removeSuffix("."), IDN.USE_STD3_ASCII_RULES)
    } catch (_: IllegalArgumentException) {
        return null
    }
    return ascii.takeIf {
        it.length in 1..253 && '.' in it && it.substringAfterLast('.').any(Char::isLetter)
    }
}
