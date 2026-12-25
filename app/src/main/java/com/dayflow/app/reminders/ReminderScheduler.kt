package com.dayflow.app.reminders

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex

internal const val ACTION_DELIVER = "com.dayflow.app.reminders.DELIVER"
internal const val KEY_TASK_ID = "task_id"
internal const val KEY_REMINDER_AT = "reminder_at"
internal const val NOTIFICATION_CHANNEL = "dayflow_reminders"

// Coordinates task mutations and delivery in the application process. Room claims protect against duplicate jobs.
internal val reminderStateMutex = Mutex()

@Singleton
class ReminderScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    private val alarmManager: AlarmManager
        get() = requireNotNull(context.getSystemService(AlarmManager::class.java))

    private fun alarmIntent(taskId: String, time: Long? = null): Intent =
        Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_DELIVER
            data = Uri.Builder().scheme("dayflow").authority("reminder").appendPath(taskId).build()
            putExtra(KEY_TASK_ID, taskId)
            if (time != null) putExtra(KEY_REMINDER_AT, time)
        }

    fun schedule(taskId: String, time: Long, replaceWork: Boolean = true) {
        // Unique work is a persistent fallback even when precise alarms are unavailable.
        try {
            val data = Data.Builder().putString(KEY_TASK_ID, taskId).putLong(KEY_REMINDER_AT, time).build()
            val delay = (time - System.currentTimeMillis()).coerceAtLeast(0)
            val work = OneTimeWorkRequestBuilder<ReminderWorker>()
                .addTag(workTag(taskId)).setInputData(data).setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
            val manager = WorkManager.getInstance(context)
            if (replaceWork) {
                manager.cancelAllWorkByTag(workTag(taskId))
                manager.cancelUniqueWork(legacyWorkName(taskId))
            }
            // Key by reminder time as well, so reconciliation cannot keep a stale job if
            // the process exited after a Room edit but before replacing its scheduled work.
            manager.enqueueUniqueWork(workName(taskId, time),
                if (replaceWork) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, work)
        } catch (_: RuntimeException) {
            Log.w("DayFlow", "Unable to schedule persistent reminder")
        }

        try {
            val pending = PendingIntent.getBroadcast(context, 0, alarmIntent(taskId, time),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val trigger = time.coerceAtLeast(System.currentTimeMillis())
            // Use an inexact alarm deliberately: no special exact-alarm access is required.
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
        } catch (_: RuntimeException) {
            // The persistent WorkManager fallback remains available.
            Log.w("DayFlow", "Unable to schedule system alarm")
        }
    }

    fun cancel(taskId: String, dismiss: Boolean) {
        try {
            val pending = PendingIntent.getBroadcast(context, 0, alarmIntent(taskId),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            if (pending != null) {
                alarmManager.cancel(pending)
                pending.cancel()
            }
        } catch (_: RuntimeException) {
            Log.w("DayFlow", "Unable to cancel system alarm")
        }
        try {
            val manager = WorkManager.getInstance(context)
            manager.cancelAllWorkByTag(workTag(taskId))
            manager.cancelUniqueWork(legacyWorkName(taskId))
        } catch (_: RuntimeException) {
            Log.w("DayFlow", "Unable to cancel persistent reminder")
        }
        if (dismiss) context.getSystemService(NotificationManager::class.java)?.cancel(taskId, 0)
    }

    fun dismissAll() {
        // Only notifications owned by DayFlow are removed after restoring task records.
        context.getSystemService(NotificationManager::class.java)?.cancelAll()
    }

    fun ensurePeriodicWork() {
        try {
            val periodic = PeriodicWorkRequestBuilder<ReconcileReminderWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "dayflow-reconcile-reminders", ExistingPeriodicWorkPolicy.KEEP, periodic
            )
        } catch (_: RuntimeException) {
            Log.w("DayFlow", "Unable to schedule reminder reconciliation")
        }
    }

    fun rearmAfterSystemEvent() {
        try {
            val request = OneTimeWorkRequestBuilder<ReconcileReminderWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "dayflow-rearm-now", ExistingWorkPolicy.KEEP, request
            )
        } catch (_: RuntimeException) {
            Log.w("DayFlow", "Unable to request reminder reconciliation")
        }
    }

    private fun workName(taskId: String, time: Long) = "dayflow-reminder:$taskId:$time"
    private fun workTag(taskId: String) = "dayflow-reminder-task:$taskId"
    private fun legacyWorkName(taskId: String) = "dayflow-reminder-$taskId"
}
