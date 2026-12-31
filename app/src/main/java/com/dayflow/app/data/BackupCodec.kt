package com.dayflow.app.data

import com.dayflow.app.domain.Category
import com.dayflow.app.domain.Priority
import com.dayflow.app.domain.RepeatRule
import com.dayflow.app.domain.Subtask
import com.dayflow.app.domain.Task
import com.dayflow.app.domain.TaskStatus
import com.dayflow.app.domain.TaskWithSubtasks
import com.dayflow.app.domain.hasValidSchedule
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal data class BackupSnapshot(
    val tasks: List<TaskWithSubtasks>,
    val categories: List<Category>,
    val counter: Counter? = null,
    val history: List<Notice>? = null
)

internal class ReminderLimitExceededException : IllegalArgumentException("Too many active reminders")

// Limits bound imported data and avoid accepting invalid entity references.
internal object DataLimits {
    const val MAX_JSON_CHARS = 5_000_000
    const val MAX_JSON_BYTES = 5_000_000
    const val MAX_TASKS = 10_000
    const val MAX_CATEGORIES = 1_000
    const val MAX_PENDING_REMINDERS = 200
    const val MAX_SUBTASKS = 100
    const val MAX_TITLE = 200
    const val MAX_TEXT = 10_000
    const val MAX_REMINDER_NOTE = 1000
    private val idPattern = Regex("[a-zA-Z0-9_-]{1,128}")
    private val minDate = LocalDate.of(1900, 1, 1).toEpochDay()
    private val maxDate = LocalDate.of(2200, 12, 31).toEpochDay()
    private const val MAX_MILLIS = 7_289_827_200_000L // 2201-01-03 UTC; accommodates late-zone end-of-day deadlines

    fun isValidReminderAt(value: Long): Boolean = value in 0L..MAX_MILLIS

    fun checkId(id: String) = require(idPattern.matches(id)) { "Invalid identifier" }

    fun checkName(name: String) =
        require(name.isNotBlank() && name.length <= MAX_TITLE) { "Invalid name or title" }

    fun checkCategory(category: Category) {
        checkId(category.id)
        checkName(category.name)
        require(category.color in Int.MIN_VALUE.toLong()..0xFFFFFFFFL) { "Invalid category color" }
    }

    /** Existing over-limit databases can still be edited or reduced, but not extended. */
    fun checkReminderCount(previous: Int, current: Int) {
        if (current > MAX_PENDING_REMINDERS && current > previous) throw ReminderLimitExceededException()
    }

    fun restoreReminderDelivered(task: Task, now: Long): Boolean =
        task.reminderAt?.let { it <= now } == true

    /** Restoring old dates must not replay notifications; only future pending ones count. */
    fun checkRestoredReminders(snapshot: BackupSnapshot, now: Long) {
        val active = snapshot.tasks.count { item ->
            val task = item.task
            task.status == TaskStatus.PENDING && task.reminderAt != null && !restoreReminderDelivered(task, now)
        }
        checkReminderCount(0, active)
    }

    fun checkItem(item: TaskWithSubtasks) {
        val task = item.task
        checkId(task.id)
        checkName(task.title)
        require(task.startDate in minDate..maxDate && task.endDate in task.startDate..maxDate) {
            "Invalid date range"
        }
        require(task.hasValidSchedule()) { "Invalid task time range" }
        require(task.reminderNote.length <= MAX_REMINDER_NOTE) { "Reminder note is too long" }
        require(listOf(task.description, task.notes, task.failureReason).all { it.length <= MAX_TEXT }) {
            "Task details are too long"
        }
        task.categoryId?.let(::checkId)
        require(task.reminderAt == null || isValidReminderAt(task.reminderAt)) { "Invalid reminder" }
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

internal class BackupLimitException : IllegalArgumentException("Backup limit exceeded")

internal object BackupCodec {
    fun encode(snapshot: BackupSnapshot): String {
        if (snapshot.tasks.size > DataLimits.MAX_TASKS ||
            snapshot.categories.size > DataLimits.MAX_CATEGORIES) throw BackupLimitException()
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
                .put("startMinute", task.startMinute ?: JSONObject.NULL)
                .put("endMinute", task.endMinute ?: JSONObject.NULL)
                .put("reminderNote", task.reminderNote)
                .put("subtasks", subtasks))
        }
        val root = JSONObject().put("categories", categories).put("tasks", tasks)
        val timer = snapshot.counter
        if (timer == null && snapshot.history == null) return root.put("schemaVersion", 2).toString()
        requireNotNull(timer)
        val records = JSONArray()
        requireNotNull(snapshot.history).forEach { row ->
            records.put(JSONObject().put("id", row.taskId).put("due", row.due).put("title", row.title)
                .put("details", row.details).put("note", row.note).put("state", row.state).put("updated", row.updated))
        }
        return root.put("schemaVersion", 3).put("history", records)
            .put("counter", JSONObject().put("elapsed", timer.elapsed).put("running", timer.running)
                .put("utc", timer.utc).put("uncertain", timer.uncertain)).toString()
    }

