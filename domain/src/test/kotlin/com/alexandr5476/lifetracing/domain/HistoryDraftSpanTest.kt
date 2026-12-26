package com.alexandr5476.lifetracing.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant

class HistoryDraftSpanTest {
    @Test
    fun explicitReplacementPausesFillOnlyUncoveredPartsOfPerformedSpan() {
        fun at(second: Long) = Instant.ofEpochSecond(second)

        fun interval(
            start: Long,
            end: Long,
        ) = SequenceInterval(
            SequenceIntervalId("$start-$end"),
            SequenceIntervalKind.EXPLICIT_PAUSE,
            at(start),
            at(end),
            null,
        )
        val step = TimelineSpan(at(10), at(30))
        assertEquals(
            listOf(TimelineSpan(at(12), at(16)), TimelineSpan(at(22), at(24))),
            step.uncoveredBy(listOf(interval(19, 22), interval(24, 35), interval(5, 12), interval(16, 20))),
        )
        assertEquals(emptyList<TimelineSpan>(), TimelineSpan(at(10), at(10)).uncoveredBy(emptyList()))
        assertEquals(listOf(step), step.uncoveredBy(emptyList()))
    }
}
