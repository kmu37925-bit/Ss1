package com.dayflow.app.ui

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class NumericPickerTest {
    @Test fun acceptsArabicAndWesternDigitsAndRejectsBadDates() {
        val max = LocalDate.of(2200, 12, 31)
        assertEquals(LocalDate.of(2024, 2, 29).toEpochDay(), parseDay("٢٠٢٤", "02", "٢٩", 1900, max))
        assertNull(parseDay("2025", "02", "29", 1900, max))
        assertNull(parseDay("1899", "12", "31", 1900, max))
        assertNull(parseDay("2201", "1", "1", 1900, max))
        assertNull(parseDay("2025", "", "1", 1900, max))
    }

    @Test fun validates24HourTime() {
        assertEquals(0L, parseMinute("00", "00"))
        assertEquals(1439L, parseMinute("٢٣", "٥٩"))
        assertNull(parseMinute("24", "00"))
        assertNull(parseMinute("23", "60"))
        assertNull(parseMinute("", "09"))
    }
}
