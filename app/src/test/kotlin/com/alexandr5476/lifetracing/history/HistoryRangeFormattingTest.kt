package com.alexandr5476.lifetracing.history

import com.alexandr5476.lifetracing.plan.shortWeekRange
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.components.TemporalPart
import com.alexandr5476.lifetracing.ui.components.temporalFormatter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class HistoryRangeFormattingTest {
    private val russian = Locale.forLanguageTag("ru")

    @Test
    fun ordinaryDayShowsOneDateAndBothClocks() {
        val range =
            HistoricalRange(
                Instant.parse("2026-11-29T08:05:00Z"),
                Instant.parse("2026-11-29T12:14:00Z"),
                ZoneId.of("Europe/Moscow"),
            ).details(russian)
        assertEquals(1, Regex("2026").findAll(range).count())
        assertEquals(1, Regex("Europe/Moscow").findAll(range).count())
        assertTrue(range.contains("11:05") && range.contains("15:14"))
    }

    @Test
    fun repeatedLocalTimeKeepsTheDistinctOffsets() {
        val zone = ZoneId.of("Europe/Berlin")
        val earlier = Instant.parse("2026-10-25T00:30:00Z")
        val later = Instant.parse("2026-10-25T01:30:00Z")
        assertTrue(HistoricalRange(null, earlier, zone).details(russian).contains("UTC+02:00"))
        assertTrue(HistoricalRange(null, later, zone).details(russian).contains("UTC+01:00"))
        val range = HistoricalRange(earlier, later, zone).details(russian)
        assertTrue(range.contains("UTC+02:00") && range.contains("UTC+01:00"))
    }

    @Test
    fun compactRowsNeverLeakZonesOffsetsOrDates() {
        val moscow = ZoneId.of("Europe/Moscow")
        val urals = ZoneId.of("Asia/Yekaterinburg")
        val first = Instant.parse("2026-10-25T07:00:00.123Z")
        val last = first.plusSeconds(7200)

        fun clocks(
            start: Instant?,
            end: Instant,
            to: ZoneId,
        ) = HistoricalRange(start, end, moscow, to).clocks(russian)
        assertEquals("10:00–14:00", clocks(first, last, urals))
        assertEquals("10:00–02:00", clocks(first, first.plusSeconds(57600), moscow))
        assertEquals("14:00", clocks(null, last, urals))
        val details = HistoricalRange(first, last.plusSeconds(86400), moscow, urals).details(russian)
        assertTrue(details.contains("Europe/Moscow") && details.contains("Asia/Yekaterinburg"))
        assertEquals(2, Regex("2026").findAll(details).count())
        assertFalse(details.contains(".123"))
    }

    @Test
    fun compactRepeatedHourAndPreciseEditorHaveDifferentJobs() {
        val zone = ZoneId.of("Europe/Berlin")
        val start = Instant.parse("2026-10-25T00:30:00.923Z")
        val end = start.plusSeconds(3600)
        assertEquals("02:30–02:30", HistoricalRange(start, end, zone).clocks(russian))
        val conflict = HistoricalRange(start, end, zone).conflict(russian)
        assertTrue(conflict.contains("UTC+02:00") && conflict.contains("UTC+01:00"))
        assertFalse(conflict.contains(".923"))
        listOf(start, end).forEach { instant ->
            val local = instant.toHistoricalLocalDateTime(zone)
            assertEquals(
                HistoricalLocalDateTimeResolution.Resolved(instant),
                resolveHistoricalLocalDateTime(local.text, zone, local.selectedOffset),
            )
        }
    }

    @Test
    fun weekHeaderNamesEachMonthOnce() {
        assertEquals("23 – 29 ноября", shortWeekRange(LocalDate.of(2026, 11, 23), russian))
        val crossing = shortWeekRange(LocalDate.of(2026, 11, 30), russian)
        assertTrue(crossing.startsWith("30 ноя") && crossing.endsWith("6 декабря"))
        assertFalse(crossing.contains("2026"))
        val sameMonth = shortWeekRange(LocalDate.of(2026, 11, 23), russian, abbreviated = true)
        assertTrue(sameMonth.startsWith("23–29 ноя") && sameMonth.length < "23 – 29 ноября".length)
        val differentYears = shortWeekRange(LocalDate.of(2026, 12, 28), Locale.US, abbreviated = true)
        assertEquals("28 Dec – 3 Jan", differentYears)
    }

    @Test
    fun abbreviatedDatesKeepTheDayYearAndClockPrecision() {
        val moment = LocalDateTime.parse("2026-09-15T10:04:03.327")
        for (short in listOf(false, true)) {
            val format = temporalFormatter(TemporalPart.MOMENT, false, russian, abbreviated = short)
            val printed = format.format(moment)
            assertEquals(moment.withNano(0), LocalDateTime.parse(printed, format))
            assertFalse(printed.contains(".327"))
            val minuteFormat = temporalFormatter(TemporalPart.MOMENT, true, russian, abbreviated = short)
            assertEquals(
                moment.withNano(0).withSecond(0),
                LocalDateTime.parse(minuteFormat.format(moment), minuteFormat),
            )
        }
    }
}
