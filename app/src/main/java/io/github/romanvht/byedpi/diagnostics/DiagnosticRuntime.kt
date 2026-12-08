package io.github.romanvht.byedpi.diagnostics

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import io.github.romanvht.byedpi.BuildConfig
import io.github.romanvht.byedpi.lab.ADAPTIVE_SCORING_VERSION
import io.github.romanvht.byedpi.lab.KnowledgePackageCodec
import io.github.romanvht.byedpi.lab.RESEARCH_CORE_VERSION
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.services.appStatus
import io.github.romanvht.byedpi.data.AppStatus
import java.io.File

internal object DiagnosticRuntime {
    @Volatile private var sessions: DiagnosticSessions? = null

    fun get(context: Context): DiagnosticSessions = sessions ?: synchronized(this) {
        val app = context.applicationContext
        sessions ?: DiagnosticSessions(File(app.noBackupFilesDir, "diagnostic-sessions-v1"),
            DiagnosticBuild(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE,
                BuildConfig.BENCHMARK_SOURCE_COMMIT.ifBlank { null }, RESEARCH_CORE_VERSION,
                ADAPTIVE_SCORING_VERSION, KnowledgePackageCodec.SCHEMA),
            System::currentTimeMillis, SystemClock::elapsedRealtime, { snapshot(app) }).also { sessions = it }
    }

    fun snapshot(context: Context): DiagnosticSnapshot {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val route = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            manager.activeNetwork?.let(manager::getNetworkCapabilities)
        } else null
        val network = when {
            route == null -> "unknown"
            route.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            route.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            route.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
            route.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
        return DiagnosticSnapshot(network, appStatus.second.name, appStatus.first == AppStatus.Running, TestService.isRunning,
            Build.MODEL, Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS?.firstOrNull())
    }
}
