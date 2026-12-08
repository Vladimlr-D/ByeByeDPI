package io.github.romanvht.byedpi.benchmark

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.activities.AppBenchmarkActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class BenchmarkForegroundService : Service() {
    private val lifecycle = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var updates: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val benchmark = BenchmarkApp.get(application)
        if (intent?.action == STOP) benchmark.stop()
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.r6_benchmark),
                NotificationManager.IMPORTANCE_LOW))
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION, notification(benchmark.state.value),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        } catch (_: Exception) {
            benchmark.noticeForegroundUnavailable()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!benchmark.state.value.running) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        updates?.cancel()
        updates = lifecycle.launch {
            benchmark.state.collect { state ->
                if (!state.running) stopSelf()
                else manager.notify(NOTIFICATION, notification(state))
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(state: BenchmarkUiState): android.app.Notification {
        val count = state.current
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, AppBenchmarkActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 1, Intent(this, BenchmarkForegroundService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val message = when {
            state.transition == "STOPPING" -> getString(R.string.r6_stopping)
            count?.state == BenchmarkState.PAUSED -> getString(R.string.r6_paused)
            count != null -> getString(R.string.r6_progress_count, count.results.size, count.plan.steps.size)
            else -> getString(R.string.r6_preflight)
        }
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.r6_benchmark)).setContentText(message)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(R.drawable.ic_close, getString(R.string.r6_stop), stop)
            .setProgress(count?.plan?.steps?.size ?: 0, count?.results?.size ?: 0, count == null).build()
    }

    override fun onDestroy() {
        lifecycle.cancel()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "netevolve-benchmark"
        const val NOTIFICATION = 4206
        const val STOP = "io.github.romanvht.byedpi.lab.benchmark.STOP"
    }
}
