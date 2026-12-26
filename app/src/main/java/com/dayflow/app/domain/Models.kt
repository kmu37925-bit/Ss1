package com.dayflow.app.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.LocalDateTime
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow

enum class Priority { LOW, MEDIUM, HIGH }
enum class TaskStatus { PENDING, COMPLETED, FAILED }
enum class RepeatRule { NONE, DAILY, WEEKLY, MONTHLY }
enum class AppLanguage { AR, EN }
enum class AppTheme { SYSTEM, LIGHT, DARK }

data class Task(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val description: String = "",
    val startDate: Long,
    val endDate: Long,
    val priority: Priority = Priority.MEDIUM,
    val categoryId: String? = null,
    val status: TaskStatus = TaskStatus.PENDING,
    val repeat: RepeatRule = RepeatRule.NONE,
    val reminderAt: Long? = null,
    val notes: String = "",
    val failureReason: String = "",
    val completedAt: Long? = null,
    val startMinute: Int? = null,
    val endMinute: Int? = null,
    val reminderNote: String = ""
)
data class Subtask(val id: String = UUID.randomUUID().toString(), val taskId: String, val title: String, val completed: Boolean = false)
data class Category(val id: String = UUID.randomUUID().toString(), val name: String, val color: Long)
data class TaskWithSubtasks(val task: Task, val subtasks: List<Subtask> = emptyList())

interface TaskRepository {
    val tasks: Flow<List<TaskWithSubtasks>>
    val categories: Flow<List<Category>>
    suspend fun save(item: TaskWithSubtasks)
    suspend fun delete(id: String)
    suspend fun updateStatus(id: String, status: TaskStatus, reason: String = "")
    suspend fun saveCategory(category: Category)
    suspend fun deleteCategory(id: String)
    suspend fun reconcileReminders()
    suspend fun exportJson(): String
    suspend fun importJson(json: String)
}

// Exclude a midnight deadline only across dates. An instantaneous task belongs to its start day.
fun Task.includesDay(day: Long): Boolean = day in startDate..endDate && !(day == endDate && startDate < endDate && endMinute == 0)
fun Task.dayCount(): Long = if (endDate >= startDate)
    (endDate - startDate + if (endMinute == 0 && startDate < endDate) 0L else 1L).coerceAtLeast(0L) else 0L
fun nextRepeatDate(day: Long, repeat: RepeatRule): Long? = when (repeat) {
    RepeatRule.NONE -> null
    RepeatRule.DAILY -> LocalDate.ofEpochDay(day).plusDays(1).toEpochDay()
    RepeatRule.WEEKLY -> LocalDate.ofEpochDay(day).plusWeeks(1).toEpochDay()
    RepeatRule.MONTHLY -> LocalDate.ofEpochDay(day).plusMonths(1).toEpochDay()
}

fun completionPercent(tasks: List<TaskWithSubtasks>): Int {
    return if (tasks.isEmpty()) 0 else (tasks.count { it.task.status == TaskStatus.COMPLETED } * 100 / tasks.size)
}

/** Start and end times are local wall-clock minutes; legacy tasks span whole days. */
fun Task.hasValidSchedule(): Boolean {
    if (endDate < startDate) return false
    if (startMinute != null && startMinute !in 0..1439) return false
    if (endMinute != null && endMinute !in 0..1439) return false
    return startDate != endDate || (endMinute ?: 1440) >= (startMinute ?: 0)
}

/** At a spring-forward gap, use the transition instant instead of reordering local times. */
private fun localScheduleInstant(date: LocalDate, minute: Int, zone: ZoneId): Instant {
    val local = LocalDateTime.of(date, LocalTime.ofSecondOfDay(minute * 60L))
    val offsets = zone.rules.getValidOffsets(local)
    return if (offsets.isEmpty()) requireNotNull(zone.rules.getTransition(local)).instant
    else local.toInstant(offsets.first())
}

fun Task.startInstant(zone: ZoneId): Instant =
    localScheduleInstant(LocalDate.ofEpochDay(startDate), startMinute ?: 0, zone)

fun Task.endInstant(zone: ZoneId): Instant =
    if (endMinute == null) localScheduleInstant(LocalDate.ofEpochDay(endDate).plusDays(1), 0, zone)
    else localScheduleInstant(LocalDate.ofEpochDay(endDate), endMinute, zone)

enum class TaskTimePhase { UPCOMING, ACTIVE, ENDED, COMPLETED, FAILED }

data class TaskTimeProgress(
    val totalSeconds: Long,
    val remainingSeconds: Long,
    val elapsedSeconds: Long,
    val fraction: Float,
    val phase: TaskTimePhase
)

/**
 * This measures scheduled time, not task/subtask completion.
 * remainingSeconds counts down to the end even before the start, rounding up sub-seconds.
 * Closed tasks never run the countdown; completion freezes elapsed time at completedAt.
 * Failed legacy tasks have no failedAt timestamp, so their elapsed time is not known.
 */
fun Task.timeProgress(now: Instant, zone: ZoneId): TaskTimeProgress {
    if (!hasValidSchedule()) {
        return TaskTimeProgress(0, 0, 0, 0f, when (status) {
            TaskStatus.COMPLETED -> TaskTimePhase.COMPLETED
            TaskStatus.FAILED -> TaskTimePhase.FAILED
            TaskStatus.PENDING -> TaskTimePhase.ENDED
        })
    }

    val start = startInstant(zone)
    val end = endInstant(zone)
    val total = java.time.Duration.between(start, end).seconds.coerceAtLeast(0)
    val phase = when (status) {
        TaskStatus.COMPLETED -> TaskTimePhase.COMPLETED
        TaskStatus.FAILED -> TaskTimePhase.FAILED
        TaskStatus.PENDING -> when {
            now >= end -> TaskTimePhase.ENDED
            now < start -> TaskTimePhase.UPCOMING
            else -> TaskTimePhase.ACTIVE
        }
    }
    val elapsed = when (phase) {
        TaskTimePhase.COMPLETED -> completedAt?.let {
            java.time.Duration.between(start, Instant.ofEpochMilli(it)).seconds.coerceIn(0, total)
        } ?: 0L
        TaskTimePhase.FAILED, TaskTimePhase.UPCOMING -> 0L
        TaskTimePhase.ENDED -> total
        TaskTimePhase.ACTIVE -> java.time.Duration.between(start, now).seconds.coerceIn(0, total)
    }
    val remaining = when (phase) {
        TaskTimePhase.UPCOMING, TaskTimePhase.ACTIVE -> java.time.Duration.between(now, end).let {
            (it.seconds + if (it.nano > 0) 1L else 0L).coerceAtLeast(0)
        }
        else -> 0L
    }
    val fraction = if (total > 0) (elapsed.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
    return TaskTimeProgress(total, remaining, elapsed, fraction, phase)
}
