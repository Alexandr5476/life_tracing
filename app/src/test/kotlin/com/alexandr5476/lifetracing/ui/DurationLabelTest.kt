package com.alexandr5476.lifetracing.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration

class DurationLabelTest {
    @Test
    fun durationUsesWholeSecondsAndOnlyNonemptyUnits() {
        val duration = Duration.ofHours(12_345).plusMillis(125)
        val hours = DurationUnit.HOURS to 12_345L
        assertEquals(listOf(hours), durationParts(duration))
        assertEquals(listOf(hours, DurationUnit.SECONDS to 1L), durationParts(duration.plusSeconds(1)))
        assertEquals(listOf(DurationUnit.MINUTES to 1L), durationParts(Duration.ofMinutes(1)))
    }

    @Test
    fun countdownClampsAtZeroAndDropsFractionsWithoutRoundingUp() {
        val seconds = DurationUnit.SECONDS
        val minutes = DurationUnit.MINUTES
        for (duration in listOf(Duration.ZERO, Duration.ofSeconds(-1), Duration.ofMillis(1))) {
            assertEquals(listOf(seconds to 0L), durationParts(duration))
        }
        assertEquals(listOf(minutes to 1L, seconds to 5L), durationParts(Duration.ofSeconds(65)))
        assertEquals(listOf(minutes to 7L, seconds to 5L), durationParts(Duration.ofSeconds(425)))
        assertEquals(
            listOf(DurationUnit.HOURS to 1L, minutes to 5L, seconds to 1L),
            durationParts(Duration.ofMillis(3_901_999)),
        )
    }

    @Test
    fun minutePrecisionPreservesZeroAndTruncatesOnlyTheDisplay() {
        assertEquals(listOf(DurationUnit.MINUTES to 0L), durationParts(Duration.ofMillis(59_999), false))
        assertEquals(listOf(DurationUnit.MINUTES to 1L), durationParts(Duration.ofSeconds(65), false))
        assertEquals(listOf(DurationUnit.HOURS to 2L), durationParts(Duration.ofSeconds(7_205), false))
    }
}
