@file:Suppress("LongParameterList", "MaxLineLength")

package com.alexandr5476.lifetracing.history

import com.alexandr5476.lifetracing.domain.ActivityCompletionReason
import com.alexandr5476.lifetracing.domain.ActivityEntryFieldReference
import com.alexandr5476.lifetracing.domain.ActivityEntryOptionReference
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityEntryValue
import com.alexandr5476.lifetracing.domain.ActivityExecution
import com.alexandr5476.lifetracing.domain.ActivityExecutionContext
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityExecutionStatus
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateField
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.CategoryOption
import com.alexandr5476.lifetracing.domain.CategoryOptionId
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.PlanActivityRowMetadata
import com.alexandr5476.lifetracing.domain.StaleLauncherTargetException
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.TemplateChoice
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

@Suppress("LargeClass") // One controller fixture keeps historical command and admission prerequisites explicit.
class ManualActivityEntryControllerTest {
    @Test
    fun untouchedRoundedNumberDefaultsRetainExactStorageIncludingLongBoundaries() =
        runBlocking {
            for (case in listOf(0, 1).flatMap { precision ->
                listOf(12555L, -12555L, Long.MAX_VALUE, Long.MIN_VALUE, Long.MAX_VALUE - 1, Long.MIN_VALUE + 1).map {
                    it to
                        precision
                }
            }) {
                val (scaled, precision) = case
                val source = timedTemplate()
                val number = source.fields.first().copy(defaultNumberScaled = scaled, displayPrecision = precision)
                val fixture = fixture(source.copy(fields = listOf(number)))
                try {
                    fixture.select()
                    fixture.controller.dispatch(ManualActivityEntryAction.Save)
                    assertInstanceOf(ManualEntryCommand.Committed::class.java, fixture.controller.state.value.command)
                    assertEquals(
                        ActivityEntryValue.Number(scaled),
                        fixture.timed
                            .single()
                            .values
                            .single()
                            .value,
                    )
                    assertEquals(source.revision, fixture.timed.single().expectedTemplateRevision)
                } finally {
                    fixture.close()
                }
            }
        }

    @Test
    fun sameTextNumberInputFromMissingIsAnExplicitEdit() =
        runBlocking {
            val source = timedTemplate()
            val fixture =
                fixture(
                    source.copy(
                        fields =
                            listOf(
                                source.fields.first().copy(defaultNumberScaled = 12555, displayPrecision = 1),
                            ),
                    ),
                )
            try {
                fixture.select()
                fixture.controller.dispatch(ManualActivityEntryAction.SetMissing(NUMBER_ID))
                fixture.controller.dispatch(ManualActivityEntryAction.EditNumber(NUMBER_ID, "12.6"))
                fixture.controller.dispatch(ManualActivityEntryAction.SetPresent(NUMBER_ID))
                fixture.controller.dispatch(ManualActivityEntryAction.Save)
                assertEquals(
                    ActivityEntryValue.Number(12600),
                    fixture.timed
                        .single()
                        .values
                        .single()
                        .value,
                )
                assertEquals(
                    12555L,
                    (fixture.controller.state.value.selected as ManualEntryLoad.Content)
                        .value.fields
                        .single()
                        .defaultNumberScaled,
                )
            } finally {
                fixture.close()
            }
        }

    @Test
    fun missingRestorationAndUnchangedTextCallbackRetainExactNumberDefault() =
        runBlocking {
            val source = timedTemplate()
            val fixture =
                fixture(
                    source.copy(
                        fields = listOf(source.fields.first().copy(defaultNumberScaled = 12555, displayPrecision = 1)),
                    ),
                )
            try {
                fixture.select()
                assertEquals(
                    "12.6",
                    fixture.controller.state.value.values
                        .getValue(NUMBER_ID)
                        .numberText,
                )
                fixture.controller.dispatch(ManualActivityEntryAction.SetMissing(NUMBER_ID))
                fixture.controller.dispatch(ManualActivityEntryAction.SetPresent(NUMBER_ID))
                fixture.controller.dispatch(ManualActivityEntryAction.EditNumber(NUMBER_ID, "12.6"))
                fixture.controller.dispatch(ManualActivityEntryAction.Save)
                assertEquals(
                    ActivityEntryValue.Number(12555),
                    fixture.timed
                        .single()
                        .values
                        .single()
                        .value,
                )
            } finally {
                fixture.close()
            }
        }

    @Test
    fun explicitNumberEditParsesDisplayedPrecisionEvenWhenRoundedTextIsRestored() =
        runBlocking {
            val source = timedTemplate()
            val fixture =
                fixture(
                    source.copy(
                        fields = listOf(source.fields.first().copy(defaultNumberScaled = 12555, displayPrecision = 1)),
                    ),
                )
            try {
                fixture.select()
                fixture.controller.dispatch(ManualActivityEntryAction.EditNumber(NUMBER_ID, "12"))
                fixture.controller.dispatch(ManualActivityEntryAction.EditNumber(NUMBER_ID, "12.6"))
                fixture.controller.dispatch(ManualActivityEntryAction.SetMissing(NUMBER_ID))
                fixture.controller.dispatch(ManualActivityEntryAction.SetPresent(NUMBER_ID))
                fixture.controller.dispatch(ManualActivityEntryAction.Save)
                assertEquals(
                    ActivityEntryValue.Number(12600),
                    fixture.timed
                        .single()
                        .values
                        .single()
                        .value,
                )
            } finally {
                fixture.close()
            }
        }

    @Test
    fun editedNumbersStillRejectExcessPrecisionAndOutOfRangeRoundedLongsBeforeWrite() =
        runBlocking {
            for ((text, precision) in listOf("12.55" to 1, "9223372036854776" to 0, "-9223372036854776" to 0)) {
                val source = timedTemplate()
                val field =
                    source.fields.first().copy(
                        defaultNumberScaled = if (text.startsWith("-")) Long.MIN_VALUE else Long.MAX_VALUE,
                        displayPrecision = precision,
                    )
                val fixture = fixture(source.copy(fields = listOf(field)))
                try {
                    fixture.select()
                    fixture.controller.dispatch(ManualActivityEntryAction.SetMissing(NUMBER_ID))
                    fixture.controller.dispatch(ManualActivityEntryAction.EditNumber(NUMBER_ID, text))
                    fixture.controller.dispatch(ManualActivityEntryAction.Save)
                    assertEquals(
                        ManualEntryCommand.Invalid(ManualEntryIssue.INVALID_NUMBER, NUMBER_ID),
                        fixture.controller.state.value.command,
                    )
                    assertTrue(fixture.attemptedTimed.isEmpty())
                    assertEquals(0, fixture.overlapChecks)
                } finally {
                    fixture.close()
                }
            }
        }

