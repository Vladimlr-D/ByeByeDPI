package io.github.romanvht.byedpi.diagnostics

import android.os.Process
import android.os.SystemClock
import android.os.Trace
import androidx.test.platform.app.InstrumentationRegistry
import io.github.romanvht.byedpi.lab.ResearchSocketExecutor
import io.github.romanvht.byedpi.lab.ResearchSocketResult
import io.github.romanvht.byedpi.lab.ResearchSocketTiming
import io.github.romanvht.byedpi.lab.ResearchSocketTrace
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.coroutines.CoroutineContext

/** Android-only fixture: creates no connection and does not start the lab. */
class TimerZipTraceDeviceTest {
    private fun pool(name: String) = ScheduledThreadPoolExecutor(1) { task ->
        Thread(task, name).apply { isDaemon = true }
    }.apply {
        removeOnCancelPolicy = true
        prestartCoreThread()
    }

    private fun marker(name: String) {
        Trace.beginSection(name)
        Trace.endSection()
    }

    private suspend fun sample(mode: String): ResearchSocketTiming = kotlinx.coroutines.coroutineScope {
        val primary = pool("NEJoinMain")
        val backup = pool("NEJoinBackup")
        val control = pool("NEJoinControl")
        val callerDispatcher = pool("NEJoinCaller")
        val releaseTimers = CountDownLatch(1)
        val armed = CountDownLatch(2)
        val finishWork = CountDownLatch(1)
        val executor = ResearchSocketExecutor(1, timer = primary, watchdog = backup)
        try {
            if (mode == "late") {
                val hold = Runnable { armed.countDown(); releaseTimers.await(5_000, MILLISECONDS) }
                primary.execute(hold)
                backup.execute(hold)
                check(armed.await(3_000, MILLISECONDS))
            }
            val trace = ResearchSocketTrace(SystemClock::elapsedRealtime,
                schedulerProcessId = Process.myPid(), schedulerThreadId = {
                    marker("NEJoin_" + mode + "_" + Thread.currentThread().name)
                    Process.myTid()
                })
            val delivery = object : CoroutineDispatcher() {
                override fun dispatch(context: CoroutineContext, block: Runnable) {
                    callerDispatcher.schedule(block, if (mode == "caller") 800 else 0, MILLISECONDS)
                }
            }
            val result = async(delivery, start = CoroutineStart.UNDISPATCHED) {
                val value = executor.execute(400, trace) {
                    check(finishWork.await(3_000, MILLISECONDS))
                }
                check(value === ResearchSocketResult.Deadline)
                checkNotNull(trace.resumed())
            }
            if (mode == "late") control.schedule({ releaseTimers.countDown() }, 1_100, MILLISECONDS)
            control.schedule({ finishWork.countDown() }, if (mode == "late") 1_350 else 610, MILLISECONDS)
            withTimeout(5_000) { result.await() }
        } finally {
            releaseTimers.countDown()
            finishWork.countDown()
            listOf(primary, backup, control, callerDispatcher).forEach { it.shutdownNow() }
        }
    }

    @Test fun appZipTimerMarksMatchSystemTrace() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val runtime = DiagnosticRuntime.get(ctx)
        val runId = UUID.randomUUID().toString()
        val session = runtime.begin(DiagnosticOrigin.RESEARCH, runId)
        marker("NEJoin_start")
        for (mode in listOf("normal", "late", "caller")) {
            val timing = sample(mode)
            val wait = checkNotNull(timing.callerResumedMs) - checkNotNull(timing.deliveryStartedMs)
            val primary = checkNotNull(timing.primaryDeadline)
            val backup = checkNotNull(timing.backupDeadline)
            check(checkNotNull(timing.schedulerAnchor).processId == Process.myPid())
            check(checkNotNull(primary.callbackThreadId) != checkNotNull(backup.callbackThreadId))
            val p = checkNotNull(primary.nanoElapsedMs) - primary.requestedDelayMs
            val b = checkNotNull(backup.nanoElapsedMs) - backup.requestedDelayMs
            when (mode) {
                "late" -> check(p >= 550 && b >= 450 && wait < 250)
                "caller" -> check(p < 250 && b < 250 && wait >= 790)
                else -> check(p < 250 && b < 250 && wait < 250)
            }
            check(runtime.append(session.sessionId, DiagnosticCategory.ENGINE, DiagnosticKind.TERMINAL,
                DiagnosticDetails(runId = runId, reason = "FIXTURE_${mode.uppercase(java.util.Locale.ROOT)}", pid = Process.myPid(),
                    probes = listOf(DiagnosticProbe(UUID.randomUUID().toString(), "CONTEXT",
                        null, timing.callerResumedMs, null, "INVALID",
                        transportDetail = "PROBE_EXECUTION_DEADLINE_OVERRUN", executionTiming = timing)))))
        }
        checkNotNull(runtime.close(session.sessionId))
        File(ctx.filesDir, "local-timer-join.zip").outputStream().use {
            FullDiagnostics.write(ctx, it, runId = runId)
        }
        marker("NEJoin_end")
        val arm = File(ctx.filesDir, TimerFaultTraceCapture.ARM_FILE)
        check(arm.isFile)
        val signal = File(ctx.filesDir, TimerFaultTraceCapture.SIGNAL_FILE)
        check(!signal.exists())
        TimerFaultTraceCapture.onRecorded(ctx, DiagnosticKind.BATCH, "PROBE_EXECUTION_DEADLINE_OVERRUN")
        TimerFaultTraceCapture.onRecorded(ctx, DiagnosticKind.TERMINAL, "PROBE_DEADLINE")
        check(arm.isFile && !signal.exists())
        TimerFaultTraceCapture.onRecorded(ctx, DiagnosticKind.TERMINAL, "PROBE_EXECUTION_DEADLINE_OVERRUN")
        check(!arm.exists() && signal.isFile)
        TimerFaultTraceCapture.onRecorded(ctx, DiagnosticKind.TERMINAL, "PROBE_EXECUTION_DEADLINE_OVERRUN")
    }
}
