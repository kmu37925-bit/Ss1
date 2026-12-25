package com.dayflow.app.reminders

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dayflow.app.domain.TaskRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ReminderEntryPoint {
    fun delivery(): ReminderDelivery
    fun repository(): TaskRepository
    fun scheduler(): ReminderScheduler
}

internal fun reminderEntryPoint(context: Context): ReminderEntryPoint =
    EntryPointAccessors.fromApplication(context.applicationContext, ReminderEntryPoint::class.java)

class ReminderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_TASK_ID) ?: return Result.failure()
        val expectedAt = inputData.getLong(KEY_REMINDER_AT, -1)
        if (expectedAt < 0) return Result.failure()
        return try {
            reminderEntryPoint(applicationContext).delivery().deliver(id, expectedAt)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

class ReconcileReminderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        reminderEntryPoint(applicationContext).repository().reconcileReminders()
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Result.retry()
    }
}
