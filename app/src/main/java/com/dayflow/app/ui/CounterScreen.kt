package com.dayflow.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dayflow.app.data.Delivery
import com.dayflow.app.domain.AppLanguage
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
fun CounterScreen(vm: DayFlowViewModel, language: AppLanguage) {
    fun t(ar: String, en: String) = tr(language, ar, en)
    val state by vm.counter.collectAsStateWithLifecycle()
    val timer = state ?: return
    var now by remember { mutableStateOf(vm.clock.now()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(timer, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                now = vm.clock.now()
                delay(1000L - timer.at(now).elapsed % 1000L)
            } while (timer.running)
        }
    }
    val seconds = timer.at(now).elapsed / 1000L
    val idle = !timer.running && timer.utc == 0L
    var manual by rememberSaveable { mutableStateOf(false) }
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toEpochDay()) }
    var minute by rememberSaveable { mutableStateOf(LocalTime.now().toSecondOfDay() / 60) }
    var reset by rememberSaveable { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    val local = LocalDate.ofEpochDay(day).atTime(minute / 60, minute % 60)
    val past = local.atZone(zone).toInstant().toEpochMilli()
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        Text(t("العداد التصاعدي", "Elapsed time"), style = MaterialTheme.typography.headlineSmall)
        Box(Modifier.widthIn(max = 310.dp).fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(10.dp)) {
                val stroke = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(colors.primaryContainer, style = stroke)
                drawArc(Brush.sweepGradient(listOf(colors.primary, colors.tertiary, colors.primary)),
                    -90f, (seconds % 60) * 6f, false, style = stroke)
                drawCircle(colors.surfaceVariant.copy(alpha = .34f), radius = size.minDimension * .44f)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text((seconds / 86400).toString(), style = MaterialTheme.typography.displayMedium, color = colors.primary)
                Text(t("أيام", "Days"), color = colors.onSurfaceVariant)
                Text(String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600 % 24,
                    seconds / 60 % 60, seconds % 60), style = MaterialTheme.typography.headlineMedium,
                    fontFamily = FontFamily.Monospace, modifier = Modifier.testTag("counter-time"))
                Text(t("ساعات · دقائق · ثوانٍ", "Hours · Minutes · Seconds"), style = MaterialTheme.typography.labelMedium)
            }
        }
        if (timer.at(now).uncertain) Text(t("المدة تقريبية لاعتمادها على ساعة الجهاز.",
            "Time is approximate because it depends on the device clock."), color = colors.error)
        if (idle) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!manual, { manual = false }, { Text(t("من الآن", "From now")) })
                FilterChip(manual, { manual = true }, { Text(t("بداية سابقة", "Earlier start")) })
            }
            if (manual) {
                val date = local.toLocalDate().toString()
                val time = local.toLocalTime().toString()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(date)
                    NumericPickerButton(t("تاريخ البداية", "Start date"), date, language, { day = it },
                        maximum = LocalDate.now())
                    Text(time)
                    NumericPickerButton(t("وقت البداية", "Start time"), time, language, { minute = it.toInt() })
                }
            }
        }
        val valid = !idle || !manual || (past <= System.currentTimeMillis() && zone.rules.getValidOffsets(local).isNotEmpty())
        if (!valid) Text(t("اختر وقتاً سابقاً صالحاً", "Choose a valid past time"), color = colors.error)
        Button(onClick = { vm.changeCounter(timer, start = if (idle && manual) past else null) },
            enabled = valid, modifier = Modifier.fillMaxWidth().testTag("counter-toggle")) {
            Text(when {
                idle -> t("بدء", "Start")
                timer.running -> t("إيقاف مؤقت", "Pause")
                else -> t("استئناف", "Resume")
            })
        }
        if (!idle) OutlinedButton(onClick = { reset = true }, Modifier.fillMaxWidth().testTag("counter-reset")) {
            Text(t("إعادة ضبط", "Reset"))
        }
    }
    if (reset) AlertDialog(onDismissRequest = { reset = false },
        title = { Text(t("تصفير العداد؟", "Reset elapsed time?")) },
        confirmButton = { TextButton(modifier = Modifier.testTag("confirm-reset"), onClick = {
            reset = false
            manual = false
            vm.changeCounter(timer, reset = true)
        }) { Text(t("تصفير", "Reset")) } },
        dismissButton = { TextButton(onClick = { reset = false }) { Text(t("إلغاء", "Cancel")) } })
}

@Composable
fun HistoryScreen(vm: DayFlowViewModel, language: AppLanguage) {
    val rows by vm.history.collectAsStateWithLifecycle()
    val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).withZone(ZoneId.systemDefault())
    fun t(ar: String, en: String) = tr(language, ar, en)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(t("سجل الإشعارات", "Notification history"), style = MaterialTheme.typography.headlineSmall) }
        if (rows.isEmpty()) item { Text(t("لا توجد إشعارات بعد", "No notifications yet")) }
        items(rows, key = { it.taskId + ":" + it.due }) { row ->
            val status = when (Delivery.valueOf(row.state)) {
                Delivery.SCHEDULED -> t("مجدول", "Scheduled")
                Delivery.POSTED -> t("أُرسل", "Posted")
                Delivery.BLOCKED -> t("الإشعارات معطلة", "Blocked")
                Delivery.CANCELLED -> t("ملغى", "Cancelled")
                Delivery.FAILED -> t("تعذر الإرسال", "Failed")
                Delivery.EXPIRED -> t("انتهى الموعد", "Expired")
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(row.title, style = MaterialTheme.typography.titleMedium)
                    if (row.details.isNotBlank()) Text(row.details)
                    if (row.note.isNotBlank()) Text(row.note)
                    Text(formatter.format(Instant.ofEpochMilli(row.due)))
                    Text(status + " · " + formatter.format(Instant.ofEpochMilli(row.updated)),
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
fun PasswordDialog(language: AppLanguage, export: Boolean, close: () -> Unit, submit: (CharArray?) -> Unit) {
    fun t(ar: String, en: String) = tr(language, ar, en)
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val valid = if (export) password.length >= 8 && password == confirmation else password.isEmpty() || password.length >= 8
    AlertDialog(onDismissRequest = close,
        title = { Text(if (export) t("تشفير النسخة", "Encrypt backup") else t("استعادة", "Restore")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (export) t("٨ أحرف على الأقل. لا يمكن استرجاع كلمة المرور.", "At least 8 characters. Passwords cannot be recovered.")
                    else t("اتركه فارغاً لملف JSON غير المشفّر.", "Leave blank for plain JSON."))
                OutlinedTextField(password, { if (it.length <= 256) password = it }, singleLine = true,
                    label = { Text(t("كلمة المرور", "Password")) }, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (export) OutlinedTextField(confirmation, { if (it.length <= 256) confirmation = it }, singleLine = true,
                    label = { Text(t("تأكيد كلمة المرور", "Confirm password")) }, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = {
            submit(if (password.isEmpty()) null else password.toCharArray())
        }) { Text(t("متابعة", "Continue")) } },
        dismissButton = { TextButton(onClick = close) { Text(t("إلغاء", "Cancel")) } })
}
