package com.dayflow.app.reminders

import com.dayflow.app.domain.AppLanguage
import com.dayflow.app.domain.Task
import com.dayflow.app.domain.endInstant
import java.time.Instant
import java.time.ZoneId

internal data class ReminderMessage(val title: String, val body: String, val publicBody: String)

/** A selected reminder never claims the task has actually been completed. */
internal fun reminderMessage(task: Task, expectedAt: Long, language: AppLanguage, zone: ZoneId): ReminderMessage {
    val arabic = language == AppLanguage.AR
    val deadlineReached = Instant.ofEpochMilli(expectedAt) >= task.endInstant(zone)
    val heading = if (deadlineReached) {
        if (arabic) "انتهى الوقت المحدد للمهمة. حدّث حالة إنجازها." else "Task deadline reached. Update its completion status."
    } else {
        if (arabic) "حان وقت التذكير بالمهمة." else "Task reminder is due."
    }
    val detail = task.reminderNote.ifBlank { task.description }.boundedText(1000)
    val title = task.title.boundedText(200).ifBlank { if (arabic) "تذكير بالمهمة" else "Task reminder" }
    val clock = Instant.ofEpochMilli(expectedAt).atZone(zone).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.ROOT))
    val summary = "$clock · $heading"
    val body = if (detail.isBlank()) summary else "$summary\n$detail"
    return ReminderMessage(title, body, if (arabic) "افتح التطبيق لمراجعة التذكيرات" else "Open DayFlow to review reminders")
}

private fun String.boundedText(limit: Int): String {
    val value = trim()
    if (value.length <= limit) return value
    var boundary = limit - 1
    // A UTF-16 boundary must not split an emoji or other supplementary character.
    if (Character.isHighSurrogate(value[boundary - 1]) && Character.isLowSurrogate(value[boundary])) boundary--
    return value.substring(0, boundary).trimEnd() + "…"
}
