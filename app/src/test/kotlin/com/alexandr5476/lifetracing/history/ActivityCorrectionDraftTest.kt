package com.alexandr5476.lifetracing.history

import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection
import com.alexandr5476.lifetracing.domain.ActivitySnapshotField
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.HistoryReplacementActivity
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class ActivityCorrectionDraftTest : ActivityHistoryMutationTestFixture() {
    @Test
    fun namesakesCanBeSwitchedAndReturningRestoresOnlyTheOriginalDraft() =
        runBlocking {
            val source = ActivityTemplateId("source")
            val original = detail().copy(sourceTemplateId = source)
            val test = fixture(original)
            try {
                test.awaitLoaded()
                val editor = test.controller
                editor.enterEditor()
                val selected = candidate("other")
                val newId = selected.fields.single().id
                editor.dispatch(ActivityHistoryMutationAction.EditComment("Keep"))
                editor.dispatch(ActivityHistoryMutationAction.EditNumber(numberId, "0"))
                val prior =
                    editor.state.value.draft!!
                        .values
                editor.dispatch(ActivityHistoryMutationAction.ChooseActivity(selected))
                assertTrue(editor.state.value.unsavedChanges)
                val replaced = editor.state.value.draft!!
                assertEquals("Keep", replaced.shortComment)
                assertEquals("5", replaced.values.getValue(newId).numberText)
                editor.dispatch(ActivityHistoryMutationAction.EditNumber(newId, "45"))
                editor.dispatch(ActivityHistoryMutationAction.ChooseActivity(candidate("other")))
                assertEquals(
                    "45",
                    editor.state.value.draft!!
                        .values
                        .getValue(newId)
                        .numberText,
                )
                editor.dispatch(ActivityHistoryMutationAction.RequestDelete)
                assertFalse(editor.state.value.deleteConfirmation)
                editor.dispatch(ActivityHistoryMutationAction.ChooseActivity(candidate(source.value)))
                assertNull(
                    editor.state.value.draft!!
                        .replacement,
                )
                assertEquals(
                    prior,
                    editor.state.value.draft!!
                        .values,
                )
                editor.dispatch(ActivityHistoryMutationAction.Cancel)
                assertFalse(editor.state.value.unsavedChanges)
                assertTrue(
                    editor.state.value.draft!!
                        .values
                        .getValue(numberId)
                        .missing,
                )
                assertEquals(0, test.correctAttempts)
            } finally {
                test.close()
            }
        }

    @Test
    fun undoPreservesTheOriginalAmbiguousInstantAndUnroundedNumber() =
        runBlocking {
            val early = Instant.parse("2026-10-25T00:10:00.327Z")
            val late = Instant.parse("2026-10-25T01:10:00.727Z")
            val base = detail(startedAt = early, completedAt = late)
            val number = base.fields.first().copy(actualValue = ActivityHistoryActualValue.Number(5123))
            val test = fixture(base.copy(fields = listOf(number)))
            try {
                test.awaitLoaded()
                val editor = test.controller
                editor.enterEditor()
                editor.dispatch(ActivityHistoryMutationAction.EditStarted("2026-10-25 01:50"))
                assertTrue(editor.state.value.unsavedChanges)
                editor.dispatch(ActivityHistoryMutationAction.EditStarted("2026-10-25 02:10"))
                editor.dispatch(ActivityHistoryMutationAction.EditNumber(numberId, "9"))
                assertTrue(editor.state.value.unsavedChanges)
                editor.dispatch(ActivityHistoryMutationAction.EditNumber(numberId, "5"))
                assertFalse(editor.state.value.unsavedChanges)
                editor.dispatch(ActivityHistoryMutationAction.EditComment("changed"))
                editor.dispatch(ActivityHistoryMutationAction.Save)
                val command = test.corrections.single()
                assertEquals(ActivityHistoryTimeCorrection.Timed(early, late), command.time)
                assertEquals(listOf(NumberExecutionValue(numberId, 5123)), command.values)
            } finally {
                test.close()
            }
        }

    @Test
    fun reassigningTheTemporaryStopwatchKeepsItsSharedBoundaryWithoutProposingANewInterval() =
        runBlocking {
            val handoff = Instant.parse("2026-01-15T09:00:00.431Z")
            val end = handoff.plusMillis(20111)
            val original = detail(startedAt = handoff, completedAt = end)
            val test = fixture(original, overlaps = { start, _, _ -> start <= handoff })
            try {
                test.awaitLoaded()
                val editor = test.controller
                editor.enterEditor()
                val reading = candidate("reading")
                editor.dispatch(ActivityHistoryMutationAction.ChooseActivity(reading))
                editor.dispatch(ActivityHistoryMutationAction.EditNumber(reading.fields.single().id, "7"))
                editor.dispatch(ActivityHistoryMutationAction.Save)
                assertFalse(editor.state.value.overlapWarning)
                assertTrue(test.overlapCalls.isEmpty())
                val saved = test.corrections.single()
                assertEquals(ActivityHistoryTimeCorrection.Timed(handoff, end), saved.time)
                assertEquals(reading.snapshot, saved.replacement)
                assertEquals(listOf(NumberExecutionValue(reading.fields.single().id, 7000)), saved.values)
            } finally {
                test.close()
            }
        }

    @Test
    fun movingEitherBoundaryDuringReassignmentStillWarnsAndCancelKeepsTheSelection() =
        runBlocking {
            val changes =
                listOf(
                    ActivityHistoryMutationAction.EditStarted("2026-01-15 09:59"),
                    ActivityHistoryMutationAction.EditCompleted("2026-01-15 11:01"),
                )
            for (change in changes) {
                val test = fixture(detail(), overlaps = { _, _, _ -> true })
                try {
                    test.awaitLoaded()
                    val editor = test.controller
                    editor.enterEditor()
                    val target = candidate("reading")
                    editor.dispatch(ActivityHistoryMutationAction.ChooseActivity(target))
                    editor.dispatch(change)
                    editor.dispatch(ActivityHistoryMutationAction.Save)
                    assertTrue(editor.state.value.overlapWarning)
                    assertEquals(1, test.overlapCalls.size)
                    editor.dispatch(ActivityHistoryMutationAction.CancelOverlap)
                    assertTrue(test.corrections.isEmpty())
                    val draft = requireNotNull(editor.state.value.draft)
                    assertEquals(target, draft.replacement)
                    editor.dispatch(ActivityHistoryMutationAction.Save)
                    editor.dispatch(ActivityHistoryMutationAction.ProceedOverlap)
                    assertEquals(target.snapshot, test.corrections.single().replacement)
                } finally {
                    test.close()
                }
            }
        }

    private fun candidate(id: String): HistoryReplacementActivity {
        val field =
            detail().fields.first().copy(
                id = ActivitySnapshotFieldId("field-$id"),
                actualValue = ActivityHistoryActualValue.Number(5000),
            )
        val snapshot =
            ActivityConfigSnapshot(
                ActivitySnapshotId("new-$id"),
                "Activity",
                null,
                TimeTrackingMode.STOPWATCH,
                null,
                ActivityTemplateId(id),
                1L,
                StatisticsSeriesId(id),
                false,
                token,
                fields =
                    listOf(
                        ActivitySnapshotField(
                            field.id,
                            ActivityTemplateFieldId(id),
                            0,
                            field.name,
                            type = field.type,
                            displayPrecision = field.displayPrecision,
                            defaultNumberScaled = 5000,
                        ),
                    ),
            )
        return HistoryReplacementActivity(snapshot, listOf(field))
    }
}
