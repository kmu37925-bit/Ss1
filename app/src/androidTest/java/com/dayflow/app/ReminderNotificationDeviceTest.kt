package com.dayflow.app

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.dayflow.app.domain.Task
import com.dayflow.app.domain.TaskStatus
import com.dayflow.app.domain.TaskWithSubtasks
import com.dayflow.app.reminders.ReminderEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 33)
class ReminderNotificationDeviceTest {
    @Test
    fun notificationIdentifiesTaskAndNoteWithoutExposingThoseInPublicVersion() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext.applicationContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
        val entryPoint = EntryPointAccessors.fromApplication(context, ReminderEntryPoint::class.java)
        val repository = entryPoint.repository()
        val today = LocalDate.now().toEpochDay()
        val suffix = UUID.randomUUID().toString().take(8)
        val title = "Audit title $suffix"
        val note = "Audit note $suffix"
        val due = System.currentTimeMillis() - 2_000L
        val task = Task(title = title, startDate = today, endDate = today, reminderNote = note, reminderAt = due)
        try {
            withTimeout(15_000) {
                repository.save(TaskWithSubtasks(task))
                entryPoint.delivery().deliver(task.id, due)
                // The actual NotificationManager can publish asynchronously.
                while (manager.activeNotifications.none { it.tag == task.id }) delay(100)
                val notification = manager.activeNotifications.single { it.tag == task.id }.notification
                val privateContent = listOf(
                    notification.extras.getCharSequence(Notification.EXTRA_TITLE),
                    notification.extras.getCharSequence(Notification.EXTRA_TEXT),
                    notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ).joinToString(" ")
                assertTrue("Task title missing", privateContent.contains(title))
                assertTrue("Custom note missing", privateContent.contains(note))
                assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
                val publicVersion = notification.publicVersion
                assertNotNull("Public lock-screen fallback missing", publicVersion)
                val publicContent = listOf(
                    publicVersion!!.extras.getCharSequence(Notification.EXTRA_TITLE),
                    publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT),
                    publicVersion.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ).joinToString(" ")
                assertFalse("Title exposed", publicContent.contains(title))
                assertFalse("Note exposed", publicContent.contains(note))

                // Duplicate delivery must not create another notice or change the task status.
                entryPoint.delivery().deliver(task.id, due)
                val history = org.json.JSONObject(repository.exportJson()).getJSONArray("history")
                val posted = (0 until history.length()).map { history.getJSONObject(it) }
                    .single { it.getString("id") == task.id }
                assertEquals("POSTED", posted.getString("state"))
                assertEquals(note, posted.getString("note"))
                assertEquals(1, manager.activeNotifications.count { it.tag == task.id })
                assertEquals(TaskStatus.PENDING, repository.tasks.first().single { it.task.id == task.id }.task.status)
            }
        } finally {
            repository.delete(task.id)
            manager.cancel(task.id, 0)
        }
    }
}
