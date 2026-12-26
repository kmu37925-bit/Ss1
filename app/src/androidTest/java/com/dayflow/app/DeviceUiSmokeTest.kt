package com.dayflow.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dayflow.app.data.SettingsRepository
import com.dayflow.app.domain.AppLanguage
import com.dayflow.app.reminders.ReminderEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceUiSmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun actualActivityCreatesTaskPersistsAcrossRecreationAndNavigatesInBothLanguages() {
        // Use the actual production Application and Hilt components on a disposable test device.
        // No test Hilt application or generated test bindings are needed.
        val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        val repository = EntryPointAccessors.fromApplication(context, ReminderEntryPoint::class.java).repository()
        val settings = SettingsRepository(context)
        val previousLanguage = runBlocking { withTimeout(10_000) { settings.language.first() } }
        val uniqueTitle = "Device audit ${UUID.randomUUID().toString().take(8)}"
        try {
            runBlocking { withTimeout(10_000) { settings.setLanguage(AppLanguage.EN) } }
            awaitTag("counter-time")
            // Only exercise a fresh timer on the disposable Actions emulator.
            awaitText("Start")
            awaitTag("counter-toggle").performClick()
            awaitText("Pause")
            compose.activityRule.scenario.recreate()
            awaitText("Pause")
            awaitTag("counter-toggle").performClick()
            awaitText("Resume")
            awaitTag("counter-toggle").performClick()
            awaitText("Pause")
            awaitTag("counter-reset").performScrollTo().performClick()
            awaitText("Cancel")
            compose.onNodeWithText("Cancel").performClick()
            awaitText("Pause")
            awaitTag("counter-reset").performScrollTo().performClick()
            awaitTag("confirm-reset").performClick()
            awaitText("Start")
            awaitTag("history").performClick()
            awaitText("Notification history")
            awaitTag("tab-tasks").performClick()
            awaitText("My tasks")
            awaitTag("new-task").performClick()
            // Set text via semantics without requiring the on-screen keyboard.
            awaitText("Title *")
            // The first editable field in the editor is the title; avoid depending on a
            // particular Material text field label-merging implementation.
            awaitTag("task-title").performTextReplacement(uniqueTitle)
            awaitTag("save-task").performClick()
            val saved = runBlocking {
                withTimeout(15_000) {
                    repository.tasks.first { items -> items.any { it.task.title == uniqueTitle } }
                        .single { it.task.title == uniqueTitle }
                }
            }
            awaitText("My tasks")
            compose.activityRule.scenario.recreate()
            awaitText("My tasks")
            assertEquals(saved, runBlocking {
                withTimeout(10_000) { repository.tasks.first().single { it.task.id == saved.task.id } }
            })

            awaitTag("history").performClick()
            awaitText("Notification history")
            awaitTag("tab-settings").performClick()
            awaitText("Language")
            awaitTag("language-ar").performClick()
            awaitText("اللغة")
            awaitTag("tab-calendar").performClick()
            awaitText("التقويم والتخطيط")
            awaitTag("tab-tasks").performClick()
            awaitText("مهامي")
        } finally {
            // Only remove the test's unique task; do not clear the real repository.
            runBlocking {
                withTimeout(15_000) {
                    repository.tasks.first().filter { it.task.title == uniqueTitle }.forEach {
                        repository.delete(it.task.id)
                    }
                    settings.setLanguage(previousLanguage)
                }
            }
        }
    }

    private fun awaitTag(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size == 1
        }
        return compose.onNodeWithTag(tag)
    }

    private fun awaitText(text: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
