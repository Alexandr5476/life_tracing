package com.alexandr5476.lifetracing.plan

import com.alexandr5476.lifetracing.PlanExecutionRoot
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityExecutionValueOverride
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOption
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotField
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.FocusedPlanAction
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.PlanActionIdentity
import com.alexandr5476.lifetracing.domain.PlanEntryId
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanSourceState
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.PlanTrackableKind
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.TimerZeroBehavior
import com.alexandr5476.lifetracing.domain.WallClock
import com.alexandr5476.lifetracing.launcher.LauncherCommit
import com.alexandr5476.lifetracing.launcher.PreflightHandle
import com.alexandr5476.lifetracing.launcher.PreflightScheduler
import com.alexandr5476.lifetracing.launcher.StartOptionsIssue
import com.alexandr5476.lifetracing.matches
import com.alexandr5476.lifetracing.routeIdentity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

class PlanExecutionRouteSessionTest {
    @Test
    fun ownerReacquisitionRetainsTimeEntryDraftAndZoneChangeRequiresReview() =
        runBlocking {
            val frozen = snapshot(emptyList())
            val action = focused(frozen)
            val owner = PlanExecutionRouteSessionOwner()
            val first =
                requireNotNull(
                    owner.acquire(action.identity, PlanExecutionOrigin.DAILY) {
                        controller(this, action)
                    },
                )
            first.openTimeEntry(frozen)
            first.editCompleted("2026-09-14T10:00")
            val repeated =
                requireNotNull(
                    owner.acquire(action.identity, PlanExecutionOrigin.DAILY) {
                        error("A retained Plan route must reuse its session")
                    },
                )
            assertSame(first, repeated)
            assertEquals("2026-09-14T10:00", repeated.timeDraft?.completedText)
            owner.release(first)

            var zone: ZoneId = ZoneOffset.UTC
            val controller = controller(this, action)
            val changing =
                PlanExecutionRouteSession(
                    action.identity,
                    PlanExecutionOrigin.DAILY,
                    controller,
                    now = { NOW },
                    deviceZone = { zone },
                )
            changing.openTimeEntry(frozen)
            changing.editCompleted("2026-09-14T10:00")
            zone = ZoneOffset.ofHours(2)
            changing.submitTimeEntry(frozen)
            assertEquals(StartOptionsIssue.ZONE_CHANGED, changing.timeDraft?.issue)
            changing.reviewDeviceZone()
            assertEquals(zone, changing.timeDraft?.zoneId)
            assertEquals("2026-09-14T10:00", changing.timeDraft?.completedText)
            controller.close()
        }

    @Test
    fun zoneChangeAtMutationAdmissionRetainsDraftAndRequiresDstReview() =
        runBlocking {
            val frozen = snapshot(emptyList())
            val action = focused(frozen)
            val calls = AtomicInteger()
            var deviceZone: ZoneId = ZoneOffset.UTC
            val commands = mutableListOf<PlanExecutionDurableCommand>()
            val controller =
                controller(
                    this,
                    action,
                    execute = { command ->
                        commands += command
                        LauncherCommit.Activity(ActivityExecutionId("historical"), false)
                    },
                    zoneId = {
                        if (calls.incrementAndGet() == 3) deviceZone = ZoneId.of("Europe/Berlin")
                        deviceZone
                    },
                )
            val session =
                PlanExecutionRouteSession(
                    action.identity,
                    PlanExecutionOrigin.PLAN,
                    controller,
                    now = { NOW },
                    deviceZone = { deviceZone },
                )
            withTimeout(2_000) { controller.state.first { it.prepared is PlanExecutionLoad.Content } }
            session.openTimeEntry(frozen)
            session.editCompleted("2025-10-26T02:30")
            session.submitTimeEntry(frozen)
            withTimeout(2_000) { controller.state.first { it.command == PlanExecutionCommandState.ZoneChanged } }
            assertTrue(commands.isEmpty())
            assertEquals("2025-10-26T02:30", session.timeDraft?.completedText)
            assertEquals(ZoneOffset.UTC, session.timeDraft?.zoneId)
            assertEquals(ZoneId.of("Europe/Berlin"), deviceZone)

            session.reviewDeviceZone()
            assertEquals(ZoneId.of("Europe/Berlin"), session.timeDraft?.zoneId)
            session.submitTimeEntry(frozen)
            assertEquals(StartOptionsIssue.AMBIGUOUS_END, session.timeDraft?.issue)
            assertTrue(commands.isEmpty())
            session.selectCompletedOffset(ZoneOffset.ofHours(2))
            session.submitTimeEntry(frozen)
            withTimeout(2_000) { controller.state.first { it.command is PlanExecutionCommandState.Committed } }
            assertEquals(1, commands.size)
            assertEquals(ZoneId.of("Europe/Berlin"), commands.single().zoneId)
            assertEquals(ZoneId.of("Europe/Berlin"), commands.single().timeEntry?.zoneId)
            controller.close()
        }