    @Test
    fun missingNumberDefaultRemainsDistinctFromExplicitZero() =
        runBlocking {
            for (present in listOf(false, true)) {
                val source = timedTemplate()
                val fixture =
                    fixture(source.copy(fields = listOf(source.fields.first().copy(defaultNumberScaled = null))))
                try {
                    fixture.select()
                    if (present) fixture.controller.dispatch(ManualActivityEntryAction.EditNumber(NUMBER_ID, "0"))
                    fixture.controller.dispatch(ManualActivityEntryAction.Save)
                    assertEquals(
                        if (present) ActivityEntryValue.Number(0) else ActivityEntryValue.Missing,
                        fixture.timed
                            .single()
                            .values
                            .single()
                            .value,
                    )
                } finally {
                    fixture.close()
                }
            }
        }

    @Test
    fun rejectedSaveAndInputNeverReviveOrWriteAfterTransientRouteLoss() =
        runBlocking {
            val fixture = fixture(timedTemplate())
            try {
                fixture.select()
                fixture.editTimes("2026-01-15 10:00", "2026-01-15 11:00")
                val controller = fixture.controller
                val publication = controller.state.value
                var owns = true
                val old = ManualEntryAdmission(publication, { controller.state.value }, { owns }, controller::dispatch)
                val save =
                    ManualEntryAdmission(publication, { controller.state.value }, { owns }, controller::dispatch)
                        .action(ManualActivityEntryAction.Save)
                val input = old.input { ManualActivityEntryAction.EditStarted(it) }
                owns = false
                assertFalse(input("2026-01-15 10:00"))
                save()
                owns = true
                save()
                assertFalse(input("2026-01-15 10:01"))
                assertTrue(fixture.attemptedTimed.isEmpty())
                assertEquals(publication, controller.state.value)
                val fresh =
                    ManualEntryAdmission(publication, { controller.state.value }, { owns }, controller::dispatch)
                assertTrue(fresh.input { ManualActivityEntryAction.EditStarted(it) }("2026-01-15 10:01"))
                val current = controller.state.value
                val next = ManualEntryAdmission(current, { controller.state.value }, { owns }, controller::dispatch)
                assertTrue(next.input { ManualActivityEntryAction.EditCompleted(it) }("2026-01-15 11:00"))
                val ready = controller.state.value
                ManualEntryAdmission(ready, { controller.state.value }, { owns }, controller::dispatch)
                    .action(ManualActivityEntryAction.Save)()
                fixture.awaitCommitted()
                assertEquals(1, fixture.attemptedTimed.size)
                assertEquals(
                    com.alexandr5476.lifetracing.domain.ActivityEntrySource
                        .Template(TEMPLATE_ID),
                    fixture.timed.single().source,
                )
                assertEquals(
                    ActivityExecutionId("execution"),
                    (controller.state.value.command as ManualEntryCommand.Committed).execution.id,
                )
            } finally {
                fixture.close()
            }
        }

    @Test
    fun selectionHydratesOnlySelectedTemplateAndMissingIsReversibleForEveryFieldType() =
        runBlocking {
            val fixture = fixture(timedTemplate())
            fixture.select()
            val initial = fixture.controller.state.value
            assertEquals(listOf(TEMPLATE_ID), fixture.templateReads)
            assertEquals("0", initial.values.getValue(NUMBER_ID).numberText)
            assertEquals(OPTION_ID, initial.values.getValue(CATEGORY_ID).selectedOptionId)
            assertEquals("default", initial.values.getValue(TEXT_ID).text)

            listOf(NUMBER_ID, CATEGORY_ID, TEXT_ID).forEach {
                fixture.controller.dispatch(ManualActivityEntryAction.SetMissing(it))
                assertTrue(
                    fixture.controller.state.value.values
                        .getValue(it)
                        .missing,
                )
                fixture.controller.dispatch(ManualActivityEntryAction.SetPresent(it))
            }
            fixture.controller.dispatch(ManualActivityEntryAction.EditNumber(NUMBER_ID, "0"))
            fixture.controller.dispatch(
                ManualActivityEntryAction.SelectCategory(CATEGORY_ID, CategoryOptionId("archived")),
            )
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertEquals(ManualEntryIssue.INVALID_CATEGORY, invalidIssue(fixture))
            assertTrue(fixture.timed.isEmpty())
            fixture.controller.dispatch(ManualActivityEntryAction.SelectCategory(CATEGORY_ID, OPTION_ID))
            fixture.controller.dispatch(ManualActivityEntryAction.EditText(TEXT_ID, ""))
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitCommitted()

            val proposal = fixture.timed.single()
            assertEquals(7, proposal.expectedTemplateRevision)
            val values = proposal.values.associateBy { (it.field as ActivityEntryFieldReference.Template).id }
            assertEquals(ActivityEntryValue.Number(0), values.getValue(NUMBER_ID).value)
            assertEquals(
                ActivityEntryValue.Category(ActivityEntryOptionReference.Template(OPTION_ID)),
                values.getValue(CATEGORY_ID).value,
            )
            assertEquals(ActivityEntryValue.Text(""), values.getValue(TEXT_ID).value)
            fixture.close()
        }

    @Test
    fun manualEntryRetainsEachSecondAndCommitsOnlyOnce() =
        runBlocking {
            val fixture = fixture(timedTemplate(), zone = BERLIN)
            try {
                fixture.select()
                fixture.editTimes("2026-01-15 10:00:17", "2026-01-15 11:00:23")
                fixture.controller.dispatch(ManualActivityEntryAction.Save)
                val command =
                    withTimeout(2_000) {
                        val result =
                            fixture.controller.state.first {
                                it.command is ManualEntryCommand.Committed || it.command is ManualEntryCommand.Invalid
                            }
                        result.command
                    }
                assertInstanceOf(ManualEntryCommand.Committed::class.java, command)
                fixture.controller.dispatch(ManualActivityEntryAction.Save)
                assertEquals(Instant.parse("2026-01-15T09:00:17Z"), fixture.timed.single().startedAt)
                assertEquals(Instant.parse("2026-01-15T10:00:23Z"), fixture.timed.single().completedAt)
            } finally {
                fixture.close()
            }
        }

    @Test
    fun ordinaryNamedZoneTimeResolvesWithItsOnlyOffset() =
        runBlocking {
            val fixture = fixture(timedTemplate(), zone = BERLIN)
            fixture.select()
            fixture.editTimes("2026-01-15 10:00", "2026-01-15 11:00")
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitCommitted()

            assertEquals(Instant.parse("2026-01-15T09:00:00Z"), fixture.timed.single().startedAt)
            assertEquals(Instant.parse("2026-01-15T10:00:00Z"), fixture.timed.single().completedAt)
            fixture.close()
        }

