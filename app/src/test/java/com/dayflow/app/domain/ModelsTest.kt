package com.dayflow.app.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ModelsTest {
    private val start = LocalDate.of(2026, 12, 25).toEpochDay()
    @Test fun rangeIsInclusive() {
        val task = Task(title = "Test", startDate = start, endDate = start + 3)
        assertEquals(4L, task.dayCount())
        assertTrue(task.includesDay(start))
        assertTrue(task.includesDay(start + 3))
        assertFalse(task.includesDay(start + 4))
        assertEquals(0L, task.copy(endDate = start - 1).dayCount())
    }
    @Test fun midnightDeadlineDoesNotOccupyEndDay() {
        val task = Task(title = "Midnight", startDate = start, endDate = start + 1, endMinute = 0)
        assertTrue(task.includesDay(start))
        assertFalse(task.includesDay(start + 1))
        assertEquals(1L, task.dayCount())
        assertTrue(task.copy(endMinute = null).includesDay(start + 1))
    }
    @Test fun recurrenceUsesCalendarMonths() {
        val january = LocalDate.of(2024, 1, 31).toEpochDay()
        assertEquals(LocalDate.of(2024, 2, 29).toEpochDay(), nextRepeatDate(january, RepeatRule.MONTHLY))
        assertEquals(january + 7, nextRepeatDate(january, RepeatRule.WEEKLY))
        assertEquals(january + 1, nextRepeatDate(january, RepeatRule.DAILY))
        assertNull(nextRepeatDate(january, RepeatRule.NONE))
    }
    @Test fun progressUsesCompletedTasksOnly() {
        val task = Task(title = "Test", startDate = start, endDate = start)
        assertEquals(0, completionPercent(emptyList()))
        assertEquals(33, completionPercent(listOf(
            TaskWithSubtasks(task.copy(status = TaskStatus.COMPLETED)),
            TaskWithSubtasks(task.copy(status = TaskStatus.FAILED)),
            TaskWithSubtasks(task)
        )))
    }
}
