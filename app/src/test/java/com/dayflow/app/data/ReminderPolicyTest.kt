package com.dayflow.app.data

import com.dayflow.app.domain.Task
import com.dayflow.app.domain.TaskStatus
import com.dayflow.app.domain.TaskWithSubtasks
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderPolicyTest {
    private val now = 1_700_000_000_000L
    private val cap = DataLimits.MAX_PENDING_REMINDERS

    private fun task(index: Int, reminderAt: Long?, status: TaskStatus = TaskStatus.PENDING) =
        TaskWithSubtasks(Task(id = "task_$index", title = "Task $index", startDate = 20_000,
            endDate = 20_000, status = status, reminderAt = reminderAt))

    @Test
    fun mutationsCannotIncreaseOutstandingRemindersAboveCap() {
        DataLimits.checkReminderCount(cap - 1, cap)
        DataLimits.checkReminderCount(cap, cap)
        assertThrows(ReminderLimitExceededException::class.java) {
            DataLimits.checkReminderCount(cap, cap + 1)
        }
        // A legacy over-limit database can be edited and repaired without data loss.
        DataLimits.checkReminderCount(cap + 5, cap + 5)
        DataLimits.checkReminderCount(cap + 5, cap + 4)
        assertThrows(ReminderLimitExceededException::class.java) {
            DataLimits.checkReminderCount(cap + 5, cap + 6)
        }
    }

    @Test
    fun excessiveFutureRemindersRejectedEvenInStructurallyValidJson() {
        val snapshot = BackupSnapshot((0..cap).map { task(it, now + 60_000) }, emptyList())
        val decoded = BackupCodec.decode(BackupCodec.encode(snapshot))
        assertThrows(ReminderLimitExceededException::class.java) {
            DataLimits.checkRestoredReminders(decoded, now)
        }
    }

    @Test
    fun pastCompletedAndAbsentRemindersDoNotCauseRestoreFlood() {
        val future = (0 until cap).map { task(it, now + 60_000) }
        val history = (cap until cap + 300).map { task(it, now - 1) }
        val nonActive = listOf(task(cap + 300, now + 60_000, TaskStatus.COMPLETED),
            task(cap + 301, null), task(cap + 302, now), task(cap + 303, now + 60_000, TaskStatus.FAILED))
        val decoded = BackupCodec.decode(BackupCodec.encode(BackupSnapshot(future + history + nonActive, emptyList())))
        DataLimits.checkRestoredReminders(decoded, now)
        assertTrue(DataLimits.restoreReminderDelivered(history.first().task, now))
        assertTrue(DataLimits.restoreReminderDelivered(nonActive[2].task, now))
        assertFalse(DataLimits.restoreReminderDelivered(future.first().task, now))
        assertFalse(DataLimits.restoreReminderDelivered(nonActive[1].task, now))
    }
}
