package com.suki.diary

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

internal object SukiReminderScheduler {
    private const val TAG = "SukiReminder"
    private const val ACTION_REMIND = "com.suki.diary.DAILY_REMINDER"
    private const val CHANNEL = "suki_daily_reminder_notice"
    private const val NOTIFICATION_ID = 7103
    private const val TRIGGER_AT = "triggerAt"
    private const val CHECK_IN_SCHEDULE = "checkInReminderSchedule"
    private const val NEXT_TRIGGER = "nextReminderTriggerAt"
    private const val LAST_DELIVERED = "lastReminderDeliveredAt"

    fun ensureScheduled(context: Context) {
        if (prefs(context).getBoolean("pushReminder", false) && !deliverDueToday(context)) scheduleNext(context)
    }

    fun scheduleNext(context: Context) = schedule(context, deliverCurrentMinute = true)

    fun updateCheckInSchedule(context: Context, settings: TimelineSettings?) {
        val prefs = prefs(context)
        val schedule = settings?.let {
            listOf(it.zone.id, it.mode.name, it.pending?.name.orEmpty(), it.effectiveAt?.toString().orEmpty())
                .joinToString("|")
        }
        if (schedule == prefs.getString(CHECK_IN_SCHEDULE, null)) return
        prefs.edit().putString(CHECK_IN_SCHEDULE, schedule).apply()
        if (prefs.getBoolean("remindAtCheckIn", false)) scheduleNext(context)
    }

