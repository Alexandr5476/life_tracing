package com.alexandr5476.lifetracing.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class RecordedTimeTest {
    private val start = Instant.parse("2026-01-17T07:00:00.727Z")
    private val moscow = ZoneId.of("Europe/Moscow")
    private val ekb = ZoneId.of("Asia/Yekaterinburg")
    private val end = start.plusSeconds(7200)

    @Test
    fun pausedTimeUsesInstantsAndTheOffsetLabelUsesBothRecordedZones() {
        val time = RecordedTime(start, end, moscow, ekb, Duration.ofMinutes(105))
        assertEquals(Duration.ofMinutes(15), time.paused)
        assertEquals(Duration.ofHours(2), time.offsetDelta)
        assertEquals(Duration.ofHours(-2), time.copy(zone = ekb, endZone = moscow).offsetDelta)
        assertEquals(Duration.ofMinutes(165), time.copy(endZone = ZoneId.of("Asia/Kathmandu")).offsetDelta)
        assertNull(time.copy(endZone = null).offsetDelta)
        assertNull(time.copy(duration = Duration.ofHours(2)).paused)
        assertNull(time.copy(start = null, duration = null).paused)
        assertNull(time.copy(start = null).offsetDelta)
        assertEquals(Duration.ofHours(2), time.copy(duration = Duration.ZERO).paused)
    }

    @Test
    fun unknownEndZoneKeepsTheRecordedRegionAcrossAnOffsetTransition() {
        val before = Instant.parse("2026-10-25T00:30:00.327Z")
        val elapsed = Duration.ofHours(1)
        val time = RecordedTime(before, before + elapsed, ZoneId.of("Europe/Berlin"), null, elapsed)
        assertEquals(Duration.ofHours(-1), time.offsetDelta)
        assertNull(time.paused)
    }
}
