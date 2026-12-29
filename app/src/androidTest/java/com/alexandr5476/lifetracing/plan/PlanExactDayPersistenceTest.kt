@file:Suppress("LongMethod", "MagicNumber")

package com.alexandr5476.lifetracing.plan

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.alexandr5476.lifetracing.daily.LocalDateBoundaryScheduler
import com.alexandr5476.lifetracing.data.persistence.PlanSchedulingStore
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.CurrentZoneIdProvider
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.PlanEntry
import com.alexandr5476.lifetracing.domain.PlanEntryId
import com.alexandr5476.lifetracing.domain.PlanSchedule
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.SequenceFieldDraft
import com.alexandr5476.lifetracing.domain.SequenceNodeDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.TemplateChoice
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.WeekPlanQuery
import com.alexandr5476.lifetracing.domain.WeekPlanRead
import com.alexandr5476.lifetracing.domain.actionIdentity
import com.alexandr5476.lifetracing.executePlanMutation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

@RunWith(Parameterized::class)
class PlanExactDayPersistenceTest(
    private val sequence: Boolean,
) {
    @Test
    fun reopeningWaitsForObsoleteNonCancellableRepositoryRead() =
        runBlocking {
            Fixture(sequence).use { fixture ->
                fixture.ready()
                val original = fixture.seed("2026-10-25T02:30:27.123", 1)
                val before = fixture.store.durableFacts()
                val oldStore = fixture.store
                val entered = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                val finished = CompletableDeferred<Unit>()
                fixture.readWeek = { query ->
                    // Synchronous Room calls cannot be interrupted by cancelling their coroutine.
                    withContext(NonCancellable) {
                        entered.complete(Unit)
                        release.await()
                        oldStore.reads.getWeek(query).also { finished.complete(Unit) }
                    }
                }
                fixture.controller.dispatch(PlanAction.Refresh)
                try {
                    withTimeout(5_000) { entered.await() }
                    val reopening = async(start = CoroutineStart.UNDISPATCHED) { fixture.reopen() }
                    assertFalse(reopening.isCompleted)
                    assertFalse(finished.isCompleted)
                    assertTrue(fixture.store === oldStore)
                    release.complete(Unit)
                    withTimeout(5_000) { reopening.await() }
                    assertTrue(finished.isCompleted)
                    assertTrue(fixture.store !== oldStore)
                    assertEquals(original, fixture.store.plans.getPlan(original.id))
                    assertEquals(before, fixture.store.durableFacts())
                    assertTrue(fixture.commands.isEmpty())
                } finally {
                    release.complete(Unit)
                }
            }
        }

    @Test
    fun unsupportedPrecisionKeepsAllFactsAndAllowsExactMillisecondCorrection() =
        runBlocking {
            for (existing in listOf(false, true)) {
                Fixture(sequence).use { fixture ->
                    fixture.ready()
                    val original = if (existing) fixture.seed("2026-10-25T02:30:27.123", 1) else null
                    val before = fixture.store.durableFacts()
                    if (original != null) fixture.open(original) else fixture.newExact()
                    fixture.controller.dispatch(PlanAction.ChangeScheduleDate("2026-10-26", fixture.controller.formId))
                    for (fraction in listOf("123456789", "123001", "000000001")) {
                        fixture.controller.dispatch(
                            PlanAction.ChangeScheduleTime("10:00:00.$fraction", fixture.controller.formId),
                        )
                        fixture.submit()
                        assertEquals(PlanMessage.UNSUPPORTED_TIME_PRECISION, fixture.form.error)
                        assertTrue(fixture.commands.isEmpty())
                        assertEquals(before, fixture.store.durableFacts())
                    }
                    fixture.controller.dispatch(
                        PlanAction.ChangeScheduleTime("10:00:00.123", fixture.controller.formId),
                    )
                    fixture.clock = fixture.clock.plusSeconds(1)
                    fixture.submit()
                    fixture.reopen()
                    val persisted = fixture.onlyPlan("2026-10-26")
                    fixture.assertExact(persisted, "2026-10-26T09:00:00.123Z")
                    if (original != null) {
                        assertEquals(original.copy(target = persisted.target, updatedAt = fixture.clock), persisted)
                        assertEquals(before.minus("plan_entries"), fixture.store.durableFacts().minus("plan_entries"))
                    }
                }
            }
        }

    @Test
    fun rejectedCreationHasNoDispatcherOrDurableEffectsAndCanBeCorrected() =
        runBlocking {
            for ((date, offset, error) in listOf(
                Triple("2026-03-29", null, PlanMessage.NONEXISTENT_TIME),
                Triple("2026-10-25", null, PlanMessage.AMBIGUOUS_TIME),
                Triple("2026-10-25", ZoneOffset.ofHours(3), PlanMessage.INVALID_OFFSET),
            )) {
                Fixture(sequence).use { fixture ->
                    fixture.ready()
                    val before = fixture.store.durableFacts()
                    fixture.newExact(date)
                    if (offset != null) fixture.choose(offset)
                    fixture.submit()
                    assertEquals(error, fixture.form.error)
                    assertTrue(fixture.commands.isEmpty())
                    assertEquals(before, fixture.store.durableFacts())
                    fixture.controller.dispatch(PlanAction.ChangeScheduleDate("2026-10-26", fixture.controller.formId))
                    fixture.controller.dispatch(PlanAction.ChangeScheduleTime("10:00", fixture.controller.formId))
                    fixture.submit()
                    fixture.reopen()
                    fixture.assertExact(fixture.onlyPlan("2026-10-26"), "2026-10-26T09:00:00Z")
                }
            }
        }

    @Test
    fun bothSelectedOccurrencesPersistThroughTheProductionDispatcherAndFreshCanonicalReads() =
        runBlocking {
            for ((offset, instant) in listOf(2 to "2026-10-25T00:30:00Z", 1 to "2026-10-25T01:30:00Z")) {
                Fixture(sequence).use { fixture ->
                    fixture.ready()
                    fixture.newExact()
                    fixture.choose(ZoneOffset.ofHours(offset))
                    fixture.submit()
                    assertEquals(sequence, fixture.commands.single() is PlanMutation.CreateSequence)
                    fixture.reopen()
                    val plan = fixture.onlyPlan()
                    fixture.assertExact(plan, instant)
                    assertEquals(
                        plan.actionIdentity(),
                        fixture.store.reads
                            .getFocusedAction(plan.id)
                            .identity,
                    )
                }
            }
        }

    @Test
    fun untouchedHighPrecisionTargetSurvivesPreservationZoneTravelDismissalAndReopening() =
        runBlocking {
            Fixture(sequence).use { fixture ->
                fixture.ready()
                val original = fixture.seed("2026-10-25T02:30:27.123", 1)
                val focus = fixture.store.reads.getFocusedAction(original.id)
                val before = fixture.store.durableFacts()
                fixture.rejectObsoleteReschedule(original)
                assertEquals(before, fixture.store.durableFacts())
                fixture.store.forbidPlanUpdates()
                fixture.open(original)
                fixture.controller.dispatch(PlanAction.DismissForm(fixture.controller.formId))
                assertTrue(fixture.commands.isEmpty())
                fixture.open(original)
                assertTrue(fixture.form.offsetChoices.isEmpty())
                fixture.clock = fixture.clock.plusSeconds(1)
                fixture.submit()
                assertEquals(
                    original.actionIdentity(),
                    (fixture.commands.last() as PlanMutation.PreserveSchedule).identity,
                )
                fixture.open(original)
                fixture.zone = ZoneId.of("Pacific/Auckland")
                fixture.signal.value++
                fixture.clock = fixture.clock.plusSeconds(1)
                fixture.submit()
                assertTrue(fixture.commands.last() is PlanMutation.PreserveSchedule)
                assertEquals(before, fixture.store.durableFacts())
                fixture.reopen()
                assertEquals(original, fixture.store.plans.getPlan(original.id))
                assertEquals(focus, fixture.store.reads.getFocusedAction(original.id))
                assertEquals(before, fixture.store.durableFacts())
                assertEquals(original, fixture.row(original.id).plan)
            }
        }

    @Test
    fun explicitEditsPersistBothOccurrencesAndKeepFrozenIdentityAndSourceProvenance() =
        runBlocking {
            val changes =
                listOf(
                    Triple("2026-10-26", "10:00", null),
                    Triple("2026-10-25", "02:30", ZoneOffset.ofHours(2)),
                    Triple("2026-10-25", "02:30", ZoneOffset.ofHours(1)),
                )
            for ((date, time, offset) in changes) {
                Fixture(sequence).use { fixture ->
                    fixture.ready()
                    val original =
                        if (offset ==
                            ZoneOffset.ofHours(1)
                        ) {
                            fixture.seed("2026-10-25T02:30", 2)
                        } else {
                            fixture.seed("2026-10-24T12:00", null)
                        }
                    val snapshot =
                        fixture.store.reads
                            .getFocusedAction(original.id)
                            .snapshot
                    fixture.open(original)
                    fixture.controller.dispatch(PlanAction.ChangeScheduleTime("02:31", fixture.controller.formId))
                    fixture.controller.dispatch(PlanAction.ChangeScheduleDate(date, fixture.controller.formId))
                    fixture.controller.dispatch(PlanAction.ChangeScheduleTime(time, fixture.controller.formId))
                    if (offset != null) fixture.choose(offset)
                    fixture.clock = fixture.clock.plusSeconds(1)
                    fixture.submit()
                    val command = fixture.commands.single() as PlanMutation.Reschedule
                    assertEquals(
                        PlanSchedule.ExactDay(LocalDateTime.parse(date + "T" + time), fixture.zone, offset),
                        command.schedule,
                    )
                    fixture.reopen()
                    val changed = requireNotNull(fixture.store.plans.getPlan(original.id))
                    assertEquals(
                        original.copy(target = command.schedule.toTarget(), updatedAt = fixture.clock),
                        changed,
                    )
                    assertEquals(
                        snapshot,
                        fixture.store.reads
                            .getFocusedAction(original.id)
                            .snapshot,
                    )
                    assertEquals(changed, fixture.row(changed.id).plan)
                    assertNotEquals(original.updatedAt, changed.updatedAt)
                }
            }
        }

    @Test
    fun editedRestoredTextLetsRepositoryKeepEquivalentInstantAsATransactionalNoOp() =
        runBlocking {
            Fixture(sequence).use { fixture ->
                fixture.ready()
                val original = fixture.seed("2026-10-25T02:30", 1)
                val before = fixture.store.durableFacts()
                fixture.store.forbidPlanUpdates()
                fixture.open(original)
                fixture.controller.dispatch(PlanAction.ChangeScheduleTime("02:31", fixture.controller.formId))
                fixture.controller.dispatch(PlanAction.ChangeScheduleTime("02:30", fixture.controller.formId))
                fixture.choose(ZoneOffset.ofHours(1))
                fixture.clock = fixture.clock.plusSeconds(1)
                fixture.submit()
                assertTrue(fixture.commands.single() is PlanMutation.Reschedule)
                fixture.reopen()
                assertEquals(original, fixture.store.plans.getPlan(original.id))
                assertEquals(before, fixture.store.durableFacts())
                assertEquals(
                    original.actionIdentity(),
                    fixture.store.reads
                        .getFocusedAction(original.id)
                        .identity,
                )
            }
        }

    @Test
    fun changedDraftZoneRequiresExplicitReviewBeforePersistingTheNewZone() =
        runBlocking {
            Fixture(sequence).use { fixture ->
                fixture.ready()
                val original = fixture.seed("2026-10-25T02:30", 1)
                fixture.open(original)
                fixture.controller.dispatch(PlanAction.ChangeScheduleTime("02:31", fixture.controller.formId))
                fixture.choose(ZoneOffset.ofHours(1))
                val before = fixture.store.durableFacts()
                fixture.zone = ZoneId.of("Pacific/Auckland")
                fixture.submit()
                assertEquals(PlanMessage.ZONE_CHANGED, fixture.form.error)
                assertTrue(fixture.commands.isEmpty())
                assertEquals(before, fixture.store.durableFacts())
                fixture.controller.dispatch(
                    PlanAction.RevalidateScheduleZone(fixture.controller.formId, fixture.controller.formRevision),
                )
                fixture.clock = fixture.clock.plusSeconds(1)
                fixture.submit()
                fixture.reopen()
                val changed = requireNotNull(fixture.store.plans.getPlan(original.id))
                fixture.assertExact(changed, "2026-10-24T13:31:00Z")
                assertEquals(original.copy(target = changed.target, updatedAt = fixture.clock), changed)
            }
        }

    @Test
    fun preservationCannotBypassLifecycleEngagementOrStaleActionRecovery() =
        runBlocking {
            for (guard in listOf("RUNNING", "PAUSED", "FULFILLED", "CANCELLED", "STALE")) {
                Fixture(sequence).use { fixture ->
                    fixture.ready()
                    val original = fixture.seed("2026-10-25T02:30", 1)
                    fixture.open(original)
                    fixture.clock = fixture.clock.plusSeconds(1)
                    when (guard) {
                        "RUNNING", "PAUSED", "FULFILLED" -> {
                            if (sequence) {
                                fixture.store.live.startSequenceFromPlan(
                                    original.actionIdentity(),
                                    fixture.clock,
                                    fixture.clock,
                                    fixture.zone,
                                )
                                fixture.clock = fixture.clock.plusSeconds(1)
                                if (guard == "PAUSED") fixture.store.live.pauseActiveSequence(fixture.clock)
                                if (guard == "FULFILLED") fixture.store.live.endSequenceEarly(fixture.clock)
                            } else {
                                fixture.store.live.startActivityFromPlan(
                                    original.actionIdentity(),
                                    fixture.clock,
                                    fixture.clock,
                                    fixture.zone,
                                )
                                fixture.clock = fixture.clock.plusSeconds(1)
                                if (guard ==
                                    "PAUSED"
                                ) {
                                    fixture.store.live.pauseActiveActivity(
                                        ActivityExecutionPauseId("pause"),
                                        fixture.clock,
                                    )
                                }
                                if (guard == "FULFILLED") fixture.store.live.completeActiveActivity(fixture.clock)
                            }
                        }
                        "CANCELLED" -> fixture.store.plans.cancelPlan(original.actionIdentity(), fixture.clock)
                        "STALE" ->
                            fixture.store.plans.reschedulePlanEntry(
                                original.actionIdentity(),
                                PlanSchedule.FloatingDay(LocalDate.parse("2026-10-25")),
                                fixture.clock,
                            )
                    }
                    val before = fixture.store.durableFacts()
                    fixture.clock = fixture.clock.plusSeconds(1)
                    fixture.submit(PlanMessage.ACTION_UNAVAILABLE)
                    assertTrue(fixture.commands.single() is PlanMutation.PreserveSchedule)
                    assertEquals(PlanMessage.ACTION_UNAVAILABLE, fixture.controller.state.value.mutationFailure)
                    assertNull(fixture.controller.state.value.form)
                    assertEquals(before, fixture.store.durableFacts())
                    fixture.reopen()
                    assertEquals(before, fixture.store.durableFacts())
                }
            }
        }

    @Test
    fun rejectedReschedulingKeepsTheFormAndAllExistingFactsThenAllowsCorrection() =
        runBlocking {
            for ((date, offset, error) in listOf(
                Triple("2026-03-29", null, PlanMessage.NONEXISTENT_TIME),
                Triple("2026-10-25", null, PlanMessage.AMBIGUOUS_TIME),
                Triple("2026-10-25", ZoneOffset.ofHours(3), PlanMessage.INVALID_OFFSET),
            )) {
                Fixture(sequence).use { fixture ->
                    fixture.ready()
                    val original = fixture.seed("2026-10-24T12:00", null)
                    val frozen =
                        fixture.store.reads
                            .getFocusedAction(original.id)
                            .snapshot
                    val before = fixture.store.durableFacts()
                    fixture.open(original)
                    fixture.controller.dispatch(PlanAction.ChangeScheduleDate(date, fixture.controller.formId))
                    fixture.controller.dispatch(PlanAction.ChangeScheduleTime("02:30", fixture.controller.formId))
                    if (offset != null) fixture.choose(offset)
                    fixture.submit()
                    assertEquals(error, fixture.form.error)
                    assertTrue(fixture.commands.isEmpty())
                    assertEquals(before, fixture.store.durableFacts())
                    fixture.controller.dispatch(PlanAction.ChangeScheduleDate("2026-10-26", fixture.controller.formId))
                    fixture.controller.dispatch(PlanAction.ChangeScheduleTime("10:00", fixture.controller.formId))
                    fixture.clock = fixture.clock.plusSeconds(1)
                    fixture.submit()
                    fixture.reopen()
                    val changed = requireNotNull(fixture.store.plans.getPlan(original.id))
                    fixture.assertExact(changed, "2026-10-26T09:00:00Z")
                    assertEquals(original.copy(target = changed.target, updatedAt = fixture.clock), changed)
                    assertEquals(
                        frozen,
                        fixture.store.reads
                            .getFocusedAction(original.id)
                            .snapshot,
                    )
                }
            }
        }

    private class Fixture(
        private val sequence: Boolean,
    ) : AutoCloseable {
        private val context = ApplicationProvider.getApplicationContext<Context>()
        private val name = "plan-form-${UUID.randomUUID()}.db"

        @Volatile var zone: ZoneId = ZoneId.of("Europe/Berlin")

        @Volatile var clock: Instant = Instant.parse("2026-10-24T10:00:00Z")
        var store = PlanSchedulingStore(context, name, CurrentZoneIdProvider { zone })
        val signal = MutableStateFlow(0L)
        val commands = mutableListOf<PlanMutation>()
        private val controllerJob = SupervisorJob()
        private val scope = CoroutineScope(controllerJob + Dispatchers.Default)

        @Volatile var readWeek: suspend (WeekPlanQuery) -> WeekPlanRead = { store.reads.getWeek(it) }
        private val activity =
            store.authoring.createActivityTemplate(
                ActivityTemplateDraft(
                    "Activity",
                    "frozen",
                    TimeTrackingMode.STOPWATCH,
                    null,
                    fields =
                        listOf(
                            ActivityFieldDraft(
                                DraftIdentity.New("text"),
                                0,
                                "Notes",
                                CustomFieldType.TEXT,
                                defaultText = "fact",
                            ),
                        ),
                ),
                createdAt = clock,
            )
        private val sequenceTemplate =
            store.authoring.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Sequence",
                    "frozen",
                    fields =
                        listOf(
                            SequenceFieldDraft(
                                DraftIdentity.New("text"),
                                0,
                                "Notes",
                                CustomFieldType.TEXT,
                                defaultText = "fact",
                            ),
                        ),
                    nodes =
                        listOf(
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.New("step"),
                                    0,
                                    StepActivityDraft.FromTemplate(activity.id),
                                ),
                            ),
                        ),
                ),
                createdAt = clock,
            )
        private val source =
            if (sequence) {
                LibraryTemplateId.Sequence(
                    sequenceTemplate.id,
                )
            } else {
                LibraryTemplateId.Activity(activity.id)
            }
        val controller =
            PlanController(
                scope,
                { readWeek(it) },
                { CatalogPage(listOf(TemplateChoice(source, "Template", null, null))) },
                { store.reads.getCancelledPage(it) },
                {
                    commands += it
                    executePlanMutation(it, store.plans)
                },
                { clock },
                { zone },
                signal,
                LocalDateBoundaryScheduler { _, _, _, _ -> },
            )
        val form get() = requireNotNull(controller.state.value.form)

        suspend fun ready() = withTimeout(5_000) { controller.state.first { it.week is PlanLoad.Content } }

        suspend fun newExact(date: String = "2026-10-25") {
            controller.dispatch(PlanAction.OpenCatalog)
            val catalog = withTimeout(5_000) { controller.state.first { it.catalog?.loading == false }.catalog!! }
            controller.dispatch(PlanAction.SelectCatalogItem(catalog.items.single(), catalog.context))
            controller.dispatch(PlanAction.ChangeScheduleKind(PlanScheduleKind.EXACT_DAY, controller.formId))
            controller.dispatch(PlanAction.ChangeScheduleDate(date, controller.formId))
            controller.dispatch(PlanAction.ChangeScheduleTime("02:30", controller.formId))
        }

        fun choose(offset: ZoneOffset) =
            controller.dispatch(
                PlanAction.SelectScheduleOffset(
                    offset,
                    form.date,
                    form.time,
                    form.schedulingZoneId,
                    form.inputRevision,
                    form.formId,
                ),
            )

        suspend fun submit(expectedFailure: PlanMessage? = null) {
            controller.dispatch(PlanAction.SubmitForm(controller.formId, controller.formRevision))
            withTimeout(5_000) { controller.state.first { !it.isMutating } }
            assertEquals(expectedFailure, controller.state.value.mutationFailure)
        }

        fun seed(
            local: String,
            offset: Int?,
        ): PlanEntry {
            val schedule = PlanSchedule.ExactDay(LocalDateTime.parse(local), zone, offset?.let(ZoneOffset::ofHours))
            return if (sequence) {
                store.plans.createSequencePlanFromTemplate(sequenceTemplate.id, schedule, clock)
            } else {
                store.plans.createActivityPlanFromTemplate(activity.id, schedule, clock)
            }
        }

        fun row(id: PlanEntryId): com.alexandr5476.lifetracing.domain.PlanReadRow {
            val target = requireNotNull(store.plans.getPlan(id)).target
            val date =
                (target as? PlanTarget.ExactDay)?.scheduledAt?.atZone(zone)?.toLocalDate()
                    ?: LocalDate.parse("2026-10-25")
            val monday =
                date.with(
                    java.time.temporal.TemporalAdjusters
                        .previousOrSame(java.time.DayOfWeek.MONDAY),
                )
            return store.reads
                .getWeek(WeekPlanQuery(monday, date, clock))
                .selectedDayPlans
                .single { it.plan.id == id }
        }

        suspend fun rejectObsoleteReschedule(plan: PlanEntry) {
            val date = requireNotNull(row(plan.id).effectiveLocalDate)
            val navigation =
                listOf(
                    PlanAction.SelectDate(date.minusDays(1)),
                    PlanAction.NextWeek,
                    PlanAction.Refresh,
                )
            for (navigate in navigation) {
                open(plan)
                val published =
                    (controller.state.value.week as PlanLoad.Content)
                        .value.selectedDayPlans
                        .single { it.plan.id == plan.id }
                controller.dispatch(PlanAction.DismissForm(controller.formId))
                controller.dispatch(navigate)
                controller.dispatch(PlanAction.Reschedule(published))
                assertNull(controller.state.value.form)
                ready()
                controller.dispatch(PlanAction.Reschedule(published))
                assertNull(controller.state.value.form)
            }
            open(plan)
            val published =
                (controller.state.value.week as PlanLoad.Content)
                    .value.selectedDayPlans
                    .single { it.plan.id == plan.id }
            controller.dispatch(PlanAction.DismissForm(controller.formId))
            controller.dispatch(PlanAction.OpenCatalog)
            val dialog = requireNotNull(controller.state.value.catalog).context.dialogId
            controller.dispatch(PlanAction.Reschedule(published))
            assertNull(controller.state.value.form)
            assertEquals(
                dialog,
                controller.state.value.catalog
                    ?.context
                    ?.dialogId,
            )
            controller.dispatch(PlanAction.DismissCatalog(requireNotNull(controller.state.value.catalog).context))
            controller.dispatch(PlanAction.Reschedule(published))
            val form = requireNotNull(controller.state.value.form)
            controller.dispatch(PlanAction.Reschedule(published))
            assertEquals(form, controller.state.value.form)
            controller.dispatch(PlanAction.DismissForm(form.formId))
            assertTrue(commands.isEmpty())
        }

        suspend fun open(plan: PlanEntry) {
            val date = requireNotNull(row(plan.id).effectiveLocalDate)
            val week =
                date.with(
                    java.time.temporal.TemporalAdjusters
                        .previousOrSame(java.time.DayOfWeek.MONDAY),
                )
            while (controller.state.value.weekStart < week) controller.dispatch(PlanAction.NextWeek)
            while (controller.state.value.weekStart > week) controller.dispatch(PlanAction.PreviousWeek)
            controller.dispatch(PlanAction.SelectDate(date))
            controller.dispatch(PlanAction.Refresh)
            ready()
            val read = (controller.state.value.week as PlanLoad.Content).value
            controller.dispatch(PlanAction.Reschedule(read.selectedDayPlans.single { it.plan.id == plan.id }))
        }

        fun onlyPlan(day: String = "2026-10-25"): PlanEntry {
            val date = LocalDate.parse(day)
            val monday =
                date.with(
                    java.time.temporal.TemporalAdjusters
                        .previousOrSame(java.time.DayOfWeek.MONDAY),
                )
            return store.reads
                .getWeek(WeekPlanQuery(monday, date, clock))
                .selectedDayPlans
                .single()
                .plan
        }

        fun assertExact(
            plan: PlanEntry,
            instant: String,
        ) {
            assertEquals(PlanTarget.ExactDay(Instant.parse(instant), zone), plan.target)
            assertEquals(plan.actionIdentity(), store.reads.getFocusedAction(plan.id).identity)
        }

        suspend fun reopen() {
            controller.close()
            withTimeout(5_000) { controllerJob.cancelAndJoin() }
            store.close()
            store = PlanSchedulingStore(context, name, CurrentZoneIdProvider { zone })
        }

        override fun close() {
            controller.close()
            runBlocking { withTimeout(5_000) { controllerJob.cancelAndJoin() } }
            store.close()
            context.deleteDatabase(name)
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "sequence={0}")
        fun parameters() = listOf(arrayOf(false), arrayOf(true))
    }
}
