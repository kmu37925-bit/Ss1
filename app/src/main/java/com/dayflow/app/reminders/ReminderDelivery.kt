package com.dayflow.app.reminders

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dayflow.app.data.Delivery
import com.dayflow.app.data.notice
import com.dayflow.app.data.SettingsRepository
import androidx.room.withTransaction
import com.dayflow.app.data.TaskDatabase
import com.dayflow.app.data.TaskDao
import com.dayflow.app.data.toDomain
import com.dayflow.app.domain.AppLanguage
import com.dayflow.app.domain.TaskStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZoneId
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
    private val database: TaskDatabase,
    private val dao: TaskDao,
    private val settings: SettingsRepository
) {
    suspend fun deliver(taskId: String, expectedAt: Long) = reminderStateMutex.withLock {
        if (expectedAt > System.currentTimeMillis()) return@withLock
        val task = dao.getTask(taskId)?.task ?: return@withLock
        if (task.status != TaskStatus.PENDING.name || task.reminderAt != expectedAt || task.reminderDelivered) return@withLock
        suspend fun blocked() {
            if (dao.noticeState(taskId, expectedAt) != Delivery.BLOCKED.name) dao.record(task.notice(Delivery.BLOCKED))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return@withLock blocked()
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return@withLock blocked()


        val language = settings.language.first()
        val arabic = language == AppLanguage.AR
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL,
            if (arabic) "تذكيرات المهام" else "Task reminders",
            NotificationManager.IMPORTANCE_HIGH
        ).apply { lockscreenVisibility = Notification.VISIBILITY_PRIVATE }
        val systemManager = context.getSystemService(NotificationManager::class.java) ?: return@withLock
        systemManager.createNotificationChannel(channel)
        if (systemManager.getNotificationChannel(NOTIFICATION_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return@withLock blocked()

        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val message = reminderMessage(task.toDomain(), expectedAt, language, ZoneId.systemDefault())
        // Private details are available in the notification, while Android can show this redacted
        // version whenever the user's lock-screen privacy settings hide sensitive content.
        val publicVersion = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL)
            .setShowWhen(false)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("DayFlow")
            .setContentText(message.publicBody)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        // After a crash between posting and committing, update a still-visible
        // notification silently only when it belongs to the same occurrence.
        val retry = try {
            systemManager.activeNotifications.any {
                it.tag == taskId && it.id == 0 && it.notification.`when` == expectedAt
            }
        } catch (_: RuntimeException) {
            false
        }
        val notification = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL)
            .setWhen(expectedAt)
            .setOnlyAlertOnce(retry)
            .setShowWhen(false)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(message.title)
            .setContentText(message.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.body))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        if (launch != null) notification.setContentIntent(
            PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        // Keep the cancellable preparation bounded, then finish the short post/commit
        // operation even if a broadcast's timeout fires just before posting.
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            // All task writes share reminderStateMutex. Leave delivery pending until
            // Android accepts the post, so process death cannot commit a false success.
            try {
                // A final permission check handles a permission change during preparation.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    return@withContext blocked()
                }
                manager.notify(taskId, 0, notification.build())
            } catch (_: RuntimeException) {
                dao.record(task.notice(Delivery.FAILED))
                return@withContext
            }
            database.withTransaction {
                check(dao.markDelivered(taskId, expectedAt) == 1)
                dao.record(task.notice(Delivery.POSTED))
            }
        }
    }
}
