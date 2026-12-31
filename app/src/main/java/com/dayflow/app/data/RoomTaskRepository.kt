package com.dayflow.app.data

import androidx.room.withTransaction
import com.dayflow.app.domain.Category
import com.dayflow.app.domain.RepeatRule
import com.dayflow.app.domain.Subtask
import com.dayflow.app.domain.Task
import com.dayflow.app.domain.TaskRepository
import com.dayflow.app.domain.TaskStatus
import com.dayflow.app.domain.TaskWithSubtasks
import com.dayflow.app.domain.endInstant
import com.dayflow.app.reminders.ReminderScheduler
import com.dayflow.app.reminders.reminderStateMutex
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock

@Singleton
class RoomTaskRepository @Inject constructor(
    private val database: TaskDatabase,
    private val dao: TaskDao,
    private val scheduler: ReminderScheduler,
    private val clock: DeviceClock
) : TaskRepository {
    private val writeLock = reminderStateMutex

    override val tasks: Flow<List<TaskWithSubtasks>> = dao.observeTasks().map { rows -> rows.map { it.toDomain() } }
    override val categories: Flow<List<Category>> = dao.observeCategories().map { rows -> rows.map { it.toDomain() } }

    override suspend fun save(item: TaskWithSubtasks) {
        writeLock.withLock {
            val changedIds = database.withTransaction {
                val previousReminderCount = dao.countPendingReminders()
                val priorRow = dao.getTask(item.task.id)
                val task = normalizeStatus(item.task, priorRow?.task?.toDomain())
                val normalized = TaskWithSubtasks(
                    task = task, subtasks = item.subtasks.map { it.copy(taskId = task.id) }
                )
                DataLimits.checkItem(normalized)
                task.categoryId?.let {
                    require(dao.getCategory(it) != null) { "Category no longer exists" }
                }
                val sameReminder = priorRow?.task?.let { old ->
                    old.reminderAt == task.reminderAt && old.status == TaskStatus.PENDING.name &&
                        task.status == TaskStatus.PENDING
                } == true
                if (!sameReminder) dao.cancelHistory(task.id, System.currentTimeMillis())
                persist(normalized, sameReminder && priorRow?.task?.reminderDelivered == true)
                val affected = mutableSetOf(task.id)
                if (task.status != TaskStatus.PENDING && (priorRow == null || priorRow.task.status == TaskStatus.PENDING.name)) {
                    createSuccessor(normalized)?.let(affected::add)
                } else if (task.status == TaskStatus.PENDING && priorRow != null && priorRow.task.status != TaskStatus.PENDING.name) {
                    removeUntouchedSuccessor(priorRow.toDomain())?.let(affected::add)
                }
                DataLimits.checkReminderCount(previousReminderCount, dao.countPendingReminders())
                affected
            }
            changedIds.forEach { syncReminder(it) }
        }
    }

    override suspend fun delete(id: String) {
        writeLock.withLock {
            DataLimits.checkId(id)
            database.withTransaction {
                dao.cancelHistory(id, System.currentTimeMillis())
                dao.deleteTask(id)
            }
            scheduler.cancel(id, dismiss = true)
        }
    }

    override suspend fun updateStatus(id: String, status: TaskStatus, reason: String) {
        writeLock.withLock {
            val changedIds = database.withTransaction {
                val row = dao.getTask(id) ?: return@withTransaction emptySet()
                val previousReminderCount = dao.countPendingReminders()
                val old = row.toDomain()
                val updated = normalizeStatus(old.task.copy(
                    status = status, failureReason = if (status == TaskStatus.FAILED) reason else ""
                ), old.task)
                val item = old.copy(task = updated)
                DataLimits.checkItem(item)
                val sameStatus = old.task.status == updated.status
                if (!sameStatus) dao.cancelHistory(id, System.currentTimeMillis())
                persist(item, sameStatus && row.task.reminderDelivered)
                val affected = mutableSetOf(id)
                if (old.task.status == TaskStatus.PENDING && status != TaskStatus.PENDING) {
                    createSuccessor(item)?.let(affected::add)
                } else if (old.task.status != TaskStatus.PENDING && status == TaskStatus.PENDING) {
                    removeUntouchedSuccessor(old)?.let(affected::add)
                }
                DataLimits.checkReminderCount(previousReminderCount, dao.countPendingReminders())
                affected
            }
            changedIds.forEach { syncReminder(it) }
        }
    }

    override suspend fun saveCategory(category: Category) {
        writeLock.withLock {
            DataLimits.checkCategory(category)
            dao.upsertCategory(category.toEntity())
        }
    }

    override suspend fun deleteCategory(id: String) {
        writeLock.withLock {
            DataLimits.checkId(id)
            dao.deleteCategory(id) // Foreign key SET NULL leaves the tasks intact.
        }
    }

    override suspend fun reconcileReminders() {
        withContext(Dispatchers.IO) {
            writeLock.withLock {
                database.withTransaction {
                    dao.counter()?.let { if (it.running) dao.putCounter(it.at(clock.now())) }
                }
                scheduler.ensurePeriodicWork()
                dao.pendingReminders().forEach { task ->
                    scheduler.schedule(task.id, requireNotNull(task.reminderAt), replaceWork = false)
                }
            }
        }
    }

    override suspend fun exportJson(): String {
        val snapshot = database.withTransaction {
            if (dao.minimumExportBytes() > DataLimits.MAX_JSON_BYTES) throw BackupLimitException()
            BackupSnapshot(dao.getAllTasks().map { it.toDomain() }, dao.getAllCategories().map { it.toDomain() },
                (dao.counter() ?: Counter()).at(clock.now()).copy(boot = -1, uptime = 0), dao.notices())
        }
        return withContext(Dispatchers.Default) { BackupCodec.encode(snapshot).also(BackupCodec::checkSize) }
    }

    override suspend fun importJson(json: String) {
        // Decode and validate the entire import before touching existing data.
        val snapshot = withContext(Dispatchers.Default) { BackupCodec.decode(json) }
        withContext(Dispatchers.IO) {
            writeLock.withLock {
                val now = System.currentTimeMillis()
                DataLimits.checkRestoredReminders(snapshot, now)
                val previousIds = database.withTransaction {
                    val previous = dao.pendingReminderIds()
                    dao.clearTasks()
                    dao.clearCategories()
                    snapshot.categories.forEach { dao.upsertCategory(it.toEntity()) }
                    snapshot.counter?.let { dao.putCounter(it.at(clock.now())) }
                    snapshot.history?.let { rows ->
                        dao.clearHistory()
                        rows.forEach {
                            val expired = it.due <= now && it.state == Delivery.SCHEDULED.name
                            dao.record(if (expired) it.copy(state = Delivery.EXPIRED.name) else it)
                        }
                    } ?: previous.forEach { dao.cancelHistory(it, now) }
                    snapshot.tasks.forEach { persist(it, DataLimits.restoreReminderDelivered(it.task, now)) }
                    previous
                }
                previousIds.forEach { scheduler.cancel(it, dismiss = false) }
                scheduler.dismissAll()
                dao.pendingReminders().forEach { scheduler.schedule(it.id, requireNotNull(it.reminderAt)) }
                scheduler.ensurePeriodicWork()
            }
        }
    }

    private suspend fun persist(item: TaskWithSubtasks, delivered: Boolean) {
        val entity = item.task.toEntity(delivered)
        dao.upsertTask(entity)
        if (!delivered && entity.status == TaskStatus.PENDING.name && entity.reminderAt != null) {
            val state = dao.noticeState(entity.id, entity.reminderAt)
            val delivery = when (state) {
                "BLOCKED" -> Delivery.BLOCKED
                "FAILED" -> Delivery.FAILED
                else -> Delivery.SCHEDULED
            }
            dao.record(entity.notice(delivery))
        }
        dao.deleteSubtasks(item.task.id)
        val entities = item.subtaskEntities()
        if (entities.isNotEmpty()) dao.insertSubtasks(entities)
    }

    private suspend fun syncReminder(id: String) {
        val row = dao.getTask(id)?.task
        if (row == null || row.status != TaskStatus.PENDING.name || row.reminderAt == null) {
            scheduler.cancel(id, dismiss = true)
        } else if (row.reminderDelivered) {
            scheduler.cancel(id, dismiss = false)
        } else if (dao.pendingReminderRank(id, row.reminderAt) <= DataLimits.MAX_PENDING_REMINDERS) {
            scheduler.schedule(id, row.reminderAt)
        } else {
            // Bound new scheduling for legacy databases that exceeded the new limit.
            scheduler.cancel(id, dismiss = false)
        }
    }

    private fun normalizeStatus(task: Task, previous: Task?): Task = when (task.status) {
        TaskStatus.COMPLETED -> task.copy(
            failureReason = "", completedAt = task.completedAt ?: previous?.completedAt ?: System.currentTimeMillis()
        )
        TaskStatus.FAILED -> task.copy(completedAt = null)
        TaskStatus.PENDING -> task.copy(completedAt = null, failureReason = "")
    }

    private suspend fun createSuccessor(item: TaskWithSubtasks): String? {
        val successor = nextOccurrence(item) ?: return null
        // Reopening and completing again must not create duplicate recurring tasks.
        if (dao.getTask(successor.task.id) != null) return null
        // Do not generate dates outside the app's supported, importable date range.
        if (runCatching { DataLimits.checkItem(successor) }.isFailure) return null
        persist(successor, false)
        return successor.task.id
    }

    private suspend fun removeUntouchedSuccessor(item: TaskWithSubtasks): String? {
        val expected = nextOccurrence(item) ?: return null
        val actual = dao.getTask(expected.task.id)?.toDomain()
        if (actual != expected) return null
        dao.cancelHistory(expected.task.id, System.currentTimeMillis())
        dao.deleteTask(expected.task.id)
        return expected.task.id
    }
}

