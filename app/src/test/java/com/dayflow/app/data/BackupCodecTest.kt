package com.dayflow.app.data

import com.dayflow.app.domain.Category
import com.dayflow.app.domain.Subtask
import com.dayflow.app.domain.Task
import com.dayflow.app.domain.TaskWithSubtasks
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCodecTest {
    private val day = LocalDate.of(2024, 7, 20).toEpochDay()
    private val category = Category(id = "category", name = "العمل", color = 0xFF00796BL)
    private val task = Task(id = "parent", title = "مهمة / Task", startDate = day, endDate = day + 1,
        description = "quote: \" and braces { [ ] }",
        categoryId = category.id, notes = "ملاحظة")
    private val item = TaskWithSubtasks(task, listOf(Subtask(id = "subtask", taskId = task.id, title = "step")))
    private val snapshot = BackupSnapshot(listOf(item), listOf(category))

    @Test
    fun roundTripPreservesArabicAndRelations() {
        val json = BackupCodec.encode(snapshot)
        assertEquals(snapshot, BackupCodec.decode(json))
    }

    @Test
    fun invalidCategoryReferenceRejected() {
        val missing = snapshot.copy(categories = emptyList())
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decode(BackupCodec.encode(missing))
        }
    }

    @Test
    fun duplicateTaskIdRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decode(BackupCodec.encode(snapshot.copy(tasks = listOf(item, item))))
        }
    }

    @Test
    fun duplicateSubtaskIdRejectedAcrossTasks() {
        val second = TaskWithSubtasks(task.copy(id = "second"), listOf(item.subtasks.single().copy(taskId = "second")))
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decode(BackupCodec.encode(snapshot.copy(tasks = listOf(item, second))))
        }
    }

    @Test
    fun nestingAndTrailingPayloadRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decode("[".repeat(24) + "]".repeat(24))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decode(BackupCodec.encode(snapshot) + "{}")
        }
    }

    @Test
    fun invalidSubtaskAssociationRejected() {
        val wrong = item.copy(subtasks = listOf(item.subtasks.single().copy(taskId = "other")))
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decode(BackupCodec.encode(snapshot.copy(tasks = listOf(wrong))))
        }
    }

    @Test
    fun commentsAndRawControlCharactersRejected() {
        val json = BackupCodec.encode(snapshot)
        assertThrows(IllegalStateException::class.java) { BackupCodec.decode("# comment\n" + json) }
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(json + '\u0000' + "{}") }
        val rawControl = json.replace("مهمة", "مهمة\u0001")
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(rawControl) }
    }

    @Test
    fun invalidIntegerTypeRejected() {
        val root = JSONObject(BackupCodec.encode(snapshot))
        root.getJSONArray("tasks").getJSONObject(0).put("startDate", day.toString())
        assertThrows(IllegalStateException::class.java) { BackupCodec.decode(root.toString()) }
    }
}