    @Test
    fun planTimeEntryRejectsNonexistentAndRequiresOffsetForAmbiguousLocalTime() =
        runBlocking {
            val frozen = snapshot(emptyList())
            val action = focused(frozen)
            val controller = controller(this, action)
            val session =
                PlanExecutionRouteSession(
                    action.identity,
                    PlanExecutionOrigin.PLAN,
                    controller,
                    now = { NOW },
                    deviceZone = { ZoneId.of("Europe/Berlin") },
                )
            session.openTimeEntry(frozen)
            session.editCompleted("2026-03-29T02:30")
            session.submitTimeEntry(frozen)
            assertEquals(StartOptionsIssue.NONEXISTENT_END, session.timeDraft?.issue)
            session.editCompleted("2026-10-25T02:30")
            session.submitTimeEntry(frozen)
            assertEquals(StartOptionsIssue.AMBIGUOUS_END, session.timeDraft?.issue)
            assertEquals(PlanExecutionCommandState.Idle, controller.state.value.command)
            controller.close()
        }

    @Test
    fun frozenDefaultsMissingAndEditedOverridesKeepSnapshotIdentities() {
        val fields = fields()
        var draft = PlanQuickCompletionDraft.from(snapshot(fields))

        assertEquals(0L, (draft.values[fields[0].id] as NumberExecutionValue).scaledValue)
        assertNull(draft.values[fields[1].id])
        assertEquals(12_345L, (draft.values[fields[2].id] as NumberExecutionValue).scaledValue)
        assertEquals(fields[3].defaultCategoryOptionId, (draft.values[fields[3].id] as CategoryExecutionValue).optionId)
        assertEquals("default text", (draft.values[fields[4].id] as TextExecutionValue).value)
        assertTrue(draft.overrides(fields).isEmpty())

        draft = draft.edit(fields[1].id, NumberExecutionValue(fields[1].id, 7_000L), numberText = "7")
        draft = draft.edit(fields[2].id, null, numberText = "")
        draft = draft.edit(fields[3].id, CategoryExecutionValue(fields[3].id, fields[3].categoryOptions.last().id))
        draft = draft.edit(fields[4].id, TextExecutionValue(fields[4].id, "edited"))

        val overrides = draft.overrides(fields).associateBy { it.snapshotFieldId }
        assertEquals(fields.drop(1).map(ActivitySnapshotField::id).toSet(), overrides.keys)
        assertNull(overrides.getValue(fields[2].id).value)
        assertEquals(
            fields[3].categoryOptions.last().id,
            (overrides.getValue(fields[3].id).value as CategoryExecutionValue).optionId,
        )
        assertEquals("edited", (overrides.getValue(fields[4].id).value as TextExecutionValue).value)
    }

    @Test
    fun invalidNumberAndForeignCategoryOptionCannotDispatchAsValidFrozenValues() =
        runBlocking {
            val snapshot = snapshot(fields())
            val action = focused(snapshot)
            val controller = controller(this, action)
            val session = PlanExecutionRouteSession(action.identity, PlanExecutionOrigin.DAILY, controller)
            session.prepareQuickDraft(snapshot)

            session.editNumber(snapshot.fields[0], "1.2345")
            assertTrue(snapshot.fields[0].id in requireNotNull(session.quickDraft).invalid)
            assertThrows(IllegalArgumentException::class.java) {
                session.editCategory(snapshot.fields[3], ActivitySnapshotCategoryOptionId("foreign"))
            }
            controller.close()
        }

