package com.alexandr5476.lifetracing.runtime

import android.content.Intent
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActiveRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.domain.ActiveSession
import com.alexandr5476.lifetracing.domain.ActiveSessionKind
import com.alexandr5476.lifetracing.domain.ActiveSessionState
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityExecutionFactory
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.MonotonicClock
import com.alexandr5476.lifetracing.domain.NextRuntimeDeadlineResolver
import com.alexandr5476.lifetracing.domain.NoLiveTimeAccounting
import com.alexandr5476.lifetracing.domain.OccurrenceCompletionReason
import com.alexandr5476.lifetracing.domain.RuntimeDeadline
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineFeedback
import com.alexandr5476.lifetracing.domain.RuntimeInsertionPlacement
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceMaterializer
import com.alexandr5476.lifetracing.domain.RuntimeReconciliationResult
import com.alexandr5476.lifetracing.domain.SequenceConfigSnapshot
import com.alexandr5476.lifetracing.domain.SequenceExecutionFactory
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceIntervalId
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import com.alexandr5476.lifetracing.domain.SequenceRuntimeEngine
import com.alexandr5476.lifetracing.domain.SequenceRuntimeState
import com.alexandr5476.lifetracing.domain.SequenceSnapshotActivityStep
import com.alexandr5476.lifetracing.domain.SequenceSnapshotId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotNodeId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotSettings
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.WallClock
import com.alexandr5476.lifetracing.domain.nextRemainingOccurrence
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

@Suppress("LargeClass") // Existing coordinator boundary scenarios share one focused harness.
class AndroidRuntimeCoordinatorTest {
    @Test
    @Suppress("LongMethod")
    fun noActiveRuntimeSystemTimeAndForegroundSignalsRefreshBothVisibleCalendars() =
        runBlocking {
            var zone: java.time.ZoneId = ZoneOffset.UTC
            var now = Instant.parse("2026-10-25T23:30:00Z")
            var dailyReads = 0
            var planReads = 0
            var reconciliations = 0
            val calendarWall = MutableWallClock(now)
            val coordinator =
                coordinator(
                    load = { null },
                    reconcile = {
                        reconciliations++
                        RuntimeReconciliationResult(null, emptyList())
                    },
                    wall = calendarWall,
                )
            val daily =
                com.alexandr5476.lifetracing.daily.DailyController(
                    this,
                    { query ->
                        dailyReads++
                        com.alexandr5476.lifetracing.domain.DailyRead(
                            emptyList(),
                            emptyList(),
                            emptyList(),
                            null,
                            com.alexandr5476.lifetracing.domain.CalendarTemporalContext(
                                query.now,
                                requireNotNull(query.zoneId),
                            ),
                        )
                    },
                    {},
                    {},
                    coordinator.semanticGeneration,
                    { null },
                    WallClock { now },
                    { zone },
                    {
                        com.alexandr5476.lifetracing.domain
                            .ActivityExecutionPauseId("unused")
                    },
                    com.alexandr5476.lifetracing.daily
                        .LocalDateBoundaryScheduler { _, _, _, _ -> },
                )
            val plan =
                com.alexandr5476.lifetracing.plan.PlanController(
                    this,
                    { query ->
                        planReads++
                        com.alexandr5476.lifetracing.domain.WeekPlanRead(
                            query.weekStart,
                            query.selectedDate,
                            emptyList(),
                            emptyList(),
                            emptyList(),
                            com.alexandr5476.lifetracing.domain.CalendarTemporalContext(
                                query.now,
                                requireNotNull(query.zoneId),
                            ),
                        )
                    },
                    { CatalogPage() },
                    {
                        com.alexandr5476.lifetracing.domain
                            .CancelledPlanPage(emptyList(), false)
                    },
                    {},
                    { now },
                    { zone },
                    coordinator.semanticGeneration,
                    com.alexandr5476.lifetracing.daily
                        .LocalDateBoundaryScheduler { _, _, _, _ -> },
                )

            suspend fun awaitReads(count: Int) {
                kotlinx.coroutines.withTimeout(2_000) {
                    while (dailyReads < count || planReads < count) yield()
                }
            }
            try {
                awaitReads(1)
                val selected = daily.state.value.selectedDate
                zone = java.time.ZoneId.of("Europe/Berlin")
                coordinator.onSystemTimeChanged()
                awaitReads(2)
                assertEquals(selected, daily.state.value.selectedDate)
                assertEquals(com.alexandr5476.lifetracing.daily.DailyDateRelation.PAST, daily.state.value.dateRelation)
                now = now.minusSeconds(86_400)
                calendarWall.value = now
                coordinator.onForeground()
                awaitReads(3)
                assertEquals(2, reconciliations)
                assertEquals(2L, coordinator.semanticGeneration.value)
                assertEquals(null, coordinator.displayBaseline)
            } finally {
                daily.close()
                plan.close()
            }
        }

    @Test
    fun semanticGenerationAdvancesForForegroundRuntimeAndTimeCoordination() =
        runBlocking {
            val coordinator =
                coordinator(
                    load = { null },
                    reconcile = { RuntimeReconciliationResult(null, emptyList()) },
                )

            coordinator.onForeground()
            coordinator.onRuntimeStateChanged()
            coordinator.onSystemTimeChanged()

            assertEquals(3L, coordinator.semanticGeneration.value)
        }