    private fun schedule(context: Context, deliverCurrentMinute: Boolean) {
        val prefs = prefs(context)
        val scheduler = context.getSystemService(AlarmManager::class.java)
        val intent = reminderIntent(context)
        val now = Instant.now()
        val occurrences = occurrences(prefs, now)
        if (!prefs.getBoolean("pushReminder", false) || occurrences.isEmpty()) {
            PendingIntent.getBroadcast(context, 7101, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
                ?.let { scheduler.cancel(it); it.cancel() }
            prefs.edit().remove(NEXT_TRIGGER).apply()
            clearNotification(context)
            return
        }

        createChannel(context.getSystemService(NotificationManager::class.java))
        val last = prefs.getLong(LAST_DELIVERED, 0L)
        val current = occurrences.lastOrNull { it.toEpochMilli() > last && it <= now && it.plusSeconds(60) > now }
        if (deliverCurrentMinute && current != null) {
            deliverOccurrence(context, current.toEpochMilli())
            return
        }
        val next = occurrences.first { it > now }
        // Reuse the same pending intent so changing the time replaces the prior schedule.
        val triggerAt = next.toEpochMilli()
        intent.putExtra(TRIGGER_AT, triggerAt)
        val pending = PendingIntent.getBroadcast(context, 7101, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        prefs.edit().putLong(NEXT_TRIGGER, triggerAt).apply()
        if (preciseSchedulingAvailable(context)) {
            try {
                scheduler.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                Log.d(TAG, "Scheduled exact reminder for $next")
                return
            } catch (_: SecurityException) {
                // Access can be revoked between checking the permission and registering the reminder.
            }
        }
        scheduler.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        Log.d(TAG, "Scheduled inexact reminder for $next")
    }

    fun deliver(context: Context, intent: Intent) {
        if (intent.action != ACTION_REMIND) return
        val prefs = prefs(context)
        if (!prefs.getBoolean("pushReminder", false)) return
        val triggerAt = intent.getLongExtra(TRIGGER_AT, 0L)
        if (triggerAt <= 0 || triggerAt != prefs.getLong(NEXT_TRIGGER, 0L)) return
        if (triggerAt > System.currentTimeMillis()) {
            scheduleNext(context)
            return
        }
        if (!dueToday(prefs, triggerAt, Instant.now())) {
            scheduleNext(context)
            return
        }
        Log.d(TAG, "Alarm received with ${System.currentTimeMillis() - triggerAt} ms delay")
        deliverOccurrence(context, triggerAt)
    }

    fun deliverDueToday(context: Context): Boolean {
        val prefs = prefs(context)
        if (!prefs.getBoolean("pushReminder", false)) return false
        val due = prefs.getLong(NEXT_TRIGGER, 0L)
        if (!dueToday(prefs, due, Instant.now())) return false
        deliverOccurrence(context, due)
        return true
    }

    private fun checkInSettings(prefs: SharedPreferences): TimelineSettings? =
        prefs.getString(CHECK_IN_SCHEDULE, null)?.let { saved ->
            runCatching {
                val (zone, mode, pending, effective) = saved.split('|')
                TimelineSettings(
                    ZoneId.of(zone), TimelineMode.valueOf(mode),
                    pending.takeIf(String::isNotEmpty)?.let { TimelineMode.valueOf(it) },
                    effective.takeIf(String::isNotEmpty)?.let(Instant::parse), 2,
                )
            }.getOrNull()
        }

    private fun occurrences(prefs: SharedPreferences, now: Instant): List<Instant> {
        val checkIn = prefs.getBoolean("remindAtCheckIn", false)
        val settings = if (checkIn) checkInSettings(prefs) ?: return emptyList() else null
        val zone = settings?.zone ?: ZoneId.systemDefault()
        val today = now.atZone(zone).toLocalDate()
        return (0L..1L).flatMap { days ->
            val date = today.plusDays(days)
            if (settings == null) listOf(date.atTime(readTime(prefs)).atZone(zone).toInstant())
            else TimelineMode.entries.flatMap { mode ->
                mode.startHours().map { date.atTime(it, 0).atZone(zone).toInstant() }
                    .filter { settings.modeAt(it) == mode }
            }
        }.distinct().sorted()
    }

    private fun dueToday(prefs: SharedPreferences, due: Long, now: Instant): Boolean =
        due > 0 && due <= now.toEpochMilli() && occurrences(prefs, now).any { it.toEpochMilli() == due }

    private fun deliverOccurrence(context: Context, triggerAt: Long) {
        val prefs = prefs(context)
        schedule(context, deliverCurrentMinute = false)
        if (triggerAt != prefs.getLong(LAST_DELIVERED, 0L)) {
            val posted = show(context)
            Log.d(TAG, "Reminder notification posted=$posted")
            if (posted) prefs.edit().putLong(LAST_DELIVERED, triggerAt).apply()
        }
    }

    fun preciseSchedulingAvailable(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun preciseSchedulingSettings(context: Context) =
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null))

    fun observeNextReminder(context: Context, change: (Long) -> Unit): () -> Unit {
        val prefs = prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { updated, key ->
            if (key == NEXT_TRIGGER) change(updated.getLong(NEXT_TRIGGER, 0L))
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        change(prefs.getLong(NEXT_TRIGGER, 0L))
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun notificationsAvailable(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = context.getSystemService(NotificationManager::class.java)
        return NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun notificationSettings(context: Context): Intent {
        val manager = context.getSystemService(NotificationManager::class.java)
        val appNotificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val channelExists = manager.getNotificationChannel(CHANNEL) != null
        return if (appNotificationsEnabled && channelExists) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL)
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    }

    fun clearNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    private fun createChannel(manager: NotificationManager) {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "SukiLog 每日通知", NotificationManager.IMPORTANCE_LOW).apply {
                description = "在设定的时间发送 SukiLog 状态栏通知"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
        )
    }

    private fun show(context: Context): Boolean {
        if (!notificationsAvailable(context)) return false
        val manager = context.getSystemService(NotificationManager::class.java)
        createChannel(manager)
        val open = Intent(context, MainActivity::class.java).putExtra("openSukiLog", true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(context, 7102, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_suki_reminder)
            .setContentTitle("日记提醒")
            .setContentText("给今天留下一段回忆。")
            .setContentIntent(tap)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        // Permission can change between the availability check and posting.
        return try {
            manager.notify(NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("sukilog", Context.MODE_PRIVATE)

    private fun reminderIntent(context: Context) =
        Intent(context, SukiDailyReminderReceiver::class.java).setAction(ACTION_REMIND)

    private fun readTime(prefs: SharedPreferences) = LocalTime.of(
        prefs.getInt("reminderHour", 21).coerceIn(0, 23),
        prefs.getInt("reminderMinute", 0).coerceIn(0, 59),
    )
}

class SukiDailyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent != null) SukiReminderScheduler.deliver(context, intent)
    }
}

class SukiReminderRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                SukiReminderScheduler.clearNotification(context)
                SukiReminderScheduler.ensureScheduled(context)
            }
            Intent.ACTION_BOOT_COMPLETED -> SukiReminderScheduler.ensureScheduled(context)
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED ->
                SukiReminderScheduler.scheduleNext(context)
        }
    }
}
