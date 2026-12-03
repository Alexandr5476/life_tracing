package com.alexandr5476.lifetracing.history

import com.alexandr5476.lifetracing.plan.shortWeekRange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class HistoryRangeFormattingTest {
    private val russian = Locale.forLanguageTag("ru")

    @Test
    fun ordinaryDayShowsOneDateAndBothClocks() {
        val range =
            compactHistoryRange(
                Instant.parse("2026-11-29T08:05:00Z"),
                Instant.parse("2026-11-29T12:14:00Z"),
                ZoneId.of("Europe/Moscow"),
                russian,
            )
        assertEquals(1, Regex("2026").findAll(range).count())
        assertEquals(0, Regex("Europe/Moscow").findAll(range).count())
        assertTrue(range.contains("11:05") && range.contains("15:14"))
    }

    @Test
    fun repeatedLocalTimeKeepsTheDistinctOffsets() {
        val zone = ZoneId.of("Europe/Berlin")
        val earlier = Instant.parse("2026-10-25T00:30:00Z")
        val later = Instant.parse("2026-10-25T01:30:00Z")
        assertTrue(compactHistoryRange(null, earlier, zone, russian).contains("UTC+02:00"))
        assertTrue(compactHistoryRange(null, later, zone, russian).contains("UTC+01:00"))
        val range = compactHistoryRange(earlier, later, zone, russian)
        assertTrue(range.contains("UTC+02:00") && range.contains("UTC+01:00"))
    }

    @Test
    fun weekHeaderNamesEachMonthOnce() {
        assertEquals("23 – 29 ноября", shortWeekRange(LocalDate.of(2026, 11, 23), russian))
        val crossing = shortWeekRange(LocalDate.of(2026, 11, 30), russian)
        assertTrue(crossing.startsWith("30 ноя") && crossing.endsWith("6 декабря"))
        assertFalse(crossing.contains("2026"))
    }
}