    @Test
    fun onlyAcceptedDeadlineSignalAdvancesSemanticGeneration() =
        runBlocking {
            var current: ActiveRuntime? = runningTimer(timerTargetSeconds = 10)
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(requireNotNull(current)))
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = {
                        current = null
                        RuntimeReconciliationResult(null, emptyList())
                    },
                    wallSeconds = 10,
                )

            coordinator.onDeadlineSignal(deadline.copy(at = deadline.at.plusSeconds(1)))
            assertEquals(0L, coordinator.semanticGeneration.value)

            coordinator.onDeadlineSignal(deadline)
            assertEquals(1L, coordinator.semanticGeneration.value)
        }

    @Test
    fun coroutineDriverUsesMonotonicDeadlineAndReplacesPreviousOneShot() =
        runBlocking {
            val monotonic = MutableMonotonicClock(6_000)
            val anchor =
                com.alexandr5476.lifetracing.domain
                    .WallMonotonicAnchor(instant(100), 1_000)
            val due = requireNotNull(NextRuntimeDeadlineResolver.resolve(runningTimer())).copy(at = instant(105))
            val future = due.copy(at = instant(106))
            val fired = mutableListOf<RuntimeDeadline>()
            val driver = CoroutineInProcessRuntimeDeadlineDriver(this, monotonic)

            driver.arm(future, anchor, fired::add)
            driver.arm(due, anchor, fired::add)
            yield()

            assertEquals(listOf(due), fired)
        }

    @Test
    fun localDriverCompletesSuccessiveTenSecondSequenceTimersWithoutAlarmDelivery() =
        runBlocking {
            val harness =
                SequenceHarness(
                    listOf(activity("a", TimeTrackingMode.TIMER, 10), activity("b", TimeTrackingMode.TIMER, 10)),
                )
            val wall = MutableWallClock(instant(0))
            val monotonic = MutableMonotonicClock(0)
            val local = FakeLocalDriver()
            val scheduler = FakeScheduler(exactAllowed = false)
            val coordinator = harness.coordinator(wall, monotonic, local, scheduler)

            coordinator.onRuntimeStateChanged()
            wall.value = instant(10)
            monotonic.value = 10_000
            local.fire()
            wall.value = instant(20)
            monotonic.value = 20_000
            local.fire()

            val occurrences = harness.state.execution.occurrences
            assertEquals(instant(0), occurrences[0].enteredAt)
            assertEquals(instant(10), occurrences[0].completedAt)
            assertEquals(OccurrenceCompletionReason.NATURAL_TIMER_END, occurrences[0].completionReason)
            assertEquals(instant(10), occurrences[1].enteredAt)
            assertEquals(instant(20), occurrences[1].completedAt)
            assertEquals(OccurrenceCompletionReason.NATURAL_TIMER_END, occurrences[1].completionReason)
            assertEquals(SequenceExecutionStatus.COMPLETED, harness.state.execution.status)
            assertEquals(instant(20), harness.state.execution.endedAt)
            assertEquals(false, scheduler.canScheduleExactRuntimeDeadlines())
        }

    @Test
    fun localDriverCompletesShortTransitionCountdownWithoutPollingOrAlarmDelivery() =
        runBlocking {
            val harness =
                SequenceHarness(
                    listOf(activity("a", TimeTrackingMode.TIMER, 5), activity("b", TimeTrackingMode.STOPWATCH)),
                    countdownSeconds = 3,
                )
            val wall = MutableWallClock(instant(0))
            val monotonic = MutableMonotonicClock(0)
            val local = FakeLocalDriver()
            val coordinator = harness.coordinator(wall, monotonic, local, FakeScheduler(exactAllowed = false))

            coordinator.onRuntimeStateChanged()
            wall.value = instant(5)
            monotonic.value = 5_000
            local.fire()
            wall.value = instant(8)
            monotonic.value = 8_000
            local.fire()

            assertEquals(
                instant(5),
                harness.state.execution.occurrences[0]
                    .completedAt,
            )
            assertEquals(
                instant(8),
                harness.state.execution.occurrences[1]
                    .enteredAt,
            )
            assertEquals(2, local.fired.size)
        }

    @Test
    fun duplicateAndStaleAlarmDeliveriesCannotRepeatACompletionOrFeedback() =
        runBlocking {
            var current: ActiveRuntime? = runningTimer()
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(requireNotNull(current)))
            val feedback = RuntimeDeadlineFeedback(deadline, true, true)
            var reconciliations = 0
            val effects = mutableListOf<RuntimeDeadlineFeedback>()
            val scheduler = FakeScheduler()
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = {
                        reconciliations++
                        current = null
                        RuntimeReconciliationResult(null, listOf(feedback))
                    },
                    scheduler = scheduler,
                    feedback = effects::add,
                    wallSeconds = 180,
                )

            coordinator.onDeadlineSignal(deadline)
            coordinator.onDeadlineSignal(deadline)

            assertEquals(1, reconciliations)
            assertEquals(listOf(feedback), effects)
            assertEquals(2, scheduler.cancellations)
        }

    @Test
    fun localAndAlarmRaceUsesOneStaleCheckedTransitionAndEffect() =
        runBlocking { assertDeadlineDeliveryOrder(localFirst = true) }

    @Test
    fun alarmThenCancelledLocalCallbackIsHarmless() = runBlocking { assertDeadlineDeliveryOrder(localFirst = false) }

    @Suppress("LongMethod") // Assert state and effects at each deadline against the same driver and coordinator.
    private suspend fun assertDeadlineDeliveryOrder(localFirst: Boolean) {
        val sequence =
            SequenceHarness(
                listOf(
                    activity("first", TimeTrackingMode.TIMER, 10),
                    activity("second", TimeTrackingMode.TIMER, 10),
                ),
            )
        val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(requireNotNull(sequence.runtime())))
        val nextOccurrence = sequence.state.execution.occurrences[1]
        val nextDeadline = deadline.copy(at = instant(20), expectedOccurrenceId = nextOccurrence.id)
        val feedback = RuntimeDeadlineFeedback(deadline, true, true)
        val nextFeedback = RuntimeDeadlineFeedback(nextDeadline, true, true)
        val wall = MutableWallClock(deadline.at)
        val scheduler = FakeScheduler()
        val local = FakeLocalDriver()
        val notifications = FakeNotifications()
        val effects = mutableListOf<RuntimeDeadlineFeedback>()
        var soundAttempts = 0
        var vibrationAttempts = 0
        val dispatcher =
            AndroidRuntimeFeedbackDispatcher(
                RuntimeSoundPlayer { soundAttempts++ },
                RuntimeVibrator { vibrationAttempts++ },
            )
        var reconciliations = 0
        val coordinator =
            coordinator(
                load = sequence::runtime,
                reconcile = { now ->
                    val due = requireNotNull(NextRuntimeDeadlineResolver.resolve(requireNotNull(sequence.runtime())))
                    reconciliations++
                    sequence.reconcile(now)
                    val applied = RuntimeDeadlineFeedback(due, true, true)
                    RuntimeReconciliationResult(sequence.runtime()?.session, listOf(applied))
                },
                scheduler = scheduler,
                local = local,
                notifications = notifications,
                feedback = {
                    effects += it
                    dispatcher.dispatch(it)
                },
                wall = wall,
            )

        coordinator.onRuntimeStateChanged()
        val oldCallback = local.armed.single().callback
        assertEquals(0, reconciliations)
        assertEquals(0, soundAttempts)
        assertEquals(0, vibrationAttempts)
        if (localFirst) {
            local.fire()
            coordinator.onDeadlineSignal(deadline)
        } else {
            coordinator.onDeadlineSignal(deadline)
            oldCallback(deadline)
        }

        assertEquals(1, reconciliations)
        assertEquals(listOf(feedback), effects)
        assertEquals(listOf(feedback), notifications.completions)
        assertEquals(1, soundAttempts)
        assertEquals(1, vibrationAttempts)
        val afterFirst = sequence.state.execution
        assertEquals(deadline.at, afterFirst.occurrences.first().completedAt)
        assertEquals(nextOccurrence.id, afterFirst.currentOccurrenceId)
        assertEquals(nextDeadline, scheduler.scheduled.last())
        assertEquals(nextDeadline, local.armed.last().deadline)

        wall.value = nextDeadline.at
        local.fire()
        coordinator.onDeadlineSignal(nextDeadline)
        assertEquals(2, reconciliations)
        assertEquals(listOf(feedback, nextFeedback), effects)
        assertEquals(effects, notifications.completions)
        assertEquals(2, soundAttempts)
        assertEquals(2, vibrationAttempts)
        assertEquals(nextDeadline.at, sequence.state.execution.endedAt)
        assertNull(sequence.runtime())
    }

    @Test
    fun failedDurableRecoveryDoesNotPublishScheduleOrFeedbackSuccess() {
        val runtime = runningTimer()
        val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(runtime))
        val scheduler = FakeScheduler()
        val local = FakeLocalDriver()
        val notifications = FakeNotifications()
        val effects = mutableListOf<RuntimeDeadlineFeedback>()
        val coordinator =
            coordinator(
                load = { runtime },
                reconcile = { error("durable reconciliation failed") },
                scheduler = scheduler,
                local = local,
                feedback = effects::add,
                notifications = notifications,
            )

        assertThrows(IllegalStateException::class.java) {
            runBlocking { coordinator.onForeground() }
        }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { coordinator.onDeadlineSignal(deadline) }
        }

        assertEquals(0, scheduler.scheduled.size)
        assertEquals(0, scheduler.cancellations)
        assertEquals(0, local.armed.size)
        assertEquals(0, local.cancellations)
        assertEquals(0, notifications.attempts)
        assertEquals(emptyList<RuntimeDeadlineFeedback>(), effects)
        assertEquals(0L, coordinator.semanticGeneration.value)
    }

    @Test
    fun schedulingPrecedesAndSurvivesIndependentEffectFailures() =
        runBlocking {
            val first = runningTimer()
            val second = runningTimer("next", 60)
            val firstDeadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(first))
            val secondDeadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(second))
            val feedback = RuntimeDeadlineFeedback(firstDeadline, true, true)
            var current: ActiveRuntime? = first
            val scheduler = FakeScheduler()
            val local = FakeLocalDriver()
            val notifications = FakeNotifications(throwOnPublish = true)
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = {
                        current = second
                        RuntimeReconciliationResult(second.session, listOf(feedback))
                    },
                    scheduler = scheduler,
                    local = local,
                    feedback = { error("feedback failed") },
                    notifications = notifications,
                    wallSeconds = 60,
                )

            coordinator.onDeadlineSignal(firstDeadline)

            assertEquals(secondDeadline, scheduler.scheduled.last())
            assertEquals(secondDeadline, local.armed.last().deadline)
            assertEquals(1, notifications.attempts)
        }

    @Test
    fun acceptedSoundAttemptSurvivesNotificationPublicationFailure() =
        runBlocking {
            val running = runningTimer()
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(running))
            val feedback = RuntimeDeadlineFeedback(deadline, soundEnabled = true, vibrationEnabled = false)
            var current: ActiveRuntime? = running
            var soundAttempts = 0
            val notifications = FakeNotifications(throwOnPublish = true)
            val dispatcher =
                AndroidRuntimeFeedbackDispatcher(
                    RuntimeSoundPlayer { soundAttempts++ },
                    RuntimeVibrator { error("Vibration is disabled") },
                )
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = {
                        current = null
                        RuntimeReconciliationResult(null, listOf(feedback))
                    },
                    feedback = dispatcher::dispatch,
                    notifications = notifications,
                )

            coordinator.onDeadlineSignal(deadline)

            assertEquals(1, soundAttempts)
            assertEquals(1, notifications.attempts)
            assertEquals(1L, coordinator.semanticGeneration.value)
        }

    @Test
    fun bootAndForegroundEachRearmTheInexactBackup() =
        runBlocking {
            val timer = runningTimer()
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(timer))
            val alarms = FakeAlarmBackend(false)
            val local = FakeLocalDriver()
            val coordinator =
                coordinator(
                    load = { timer },
                    reconcile = { RuntimeReconciliationResult(timer.session, emptyList()) },
                    scheduler = AndroidRuntimeDeadlineScheduler(alarms),
                    local = local,
                    feedback = { error("A future deadline must not emit feedback") },
                    wallSeconds = 10,
                )

            coordinator.onBootCompleted()
            assertEquals(listOf(deadline), alarms.inexact)
            assertEquals(deadline to false, alarms.registration)
            alarms.registration = null
            coordinator.onForeground()
            assertEquals(listOf(deadline, deadline), alarms.inexact)
            assertEquals(deadline to false, alarms.registration)
            assertEquals(listOf(deadline, deadline), local.armed.map { it.deadline })
        }

    @Test
    fun authorizationConvergesTheSameSlotsWithoutChangingLocalDriverOwnership() =
        runBlocking {
            val current = runningTimer()
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(current))
            val alarms = FakeAlarmBackend(false)
            val local = FakeLocalDriver()
            val notifications = CapabilityNotifications()
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = { RuntimeReconciliationResult(current.session, emptyList()) },
                    scheduler = AndroidRuntimeDeadlineScheduler(alarms),
                    local = local,
                    notifications = AndroidRuntimeNotificationPublisher(notifications),
                    feedback = { error("Cannot emit semantic feedback for a grant") },
                    wallSeconds = 10,
                )
            coordinator.onRuntimeStateChanged()
            val baseline = coordinator.displayBaseline
            val originalArm = local.armed.single()
            assertEquals(listOf(deadline), alarms.inexact)

            alarms.exactAllowed = true
            notifications.allowed = true
            coordinator.onAuthorizationBoundary()
            assertSame(baseline, coordinator.displayBaseline)
            assertSame(originalArm, local.armed.single())
            assertEquals(1L, coordinator.semanticGeneration.value)
            assertEquals(listOf(current.session), notifications.posted)
            assertEquals(deadline to true, alarms.registration)

            coordinator.onForeground()
            RuntimeBroadcastOperation.Reschedule.dispatch(coordinator)
            coordinator.onAuthorizationBoundary()
            assertEquals(List(4) { deadline }, alarms.exact)
            assertEquals(listOf(deadline), alarms.inexact)
            assertEquals(3, local.armed.size)
            assertEquals(List(4) { current.session }, notifications.posted)

            alarms.exactAllowed = false
            alarms.registration = null // Revocation can invalidate the external registration.
            coordinator.onAuthorizationBoundary()
            assertEquals(listOf(deadline, deadline), alarms.inexact)
            assertEquals(deadline to false, alarms.registration)
            assertEquals(3, local.armed.size)
        }

    @Test
    fun backgroundLanguageChangeRefreshesOnlyTheActiveNotificationEvenAtTheTimerBoundary() =
        runBlocking {
            val current = runningTimer()
            val local = FakeLocalDriver()
            val alarms = FakeScheduler()
            val notifications = CapabilityNotifications().apply { allowed = true }
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = { error("Changing language does not settle a deadline") },
                    feedback = { error("Changing language cannot play a signal") },
                    scheduler = alarms,
                    local = local,
                    notifications = AndroidRuntimeNotificationPublisher(notifications),
                    wallSeconds = 60,
                )
            val change = requireNotNull(RuntimeBroadcastOperation.recovery(Intent.ACTION_LOCALE_CHANGED, 35))
            change.dispatch(coordinator)
            notifications.allowed = false
            change.dispatch(coordinator)
            assertEquals(listOf(current.session), notifications.posted)
            assertEquals(emptyList<RuntimeDeadlineFeedback>(), notifications.completions)
            assertEquals(emptyList<RuntimeDeadline>(), alarms.scheduled)
            assertEquals(0, alarms.cancellations)
            assertEquals(0, local.armed.size)
            assertEquals(0, local.cancellations)
            assertEquals(0L, coordinator.semanticGeneration.value)
            assertNull(coordinator.displayBaseline)
        }

    @Test
    fun foregroundRestoresSlotsLostAfterAuthorization() =
        runBlocking {
            val current = runningTimer()
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(current))
            val alarms = FakeAlarmBackend(true)
            val notifications = CapabilityNotifications().apply { allowed = true }
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = { RuntimeReconciliationResult(current.session, emptyList()) },
                    scheduler = AndroidRuntimeDeadlineScheduler(alarms),
                    notifications = AndroidRuntimeNotificationPublisher(notifications),
                    wallSeconds = 10,
                )

            coordinator.onAuthorizationBoundary()
            assertEquals(deadline to true, alarms.registration)
            assertEquals(current.session, notifications.slot?.session)
            alarms.registration = null
            notifications.slot = null

            coordinator.onForeground()
            assertEquals(deadline to true, alarms.registration)
            assertEquals(current.session, notifications.slot?.session)
        }

    @Test
    fun overlappingAuthorizationAndForegroundEachUseTheCurrentSlots() =
        runBlocking {
            val current = runningTimer()
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(current))
            val alarms = FakeAlarmBackend(true)
            val local = FakeLocalDriver()
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = { RuntimeReconciliationResult(current.session, emptyList()) },
                    scheduler = AndroidRuntimeDeadlineScheduler(alarms),
                    local = local,
                    wallSeconds = 10,
                )
            val barrier = coordinator.mutationGate.admit()
            val authorization = launch(start = CoroutineStart.UNDISPATCHED) { coordinator.onAuthorizationBoundary() }
            val foreground = launch(start = CoroutineStart.UNDISPATCHED) { coordinator.onForeground() }
            barrier.run { assertNull(alarms.registration) }
            authorization.join()
            foreground.join()
            assertEquals(listOf(deadline, deadline), alarms.exact)
            assertEquals(deadline to true, alarms.registration)
            assertEquals(listOf(deadline), local.armed.map { it.deadline })
            assertEquals(1L, coordinator.semanticGeneration.value)
        }

    @Test
    fun broadcastForegroundAndStaleDeliveryCanEachRestoreTheSingleCanonicalAlarm() =
        runBlocking {
            val current = runningTimer()
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(current))
            val oldDeadline = deadline.copy(executionId = "old-execution")
            val alarms = FakeAlarmBackend(true)
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = { RuntimeReconciliationResult(current.session, emptyList()) },
                    scheduler = AndroidRuntimeDeadlineScheduler(alarms),
                    wallSeconds = 10,
                )
            val recoveries: List<suspend () -> Unit> =
                listOf(
                    { coordinator.onAuthorizationBoundary() },
                    { coordinator.onAuthorizationBoundary() },
                    { RuntimeBroadcastOperation.Reschedule.dispatch(coordinator) },
                    { coordinator.onForeground() },
                    { RuntimeBroadcastOperation.Reschedule.dispatch(coordinator) },
                    { coordinator.onDeadlineSignal(oldDeadline) },
                    { coordinator.onDeadlineSignal(oldDeadline) },
                )
            recoveries.forEach { recover ->
                alarms.registration = null
                recover()
                assertEquals(deadline to true, alarms.registration)
            }
            assertEquals(3L, coordinator.semanticGeneration.value)
        }

    @Test
    fun notificationAuthorizationAfterUnavailableCompletionClearsTheObsoleteOngoingSlot() =
        runBlocking {
            val timer = runningTimer()
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(timer))
            val feedback = RuntimeDeadlineFeedback(deadline, soundEnabled = true, vibrationEnabled = true)
            var current: ActiveRuntime? = timer
            val notifications = CapabilityNotifications().apply { allowed = true }
            val effects = mutableListOf<RuntimeDeadlineFeedback>()
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = {
                        current = null
                        RuntimeReconciliationResult(null, listOf(feedback))
                    },
                    notifications = AndroidRuntimeNotificationPublisher(notifications),
                    feedback = { effects += it },
                    wallSeconds = 60,
                )
            coordinator.onRuntimeStateChanged()
            assertEquals(timer.session, notifications.slot?.session)
            notifications.allowed = false
            coordinator.onDeadlineSignal(deadline)
            assertNull(current)
            assertEquals(listOf(feedback), effects)
            assertEquals(emptyList<RuntimeDeadlineFeedback>(), notifications.completions)

            notifications.allowed = true
            coordinator.onAuthorizationBoundary()
            assertNull(notifications.slot)
            assertEquals(emptyList<RuntimeDeadlineFeedback>(), notifications.completions)
            assertEquals(2L, coordinator.semanticGeneration.value)
        }

    @Test
    fun authorizationPreservesAnExistingCompletionSlotAndNeverReplaysADismissedCompletion() =
        runBlocking {
            val timer = runningTimer()
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(timer))
            val feedback = RuntimeDeadlineFeedback(deadline, soundEnabled = false, vibrationEnabled = false)
            var current: ActiveRuntime? = timer
            val notifications = CapabilityNotifications().apply { allowed = true }
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = {
                        current = null
                        RuntimeReconciliationResult(null, listOf(feedback))
                    },
                    notifications = AndroidRuntimeNotificationPublisher(notifications),
                    wallSeconds = 60,
                )
            coordinator.onDeadlineSignal(deadline)
            val legitimateCompletion = requireNotNull(notifications.slot)
            assertEquals(feedback, legitimateCompletion.completion)
            coordinator.onDeadlineSignal(deadline)
            coordinator.onAuthorizationBoundary()
            assertSame(legitimateCompletion, notifications.slot)
            notifications.slot = null // Android or the user can remove this notification.
            coordinator.onAuthorizationBoundary()
            assertNull(notifications.slot)
            assertEquals(listOf(feedback), notifications.completions)
            assertEquals(1L, coordinator.semanticGeneration.value)
        }

    @Test
    fun foregroundAndProcessRecoveryDoNotEraseOrReplayTheLastTimerSignal() =
        runBlocking {
            val timer = runningTimer()
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(timer))
            val feedback = RuntimeDeadlineFeedback(deadline, soundEnabled = false, vibrationEnabled = false)
            val notifications = CapabilityNotifications().apply { allowed = true }
            var current: ActiveRuntime? = timer
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = {
                        val events = if (current == null) emptyList() else listOf(feedback)
                        current = null
                        RuntimeReconciliationResult(null, events)
                    },
                    notifications = AndroidRuntimeNotificationPublisher(notifications),
                    wallSeconds = 60,
                )
            coordinator.onDeadlineSignal(deadline)
            val signal = requireNotNull(notifications.slot)
            assertEquals(feedback, signal.completion)
            coordinator.onForeground()
            assertSame(signal, notifications.slot)
            coordinator.recoverAndSchedule()
            assertSame(signal, notifications.slot)
            notifications.slot = null
            coordinator.onRuntimeStateChanged()
            assertNull(notifications.slot)
            assertEquals(listOf(feedback), notifications.completions)
        }

    @Test
    fun failedCapabilityReadsAndFailedNotificationReplacementCanRecoverIndependently() =
        runBlocking {
            val timer = runningTimer()
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(timer))
            val local = FakeLocalDriver()
            val alarms = FakeAlarmBackend(true).apply { failInspection = true }
            val notifications = CapabilityNotifications().apply { failInspection = true }
            val coordinator =
                coordinator(
                    load = { timer },
                    reconcile = { RuntimeReconciliationResult(timer.session, emptyList()) },
                    scheduler = AndroidRuntimeDeadlineScheduler(alarms),
                    local = local,
                    notifications = AndroidRuntimeNotificationPublisher(notifications),
                    wallSeconds = 10,
                )
            coordinator.onRuntimeStateChanged()
            assertNull(alarms.registration)
            assertNull(notifications.slot)
            assertEquals(deadline, local.armed.single().deadline)
            assertEquals(1L, coordinator.semanticGeneration.value)

            alarms.failInspection = false
            notifications.failInspection = false
            notifications.allowed = true
            notifications.channelEnabled = false
            coordinator.onAuthorizationBoundary()
            assertEquals(deadline to true, alarms.registration)
            assertNull(notifications.slot)

            notifications.channelEnabled = true
            notifications.failPublication = true
            coordinator.onAuthorizationBoundary()
            assertNull(notifications.slot)
            notifications.failPublication = false
            coordinator.onForeground()
            assertEquals(timer.session, notifications.slot?.session)
            assertEquals(2L, coordinator.semanticGeneration.value)
        }

    @Test
    fun alarmFailureAfterCommittedDeadlineStillPublishesGenerationAndFeedback() =
        runBlocking {
            val first = runningTimer()
            val next = runningTimer("next", 120)
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(first))
            val nextDeadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(next))
            val feedback = RuntimeDeadlineFeedback(deadline, soundEnabled = true, vibrationEnabled = true)
            var current = first
            val alarms = FakeAlarmBackend(true, throwOnExact = true)
            val local = FakeLocalDriver()
            val notifications = FakeNotifications()
            val effects = mutableListOf<RuntimeDeadlineFeedback>()
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = {
                        if (current == first) {
                            current = next
                            RuntimeReconciliationResult(next.session, listOf(feedback))
                        } else {
                            RuntimeReconciliationResult(next.session, emptyList())
                        }
                    },
                    scheduler = AndroidRuntimeDeadlineScheduler(alarms),
                    local = local,
                    notifications = notifications,
                    feedback = { effects += it },
                    wallSeconds = 60,
                )

            coordinator.onRuntimeStateChanged()
            alarms.failInexact = true
            coordinator.onDeadlineSignal(deadline)
            assertSame(next, current)
            assertEquals(nextDeadline, local.armed.last().deadline)
            assertNull(alarms.registration)
            assertEquals(listOf(feedback), effects)
            assertEquals(listOf(feedback), notifications.completions)
            assertEquals(2L, coordinator.semanticGeneration.value)

            alarms.failInexact = false
            coordinator.onForeground()
            assertEquals(nextDeadline to false, alarms.registration)
            assertEquals(listOf(feedback), effects)
            assertEquals(3L, coordinator.semanticGeneration.value)
        }

    @Test
    fun authorizationDoesNotInventDeadlinesForAbsentPausedOrWaitingRuntime() =
        runBlocking {
            val timer = runningTimer()
            val paused = timer.copy(session = timer.session.copy(state = ActiveSessionState.PAUSED))
            val sequence =
                SequenceHarness(
                    listOf(
                        activity("wait-a", TimeTrackingMode.TIMER, 10),
                        activity("wait-b", TimeTrackingMode.STOPWATCH),
                    ),
                    autoAdvance = false,
                )
            sequence.reconcile(instant(10))
            val waiting = requireNotNull(sequence.runtime())
            for (runtime in listOf(null, paused, waiting)) {
                val scheduler = FakeScheduler()
                val local = FakeLocalDriver()
                val notifications = CapabilityNotifications().apply { allowed = true }
                val coordinator =
                    coordinator(
                        load = { runtime },
                        reconcile = { error("Authorization cannot reconcile") },
                        scheduler = scheduler,
                        local = local,
                        notifications = AndroidRuntimeNotificationPublisher(notifications),
                    )

                coordinator.onAuthorizationBoundary()
                assertEquals(emptyList<RuntimeDeadline>(), scheduler.scheduled)
                assertEquals(1, scheduler.cancellations)
                assertEquals(0, local.armed.size)
                assertEquals(listOfNotNull(runtime?.session), notifications.posted)
                assertEquals(0L, coordinator.semanticGeneration.value)
            }
        }

    @Test
    fun stateChangesSynchronizeBothSchedulersAndNotificationWithoutFeedback() =
        runBlocking {
            var current: ActiveRuntime? = runningTimer()
            val scheduler = FakeScheduler()
            val local = FakeLocalDriver()
            val notifications = FakeNotifications()
            var feedbackCount = 0
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = { RuntimeReconciliationResult(current?.session, emptyList()) },
                    scheduler = scheduler,
                    local = local,
                    feedback = { feedbackCount++ },
                    notifications = notifications,
                )

            coordinator.onRuntimeStateChanged()
            current =
                (current as ActiveActivityRuntime).copy(
                    session = requireNotNull(current).session.copy(state = ActiveSessionState.PAUSED),
                )
            coordinator.onRuntimeStateChanged()
            val waiting =
                SequenceHarness(
                    listOf(
                        activity("wait-a", TimeTrackingMode.TIMER, 10),
                        activity("wait-b", TimeTrackingMode.STOPWATCH),
                    ),
                    autoAdvance = false,
                )
            waiting.reconcile(instant(10))
            val waitingRuntime = requireNotNull(waiting.runtime())
            current = waitingRuntime
            coordinator.onRuntimeStateChanged()
            assertEquals(true, requireNotNull(coordinator.displayBaseline).matches(waitingRuntime))
            current = null
            coordinator.onRuntimeStateChanged()

            assertEquals(
                listOf(
                    ActiveSessionState.RUNNING,
                    ActiveSessionState.PAUSED,
                    ActiveSessionState.WAITING_NEXT,
                    null,
                ),
                notifications.states,
            )
            assertEquals(1, scheduler.scheduled.size)
            assertEquals(3, scheduler.cancellations)
            assertEquals(1, local.armed.size)
            assertEquals(3, local.cancellations)
            assertEquals(0, feedbackCount)
        }

    @Test
    fun timeChangeCancelsOldLocalDeadlineAndRebuildsFromNewAnchor() =
        runBlocking {
            val wall = MutableWallClock(instant(100))
            val monotonic = MutableMonotonicClock(1_000)
            var current: ActiveRuntime? = runningTimer("before", 100)
            val local = FakeLocalDriver()
            val scheduler = FakeScheduler()
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = {
                        current = runningTimer("after", 1_000)
                        RuntimeReconciliationResult(current?.session, emptyList())
                    },
                    scheduler = scheduler,
                    local = local,
                    wall = wall,
                    monotonic = monotonic,
                )
            coordinator.onRuntimeStateChanged()
            val old = local.armed.single()
            wall.value = instant(1_000)
            monotonic.value = 6_000

            assertEquals(61_000, old.anchor.elapsedAt(old.deadline.at))
            coordinator.onSystemTimeChanged()

            val replacement = local.armed.last()
            assertEquals(66_000, replacement.anchor.elapsedAt(replacement.deadline.at))
            assertEquals(1, local.cancellations)
            assertEquals(1, scheduler.cancellations)
        }

    @Test
    fun oldAlarmAfterManualCancellationOrPauseIsAdvisoryOnly() =
        runBlocking {
            val running = runningTimer()
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(running))
            var reconciliations = 0
            var current: ActiveRuntime? = null
            val coordinator =
                coordinator({ current }, {
                    reconciliations++
                    RuntimeReconciliationResult(null, emptyList())
                })

            coordinator.onDeadlineSignal(deadline)
            current = running.copy(session = running.session.copy(state = ActiveSessionState.PAUSED))
            coordinator.onDeadlineSignal(deadline)

            assertEquals(0, reconciliations)
        }

    @Test
    fun cancelledLocalCallbacksAfterManualCompletionOrPauseAreStale() =
        runBlocking {
            val running = runningTimer()
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(running))
            var current: ActiveRuntime? = running
            var reconciliations = 0
            val local = FakeLocalDriver()
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = {
                        reconciliations++
                        RuntimeReconciliationResult(current?.session, emptyList())
                    },
                    local = local,
                    wallSeconds = 60,
                )
            coordinator.onRuntimeStateChanged()
            val oldCallback = local.armed.single().callback

            current = null
            coordinator.onRuntimeStateChanged()
            oldCallback(deadline)
            coordinator.onDeadlineSignal(deadline)
            current = running.copy(session = running.session.copy(state = ActiveSessionState.PAUSED))
            coordinator.onRuntimeStateChanged()
            oldCallback(deadline)
            coordinator.onDeadlineSignal(deadline)

            assertEquals(0, reconciliations)
        }

    @Test
    @Suppress("LongMethod") // Two independent stale-signal regressions share the coordinator setup.
    fun goNowAndDoAgainMakeCapturedDeadlineSignalsStale() =
        runBlocking {
            val jumped =
                SequenceHarness(
                    listOf(
                        activity("first", TimeTrackingMode.TIMER, 60),
                        activity("next", TimeTrackingMode.TIMER, 60),
                    ),
                )
            val jumpDeadline =
                requireNotNull(NextRuntimeDeadlineResolver.resolve(requireNotNull(jumped.runtime())))
            val jumpTarget = jumped.state.execution.occurrences[1]
            jumped.goNow(jumpTarget.id, instant(10))
            val updatedJumpDeadline =
                requireNotNull(NextRuntimeDeadlineResolver.resolve(requireNotNull(jumped.runtime())))
            assertEquals(instant(70), updatedJumpDeadline.at)
            var jumpReconciliations = 0
            val jumpCoordinator =
                coordinator(
                    load = jumped::runtime,
                    reconcile = { now ->
                        jumpReconciliations++
                        jumped.reconcile(now)
                        RuntimeReconciliationResult(jumped.runtime()?.session, emptyList())
                    },
                    wallSeconds = 60,
                )

            jumpCoordinator.onDeadlineSignal(jumpDeadline)

            assertEquals(0, jumpReconciliations)
            assertEquals(jumpTarget.id, jumped.state.execution.currentOccurrenceId)

            val repeated =
                SequenceHarness(
                    listOf(
                        activity("repeat", TimeTrackingMode.TIMER, 60),
                        activity("later", TimeTrackingMode.STOPWATCH),
                    ),
                    autoAdvance = false,
                )
            val repeatDeadline =
                requireNotNull(NextRuntimeDeadlineResolver.resolve(requireNotNull(repeated.runtime())))
            val original = repeated.state.execution.currentOccurrenceId!!
            repeated.completeCurrent(original, instant(10))
            repeated.doAgain(original, RuntimeInsertionPlacement.START_NOW, instant(20))
            val updatedRepeatDeadline =
                requireNotNull(NextRuntimeDeadlineResolver.resolve(requireNotNull(repeated.runtime())))
            assertEquals(instant(80), updatedRepeatDeadline.at)
            var repeatReconciliations = 0
            val repeatCoordinator =
                coordinator(
                    load = repeated::runtime,
                    reconcile = { now ->
                        repeatReconciliations++
                        repeated.reconcile(now)
                        RuntimeReconciliationResult(repeated.runtime()?.session, emptyList())
                    },
                    wallSeconds = 60,
                )

            repeatCoordinator.onDeadlineSignal(repeatDeadline)

            assertEquals(0, repeatReconciliations)
            val repeatedOccurrence =
                repeated.state.execution.occurrences
                    .single { it.id != original && it.activitySnapshotId == ActivitySnapshotId("repeat") }
            assertEquals(instant(20), repeatedOccurrence.enteredAt)
        }

    @Test
    fun makeNextKeepsCurrentDeadlineAndReconcilesToReorderedFrontier() =
        runBlocking {
            val harness =
                SequenceHarness(
                    listOf(
                        activity("current", TimeTrackingMode.TIMER, 60),
                        activity("old-next", TimeTrackingMode.STOPWATCH),
                        activity("made-next", TimeTrackingMode.TIMER, 20),
                    ),
                )
            val deadline =
                requireNotNull(NextRuntimeDeadlineResolver.resolve(requireNotNull(harness.runtime())))
            val target = harness.state.execution.occurrences[2]
            harness.makeNext(target.id, instant(10))

            assertEquals(
                deadline,
                NextRuntimeDeadlineResolver.resolve(requireNotNull(harness.runtime())),
            )
            val coordinator =
                coordinator(
                    load = harness::runtime,
                    reconcile = { now ->
                        harness.reconcile(now)
                        RuntimeReconciliationResult(harness.runtime()?.session, emptyList())
                    },
                    wallSeconds = 60,
                )

            coordinator.onDeadlineSignal(deadline)

            assertEquals(target.id, harness.state.execution.currentOccurrenceId)
            assertEquals(
                instant(80),
                requireNotNull(NextRuntimeDeadlineResolver.resolve(requireNotNull(harness.runtime()))).at,
            )
        }

    @Test
    fun foregroundRecoveryEmitsOnlyLatestCatchUpFeedback() =
        runBlocking {
            var current: ActiveRuntime? = runningTimer()
            val base = requireNotNull(NextRuntimeDeadlineResolver.resolve(requireNotNull(current)))
            val earlier = RuntimeDeadlineFeedback(base.copy(at = instant(60)), true, false)
            val latest = RuntimeDeadlineFeedback(base.copy(at = instant(120)), false, true)
            val effects = mutableListOf<RuntimeDeadlineFeedback>()
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = {
                        current = null
                        RuntimeReconciliationResult(null, listOf(earlier, latest))
                    },
                    feedback = effects::add,
                )

            coordinator.onForeground()

            assertEquals(listOf(latest), effects)
        }

    @Test
    fun timeChangeReanchorsBeforeWallReconciliation() =
        runBlocking {
            val wall = MutableWallClock(instant(100))
            val monotonic = MutableMonotonicClock(1_000)
            var reconciledAt: Instant? = null
            val coordinator =
                coordinator(
                    load = { null },
                    reconcile = {
                        reconciledAt = it
                        RuntimeReconciliationResult(null, emptyList())
                    },
                    wall = wall,
                    monotonic = monotonic,
                )
            monotonic.value = 6_000
            wall.value = instant(1_000)

            assertEquals(instant(105), coordinator.clockAnchor.estimatedWallNow())
            coordinator.onSystemTimeChanged()

            assertEquals(instant(1_000), coordinator.clockAnchor.estimatedWallNow())
            assertEquals(instant(1_000), reconciledAt)
        }

    @Test
    fun backwardWallRaceReanchorsBeforeRearmingAlreadyDueLocalDeadline() =
        runBlocking {
            var current: ActiveRuntime? = runningTimer(timerTargetSeconds = 10)
            val wall = MutableWallClock(Instant.EPOCH)
            val monotonic = MutableMonotonicClock(0)
            val local = FakeLocalDriver()
            val scheduler = FakeScheduler()
            val effects = mutableListOf<RuntimeDeadlineFeedback>()
            val notifications = FakeNotifications()
            var reconciliations = 0
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = {
                        reconciliations++
                        RuntimeReconciliationResult(current?.session, emptyList())
                    },
                    scheduler = scheduler,
                    local = local,
                    feedback = effects::add,
                    notifications = notifications,
                    wall = wall,
                    monotonic = monotonic,
                )
            coordinator.onRuntimeStateChanged()
            wall.value = instant(-100)
            monotonic.value = 10_000

            local.fire()

            assertEquals(0, reconciliations)
            assertEquals(emptyList<RuntimeDeadlineFeedback>(), effects)
            assertEquals(emptyList<RuntimeDeadlineFeedback>(), notifications.completions)
            assertEquals(2, local.armed.size)
            assertEquals(2, scheduler.scheduled.size)
            assertEquals(local.armed.first().deadline, local.armed.last().deadline)
            assertEquals(
                true,
                local.armed
                    .last()
                    .anchor
                    .elapsedAt(
                        local.armed
                            .last()
                            .deadline.at,
                    ) > monotonic.value,
            )

            coordinator.onSystemTimeChanged()

            assertEquals(1, reconciliations)
            assertEquals(1, local.cancellations)
            assertEquals(1, scheduler.cancellations)
            assertEquals(3, local.armed.size)
            assertEquals(3, scheduler.scheduled.size)
        }

    @Test
    fun staleOldSignalReanchorsAuthoritativeNewDeadlineWhenOldMappingSaysItIsDue() =
        runBlocking {
            val first = runningTimer("first", timerTargetSeconds = 10)
            val firstDeadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(first))
            val second = runningTimer("second", startedAtSeconds = 10, timerTargetSeconds = 10)
            val secondDeadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(second))
            var current: ActiveRuntime? = first
            val wall = MutableWallClock(Instant.EPOCH)
            val monotonic = MutableMonotonicClock(0)
            val local = FakeLocalDriver()
            val scheduler = FakeScheduler()
            var reconciliations = 0
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = {
                        reconciliations++
                        RuntimeReconciliationResult(current?.session, emptyList())
                    },
                    scheduler = scheduler,
                    local = local,
                    wall = wall,
                    monotonic = monotonic,
                )
            coordinator.onRuntimeStateChanged()
            current = second
            wall.value = instant(-100)
            monotonic.value = 20_000

            coordinator.onDeadlineSignal(firstDeadline)

            assertEquals(0, reconciliations)
            assertEquals(2, local.armed.size)
            assertEquals(secondDeadline, local.armed.last().deadline)
            assertEquals(
                true,
                local.armed
                    .last()
                    .anchor
                    .elapsedAt(secondDeadline.at) > monotonic.value,
            )
            assertEquals(listOf(firstDeadline, secondDeadline), scheduler.scheduled)
        }

    @Test
    fun normallyEarlySignalRearmsWithoutUnnecessaryReanchorOrTransition() =
        runBlocking {
            val current = runningTimer(timerTargetSeconds = 10)
            val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(current))
            val wall = MutableWallClock(Instant.EPOCH)
            val monotonic = MutableMonotonicClock(0)
            val local = FakeLocalDriver()
            var reconciliations = 0
            val coordinator =
                coordinator(
                    load = { current },
                    reconcile = {
                        reconciliations++
                        RuntimeReconciliationResult(current.session, emptyList())
                    },
                    local = local,
                    wall = wall,
                    monotonic = monotonic,
                )
            coordinator.onRuntimeStateChanged()
            wall.value = instant(5)
            monotonic.value = 5_000

            coordinator.onDeadlineSignal(deadline)

            assertEquals(0, reconciliations)
            assertEquals(2, local.armed.size)
            assertEquals(
                com.alexandr5476.lifetracing.domain
                    .WallMonotonicAnchor(Instant.EPOCH, 0),
                local.armed.last().anchor,
            )
            assertEquals(
                10_000,
                local.armed
                    .last()
                    .anchor
                    .elapsedAt(deadline.at),
            )
        }

    @Test
    @Suppress("LongMethod") // One independent clock timeline makes obsolete callback ordering explicit.
    fun realDstTimeSignalsReanchorPendingAbsoluteDeadlineAndOldCallbackCannotAdvanceIt() =
        runBlocking {
            for (origin in listOf(
                Instant.parse("2026-03-29T00:59:30Z"),
                Instant.parse("2026-10-25T00:59:30Z"),
            )) {
                val current = runningTimer(startedAtSeconds = origin.epochSecond)
                val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(current))
                val wall = MutableWallClock(origin)
                val monotonic = MutableMonotonicClock(1_000)
                val local = FakeLocalDriver()
                val scheduler = FakeScheduler()
                val effects = mutableListOf<RuntimeDeadlineFeedback>()
                val reconciled = mutableListOf<Instant>()
                val coordinator =
                    coordinator(
                        load = { current },
                        reconcile = {
                            reconciled += it
                            RuntimeReconciliationResult(current.session, emptyList())
                        },
                        scheduler = scheduler,
                        local = local,
                        feedback = effects::add,
                        wall = wall,
                        monotonic = monotonic,
                    )
                coordinator.onRuntimeStateChanged()
                val obsolete = local.armed.single()
                wall.value = origin.minusSeconds(3_600)
                monotonic.value = 61_000
                coordinator.onSystemTimeChanged()
                assertEquals(
                    3_721_000L,
                    local.armed
                        .last()
                        .anchor
                        .elapsedAt(deadline.at),
                )
                obsolete.callback(deadline)
                assertEquals(listOf(wall.value), reconciled)
                assertEquals(deadline, local.armed.last().deadline)
                wall.value = deadline.at.minusMillis(1)
                monotonic.value = 62_000
                coordinator.onSystemTimeChanged()
                assertEquals(
                    62_001L,
                    local.armed
                        .last()
                        .anchor
                        .elapsedAt(deadline.at),
                )
                assertEquals(Duration.ofMillis(1), coordinator.displayBaseline!!.timerRemaining(62_000))
                assertEquals(Duration.ZERO, coordinator.displayBaseline!!.timerRemaining(62_001))
                assertEquals(deadline, scheduler.scheduled.last())
                assertEquals(2, scheduler.cancellations)
                assertEquals(2, local.cancellations)
                assertEquals(emptyList<RuntimeDeadlineFeedback>(), effects)
                assertEquals(3L, coordinator.semanticGeneration.value)
            }
        }

    @Test
    fun exactCapabilitySelectsOneExactOrInexactPath() {
        val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(runningTimer()))
        val exactBackend = FakeAlarmBackend(true)
        val fallbackBackend = FakeAlarmBackend(false)

        AndroidRuntimeDeadlineScheduler(exactBackend).schedule(deadline)
        AndroidRuntimeDeadlineScheduler(fallbackBackend).schedule(deadline)

        assertEquals(listOf(deadline), exactBackend.exact)
        assertEquals(emptyList<RuntimeDeadline>(), exactBackend.inexact)
        assertEquals(listOf(deadline), fallbackBackend.inexact)
        assertEquals(false, AndroidRuntimeDeadlineScheduler(fallbackBackend).canScheduleExactRuntimeDeadlines())
    }

    @Test
    fun exactSecurityExceptionFallsBackToLegalInexactOneShot() {
        val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(runningTimer()))
        val backend = FakeAlarmBackend(true, throwOnExact = true)

        AndroidRuntimeDeadlineScheduler(backend).schedule(deadline)

        assertEquals(listOf(deadline), backend.inexact)
    }

    @Test
    fun asyncReceiverHelperAlwaysFinishesOnFailure() {
        var finished = false

        assertThrows(IllegalStateException::class.java) {
            runBlocking { finishBroadcast({ finished = true }) { error("boom") } }
        }

        assertEquals(true, finished)
    }

    @Suppress("LongParameterList") // Defaults keep each coordinator scenario focused on its one changing boundary.
    private fun coordinator(
        load: () -> ActiveRuntime?,
        reconcile: (Instant) -> RuntimeReconciliationResult,
        scheduler: RuntimeDeadlineScheduler = FakeScheduler(),
        local: FakeLocalDriver = FakeLocalDriver(),
        feedback: (RuntimeDeadlineFeedback) -> Unit = {},
        notifications: RuntimeNotificationPublisher = FakeNotifications(),
        wallSeconds: Long = 200,
        wall: MutableWallClock = MutableWallClock(instant(wallSeconds)),
        monotonic: MutableMonotonicClock = MutableMonotonicClock(0),
    ) = AndroidRuntimeCoordinator(
        load,
        reconcile,
        wall,
        monotonic,
        scheduler,
        local,
        RuntimeFeedbackDispatcher(feedback),
        notifications,
        {},
    )

    private fun runningTimer(
        id: String = "execution",
        startedAtSeconds: Long = 0,
        timerTargetSeconds: Long = 60,
    ): ActiveActivityRuntime {
        val snapshot =
            ActivityConfigSnapshot(
                ActivitySnapshotId("timer"),
                "Timer",
                null,
                TimeTrackingMode.TIMER,
                Duration.ofSeconds(timerTargetSeconds),
                null,
                null,
                null,
                false,
                Instant.EPOCH,
                ActivityTemplateSettings(),
            )
        val execution =
            ActivityExecutionFactory { ActivityExecutionId(id) }
                .startTimed(snapshot, instant(startedAtSeconds), instant(startedAtSeconds), ZoneOffset.UTC)
        return ActiveActivityRuntime(
            ActiveSession(
                ActiveSessionKind.ACTIVITY,
                ActiveSessionState.RUNNING,
                execution.id,
                null,
                execution.updatedAt,
            ),
            execution,
            snapshot,
        )
    }

    private class MutableWallClock(
        var value: Instant,
    ) : WallClock {
        override fun now(): Instant = value
    }

    private class MutableMonotonicClock(
        var value: Long,
    ) : MonotonicClock {
        override fun elapsedRealtimeMillis(): Long = value
    }

    private class FakeScheduler(
        private val exactAllowed: Boolean = true,
    ) : RuntimeDeadlineScheduler {
        val scheduled = mutableListOf<RuntimeDeadline>()
        var cancellations = 0

        override fun schedule(deadline: RuntimeDeadline) {
            scheduled += deadline
        }

        override fun cancel() {
            cancellations++
        }

        override fun canScheduleExactRuntimeDeadlines(): Boolean = exactAllowed
    }

    private class FakeLocalDriver : InProcessRuntimeDeadlineDriver {
        data class Armed(
            val deadline: RuntimeDeadline,
            val anchor: com.alexandr5476.lifetracing.domain.WallMonotonicAnchor,
            val callback: suspend (RuntimeDeadline) -> Unit,
        )

        val armed = mutableListOf<Armed>()
        val fired = mutableListOf<RuntimeDeadline>()
        var cancellations = 0

        override fun arm(
            deadline: RuntimeDeadline,
            anchor: com.alexandr5476.lifetracing.domain.WallMonotonicAnchor,
            callback: suspend (RuntimeDeadline) -> Unit,
        ) {
            armed += Armed(deadline, anchor, callback)
        }

        override fun cancel() {
            cancellations++
        }

        suspend fun fire() {
            val armedDeadline = armed.last()
            fired += armedDeadline.deadline
            armedDeadline.callback(armedDeadline.deadline)
        }
    }

    private class FakeAlarmBackend(
        var exactAllowed: Boolean,
        private val throwOnExact: Boolean = false,
    ) : RuntimeAlarmBackend {
        val exact = mutableListOf<RuntimeDeadline>()
        val inexact = mutableListOf<RuntimeDeadline>()

        var registration: Pair<RuntimeDeadline, Boolean>? = null
        var failInexact = false
        var failInspection = false

        override fun canScheduleExactAlarms(): Boolean {
            check(!failInspection) { "exact capability read failed" }
            return exactAllowed
        }

        override fun scheduleExact(deadline: RuntimeDeadline) {
            if (throwOnExact) throw SecurityException("revoked")
            exact += deadline
            registration = deadline to true
        }

        override fun scheduleInexact(deadline: RuntimeDeadline) {
            registration = null
            check(!failInexact) { "inexact replacement failed" }
            inexact += deadline
            registration = deadline to false
        }

        override fun cancel() {
            registration = null
        }
    }

    private class CapabilityNotifications : RuntimeNotificationBackend {
        var allowed = false
        var channelEnabled = true
        var failInspection = false
        var failPublication = false
        val posted = mutableListOf<ActiveSession>()
        val completions = mutableListOf<RuntimeDeadlineFeedback>()
        var slot: NotificationSlot? = null

        override fun canPost(): Boolean {
            check(!failInspection) { "notification capability read failed" }
            return allowed && channelEnabled
        }

        override fun post(
            runtime: ActiveRuntime?,
            completion: RuntimeDeadlineFeedback?,
        ) {
            check(!failPublication) { "notification publication failed" }
            val session = runtime?.session
            session?.let(posted::add)
            completion?.let(completions::add)
            slot = NotificationSlot(session, completion)
        }

        override fun cancel() {
            slot = null
        }

        override fun cancelActive() {
            if (slot?.session != null) cancel()
        }
    }

    private data class NotificationSlot(
        val session: ActiveSession?,
        val completion: RuntimeDeadlineFeedback?,
    )

    private class FakeNotifications(
        private val throwOnPublish: Boolean = false,
    ) : RuntimeNotificationPublisher {
        val states = mutableListOf<ActiveSessionState?>()
        val completions = mutableListOf<RuntimeDeadlineFeedback>()
        var attempts = 0

        override fun publish(
            runtime: ActiveRuntime?,
            completion: RuntimeDeadlineFeedback?,
        ) {
            attempts++
            states += runtime?.session?.state
            completion?.let(completions::add)
            if (throwOnPublish) error("notification failed")
        }

        override fun canPostRuntimeNotifications(): Boolean = true
    }

    private class SequenceHarness(
        activities: List<ActivityConfigSnapshot>,
        countdownSeconds: Long = 0,
        autoAdvance: Boolean = true,
    ) {
        private val snapshots = activities.associateBy { it.id }
        private val snapshot =
            SequenceConfigSnapshot(
                SequenceSnapshotId("sequence"),
                "Sequence",
                null,
                null,
                null,
                null,
                Instant.EPOCH,
                SequenceSnapshotSettings(
                    autoAdvance,
                    Duration.ZERO,
                    Duration.ofSeconds(countdownSeconds),
                    true,
                    true,
                    false,
                    true,
                    true,
                    NoLiveTimeAccounting.ACTIVE,
                ),
                nodes =
                    activities.mapIndexed { index, activity ->
                        SequenceSnapshotActivityStep(SequenceSnapshotNodeId("step-$index"), index, activity.id)
                    },
            )
        private var occurrence = 0
        private var child = 0
        private var interval = 0
        private val engine =
            SequenceRuntimeEngine(
                SequenceExecutionFactory(
                    { SequenceExecutionId("sequence-execution") },
                    RuntimeOccurrenceMaterializer { SequenceOccurrenceId("occurrence-${++occurrence}") },
                ),
                ActivityExecutionFactory { ActivityExecutionId("child-${++child}") },
                {
                    com.alexandr5476.lifetracing.domain
                        .ActivityExecutionPauseId("pause")
                },
                { SequenceIntervalId("interval-${++interval}") },
                { SequenceOccurrenceId("occurrence-${++occurrence}") },
            )
        var state: SequenceRuntimeState =
            engine.start(
                snapshot,
                snapshots,
                Instant.EPOCH,
                Instant.EPOCH,
                ZoneOffset.UTC,
            )

        fun coordinator(
            wall: MutableWallClock,
            monotonic: MutableMonotonicClock,
            local: FakeLocalDriver,
            scheduler: FakeScheduler,
        ): AndroidRuntimeCoordinator =
            AndroidRuntimeCoordinator(
                { runtime() },
                { now ->
                    reconcile(now)
                    RuntimeReconciliationResult(runtime()?.session, emptyList())
                },
                wall,
                monotonic,
                scheduler,
                local,
                RuntimeFeedbackDispatcher {},
                FakeNotifications(),
                {},
            )

        fun reconcile(now: Instant) {
            state = engine.reconcile(state, snapshot, snapshots, now)
        }

        fun completeCurrent(
            occurrenceId: SequenceOccurrenceId,
            at: Instant,
        ) {
            state = engine.completeCurrent(state, occurrenceId, at, snapshot, snapshots)
        }

        fun goNow(
            occurrenceId: SequenceOccurrenceId,
            at: Instant,
        ) {
            state = engine.goNow(state, occurrenceId, at, snapshot, snapshots)
        }

        fun makeNext(
            occurrenceId: SequenceOccurrenceId,
            at: Instant,
        ) {
            state = engine.makeNext(state, occurrenceId, at, snapshot, snapshots)
        }

        fun doAgain(
            occurrenceId: SequenceOccurrenceId,
            placement: RuntimeInsertionPlacement,
            at: Instant,
        ) {
            state = engine.doAgain(state, occurrenceId, placement, at, snapshot, snapshots)
        }

        fun runtime(): ActiveSequenceRuntime? {
            if (state.execution.status == SequenceExecutionStatus.COMPLETED) return null
            val sessionState =
                if (state.execution.currentOccurrenceId == null &&
                    state.execution.intervals
                        .singleOrNull { it.endedAt == null }
                        ?.kind ==
                    SequenceIntervalKind.IMPLICIT_IDLE
                ) {
                    ActiveSessionState.WAITING_NEXT
                } else {
                    ActiveSessionState.RUNNING
                }
            return ActiveSequenceRuntime(
                ActiveSession(
                    ActiveSessionKind.SEQUENCE,
                    sessionState,
                    null,
                    state.execution.id,
                    state.execution.updatedAt,
                ),
                state.execution,
                snapshot,
                snapshots,
                state.currentChild,
                if (sessionState == ActiveSessionState.WAITING_NEXT) {
                    null
                } else {
                    state.execution.currentOccurrenceId?.let { null } ?: nextRemainingOccurrence(state.execution)?.id
                },
            )
        }
    }

    private fun activity(
        id: String,
        mode: TimeTrackingMode,
        timerSeconds: Long? = null,
    ) = ActivityConfigSnapshot(
        ActivitySnapshotId(id),
        id,
        null,
        mode,
        timerSeconds?.let(Duration::ofSeconds),
        null,
        null,
        null,
        false,
        instant(0),
        ActivityTemplateSettings(),
    )

    private fun instant(seconds: Long): Instant = Instant.ofEpochSecond(seconds)
}
