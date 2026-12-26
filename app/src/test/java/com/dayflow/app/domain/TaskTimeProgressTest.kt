package com.dayflow.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class TaskTimeProgressTest {
    private val day = LocalDate.of(2026, 12, 25).toEpochDay()
    private val utc = ZoneId.of("UTC")
    private val timed = Task(title = "Timed task", startDate = day, endDate = day,
        startMinute = 9 * 60, endMinute = 10 * 60)

    @Test fun legacyTasksSpanInclusiveDates() {
        val legacy = Task(title = "Legacy", startDate = day, endDate = day + 1)
        assertEquals(Instant.parse("2026-12-25T00:00:00Z"), legacy.startInstant(utc))
        assertEquals(Instant.parse("2026-12-27T00:00:00Z"), legacy.endInstant(utc))
        val progress = legacy.timeProgress(Instant.parse("2026-12-25T00:00:00Z"), utc)
        assertEquals(172800L, progress.totalSeconds)
        assertEquals(172800L, progress.remainingSeconds)
        assertEquals(TaskTimePhase.ACTIVE, progress.phase)
    }

    @Test fun countdownUpdatesAtSecondPrecision() {
        val progress = timed.timeProgress(Instant.parse("2026-12-25T09:30:01.100Z"), utc)
        assertEquals(3600L, progress.totalSeconds)
        assertEquals(1801L, progress.elapsedSeconds)
        assertEquals(1799L, progress.remainingSeconds)
        assertEquals(1801f / 3600, progress.fraction, 0.0001f)
        assertEquals(TaskTimePhase.ACTIVE, progress.phase)
    }

    @Test fun upcomingAndEndedAreNotCompletion() {
        val upcoming = timed.timeProgress(Instant.parse("2026-12-25T08:30:00Z"), utc)
        assertEquals(TaskTimePhase.UPCOMING, upcoming.phase)
        assertEquals(5400L, upcoming.remainingSeconds)
        assertEquals(0L, upcoming.elapsedSeconds)
        val ended = timed.timeProgress(Instant.parse("2026-12-25T10:00:00Z"), utc)
        assertEquals(TaskTimePhase.ENDED, ended.phase)
        assertEquals(0L, ended.remainingSeconds)
        assertEquals(3600L, ended.elapsedSeconds)
        assertEquals(1f, ended.fraction, 0f)
    }

    @Test fun completedTaskFreezesAndFailedTaskStopsCountdown() {
        val finished = timed.copy(status = TaskStatus.COMPLETED,
            completedAt = Instant.parse("2026-12-25T09:15:00Z").toEpochMilli())
        val later = Instant.parse("2026-12-26T10:00:00Z")
        val early = finished.timeProgress(later, utc)
        assertEquals(TaskTimePhase.COMPLETED, early.phase)
        assertEquals(900L, early.elapsedSeconds)
        assertEquals(0L, early.remainingSeconds)
        assertEquals(.25f, early.fraction, 0f)
        val failed = timed.copy(status = TaskStatus.FAILED).timeProgress(later, utc)
        assertEquals(TaskTimePhase.FAILED, failed.phase)
        assertEquals(0L, failed.remainingSeconds)
    }

    @Test fun boundsAndChronologicalOrderAreValidated() {
        assertFalse(timed.copy(startMinute = -1).hasValidSchedule())
        assertFalse(timed.copy(endMinute = 1440).hasValidSchedule())
        assertFalse(timed.copy(endMinute = 539).hasValidSchedule())
        assertTrue(timed.copy(endMinute = timed.startMinute).hasValidSchedule())
        assertTrue(timed.copy(startMinute = null, endMinute = 0).hasValidSchedule())
        assertTrue(timed.copy(startMinute = 1439, endMinute = null).hasValidSchedule())
        assertTrue(timed.copy(startMinute = 1439, endMinute = 0, endDate = day + 1).hasValidSchedule())
    }

    @Test fun midnightInstantIsVisibleWithoutDivisionByZero() {
        val point = timed.copy(startMinute = 0, endMinute = 0)
        assertTrue(point.includesDay(day))
        assertEquals(1L, point.dayCount())
        val at = point.startInstant(utc)
        assertEquals(TaskTimePhase.UPCOMING, point.timeProgress(at.minusSeconds(1), utc).phase)
        val progress = point.timeProgress(at, utc)
        assertEquals(TaskTimePhase.ENDED, progress.phase)
        assertEquals(0L, progress.totalSeconds)
        assertTrue(progress.fraction.isFinite())
    }

    @Test fun daylightSavingSpringAndAutumnUseRealElapsedTime() {
        val zone = ZoneId.of("America/New_York")
        val spring = LocalDate.of(2024, 3, 10).toEpochDay()
        val autumn = LocalDate.of(2024, 11, 3).toEpochDay()
        val whole = Task(title = "DST", startDate = spring, endDate = spring)
        assertEquals(23L * 3600, whole.timeProgress(whole.startInstant(zone), zone).totalSeconds)
        val fall = whole.copy(startDate = autumn, endDate = autumn)
        assertEquals(25L * 3600, fall.timeProgress(fall.startInstant(zone), zone).totalSeconds)
        // Gap times snap to the transition, never giving negative elapsed or a NaN fraction.
        val gap = whole.copy(startMinute = 150, endMinute = 180)
        assertEquals(gap.startInstant(zone), gap.endInstant(zone))
        val progress = gap.timeProgress(gap.startInstant(zone), zone)
        assertEquals(0L, progress.totalSeconds)
        assertEquals(0L, progress.remainingSeconds)
        assertFalse(progress.fraction.isNaN())
    }
}
