package com.dayflow.app.data

import java.time.Instant
import java.time.ZoneId
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TimerVaultTest {
    @Test fun pauseResumeRebootAndTimeChanges() {
        val start = Counter().at(Tick(10_000, 500, 7), true)
        val paused = start.at(Tick(2_000, 2500, 7), false)
        assertEquals(2000L, paused.elapsed)
        val resumed = paused.at(Tick(80_000, 900, 8), true)
        assertEquals(2000L, resumed.elapsed)
        assertEquals(2200L, resumed.at(Tick(900_000, 1100, 8)).elapsed)
        assertEquals(4000L, resumed.at(Tick(82_000, 100, 9)).elapsed)
        assertTrue(resumed.at(Tick(82_000, 100, 9)).uncertain)
        assertTrue(resumed.at(Tick(79_000, 100, 9)).uncertain)
        assertEquals(Counter(), Counter().at(Tick(100, 20, 1)))
    }

    @Test fun elapsedAcrossZonesAndDst() {
        val utc = Instant.parse("2026-03-08T06:59:00Z")
        val start = Counter().at(Tick(utc.toEpochMilli(), 20, 1), true)
        for (zone in listOf("America/New_York", "Asia/Baghdad")) {
            val later = utc.atZone(ZoneId.of(zone)).plusMinutes(2).toInstant()
            assertEquals(120000L, start.at(Tick(later.toEpochMilli(), 10, 2)).elapsed)
        }
    }

    @Test fun authenticatedRoundTripRejectsCorruption() {
        val password = "اختبار فقط".toCharArray()
        val bytes = "private notes".toByteArray()
        val file = Vault.seal(bytes, password)
        assertArrayEquals(bytes, Vault.open(file, password))
        assertFalse(file.contentEquals(Vault.seal(bytes, password)))
        assertThrows(Exception::class.java) { Vault.open(file, "incorrect".toCharArray()) }
        assertThrows(Exception::class.java) { Vault.open(file.copyOf(file.size - 1), password) }
        file[25] = (file[25].toInt() xor 1).toByte()
        assertThrows(Exception::class.java) { Vault.open(file, password) }
    }

    @Test fun rejectInvalidIdleCounterAndDanglingActiveNotices() {
        val empty = BackupSnapshot(emptyList(), emptyList(), Counter(), emptyList())
        for (invalid in listOf(Counter(running = true), Counter(elapsed = 1), Counter(uncertain = true))) {
            assertThrows(IllegalArgumentException::class.java) {
                BackupCodec.decode(BackupCodec.encode(empty.copy(counter = invalid)))
            }
        }
        val row = Notice("missing", 200, "title", "", "", "CANCELLED", 100)
        for (state in listOf("SCHEDULED", "BLOCKED", "FAILED")) {
            val bad = empty.copy(history = listOf(row.copy(state = state)))
            assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(BackupCodec.encode(bad)) }
        }
        val cancelled = empty.copy(history = listOf(row))
        assertEquals(cancelled, BackupCodec.decode(BackupCodec.encode(cancelled)))
    }

    @Test fun snapshotIncludesDetachedNoticeAndCounter() {
        val notice = Notice("old", 200, "title", "details", "note", "POSTED", 210)
        val data = BackupSnapshot(emptyList(), emptyList(), Counter(elapsed = 99, utc = 500), listOf(notice))
        val json = BackupCodec.encode(data)
        assertEquals(data, BackupCodec.decode(json))
        val obj = JSONObject(json)
        obj.getJSONObject("counter").put("elapsed", -1)
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(obj.toString()) }
    }
}
