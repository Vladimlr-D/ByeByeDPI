package io.github.romanvht.byedpi.diagnostics

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import io.github.romanvht.byedpi.BuildConfig
import io.github.romanvht.byedpi.services.NativeWorkerSlot
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class NetEvolveApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ReliabilityRuntime.install(this)
        io.github.romanvht.byedpi.lab.MonitorVisibility.install(this)
    }
}

internal object ReliabilityRuntime {
    private val segment = UUID.randomUUID().toString()
    private val breadcrumbs = AtomicReference<List<EntryBreadcrumb>>(emptyList())
    private val inHandler = AtomicBoolean(false)
    private val io = ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(8),
        { task -> Thread(task, "diagnostic-capsules").apply { isDaemon = true } }, ThreadPoolExecutor.DiscardOldestPolicy())
        .apply { allowCoreThreadTimeOut(true) }
    @Volatile private var app: Application? = null

    fun evidence(context: Context) = CrashEvidence(File(context.noBackupFilesDir, "diagnostic-sessions-v1/crash-capsules"))

    fun install(application: Application) {
        if (app != null) return
        app = application
        val store = evidence(application)
        val build = DiagnosticRuntime.build()
        val role = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) processRole(application.packageName, Application.getProcessName()) else "UNKNOWN"
        io.execute { store.prepare() }
        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                if (error !is OutOfMemoryError && inHandler.compareAndSet(false, true)) {
                    val capsule = CrashCapsule(1, segment, build, segment, Process.myPid(), role,
                        System.currentTimeMillis(), SystemClock.elapsedRealtime(), thread == Looper.getMainLooper().thread,
                        breadcrumbs.get(), error.crashTrace())
                    if (!store.record(capsule)) Log.w("ReliabilityRuntime", "Crash capsule unavailable")
                }
            } catch (_: IOException) {
                Log.w("ReliabilityRuntime", "Crash capsule I/O failed")
            } catch (_: RuntimeException) {
                Log.w("ReliabilityRuntime", "Crash capsule encoding failed")
            } finally {
                previous.uncaughtException(thread, error)
            }
        }
    }

    fun mark(id: String, route: ResearchEntry, stage: EntryMilestone) {
        val context = app ?: return
        val item = EntryBreadcrumb(id, route, stage, SystemClock.elapsedRealtime())
        var old = breadcrumbs.get()
        while (!breadcrumbs.compareAndSet(old, (old + item).takeLast(20))) old = breadcrumbs.get()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            io.execute {
                val latest = breadcrumbs.get().lastOrNull() ?: return@execute
                val bytes = "NE1|${BuildConfig.VERSION_CODE}|$segment|${latest.operationId}|${latest.route.ordinal}|${latest.stage.ordinal}"
                    .toByteArray(Charsets.US_ASCII)
                try {
                    context.getSystemService(ActivityManager::class.java)?.setProcessStateSummary(bytes)
                } catch (_: RuntimeException) {
                    Log.w("ReliabilityRuntime", "OS process summary unavailable")
                }
            }
        }
    }

    fun processRole(packageName: String, process: String?): String = when (process) {
        packageName -> "APP"
        "$packageName:native" -> "ACTIVE_ENGINE"
        "$packageName:test_native" -> "RESEARCH_WORKER"
        "$packageName:benchmark_native" -> "BENCHMARK_WORKER"
        else -> if (NativeWorkerSlot.entries.any { packageName + it.processSuffix == process })
            "POOL_WORKER" else "UNKNOWN"
    }

    fun decodeProcessSummary(value: ByteArray?): Map<String, Any>? {
        if (value == null || value.size !in 1..128) return null
        val fields = value.toString(Charsets.US_ASCII).split('|')
        if (fields.size != 6 || fields[0] != "NE1" || !isCrashId(fields[2]) || !isCrashId(fields[3])) return null
        val version = fields[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
        val route = fields[4].toIntOrNull()?.let { ResearchEntry.entries.getOrNull(it) } ?: return null
        val stage = fields[5].toIntOrNull()?.let { EntryMilestone.entries.getOrNull(it) } ?: return null
        return mapOf("versionCode" to version, "segmentId" to fields[2], "operationId" to fields[3], "route" to route, "stage" to stage)
    }
}