    @Test
    fun ownerReusesOneAttemptAndExitPolicyDeliversOneDurableResult() =
        runBlocking {
            val action = focused(snapshot(emptyList()))
            val controller =
                controller(this, action) {
                    LauncherCommit.Activity(ActivityExecutionId("execution"), false)
                }
            val owner = PlanExecutionRouteSessionOwner()
            var creations = 0
            val first =
                requireNotNull(
                    owner.acquire(action.identity, PlanExecutionOrigin.PLAN) {
                        creations++
                        controller
                    },
                )
            val repeated =
                owner.acquire(action.identity, PlanExecutionOrigin.PLAN) {
                    creations++
                    error("duplicate")
                }

            assertTrue(first === repeated)
            assertEquals(1, creations)
            assertEquals(PlanExecutionRouteExitDecision.BACK, controller.arbitrateRouteExit())
            withTimeout(2_000) { controller.state.first { it.prepared is PlanExecutionLoad.Content } }
            controller.launch()
            val committed =
                withTimeout(2_000) {
                    controller.state.first { it.command is PlanExecutionCommandState.Committed }
                }.command
            var deliveries = 0
            first.exitPolicy.onCommand(committed) { deliveries++ }
            first.exitPolicy.requestExit(controller, {}, { deliveries++ })
            assertEquals(1, deliveries)
            assertEquals(PlanExecutionRouteExitDecision.DELIVER_COMMIT, controller.arbitrateRouteExit())
            owner.release(first)
        }

    @Test
    @Suppress("LongMethod") // One retained attempt is checked against every conflicting acquisition boundary.
    fun ownerRejectsDifferentIdentityGenerationAndOriginWithoutReplacingItsAttempt() =
        runBlocking {
            val action = focused(snapshot(emptyList()))
            val newer = action.identity.copy(updatedAt = NOW.plusSeconds(1))
            val other = action.identity.copy(planEntryId = PlanEntryId("other"))
            val owner = PlanExecutionRouteSessionOwner()
            var creations = 0
            val retained =
                requireNotNull(
                    owner.acquire(action.identity, PlanExecutionOrigin.DAILY) {
                        creations++
                        controller(this, action)
                    },
                )

            assertSame(
                retained,
                owner.acquire(action.identity, PlanExecutionOrigin.DAILY) {
                    error("Exact duplicate must reuse")
                },
            )
            assertNull(
                owner.acquire(other, PlanExecutionOrigin.DAILY) {
                    creations++
                    controller(this, action)
                },
            )
            assertNull(
                owner.acquire(newer, PlanExecutionOrigin.DAILY) {
                    creations++
                    controller(this, action)
                },
            )
            assertNull(
                owner.acquire(action.identity, PlanExecutionOrigin.PLAN) {
                    creations++
                    controller(this, action)
                },
            )
            assertEquals(1, creations)
            assertSame(retained, owner.activeSession)
            assertFalse(
                PlanExecutionRoot(other.routeIdentity(), PlanExecutionOrigin.DAILY.name).matches(retained),
            )
            val unrelated =
                PlanExecutionRouteSession(
                    other,
                    PlanExecutionOrigin.DAILY,
                    controller(this, action.copy(identity = other)),
                )
            owner.release(unrelated)
            assertSame(retained, owner.activeSession)
            unrelated.controller.close()

            owner.release(retained)
            val replacement =
                requireNotNull(
                    owner.acquire(other, PlanExecutionOrigin.DAILY) {
                        creations++
                        controller(this, action.copy(identity = other))
                    },
                )
            assertFalse(replacement === retained)
            assertEquals(2, creations)
            owner.release(replacement)
        }

    @Test
    fun committingBackWaitsThenDeliversAndReleasesExactlyOnce() =
        runBlocking {
            val action = focused(snapshot(emptyList()))
            val entered = CompletableDeferred<Unit>()
            val releaseCommit = CompletableDeferred<Unit>()
            val controller =
                controller(this, action) {
                    entered.complete(Unit)
                    releaseCommit.await()
                    LauncherCommit.Activity(ActivityExecutionId("execution"), false)
                }
            val owner = PlanExecutionRouteSessionOwner()
            val session =
                requireNotNull(owner.acquire(action.identity, PlanExecutionOrigin.DAILY) { controller })
            withTimeout(2_000) { controller.state.first { it.prepared is PlanExecutionLoad.Content } }
            controller.launch()
            withTimeout(2_000) { entered.await() }
            var backs = 0
            var deliveries = 0

            session.exitPolicy.requestExit(controller, { backs++ }, { deliveries++ })
            assertEquals(0, backs)
            assertEquals(0, deliveries)
            assertSame(session, owner.activeSession)

            releaseCommit.complete(Unit)
            val committed =
                withTimeout(2_000) {
                    controller.state.first { it.command is PlanExecutionCommandState.Committed }
                }.command
            session.exitPolicy.onCommand(committed) { deliveries++ }
            session.exitPolicy.requestExit(controller, { backs++ }, { deliveries++ })
            assertEquals(0, backs)
            assertEquals(1, deliveries)
            owner.release(session)
            assertNull(owner.activeSession)
        }

