package com.dayflow.app.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.dayflow.app.domain.Category
import com.dayflow.app.domain.Priority
import com.dayflow.app.domain.RepeatRule
import com.dayflow.app.domain.Subtask
import com.dayflow.app.domain.Task
import com.dayflow.app.domain.TaskStatus
import com.dayflow.app.domain.TaskWithSubtasks
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val color: Long
)

@Entity(
    tableName = "tasks",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["categoryId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("categoryId"), Index("startDate"), Index("status"), Index("reminderAt")]
)
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String,
    val startDate: Long,
    val endDate: Long,
    val priority: String,
    val categoryId: String?,
    val status: String,
    @ColumnInfo(name = "repeatRule") val repeatRule: String,
    val reminderAt: Long?,
    val notes: String,
    val failureReason: String,
    val completedAt: Long?,
    val reminderDelivered: Boolean = false,
    val startMinute: Int? = null,
    val endMinute: Int? = null,
    @ColumnInfo(defaultValue = "''") val reminderNote: String = ""
)

@Entity(
    tableName = "subtasks",
    foreignKeys = [
        ForeignKey(entity = TaskEntity::class, parentColumns = ["id"], childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("taskId")]
)
data class SubtaskEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val title: String,
    val completed: Boolean,
    val position: Int
)

data class TaskRow(
    @Embedded val task: TaskEntity,
    @Relation(parentColumn = "id", entityColumn = "taskId") val subtasks: List<SubtaskEntity>
)

@Dao
interface TaskDao {
    // Reject oversized exports before loading the full object graph.
    @Query("""
        SELECT (SELECT COALESCE(SUM(length(CAST(title AS BLOB)) + length(CAST(description AS BLOB))
            + length(CAST(notes AS BLOB)) + length(CAST(failureReason AS BLOB))
            + length(CAST(reminderNote AS BLOB)) + 100), 0) FROM tasks)
          + (SELECT COALESCE(SUM(length(CAST(title AS BLOB)) + 40), 0) FROM subtasks)
          + (SELECT COALESCE(SUM(length(CAST(name AS BLOB)) + 20), 0) FROM categories)
          + (SELECT COALESCE(SUM(length(CAST(details AS BLOB)) + length(CAST(note AS BLOB))
            + length(CAST(title AS BLOB)) + 50), 0) FROM history)
    """)
    suspend fun minimumExportBytes(): Long

    @Query("SELECT * FROM counter WHERE id=1")
    fun observeCounter(): Flow<Counter?>

    @Query("SELECT * FROM counter WHERE id=1")
    suspend fun counter(): Counter?

    @Upsert
    suspend fun putCounter(value: Counter)

    @Query("SELECT * FROM history ORDER BY updated DESC, due DESC")
    fun history(): Flow<List<Notice>>

    @Query("SELECT * FROM history ORDER BY updated DESC, due DESC")
    suspend fun notices(): List<Notice>

    @Upsert
    suspend fun record(value: Notice)

    @Query("DELETE FROM history")
    suspend fun clearHistory()

    @Query("UPDATE history SET state='CANCELLED', updated=:now WHERE taskId=:id AND state IN ('SCHEDULED','BLOCKED','FAILED')")
    suspend fun cancelHistory(id: String, now: Long)

    @Query("SELECT state FROM history WHERE taskId=:id AND due=:due")
    suspend fun noticeState(id: String, due: Long): String?


    @Transaction
    @Query("SELECT * FROM tasks ORDER BY startDate, endDate, title, id")
    fun observeTasks(): Flow<List<TaskRow>>

    @Query("SELECT * FROM categories ORDER BY name, id")
    fun observeCategories(): Flow<List<CategoryEntity>>

    @Transaction
    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun getTask(id: String): TaskRow?

    @Transaction
    @Query("SELECT * FROM tasks ORDER BY startDate, endDate, title, id")
    suspend fun getAllTasks(): List<TaskRow>

