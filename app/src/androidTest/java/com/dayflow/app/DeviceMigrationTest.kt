package com.dayflow.app

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dayflow.app.data.TaskDatabase
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Build a real version-1 schema, open it through Room v3, and prove existing rows survive. */
@RunWith(AndroidJUnit4::class)
class DeviceMigrationTest {
    @Test fun versionOneMigratesWithoutDroppingTasksOrReminderState() = runBlocking {
        withContext(Dispatchers.IO) {
            val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
            val name = "legacy-migration-${UUID.randomUUID()}.db"
            val path = context.getDatabasePath(name)
            path.parentFile?.mkdirs()
            val day = LocalDate.of(2024, 7, 21).toEpochDay()
            try {
                SQLiteDatabase.openOrCreateDatabase(path, null).use { legacy ->
                    legacy.execSQL("""
                        CREATE TABLE categories (
                            id TEXT NOT NULL, name TEXT NOT NULL, color INTEGER NOT NULL,
                            PRIMARY KEY(id)
                        )
                    """.trimIndent())
                    legacy.execSQL("""
                        CREATE TABLE tasks (
                            id TEXT NOT NULL, title TEXT NOT NULL, description TEXT NOT NULL,
                            startDate INTEGER NOT NULL, endDate INTEGER NOT NULL, priority TEXT NOT NULL,
                            categoryId TEXT, status TEXT NOT NULL, repeatRule TEXT NOT NULL,
                            reminderAt INTEGER, notes TEXT NOT NULL, failureReason TEXT NOT NULL,
                            completedAt INTEGER, reminderDelivered INTEGER NOT NULL, PRIMARY KEY(id),
                            FOREIGN KEY(categoryId) REFERENCES categories(id) ON UPDATE NO ACTION ON DELETE SET NULL
                        )
                    """.trimIndent())
                    listOf("categoryId", "startDate", "status", "reminderAt").forEach { column ->
                        legacy.execSQL("CREATE INDEX index_tasks_$column ON tasks($column)")
                    }
                    legacy.execSQL("""
                        CREATE TABLE subtasks (
                            id TEXT NOT NULL, taskId TEXT NOT NULL, title TEXT NOT NULL,
                            completed INTEGER NOT NULL, position INTEGER NOT NULL, PRIMARY KEY(id),
                            FOREIGN KEY(taskId) REFERENCES tasks(id) ON UPDATE NO ACTION ON DELETE CASCADE
                        )
                    """.trimIndent())
                    legacy.execSQL("CREATE INDEX index_subtasks_taskId ON subtasks(taskId)")
                    legacy.execSQL("INSERT INTO categories VALUES ('legacyCategory', 'العمل', 123)")
                    legacy.execSQL("""
                        INSERT INTO tasks VALUES (
                            'legacyTask', 'مهمة سابقة', 'Description', $day, ${day + 2}, 'MEDIUM',
                            'legacyCategory', 'PENDING', 'WEEKLY', 1721520000000,
                            'Previous notes', '', NULL, 1
                        )
                    """.trimIndent())
                    legacy.execSQL("INSERT INTO subtasks VALUES ('legacyChild', 'legacyTask', 'Child', 1, 0)")
                    legacy.version = 1
                }
                val migrated = Room.databaseBuilder(context, TaskDatabase::class.java, name)
                    .addMigrations(TaskDatabase.MIGRATION_1_2, TaskDatabase.MIGRATION_2_3).build()
                try {
                    val row = requireNotNull(migrated.taskDao().getTask("legacyTask"))
                    assertEquals(3, migrated.openHelper.writableDatabase.version)
                    assertEquals("مهمة سابقة", row.task.title)
                    assertEquals("Previous notes", row.task.notes)
                    assertEquals(day, row.task.startDate)
                    assertEquals(day + 2, row.task.endDate)
                    assertEquals("legacyCategory", row.task.categoryId)
                    assertTrue(row.task.reminderDelivered)
                    assertNull(row.task.startMinute)
                    assertNull(row.task.endMinute)
                    assertEquals("", row.task.reminderNote)
                    assertEquals("legacyChild", row.subtasks.single().id)
                    assertTrue(row.subtasks.single().completed)
                    assertEquals("العمل", migrated.taskDao().getCategory("legacyCategory")?.name)
                } finally {
                    migrated.close()
                }
            } finally {
                context.deleteDatabase(name)
            }
        }
    }
}