    @Test
    fun manualTimedOpenCompletedAndNoLiveRequestsUseExactInstantsAndOnlyChangedFields() =
        runBlocking {
            for (mode in listOf(TimeTrackingMode.STOPWATCH, TimeTrackingMode.NO_LIVE_TRACKING)) {
                for (completed in listOf(false, true)) {
                    if (mode == TimeTrackingMode.NO_LIVE_TRACKING && !completed) continue
                    val frozen = snapshot(fields()).copy(timeTrackingMode = mode)
                    val action = focused(frozen)
                    val commands = mutableListOf<PlanExecutionDurableCommand>()
                    val controller =
                        controller(this, action, execute = {
                            commands += it
                            LauncherCommit.Activity(ActivityExecutionId("saved"), !completed)
                        })
                    withTimeout(2_000) { controller.state.first { it.prepared is PlanExecutionLoad.Content } }
                    val session =
                        PlanExecutionRouteSession(
                            action.identity,
                            PlanExecutionOrigin.PLAN,
                            controller,
                            now = { NOW },
                            deviceZone = { ZoneOffset.UTC },
                        )
                    session.openTimeEntry(frozen)
                    if (mode != TimeTrackingMode.NO_LIVE_TRACKING) session.editStarted("2026-09-15T09:00")
                    session.editCompleted(if (completed) "2026-09-15T10:00" else "")
                    val main = frozen.fields.single { it.isMainValue }
                    session.editNumber(main, "0")
                    session.submitTimeEntry(frozen)
                    withTimeout(2_000) { controller.state.first { it.command is PlanExecutionCommandState.Committed } }
                    val request = commands.single().timeEntry!!
                    assertEquals(
                        if (mode == TimeTrackingMode.NO_LIVE_TRACKING) null else Instant.parse("2026-09-15T09:00:00Z"),
                        request.startedAt,
                    )
                    assertEquals(if (completed) NOW else null, request.completedAt)
                    assertEquals(ZoneOffset.UTC, request.zoneId)
                    assertEquals(
                        listOf(ActivityExecutionValueOverride(main.id, NumberExecutionValue(main.id, 0))),
                        request.values,
                    )
                    controller.close()
                }
            }
        }

    @Test
    fun invalidFutureReversedAndFinishBoundaryRetainFrozenFieldDraftWithoutDispatch() =
        runBlocking {
            val frozen =
                snapshot(fields()).copy(
                    timeTrackingMode = TimeTrackingMode.TIMER,
                    timerTarget = Duration.ofMinutes(10),
                    settings = ActivityTemplateSettings(timerZeroBehavior = TimerZeroBehavior.FINISH),
                )
            val action = focused(frozen)
            val controller = controller(this, action)
            val session =
                PlanExecutionRouteSession(
                    action.identity,
                    PlanExecutionOrigin.PLAN,
                    controller,
                    now = { NOW },
                    deviceZone = { ZoneOffset.UTC },
                )
            session.openTimeEntry(frozen)
            session.editNumber(frozen.fields.single { it.isMainValue }, "-1.25")
            val values = session.quickDraft
            for ((start, end, issue) in listOf(
                Triple("invalid", "", StartOptionsIssue.INVALID_START),
                Triple("2026-09-15T10:01", "", StartOptionsIssue.FUTURE_START),
                Triple("2026-09-15T09:55", "invalid", StartOptionsIssue.INVALID_END),
                Triple("2026-09-15T09:55", "2026-09-15T10:01", StartOptionsIssue.FUTURE_END),
                Triple("2026-09-15T09:55", "2026-09-15T09:50", StartOptionsIssue.REVERSED_INTERVAL),
                Triple("2026-09-15T09:50", "", StartOptionsIssue.EXPIRED_FINISH),
                Triple("2026-09-15T09:49", "", StartOptionsIssue.EXPIRED_FINISH),
            )) {
                session.editStarted(start)
                session.editCompleted(end)
                session.submitTimeEntry(frozen)
                assertEquals(issue, session.timeDraft?.issue)
                assertSame(values, session.quickDraft)
                assertEquals(PlanExecutionCommandState.Idle, controller.state.value.command)
            }
            controller.close()
        }

