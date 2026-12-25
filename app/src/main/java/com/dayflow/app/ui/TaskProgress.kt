package com.dayflow.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.dayflow.app.domain.AppLanguage
import com.dayflow.app.domain.Task
import com.dayflow.app.domain.TaskStatus
import com.dayflow.app.domain.TaskTimePhase
import com.dayflow.app.domain.TaskWithSubtasks
import com.dayflow.app.domain.startInstant
import com.dayflow.app.domain.timeProgress
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** A single clock per screen. Visible timer rows observe it; the whole list need not recompose. */
@Composable
internal fun rememberTaskClock(): State<Instant> {
    val owner = LocalLifecycleOwner.current
    return produceState(Instant.now(), owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val now = Instant.now()
                value = now
                // Re-read the wall clock every second, including after sleep or a time change.
                delay(1_000L - Math.floorMod(now.toEpochMilli(), 1_000L))
            }
        }
    }
}

@Composable
internal fun rememberTaskToday(clock: State<Instant>): State<LocalDate> =
    remember(clock) { derivedStateOf { clock.value.atZone(ZoneId.systemDefault()).toLocalDate() } }

private fun roundedUpSeconds(duration: Duration): Long =
    if (duration.isNegative) 0 else duration.seconds + if (duration.nano > 0) 1 else 0

internal fun formatTaskDuration(seconds: Long, language: AppLanguage): String {
    val remaining = seconds.coerceAtLeast(0)
    val days = remaining / 86_400
    val hours = remaining / 3_600 % 24
    val minutes = remaining / 60 % 60
    val secs = remaining % 60
    return tr(language,
        "$days يوم · $hours ساعة · $minutes دقيقة · $secs ثانية",
        "$days d · $hours h · $minutes min · $secs sec")
}

/** Explicit times are shown, while the legacy all-day date range stays familiar. */
internal fun formatTaskSchedule(task: Task): String {
    val formatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
    val start = LocalDate.ofEpochDay(task.startDate).toString()
    val end = LocalDate.ofEpochDay(task.endDate).toString()
    val startTime = task.startMinute?.let { LocalTime.of(it / 60, it % 60).format(formatter) }
    val endTime = task.endMinute?.let { LocalTime.of(it / 60, it % 60).format(formatter) }
    if (start == end && startTime == null && endTime == null) return start
    return "$start${startTime?.let { " $it" }.orEmpty()} – $end${endTime?.let { " $it" }.orEmpty()}"
}

/** Task/subtask completion is deliberately independent from the passage of time. */
@Composable
internal fun TaskProgressSection(item: TaskWithSubtasks, language: AppLanguage, clock: State<Instant>) {
    val completedSubtasks = item.subtasks.count { it.completed }
    val fraction = when {
        item.task.status == TaskStatus.COMPLETED -> 1f
        item.subtasks.isEmpty() -> 0f
        else -> completedSubtasks.toFloat() / item.subtasks.size
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr(language, "إنجاز المهمة", "Task completion"), Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium)
            Text("${(fraction * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(progress = fraction, modifier = Modifier.fillMaxWidth().height(5.dp))
        if (item.subtasks.isNotEmpty()) {
            Text(tr(language, "المهام الفرعية: $completedSubtasks/${item.subtasks.size}", "Subtasks: $completedSubtasks/${item.subtasks.size}"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ScheduleProgress(item.task, language, clock)
    }
}

@Composable
private fun ScheduleProgress(task: Task, language: AppLanguage, clock: State<Instant>) {
    // Closed tasks have no running countdown (and do not subscribe to clock updates).
    val now = if (task.status == TaskStatus.PENDING) clock.value else Instant.now()
    val zone = ZoneId.systemDefault()
    val progress = task.timeProgress(now, zone)
    val palette = MaterialTheme.colorScheme
    val pending = task.status == TaskStatus.PENDING
    val countdown = when (progress.phase) {
        TaskTimePhase.UPCOMING -> roundedUpSeconds(Duration.between(now, task.startInstant(zone)))
        else -> progress.remainingSeconds
    }
    val caption = when (progress.phase) {
        TaskTimePhase.UPCOMING -> tr(language, "الوقت حتى البداية", "Starts in")
        TaskTimePhase.ACTIVE -> tr(language, "الوقت المتبقي", "Time remaining")
        TaskTimePhase.ENDED -> tr(language, "انتهى الوقت المحدد؛ المهمة لم تُغلق بعد", "Time expired; task still pending")
        TaskTimePhase.COMPLETED -> tr(language, "اكتملت المهمة", "Task completed")
        TaskTimePhase.FAILED -> tr(language, "أُغلقت المهمة دون إنجاز", "Task closed without completion")
    }
    val color = when (progress.phase) {
        TaskTimePhase.ENDED, TaskTimePhase.FAILED -> palette.error
        TaskTimePhase.UPCOMING -> palette.onSurfaceVariant
        else -> palette.primary
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(caption, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, color = color)
        if (pending) {
            Text(formatTaskDuration(countdown, language), color = color,
                fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            // Full elapsed duration does not auto-complete a task; a separate completion bar remains.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr(language, "مرور الوقت المحدد", "Scheduled time elapsed"), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium, color = palette.onSurfaceVariant)
                Text("${(progress.fraction * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = palette.onSurfaceVariant)
            }
            LinearProgressIndicator(progress = progress.fraction, modifier = Modifier.fillMaxWidth().height(4.dp),
                color = if (progress.phase == TaskTimePhase.ENDED) palette.error else palette.tertiary)
        }
        Text(tr(language, "المدة: ${formatTaskDuration(progress.totalSeconds, language)}", "Duration: ${formatTaskDuration(progress.totalSeconds, language)}"),
            style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
    }
}
