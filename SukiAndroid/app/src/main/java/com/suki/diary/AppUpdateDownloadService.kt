package com.suki.diary

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

internal object AppUpdateTransfer {
    var state by mutableStateOf<AppUpdateState?>(null)
}

class AppUpdateDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private val source by lazy { AppUpdateSource(applicationContext) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == PAUSE) {
            if (job?.isActive == true) job?.cancel() else if (job == null) stopSelf()
            return START_NOT_STICKY
        }
        if (job != null) return START_NOT_STICKY
        val initial = AppUpdateTransfer.state as? AppUpdateState.Downloading ?: run {
            stopSelf()
            return START_NOT_STICKY
        }
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "应用更新下载", NotificationManager.IMPORTANCE_LOW),
        )
        val offer = initial.offer
        val release = offer.release
        try {
            startForeground(NOTIFICATION_ID, notification(initial))
        } catch (_: RuntimeException) {
            AppUpdateTransfer.state = AppUpdateState.Paused(offer.copy(error = "系统未允许后台下载，请重试。"), initial.percent)
            stopSelf()
            return START_NOT_STICKY
        }
        job = scope.launch {
            try {
                val file = source.download(offer.backend, release) { percent ->
                    val progress = AppUpdateState.Downloading(offer, percent)
                    AppUpdateTransfer.state = progress
                    try {
                        notifications.notify(NOTIFICATION_ID, notification(progress))
                    } catch (_: SecurityException) {
                        // Notification permission may be revoked while the download is running.
                    }
                }
                AppUpdateTransfer.state = AppUpdateState.Ready(release, file)
            } catch (_: CancellationException) {
                AppUpdateTransfer.state = AppUpdateState.Paused(offer.copy(error = null), source.partialPercent(release))
            } catch (error: Exception) {
                AppUpdateTransfer.state = AppUpdateState.Paused(
                    offer.copy(error = error.updateMessage("下载中断，可以重试。")), source.partialPercent(release),
                )
            } finally {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        job?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(progress: AppUpdateState.Downloading): Notification {
        val pause = PendingIntent.getService(
            this, NOTIFICATION_ID, Intent(this, AppUpdateDownloadService::class.java).setAction(PAUSE),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            this, NOTIFICATION_ID, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("正在下载 Suki ${progress.offer.release.versionName}")
            .setContentText("${progress.percent}%")
            .setProgress(100, progress.percent, false)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_media_pause, "暂停", pause)
            .build()
    }

    companion object {
        internal const val PAUSE = "com.suki.diary.PAUSE_APP_UPDATE"
        private const val CHANNEL = "suki_app_update_download"
        private const val NOTIFICATION_ID = 7110
    }
}