    @Test
    fun uneditedPlanLocalTimeKeepsTheCapturedSideOfAFoldAndHiddenMilliseconds() =
        runBlocking {
            val zone = ZoneId.of("Europe/Berlin")
            val captured = Instant.parse("2025-10-26T01:30:27.345Z")
            for (mode in listOf(TimeTrackingMode.STOPWATCH, TimeTrackingMode.NO_LIVE_TRACKING)) {
                val frozen = snapshot(emptyList()).copy(timeTrackingMode = mode)
                val action = focused(frozen)
                val commands = mutableListOf<PlanExecutionDurableCommand>()
                val timed = mode != TimeTrackingMode.NO_LIVE_TRACKING
                val controller =
                    controller(this, action, { zone }) {
                        commands += it
                        LauncherCommit.Activity(ActivityExecutionId("saved"), timed)
                    }
                try {
                    withTimeout(2_000) { controller.state.first { it.prepared is PlanExecutionLoad.Content } }
                    val session =
                        PlanExecutionRouteSession(
                            action.identity,
                            PlanExecutionOrigin.PLAN,
                            controller,
                            now = { captured },
                            deviceZone = { zone },
                        )
                    session.openTimeEntry(frozen)
                    session.submitTimeEntry(frozen)
                    assertNull(session.timeDraft?.issue)
                    withTimeout(2_000) { controller.state.first { it.command is PlanExecutionCommandState.Committed } }
                    val request = requireNotNull(commands.single().timeEntry)
                    assertEquals(captured.takeIf { timed }, request.startedAt)
                    assertEquals(captured.takeUnless { timed }, request.completedAt)
                } finally {
                    controller.close()
                }
            }
        }

    @Test
    fun uneditedPlanOptionsDoNotExpireAFreshShortTimerByRoundingBackToTheMinute() =
        runBlocking {
            val opened = NOW.minusMillis(1_350)
            val frozen =
                snapshot(emptyList()).copy(
                    timeTrackingMode = TimeTrackingMode.TIMER,
                    timerTarget = Duration.ofSeconds(10),
                    settings = ActivityTemplateSettings(timerZeroBehavior = TimerZeroBehavior.FINISH),
                )
            val action = focused(frozen)
            val commands = mutableListOf<PlanExecutionDurableCommand>()
            val controller =
                controller(this, action, execute = {
                    commands += it
                    LauncherCommit.Activity(ActivityExecutionId("quick"), true)
                })
            try {
                withTimeout(2_000) { controller.state.first { it.prepared is PlanExecutionLoad.Content } }
                var now = opened
                val session =
                    PlanExecutionRouteSession(action.identity, PlanExecutionOrigin.PLAN, controller, now = {
                        now
                    }, deviceZone = { ZoneOffset.UTC })
                session.openTimeEntry(frozen)
                now = NOW
                session.submitTimeEntry(frozen)
                assertNull(session.timeDraft?.issue)
                withTimeout(2_000) { controller.state.first { it.command is PlanExecutionCommandState.Committed } }
                assertEquals(opened, commands.single().timeEntry?.startedAt)
                assertEquals(action.identity, session.expectedIdentity)
            } finally {
                controller.close()
            }
        }

