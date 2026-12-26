package com.dayflow.app.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dayflow.app.domain.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

private fun priorityLabel(language: AppLanguage, priority: Priority): String = when (priority) {
    Priority.LOW -> tr(language, "منخفضة", "Low")
    Priority.MEDIUM -> tr(language, "متوسطة", "Medium")
    Priority.HIGH -> tr(language, "عالية", "High")
}

private fun statusLabel(language: AppLanguage, status: TaskStatus): String = when (status) {
    TaskStatus.PENDING -> tr(language, "قيد التنفيذ", "Pending")
    TaskStatus.COMPLETED -> tr(language, "مكتملة", "Completed")
    TaskStatus.FAILED -> tr(language, "غير منجزة", "Not completed")
}

private fun priorityColor(priority: Priority): Color = when (priority) {
    Priority.HIGH -> Color(0xFFD95D60)
    Priority.MEDIUM -> Color(0xFFE3A446)
    Priority.LOW -> Color(0xFF4DA77C)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    tasks: List<TaskWithSubtasks>,
    categories: List<Category>,
    language: AppLanguage,
    onAdd: () -> Unit,
    onEdit: (TaskWithSubtasks) -> Unit,
    onDelete: (TaskWithSubtasks) -> Unit,
    onStatus: (TaskWithSubtasks, TaskStatus, String) -> Unit,
    onUndo: (TaskWithSubtasks) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var statusFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var priorityFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var categoryFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var dateFilter by rememberSaveable { mutableStateOf<Long?>(null) }
    var filtersOpen by rememberSaveable { mutableStateOf(false) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    var failedTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    val failedItem = tasks.firstOrNull { it.task.id == failedTaskId }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val taskClock = rememberTaskClock()
    val todayDate by rememberTaskToday(taskClock)
    val today = todayDate.toEpochDay()
    val daily = remember(tasks, today) { tasks.filter { it.task.includesDay(today) } }
    val doneToday = remember(daily) { daily.count { it.task.status == TaskStatus.COMPLETED } }
    val activeFilters = listOf(statusFilter, priorityFilter, categoryFilter, dateFilter).count { it != null }
    val filtered = remember(tasks, categories, query, statusFilter, priorityFilter, categoryFilter, dateFilter) {
        val q = query.trim()
        tasks.filter { item ->
            val task = item.task
            (q.isBlank() || listOf(task.title, task.description, task.notes, task.failureReason, task.reminderNote,
                categories.find { it.id == task.categoryId }?.name.orEmpty()).any { it.contains(q, true) } ||
                item.subtasks.any { it.title.contains(q, true) }) &&
                (statusFilter == null || task.status.name == statusFilter) &&
                (priorityFilter == null || task.priority.name == priorityFilter) &&
                (categoryFilter == null || task.categoryId == categoryFilter) &&
                (dateFilter?.let(task::includesDay) ?: true)
        }.sortedWith(compareBy<TaskWithSubtasks> { it.task.status != TaskStatus.PENDING }
            .thenByDescending { it.task.priority.ordinal }.thenBy { it.task.startDate }.thenBy { it.task.title })
    }
    fun undoable(item: TaskWithSubtasks, message: String, operation: () -> Unit) {
        operation()
        scope.launch {
            if (snackbar.showSnackbar(message, tr(language, "تراجع", "Undo"), withDismissAction = true, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                onUndo(item)
            }
        }
    }
    fun toggle(item: TaskWithSubtasks) {
        val next = if (item.task.status == TaskStatus.COMPLETED) TaskStatus.PENDING else TaskStatus.COMPLETED
        undoable(item, tr(language, "تم تحديث المهمة", "Task updated")) { onStatus(item, next, "") }
    }
    fun remove(item: TaskWithSubtasks) = undoable(item, tr(language, "تم حذف المهمة", "Task deleted")) { onDelete(item) }
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                modifier = Modifier.testTag("new-task"),
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(tr(language, "مهمة جديدة", "New task")) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).testTag("task-list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(tr(language, "مهامي", "My tasks"), style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold)
                    Text(LocalDate.ofEpochDay(today).toString(), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item { ProgressSummary(language, daily.size, doneToday) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        modifier = Modifier.weight(1f), singleLine = true,
                        placeholder = { Text(tr(language, "ابحث في مهامك", "Search tasks")) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = tr(language, "بحث", "Search")) },
                        trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Close, tr(language, "مسح البحث", "Clear search"))
                        } }) else null,
                        shape = RoundedCornerShape(16.dp)
                    )
                    FilledTonalIconButton(onClick = { filtersOpen = true }, modifier = Modifier.size(54.dp)) {
                        BadgedBox(badge = { if (activeFilters > 0) Badge { Text(activeFilters.toString()) } }) {
                            Icon(Icons.Default.FilterList, tr(language, "الفلاتر", "Filters"))
                        }
                    }
                }
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = statusFilter == null, onClick = { statusFilter = null }, label = { Text(tr(language, "الكل", "All")) })
                    TaskStatus.entries.forEach { status ->
                        FilterChip(selected = statusFilter == status.name, onClick = { statusFilter = if (statusFilter == status.name) null else status.name },
                            label = { Text(statusLabel(language, status)) })
                    }
                    FilterChip(selected = dateFilter == today, onClick = { dateFilter = if (dateFilter == today) null else today },
                        label = { Text(tr(language, "اليوم", "Today")) })
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr(language, "قائمة المهام", "Task list"), style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(filtered.size.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (filtered.isEmpty()) item {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.TaskAlt, null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(if (tasks.isEmpty()) tr(language,"لا توجد مهام بعد", "No tasks yet") else tr(language, "لا توجد نتائج مطابقة", "No matching tasks"), style = MaterialTheme.typography.titleMedium)
                        if (tasks.isEmpty()) TextButton(onClick = onAdd) { Text(tr(language,"أضف أول مهمة", "Add your first task")) }
                        else TextButton(onClick = { query = ""; statusFilter = null; priorityFilter = null; categoryFilter = null; dateFilter = null }) { Text(tr(language,"مسح البحث والفلاتر", "Clear search and filters")) }
                    }
                }
            }
            items(filtered, key = { it.task.id }) { item ->
                val latestItem by rememberUpdatedState(item)
                val latestToggle by rememberUpdatedState<(TaskWithSubtasks) -> Unit>({ toggle(it) })
                val dismissState = rememberSwipeToDismissBoxState(
                    confirmValueChange = { value ->
                        when (value) {
                            SwipeToDismissBoxValue.StartToEnd -> latestToggle(latestItem)
                            SwipeToDismissBoxValue.EndToStart -> Unit
                            SwipeToDismissBoxValue.Settled -> Unit
                        }
                        false
                    },
                    positionalThreshold = { distance -> distance * 0.5f }
                )
                SwipeToDismissBox(
                    state = dismissState,
                    modifier = Modifier.testTag("task-swipe"),
                    enableDismissFromEndToStart = false,
                    backgroundContent = {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(20.dp)).padding(horizontal = 20.dp),
                            contentAlignment = Alignment.CenterStart) {
                            Icon(Icons.Default.Done, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                ) {
                    TaskListCard(item, categories.find { it.id == item.task.categoryId }, language, taskClock,
                        onEdit = { onEdit(item) }, onComplete = { toggle(item) }, onDelete = { deletingId = item.task.id },
                        onFail = { failedTaskId = item.task.id })
                }
            }
        }
    }
    tasks.firstOrNull { it.task.id == deletingId }?.let { item ->
        AlertDialog(
            onDismissRequest = { deletingId = null },
            title = { Text(tr(language, "حذف المهمة؟", "Delete task?")) },
            text = { Text(item.task.title) },
            confirmButton = {
                TextButton(onClick = { deletingId = null; remove(item) }, modifier = Modifier.testTag("confirm-delete")) {
                    Text(tr(language, "حذف", "Delete"), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingId = null }, modifier = Modifier.testTag("cancel-delete")) {
                    Text(tr(language, "إلغاء", "Cancel"))
                }
            }
        )
    }
    if (filtersOpen) {
        val context = LocalContext.current
        AlertDialog(onDismissRequest = { filtersOpen = false }, title = { Text(tr(language, "تصفية المهام", "Filter tasks")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HomeChoice(tr(language, "الحالة", "Status"), statusFilter?.let { statusLabel(language, TaskStatus.valueOf(it)) } ?: tr(language, "الكل", "All"),
                        listOf(null to tr(language,"الكل", "All")) + TaskStatus.entries.map { it.name to statusLabel(language,it) }, { statusFilter = it })
                    HomeChoice(tr(language,"الأولوية", "Priority"), priorityFilter?.let { priorityLabel(language, Priority.valueOf(it)) } ?: tr(language,"الكل", "All"),
                        listOf(null to tr(language,"الكل", "All")) + Priority.entries.map { it.name to priorityLabel(language,it) }, { priorityFilter = it })
                    HomeChoice(tr(language,"التصنيف", "Category"), categories.find { it.id == categoryFilter }?.name ?: tr(language,"الكل", "All"),
                        listOf(null to tr(language,"الكل", "All")) + categories.map { it.id to it.name }, { categoryFilter = it })
                    OutlinedButton(onClick = { val date = LocalDate.ofEpochDay(dateFilter ?: today)
                        DatePickerDialog(context, { _, year, month, day -> dateFilter = LocalDate.of(year, month + 1, day).toEpochDay() }, date.year, date.monthValue - 1, date.dayOfMonth).apply {
                            val zone = ZoneId.systemDefault()
                            this.datePicker.minDate = LocalDate.of(1900, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
                            this.datePicker.maxDate = LocalDate.of(2200, 12, 31).atStartOfDay(zone).toInstant().toEpochMilli()
                        }.show()
                    }, Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.CalendarToday, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(dateFilter?.let { LocalDate.ofEpochDay(it).toString() } ?: tr(language,"اختر تاريخاً", "Choose date"))
                    }
                    if (dateFilter != null) TextButton(onClick = { dateFilter = null }) { Text(tr(language,"إزالة التاريخ", "Clear date")) }
                }
            }, confirmButton = { TextButton(onClick = { filtersOpen = false }) { Text(tr(language,"تطبيق", "Apply")) } },
            dismissButton = { TextButton(onClick = { dateFilter = null; statusFilter = null; categoryFilter = null; priorityFilter = null; filtersOpen = false }) { Text(tr(language,"إعادة ضبط", "Reset")) } })
    }
    failedItem?.let { item ->
        var reason by rememberSaveable(item.task.id) { mutableStateOf(item.task.failureReason) }
        AlertDialog(onDismissRequest = { failedTaskId = null }, title = { Text(tr(language, "سبب عدم الإنجاز", "Why wasn't it completed?")) },
            text = { OutlinedTextField(value = reason, onValueChange = { if (it.length <= 2000) reason = it }, modifier = Modifier.fillMaxWidth(),
                label = { Text(tr(language,"السبب", "Reason")) }, minLines = 3, maxLines = 6) },
            confirmButton = { Button(onClick = {
                undoable(item, tr(language,"تم تسجيل عدم الإنجاز", "Failure logged")) { onStatus(item, TaskStatus.FAILED, reason.trim()) }
                failedTaskId = null
            }, enabled = reason.isNotBlank()) { Text(tr(language,"حفظ", "Save")) } },
            dismissButton = { TextButton(onClick = { failedTaskId = null }) { Text(tr(language,"إلغاء", "Cancel")) } })
    }
}