    @Test
    fun committingFreezesTheCapturedProposalAndAllMutablePresentationState() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            val fixture = fixture(timedTemplate(), timedWriteGate = gate)
            fixture.select()
            fixture.editTimes("2026-09-16 09:00", "2026-09-16 10:00")
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitCommitting()
            val before = fixture.controller.state.value

            fixture.controller.dispatch(ManualActivityEntryAction.EditStarted("2026-09-15 09:00"))
            fixture.controller.dispatch(ManualActivityEntryAction.EditCompleted("2026-09-15 10:00"))
            fixture.controller.dispatch(ManualActivityEntryAction.EditNumber(NUMBER_ID, "9"))
            fixture.controller.dispatch(ManualActivityEntryAction.SetMissing(TEXT_ID))
            fixture.controller.dispatch(
                ManualActivityEntryAction.SelectCategory(CATEGORY_ID, CategoryOptionId("archived")),
            )
            fixture.controller.dispatch(ManualActivityEntryAction.Select(TEMPLATE_ID))
            fixture.controller.dispatch(ManualActivityEntryAction.LoadMore)
            fixture.controller.dispatch(ManualActivityEntryAction.Save)

            assertEquals(before, fixture.controller.state.value)
            gate.complete(Unit)
            fixture.awaitCommitted()
            assertEquals(1, fixture.timed.size)
            assertEquals(Instant.parse("2026-09-16T09:00:00Z"), fixture.timed.single().startedAt)
            assertEquals(Instant.parse("2026-09-16T10:00:00Z"), fixture.timed.single().completedAt)
            fixture.close()
        }

    @Test
    fun springGapIsTypedInvalidAndDoesNotCheckOverlapOrWrite() =
        runBlocking {
            val fixture = fixture(timedTemplate(), zone = BERLIN)
            fixture.select()
            fixture.editTimes("2026-03-29 02:30", "2026-03-29 03:30")
            fixture.controller.dispatch(ManualActivityEntryAction.Save)

            assertEquals(
                ManualEntryCommand.Invalid(ManualEntryIssue.NONEXISTENT_LOCAL_TIME),
                fixture.controller.state.value.command,
            )
            assertEquals(ManualEntryIssue.NONEXISTENT_LOCAL_TIME, fixture.controller.state.value.startedIssue)
            assertNull(fixture.controller.state.value.completedIssue)
            fixture.controller.dispatch(ManualActivityEntryAction.EditCompleted("2026-03-29 03:40"))
            assertEquals(ManualEntryIssue.NONEXISTENT_LOCAL_TIME, fixture.controller.state.value.startedIssue)
            fixture.zone = ZoneOffset.UTC
            fixture.controller.refreshZoneContext()
            assertNull(fixture.controller.state.value.startedIssue)
            assertEquals(0, fixture.overlapChecks)
            assertTrue(fixture.timed.isEmpty())
            fixture.close()
        }

    @Test
    fun syntaxFutureReversedAndNumberFailuresAreTypedBeforeOverlapOrWrite() =
        runBlocking {
            val fixture = fixture(timedTemplate())
            fixture.select()

            fixture.controller.dispatch(ManualActivityEntryAction.EditStarted("not-a-time"))
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertEquals(ManualEntryIssue.INVALID_DATE_TIME, invalidIssue(fixture))

            fixture.editTimes("2026-12-02 10:00", "2026-12-02 11:00")
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertEquals(ManualEntryIssue.FUTURE_COMPLETION, invalidIssue(fixture))

            fixture.editTimes("2026-09-16 11:00", "2026-09-16 10:00")
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertEquals(ManualEntryIssue.REVERSED_INTERVAL, invalidIssue(fixture))

            fixture.editTimes("2026-09-16 09:00", "2026-09-16 10:00")
            fixture.controller.dispatch(ManualActivityEntryAction.EditNumber(NUMBER_ID, "not-a-number"))
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertEquals(ManualEntryIssue.INVALID_NUMBER, invalidIssue(fixture))
            assertEquals(0, fixture.overlapChecks)
            assertTrue(fixture.timed.isEmpty())
            fixture.close()
        }

    @Test
    fun impossibleCalendarAndClockValuesAreRejectedWithoutSmartNormalization() =
        runBlocking {
            listOf(
                "2026-02-30 10:00",
                "2026-02-29 10:00",
                "2026-01-01 24:00",
                "2026-01-01 10:60",
                "not-a-time",
            ).forEach { invalid ->
                val fixture = fixture(timedTemplate(TimeTrackingMode.NO_LIVE_TRACKING))
                fixture.select()
                fixture.controller.dispatch(ManualActivityEntryAction.EditCompleted(invalid))
                fixture.controller.dispatch(ManualActivityEntryAction.Save)

                assertEquals(ManualEntryIssue.INVALID_DATE_TIME, invalidIssue(fixture), invalid)
                assertTrue(fixture.noLive.isEmpty(), invalid)
                fixture.close()
            }

            val leapYear = fixture(timedTemplate(TimeTrackingMode.NO_LIVE_TRACKING))
            leapYear.select()
            leapYear.controller.dispatch(ManualActivityEntryAction.EditCompleted("2024-02-29 10:00"))
            leapYear.controller.dispatch(ManualActivityEntryAction.Save)
            leapYear.awaitCommitted()
            assertEquals(Instant.parse("2024-02-29T10:00:00Z"), leapYear.noLive.single().completedAt)
            leapYear.close()
        }

    @Test
    fun overlapExposesExactlyZoneRulesCandidatesAndEachChoiceProducesItsInstant() =
        runBlocking {
            val expectedOffsets = BERLIN.rules.getValidOffsets(java.time.LocalDateTime.parse("2026-10-25T02:30"))
            assertEquals(listOf(ZoneOffset.ofHours(2), ZoneOffset.ofHours(1)), expectedOffsets)

            for ((offset, expected) in expectedOffsets.zip(listOf("2026-10-25T00:30:00Z", "2026-10-25T01:30:00Z"))) {
                val fixture = fixture(timedTemplate(), zone = BERLIN)
                fixture.select()
                fixture.editTimes("2026-10-25 02:30", "2026-10-25 03:30")
                fixture.controller.dispatch(ManualActivityEntryAction.Save)
                assertEquals(
                    expectedOffsets,
                    fixture.controller.state.value.startedAmbiguity
                        ?.offsets,
                )
                assertEquals(0, fixture.overlapChecks)
                assertTrue(fixture.timed.isEmpty())

                fixture.controller.dispatch(ManualActivityEntryAction.SelectStartedOffset(offset))
                fixture.controller.dispatch(ManualActivityEntryAction.Save)
                fixture.awaitCommitted()
                assertEquals(Instant.parse(expected), fixture.timed.single().startedAt)
                fixture.close()
            }
        }

    @Test
    fun startAndCompletionAmbiguitiesAreIndependentAndOrderingUsesResolvedInstants() =
        runBlocking {
            val fixture = fixture(timedTemplate(), zone = BERLIN)
            fixture.select()
            fixture.editTimes("2026-10-25 02:45", "2026-10-25 02:30")
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertEquals(ManualEntryIssue.AMBIGUOUS_LOCAL_TIME, invalidIssue(fixture))

            fixture.controller.dispatch(ManualActivityEntryAction.SelectCompletedOffset(ZoneOffset.ofHours(1)))
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertEquals(ManualEntryIssue.AMBIGUOUS_LOCAL_TIME, invalidIssue(fixture))
            assertEquals(
                ZoneOffset.ofHours(1),
                fixture.controller.state.value.completedAmbiguity
                    ?.selectedOffset,
            )

            fixture.controller.dispatch(ManualActivityEntryAction.SelectStartedOffset(ZoneOffset.ofHours(2)))
            fixture.controller.dispatch(ManualActivityEntryAction.SelectCompletedOffset(ZoneOffset.ofHours(2)))
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertEquals(ManualEntryIssue.REVERSED_INTERVAL, invalidIssue(fixture))
            fixture.controller.dispatch(ManualActivityEntryAction.SelectCompletedOffset(ZoneOffset.ofHours(1)))
            assertNull(fixture.controller.state.value.startedIssue)
            assertEquals(
                ZoneOffset.ofHours(2),
                fixture.controller.state.value.startedAmbiguity
                    ?.selectedOffset,
            )
            assertTrue(fixture.timed.isEmpty())

            fixture.controller.dispatch(ManualActivityEntryAction.EditStarted("2026-10-25 02:40"))
            assertNull(fixture.controller.state.value.startedAmbiguity)
            assertEquals(
                ZoneOffset.ofHours(1),
                fixture.controller.state.value.completedAmbiguity
                    ?.selectedOffset,
            )
            fixture.controller.dispatch(ManualActivityEntryAction.EditStarted("2026-10-25 02:45"))
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertEquals(ManualEntryIssue.AMBIGUOUS_LOCAL_TIME, invalidIssue(fixture))
            fixture.controller.dispatch(ManualActivityEntryAction.SelectStartedOffset(ZoneOffset.ofHours(2)))
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitCommitted()
            assertEquals(Instant.parse("2026-10-25T00:45:00Z"), fixture.timed.single().startedAt)
            assertEquals(Instant.parse("2026-10-25T01:30:00Z"), fixture.timed.single().completedAt)
            fixture.close()
        }

    @Test
    fun noLiveUsesTheSameGapAndOverlapPolicyWithoutStartOrOverlapQuery() =
        runBlocking {
            val fixture = fixture(timedTemplate(TimeTrackingMode.NO_LIVE_TRACKING), zone = BERLIN)
            fixture.select()
            fixture.controller.dispatch(ManualActivityEntryAction.EditCompleted("2026-03-29 02:30"))
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertEquals(ManualEntryIssue.NONEXISTENT_LOCAL_TIME, invalidIssue(fixture))
            assertEquals(ManualEntryIssue.NONEXISTENT_LOCAL_TIME, fixture.controller.state.value.completedIssue)

            fixture.controller.dispatch(ManualActivityEntryAction.EditCompleted("2026-10-25 02:30"))
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertEquals(
                2,
                fixture.controller.state.value.completedAmbiguity
                    ?.offsets
                    ?.size,
            )
            fixture.controller.dispatch(ManualActivityEntryAction.SelectCompletedOffset(ZoneOffset.ofHours(1)))
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitCommitted()

            assertEquals(0, fixture.overlapChecks)
            assertNull(fixture.noLive.single().startedAt)
            assertEquals(Instant.parse("2026-10-25T01:30:00Z"), fixture.noLive.single().completedAt)
            fixture.close()
        }

    @Test
    fun catalogPageReplacementIsBoundedAndSelectionDoesNotHydrateRows() =
        runBlocking {
            val fixture = fixture(timedTemplate(), catalogPages = true)
            fixture.awaitCatalog()
            fixture.select()
            repeat(3) {
                fixture.controller.dispatch(ManualActivityEntryAction.LoadMore)
                fixture.awaitCatalogReads(it + 2)
                val page = (fixture.controller.state.value.catalog as ManualEntryLoad.Content).value
                assertTrue(page.size <= MANUAL_ACTIVITY_CATALOG_PAGE_SIZE)
                assertEquals(page.map { row -> row.id }.distinct().size, page.size)
                assertInstanceOf(ManualEntryLoad.Content::class.java, fixture.controller.state.value.selected)
            }
            assertEquals(listOf(TEMPLATE_ID), fixture.templateReads)
            assertEquals(listOf<Int?>(null, 49, 99, 149), fixture.catalogAfterIndexes)
            fixture.close()
        }

    @Test
    fun emptyPageAfterExactlyFullTerminalPageRetainsTheLastUsableBoundedPage() =
        runBlocking {
            val fixture = fixture(timedTemplate(), catalogItemCount = MANUAL_ACTIVITY_CATALOG_PAGE_SIZE * 2)
            fixture.awaitCatalog()
            fixture.controller.dispatch(ManualActivityEntryAction.LoadMore)
            fixture.awaitCatalogReads(2)
            val terminal = (fixture.controller.state.value.catalog as ManualEntryLoad.Content).value
            assertEquals(MANUAL_ACTIVITY_CATALOG_PAGE_SIZE, terminal.size)

            fixture.controller.dispatch(ManualActivityEntryAction.LoadMore)
            fixture.awaitCatalogReads(3)

            assertEquals(terminal, (fixture.controller.state.value.catalog as ManualEntryLoad.Content).value)
            assertTrue(!fixture.controller.state.value.canLoadMore)
            assertEquals(listOf<Int?>(null, 49, 99), fixture.catalogAfterIndexes)
            fixture.close()
        }

    @Test
    fun failedContinuationRetryRetainsOnlyTheLastPageOrReplacesItWithNewResults() =
        runBlocking {
            for (count in listOf(100, 150)) {
                val fixture = fixture(timedTemplate(), catalogItemCount = count, catalogFailureAtRead = 3)
                try {
                    fixture.awaitCatalog()
                    fixture.select()
                    val selected = fixture.controller.state.value.selected
                    fixture.controller.dispatch(ManualActivityEntryAction.LoadMore)
                    val lastPage = (fixture.controller.state.value.catalog as ManualEntryLoad.Content).value
                    assertEquals(
                        (50 until 100).map { ActivityTemplateId("catalog-$it") },
                        lastPage.map { it.activityId },
                    )
                    assertEquals(2, fixture.controller.state.value.catalogPageNumber)
                    fixture.controller.dispatch(ManualActivityEntryAction.LoadMore)
                    val failed = fixture.controller.state.value
                    assertInstanceOf(ManualEntryLoad.Failure::class.java, failed.catalog)
                    assertSame(selected, failed.selected)
                    val retry =
                        fixture.admission(failed).action(ManualActivityEntryAction.RetryCatalog)
                    retry()
                    val recovered = fixture.controller.state.value
                    val shown = (recovered.catalog as ManualEntryLoad.Content).value
                    if (count == 100) {
                        assertSame(lastPage, shown)
                        assertEquals(2, recovered.catalogPageNumber)
                        assertFalse(recovered.canLoadMore)
                    } else {
                        assertEquals(
                            (100 until 150).map { ActivityTemplateId("catalog-$it") },
                            shown.map { it.activityId },
                        )
                        assertEquals(3, recovered.catalogPageNumber)
                        assertTrue(recovered.canLoadMore)
                    }
                    assertSame(selected, recovered.selected)
                    assertEquals(listOf(TEMPLATE_ID), fixture.templateReads)
                    assertEquals(listOf<Int?>(null, 49, 99, 99), fixture.catalogAfterIndexes)
                    retry()
                    assertSame(recovered, fixture.controller.state.value)
                    val target = shown[23].activityId
                    fixture.currentTemplate = fixture.currentTemplate.copy(id = target)
                    fixture.admission(recovered).action(ManualActivityEntryAction.Select(target))()
                    assertEquals(target, fixture.controller.state.value.selectedTemplateId)
                    assertEquals(listOf(TEMPLATE_ID, target), fixture.templateReads)
                    retry()
                    assertEquals(4, fixture.catalogReads)
                    assertTrue(fixture.attemptedTimed.isEmpty())
                    assertTrue(fixture.noLive.isEmpty())
                } finally {
                    fixture.close()
                }
            }
        }

    @Test
    fun initialCatalogFailureRetriesFromTheBeginningWithoutHydratingOrWriting() =
        runBlocking {
            val fixture = fixture(timedTemplate(), catalogItemCount = 100, catalogFailureAtRead = 1)
            try {
                val failed = fixture.controller.state.value
                assertInstanceOf(ManualEntryLoad.Failure::class.java, failed.catalog)
                val retry =
                    fixture.admission(failed).action(ManualActivityEntryAction.RetryCatalog)
                retry()
                val recovered = fixture.controller.state.value
                assertEquals(
                    (0 until 50).map { ActivityTemplateId("catalog-$it") },
                    (recovered.catalog as ManualEntryLoad.Content).value.map { it.activityId },
                )
                assertEquals(1, recovered.catalogPageNumber)
                assertTrue(recovered.canLoadMore)
                retry()
                assertEquals(listOf<Int?>(null, null), fixture.catalogAfterIndexes)
                assertSame(recovered, fixture.controller.state.value)
                assertTrue(fixture.templateReads.isEmpty())
                assertTrue(fixture.attemptedTimed.isEmpty())
                assertTrue(fixture.noLive.isEmpty())
            } finally {
                fixture.close()
            }
        }

    @Test
    fun overlapProceedResamplesCommandTimeAndZoneChangeRestartsChecking() =
        runBlocking {
            val fixture = fixture(timedTemplate(), zone = BERLIN, overlap = true)
            fixture.select()
            fixture.editTimes("2026-09-15 10:00", "2026-09-15 11:00")
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitOverlap()
            val warnedAt = (fixture.controller.state.value.command as ManualEntryCommand.Overlap).proposal.commandAt

            fixture.zone = ZoneId.of("America/New_York")
            fixture.controller.dispatch(ManualActivityEntryAction.ProceedOverlap)
            fixture.awaitOverlapChecks(2)
            fixture.awaitOverlap()
            assertTrue(fixture.timed.isEmpty())
            assertEquals(
                fixture.zone,
                (fixture.controller.state.value.command as ManualEntryCommand.Overlap).proposal.zoneId,
            )

            fixture.overlap = false
            fixture.controller.dispatch(ManualActivityEntryAction.ProceedOverlap)
            fixture.awaitCommitted()
            assertTrue(fixture.timed.single().commandAt > warnedAt)
            assertEquals(fixture.zone, fixture.timed.single().zoneId)
            fixture.close()
        }

    @Test
    fun overlapIntroducedAtManualWriteReturnsToConfirmation() =
        runBlocking {
            val fixture = fixture(timedTemplate())
            fixture.writerFailure =
                com.alexandr5476.lifetracing.domain
                    .PlanHistoricalOverlapException()
            fixture.select()
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitOverlap()
            assertEquals(0, fixture.timed.size)
            assertEquals(1, fixture.attemptedTimed.size)
            assertTrue(!fixture.attemptedTimed.single().overlapApproved)
            fixture.writerFailure = null
            fixture.controller.dispatch(ManualActivityEntryAction.ProceedOverlap)
            fixture.awaitCommitted()
            assertEquals(1, fixture.timed.size)
            assertTrue(fixture.attemptedTimed.last().overlapApproved)
            fixture.close()
        }

    @Test
    fun overlapCancelIntervalEditAndDuplicateCommitTapsCannotWriteTwice() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            val fixture = fixture(timedTemplate(), overlap = true, timedWriteGate = gate)
            fixture.select()
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitOverlap()
            fixture.controller.dispatch(ManualActivityEntryAction.CancelOverlap)
            assertTrue(fixture.timed.isEmpty())

            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitOverlap()
            fixture.controller.dispatch(ManualActivityEntryAction.EditStarted("2026-09-16 09:59"))
            assertEquals(ManualEntryCommand.Idle, fixture.controller.state.value.command)

            fixture.overlap = false
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitCommitting()
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.controller.dispatch(ManualActivityEntryAction.ProceedOverlap)
            gate.complete(Unit)
            fixture.awaitCommitted()
            assertEquals(1, fixture.timed.size)
            fixture.close()
        }

    @Test
    fun staleWriteClearsReviewedTemplateAndRequiresExplicitReselection() =
        runBlocking {
            val fixture = fixture(timedTemplate())
            fixture.select()
            fixture.writerFailure = StaleLauncherTargetException()
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitFailure()

            assertEquals(
                ManualEntryCommand.Failure(ManualEntryIssue.TEMPLATE_STALE),
                fixture.controller.state.value.command,
            )
            assertEquals(
                ManualEntryLoad.Failure(ManualEntryIssue.TEMPLATE_STALE),
                fixture.controller.state.value.selected,
            )
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertTrue(fixture.timed.isEmpty())

            fixture.writerFailure = null
            fixture.select()
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitCommitted()
            assertEquals(1, fixture.timed.size)
            fixture.close()
        }

    @Test
    fun staleSelectionCanRereadItsExactSourceAfterPagingAwayWithoutAutoCommit() =
        runBlocking {
            val fixture = fixture(timedTemplate(), catalogPages = true)
            fixture.select()
            fixture.controller.dispatch(ManualActivityEntryAction.LoadMore)
            fixture.awaitCatalogReads(2)
            assertTrue(
                (fixture.controller.state.value.catalog as ManualEntryLoad.Content).value.none {
                    it.activityId ==
                        TEMPLATE_ID
                },
            )

            fixture.currentTemplate = timedTemplate().copy(name = "Changed", revision = 8)
            fixture.writerFailure = StaleLauncherTargetException()
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitFailure()
            fixture.writerFailure = null

            fixture.controller.dispatch(ManualActivityEntryAction.ReviewStaleTemplate)
            fixture.awaitSelectedRevision(8)

            val selected = (fixture.controller.state.value.selected as ManualEntryLoad.Content).value
            assertEquals("Changed", selected.name)
            assertEquals(8, selected.revision)
            assertEquals(ManualEntryCommand.Idle, fixture.controller.state.value.command)
            assertTrue(fixture.timed.isEmpty())
            assertEquals(listOf(TEMPLATE_ID, TEMPLATE_ID), fixture.templateReads)

            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitCommitted()
            assertEquals(8, fixture.timed.single().expectedTemplateRevision)
            fixture.close()
        }

    @Test
    fun committedCommandRejectsSaveAndEditsWhileReturnDeliveryIsPending() =
        runBlocking {
            val fixture = fixture(timedTemplate())
            fixture.select()
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitCommitted()
            val committed = fixture.controller.state.value
            fixture.controller.dispatch(ManualActivityEntryAction.EditCompleted("2026-09-16 10:00"))
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.controller.dispatch(ManualActivityEntryAction.ProceedOverlap)
            assertEquals(committed, fixture.controller.state.value)
            assertEquals(1, fixture.timed.size)
            fixture.close()
        }

    @Test
    fun canonicalValidationAssociatesTheSourceFieldAndEachTimestampEndpoint() =
        runBlocking {
            val fixture = fixture(timedTemplate())
            fixture.select()
            fixture.controller.dispatch(ManualActivityEntryAction.EditNumber(NUMBER_ID, "invalid"))
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertEquals(NUMBER_ID, (fixture.controller.state.value.command as ManualEntryCommand.Invalid).fieldId)
            fixture.controller.dispatch(ManualActivityEntryAction.EditNumber(NUMBER_ID, "0"))
            fixture.editTimes("2026-12-01 11:00", "2027-01-01 00:00")
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertEquals(ManualEntryIssue.FUTURE_COMPLETION, fixture.controller.state.value.completedIssue)
            fixture.editTimes("2026-12-01 11:00", "2026-12-01 10:00")
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            assertEquals(ManualEntryIssue.REVERSED_INTERVAL, fixture.controller.state.value.startedIssue)
            fixture.controller.dispatch(ManualActivityEntryAction.EditCompleted("2026-12-01 11:00"))
            assertNull(fixture.controller.state.value.startedIssue)
            assertNull(fixture.controller.state.value.completedIssue)
            assertTrue(fixture.timed.isEmpty())
            fixture.close()
        }

    @Test
    fun resumedZoneContextClearsOffsetAuthorityAndRevalidatesWithoutWriting() =
        runBlocking {
            val fixture = fixture(timedTemplate(TimeTrackingMode.NO_LIVE_TRACKING), zone = BERLIN)
            fixture.select()
            fixture.controller.dispatch(ManualActivityEntryAction.EditCompleted("2026-10-25 02:30"))
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.controller.dispatch(ManualActivityEntryAction.SelectCompletedOffset(ZoneOffset.ofHours(2)))
            fixture.zone = ZoneOffset.UTC
            fixture.controller.refreshZoneContext()
            assertEquals(ZoneOffset.UTC, fixture.controller.state.value.entryZoneId)
            assertNull(fixture.controller.state.value.completedAmbiguity)
            assertTrue(fixture.noLive.isEmpty())
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitCommitted()
            assertEquals(Instant.parse("2026-10-25T02:30:00Z"), fixture.noLive.single().completedAt)
            fixture.close()
        }

    @Test
    fun reselectingTheSameSourcePublishesNewDraftAuthorityEvenWhenItsVisibleValuesAreEqual() =
        runBlocking {
            val fixture = fixture(timedTemplate())
            fixture.select()
            val previous = fixture.controller.state.value
            fixture.select()
            val selected = fixture.controller.state.value
            assertEquals(previous.values, selected.values)
            assertEquals(previous.startedText, selected.startedText)
            assertTrue(selected.draftVersion > previous.draftVersion)
            assertTrue(fixture.timed.isEmpty())
            fixture.close()
        }

    @Test
    fun failedSaveRetainsTheDraftAndExplicitRetryCommitsOnlyOneExecution() =
        runBlocking {
            val fixture = fixture(timedTemplate())
            fixture.select()
            fixture.controller.dispatch(ManualActivityEntryAction.EditNumber(NUMBER_ID, "0"))
            val draft = fixture.controller.state.value.values
            fixture.writerFailure = IllegalStateException("Writer failure")
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitFailure()
            assertEquals(
                ManualEntryCommand.Failure(ManualEntryIssue.SAVE_FAILURE),
                fixture.controller.state.value.command,
            )
            assertEquals(draft, fixture.controller.state.value.values)
            assertTrue(fixture.timed.isEmpty())
            fixture.writerFailure = null
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitCommitted()
            assertEquals(2, fixture.attemptedTimed.size)
            assertEquals(1, fixture.timed.size)
            fixture.close()
        }

    @Test
    fun repeatedCatalogFailurePublishesCurrentRecoveryAuthority() =
        runBlocking {
            val fixture = fixture(timedTemplate())
            fixture.catalogReadFailure = IllegalStateException("Catalog read failure")
            fixture.controller.dispatch(ManualActivityEntryAction.RetryCatalog)
            val previous = fixture.controller.state.value
            assertTrue(previous.catalog is ManualEntryLoad.Failure)
            fixture.controller.dispatch(ManualActivityEntryAction.RetryCatalog)
            assertNotEquals(previous, fixture.controller.state.value)
            assertEquals(3, fixture.catalogReads)
            fixture.close()
        }

    @Test
    fun repeatedSourceFailurePublishesCurrentRecoveryAuthority() =
        runBlocking {
            val fixture = fixture(timedTemplate())
            fixture.templateReadFailure = IllegalStateException("Source read failure")
            fixture.controller.dispatch(ManualActivityEntryAction.Select(TEMPLATE_ID))
            val previous = fixture.controller.state.value
            assertTrue(previous.selected is ManualEntryLoad.Failure)
            fixture.controller.dispatch(ManualActivityEntryAction.Select(TEMPLATE_ID))
            assertNotEquals(previous, fixture.controller.state.value)
            assertEquals(listOf(TEMPLATE_ID, TEMPLATE_ID), fixture.templateReads)
            fixture.close()
        }

    @Test
    fun repeatedSaveFailurePublishesCurrentRecoveryAuthority() =
        runBlocking {
            val fixture = fixture(timedTemplate())
            fixture.select()
            fixture.writerFailure = IllegalStateException("Writer failure")
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitFailure()
            val previous = fixture.controller.state.value
            fixture.controller.dispatch(ManualActivityEntryAction.Save)
            fixture.awaitFailure()
            assertNotEquals(previous, fixture.controller.state.value)
            assertEquals(2, fixture.attemptedTimed.size)
            assertTrue(fixture.timed.isEmpty())
            fixture.close()
        }

    private fun invalidIssue(fixture: Fixture) =
        (fixture.controller.state.value.command as ManualEntryCommand.Invalid).issue

    @Test
    fun newlyAuthoredActivityStaysLocalUnderBothSwitchSettingsAndKeepsEnteredTimes() =
        runBlocking {
            val note = ActivityFieldDraft(DraftIdentity.New("note"), 0, "Note", CustomFieldType.TEXT)
            val source = ActivityTemplateDraft("Trip", "Idea", TimeTrackingMode.STOPWATCH, null, fields = listOf(note))
            for (save in listOf(false, true)) {
                val fixture = fixture(timedTemplate(), zone = BERLIN)
                try {
                    fixture.select()
                    fixture.editTimes("2026-01-15 10:00:17", "2026-01-15 10:40:07")
                    fixture.controller.dispatch(ManualActivityEntryAction.Create(source, save))
                    assertEquals("Idea", fixture.controller.state.value.comment)
                    val created = fixture.controller.state.value
                    val field = created.values.keys.single()
                    fixture.controller.dispatch(ManualActivityEntryAction.EditText(field, "Booked"))
                    fixture.controller.dispatch(ManualActivityEntryAction.EditComment("Park"))
                    assertTrue(fixture.timed.isEmpty())
                    fixture.controller.dispatch(ManualActivityEntryAction.Save)
                    fixture.awaitCommitted()
                    val saved = fixture.timed.single()
                    assertInstanceOf(ActivityEntrySource.OneOff::class.java, saved.source)
                    assertEquals(if (save) source else null, saved.saveAsTemplate)
                    assertEquals(Instant.parse("2026-01-15T09:00:17Z"), saved.startedAt)
                    assertEquals(Instant.parse("2026-01-15T09:40:07Z"), saved.completedAt)
                    assertEquals("Park", saved.comment)
                    assertEquals(ActivityEntryFieldReference.OneOff("note"), saved.values.single().field)
                    assertEquals(ActivityEntryValue.Text("Booked"), saved.values.single().value)
                } finally {
                    fixture.close()
                }
            }
        }

    @Test
    fun choosingAnotherTemplateKeepsBothTypedDateTimes() =
        runBlocking {
            val fixture = fixture(timedTemplate(), catalogPages = true)
            try {
                fixture.select()
                fixture.editTimes("2026-09-15 10:00", "2026-09-15 10:40")
                val next = ActivityTemplateId("catalog-1")
                fixture.currentTemplate = timedTemplate().copy(id = next)
                fixture.controller.dispatch(ManualActivityEntryAction.Select(next))
                fixture.awaitSelected()
                val state = fixture.controller.state.value
                assertEquals(next, state.selectedTemplateId)
                assertEquals("2026-09-15 10:00", state.startedText)
                assertEquals("2026-09-15 10:40", state.completedText)
                assertTrue(fixture.timed.isEmpty())
            } finally {
                fixture.close()
            }
        }

    @Test
    fun dayEntryPrefillsBothEndpointsOnTheSelectedLocalDate() =
        runBlocking {
            val date = java.time.LocalDate.of(2025, 3, 4)
            val fixture = fixture(timedTemplate(), entryDate = date)
            try {
                fixture.select()
                val state = fixture.controller.state.value
                assertEquals(date.toString(), state.startedText.take(10))
                assertEquals(state.startedText, state.completedText)
            } finally {
                fixture.close()
            }
        }

    private fun Fixture.admission(state: ManualActivityEntryState) =
        ManualEntryAdmission(state, { controller.state.value }, { true }, controller::dispatch)

    private fun fixture(
        template: ActivityTemplate,
        zone: ZoneId = ZoneOffset.UTC,
        overlap: Boolean = false,
        timedWriteGate: CompletableDeferred<Unit>? = null,
        catalogPages: Boolean = false,
        catalogItemCount: Int? = null,
        catalogFailureAtRead: Int? = null,
        entryDate: java.time.LocalDate? = null,
    ): Fixture {
        val fixture = Fixture(template, timedWriteGate, zone, catalogPages, catalogItemCount, catalogFailureAtRead)
        fixture.overlap = overlap
        fixture.controller =
            ManualActivityEntryController(
                fixture.scope,
                { request -> CatalogPage(fixture.readCatalog(request.after)) },
                { id -> fixture.readTemplate(id) },
                { _, _ ->
                    fixture.overlapChecks++
                    fixture.overlap
                },
                { proposal ->
                    timedWriteGate?.await()
                    fixture.attemptedTimed += proposal
                    fixture.writerFailure?.let { throw it }
                    fixture.timed += proposal
                    execution()
                },
                { proposal ->
                    fixture.writerFailure?.let { throw it }
                    fixture.noLive += proposal
                    execution()
                },
                {
                    fixture.now = fixture.now.plusMillis(1)
                    fixture.now
                },
                { fixture.zone },
                entryDate = entryDate,
            )
        return fixture
    }

    private class Fixture(
        var currentTemplate: ActivityTemplate,
        val timedWriteGate: CompletableDeferred<Unit>?,
        var zone: ZoneId,
        val catalogPages: Boolean,
        val catalogItemCount: Int?,
        val catalogFailureAtRead: Int?,
    ) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        lateinit var controller: ManualActivityEntryController
        var now: Instant = NOW
        var catalogReads = 0
        val catalogAfterIndexes = mutableListOf<Int?>()
        val templateReads = mutableListOf<ActivityTemplateId>()
        var overlapChecks = 0
        var overlap = false
        var writerFailure: RuntimeException? = null
        var catalogReadFailure: RuntimeException? = null
        var templateReadFailure: RuntimeException? = null
        val attemptedTimed = mutableListOf<ManualEntryProposal>()
        val timed = mutableListOf<ManualEntryProposal>()
        val noLive = mutableListOf<ManualEntryProposal>()

        fun readTemplate(id: ActivityTemplateId): ActivityTemplate? {
            templateReads += id
            templateReadFailure?.let { throw it }
            return currentTemplate.takeIf { it.id == id }
        }

        suspend fun readCatalog(after: TemplateChoice?): List<TemplateChoice> {
            catalogReads++
            val afterIndex =
                after
                    ?.id
                    ?.value
                    ?.removePrefix("catalog-")
                    ?.toIntOrNull()
            catalogAfterIndexes += afterIndex
            catalogReadFailure?.let { throw it }
            if (catalogReads == catalogFailureAtRead) error("One-time catalog failure")
            if (!catalogPages && catalogItemCount == null) return listOf(catalogItem(TEMPLATE_ID, currentTemplate))
            val start = (afterIndex ?: -1) + 1
            val end = minOf(start + MANUAL_ACTIVITY_CATALOG_PAGE_SIZE, catalogItemCount ?: Int.MAX_VALUE)
            return (start until end).map { index ->
                catalogItem(if (index == 0) TEMPLATE_ID else ActivityTemplateId("catalog-$index"), currentTemplate)
                    .copy(name = "Catalog $index")
            }
        }

        suspend fun select() {
            controller.dispatch(ManualActivityEntryAction.Select(TEMPLATE_ID))
            awaitSelected()
        }

        fun editTimes(
            started: String,
            completed: String,
        ) {
            controller.dispatch(ManualActivityEntryAction.EditStarted(started))
            controller.dispatch(ManualActivityEntryAction.EditCompleted(completed))
        }

        suspend fun awaitCatalog() =
            withTimeout(2_000) { controller.state.first { it.catalog is ManualEntryLoad.Content } }

        suspend fun awaitCatalogReads(count: Int) =
            withTimeout(2_000) {
                controller.state.first {
                    catalogReads >= count &&
                        it.catalog is ManualEntryLoad.Content
                }
            }

        suspend fun awaitSelected() =
            withTimeout(2_000) { controller.state.first { it.selected is ManualEntryLoad.Content } }

        suspend fun awaitSelectedRevision(revision: Long) =
            withTimeout(2_000) {
                controller.state.first {
                    (it.selected as? ManualEntryLoad.Content)?.value?.revision == revision
                }
            }

        suspend fun awaitOverlap() =
            withTimeout(2_000) { controller.state.first { it.command is ManualEntryCommand.Overlap } }

        suspend fun awaitOverlapChecks(count: Int) =
            withTimeout(2_000) {
                controller.state.first {
                    overlapChecks >=
                        count
                }
            }

        suspend fun awaitCommitting() =
            withTimeout(2_000) {
                controller.state.first { it.command is ManualEntryCommand.Committing }
            }

        suspend fun awaitCommitted() =
            withTimeout(2_000) {
                controller.state.first { it.command is ManualEntryCommand.Committed }
            }

        suspend fun awaitFailure() =
            withTimeout(2_000) { controller.state.first { it.command is ManualEntryCommand.Failure } }

        fun close() {
            controller.close()
            scope.cancel()
        }
    }

    companion object {
        private val NOW = Instant.parse("2026-12-01T12:00:00Z")
        private val BERLIN = ZoneId.of("Europe/Berlin")
        private val TEMPLATE_ID = ActivityTemplateId("catalog-0")
        private val NUMBER_ID = ActivityTemplateFieldId("number")
        private val CATEGORY_ID = ActivityTemplateFieldId("category")
        private val TEXT_ID = ActivityTemplateFieldId("text")
        private val OPTION_ID = CategoryOptionId("option")

        private fun catalogItem(
            id: ActivityTemplateId,
            template: ActivityTemplate,
        ) = TemplateChoice(
            LibraryTemplateId.Activity(id),
            "Catalog",
            null,
            PlanActivityRowMetadata(template.timeTrackingMode, template.timerTarget),
        )

        private fun timedTemplate(mode: TimeTrackingMode = TimeTrackingMode.STOPWATCH) =
            ActivityTemplate(
                TEMPLATE_ID,
                "Template",
                null,
                mode,
                if (mode == TimeTrackingMode.TIMER) Duration.ofMinutes(30) else null,
                StatisticsSeriesId("series"),
                revision = 7,
                createdAt = NOW,
                updatedAt = NOW,
                fields =
                    listOf(
                        ActivityTemplateField(
                            NUMBER_ID,
                            0,
                            "Number",
                            CustomFieldType.NUMBER,
                            defaultNumberScaled = 0,
                            createdAt = NOW,
                            updatedAt = NOW,
                        ),
                        ActivityTemplateField(
                            CATEGORY_ID,
                            1,
                            "Category",
                            CustomFieldType.CATEGORY,
                            defaultCategoryOptionId = OPTION_ID,
                            createdAt = NOW,
                            updatedAt = NOW,
                            categoryOptions =
                                listOf(
                                    CategoryOption(OPTION_ID, 0, "Option"),
                                    CategoryOption(CategoryOptionId("archived"), 1, "Archived", true),
                                ),
                        ),
                        ActivityTemplateField(
                            TEXT_ID,
                            2,
                            "Text",
                            CustomFieldType.TEXT,
                            defaultText = "default",
                            createdAt = NOW,
                            updatedAt = NOW,
                        ),
                    ),
            )

        private fun execution() =
            ActivityExecution(
                ActivityExecutionId("execution"),
                ActivitySnapshotId("snapshot"),
                ActivityExecutionContext.STANDALONE,
                StatisticsSeriesId("series"),
                ActivityExecutionStatus.COMPLETED,
                NOW,
                NOW,
                Duration.ZERO,
                ZoneOffset.UTC,
                0,
                NOW.atZone(ZoneOffset.UTC).toLocalDate(),
                ActivityCompletionReason.MANUAL_HISTORY_ENTRY,
                null,
                NOW,
                NOW,
            )
    }
}