    @Query("SELECT * FROM categories ORDER BY name, id")
    suspend fun getAllCategories(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun getCategory(id: String): CategoryEntity?

    @Upsert
    suspend fun upsertTask(task: TaskEntity)

    @Upsert
    suspend fun upsertCategory(category: CategoryEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSubtasks(subtasks: List<SubtaskEntity>)

    @Query("DELETE FROM subtasks WHERE taskId = :taskId")
    suspend fun deleteSubtasks(taskId: String)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteTask(id: String)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun deleteCategory(id: String)

    @Query("DELETE FROM tasks")
    suspend fun clearTasks()

    @Query("DELETE FROM categories")
    suspend fun clearCategories()

    @Query("""
        SELECT * FROM tasks WHERE status = 'PENDING' AND reminderAt IS NOT NULL AND reminderDelivered = 0
        ORDER BY reminderAt, id LIMIT :limit
    """)
    suspend fun pendingReminders(limit: Int = DataLimits.MAX_PENDING_REMINDERS): List<TaskEntity>

    @Query("SELECT COUNT(*) FROM tasks WHERE status = 'PENDING' AND reminderAt IS NOT NULL AND reminderDelivered = 0")
    suspend fun countPendingReminders(): Int

    @Query("SELECT id FROM tasks WHERE status = 'PENDING' AND reminderAt IS NOT NULL AND reminderDelivered = 0")
    suspend fun pendingReminderIds(): List<String>

    @Query("""
        SELECT COUNT(*) FROM tasks WHERE status = 'PENDING' AND reminderAt IS NOT NULL AND reminderDelivered = 0
        AND (reminderAt < :time OR (reminderAt = :time AND id <= :id))
    """)
    suspend fun pendingReminderRank(id: String, time: Long): Int

    @Query("""
        UPDATE tasks SET reminderDelivered = 1
        WHERE id = :id AND status = 'PENDING' AND reminderAt = :expected
          AND reminderDelivered = 0
    """)
    suspend fun markDelivered(id: String, expected: Long): Int

}

@Database(entities = [TaskEntity::class, SubtaskEntity::class, CategoryEntity::class, Counter::class, Notice::class], version = 3, exportSchema = false)
abstract class TaskDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao

    companion object {
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE counter (id INTEGER NOT NULL PRIMARY KEY,
                    elapsed INTEGER NOT NULL, running INTEGER NOT NULL, utc INTEGER NOT NULL,
                    uptime INTEGER NOT NULL, boot INTEGER NOT NULL, uncertain INTEGER NOT NULL)""")
                db.execSQL("""CREATE TABLE history (taskId TEXT NOT NULL, due INTEGER NOT NULL,
                    title TEXT NOT NULL, details TEXT NOT NULL, note TEXT NOT NULL, state TEXT NOT NULL,
                    updated INTEGER NOT NULL, PRIMARY KEY(taskId,due))""")
                db.execSQL("""INSERT INTO history SELECT id,reminderAt,title,description,reminderNote,
                    'SCHEDULED',strftime('%s','now')*1000 FROM tasks WHERE status='PENDING'
                    AND reminderAt IS NOT NULL AND reminderDelivered=0""")
            }
        }

        /** Preserve tasks, categories, reminder state and subtasks from the initial app. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN startMinute INTEGER")
                db.execSQL("ALTER TABLE tasks ADD COLUMN endMinute INTEGER")
                db.execSQL("ALTER TABLE tasks ADD COLUMN reminderNote TEXT NOT NULL DEFAULT ''")
            }
        }
    }
}

internal fun Category.toEntity() = CategoryEntity(id, name, color)
internal fun CategoryEntity.toDomain() = Category(id = id, name = name, color = color)

internal fun Task.toEntity(delivered: Boolean = false) = TaskEntity(
    id, title, description, startDate, endDate, priority.name, categoryId, status.name,
    repeat.name, reminderAt, notes, failureReason, completedAt, delivered, startMinute, endMinute, reminderNote
)

internal fun TaskEntity.toDomain() = Task(
    id = id, title = title, description = description, startDate = startDate, endDate = endDate,
    priority = Priority.valueOf(priority), categoryId = categoryId, status = TaskStatus.valueOf(status),
    repeat = RepeatRule.valueOf(repeatRule), reminderAt = reminderAt, notes = notes,
    failureReason = failureReason, completedAt = completedAt,
    startMinute = startMinute, endMinute = endMinute, reminderNote = reminderNote
)

internal fun TaskRow.toDomain() = TaskWithSubtasks(
    task = task.toDomain(),
    subtasks = subtasks.sortedBy { it.position }.map {
        Subtask(id = it.id, taskId = it.taskId, title = it.title, completed = it.completed)
    }
)

internal fun TaskWithSubtasks.subtaskEntities() = subtasks.mapIndexed { index, subtask ->
    SubtaskEntity(subtask.id, task.id, subtask.title, subtask.completed, index)
}
