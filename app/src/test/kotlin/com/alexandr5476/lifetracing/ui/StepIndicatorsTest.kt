package com.alexandr5476.lifetracing.ui

import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.OccurrenceCompletionReason
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class StepIndicatorsTest {
    @Test
    fun ordinaryCompletionNeedsNoExtraLabelButDeparturesFromTheSequenceDo() {
        for (reason in OccurrenceCompletionReason.entries + null) {
            val actual = stepOutcome(RuntimeOccurrenceStatus.COMPLETED, reason)
            when (reason) {
                OccurrenceCompletionReason.JUMP -> assertEquals(R.string.sequence_history_reason_jump, actual)
                OccurrenceCompletionReason.SEQUENCE_ENDED_EARLY ->
                    assertEquals(
                        R.string.sequence_history_reason_early,
                        actual,
                    )
                else -> assertNull(actual)
            }
        }
    }

    @Test
    fun aDeletedOrSkippedStepRetainsItsOwnStatusEvenWithAnEarlierReason() {
        assertEquals(
            R.string.history_occurrence_deleted_execution,
            stepOutcome(RuntimeOccurrenceStatus.DELETED_EXECUTION, OccurrenceCompletionReason.JUMP),
        )
        assertEquals(
            R.string.history_occurrence_skipped,
            stepOutcome(RuntimeOccurrenceStatus.SKIPPED, OccurrenceCompletionReason.SEQUENCE_ENDED_EARLY),
        )
    }
}
