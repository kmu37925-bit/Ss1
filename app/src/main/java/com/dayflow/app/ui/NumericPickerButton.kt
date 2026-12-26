package com.dayflow.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dayflow.app.domain.AppLanguage
import java.time.LocalDate

// Keep partial edits local to the dialog. Only valid, confirmed values update a draft.
@Composable
internal fun NumericPickerButton(
    label: String,
    value: String,
    language: AppLanguage,
    onApply: (Long) -> Unit,
    minimumYear: Int = 1900,
    maximum: LocalDate = LocalDate.of(2200, 12, 31)
) {
    var open by rememberSaveable { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(Icons.Default.Keyboard, tr(language, "كتابة $label", "Type $label"))
    }
    if (!open) return
    val date = '-' in value
    val parts = value.split('-', ':')
    var first by rememberSaveable { mutableStateOf(parts[0]) }
    var second by rememberSaveable { mutableStateOf(parts[1]) }
    var third by rememberSaveable { mutableStateOf(parts.getOrNull(2).orEmpty()) }
    val parsed = if (date) parseDay(first, second, third, minimumYear, maximum) else parseMinute(first, second)
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (date) {
                    Digits(tr(language, "السنة", "Year"), first, 4) { first = it }
                    Digits(tr(language, "الشهر", "Month"), second, 2) { second = it }
                    Digits(tr(language, "اليوم", "Day"), third, 2) { third = it }
                } else {
                    Digits(tr(language, "الساعة (00–23)", "Hour (00–23)"), first, 2) { first = it }
                    Digits(tr(language, "الدقيقة (00–59)", "Minute (00–59)"), second, 2) { second = it }
                }
                if (parsed == null) Text(tr(language, "راجع الأرقام المدخلة", "Check the numbers"), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = { parsed?.let(onApply); open = false }, enabled = parsed != null) {
                Text(tr(language, "تطبيق", "Apply"))
            }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(tr(language, "إلغاء", "Cancel")) } }
    )
}

@Composable
private fun Digits(label: String, value: String, length: Int, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= length && it.all(Char::isDigit)) onChange(it) },
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

internal fun parseDay(year: String, month: String, day: String, minimumYear: Int, maximum: LocalDate): Long? {
    val y = year.toIntOrNull() ?: return null
    val m = month.toIntOrNull() ?: return null
    val d = day.toIntOrNull() ?: return null
    if (y !in minimumYear..maximum.year) return null
    return try {
        LocalDate.of(y, m, d).takeIf { it <= maximum }?.toEpochDay()
    } catch (_: java.time.DateTimeException) {
        null
    }
}

internal fun parseMinute(hour: String, minute: String): Long? {
    val h = hour.toIntOrNull() ?: return null
    val m = minute.toIntOrNull() ?: return null
    return if (h in 0..23 && m in 0..59) h * 60L + m else null
}
