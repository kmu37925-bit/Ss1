package com.dayflow.app.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dayflow.app.domain.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val SubtaskDraftSaver = listSaver<SnapshotStateList<Subtask>, String>(
    save = { entries -> entries.flatMap { listOf(it.id, it.taskId, it.title, it.completed.toString()) } },
    restore = { values -> mutableStateListOf<Subtask>().also { list ->
        values.chunked(4).forEach { part ->
            if (part.size == 4) list.add(Subtask(id = part[0], taskId = part[1], title = part[2], completed = part[3].toBoolean()))
        }
    } }
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditor(
    item: TaskWithSubtasks?,
    initialDay: Long,
    categories: List<Category>,
    language: AppLanguage,
    onSave: (TaskWithSubtasks) -> Unit,
    onCancel: () -> Unit
) {
    val original = item?.task
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val id = rememberSaveable(original?.id, initialDay) { original?.id ?: UUID.randomUUID().toString() }
    var title by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.title.orEmpty()) }
    var description by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.description.orEmpty()) }
    var notes by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.notes.orEmpty()) }
    var failureReason by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.failureReason.orEmpty()) }
    var start by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.startDate ?: initialDay) }
    var end by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.endDate ?: initialDay) }
    var priorityName by rememberSaveable(original?.id, initialDay) { mutableStateOf((original?.priority ?: Priority.MEDIUM).name) }
    var categoryId by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.categoryId) }
    var repeatName by rememberSaveable(original?.id, initialDay) { mutableStateOf((original?.repeat ?: RepeatRule.NONE).name) }
    var reminderAt by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.reminderAt) }
    var subtaskText by rememberSaveable(original?.id, initialDay) { mutableStateOf("") }
    val subtasks = rememberSaveable(original?.id, initialDay, saver = SubtaskDraftSaver) { mutableStateListOf<Subtask>().also { it.addAll(item?.subtasks.orEmpty()) } }
    var attempted by rememberSaveable(original?.id) { mutableStateOf(false) }
    val validDate = end >= start
    val hasBlankSubtasks = subtasks.any { it.title.isBlank() }
    val valid = title.isNotBlank() && validDate && !hasBlankSubtasks && (subtaskText.isBlank() || subtasks.size < 100) &&
        (original?.status != TaskStatus.FAILED || failureReason.isNotBlank())
    val reminderDateTime = reminderAt?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone) }
    fun datePicker(value: Long, minimumYear: Int = 1900, onDate: (Long) -> Unit) {
        val date = LocalDate.ofEpochDay(value)
        DatePickerDialog(context, { _, y, m, d -> onDate(LocalDate.of(y, m + 1, d).toEpochDay()) }, date.year, date.monthValue - 1, date.dayOfMonth).apply {
            this.datePicker.minDate = LocalDate.of(minimumYear, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
            this.datePicker.maxDate = LocalDate.of(2200, 12, 31).atStartOfDay(zone).toInstant().toEpochMilli()
        }.show()
    }
    fun setReminder(date: LocalDate, time: LocalTime) {
        reminderAt = LocalDateTime.of(date, time).atZone(zone).toInstant().toEpochMilli()
    }
    Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0), topBar = {
        TopAppBar(title = { Text(if (original == null) tr(language,"مهمة جديدة", "New task") else tr(language,"تعديل المهمة", "Edit task")) },
            actions = { TextButton(onClick = onCancel) { Text(tr(language,"إلغاء", "Cancel")) } })
    }, bottomBar = {
        Surface(tonalElevation = 3.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
                if (attempted && !valid) Text(tr(language,"راجع الحقول المطلوبة وتأكد من صحة التواريخ", "Check required fields and dates"),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 6.dp))
                Button(onClick = {
                    attempted = true
                    if (valid) {
                        val saved = (original ?: Task(id = id, title = title.trim(), startDate = start, endDate = end)).copy(
                            title = title.trim(), description = description.trim(), notes = notes.trim(), failureReason = failureReason.trim(),
                            startDate = start, endDate = end, priority = Priority.valueOf(priorityName),
                            categoryId = categoryId?.takeIf { candidate -> categories.any { it.id == candidate } },
                            repeat = RepeatRule.valueOf(repeatName), reminderAt = reminderAt
                        )
                        val savedSubtasks = subtasks.map { it.copy(taskId = id, title = it.title.trim()) }.toMutableList()
                        if (subtaskText.isNotBlank()) savedSubtasks.add(Subtask(taskId = id, title = subtaskText.trim()))
                        onSave(TaskWithSubtasks(saved, savedSubtasks))
                    }
                }, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                    Icon(Icons.Default.Check, null); Spacer(Modifier.width(8.dp)); Text(tr(language,"حفظ المهمة", "Save task"))
                }
            }
        }
    }) { contentPadding ->
        Column(Modifier.fillMaxSize().padding(contentPadding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            EditorSection(tr(language,"تفاصيل المهمة", "Task details"), Icons.Default.Edit) {
                OutlinedTextField(value = title, onValueChange = { if (it.length <= 200) title = it }, modifier = Modifier.fillMaxWidth(),
                    label = { Text(tr(language,"عنوان المهمة *", "Title *")) }, singleLine = true, isError = attempted && title.isBlank(),
                    supportingText = if (attempted && title.isBlank()) ({ Text(tr(language,"العنوان مطلوب", "Title is required")) }) else null)
                OutlinedTextField(value = description, onValueChange = { if (it.length <= 5000) description = it }, modifier = Modifier.fillMaxWidth(),
                    label = { Text(tr(language,"الوصف", "Description")) }, minLines = 2, maxLines = 5)
                Text(tr(language,"الأولوية", "Priority"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Priority.entries.forEach { priority ->
                            val label = when (priority) {
                                Priority.LOW -> tr(language,"منخفضة", "Low")
                                Priority.MEDIUM -> tr(language,"متوسطة", "Medium")
                                Priority.HIGH -> tr(language,"عالية", "High")
                            }
                            FilterChip(selected = priorityName == priority.name, onClick = { priorityName = priority.name },
                                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }, modifier = Modifier.weight(1f))
                        }
                    }
                }
                EditorChoice(tr(language,"التصنيف", "Category"), categories.find { it.id == categoryId }?.name ?: tr(language,"بدون تصنيف", "Uncategorized"),
                    listOf(null to tr(language,"بدون تصنيف", "Uncategorized")) + categories.map { it.id to it.name }, { categoryId = it })
            }
            EditorSection(tr(language,"الجدول الزمني", "Schedule"), Icons.Default.CalendarToday) {
                DateButton(tr(language,"تاريخ البداية", "Start date"), LocalDate.ofEpochDay(start).toString()) {
                    datePicker(start) { start = it; if (end < start) end = start }
                }
                DateButton(tr(language,"تاريخ النهاية", "End date"), LocalDate.ofEpochDay(end).toString()) { datePicker(end) { end = it } }
                if (validDate) {
                    val days = end - start + 1
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
                        Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.DateRange, null, Modifier.size(18.dp))
                            Text(tr(language,"المدة: $days يوم", "Duration: $days day(s)"), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                } else Text(tr(language,"يجب أن يساوي تاريخ النهاية تاريخ البداية أو يليه", "End date must be on or after start date"),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                val repeatOptions = RepeatRule.entries.map { rule -> rule.name to when (rule) {
                    RepeatRule.NONE -> tr(language,"بدون تكرار", "Does not repeat")
                    RepeatRule.DAILY -> tr(language,"يومي", "Daily")
                    RepeatRule.WEEKLY -> tr(language,"أسبوعي", "Weekly")
                    RepeatRule.MONTHLY -> tr(language,"شهري", "Monthly")
                } }
                EditorChoice(tr(language,"التكرار", "Repeat"), repeatOptions.first { it.first == repeatName }.second,
                    repeatOptions, { if (it != null) repeatName = it })
            }
            EditorSection(tr(language,"التذكير", "Reminder"), Icons.Default.Notifications) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr(language,"تفعيل التذكير", "Enable reminder"), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(tr(language,"إشعار في الموعد الذي تختاره", "Notification at your chosen time"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = reminderAt != null, onCheckedChange = { enabled ->
                        if (enabled) {
                            val now = LocalDateTime.now(zone).plusHours(1).withSecond(0).withNano(0)
                            val day = LocalDate.ofEpochDay(start)
                            val default = if (day.isAfter(now.toLocalDate())) LocalDateTime.of(day, LocalTime.of(9, 0)) else now
                            setReminder(default.toLocalDate(), default.toLocalTime())
                        } else reminderAt = null
                    })
                }
                if (reminderDateTime != null) {
                    DateButton(tr(language,"تاريخ التذكير", "Reminder date"), reminderDateTime.toLocalDate().toString()) {
                        datePicker(reminderDateTime.toLocalDate().toEpochDay(), minimumYear = 1970) { setReminder(LocalDate.ofEpochDay(it), reminderDateTime.toLocalTime()) }
                    }
                    OutlinedButton(onClick = {
                        TimePickerDialog(context, { _, hour, minute -> setReminder(reminderDateTime.toLocalDate(), LocalTime.of(hour, minute)) },
                            reminderDateTime.hour, reminderDateTime.minute, android.text.format.DateFormat.is24HourFormat(context)).show()
                    }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Schedule, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(tr(language,"وقت التذكير", "Reminder time"), Modifier.weight(1f))
                        Text(reminderDateTime.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm")))
                    }
                }
            }
            EditorSection(tr(language,"المهام الفرعية", "Subtasks"), Icons.Default.Checklist) {
                if (subtasks.isNotEmpty()) {
                    val count = subtasks.count { it.completed }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        LinearProgressIndicator(progress = count.toFloat() / subtasks.size, modifier = Modifier.weight(1f))
                        Text("$count/${subtasks.size}", style = MaterialTheme.typography.labelLarge)
                    }
                }
                subtasks.forEachIndexed { index, subtask ->
                    key(subtask.id) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Checkbox(checked = subtask.completed, onCheckedChange = { checked -> subtasks[index] = subtask.copy(completed = checked) })
                            OutlinedTextField(value = subtask.title, onValueChange = { if (it.length <= 200) subtasks[index] = subtask.copy(title = it) },
                                modifier = Modifier.weight(1f), singleLine = true, isError = attempted && subtask.title.isBlank(),
                                label = { Text(tr(language,"مهمة فرعية", "Subtask")) })
                            IconButton(onClick = { subtasks.removeAt(index) }) { Icon(Icons.Default.Close, tr(language,"حذف المهمة الفرعية", "Remove subtask")) }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = subtaskText, onValueChange = { if (it.length <= 200) subtaskText = it }, modifier = Modifier.weight(1f),
                        label = { Text(tr(language,"مهمة فرعية جديدة", "New subtask")) }, singleLine = true)
                    FilledTonalIconButton(onClick = {
                        if (subtaskText.isNotBlank()) {
                            subtasks.add(Subtask(taskId = id, title = subtaskText.trim())); subtaskText = ""
                        }
                    }, enabled = subtaskText.isNotBlank() && subtasks.size < 100) { Icon(Icons.Default.Add, tr(language,"إضافة مهمة فرعية", "Add subtask")) }
                }
            }
            EditorSection(tr(language,"الملاحظات", "Notes"), Icons.Default.Notes) {
                OutlinedTextField(value = notes, onValueChange = { if (it.length <= 5000) notes = it }, modifier = Modifier.fillMaxWidth(),
                    label = { Text(tr(language,"ملاحظات تفصيلية", "Detailed notes")) }, minLines = 3, maxLines = 8)
                if (original?.status == TaskStatus.FAILED || failureReason.isNotBlank()) {
                    OutlinedTextField(value = failureReason, onValueChange = { if (it.length <= 2000) failureReason = it },
                        modifier = Modifier.fillMaxWidth(), label = { Text(tr(language,"سبب عدم الإنجاز", "Failure reason")) },
                        minLines = 2, maxLines = 6, isError = attempted && original?.status == TaskStatus.FAILED && failureReason.isBlank())
                }
            }
        }
    }
}

@Composable
private fun EditorSection(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

@Composable
private fun DateButton(label: String, date: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.CalendarToday, null, Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, Modifier.weight(1f)); Text(date)
    }
}

@Composable
private fun EditorChoice(label: String, current: String, options: List<Pair<String?, String>>, onSelect: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text(current, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Default.ArrowDropDown, null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (value, text) -> DropdownMenuItem(text = { Text(text) }, onClick = { onSelect(value); expanded = false }) }
            }
        }
    }
}