    fun decode(json: String): BackupSnapshot {
        checkSize(json)
        checkNesting(json)
        val input = JSONTokener(json)
        val root = input.nextValue() as? JSONObject ?: error("Invalid backup")
        require(input.nextClean() == '\u0000') { "Unexpected data after backup" }
        val version = root.integer("schemaVersion")
        require(version in 1L..3L) { "Unsupported backup version" }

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
                failureReason = o.string("failureReason"), completedAt = o.nullableInteger("completedAt"),
                startMinute = if (version >= 2L) o.nullableMinute("startMinute") else null,
                endMinute = if (version >= 2L) o.nullableMinute("endMinute") else null,
                reminderNote = if (version >= 2L) o.string("reminderNote") else ""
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
        if (version < 3) {
            require(!root.has("counter") && !root.has("history"))
            return BackupSnapshot(tasks, categories)
        }
        val c = root.getJSONObject("counter")
        val timer = Counter(elapsed = c.integer("elapsed"), running = c.get("running") as Boolean,
            utc = c.integer("utc"), uncertain = c.get("uncertain") as Boolean)
        require(timer.elapsed in 0L..20_000_000_000_000L && DataLimits.isValidReminderAt(timer.utc))
        require(timer.utc != 0L || (!timer.running && timer.elapsed == 0L && !timer.uncertain))
        val pending = tasks.map { it.task }.filter { it.status == TaskStatus.PENDING }
            .associate { it.id to it.reminderAt }
        val records = root.getJSONArray("history")
        val keys = HashSet<Pair<String, Long>>()
        val rows = (0 until records.length()).map { index ->
            val r = records.getJSONObject(index)
            val row = Notice(r.string("id"), r.integer("due"), r.string("title"), r.string("details"),
                r.string("note"), r.string("state"), r.integer("updated"))
            DataLimits.checkId(row.taskId)
            DataLimits.checkName(row.title)
            require(keys.add(row.taskId to row.due))
            require(DataLimits.isValidReminderAt(row.due) && DataLimits.isValidReminderAt(row.updated))
            require(row.details.length <= DataLimits.MAX_TEXT && row.note.length <= DataLimits.MAX_REMINDER_NOTE)
            when (Delivery.valueOf(row.state)) {
                Delivery.SCHEDULED, Delivery.BLOCKED, Delivery.FAILED -> require(pending[row.taskId] == row.due)
                Delivery.POSTED, Delivery.CANCELLED, Delivery.EXPIRED -> Unit
            }
            row
        }
        return BackupSnapshot(tasks, categories, timer, rows)
    }

    fun checkSize(json: String) {
        if (json.length > DataLimits.MAX_JSON_CHARS ||
            json.toByteArray(Charsets.UTF_8).size > DataLimits.MAX_JSON_BYTES) throw BackupLimitException()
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
    private fun JSONObject.nullableMinute(key: String): Int? = nullableInteger(key)?.let {
        require(it in 0L..1439L) { "Invalid minute of day" }
        it.toInt()
    }
}
