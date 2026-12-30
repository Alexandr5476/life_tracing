package com.alexandr5476.lifetracing.launcher

import com.alexandr5476.lifetracing.domain.ActivityEntryValue
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateField
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CategoryOption
import com.alexandr5476.lifetracing.domain.CategoryOptionId
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

@Suppress("MaxLineLength")
class StartOptionsTest {
    private val now = Instant.parse("2026-11-01T12:00:00Z")
    private val berlin = ZoneId.of("Europe/Berlin")

    @Test
    fun launchActionMatchesTheResolvedCommandForEachKindOfTimeEntry() {
        val clock = now.minusSeconds(60)
        val measured = template().initialStartOptions(clock, berlin)
        val mark =
            template()
                .copy(
                    timeTrackingMode = TimeTrackingMode.NO_LIVE_TRACKING,
                ).initialStartOptions(clock, berlin)
        val completed = measured.copy(completedText = now.optionTime(berlin).text)
        for (draft in listOf(measured, measured.copy(completedText = " "), completed, mark)) {
            val command = draft.validate(now, berlin) as StartOptionsValidation.Valid
            assertEquals(command.proposal.isLive, draft.launchTimes().startsSession)
        }
        val sequence = measured.launchTimes().copy(end = null)
        assertTrue(sequence.startsSession)
        assertTrue(sequence.resolve(now) is LaunchTimeResult.Valid)
        val emptyMark = mark.copy(completedText = "").launchTimes()
        assertEquals(false, emptyMark.startsSession)
        assertEquals(LaunchTimeResult.Invalid(StartOptionsIssue.INVALID_END), emptyMark.resolve(now))
    }

    @Test
    fun openingActivityOptionsRetainsTheCapturedMillisecondInstantWithoutAnEdit() {
        val captured = Instant.parse("2026-11-30T10:14:36.560Z")
        val generated = template().initialStartOptions(captured, ZoneOffset.UTC)
        val result = generated.validate(captured.plusSeconds(7), ZoneOffset.UTC) as StartOptionsValidation.Valid
        assertEquals(captured, result.proposal.startedAt)
    }

    @Test
    fun androidClockNanosecondsAreAcceptedByStartOptions() {
        val clock = Instant.parse("2026-11-30T10:14:36.560119123Z")
        val generated = template().initialStartOptions(clock, ZoneOffset.UTC)
        val draft = generated.copy(startedText = clock.toString().removeSuffix("Z"))
        val result = draft.validate(clock.plusSeconds(10), ZoneOffset.UTC) as StartOptionsValidation.Valid
        assertTrue(result.proposal.isLive)
        assertEquals(clock, result.proposal.startedAt)
    }

    @Test
    fun nonexistentAmbiguousFutureAndReversedTimesDoNotProduceCommands() {
        val template = template()
        val gap = template.initialStartOptions(now, berlin).copy(startedText = "2026-03-29T02:30", startedOffset = null)
        assertEquals(
            StartOptionsIssue.NONEXISTENT_START,
            (gap.validate(now, berlin) as StartOptionsValidation.Invalid).issue,
        )

        val overlap = gap.copy(startedText = "2026-10-25T02:30")
        val ambiguous = overlap.validate(now, berlin) as StartOptionsValidation.Invalid
        assertEquals(StartOptionsIssue.AMBIGUOUS_START, ambiguous.issue)
        assertEquals(2, ambiguous.offsets.size)
        val resolved = overlap.copy(startedOffset = ambiguous.offsets.last()).validate(now, berlin)
        assertTrue(resolved is StartOptionsValidation.Valid)

        val future = gap.copy(startedText = "2026-11-02T12:00")
        assertEquals(
            StartOptionsIssue.FUTURE_START,
            (future.validate(now, berlin) as StartOptionsValidation.Invalid).issue,
        )
        val reversed = gap.copy(startedText = "2026-10-25T04:00", completedText = "2026-10-25T03:00")
        assertEquals(
            StartOptionsIssue.REVERSED_INTERVAL,
            (reversed.validate(now, berlin) as StartOptionsValidation.Invalid).issue,
        )
    }

    @Test
    fun openingDuringRepeatedHourKeepsBothKnownInstantsButAnEditedClockRequiresAnExplicitOffset() {
        val occurrences = listOf("00:30", "01:30").map { Instant.parse("2026-10-25T$it:00.327Z") }
        for (instant in occurrences) {
            val draft = template().initialStartOptions(instant, berlin)
            val offset = berlin.rules.getOffset(instant)
            assertEquals(offset, draft.startedOffset)
            assertEquals(2, draft.startedOffsets.size)
            val unchanged = draft.validate(now, berlin) as StartOptionsValidation.Valid
            assertEquals(instant, unchanged.proposal.startedAt)
            assertEquals(draft, draft.withStart(draft.startedText))
            val edited = draft.withStart("2026-10-25T02:31")
            assertEquals(null, edited.startedOffset)
            assertEquals(draft.startedOffsets, edited.startedOffsets)
            val unresolved = edited.validate(now, berlin) as StartOptionsValidation.Invalid
            assertEquals(StartOptionsIssue.AMBIGUOUS_START, unresolved.issue)
            assertEquals(draft.startedOffsets, unresolved.offsets)

            val mark =
                template()
                    .copy(timeTrackingMode = TimeTrackingMode.NO_LIVE_TRACKING)
                    .initialStartOptions(instant, berlin)
            assertEquals(offset, mark.completedOffset)
            assertEquals(draft.startedOffsets, mark.completedOffsets)
            val proposal = (mark.validate(now, berlin) as StartOptionsValidation.Valid).proposal
            assertEquals(instant, proposal.completedAt)
            assertEquals(null, proposal.startedAt)
            assertEquals(mark, mark.withEnd(mark.completedText))
            val changed = mark.withEnd("2026-10-25T02:31")
            assertEquals(null, changed.completedOffset)
            val invalid = changed.validate(now, berlin) as StartOptionsValidation.Invalid
            assertEquals(StartOptionsIssue.AMBIGUOUS_END, invalid.issue)
            assertEquals(mark.completedOffsets, changed.completedOffsets)
        }
    }

