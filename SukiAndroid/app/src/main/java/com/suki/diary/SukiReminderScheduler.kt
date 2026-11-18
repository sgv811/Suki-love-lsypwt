package com.suki.diary

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

internal object SukiReminderScheduler {
    private const val ACTION_REMIND = "com.suki.diary.DAILY_REMINDER"
    private const val CHANNEL = "suki_daily_reminder_notice"

    fun update(context: Context, settings: SukiSettings) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, SukiDailyReminderReceiver::class.java).setAction(ACTION_REMIND)
        val pending = PendingIntent.getBroadcast(context, 7101, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (!settings.pushReminder) { alarm.cancel(pending); return }
        val now = ZonedDateTime.now()
        var at = now.withHour(settings.reminderHour).withMinute(settings.reminderMinute).withSecond(0).withNano(0)
        if (!at.isAfter(now)) at = at.plusDays(1)
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), pending)
    }

    fun scheduleNext(context: Context) {
        val prefs = context.getSharedPreferences("sukilog", Context.MODE_PRIVATE)
        update(context, SukiSettings(
            partnerFirst = prefs.getBoolean("partnerFirst", false),
            pushReminder = prefs.getBoolean("pushReminder", false),
            homeShortcut = prefs.getBoolean("homeShortcut", false),
            show24Hours = prefs.getBoolean("show24Hours", true),
            reminderHour = prefs.getInt("reminderHour", 21), reminderMinute = prefs.getInt("reminderMinute", 0),
        ))
    }

    fun show(context: Context) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = android.app.NotificationChannel(
                CHANNEL, "每日记录通知", android.app.NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "安静地提醒你记录今天的心情"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
        val open = Intent(context, MainActivity::class.java).putExtra("openSukiLog", true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(context, 7102, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_suki)
            .setContentTitle("今天的 SukiLog 还没记录")
            .setContentText("记录一下今天的心情吧")
            .setContentIntent(tap).setAutoCancel(true).setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW).build()
        NotificationManagerCompat.from(context).notify(7103, notification)
    }

    internal fun actionRemind() = ACTION_REMIND
}

class SukiDailyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != SukiReminderScheduler.actionRemind()) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as android.app.Application
                val prefs = app.getSharedPreferences("sukilog", Context.MODE_PRIVATE)
                val cloud = CloudDiary(app)
                cloud.select(prefs.getString("mediaUrl", "").orEmpty())
                runCatching { cloud.refreshProfile(); if (cloud.bound) cloud.refreshDay(cloud.today) }
                if (prefs.getBoolean("pushReminder", false) && cloud.profile != null && cloud.bound && cloud.days[cloud.today]?.me == null)
                    SukiReminderScheduler.show(context)
            } finally {
                SukiReminderScheduler.scheduleNext(context)
                pending.finish()
            }
        }
    }
}

class SukiReminderRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED))
            SukiReminderScheduler.scheduleNext(context)
    }
}
