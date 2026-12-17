package com.vistaar.tv

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import java.text.DateFormat
import java.util.Date

/** Reminder prompts use the same persisted alarm store from Guide and Settings. */
internal object ReminderUi {
    private val names = arrayOf("At start time", "5 minutes before", "10 minutes before")
    private val offsets = longArrayOf(0L, 300_000L, 600_000L)
    private fun notificationsAllowed(activity: Activity): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 741)
            Toast.makeText(activity, "Allow notifications, then select the reminder again", Toast.LENGTH_LONG).show()
            return false
        }
        return true
    }
    fun choose(activity: Activity, channelId: Long, channel: String, show: Program, done: () -> Unit = {}) {
        val exists = ShowReminders.contains(activity, channelId, show.start)
        val options = if (exists) names + "Cancel reminder" else names
        AlertDialog.Builder(activity).setTitle("Remind me · ${show.title}")
            .setItems(options) { _, index ->
                if (index == names.size) {
                    ShowReminders.cancel(activity, channelId, show.start); done()
                } else {
                    if (!notificationsAllowed(activity)) return@setItems
                    val saved = ShowReminders.schedule(activity, channelId, channel, show, offsets[index])
                    Toast.makeText(activity, if (saved) "Reminder set" else "That reminder time has already passed", Toast.LENGTH_SHORT).show()
                    if (saved) done()
                }
            }.setNegativeButton("Close", null).show()
    }
    fun chooseNext(activity: Activity, channel: Channel) {
        Epg.load(channel.id, 0) { programs ->
            if (activity.isFinishing || activity.isDestroyed) return@load
            val next = programs.filter { it.start > System.currentTimeMillis() }.minByOrNull { it.start }
            if (next == null) Toast.makeText(activity, "No upcoming programme available", Toast.LENGTH_SHORT).show()
            else choose(activity, channel.id, Catalog.label(channel), next)
        }
    }
    fun manage(activity: Activity) {
        val entries = ShowReminders.entries(activity)
        val labels = entries.map { item ->
            val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.start))
            "${item.title} · ${item.channel}\n$date · ${if (item.enabled) "On" else "Off"}"
        }
        if (entries.isEmpty()) {
            AlertDialog.Builder(activity).setTitle("Reminders").setMessage("No saved reminders").setPositiveButton("Close", null).show()
            return
        }
        AlertDialog.Builder(activity).setTitle("Reminders").setItems(labels.toTypedArray()) { _, index ->
            val item = entries[index]
            AlertDialog.Builder(activity).setTitle(item.title)
                .setItems(arrayOf(if (item.enabled) "Turn off" else "Turn on", "Change reminder time", "Delete")) { _, action ->
                    when (action) {
                        0 -> if ((!item.enabled && !notificationsAllowed(activity))) Unit else {
                            if (!ShowReminders.setEnabled(activity, item, !item.enabled)) Toast.makeText(activity, "Reminder time has passed", Toast.LENGTH_SHORT).show()
                            manage(activity)
                        }
                        1 -> choose(activity, item.id, item.channel, Program(0, item.title, "", item.start, item.start, "")) { manage(activity) }
                        2 -> { ShowReminders.cancel(activity, item.id, item.start); manage(activity) }
                    }
                }.setNegativeButton("Back") { _, _ -> manage(activity) }.show()
        }.setNegativeButton("Close", null).show()
    }
}
