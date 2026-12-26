package com.dayflow.app.reminders

import com.dayflow.app.domain.AppLanguage
import com.dayflow.app.domain.Task
import com.dayflow.app.domain.endInstant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class ReminderMessageTest {
    private val zone = ZoneId.of("Asia/Baghdad")
    private val day = LocalDate.of(2026, 12, 25).toEpochDay()
    private val task = Task(title = "Private task", description = "Description fallback", startDate = day, endDate = day,
        startMinute = 8 * 60, endMinute = 10 * 60, reminderNote = "Private note")

    @Test fun deadlineMessageIdentifiesTaskAndNoteWithoutClaimingCompletion() {
        val message = reminderMessage(task, task.endInstant(zone).toEpochMilli(), AppLanguage.EN, zone)
        assertEquals(task.title, message.title)
        assertTrue(message.body.contains("Task deadline reached"))
        assertTrue(message.body.contains("Private note"))
        assertFalse(message.body.contains("Description fallback"))
        assertFalse(message.publicBody.contains(task.title))
        assertFalse(message.publicBody.contains(task.reminderNote))
    }

    @Test fun afternoonTimeAlwaysUses24HourClock() {
        val afternoon = task.copy(endMinute = 17 * 60 + 5)
        AppLanguage.entries.forEach {
            assertTrue(reminderMessage(afternoon, afternoon.endInstant(zone).toEpochMilli(), it, zone).body.startsWith("17:05"))
        }
    }

    @Test fun earlierReminderUsesDescriptionFallbackInArabic() {
        val message = reminderMessage(task.copy(reminderNote = " "), task.endInstant(zone).toEpochMilli() - 60_000L, AppLanguage.AR, zone)
        assertTrue(message.body.contains("حان وقت التذكير"))
        assertFalse(message.body.contains("انتهى"))
        assertTrue(message.body.contains(task.description))
        assertFalse(message.publicBody.contains(task.description))
    }

    @Test fun emptyDetailsUseStatusOnlyAndLongDetailsAreBounded() {
        val time = task.endInstant(zone).toEpochMilli()
        val empty = reminderMessage(task.copy(description = "", reminderNote = ""), time, AppLanguage.EN, zone)
        assertFalse(empty.body.contains('\n'))
        val long = reminderMessage(task.copy(reminderNote = "a".repeat(998) + "😀" + "b".repeat(1000)), time, AppLanguage.EN, zone)
        val detail = long.body.substringAfter('\n')
        assertTrue(detail.length <= 1000)
        assertTrue(detail.endsWith("…"))
        assertFalse(Character.isHighSurrogate(detail[detail.lastIndex - 1]))
    }
}
