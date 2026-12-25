package com.dayflow.app.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dayflow.app.data.SettingsRepository
import com.dayflow.app.data.TaskDao
import com.dayflow.app.domain.AppLanguage
import com.dayflow.app.domain.TaskStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock

@Singleton
class ReminderDelivery @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: TaskDao,
    private val settings: SettingsRepository
) {
    suspend fun deliver(taskId: String, expectedAt: Long) = reminderStateMutex.withLock {
        if (expectedAt > System.currentTimeMillis()) return@withLock
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return@withLock
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return@withLock

        val task = dao.getTask(taskId)?.task ?: return@withLock
        if (task.status != TaskStatus.PENDING.name || task.reminderAt != expectedAt || task.reminderDelivered) return@withLock
        val arabic = settings.language.first() == AppLanguage.AR
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL,
            if (arabic) "تذكيرات المهام" else "Task reminders",
            NotificationManager.IMPORTANCE_HIGH
        )
        val systemManager = context.getSystemService(NotificationManager::class.java) ?: return@withLock
        systemManager.createNotificationChannel(channel)
        if (systemManager.getNotificationChannel(NOTIFICATION_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return@withLock

        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val notification = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(if (arabic) "حان وقت مهمتك" else "Task reminder")
            .setContentText(task.title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(task.title))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        if (launch != null) notification.setContentIntent(
            PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        // Keep the cancellable preparation bounded, then finish the short claim/post/release
        // operation even if a broadcast's timeout fires just after the database claim.
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            if (dao.claimReminder(taskId, expectedAt) != 1) return@withContext
            try {
                // A final permission check handles a permission change during preparation.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    dao.releaseReminder(taskId, expectedAt)
                    return@withContext
                }
                manager.notify(taskId, 0, notification.build())
            } catch (_: RuntimeException) {
                dao.releaseReminder(taskId, expectedAt)
            }
        }
    }
}
