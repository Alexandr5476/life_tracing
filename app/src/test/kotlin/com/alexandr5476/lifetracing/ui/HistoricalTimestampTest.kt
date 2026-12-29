package com.alexandr5476.lifetracing.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.TimeZone

class HistoricalTimestampTest {
    @Test
    fun aWarningIncludesTheSharedZoneOnceAndDistinguishesBothOccurrencesIncludingUtc() {
        val range =
            HistoricalRange(
                Instant.parse("2026-10-25T00:30:12.123Z"),
                Instant.parse("2026-10-25T01:30:12.124Z"),
                ZoneId.of("Europe/London"),
            )
        val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.UK)
        assertEquals(
            date.format(range.last) + " · 01:30:12 (UTC+01:00) – 01:30:12 (UTC+00:00) · Europe/London",
            range.details(Locale.UK, seconds = true),
        )
        assertEquals("UTC+00:00", ZoneOffset.UTC.utcLabel())
        assertEquals("UTC-03:30", ZoneOffset.ofHoursMinutes(-3, -30).utcLabel())
        assertEquals("01:30–01:30", range.clocks(Locale.UK))
    }

    @Test
    fun crossingTimeZonesUsesEachLocalDateAndOffset() {
        val start = Instant.parse("2026-12-04T22:15:00Z")
        val end = Instant.parse("2026-12-05T00:00:00Z")
        val london = ZoneId.of("Europe/London")
        val helsinki = ZoneId.of("Europe/Helsinki")
        val range = HistoricalRange(start, end, london, helsinki).timestampParts(Locale.UK)
        assertEquals(historicalTimestampParts(start, london, Locale.UK, true), range.first)
        assertEquals(historicalTimestampParts(end, helsinki, Locale.UK, true), range.second)
    }

    @Test
    fun visibleEndpointsKeepSecondsOffsetsAndOriginalDatesWithoutFractions() {
        val zone = ZoneId.of("Europe/Berlin")
        val first = Instant.parse("2026-10-25T00:30:12.123Z")
        val second = Instant.parse("2026-10-25T01:30:12.124Z")
        val midnight = Instant.parse("2026-10-24T21:59:59.999Z")
        for (locale in listOf(Locale.US, Locale.forLanguageTag("ru"))) {
            val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)

            fun assertMoment(
                instant: Instant,
                expected: String,
            ) {
                val text = exactHistoricalTimestamp(instant, zone, locale)
                val day = date.format(instant.atZone(zone))
                assertEquals("$day · $expected · Europe/Berlin", text)
                val local = LocalDateTime.parse(text.substringBefore(" (UTC"), datedClock(locale, seconds = true))
                val offset = ZoneOffset.of(text.substringAfter(" (UTC").substringBefore(")"))
                assertEquals(instant.truncatedTo(ChronoUnit.SECONDS), local.toInstant(offset))
            }
            assertMoment(first, "02:30:12 (UTC+02:00)")
            assertMoment(second, "02:30:12 (UTC+01:00)")
            assertMoment(midnight, "23:59:59 (UTC+02:00)")
            assertMoment(midnight.plusMillis(1), "00:00:00 (UTC+02:00)")
            val move = HistoricalRange(second, first, zone)
            assertEquals(
                date.format(move.last) + " · 02:30:12 (UTC+01:00) → 02:30:12 (UTC+02:00) · Europe/Berlin",
                move.change(locale),
            )
            val priorDay = HistoricalRange(midnight.plusMillis(1), midnight, zone)
            assertEquals(
                date.format(requireNotNull(priorDay.first)) + " · 00:00:00 → " + date.format(priorDay.last) +
                    " · 23:59:59 · Europe/Berlin",
                priorDay.change(locale),
            )
        }
    }

    @Test
    fun equalClocksOnConsecutiveOriginalDatesIncludeBothLocalizedDates() {
        assertRange("2026-06-01T08:00:00Z", "2026-06-02T08:00:00Z", includeDate = true)
    }

    @Test
    fun shortOvernightRangeIncludesBothOriginalDates() {
        assertRange("2026-06-01T21:50:00Z", "2026-06-01T22:30:00Z", includeDate = true)
    }

    @Test
    fun sameOriginalDateStaysCompactEvenAcrossUtcMidnight() {
        assertRange("2026-06-01T22:30:00Z", "2026-06-02T08:00:00Z", includeDate = false)
    }

    @Test
    fun overlapRangeStaysCompactWithEndpointSpecificOffsets() {
        assertRange("2026-10-25T00:30:00Z", "2026-10-25T01:30:00Z", includeDate = false)
    }

    private fun assertRange(
        startText: String,
        endText: String,
        includeDate: Boolean,
    ) {
        val start = Instant.parse(startText)
        val end = Instant.parse(endText)
        val zone = ZoneId.of("Europe/Berlin")
        val previousZone = TimeZone.getDefault()
        try {
            for (deviceZone in listOf("Asia/Tokyo", "America/Los_Angeles")) {
                TimeZone.setDefault(TimeZone.getTimeZone(deviceZone))
                for (locale in listOf(Locale.US, Locale.forLanguageTag("ru"))) {
                    val range = HistoricalRange(start, end, zone).timestampParts(locale)
                    assertEquals(historicalTimestampParts(start, zone, locale, includeDate), range.first)
                    assertEquals(historicalTimestampParts(end, zone, locale, includeDate), range.second)
                    assertNotEquals(range.first, range.second)
                }
            }
        } finally {
            TimeZone.setDefault(previousZone)
        }
    }

    @Test
    fun repeatedClocksKeepDistinctOffsetsAcrossDeviceZoneChanges() {
        val previousZone = TimeZone.getDefault()
        try {
            val berlin = ZoneId.of("Europe/Berlin")
            for (deviceZone in listOf("Asia/Tokyo", "America/Los_Angeles")) {
                TimeZone.setDefault(TimeZone.getTimeZone(deviceZone))
                for (locale in listOf(Locale.US, Locale.forLanguageTag("ru"))) {
                    val first = historicalTimestampParts(Instant.parse("2026-10-25T00:30:00Z"), berlin, locale, false)
                    val second = historicalTimestampParts(Instant.parse("2026-10-25T01:30:00Z"), berlin, locale, false)
                    assertEquals(first.localText, second.localText)
                    assertEquals("+02:00", first.utcOffset)
                    assertEquals("+01:00", second.utcOffset)
                    assertEquals("Europe/Berlin", first.zoneId)
                    assertNotEquals(first, second)
                }
            }
        } finally {
            TimeZone.setDefault(previousZone)
        }
    }

    @Test
    fun springTransitionAndCrossMidnightEndpointsUseTheirOwnLocalDateAndOffset() {
        val zone = ZoneId.of("Europe/Berlin")
        val before =
            historicalTimestampParts(Instant.parse("2026-03-29T00:30:00Z"), zone, Locale.forLanguageTag("ru"), true)
        val after =
            historicalTimestampParts(Instant.parse("2026-03-29T01:30:00Z"), zone, Locale.forLanguageTag("ru"), true)
        assertEquals("+01:00", before.utcOffset)
        assertEquals("+02:00", after.utcOffset)
        assertEquals(true, before.localText.contains("1:30"))
        assertEquals(true, after.localText.contains("3:30"))
        val start = historicalTimestampParts(Instant.parse("2026-10-24T21:30:00Z"), zone, Locale.US, true)
        val end = historicalTimestampParts(Instant.parse("2026-10-25T01:30:00Z"), zone, Locale.US, true)
        assertEquals(true, start.localText.contains("Oct 24"))
        assertEquals(true, end.localText.contains("Oct 25"))
        assertEquals("+00:00", historicalTimestampParts(Instant.EPOCH, ZoneId.of("UTC"), Locale.US, false).utcOffset)
    }
}
