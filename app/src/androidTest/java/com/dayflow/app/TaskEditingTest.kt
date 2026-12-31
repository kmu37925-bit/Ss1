package com.dayflow.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dayflow.app.domain.*
import com.dayflow.app.ui.DayFlowTheme
import com.dayflow.app.ui.HomeScreen
import com.dayflow.app.ui.TaskEditor
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TaskEditingTest {
    @get:Rule val compose = createComposeRule()
    private val day = LocalDate.of(2030, 3, 1).toEpochDay()
    private val item = TaskWithSubtasks(Task(title = "Legacy", startDate = day, endDate = day))

    @Test fun deletionOnlyAfterExplicitConfirmation() {
        var deleted = 0
        compose.setContent {
            DayFlowTheme(AppLanguage.EN, AppTheme.LIGHT) {
                HomeScreen(listOf(item), emptyList(), AppLanguage.EN,
                    onAdd = {}, onEdit = {}, onDelete = { _, done -> deleted++; done {} }, onStatus = { _, _, _, _ -> })
            }
        }
        compose.onNodeWithTag("task-list").performScrollToKey(item.task.id)
        val row = compose.onNodeWithTag("task-swipe").performScrollTo()
        row.performTouchInput { swipeLeft() }
        compose.waitForIdle()
        row.performTouchInput { swipeRight() }
        compose.onNodeWithTag("confirm-delete").assertDoesNotExist()
        compose.onNodeWithTag("delete-task").performClick()
        compose.onNodeWithTag("cancel-delete").performClick()
        compose.runOnIdle { assertEquals(0, deleted) }
        compose.onNodeWithTag("delete-task").performClick()
        compose.onNodeWithTag("confirm-delete").performClick()
        compose.runOnIdle { assertEquals(1, deleted) }
    }

    @Test fun saveEnabledOnlyAfterBusyWorkEnds() {
        val busy = androidx.compose.runtime.mutableStateOf(true)
        var saves = 0
        compose.setContent {
            DayFlowTheme(AppLanguage.EN, AppTheme.LIGHT) {
                TaskEditor(item, day, emptyList(), AppLanguage.EN, { saves++ }, {}, busy.value)
            }
        }
        compose.onNodeWithTag("save-task").assertIsNotEnabled()
        compose.runOnIdle { busy.value = false }
        compose.onNodeWithTag("save-task").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, saves) }
    }

    @Test fun unchangedLegacyEditorPreservesNullTimes() {
        var result: TaskWithSubtasks? = null
        compose.setContent {
            DayFlowTheme(AppLanguage.EN, AppTheme.LIGHT) {
                TaskEditor(item, day, emptyList(), AppLanguage.EN, { result = it }, {})
            }
        }
        compose.onNodeWithTag("save-task").performClick()
        compose.runOnIdle { assertEquals(item, result) }
    }
}
