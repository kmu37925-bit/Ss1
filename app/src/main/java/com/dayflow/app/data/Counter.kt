package com.dayflow.app.data

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.room.Entity
import androidx.room.PrimaryKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

data class Tick(val utc: Long, val uptime: Long, val boot: Int)

class DeviceClock @Inject constructor(@ApplicationContext context: Context) {
    private val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    fun now() = Tick(System.currentTimeMillis(), SystemClock.elapsedRealtime(), boot)
}

@Entity(tableName = "counter")
data class Counter(
    @PrimaryKey val id: Int = 1,
    val elapsed: Long = 0,
    val running: Boolean = false,
    val utc: Long = 0,
    val uptime: Long = 0,
    val boot: Int = -1,
    val uncertain: Boolean = false
) {
    fun at(now: Tick, run: Boolean = running): Counter {
        if (!running && !run && utc == 0L) return this
        val sameBoot = boot >= 0 && boot == now.boot && now.uptime >= uptime
        val delta = if (sameBoot) now.uptime - uptime else now.utc - utc
        return copy(elapsed = if (running) elapsed + delta.coerceAtLeast(0) else elapsed,
            running = run, utc = now.utc, uptime = now.uptime, boot = now.boot,
            uncertain = uncertain || (running && delta < 0))
    }
}

enum class Delivery { SCHEDULED, POSTED, BLOCKED, CANCELLED, FAILED, EXPIRED }

@Entity(tableName = "history", primaryKeys = ["taskId", "due"])
data class Notice(
    val taskId: String, val due: Long, val title: String, val details: String,
    val note: String, val state: String, val updated: Long
)

fun TaskEntity.notice(state: Delivery) = Notice(id, requireNotNull(reminderAt), title,
    description, reminderNote, state.name, System.currentTimeMillis())

