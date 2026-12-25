package com.dayflow.app.data

import com.dayflow.app.domain.Category
import com.dayflow.app.domain.Priority
import com.dayflow.app.domain.RepeatRule
import com.dayflow.app.domain.Subtask
import com.dayflow.app.domain.Task
import com.dayflow.app.domain.TaskStatus
import com.dayflow.app.domain.TaskWithSubtasks
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal data class BackupSnapshot(
    val tasks: List<TaskWithSubtasks>,
    val categories: List<Category>
)

// Limits bound imported data and avoid accepting invalid entity references.
internal object DataLimits {
    const val MAX_JSON_CHARS = 5_000_000
    const val MAX_JSON_BYTES = 5_000_000
    const val MAX_TASKS = 10_000
    const val MAX_CATEGORIES = 1_000
    const val MAX_SUBTASKS = 100
    const val MAX_TITLE = 200
    const val MAX_TEXT = 10_000
    private val idPattern = Regex("[a-zA-Z0-9_-]{1,128}")
    private val minDate = LocalDate.of(1900, 1, 1).toEpochDay()
    private val maxDate = LocalDate.of(2200, 12, 31).toEpochDay()
    private const val MAX_MILLIS = 7_289_654_400_000L // a bounded future epoch timestamp

    fun checkId(id: String) = require(idPattern.matches(id)) { "Invalid identifier" }

    fun checkName(name: String) =
        require(name.isNotBlank() && name.length <= MAX_TITLE) { "Invalid name or title" }

    fun checkCategory(category: Category) {
        checkId(category.id)
        checkName(category.name)
        require(category.color in Int.MIN_VALUE.toLong()..0xFFFFFFFFL) { "Invalid category color" }
    }

    fun checkItem(item: TaskWithSubtasks) {
        val task = item.task
        checkId(task.id)
        checkName(task.title)
        require(task.startDate in minDate..maxDate && task.endDate in task.startDate..maxDate) {
            "Invalid date range"
        }
        require(listOf(task.description, task.notes, task.failureReason).all { it.length <= MAX_TEXT }) {
            "Task details are too long"
        }
        task.categoryId?.let(::checkId)
        require(task.reminderAt == null || task.reminderAt in 0L..MAX_MILLIS) { "Invalid reminder" }
        require(task.completedAt == null || task.completedAt in 0L..MAX_MILLIS) { "Invalid completion time" }
        require(item.subtasks.size <= MAX_SUBTASKS) { "Too many subtasks" }
        val subtaskIds = HashSet<String>()
        item.subtasks.forEach {
            checkId(it.id)
            checkName(it.title)
            require(it.taskId == task.id) { "Invalid subtask association" }
            require(subtaskIds.add(it.id)) { "Duplicate subtask identifier" }
        }
    }
}

internal object BackupCodec {
    fun encode(snapshot: BackupSnapshot): String {
        require(snapshot.tasks.size <= DataLimits.MAX_TASKS &&
            snapshot.categories.size <= DataLimits.MAX_CATEGORIES) { "Backup contains too many records" }
        val categories = JSONArray()
        snapshot.categories.forEach { category ->
            categories.put(JSONObject().put("id", category.id).put("name", category.name).put("color", category.color))
        }
        val tasks = JSONArray()
        snapshot.tasks.forEach { item ->
            val task = item.task
            val subtasks = JSONArray()
            item.subtasks.forEach { subtask ->
                subtasks.put(JSONObject().put("id", subtask.id).put("taskId", subtask.taskId)
                    .put("title", subtask.title).put("completed", subtask.completed))
            }
            tasks.put(JSONObject()
                .put("id", task.id)
                .put("title", task.title)
                .put("description", task.description)
                .put("startDate", task.startDate)
                .put("endDate", task.endDate)
                .put("priority", task.priority.name)
                .put("categoryId", task.categoryId ?: JSONObject.NULL)
                .put("status", task.status.name)
                .put("repeat", task.repeat.name)
                .put("reminderAt", task.reminderAt ?: JSONObject.NULL)
                .put("notes", task.notes)
                .put("failureReason", task.failureReason)
                .put("completedAt", task.completedAt ?: JSONObject.NULL)
                .put("subtasks", subtasks))
        }
        return JSONObject().put("schemaVersion", 1).put("categories", categories).put("tasks", tasks).toString()
    }

