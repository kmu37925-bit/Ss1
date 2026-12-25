package com.dayflow.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dayflow.app.domain.AppLanguage
import com.dayflow.app.domain.AppTheme
import com.dayflow.app.domain.Subtask
import com.dayflow.app.domain.Task
import com.dayflow.app.domain.TaskStatus
import com.dayflow.app.domain.TaskWithSubtasks
import com.dayflow.app.ui.DayFlowTheme
import com.dayflow.app.ui.TaskProgressSection
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TaskProgressUiTest {
    @get:Rule val compose = createComposeRule()

    private val date = LocalDate.of(2030, 1, 15)
    private val zone = ZoneId.systemDefault()
    private val initial = date.atTime(12, 34, 56).atZone(zone).toInstant()
    private val task = Task(
        title = "Audit progress",
        startDate = date.toEpochDay(),
        endDate = date.toEpochDay(),
        startMinute = 12 * 60 + 30,
        endMinute = 13 * 60
    )
    private val item = TaskWithSubtasks(task, listOf(
        Subtask(taskId = task.id, title = "Done", completed = true),
        Subtask(taskId = task.id, title = "Pending")
    ))

    @Test
    fun countdownTicksIndependentlyOfCompletion() {
        val clock = mutableStateOf(initial)
        compose.setContent {
            DayFlowTheme(AppLanguage.EN, AppTheme.LIGHT) {
                Box(Modifier.fillMaxWidth().padding(12.dp)) {
                    TaskProgressSection(item, AppLanguage.EN, clock)
                }
            }
        }
        // Verify distinct percentages for completed subtasks and scheduled time elapsed.
        compose.onNodeWithText("50%").assertIsDisplayed()
        compose.onNodeWithText("16%").assertIsDisplayed()
        compose.onNodeWithText("0 d · 0 h · 25 min · 4 sec").assertIsDisplayed()
        compose.runOnIdle { clock.value = initial.plusSeconds(1) }
        compose.onNodeWithText("0 d · 0 h · 25 min · 3 sec").assertIsDisplayed()
        compose.onNodeWithText("50%").assertIsDisplayed()
    }

    @Test
    fun arabicExpirationDoesNotCompleteTaskAndClosedTaskHasNoCountdown() {
        val clock = mutableStateOf(date.atTime(13, 0).atZone(zone).toInstant())
        val currentItem = mutableStateOf(item)
        compose.setContent {
            DayFlowTheme(AppLanguage.AR, AppTheme.DARK) {
                Box(Modifier.fillMaxWidth().padding(12.dp)) {
                    TaskProgressSection(currentItem.value, AppLanguage.AR, clock)
                }
            }
        }
        compose.onNodeWithText("50%").assertIsDisplayed()
        compose.onNodeWithText("100%").assertIsDisplayed()
        compose.onNodeWithText("0 يوم · 0 ساعة · 0 دقيقة · 0 ثانية").assertIsDisplayed()
        // Explicit completion, not expiry, changes the real completion percentage to 100%.
        compose.runOnIdle {
            currentItem.value = item.copy(task = task.copy(
                status = TaskStatus.COMPLETED,
                completedAt = clock.value.toEpochMilli()
            ))
        }
        compose.onNodeWithText("100%").assertIsDisplayed()
        compose.onNodeWithText("0 يوم · 0 ساعة · 0 دقيقة · 0 ثانية").assertDoesNotExist()
        compose.onNodeWithText("اكتملت المهمة").assertIsDisplayed()
    }
}