/** Advance a completed occurrence by calendar dates without mutating the original. */
internal fun nextOccurrence(item: TaskWithSubtasks, zone: ZoneId = ZoneId.systemDefault()): TaskWithSubtasks? {
    val old = item.task
    val start = LocalDate.ofEpochDay(old.startDate)
    val nextStart = when (old.repeat) {
        RepeatRule.NONE -> return null
        RepeatRule.DAILY -> start.plusDays(1)
        RepeatRule.WEEKLY -> start.plusWeeks(1)
        RepeatRule.MONTHLY -> start.plusMonths(1)
    }
    val delta = nextStart.toEpochDay() - old.startDate
    val id = derivedId("occurrence:${old.id}:${nextStart.toEpochDay()}")
    val successor = old.copy(
        id = id, startDate = nextStart.toEpochDay(), endDate = old.endDate + delta,
        status = TaskStatus.PENDING, reminderAt = null, failureReason = "", completedAt = null
    )
    val reminder = old.reminderAt?.let {
        // A reminder at the previous deadline must follow the new deadline across DST gaps.
        if (it == old.endInstant(zone).toEpochMilli()) successor.endInstant(zone).toEpochMilli()
        else Instant.ofEpochMilli(it).atZone(zone).plusDays(delta).toInstant().toEpochMilli()
    }
    val task = successor.copy(reminderAt = reminder)
    return TaskWithSubtasks(task, item.subtasks.map { subtask ->
        Subtask(id = derivedId("subtask:$id:${subtask.id}"), taskId = id,
            title = subtask.title, completed = false)
    })
}

private fun derivedId(value: String): String =
    UUID.nameUUIDFromBytes(value.toByteArray(StandardCharsets.UTF_8)).toString()
