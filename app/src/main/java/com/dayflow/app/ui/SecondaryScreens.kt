package com.dayflow.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dayflow.app.domain.*
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private fun displayDate(date: LocalDate, language: AppLanguage, pattern: String): String =
    date.format(DateTimeFormatter.ofPattern(pattern, if (language == AppLanguage.AR) Locale.forLanguageTag("ar") else Locale.ENGLISH))

private fun taskOverlapsDay(task: Task, day: Long): Boolean = task.includesDay(day)

private fun secondaryStatus(status: TaskStatus, language: AppLanguage): String = when (status) {
    TaskStatus.PENDING -> tr(language, "متبقية", "Pending")
    TaskStatus.COMPLETED -> tr(language, "مكتملة", "Completed")
    TaskStatus.FAILED -> tr(language, "غير منجزة", "Failed")
}

@Composable
fun CalendarScreen(
    tasks: List<TaskWithSubtasks>,
    categories: List<Category>,
    language: AppLanguage,
    onEdit: (TaskWithSubtasks) -> Unit,
    onAdd: (Long) -> Unit
) {
    val taskClock = rememberTaskClock()
    val today by rememberTaskToday(taskClock)
    var selectedDay by rememberSaveable { mutableStateOf(today.toEpochDay()) }
    val selectedDate = LocalDate.ofEpochDay(selectedDay)
    val month = YearMonth.from(selectedDate)
    val firstDay = month.atDay(1)
    val firstOffset = firstDay.dayOfWeek.value % 7 // Sunday is the first column.
    val numberOfRows = (firstOffset + month.lengthOfMonth() + 6) / 7
    val days = remember(tasks, month) {
        (1..month.lengthOfMonth()).associateWith { day ->
            val epoch = month.atDay(day).toEpochDay()
            tasks.filter { taskOverlapsDay(it.task, epoch) }
        }
    }
    val selectedTasks = days[selectedDate.dayOfMonth].orEmpty()
        .sortedWith(compareBy<TaskWithSubtasks> { it.task.status == TaskStatus.COMPLETED }.thenByDescending { it.task.priority.ordinal }.thenBy { it.task.title })
    val headers = if (language == AppLanguage.AR) listOf("أحد", "اثن", "ثلا", "أرب", "خمي", "جمع", "سبت")
        else listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    val palette = MaterialTheme.colorScheme

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(tr(language, "التقويم والتخطيط", "Calendar & planning"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = palette.surfaceVariant)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { selectedDay = month.minusMonths(1).atDay(1).toEpochDay() }) {
                            Text(if (language == AppLanguage.AR) "›" else "‹", modifier = Modifier.semantics { contentDescription = tr(language, "الشهر السابق", "Previous month") }, style = MaterialTheme.typography.headlineSmall)
                        }
                        Text(displayDate(firstDay, language, "MMMM yyyy"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = { selectedDay = month.plusMonths(1).atDay(1).toEpochDay() }) {
                            Text(if (language == AppLanguage.AR) "‹" else "›", modifier = Modifier.semantics { contentDescription = tr(language, "الشهر التالي", "Next month") }, style = MaterialTheme.typography.headlineSmall)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        headers.forEach { label ->
                            Box(Modifier.weight(1f).height(28.dp), contentAlignment = Alignment.Center) {
                                Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }
                        }
                    }
                    repeat(numberOfRows) { week ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            repeat(7) { column ->
                                val day = week * 7 + column - firstOffset + 1
                                if (day !in 1..month.lengthOfMonth()) {
                                    Spacer(Modifier.weight(1f).height(53.dp))
                                } else {
                                    val date = month.atDay(day)
                                    val dayTasks = days[day].orEmpty()
                                    val chosen = selectedDate == date
                                    val isToday = today == date
                                    val bg = when {
                                        chosen -> palette.primary
                                        dayTasks.isNotEmpty() -> palette.secondaryContainer
                                        else -> palette.surface
                                    }
                                    val foreground = when {
                                        chosen -> palette.onPrimary
                                        dayTasks.isNotEmpty() -> palette.onSecondaryContainer
                                        else -> palette.onSurface
                                    }
                                    val shape = RoundedCornerShape(10.dp)
                                    Column(
                                        modifier = Modifier.weight(1f).height(53.dp)
                                            .background(bg, shape)
                                            .then(if (isToday && !chosen) Modifier.border(1.dp, palette.primary, shape) else Modifier)
                                            .clickable { selectedDay = date.toEpochDay() }
                                            .semantics { contentDescription = "${displayDate(date, language, "dd MMMM yyyy")}, ${dayTasks.size} ${tr(language, "مهام", "tasks")}" },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(day.toString(), color = foreground, fontWeight = if (chosen || isToday) FontWeight.Bold else FontWeight.Normal)
                                        if (dayTasks.isNotEmpty()) {
                                            Text(dayTasks.size.toString(), color = foreground, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.size(10.dp).background(palette.secondaryContainer, CircleShape).border(1.dp,palette.outline,CircleShape))
                        Text(tr(language, "أيام تحتوي على مهام أو جزء من فترة مهمة", "Days containing tasks or part of a task range"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { selectedDay = today.toEpochDay() }) { Text(tr(language, "اليوم", "Today")) }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(displayDate(selectedDate, language, if (language == AppLanguage.AR) "EEEE، d MMMM" else "EEEE, d MMMM"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("${selectedTasks.size} ${tr(language, "مهام", "tasks")}", style = MaterialTheme.typography.bodyMedium, color = palette.onSurfaceVariant)
                }
                Button(onClick = { onAdd(selectedDay) }) { Text(tr(language, "إضافة مهمة", "Add task")) }
            }
        }
        if (selectedTasks.isEmpty()) {
            item {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(tr(language, "لا توجد مهام لهذا اليوم", "No tasks on this day"), fontWeight = FontWeight.Medium)
                        Text(tr(language, "اختر يوماً آخر أو أضف مهمة جديدة.", "Choose another day or add a new task."), color = palette.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        items(selectedTasks, key = { it.task.id }) { item ->
            val task = item.task
            val category = categories.firstOrNull { it.id == task.categoryId }
            OutlinedCard(Modifier.fillMaxWidth().clickable { onEdit(item) }) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (category != null) Box(Modifier.size(12.dp).background(Color(category.color), CircleShape))
                        Text(task.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(secondaryStatus(task.status, language), style = MaterialTheme.typography.labelMedium, color = if (task.status == TaskStatus.FAILED) palette.error else palette.primary)
                    }
                    if (category != null) Text(category.name, style = MaterialTheme.typography.labelMedium, color = palette.onSurfaceVariant)
                    Text(formatTaskSchedule(task), style = MaterialTheme.typography.bodySmall)
                    if (task.description.isNotBlank()) Text(task.description, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    TaskProgressSection(item, language, taskClock)
                }
            }
        }
    }
}

@Composable
fun StatisticsScreen(tasks: List<TaskWithSubtasks>, language: AppLanguage) {
    val palette = MaterialTheme.colorScheme
    val total = tasks.size
    val completed = tasks.count { it.task.status == TaskStatus.COMPLETED }
    val pending = tasks.count { it.task.status == TaskStatus.PENDING }
    val failed = tasks.count { it.task.status == TaskStatus.FAILED }
    val completion = if (total == 0) 0f else completed.toFloat() / total
    val taskClock = rememberTaskClock()
    val today by rememberTaskToday(taskClock)
    val taskDetails = remember(tasks) { tasks.sortedWith(compareBy<TaskWithSubtasks> { it.task.status != TaskStatus.PENDING }.thenBy { it.task.endDate }.thenBy { it.task.title }) }
    val week = remember(today, tasks) {
        (6L downTo 0L).map { offset ->
            val date = today.minusDays(offset)
            val scheduled = tasks.filter { taskOverlapsDay(it.task, date.toEpochDay()) }
            val done = scheduled.count { item ->
                val task = item.task
                task.status == TaskStatus.COMPLETED && (task.completedAt?.let {
                    Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() <= date
                } ?: (date == today))
            }
            Triple(date, done, scheduled.size)
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { Text(tr(language, "الإحصائيات", "Statistics"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = palette.primaryContainer), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(progress = completion, modifier = Modifier.fillMaxSize(), strokeWidth = 7.dp, color = palette.primary, trackColor = palette.surface)
                        Text("${(completion * 100).toInt()}%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = palette.onPrimaryContainer)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr(language, "معدل الإنجاز الإجمالي", "Overall completion"), style = MaterialTheme.typography.titleMedium, color = palette.onPrimaryContainer)
                        Text("$completed / $total ${tr(language, "مهام مكتملة", "tasks complete")}", style = MaterialTheme.typography.bodyMedium, color = palette.onPrimaryContainer)
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard(tr(language, "إجمالي المهام", "Total tasks"), total, palette.primaryContainer, palette.onPrimaryContainer, Modifier.weight(1f))
                MetricCard(tr(language, "المكتملة", "Completed"), completed, palette.tertiaryContainer, palette.onTertiaryContainer, Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard(tr(language, "المتبقية", "Pending"), pending, palette.secondaryContainer, palette.onSecondaryContainer, Modifier.weight(1f))
                MetricCard(tr(language, "غير المنجزة", "Failed"), failed, palette.errorContainer, palette.onErrorContainer, Modifier.weight(1f))
            }
        }
        item {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tr(language, "الإنجاز خلال آخر 7 أيام", "Completion over the last 7 days"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(tr(language, "نسبة المهام المقررة لكل يوم التي اكتملت بحلول نهايته.", "Share of tasks scheduled for each day that were completed by its end."), style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth().height(190.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
                        week.forEach { (date, done, scheduled) ->
                            val rate = if (scheduled == 0) 0f else done.toFloat()/scheduled
                            val share = (rate*100).toInt()
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(if (scheduled == 0) "–" else "$share%", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Box(Modifier.fillMaxWidth().height(115.dp), contentAlignment = Alignment.BottomCenter) {
                                    Box(Modifier.width(25.dp).fillMaxHeight().background(palette.surfaceVariant, RoundedCornerShape(6.dp)))
                                    if (rate > 0f) Box(Modifier.width(25.dp).fillMaxHeight(rate).background(palette.primary, RoundedCornerShape(6.dp)))
                                }
                                Text(displayDate(date, language, "EEE"), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("$done/$scheduled", style = MaterialTheme.typography.labelSmall, color = palette.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        item {
            Text(tr(language, "تقدم كل مهمة", "Progress by task"), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold)
        }
        if (taskDetails.isEmpty()) item {
            Text(tr(language, "لا توجد مهام لعرض تقدمها.", "No tasks to show yet."),
                color = palette.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        items(taskDetails, key = { it.task.id }) { item ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(item.task.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(formatTaskSchedule(item.task), style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
                    TaskProgressSection(item, language, taskClock)
                }
            }
        }
        item {
            Text(tr(language, "تُحسب الإحصائيات محلياً من المهام المحفوظة. يمكن تسجيل سبب عدم الإنجاز لتحديد فرص التحسين.", "Statistics are computed locally from saved tasks. Record reasons for failed tasks to identify opportunities to improve."), style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
        }
    }
}

@Composable
private fun MetricCard(label: String, value: Int, background: Color, foreground: Color, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = background)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value.toString(), style = MaterialTheme.typography.headlineMedium, color = foreground, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.bodyMedium, color = foreground)
        }
    }
}

private val suggestedCategoryColors = listOf(0xFF006A60L, 0xFF4865ACL, 0xFFA13D68L, 0xFF8B5800L, 0xFF6A4C93L, 0xFFBA4439L)

@Composable
fun SettingsScreen(
    language: AppLanguage,
    theme: AppTheme,
    categories: List<Category>,
    onLanguage: (AppLanguage) -> Unit,
    onTheme: (AppTheme) -> Unit,
    onSaveCategory: (Category) -> Unit,
    onDeleteCategory: (String) -> Unit,
    onBackup: () -> Unit,
    onEncryptedBackup: () -> Unit,
    onRestore: () -> Unit
) {
    var editingCategoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var editorVisible by rememberSaveable { mutableStateOf(false) }
    var deletingCategoryId by rememberSaveable { mutableStateOf<String?>(null) }
    val categoryEdit = categories.firstOrNull { it.id == editingCategoryId }
    val categoryDelete = categories.firstOrNull { it.id == deletingCategoryId }
    var confirmRestore by rememberSaveable { mutableStateOf(false) }
    val palette = MaterialTheme.colorScheme

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text(tr(language, "الإعدادات", "Settings"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        item {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(tr(language, "اللغة", "Language"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    SettingChoice("العربية", selected = language == AppLanguage.AR, onSelect = { onLanguage(AppLanguage.AR) }, modifier = Modifier.testTag("language-ar"))
                    SettingChoice("English", selected = language == AppLanguage.EN, onSelect = { onLanguage(AppLanguage.EN) })
                }
            }
        }
        item {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(tr(language, "المظهر", "Appearance"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    SettingChoice(tr(language, "تلقائي (حسب النظام)", "System default"), theme == AppTheme.SYSTEM) { onTheme(AppTheme.SYSTEM) }
                    SettingChoice(tr(language, "فاتح", "Light"), theme == AppTheme.LIGHT) { onTheme(AppTheme.LIGHT) }
                    SettingChoice(tr(language, "داكن", "Dark"), theme == AppTheme.DARK) { onTheme(AppTheme.DARK) }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr(language, "التصنيفات", "Categories"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = { editingCategoryId = null; editorVisible = true }) { Text(tr(language, "إضافة", "Add")) }
            }
        }
        if (categories.isEmpty()) item { Text(tr(language, "لا توجد تصنيفات مخصصة بعد.", "No custom categories yet."), style = MaterialTheme.typography.bodyMedium, color = palette.onSurfaceVariant) }
        items(categories, key = { it.id }) { category ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(20.dp).background(Color(category.color), CircleShape).border(1.dp, palette.outline, CircleShape))
                    Text(category.name, Modifier.weight(1f), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { editingCategoryId = category.id; editorVisible = true }) { Text(tr(language, "تعديل", "Edit")) }
                    TextButton(onClick = { deletingCategoryId = category.id }) { Text(tr(language, "حذف", "Delete"), color = palette.error) }
                }
            }
        }
        item {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr(language, "النسخ الاحتياطي والاستعادة", "Backup & restore"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(tr(language, "اختر مكان حفظ ملف JSON بنفسك. لا يُشفّر الملف تلقائياً وقد يتضمن ملاحظات شخصية؛ احفظه في مكان آمن.", "Choose where to save your JSON file. It is not automatically encrypted and may contain personal notes; keep it somewhere safe."), style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
                    Button(onClick = onBackup, modifier = Modifier.fillMaxWidth()) { Text(tr(language, "تصدير نسخة احتياطية (JSON)", "Export backup (JSON)")) }
                    Button(onClick = onEncryptedBackup, modifier = Modifier.fillMaxWidth()) {
                        Text(tr(language, "تصدير مشفّر بكلمة مرور", "Export with password"))
                    }
                    OutlinedButton(onClick = { confirmRestore = true }, modifier = Modifier.fillMaxWidth()) { Text(tr(language, "استيراد نسخة احتياطية", "Import backup")) }
                }
            }
        }
        item { Text(tr(language, "بياناتك محفوظة على جهازك دون الحاجة إلى اتصال بالإنترنت.", "Your data is stored on your device; no internet connection is needed."), style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant) }
    }

    if (editorVisible && (editingCategoryId == null || categoryEdit != null)) CategoryEditor(categoryEdit, language,
        onDismiss = { editorVisible = false; editingCategoryId = null },
        onSave = { updated -> onSaveCategory(updated); editorVisible = false; editingCategoryId = null })
    categoryDelete?.let { selected ->
        AlertDialog(
            onDismissRequest = { deletingCategoryId = null },
            title = { Text(tr(language, "حذف التصنيف؟", "Delete category?")) },
            text = { Text(tr(language, "سيُزال تصنيف «${selected.name}» دون حذف المهام التابعة له.", "The category '${selected.name}' will be removed without deleting its tasks.")) },
            confirmButton = { TextButton(onClick = { onDeleteCategory(selected.id); deletingCategoryId = null }) { Text(tr(language, "حذف", "Delete"), color = palette.error) } },
            dismissButton = { TextButton(onClick = { deletingCategoryId = null }) { Text(tr(language, "إلغاء", "Cancel")) } }
        )
    }
    if (confirmRestore) AlertDialog(
        onDismissRequest = { confirmRestore = false },
        title = { Text(tr(language, "استعادة نسخة احتياطية؟", "Restore backup?")) },
        text = { Text(tr(language, "ستستبدل الاستعادة المهام والتصنيفات، وكذلك العداد والسجل عند تضمينهما. صدّر نسخة أولاً لتحتفظ بمهامك الحالية.", "Restore replaces tasks and categories, plus timer and history when included. Export a backup first to keep your existing tasks.")) },
        confirmButton = { TextButton(onClick = { confirmRestore = false; onRestore() }) { Text(tr(language, "متابعة", "Continue")) } },
        dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text(tr(language, "إلغاء", "Cancel")) } }
    )
}

@Composable
private fun SettingChoice(label: String, selected: Boolean, modifier: Modifier = Modifier, onSelect: () -> Unit) {
    Row(modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onSelect).padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun categoryHex(color: Long): String = "%06X".format(Locale.ROOT, color and 0xFFFFFFL)

@Composable
private fun CategoryEditor(category: Category?, language: AppLanguage, onDismiss: () -> Unit, onSave: (Category) -> Unit) {
    var name by rememberSaveable(category?.id) { mutableStateOf(category?.name.orEmpty()) }
    var hex by rememberSaveable(category?.id) { mutableStateOf(categoryHex(category?.color ?: suggestedCategoryColors.first())) }
    val rgb = hex.takeIf { it.matches(Regex("[0-9a-fA-F]{6}")) }?.toLongOrNull(16)
    val selected = rgb?.let { it or 0xFF000000L }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (category == null) tr(language, "تصنيف جديد", "New category") else tr(language, "تعديل التصنيف", "Edit category")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, label = { Text(tr(language, "اسم التصنيف", "Category name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(tr(language, "لون التصنيف", "Category color"), style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    suggestedCategoryColors.forEach { color ->
                        Box(
                            Modifier.size(34.dp).background(Color(color), CircleShape)
                                .border(if (selected == color) 3.dp else 1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                .clickable { hex = categoryHex(color) }
                                .semantics { contentDescription = "#${categoryHex(color)}" }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = hex, onValueChange = { hex = it.removePrefix("#").take(6) }, label = { Text(tr(language, "لون مخصص (HEX)", "Custom color (HEX)")) }, prefix = { Text("#") }, singleLine = true, isError = rgb == null, modifier = Modifier.weight(1f))
                    Box(Modifier.size(30.dp).background(if (selected != null) Color(selected) else MaterialTheme.colorScheme.surfaceVariant, CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && selected != null, onClick = { if (selected != null) onSave(Category(id = category?.id ?: UUID.randomUUID().toString(), name = name.trim(), color = selected)) }) { Text(tr(language, "حفظ", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(language, "إلغاء", "Cancel")) } }
    )
}
