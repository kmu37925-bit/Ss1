package com.dayflow.app

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.security.NetworkSecurityPolicy
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dayflow.app.data.RoomTaskRepository
import com.dayflow.app.data.TaskDatabase
import com.dayflow.app.domain.Category
import com.dayflow.app.domain.Subtask
import com.dayflow.app.domain.Task
import com.dayflow.app.domain.TaskWithSubtasks
import com.dayflow.app.reminders.ReminderEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceSecurityTest {
    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext

    @Suppress("DEPRECATION")
    @Test
    fun installedPackageHasNoNetworkOrStoragePermissionsAndPrivateReceivers() {
        // Query Android's installed/merged manifest, not the source manifest.
        val pm = context.packageManager
        val info = pm.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_RECEIVERS or PackageManager.GET_ACTIVITIES
        )
        val permissions = info.requestedPermissions.orEmpty().toSet()
        val forbidden = setOf(
            Manifest.permission.INTERNET,
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.SCHEDULE_EXACT_ALARM",
            "android.permission.USE_EXACT_ALARM"
        )
        assertTrue("Unexpected installed permissions: ${forbidden intersect permissions}",
            (forbidden intersect permissions).isEmpty())
        assertEquals(PackageManager.PERMISSION_DENIED,
            pm.checkPermission(Manifest.permission.INTERNET, context.packageName))
        assertFalse(NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted)
        assertFalse((requireNotNull(info.applicationInfo).flags and ApplicationInfo.FLAG_ALLOW_BACKUP) != 0)

        val packageName = context.packageName
        val receivers = requireNotNull(info.receivers).associateBy { it.name }
        listOf("ReminderReceiver", "ReminderRescheduleReceiver").forEach { className ->
            val receiver = receivers["$packageName.reminders.$className"]
            assertNotNull("Missing installed receiver $className", receiver)
            assertFalse("$className is exported", requireNotNull(receiver).exported)
        }
        val exportedOwnActivities = info.activities.orEmpty()
            .filter { it.exported }.map { it.name }
        assertEquals(listOf("$packageName.MainActivity"), exportedOwnActivities)
    }

    @Test
    fun malformedOrInvalidRestorePreservesExistingRowsAndValidBackupPersistsToDisk() = runBlocking {
        withTimeout(25_000) {
            // A temporary, real Room/SQLite file. Never replace the app's actual tasks or categories.
            val name = "device-audit-${UUID.randomUUID()}.db"
            val scheduler = EntryPointAccessors.fromApplication(context, ReminderEntryPoint::class.java).scheduler()
            fun open() = Room.databaseBuilder(context, TaskDatabase::class.java, name).build()
            val category = Category(name = "Audit category", color = 0xFF006A60L)
            val today = LocalDate.now().toEpochDay()
            val task = Task(title = "Quoted ' title ; --", startDate = today, endDate = today + 2, categoryId = category.id)
            val item = TaskWithSubtasks(task, listOf(Subtask(taskId = task.id, title = "Child", completed = true)))
            try {
                withDatabase(open()) { db ->
                    val repo = RoomTaskRepository(db, db.taskDao(), scheduler, com.dayflow.app.data.DeviceClock(context))
                    repo.saveCategory(category)
                    repo.save(item)
                    val timer = com.dayflow.app.data.Counter(elapsed = 7200, utc = System.currentTimeMillis())
                    db.taskDao().putCounter(timer)
                    val snapshot = repo.exportJson()
                    val password = "test-only-password".toCharArray()
                    val encrypted = com.dayflow.app.data.Vault.seal(snapshot.toByteArray(), password)
                    val recovered = com.dayflow.app.data.Vault.open(encrypted, password).decodeToString()
                    assertEquals(snapshot, recovered)

                    // A valid first record followed by an invalid duplicate or orphan must not erase rows.
                    val duplicate = JSONObject(snapshot).apply {
                        getJSONArray("tasks").put(JSONObject(getJSONArray("tasks").getJSONObject(0).toString()))
                    }.toString()
                    val missingCategory = JSONObject(snapshot).apply {
                        getJSONArray("tasks").getJSONObject(0).put("categoryId", "missing-category")
                    }.toString()
                    val excessiveReminders = JSONObject(snapshot).apply {
                        val tasks = getJSONArray("tasks")
                        val template = tasks.getJSONObject(0).toString()
                        val tomorrow = System.currentTimeMillis() + 86_400_000L
                        for (index in 1..201) {
                            tasks.put(JSONObject(template)
                                .put("id", "audit-pending-$index")
                                .put("reminderAt", tomorrow)
                                .put("subtasks", org.json.JSONArray()))
                        }
                    }.toString()
                    for (invalid in listOf(snapshot.dropLast(1), snapshot + " garbage", duplicate,
                        missingCategory, excessiveReminders)) {
                        try {
                            repo.importJson(invalid)
                            fail("Invalid backup accepted")
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Expected validation failure; do not swallow assertion failures.
                        }
                        assertEquals(listOf(item), repo.tasks.first())
                        assertEquals(listOf(category), repo.categories.first())
                    }
                    repo.delete(task.id)
                    assertTrue(repo.tasks.first().isEmpty())
                    db.taskDao().putCounter(com.dayflow.app.data.Counter())
                    repo.importJson(recovered)
                    assertEquals(7200L, db.taskDao().counter()?.elapsed)
                    assertEquals(listOf(item), repo.tasks.first())
                    assertEquals(listOf(category), repo.categories.first())
                }

                // Reopen the SQLite file rather than merely relying on a Flow/ViewModel cache.
                withDatabase(open()) { db ->
                    val repo = RoomTaskRepository(db, db.taskDao(), scheduler, com.dayflow.app.data.DeviceClock(context))
                    assertEquals(listOf(item), repo.tasks.first())
                    assertEquals(listOf(category), repo.categories.first())
                    repo.delete(task.id)
                    assertEquals(7200L, db.taskDao().counter()?.elapsed)
                    repo.deleteCategory(category.id)
                }
            } finally {
                context.deleteDatabase(name)
            }
        }
    }

    private suspend fun withDatabase(db: TaskDatabase, block: suspend (TaskDatabase) -> Unit) {
        try { block(db) } finally { db.close() }
    }
}