    fun decode(json: String): BackupSnapshot {
        checkSize(json)
        checkNesting(json)
        val input = JSONTokener(json)
        val root = input.nextValue() as? JSONObject ?: error("Invalid backup")
        require(input.nextClean() == '\u0000') { "Unexpected data after backup" }
        require(root.integer("schemaVersion") == 1L) { "Unsupported backup version" }

        val categoryArray = root.getJSONArray("categories")
        val taskArray = root.getJSONArray("tasks")
        require(categoryArray.length() <= DataLimits.MAX_CATEGORIES) { "Too many categories" }
        require(taskArray.length() <= DataLimits.MAX_TASKS) { "Too many tasks" }

        val ids = HashSet<String>()
        val categories = (0 until categoryArray.length()).map { index ->
            val objectValue = categoryArray.getJSONObject(index)
            val category = Category(
                id = objectValue.string("id"), name = objectValue.string("name"),
                color = objectValue.integer("color")
            )
            DataLimits.checkCategory(category)
            require(ids.add(category.id)) { "Duplicate category identifier" }
            category
        }
        val taskIds = HashSet<String>()
        val subtaskIds = HashSet<String>()
        val tasks = (0 until taskArray.length()).map { index ->
            val o = taskArray.getJSONObject(index)
            val task = Task(
                id = o.string("id"), title = o.string("title"), description = o.string("description"),
                startDate = o.integer("startDate"), endDate = o.integer("endDate"),
                priority = Priority.valueOf(o.string("priority")), categoryId = o.nullableString("categoryId"),
                status = TaskStatus.valueOf(o.string("status")), repeat = RepeatRule.valueOf(o.string("repeat")),
                reminderAt = o.nullableInteger("reminderAt"), notes = o.string("notes"),
                failureReason = o.string("failureReason"), completedAt = o.nullableInteger("completedAt")
            )
            require(taskIds.add(task.id)) { "Duplicate task identifier" }
            require(task.categoryId == null || task.categoryId in ids) { "Unknown category" }
            val array = o.getJSONArray("subtasks")
            require(array.length() <= DataLimits.MAX_SUBTASKS) { "Too many subtasks" }
            val subtasks = (0 until array.length()).map { subIndex ->
                val s = array.getJSONObject(subIndex)
                val complete = s.get("completed") as? Boolean ?: error("Invalid subtask state")
                val subtask = Subtask(id = s.string("id"), taskId = s.string("taskId"),
                    title = s.string("title"), completed = complete)
                require(subtaskIds.add(subtask.id)) { "Duplicate subtask identifier" }
                subtask
            }
            TaskWithSubtasks(task = task, subtasks = subtasks).also(DataLimits::checkItem)
        }
        return BackupSnapshot(tasks, categories)
    }

    fun checkSize(json: String) {
        require(json.length <= DataLimits.MAX_JSON_CHARS &&
            json.toByteArray(Charsets.UTF_8).size <= DataLimits.MAX_JSON_BYTES) { "Backup is too large" }
    }

    // Bound recursion before passing any untrusted input to the platform JSON parser.
    private fun checkNesting(json: String) {
        val brackets = ArrayDeque<Char>()
        var inString = false
        var escape = false
        for (c in json) {
            require(c.code >= 0x20 || (!inString && (c == '\t' || c == '\n' || c == '\r'))) {
                "Invalid control character in backup"
            }
            if (inString) {
                if (escape) escape = false
                else if (c == '\\') escape = true
                else if (c == '"') inString = false
            } else when (c) {
                '"' -> inString = true
                '{', '[' -> {
                    brackets.addLast(c)
                    require(brackets.size <= 16) { "Backup is nested too deeply" }
                }
                '}', ']' -> {
                    val expected = if (c == '}') '{' else '['
                    require(brackets.removeLastOrNull() == expected) { "Invalid backup structure" }
                }
                '\'', '/', '#' -> error("Invalid JSON syntax")
            }
        }
        require(!inString && brackets.isEmpty()) { "Invalid backup structure" }
    }

    private fun JSONObject.string(key: String): String =
        get(key) as? String ?: error("Invalid text field")
    private fun JSONObject.nullableString(key: String): String? =
        if (get(key) === JSONObject.NULL) null else string(key)
    private fun JSONObject.integer(key: String): Long = when (val value = get(key)) {
        is Int -> value.toLong()
        is Long -> value
        else -> error("Invalid integer field")
    }
    private fun JSONObject.nullableInteger(key: String): Long? =
        if (get(key) === JSONObject.NULL) null else integer(key)
}
