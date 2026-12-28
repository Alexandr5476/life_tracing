package com.alexandr5476.lifetracing.launcher

import com.alexandr5476.lifetracing.domain.LibraryLaunchTarget
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.SequenceTemplateId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class SequenceStartOptionsTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val now = Instant.parse("2026-10-25T01:37:00.345Z")
    private val target =
        LibraryLaunchTarget.Sequence(
            LibraryTemplateId.Sequence(SequenceTemplateId("id")),
            "Routines",
            Duration.ofSeconds(10),
            7L,
        )
    private val draft = SequenceStartDraft.initial(target, now, zone)

    @Test
    fun elapsedAndLocalMethodsResolveOneInstantEvenInsideRepeatedHour() {
        val elapsed = draft.withElapsed("7", now)
        assertEquals(now.minusSeconds(420), elapsed.resolve(now, zone).instant)
        assertEquals(ZoneOffset.ofHours(1), elapsed.startedOffset)
        assertEquals(now.minusSeconds(420), elapsed.withLocal(elapsed.startedText).resolve(now, zone).instant)
        assertEquals(now.minusSeconds(420), draft.withElapsed("0:07:00", now).resolve(now, zone).instant)
        val ambiguous = elapsed.withLocal("2026-10-25T02:31")
        assertNull(ambiguous.startedOffset)
        assertEquals(StartOptionsIssue.AMBIGUOUS_START, ambiguous.resolve(now, zone).issue)
        assertEquals(
            Instant.parse("2026-10-25T00:31:00Z"),
            ambiguous.choose(ZoneOffset.ofHours(2)).resolve(now, zone).instant,
        )
        assertEquals(StartOptionsIssue.ZONE_CHANGED, elapsed.resolve(now, ZoneOffset.UTC).issue)
    }

    @Test
    fun zoneChangeRequiresReviewAndKeepsTheElapsedInstantButLocalEntryKeepsWallTime() {
        val elapsed = draft.withElapsed("7", now)
        val local = draft.withLocal("2026-10-25T00:20:00")
        val moscow = ZoneId.of("Europe/Moscow")
        val reviewedElapsed = elapsed.reviewIssue(elapsed.resolve(now, moscow), moscow)
        assertEquals(StartOptionsIssue.ZONE_CHANGED, reviewedElapsed.issue)
        assertEquals("7", reviewedElapsed.elapsed)
        assertEquals(now.minusSeconds(420), reviewedElapsed.resolve(now.plusSeconds(5), moscow).instant)
        val reviewedLocal = local.reviewIssue(local.resolve(now, moscow), moscow)
        assertEquals(StartOptionsIssue.ZONE_CHANGED, reviewedLocal.issue)
        assertEquals(local.startedText, reviewedLocal.startedText)
        assertEquals(Instant.parse("2026-10-24T21:20:00Z"), reviewedLocal.resolve(now, moscow).instant)
    }

    @Test
    fun nonexistentFutureAndInvalidDurationsNeverReachTheWriter() {
        assertEquals(StartOptionsIssue.NONEXISTENT_START, draft.withLocal("2026-03-29T02:30").resolve(now, zone).issue)
        assertEquals(StartOptionsIssue.FUTURE_START, draft.withLocal("2027-01-01T01:00").resolve(now, zone).issue)
        for (text in listOf("", "-1", "1:60:01", "0:00:00:00", "9223372036854775807")) {
            assertEquals(StartOptionsIssue.INVALID_ELAPSED, draft.withElapsed(text, now).resolve(now, zone).issue)
        }
    }
}