    @Test
    fun overtimeTimerMayContinuePastZeroAndFinishTimerMayStartBeforeDeadline() =
        runBlocking {
            for (behavior in listOf(TimerZeroBehavior.OVERTIME, TimerZeroBehavior.FINISH)) {
                val frozen =
                    snapshot(emptyList()).copy(
                        timeTrackingMode = TimeTrackingMode.TIMER,
                        timerTarget = Duration.ofMinutes(10),
                        settings = ActivityTemplateSettings(timerZeroBehavior = behavior),
                    )
                val action = focused(frozen)
                val commands = mutableListOf<PlanExecutionDurableCommand>()
                val controller =
                    controller(this, action, execute = {
                        commands += it
                        LauncherCommit.Activity(ActivityExecutionId("live"), true)
                    })
                withTimeout(2_000) { controller.state.first { it.prepared is PlanExecutionLoad.Content } }
                val session =
                    PlanExecutionRouteSession(
                        action.identity,
                        PlanExecutionOrigin.DAILY,
                        controller,
                        now = { NOW },
                        deviceZone = { ZoneOffset.UTC },
                    )
                session.openTimeEntry(frozen)
                val start = if (behavior == TimerZeroBehavior.OVERTIME) "2026-09-15T09:40" else "2026-09-15T09:51"
                session.editStarted(start)
                session.submitTimeEntry(frozen)
                withTimeout(2_000) { controller.state.first { it.command is PlanExecutionCommandState.Committed } }
                assertEquals(Instant.parse(start + ":00Z"), commands.single().timeEntry?.startedAt)
                assertNull(commands.single().timeEntry?.completedAt)
                controller.close()
            }
        }

    private fun controller(
        scope: CoroutineScope,
        action: FocusedPlanAction,
        zoneId: () -> ZoneId = { ZoneOffset.UTC },
        execute: suspend (PlanExecutionDurableCommand) -> LauncherCommit = { error("not launched") },
    ) = PlanExecutionController(
        scope,
        action.identity,
        { action },
        { false },
        execute,
        {},
        WallClock { NOW },
        zoneId,
        object : PreflightScheduler {
            override fun schedule(
                duration: Duration,
                onBoundary: () -> Unit,
            ) = PreflightHandle {}
        },
    )

    private companion object {
        val NOW: Instant = Instant.parse("2026-09-15T10:00:00Z")

        fun snapshot(fields: List<ActivitySnapshotField>) =
            ActivityConfigSnapshot(
                ActivitySnapshotId("snapshot"),
                "Frozen activity",
                null,
                TimeTrackingMode.NO_LIVE_TRACKING,
                null,
                null,
                null,
                null,
                false,
                NOW,
                fields = fields,
            )

        fun focused(snapshot: ActivityConfigSnapshot) =
            FocusedPlanAction(
                PlanActionIdentity(
                    PlanEntryId("plan"),
                    PlanTrackableKind.ACTIVITY,
                    snapshot.id,
                    null,
                    PlanTarget.FloatingDay(LocalDate.parse("2026-09-15")),
                    PlanEntryStatus.PLANNED,
                    null,
                    NOW,
                ),
                PlanSourceState.UNAVAILABLE,
                false,
                FocusedPlanAction.Snapshot.Activity(snapshot),
            )

        fun fields(): List<ActivitySnapshotField> {
            val first = ActivitySnapshotCategoryOption(ActivitySnapshotCategoryOptionId("category-a"), null, 0, "A")
            val second = ActivitySnapshotCategoryOption(ActivitySnapshotCategoryOptionId("category-b"), null, 1, "B")
            return listOf(
                ActivitySnapshotField(
                    ActivitySnapshotFieldId("zero"),
                    null,
                    0,
                    "Zero",
                    type = CustomFieldType.NUMBER,
                    displayPrecision = 0,
                    defaultNumberScaled = 0,
                ),
                ActivitySnapshotField(
                    ActivitySnapshotFieldId("missing-number"),
                    null,
                    1,
                    "Optional number",
                    type = CustomFieldType.NUMBER,
                    displayPrecision = 3,
                ),
                ActivitySnapshotField(
                    ActivitySnapshotFieldId("main"),
                    null,
                    2,
                    "Main",
                    type = CustomFieldType.NUMBER,
                    displayPrecision = 3,
                    defaultNumberScaled = 12_345,
                    isMainValue = true,
                ),
                ActivitySnapshotField(
                    ActivitySnapshotFieldId("category"),
                    null,
                    3,
                    "Category",
                    type = CustomFieldType.CATEGORY,
                    defaultCategoryOptionId = first.id,
                    categoryOptions = listOf(first, second),
                ),
                ActivitySnapshotField(
                    ActivitySnapshotFieldId("text"),
                    null,
                    4,
                    "Text",
                    type = CustomFieldType.TEXT,
                    defaultText = "default text",
                ),
            )
        }
    }
}
