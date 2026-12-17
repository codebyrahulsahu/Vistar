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
    data class Entry(val id: Long, val channel: String, val title: String, val start: Long, val offset: Long, val enabled: Boolean)

    fun entries(c: Context): List<Entry> = prefs(c).all.mapNotNull { (key, raw) ->
        val id = key.substringBeforeLast(':', "").toLongOrNull() ?: return@mapNotNull null
        val data = runCatching { JSONObject(raw as String) }.getOrNull() ?: return@mapNotNull null
        val start = data.optLong("start")
        if (start <= 0) return@mapNotNull null
        Entry(id, data.optString("channel"), data.optString("title"), start,
            data.optLong("offset", 300_000L), data.optBoolean("enabled", true))
    }.sortedBy { it.start }

    fun setEnabled(c: Context, entry: Entry, enabled: Boolean): Boolean {
        if (enabled && reminderFireAt(entry.start, System.currentTimeMillis(), entry.offset) == null) return false
        val key = reminderKey(entry.id, entry.start)
        val raw = prefs(c).getString(key, null) ?: return false
        val data = runCatching { JSONObject(raw).put("enabled", enabled) }.getOrNull() ?: return false
        if (enabled) {
            try { setAlarm(c, key, entry.start - entry.offset) } catch (_: RuntimeException) { return false }
        } else (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(c, key))
        prefs(c).edit().putString(key, data.toString()).apply()
        return true
    }

    fun schedule(c: Context, id: Long, channel: String, show: Program, offsetMs: Long = 300_000L): Boolean {
        val whenMs = reminderFireAt(show.start, System.currentTimeMillis(), offsetMs) ?: return false
        val key = reminderKey(id, show.start)
        val data = JSONObject().put("channel", channel).put("title", show.title).put("start", show.start).put("offset", offsetMs).put("enabled", true).toString()
        val old = prefs(c).getString(key, null)
        prefs(c).edit().putString(key, data).apply()
        try { setAlarm(c, key, whenMs) } catch (_: RuntimeException) {
            val edit = prefs(c).edit()
            if (old == null) edit.remove(key) else edit.putString(key, old)
            edit.apply(); return false
        }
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
        entries(c).forEach { entry ->
            if (entry.start + 600_000L < now) cancel(c, entry.id, entry.start)
            else if (entry.enabled) {
                val fire = (entry.start - entry.offset).coerceAtLeast(now + 1000L)
                runCatching { setAlarm(c, reminderKey(entry.id, entry.start), fire) }
            }
        }
    }
    @Suppress("DEPRECATION")
    fun deliver(c: Context, key: String) {
        val raw = prefs(c).getString(key, null) ?: return
        val data = runCatching { JSONObject(raw) }.getOrNull()
        if (data == null || !data.optBoolean("enabled", true)) return
        if (System.currentTimeMillis() > data.optLong("start") + 600_000L) { prefs(c).edit().remove(key).apply(); return }
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            prefs(c).edit().putString(key, data.put("enabled", false).toString()).apply(); return
        }
        prefs(c).edit().remove(key).apply()
        val manager = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "Show reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val id = key.substringBeforeLast(':', "").toLongOrNull() ?: return
        val openIntent = Intent(c, HomeActivity::class.java)
            .setData(Uri.Builder().scheme("vistaar-reminder-open").authority("channel").appendPath(key).build())
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(HomeActivity.EXTRA_SELECT_CHANNEL, id)
        val open = PendingIntent.getActivity(c, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(c, CHANNEL) else android.app.Notification.Builder(c)
        builder.setSmallIcon(R.drawable.ic_reminder).setContentTitle(data.optString("title"))
            .setContentText("${data.optString("channel")} · ${if (System.currentTimeMillis() >= data.optLong("start")) "Starting now" else "Starts soon"}").setAutoCancel(true)
        builder.setContentIntent(open)
        manager.notify(key, 0, builder.build())
    }
}

class ShowReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) ShowReminders.restore(context)
        else if (intent.action == "com.vistaar.tv.SHOW_REMINDER") intent.data?.lastPathSegment?.let { ShowReminders.deliver(context, it) }
    }
}