@Composable
private fun HomeChoice(label: String, current: String, options: List<Pair<String?, String>>, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text(current, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Default.ArrowDropDown, null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (id, title) -> DropdownMenuItem(text = { Text(title) }, onClick = { onSelect(id); open = false }) }
            }
        }
    }
}

@Composable
private fun ProgressSummary(language: AppLanguage, total: Int, completed: Int) {
    val progress = if (total == 0) 0f else completed.toFloat() / total
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr(language,"التقدم اليومي", "Daily progress"), style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(tr(language,"$completed من $total مهام مكتملة", "$completed of $total tasks completed"),
                        color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium)
                }
                Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
            }
            LinearProgressIndicator(progress = progress, modifier = Modifier.fillMaxWidth().height(9.dp),
                color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f))
        }
    }
}

@Composable
private fun TaskListCard(item: TaskWithSubtasks, category: Category?, language: AppLanguage, clock: State<java.time.Instant>,
                         onEdit: () -> Unit, onComplete: () -> Unit, onDelete: () -> Unit, onFail: () -> Unit) {
    val task = item.task
    val color = priorityColor(task.priority)
    var menuOpen by remember { mutableStateOf(false) }
    OutlinedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                IconButton(onClick = onComplete, modifier = Modifier.size(48.dp)) {
                    Icon(if (task.status == TaskStatus.COMPLETED) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        tr(language, "تبديل حالة الإنجاز", "Toggle completion"), tint = if (task.status == TaskStatus.COMPLETED) MaterialTheme.colorScheme.primary else color)
                }
                Column(Modifier.weight(1f).clickable(onClick = onEdit).padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(task.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (task.description.isNotBlank()) Text(task.description, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CalendarToday, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(5.dp))
                        Text(formatTaskSchedule(task), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.testTag("delete-task")) {
                    Icon(Icons.Default.Delete, tr(language, "حذف المهمة", "Delete task"), tint = MaterialTheme.colorScheme.error)
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, tr(language,"خيارات المهمة", "Task options")) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text(tr(language,"تعديل", "Edit")) }, onClick = { menuOpen = false; onEdit() }, leadingIcon = { Icon(Icons.Default.Edit, null) })
                        DropdownMenuItem(text = { Text(tr(language,"تسجيل عدم الإنجاز", "Log failure")) }, onClick = { menuOpen = false; onFail() }, leadingIcon = { Icon(Icons.Default.Flag, null) })
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallTag(priorityLabel(language, task.priority), color)
                category?.let { SmallTag(it.name, Color(it.color.toInt())) }
                val stateColor = when (task.status) {
                    TaskStatus.COMPLETED -> MaterialTheme.colorScheme.primary
                    TaskStatus.PENDING -> MaterialTheme.colorScheme.secondary
                    TaskStatus.FAILED -> MaterialTheme.colorScheme.error
                }
                SmallTag(statusLabel(language, task.status), stateColor)
                if (task.repeat != RepeatRule.NONE) Icon(Icons.Default.Repeat, tr(language, "متكررة", "Repeating"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                if (task.reminderAt != null) Icon(Icons.Default.Notifications, tr(language,"تذكير", "Reminder"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TaskProgressSection(item, language, clock)
            if (task.failureReason.isNotBlank() && task.status == TaskStatus.FAILED) Text(task.failureReason,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SmallTag(label: String, color: Color) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(50)) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(8.dp).background(color, CircleShape))
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