    @Test
    fun offsetFromDifferentZoneCannotChangeAnUnambiguousLocalTime() {
        val draft =
            template().initialStartOptions(now, ZoneOffset.UTC).copy(
                startedText = "2026-08-20T09:00",
                startedOffset = ZoneOffset.ofHours(5),
            )
        val result = draft.validate(now, ZoneOffset.UTC) as StartOptionsValidation.Valid
        assertEquals(Instant.parse("2026-08-20T09:00:00Z"), result.proposal.startedAt)
    }

    @Test
    fun crossMidnightAndFieldValuesRetainExactProvenanceAndMissing() {
        val template = template(fields = true)
        val draft =
            template.initialStartOptions(now, ZoneOffset.UTC).copy(
                startedText = "2026-08-20T23:50",
                completedText = "2026-08-21T00:30",
            )
        val result = draft.validate(now, ZoneOffset.UTC) as StartOptionsValidation.Valid
        assertEquals(Instant.parse("2026-08-20T23:50:00Z"), result.proposal.startedAt)
        assertEquals(Instant.parse("2026-08-21T00:30:00Z"), result.proposal.completedAt)
        assertEquals(1, result.proposal.expectedRevision)
        assertEquals(
            listOf(
                ActivityEntryValue.Number(0),
                ActivityEntryValue.Category(
                    com.alexandr5476.lifetracing.domain.ActivityEntryOptionReference
                        .Template(CategoryOptionId("option")),
                ),
                ActivityEntryValue.Missing,
            ),
            result.proposal.values.map { it.value },
        )
        val edited =
            draft.copy(
                values =
                    draft.values +
                        mapOf(
                            ActivityTemplateFieldId("number") to
                                draft.values.getValue(ActivityTemplateFieldId("number")).copy(numberText = "12"),
                            ActivityTemplateFieldId("category") to
                                draft.values
                                    .getValue(ActivityTemplateFieldId("category"))
                                    .copy(selectedOptionId = CategoryOptionId("other")),
                            ActivityTemplateFieldId("text") to
                                draft.values
                                    .getValue(ActivityTemplateFieldId("text"))
                                    .copy(text = "actual", missing = false),
                        ),
            )
        val actual =
            (
                edited.validate(
                    now,
                    ZoneOffset.UTC,
                ) as StartOptionsValidation.Valid
            ).proposal.values.map { it.value }
        assertEquals(ActivityEntryValue.Number(12_000), actual[0])
        assertEquals(
            ActivityEntryValue.Category(
                com.alexandr5476.lifetracing.domain.ActivityEntryOptionReference
                    .Template(CategoryOptionId("other")),
            ),
            actual[1],
        )
        assertEquals(ActivityEntryValue.Text("actual"), actual[2])
    }

    private fun template(fields: Boolean = false) =
        ActivityTemplate(
            ActivityTemplateId("activity"),
            "activity",
            null,
            TimeTrackingMode.STOPWATCH,
            null,
            StatisticsSeriesId("series"),
            1,
            now,
            now,
            fields =
                if (!fields) {
                    emptyList()
                } else {
                    listOf(
                        ActivityTemplateField(
                            ActivityTemplateFieldId("number"),
                            0,
                            "Number",
                            CustomFieldType.NUMBER,
                            displayPrecision = 0,
                            defaultNumberScaled = 0,
                            createdAt = now,
                            updatedAt = now,
                        ),
                        ActivityTemplateField(
                            ActivityTemplateFieldId("category"),
                            1,
                            "Category",
                            CustomFieldType.CATEGORY,
                            defaultCategoryOptionId = CategoryOptionId("option"),
                            createdAt = now,
                            updatedAt = now,
                            categoryOptions =
                                listOf(
                                    CategoryOption(CategoryOptionId("option"), 0, "One"),
                                    CategoryOption(CategoryOptionId("other"), 1, "Two"),
                                ),
                        ),
                        ActivityTemplateField(
                            ActivityTemplateFieldId("text"),
                            2,
                            "Text",
                            CustomFieldType.TEXT,
                            createdAt = now,
                            updatedAt = now,
                        ),
                    )
                },
        )
}
