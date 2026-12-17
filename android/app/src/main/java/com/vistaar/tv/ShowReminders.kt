package com.vistaar.tv

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import org.json.JSONObject

/** Local-only reminders, stored independently of player and restored on reboot. */
internal object ShowReminders {
    private const val PREFS = "show_reminders_v1"
    private const val ACTION = "com.vistaar.tv.SHOW_REMINDER"
    private const val CHANNEL = "show_reminders"
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun pending(c: Context, key: String): PendingIntent {
        val i = Intent(c, ShowReminderReceiver::class.java).setAction(ACTION)
            .setData(Uri.Builder().scheme("vistaar-reminder").authority("show").appendPath(key).build())
        return PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    fun contains(c: Context, id: Long, start: Long): Boolean = prefs(c).contains(reminderKey(id, start))
    fun cancel(c: Context, id: Long, start: Long) {
        val key = reminderKey(id, start)
        (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(c, key))
        prefs(c).edit().remove(key).apply()
    }
    fun schedule(c: Context, id: Long, channel: String, show: Program): Boolean {
        val whenMs = reminderFireAt(show.start, System.currentTimeMillis()) ?: return false
        val key = reminderKey(id, show.start)
        val data = JSONObject().put("channel", channel).put("title", show.title).put("start", show.start).toString()
        prefs(c).edit().putString(key, data).apply()
        try { setAlarm(c, key, whenMs) } catch (_: RuntimeException) { prefs(c).edit().remove(key).apply(); return false }
        return true
    }
    private fun setAlarm(c: Context, key: String, whenMs: Long) {
        val alarms = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(c, key)
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
            try { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi); return } catch (_: SecurityException) { }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
    }
    fun restore(c: Context) {
        val now = System.currentTimeMillis()
        prefs(c).all.forEach { (key, value) ->
            val json = runCatching { JSONObject(value as String) }.getOrNull()
            val time = json?.optLong("start")?.let { reminderFireAt(it, now) }
            if (time == null) prefs(c).edit().remove(key).apply()
            else runCatching { setAlarm(c, key, time) }
        }
    }
    @Suppress("DEPRECATION")
    fun deliver(c: Context, key: String) {
        val raw = prefs(c).getString(key, null) ?: return
        val data = runCatching { JSONObject(raw) }.getOrNull()
        prefs(c).edit().remove(key).apply()
        if (data == null || System.currentTimeMillis() >= data.optLong("start")) return
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "Show reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val open = c.packageManager.getLaunchIntentForPackage(c.packageName)?.let {
            PendingIntent.getActivity(c, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(c, CHANNEL) else android.app.Notification.Builder(c)
        builder.setSmallIcon(R.drawable.ic_reminder).setContentTitle(data.optString("title"))
            .setContentText("${data.optString("channel")} · Starts soon").setAutoCancel(true)
        open?.let { builder.setContentIntent(it) }
        manager.notify(key, 0, builder.build())
    }
}

class ShowReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) ShowReminders.restore(context)
        else if (intent.action == "com.vistaar.tv.SHOW_REMINDER") intent.data?.lastPathSegment?.let { ShowReminders.deliver(context, it) }
    }
}
