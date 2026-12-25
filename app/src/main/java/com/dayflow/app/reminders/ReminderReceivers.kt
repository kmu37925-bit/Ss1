package com.dayflow.app.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DELIVER) return
        val id = intent.getStringExtra(KEY_TASK_ID) ?: return
        val expected = intent.getLongExtra(KEY_REMINDER_AT, -1L)
        if (expected < 0L) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val result = withTimeoutOrNull(7_000L) {
                    reminderEntryPoint(context).delivery().deliver(id, expected)
                }
                if (result == null) Log.w("DayFlow", "Reminder preparation timed out; persistent work can retry")
            } catch (_: Exception) {
                Log.w("DayFlow", "Reminder delivery failed; persistent work can retry")
            } finally {
                pending.finish()
            }
        }
    }
}

class ReminderRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(
                Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED
            )
        ) return
        // Delegate the potentially large Room scan to a durable background worker.
        reminderEntryPoint(context).scheduler().rearmAfterSystemEvent()
    }
}
