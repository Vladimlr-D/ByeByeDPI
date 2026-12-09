package io.github.romanvht.byedpi.benchmark

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import io.github.romanvht.byedpi.data.AppStatus
import io.github.romanvht.byedpi.lab.ResearchWorkerPolicy
import io.github.romanvht.byedpi.lab.WorkerIsolationCertificate
import io.github.romanvht.byedpi.lab.WorkerIsolationStore
import io.github.romanvht.byedpi.lab.productionWorkerLimits
import io.github.romanvht.byedpi.lab.admission
import io.github.romanvht.byedpi.lab.workerRuntimeLimit
import io.github.romanvht.byedpi.services.NativeEngine
import io.github.romanvht.byedpi.services.NativeWorkerPool
import io.github.romanvht.byedpi.services.NativeWorkerUnavailable
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.services.appStatus
import io.github.romanvht.byedpi.services.verifyLocalIsolation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

internal fun requireIdleWorkerBenchmark(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) throw BenchmarkBlocked("WORKER_CONTEXT_UNAVAILABLE")
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: throw BenchmarkBlocked("WORKER_CONTEXT_UNAVAILABLE")
    val vpn = manager.activeNetwork?.let(manager::getNetworkCapabilities)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    if (vpn == true || appStatus.first == AppStatus.Running ||
        TestService.isRunning || NativeEngine.running(context) != null) throw BenchmarkBlocked("VPN_OR_RESEARCH_ACTIVE")
}

internal suspend fun verifyWorkerPool(context: Context, level: Int, manual: Boolean = false): Observation = withContext(Dispatchers.Main.immediate) {
    require(level in if (manual) ResearchWorkerPolicy.levels else ResearchWorkerPolicy.certificationLevels)
    fun checkEnvironment() {
        requireIdleWorkerBenchmark(context)
        if (manual) {
            val decision = ResearchWorkerPolicy(true, level).admission(productionWorkerLimits(context))
            decision.blocker?.let { throw BenchmarkBlocked(it) }
        } else if (workerRuntimeLimit(context) < level) throw BenchmarkBlocked("WORKER_RUNTIME_LIMIT")
    }
    checkEnvironment()
    val store = WorkerIsolationStore(context)
    val qualified = withContext(Dispatchers.IO) { store.availableLevels() }
    if (!manual && ResearchWorkerPolicy.certificationLevels.takeWhile { it < level }.any { it !in qualified }) {
        throw BenchmarkBlocked("WORKER_LOWER_LEVEL_REQUIRED")
    }
    val evidenceId = UUID.randomUUID().toString()
    val started = SystemClock.elapsedRealtime()
    val trial = try {
        NativeWorkerPool.use(context, level) { lease -> lease.verifyLocalIsolation(::checkEnvironment) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (blocked: BenchmarkBlocked) {
        throw blocked
    } catch (unavailable: NativeWorkerUnavailable) {
        if (unavailable.code == "WORKER_POOL_BUSY") throw BenchmarkBlocked(unavailable.code)
        if (!manual) withContext(Dispatchers.IO) {
            store.record(WorkerIsolationCertificate(level, evidenceId, System.currentTimeMillis(), false, unavailable.code))
        }
        throw unavailable
    } catch (failure: Exception) {
        if (!manual) withContext(Dispatchers.IO) {
            store.record(WorkerIsolationCertificate(level, evidenceId, System.currentTimeMillis(), false, "WORKER_TRIAL_FAILED"))
        }
        throw failure
    }
    checkEnvironment()
    val expected = trial.expected
    val actual = trial.actual
    val passed = expected == actual
    if (!manual) withContext(Dispatchers.IO) {
        store.record(WorkerIsolationCertificate(level, evidenceId, System.currentTimeMillis(), passed,
            if (passed) null else "WORKER_ISOLATION_ASSERTION_FAILED"))
    }
    Observation(if (manual) "engine.manual-worker-isolation.v1" else "engine.worker-isolation.v1", benchmarkJson.toJsonTree(expected), benchmarkJson.toJsonTree(actual),
        benchmarkJson.toJsonTree(mapOf("workers" to trial.workers, "elapsedMs" to SystemClock.elapsedRealtime() - started)),
        buildMap {
            put("scope", "ANDROID_LOOPBACK")
            put("externalRouteVerified", false)
            if (manual) put("manual", true) else put("certificateEvidenceId", evidenceId)
        })
}
