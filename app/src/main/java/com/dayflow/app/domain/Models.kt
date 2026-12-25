package com.dayflow.app.domain

import java.time.LocalDate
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
    val completedAt: Long? = null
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

fun Task.includesDay(day: Long): Boolean = day in startDate..endDate
fun Task.dayCount(): Long = if (endDate >= startDate) endDate - startDate + 1 else 0
fun nextRepeatDate(day: Long, repeat: RepeatRule): Long? = when (repeat) {
    RepeatRule.NONE -> null
    RepeatRule.DAILY -> LocalDate.ofEpochDay(day).plusDays(1).toEpochDay()
    RepeatRule.WEEKLY -> LocalDate.ofEpochDay(day).plusWeeks(1).toEpochDay()
    RepeatRule.MONTHLY -> LocalDate.ofEpochDay(day).plusMonths(1).toEpochDay()
}

fun completionPercent(tasks: List<TaskWithSubtasks>): Int {
    return if (tasks.isEmpty()) 0 else (tasks.count { it.task.status == TaskStatus.COMPLETED } * 100 / tasks.size)
}
