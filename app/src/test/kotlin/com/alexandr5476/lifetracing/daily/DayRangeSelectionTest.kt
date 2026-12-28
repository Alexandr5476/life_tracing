package com.alexandr5476.lifetracing.daily

import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceSnapshotId
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class DayRangeSelectionTest {
    private val instant = Instant.parse("2026-08-10T11:00:00Z")
    private val day = LocalDate.parse("2026-08-10")
    private val activities =
        (0..5).map {
            CompletedActivityHistoryRoot(
                ActivityExecutionId("id-$it"),
                ActivitySnapshotId("shared"),
                day,
                instant.minusSeconds(it.toLong()),
                null,
                null,
                null,
                "Same",
                null,
                TimeTrackingMode.NO_LIVE_TRACKING,
                null,
                ZoneOffset.UTC,
                null,
            )
        }

    private fun ids(range: IntRange) = activities.slice(range).map { it.executionId }

    @Test
    fun rangesExpandInEitherDirectionAndShrinkOnlyFromTheirEnds() {
        assertEquals(ids(1..4), contiguousSelection(activities, ids(1..1), 4..4))
        assertEquals(ids(1..4), contiguousSelection(activities, ids(4..4), 1..1))
        assertEquals(ids(2..4), contiguousSelection(activities, ids(1..4), 1..1))
        assertEquals(ids(1..3), contiguousSelection(activities, ids(1..4), 4..4))
        assertNull(contiguousSelection(activities, ids(1..4), 3..3))
        assertEquals(emptyList<ActivityExecutionId>(), contiguousSelection(activities, ids(0..0), 0..0))
    }

    @Test
    fun foldedGroupsParticipateAsOneContiguousRange() {
        assertEquals(ids(1..3), contiguousSelection(activities, emptyList(), 1..3))
        assertEquals(ids(0..3), contiguousSelection(activities, ids(0..0), 1..3))
        assertEquals(ids(0..0), contiguousSelection(activities, ids(0..3), 1..3))
        assertEquals(ids(4..5), contiguousSelection(activities, ids(1..5), 1..3))
    }

    @Test
    fun changedMembershipOrAnInterveningSequenceNeverSilentlyShiftsTheSelection() {
        val sequence =
            CompletedSequenceHistoryRoot(
                SequenceExecutionId("sequence"),
                SequenceSnapshotId("snapshot"),
                day,
                instant,
                instant.minusSeconds(1),
                SequenceExecutionStatus.COMPLETED,
                Duration.ofSeconds(1),
                Duration.ZERO,
                Duration.ofSeconds(1),
                null,
                "Other",
                null,
                ZoneOffset.UTC,
                null,
            )
        val mixed = activities.take(2) + sequence + activities.drop(2)
        assertNull(contiguousSelection(mixed, ids(1..1), 3..3))
        assertNull(contiguousSelection(activities.drop(1), ids(0..1), 2..2))
        assertNull(contiguousSelection(activities.reversed(), ids(0..1), 2..2))
        assertNull(contiguousSelection(activities, emptyList(), 0..6))
    }
}
