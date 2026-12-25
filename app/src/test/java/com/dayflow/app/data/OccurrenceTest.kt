package com.dayflow.app.data

import com.dayflow.app.domain.RepeatRule
import com.dayflow.app.domain.Subtask
import com.dayflow.app.domain.Task
import com.dayflow.app.domain.TaskStatus
import com.dayflow.app.domain.TaskWithSubtasks
import com.dayflow.app.domain.endInstant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OccurrenceTest {
    private val january31 = LocalDate.of(2024, 1, 31).toEpochDay()

    private fun item(rule: RepeatRule): TaskWithSubtasks {
        val task = Task(id = "sample", title = "test recurring task", startDate = january31,
            endDate = january31 + 2, repeat = rule, status = TaskStatus.COMPLETED,
            notes = "keep", completedAt = 1706659200000L)
        return TaskWithSubtasks(task, listOf(
            Subtask(id = "item1", taskId = task.id, title = "first", completed = true)
        ))
    }

    @Test
    fun monthEndMaintainsRangeAndCreatesPendingOccurrence() {
        val source = item(RepeatRule.MONTHLY)
        val next = requireNotNull(nextOccurrence(source))
        assertEquals(LocalDate.of(2024, 2, 29).toEpochDay(), next.task.startDate)
        assertEquals(2L, next.task.endDate - next.task.startDate)
        assertEquals(TaskStatus.PENDING, next.task.status)
        assertNull(next.task.completedAt)
        assertEquals("keep", next.task.notes)
        assertNotEquals(source.task.id, next.task.id)
        assertEquals(next.task.id, next.subtasks.single().taskId)
        assertFalse(next.subtasks.single().completed)
        assertEquals(next, nextOccurrence(source))
    }

    @Test
    fun dailyWeeklyAndNoRepeat() {
        assertEquals(january31 + 1, nextOccurrence(item(RepeatRule.DAILY))!!.task.startDate)
        assertEquals(january31 + 7, nextOccurrence(item(RepeatRule.WEEKLY))!!.task.startDate)
        assertNull(nextOccurrence(item(RepeatRule.NONE)))
    }

    @Test
    fun dataLimitsRejectInvalidDateRange() {
        val source = item(RepeatRule.NONE)
        var rejected = false
        try {
            DataLimits.checkItem(source.copy(task = source.task.copy(endDate = january31 - 1)))
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun dataLimitsRejectOrphanSubtask() {
        val source = item(RepeatRule.NONE)
        var rejected = false
        try {
            DataLimits.checkItem(source.copy(subtasks = listOf(source.subtasks.single().copy(taskId = "orphan"))))
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun recurringTasksPreserveLocalTimeAndReminderNote() {
        val source = item(RepeatRule.DAILY)
        val timed = source.copy(task = source.task.copy(
            startMinute = 555, endMinute = 990, reminderNote = "موعد / Appointment"))
        val successor = requireNotNull(nextOccurrence(timed))
        assertEquals(555, successor.task.startMinute)
        assertEquals(990, successor.task.endMinute)
        assertEquals("موعد / Appointment", successor.task.reminderNote)
        assertEquals(timed.task.startDate + 1, successor.task.startDate)
    }

    @Test
    fun deadlineReminderFollowsRecurringTaskAcrossDstGap() {
        val zone = ZoneId.of("America/New_York")
        val day = LocalDate.of(2024, 3, 9).toEpochDay()
        val task = Task(id = "dst", title = "Deadline", startDate = day, endDate = day,
            startMinute = 60, endMinute = 150, repeat = RepeatRule.DAILY, status = TaskStatus.COMPLETED)
        val source = task.copy(reminderAt = task.endInstant(zone).toEpochMilli())
        val next = requireNotNull(nextOccurrence(TaskWithSubtasks(source), zone))
        assertEquals(next.task.endInstant(zone).toEpochMilli(), next.task.reminderAt)
        val following = requireNotNull(nextOccurrence(next, zone))
        assertEquals(following.task.endInstant(zone).toEpochMilli(), following.task.reminderAt)
    }
}
