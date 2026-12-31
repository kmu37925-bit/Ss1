package com.dayflow.app.ui

import android.app.DatePickerDialog
import android.app.Dialog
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dayflow.app.data.DataLimits
import com.dayflow.app.domain.*
import java.time.Duration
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
    onCancel: () -> Unit,
    busy: Boolean = false
) {
    val original = item?.task
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val id = rememberSaveable(original?.id, initialDay) { original?.id ?: UUID.randomUUID().toString() }
    var title by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.title.orEmpty()) }
    var description by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.description.orEmpty()) }
    var notes by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.notes.orEmpty()) }
    var failureReason by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.failureReason.orEmpty()) }
    val openedText = rememberSaveable(id) { LocalDateTime.now(zone).withSecond(0).withNano(0).toString() }
    val opened = remember(openedText) { LocalDateTime.parse(openedText) }
    val today = opened.toLocalDate().toEpochDay()
    val minute = opened.hour * 60 + opened.minute
    var start by rememberSaveable(id) { mutableStateOf(original?.startDate ?: today) }
    var end by rememberSaveable(id) { mutableStateOf(original?.endDate ?: today) }
    var startMinute by rememberSaveable(id) { mutableStateOf(if (original == null) minute else original.startMinute) }
    var endMinute by rememberSaveable(id) { mutableStateOf(if (original == null) minute else original.endMinute) }
    var priorityName by rememberSaveable(original?.id, initialDay) { mutableStateOf((original?.priority ?: Priority.MEDIUM).name) }
    var categoryId by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.categoryId) }
    var repeatName by rememberSaveable(original?.id, initialDay) { mutableStateOf((original?.repeat ?: RepeatRule.NONE).name) }
    var reminderAt by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.reminderAt) }
    var reminderNote by rememberSaveable(original?.id, initialDay) { mutableStateOf(original?.reminderNote.orEmpty()) }
    var subtaskText by rememberSaveable(original?.id, initialDay) { mutableStateOf("") }
    val subtasks = rememberSaveable(original?.id, initialDay, saver = SubtaskDraftSaver) { mutableStateListOf<Subtask>().also { it.addAll(item?.subtasks.orEmpty()) } }
    var attempted by rememberSaveable(original?.id) { mutableStateOf(false) }
    // Keep only one platform picker alive and dismiss it when this editor leaves the composition.
    val activePicker = remember { mutableStateOf<Dialog?>(null) }
    DisposableEffect(activePicker) {
        onDispose { activePicker.value?.dismiss() }
    }
    fun showPicker(dialog: Dialog) {
        activePicker.value?.dismiss()
        activePicker.value = dialog
        dialog.setOnDismissListener { if (activePicker.value === dialog) activePicker.value = null }
        dialog.show()
    }
    val schedule = remember(id, start, end, startMinute, endMinute) {
        Task(id = id, title = "", startDate = start, endDate = end, startMinute = startMinute, endMinute = endMinute)
    }
    val deadline = schedule.endInstant(zone)
    val durationSeconds = Duration.between(schedule.startInstant(zone), deadline).seconds
    val validDate = schedule.hasValidSchedule() && durationSeconds >= 0L
    val validReminder = reminderAt?.let(DataLimits::isValidReminderAt) ?: true
    val hasBlankSubtasks = subtasks.any { it.title.isBlank() }
    val valid = title.isNotBlank() && validDate && validReminder && !hasBlankSubtasks && (subtaskText.isBlank() || subtasks.size < 100) &&
        (original?.status != TaskStatus.FAILED || failureReason.isNotBlank())
    val reminderDateTime = reminderAt?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone) }
    fun datePicker(value: Long, minimumYear: Int = 1900, maximum: LocalDate = LocalDate.of(2200, 12, 31), onDate: (Long) -> Unit) {
        val minimum = LocalDate.of(minimumYear, 1, 1)
        val date = LocalDate.ofEpochDay(value).coerceIn(minimum, maximum)
        showPicker(DatePickerDialog(context, { _, y, m, d -> onDate(LocalDate.of(y, m + 1, d).toEpochDay()) }, date.year, date.monthValue - 1, date.dayOfMonth).apply {
            this.datePicker.minDate = minimum.atStartOfDay(zone).toInstant().toEpochMilli()
            this.datePicker.maxDate = maximum.atStartOfDay(zone).toInstant().toEpochMilli()
        })
    }
    fun timePicker(initial: LocalTime, onTime: (LocalTime) -> Unit) {
        showPicker(TimePickerDialog(context, { _, hour, minute -> onTime(LocalTime.of(hour, minute)) }, initial.hour, initial.minute, true))
    }
    fun setReminder(date: LocalDate, time: LocalTime) {
        reminderAt = LocalDateTime.of(date, time.withSecond(0).withNano(0)).atZone(zone).toInstant().toEpochMilli()
    }
    var removingSubtask by rememberSaveable(id) { mutableStateOf<String?>(null) }
    subtasks.firstOrNull { it.id == removingSubtask }?.let { subtask ->
        AlertDialog(onDismissRequest = { removingSubtask = null },
            title = { Text(tr(language, "حذف المهمة الفرعية؟", "Delete subtask?")) },
            text = { Text(subtask.title) },
            confirmButton = { TextButton(onClick = { subtasks.remove(subtask); removingSubtask = null }) { Text(tr(language, "حذف", "Delete")) } },
            dismissButton = { TextButton(onClick = { removingSubtask = null }) { Text(tr(language, "إلغاء", "Cancel")) } })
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
                            repeat = RepeatRule.valueOf(repeatName), reminderAt = reminderAt,
                            startMinute = startMinute, endMinute = endMinute, reminderNote = reminderNote.trim()
                        )
                        val savedSubtasks = subtasks.map { it.copy(taskId = id, title = it.title.trim()) }.toMutableList()
                        if (subtaskText.isNotBlank()) savedSubtasks.add(Subtask(taskId = id, title = subtaskText.trim()))
                        onSave(TaskWithSubtasks(saved, savedSubtasks))
                    }
                }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp).testTag("save-task")) {
                    Icon(Icons.Default.Check, null); Spacer(Modifier.width(8.dp)); Text(tr(language,"حفظ المهمة", "Save task"))
                }
            }
        }
    }) { contentPadding ->
        Column(Modifier.fillMaxSize().padding(contentPadding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            EditorSection(tr(language,"تفاصيل المهمة", "Task details"), Icons.Default.Edit) {
                OutlinedTextField(value = title, onValueChange = { if (it.length <= 200) title = it }, modifier = Modifier.fillMaxWidth().testTag("task-title"),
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
                if (original == null && initialDay != today) {
                    TextButton(onClick = { start = initialDay; end = initialDay }) {
                        Text(tr(language, "استخدام تاريخ التقويم", "Use calendar date") + " " + LocalDate.ofEpochDay(initialDay))
                    }
                }
                DateButton(tr(language,"تاريخ البداية", "Start date"), start, language, { start = it }) {
                    datePicker(start) { start = it }
                }
                OptionalTimeButton(
                    label = tr(language, "وقت البداية", "Start time"),
                    value = startMinute ?: 0, language = language, onEnter = { startMinute = it },
                    resetLabel = tr(language, "بداية اليوم", "Start of day"),
                    onReset = if (startMinute != null) ({ startMinute = null }) else null
                ) {
                    timePicker(LocalTime.ofSecondOfDay((startMinute ?: 0).toLong() * 60)) { startMinute = it.hour * 60 + it.minute }
                }
                DateButton(tr(language,"تاريخ النهاية", "End date"), end, language, { end = it }) { datePicker(end) { end = it } }
                OptionalTimeButton(
                    label = tr(language, "وقت النهاية", "End time"),
                    value = endMinute, language = language, onEnter = { endMinute = it },
                    resetLabel = tr(language, "نهاية اليوم", "End of day"),
                    onReset = if (endMinute != null) ({ endMinute = null }) else null
                ) {
                    timePicker(LocalTime.ofSecondOfDay((endMinute ?: 1439).toLong() * 60)) { endMinute = it.hour * 60 + it.minute }
                }
                if (validDate) {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr(language,"المدة الكلية", "Total duration"), style = MaterialTheme.typography.labelLarge)
                            Text(durationLabel(durationSeconds, language), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                } else Text(tr(language,"لا يمكن أن تسبق النهاية البداية", "End cannot precede start"),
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
                            setReminder(opened.toLocalDate(), opened.toLocalTime())
                        } else reminderAt = null
                    })
                }
                val chosen = reminderDateTime ?: opened
                val alarmLabel = tr(language, "وقت المنبه", "Alarm time")
                val alarmTime = minuteLabel(chosen.hour * 60 + chosen.minute)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = {
                        timePicker(chosen.toLocalTime()) { setReminder(chosen.toLocalDate(), it) }
                    }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Alarm, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(alarmLabel, Modifier.weight(1f))
                        Text(alarmTime)
                    }
                    NumericPickerButton(alarmLabel, alarmTime, language, {
                        setReminder(chosen.toLocalDate(), LocalTime.ofSecondOfDay(it * 60))
                    })
                }
                OutlinedButton(onClick = { reminderAt = deadline.toEpochMilli() },
                    modifier = Modifier.fillMaxWidth(), enabled = validDate && DataLimits.isValidReminderAt(deadline.toEpochMilli()) && deadline.isAfter(Instant.now())) {
                    Icon(Icons.Default.Notifications, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(tr(language, "تنبيه عند نهاية المهمة", "Remind at end of task"))
                }
                Text(tr(language, "يضبط تنبيهاً على موعد النهاية الحالي؛ أعد ضبطه إذا تغيّر الموعد.", "Uses the current deadline; set it again if the deadline changes."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (reminderDateTime != null) {
                    DateButton(tr(language,"تاريخ التذكير", "Reminder date"), reminderDateTime.toLocalDate().toEpochDay(), language,
                        { setReminder(LocalDate.ofEpochDay(it), reminderDateTime.toLocalTime()) }, 1970, LocalDate.of(2201, 1, 1)) {
                        datePicker(reminderDateTime.toLocalDate().toEpochDay(), minimumYear = 1970, maximum = LocalDate.of(2201, 1, 1)) { setReminder(LocalDate.ofEpochDay(it), reminderDateTime.toLocalTime()) }
                    }
                    if (!validReminder) Text(tr(language, "اختر تاريخ ووقت تنبيه ضمن النطاق المدعوم", "Choose a supported alarm date and time"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    OutlinedTextField(value = reminderNote, onValueChange = { if (it.length <= DataLimits.MAX_REMINDER_NOTE) reminderNote = it },
                        modifier = Modifier.fillMaxWidth(), label = { Text(tr(language, "ملاحظة إشعار المنبه", "Alarm notification note")) },
                        supportingText = { Text(tr(language, "يظهر عنوان المهمة وهذه الملاحظة في الإشعار. إن تركتها فارغة سيظهر الوصف إن وجد.", "The notification shows the task title and this note, or the description if the note is empty.")) },
                        minLines = 2, maxLines = 4)
                    Text(tr(language, "قد يؤخر أندرويد التنبيه لتوفير الطاقة. تعتمد خصوصية الإشعار على إعدادات شاشة القفل.", "Android may delay alarms to save power. Notification privacy depends on your lock-screen settings."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                            IconButton(onClick = { removingSubtask = subtask.id }) { Icon(Icons.Default.Close, tr(language,"حذف المهمة الفرعية", "Remove subtask")) }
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

private fun minuteLabel(minute: Int): String = LocalTime.ofSecondOfDay(minute.toLong() * 60).format(DateTimeFormatter.ofPattern("HH:mm"))

private fun durationLabel(seconds: Long, language: AppLanguage): String {
    val days = seconds / 86_400
    val hours = seconds / 3_600 % 24
    val minutes = seconds / 60 % 60
    val remainingSeconds = seconds % 60
    return tr(language, "$days يوم · $hours ساعة · $minutes دقيقة · $remainingSeconds ثانية",
        "$days d · $hours h · $minutes m · $remainingSeconds s")
}

@Composable
private fun OptionalTimeButton(label: String, value: Int?, language: AppLanguage, onEnter: (Int) -> Unit, resetLabel: String, onReset: (() -> Unit)?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = onClick, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.Schedule, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text(label, Modifier.weight(1f)); Text(value?.let(::minuteLabel) ?: resetLabel)
        }
        NumericPickerButton(label, minuteLabel(value ?: 1439), language, { onEnter(it.toInt()) })
        if (onReset != null) IconButton(onClick = onReset) { Icon(Icons.Default.Restore, resetLabel) }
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
private fun DateButton(label: String, day: Long, language: AppLanguage, onEnter: (Long) -> Unit,
                       minimumYear: Int = 1900, maximum: LocalDate = LocalDate.of(2200, 12, 31), onClick: () -> Unit) {
    val date = LocalDate.ofEpochDay(day).toString()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = onClick, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.CalendarToday, null, Modifier.size(17.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, Modifier.weight(1f)); Text(date)
        }
        NumericPickerButton(label, date, language, onEnter, minimumYear, maximum)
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
