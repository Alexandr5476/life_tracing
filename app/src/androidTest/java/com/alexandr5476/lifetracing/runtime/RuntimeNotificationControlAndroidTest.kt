package com.alexandr5476.lifetracing.runtime

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import androidx.core.app.LocaleManagerCompat
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alexandr5476.lifetracing.LifeTracingRuntimeGraph
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.daily.DailyAction
import com.alexandr5476.lifetracing.daily.DailyCommandFailure
import com.alexandr5476.lifetracing.daily.DailyLoadState
import com.alexandr5476.lifetracing.data.persistence.RuntimeRecoveryStore
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.domain.ActiveSessionState
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.LiveActivityTimingEdit
import com.alexandr5476.lifetracing.domain.LiveControl
import com.alexandr5476.lifetracing.domain.NextRuntimeDeadlineResolver
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceNodeDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateSettings
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.TimerZeroBehavior
import com.alexandr5476.lifetracing.domain.toAuthoringDraft
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorLoad
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorSave
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorTarget
import com.alexandr5476.lifetracing.editor.SequenceTemplateEditorTarget
import com.alexandr5476.lifetracing.ui.durationLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

/** Send the actual NotificationManager tokens through the manifest without an Activity. */
@RunWith(AndroidJUnit4::class)
class RuntimeNotificationControlAndroidTest {
    private val app get() = ApplicationProvider.getApplicationContext<RuntimeIsolationApplication>()

    // Before API 33 the Application may still point at the system language. Obtain expected
    // strings independently of the publisher, from the selected app locale on this device.
    private val display by lazy {
        val selected = LocaleManagerCompat.getApplicationLocales(app).get(0)
        if (selected == null) app else app.createConfigurationContext(Configuration().apply { setLocale(selected) })
    }
    private val started = Instant.ofEpochMilli(System.currentTimeMillis()).minusSeconds(20)

    @Test
    fun finishCapturedOnDayBeforeWatchSwitchCannotFinishTheReplacement() =
        runBlocking {
            app.withDisposableRuntime { runtime ->
                RuntimeRecoveryStore(app, runtime.name).use { store ->
                    val first =
                        store.activityCommands.startLive(
                            ActivityEntrySource.Template(store.walk().id),
                            started,
                            started,
                            ZoneOffset.UTC,
                        )
                    val expected = RuntimeDisplayIdentity.capture(requireNotNull(store.live.getActiveRuntime()))
                    val graph = LifeTracingRuntimeGraph.from(app)
                    val day = withContext(Dispatchers.Main.immediate) { graph.dailyController }
                    awaitRuntimeSystemState("Day loaded original activity") {
                        (day.state.value.load as? DailyLoadState.Content)
                            ?.daily
                            ?.active
                            ?.runtime
                            ?.session
                            ?.activityExecutionId ==
                            first.id
                    }
                    val watch = graph.coordinator.mutationGate.admit()
                    val now = Instant.now()
                    withContext(Dispatchers.Main.immediate) { day.dispatch(DailyAction.FinishActivity) }
                    assertTrue(day.state.value.commandInFlight)
                    val switched =
                        watch.run {
                            store.preview.controls.perform(expected, LiveControl.SWITCH, now, "Loss", ZoneOffset.UTC)
                        }
                    assertTrue(requireNotNull(switched).executed)
                    awaitRuntimeSystemState("queued phone command returned") { !day.state.value.commandInFlight }
                    val active = store.live.getActiveRuntime() as? ActiveActivityRuntime
                    assertEquals("Loss", active?.snapshot?.name)
                    assertTrue(day.state.value.commandFailure is DailyCommandFailure.Rejected)
                    assertEquals(2L to 0L, store.executionCounts())
                }
            }
        }

    @Test
    fun queuedPauseFromExpandedScreenDoesNotPauseTheStepStartedFromTheWatch() =
        runBlocking {
            app.withDisposableRuntime { runtime ->
                RuntimeRecoveryStore(app, runtime.name).use { store ->
                    val original = store.startTwoSteps().execution
                    val expected = RuntimeDisplayIdentity.capture(requireNotNull(store.live.getActiveRuntime()))
                    val graph = LifeTracingRuntimeGraph.from(app)
                    val screen =
                        withContext(Dispatchers.Main.immediate) {
                            graph.createExpandedLiveSequenceController(original.id)
                        }
                    try {
                        awaitRuntimeSystemState("first step visible on phone") {
                            screen.state.value.confirmedSequence
                                ?.runtime
                                ?.execution
                                ?.currentOccurrenceId ==
                                original.currentOccurrenceId
                        }
                        val watch = graph.coordinator.mutationGate.admit()
                        val at = Instant.now()
                        withContext(Dispatchers.Main.immediate) { screen.pause() }
                        assertTrue(screen.state.value.commandInFlight)
                        val snapshot =
                            watch.run {
                                val result =
                                    store.preview.controls.perform(
                                        expected,
                                        LiveControl.COMPLETE_STEP,
                                        at,
                                        "Loss",
                                        ZoneOffset.UTC,
                                    )
                                assertTrue(requireNotNull(result).executed)
                                store.durableFacts()
                            }
                        awaitRuntimeSystemState("phone callback returned") { !screen.state.value.commandInFlight }
                        assertEquals(ActiveSessionState.RUNNING, requireNotNull(store.live.getActiveSession()).state)
                        assertEquals(original.occurrences[1].id, store.sequence(original.id).currentOccurrenceId)
                        assertEquals(snapshot, store.durableFacts())
                    } finally {
                        screen.close()
                    }
                }
            }
        }

    @Test
    fun editingTheSourceRefreshesAnAlreadyPostedActivityWithoutRestartingIt() =
        withNotifications { _, store, manager ->
            val walk = store.walk()
            val startedExecution =
                store.activityCommands.startLive(
                    ActivityEntrySource.Template(walk.id),
                    started,
                    started,
                    ZoneOffset.UTC,
                )
            val graph = LifeTracingRuntimeGraph.from(app)
            graph.coordinator.onRuntimeStateChanged()
            val original = manager.expectActions(2)
            assertEquals("Walk", original.extras.getString(Notification.EXTRA_TITLE))
            val editor = graph.createActivityTemplateEditorController(ActivityTemplateEditorTarget.Existing(walk.id))
            try {
                awaitRuntimeSystemState(
                    "activity editor ready",
                ) { editor.state.value.load is ActivityTemplateEditorLoad.Ready }
                withContext(Dispatchers.Main) {
                    editor.updateDraft { it.copy(name = "Morning walk") }
                    editor.save()
                }
                awaitRuntimeSystemState("rename committed") {
                    editor.state.value.save ==
                        ActivityTemplateEditorSave.Committed
                }
                val live = store.live.getActiveRuntime() as ActiveActivityRuntime
                assertEquals(startedExecution, live.execution)
                assertEquals("Morning walk", live.snapshot.name)
                awaitRuntimeSystemState("notification reflects committed name without foregrounding") {
                    manager.current()?.extras?.getString(Notification.EXTRA_TITLE) == "Morning walk"
                }
                val refreshed = manager.expectActions(2)
                assertEquals(original.`when`, refreshed.`when`)
                assertEquals(original.actions.map { it.actionIntent }, refreshed.actions.map { it.actionIntent })
            } finally {
                editor.close()
            }
        }

    @Test
    fun applyingALocalStepNameToTheSourceRefreshesTheRunningOccurrenceOnThePhone() =
        withNotifications { _, store, manager ->
            store.startTwoSteps()
            val graph = LifeTracingRuntimeGraph.from(app)
            graph.coordinator.onRuntimeStateChanged()
            val posted = manager.expectActions(1)
            val active = store.live.getActiveRuntime() as ActiveSequenceRuntime
            val id = requireNotNull(active.snapshot.sourceTemplateId)
            val template = requireNotNull(store.authoring.getSequenceTemplateAuthoringState(id)).sequence
            val first = template.nodes.first().id
            val draft = requireNotNull(store.authoring.getStepSnapshot(id, first)).toAuthoringDraft()
            store.authoring.saveStepConfiguration(
                id,
                first,
                template.revision,
                draft.copy(name = "Hike"),
                started.plusSeconds(1),
            )
            val editor = graph.createSequenceTemplateEditorController(SequenceTemplateEditorTarget.Existing(id))
            try {
                awaitRuntimeSystemState("source available") {
                    editor.state.value.sourceStatuses
                        .isNotEmpty()
                }
                withContext(Dispatchers.Main) { editor.updateSourceTemplate(first) }
                awaitRuntimeSystemState("repeated linked steps now show the shared name") {
                    val current = store.live.getActiveRuntime() as ActiveSequenceRuntime
                    current.activitySnapshots.isNotEmpty() && current.activitySnapshots.values.all { it.name == "Hike" }
                }
                assertEquals(active.execution, store.sequence(active.execution.id))
                awaitRuntimeSystemState("notification also uses the new name") {
                    manager
                        .current()
                        ?.extras
                        ?.getString(Notification.EXTRA_TEXT)
                        ?.contains("Hike") == true
                }
                val refreshed = manager.expectActions(1)
                assertEquals(posted.`when`, refreshed.`when`)
                assertEquals(posted.actions.single().actionIntent, refreshed.actions.single().actionIntent)
            } finally {
                editor.close()
            }
        }

    @Test
    fun oldNotificationCannotCompleteNextOccurrenceOfSameActivityEvenAfterRuntimeRestart() =
        withNotifications { runtime, store, manager ->
            val sequence = store.startTwoSteps()
            val first = requireNotNull(sequence.execution.currentOccurrenceId)
            val id = sequence.execution.id
            LifeTracingRuntimeGraph.from(app).coordinator.onRuntimeStateChanged()
            val initial = manager.expectActions(1)
            assertEquals("Morning", initial.extras.getString(Notification.EXTRA_TITLE))
            assertTrue(
                initial.extras
                    .getString(Notification.EXTRA_TEXT)
                    .orEmpty()
                    .contains("Walk"),
            )
            assertEquals(
                display.getString(R.string.daily_complete_step),
                initial.actions
                    .first()
                    .title
                    .toString(),
            )
            val oldAction = initial.actions.first().actionIntent
            assertTrue(initial.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
            runtime.discardGraph()
            oldAction.deliver()
            val next = manager.expectActions(3)
            assertEquals(2, runtime.acquisitions)
            val second = requireNotNull(store.sequence(id).currentOccurrenceId)
            assertNotEquals(first, second)
            assertNotEquals(oldAction, next.actions.first().actionIntent)
            val before = store.durableFacts()
            oldAction.deliver()
            assertEquals(before, store.durableFacts())
            assertEquals(second, store.sequence(id).currentOccurrenceId)
            next.actions[1].actionIntent.deliver()
            val restored = manager.expectActions(1)
            assertEquals(first, store.sequence(id).currentOccurrenceId)
            assertNotEquals(oldAction, restored.actions.first().actionIntent)
            oldAction.deliver()
            assertEquals(first, store.sequence(id).currentOccurrenceId)
            restored.actions
                .first()
                .actionIntent
                .deliver()
            manager
                .expectActions(3)
                .actions
                .first()
                .actionIntent
                .deliver()
            assertEquals(SequenceExecutionStatus.COMPLETED, store.sequence(id).status)
            assertNull(store.live.getActiveSession())
            awaitRuntimeSystemState("last step clears the control") { manager.current() == null }
        }

    @Test
    fun compactRussianPhonePreservesBothStepCommandsAndMirrorsEveryOriginalAction() =
        withNotifications { _, store, manager ->
            val sequence = store.startTwoSteps().execution
            store.live.completeCurrentSequenceStep(
                sequence.id,
                requireNotNull(sequence.currentOccurrenceId),
                at = started.plusSeconds(5),
            )
            val narrow =
                Configuration(app.resources.configuration).apply {
                    setLocale(Locale.forLanguageTag("ru"))
                    screenWidthDp = 320
                    fontScale = 1.5f
                }
            val phone =
                object : ContextWrapper(app.createConfigurationContext(narrow)) {
                    override fun getApplicationContext(): Context = this
                }
            AndroidRuntimeNotificationPublisher(phone).publish(requireNotNull(store.live.getActiveRuntime()), null)
            awaitRuntimeSystemState("final step available") { (manager.current()?.actions?.size ?: 0) >= 2 }
            val last = requireNotNull(manager.current())
            val watch = NotificationCompat.WearableExtender(last).actions
            val expectedTitles =
                listOf(R.string.daily_complete_step, R.string.runtime_previous, R.string.runtime_switch)
            assertEquals(expectedTitles.map { phone.getString(it) }, watch.map { it.title.toString() })
            assertEquals(watch.take(2).map { it.actionIntent }, last.actions.take(2).map { it.actionIntent })
            assertTrue(last.actions.size >= 2)
            assertTrue(watch.none { it.showsUserInterface })
            requireNotNull(watch.last().actionIntent).deliver()
            manager.expectActions(2)
            val replacement = store.live.getActiveRuntime() as ActiveActivityRuntime
            assertEquals(store.sequence(sequence.id).endedAt, replacement.execution.startedAt)
            val facts = store.durableFacts()
            watch.forEach { requireNotNull(it.actionIntent).deliver() }
            assertEquals(facts, store.durableFacts())
        }

    @Test
    fun lastStepSwitchFinishesNaturallyAndStartsOneOffAtTheSameBoundary() =
        withNotifications { _, store, manager ->
            val id = store.startTwoSteps().execution.id
            LifeTracingRuntimeGraph.from(app).coordinator.onRuntimeStateChanged()
            manager
                .expectActions(1)
                .actions
                .first()
                .actionIntent
                .deliver()
            val last = manager.expectActions(3)
            val switch = last.actions.last().actionIntent
            switch.deliver()
            val loss = manager.expectActions(2)
            val root = store.sequence(id)
            assertEquals(SequenceExecutionStatus.COMPLETED, root.status)
            val active = store.live.getActiveRuntime() as ActiveActivityRuntime
            assertEquals(root.endedAt, active.execution.startedAt)
            assertEquals(display.getString(R.string.continuous_loss), active.snapshot.name)
            assertEquals(active.snapshot.name, loss.extras.getString(Notification.EXTRA_TITLE))
            assertFalse(store.preview.measurementEnabled())
            assertEquals(3L to 1L, store.executionCounts())
            val facts = store.durableFacts()
            switch.deliver()
            last.actions
                .first()
                .actionIntent
                .deliver()
            assertEquals(facts, store.durableFacts())
            loss.actions
                .first()
                .actionIntent
                .deliver()
            assertNull(store.live.getActiveSession())
        }

    @Test
    fun dismissalOnlyRestoresCurrentAndSwitchMakesOldFinishHarmless() =
        withNotifications { runtime, store, manager ->
            val walk = store.walk()
            val initial =
                store.activityCommands.startLive(
                    ActivityEntrySource.Template(walk.id),
                    started,
                    started,
                    ZoneOffset.UTC,
                )
            LifeTracingRuntimeGraph.from(app).coordinator.onRuntimeStateChanged()
            val first = manager.expectActions(2)
            val dismissed = requireNotNull(first.deleteIntent)
            val facts = store.durableFacts()
            manager.cancel(AndroidRuntimeNotificationPublisher.NOTIFICATION_ID)
            awaitRuntimeSystemState("test swipe removed the slot") { manager.current() == null }
            runtime.discardGraph()
            dismissed.deliver()
            val restored = manager.expectActions(2)
            assertEquals(facts, store.durableFacts())
            restored.actions
                .last()
                .actionIntent
                .deliver()
            awaitRuntimeSystemState("loss stopwatch") {
                manager.current()?.extras?.getString(Notification.EXTRA_TITLE) ==
                    display.getString(R.string.continuous_loss)
            }
            val loss = manager.expectActions(2)
            val active = store.live.getActiveRuntime() as ActiveActivityRuntime
            assertEquals(TimeTrackingMode.STOPWATCH, active.snapshot.timeTrackingMode)
            assertNull(active.snapshot.sourceTemplateId)
            assertEquals(store.activity(initial.id).completedAt, active.execution.startedAt)
            assertFalse(store.preview.measurementEnabled())
            val after = store.durableFacts()
            first.actions
                .first()
                .actionIntent
                .deliver()
            first.actions
                .last()
                .actionIntent
                .deliver()
            dismissed.deliver()
            assertEquals(after, store.durableFacts())
            loss.actions
                .first()
                .actionIntent
                .deliver()
            awaitRuntimeSystemState("no active notification") { manager.current() == null }
            val finished = store.durableFacts()
            requireNotNull(loss.deleteIntent).deliver()
            assertNull(manager.current())
            assertEquals(finished, store.durableFacts())
        }

    @Test
    fun rapidPausesKeepOnlyTheLatestRunningClockAndRejectEveryOldFinish() =
        withNotifications { _, store, manager ->
            val coordinator = LifeTracingRuntimeGraph.from(app).coordinator
            store.activityCommands.startLive(
                ActivityEntrySource.Template(store.walk().id),
                started,
                started,
                ZoneOffset.UTC,
            )
            coordinator.onRuntimeStateChanged()
            val first = manager.expectActions(2)
            // Exercise a sustained burst independently of enqueue history from other tests.
            val cycles = 40
            val pauseMillis = 200L
            repeat(cycles) { i ->
                val pauseAt = started.plusMillis((2L * i + 1) * pauseMillis)
                store.live.pauseActiveActivity(ActivityExecutionPauseId("pause-$i"), pauseAt)
                coordinator.onRuntimeStateChanged()
                store.live.resumeActiveActivity(pauseAt.plusMillis(pauseMillis))
                coordinator.onRuntimeStateChanged()
            }
            val facts = store.durableFacts()
            val currentOrigin = started.plusMillis(cycles * pauseMillis).toEpochMilli()
            awaitRuntimeSystemState("new clock after rapid pause and resume") {
                manager.current()?.let {
                    it.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) && it.`when` == currentOrigin
                } == true
            }
            val latest = manager.expectActions(2)
            assertNotEquals(first.actions[0].actionIntent, latest.actions[0].actionIntent)
            first.actions.forEach { requireNotNull(it.actionIntent).deliver() }
            assertEquals(facts, store.durableFacts())
            assertEquals(currentOrigin, manager.expectActions(2).`when`)
            requireNotNull(latest.actions[0].actionIntent).deliver()
            awaitRuntimeSystemState("finished after rapid input") { manager.current() == null }
            assertNull(store.live.getActiveRuntime())
        }

    @Test
    fun pausedStopwatchUsesTheSavedPrecisionAndCannotFinishAfterResume() =
        withNotifications { _, store, manager ->
            val start = started.minusSeconds(100)
            val template =
                store.authoring.createActivityTemplate(
                    ActivityTemplateDraft(
                        "Check",
                        null,
                        TimeTrackingMode.STOPWATCH,
                        null,
                        ActivityTemplateSettings(showSeconds = false),
                    ),
                    createdAt = start,
                )
            store.activityCommands.startLive(ActivityEntrySource.Template(template.id), start, start, ZoneOffset.UTC)
            store.live.pauseActiveActivity(ActivityExecutionPauseId("pause"), start.plusSeconds(65))
            val coordinator = LifeTracingRuntimeGraph.from(app).coordinator
            coordinator.onRuntimeStateChanged()
            val paused = manager.expectActions(2)
            assertFalse(paused.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
            assertEquals(
                listOf(
                    display.getString(R.string.daily_pause),
                    display.resources.durationLabel(Duration.ofSeconds(65), showSeconds = false),
                ).joinToString(" · "),
                paused.extras.getString(Notification.EXTRA_TEXT),
            )
            store.live.resumeActiveActivity(start.plusSeconds(80))
            coordinator.onRuntimeStateChanged()
            awaitRuntimeSystemState("resumed stopwatch") {
                manager.current()?.extras?.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) == true
            }
            val resumed = manager.expectActions(2)
            assertEquals(start.plusSeconds(15).toEpochMilli(), resumed.`when`)
            val facts = store.durableFacts()
            paused.actions
                .first()
                .actionIntent
                .deliver()
            assertEquals(facts, store.durableFacts())
            assertEquals(
                resumed.actions.first().actionIntent,
                manager
                    .expectActions(2)
                    .actions
                    .first()
                    .actionIntent,
            )
        }

    @Test
    fun editingTheStartReplacesSystemCountdownRejectsOldActionsAndKeepsTheElapsedAlert() =
        withNotifications { _, store, manager ->
            val graph = LifeTracingRuntimeGraph.from(app)
            val duration = Duration.ofMinutes(5)
            val template =
                store.authoring.createActivityTemplate(
                    ActivityTemplateDraft(
                        "Timer",
                        null,
                        TimeTrackingMode.TIMER,
                        duration,
                        ActivityTemplateSettings(timerEndSound = false, timerEndVibration = false),
                    ),
                    createdAt = started,
                )
            val execution =
                store.activityCommands.startLive(
                    ActivityEntrySource.Template(template.id),
                    started,
                    started,
                    ZoneOffset.UTC,
                )
            graph.coordinator.onRuntimeStateChanged()
            val first = manager.expectActions(2)
            val active = store.live.getActiveRuntime() as ActiveActivityRuntime
            val oldDeadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(active))
            val change = LiveActivityTimingEdit(started.minusSeconds(60), emptyMap())
            val feedback = graph.saveLiveDetails(active, null, emptyList(), change)
            assertNull(feedback)
            graph.coordinator.onActivityEdited(feedback)
            val expected = change.startedAt.plus(duration)
            awaitRuntimeSystemState("deadline replaced on the system chronometer") {
                manager.current()?.`when` == expected.toEpochMilli()
            }
            val updated = manager.expectActions(2)
            assertTrue(updated.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
            requireNotNull(first.actions[0].actionIntent).deliver()
            graph.coordinator.onDeadlineSignal(oldDeadline)
            val revised = store.live.getActiveRuntime() as ActiveActivityRuntime
            assertEquals(execution.id, revised.execution.id)
            assertEquals(change.startedAt, revised.execution.startedAt)
            val elapsed = change.copy(startedAt = started.minusSeconds(285))
            val ended = graph.saveLiveDetails(revised, null, emptyList(), elapsed)
            assertEquals(elapsed.startedAt.plus(duration), ended?.deadline?.at)
            graph.coordinator.onActivityEdited(ended)
            awaitRuntimeSystemState("elapsed alarm replaces controls") {
                manager.current()?.extras?.getString(Notification.EXTRA_TITLE) ==
                    display.getString(R.string.runtime_notification_due)
            }
            assertFalse(manager.hasRuntimeControls())
            graph.coordinator.onRuntimeStateChanged()
            assertNotNull(manager.current())
            assertNull(store.live.getActiveRuntime())
            assertEquals(1L to 0L, store.executionCounts())
            assertEquals(ended?.deadline?.at, store.activity(execution.id).completedAt)
        }

    @Test
    fun timerAndOvertimeReverseTheSystemClockAtTheLogicalDeadlineWithoutAWrite() =
        withNotifications { _, store, manager ->
            val duration = Duration.ofMinutes(5)
            val template =
                store.authoring.createActivityTemplate(
                    ActivityTemplateDraft(
                        "Timer",
                        null,
                        TimeTrackingMode.TIMER,
                        duration,
                        ActivityTemplateSettings(timerZeroBehavior = TimerZeroBehavior.OVERTIME),
                    ),
                    createdAt = started,
                )
            store.activityCommands.startLive(
                ActivityEntrySource.Template(template.id),
                started,
                started,
                ZoneOffset.UTC,
            )
            val deadline = started.plus(duration)
            val active = requireNotNull(store.live.getActiveRuntime())
            val facts = store.durableFacts()
            LifeTracingRuntimeGraph.from(app).coordinator.onRuntimeStateChanged()
            val countdown = manager.expectActions(2)
            assertTrue(countdown.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
            assertTrue(countdown.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
            assertEquals(deadline.toEpochMilli(), countdown.`when`)
            val over = display.liveNotification(active, deadline.plusSeconds(5))
            assertFalse(over.countDown)
            assertEquals(deadline, over.chronometerAt)
            assertEquals(display.getString(R.string.runtime_overtime), over.detail)
            assertEquals(facts, store.durableFacts())
        }

    @Test
    fun waitingOffersOnlyPreviousAndIgnoresCompletionFromBeforeTheWait() =
        withNotifications { _, store, manager ->
            val original = store.startTwoSteps(SequenceTemplateSettings(autoAdvance = false))
            val coordinator = LifeTracingRuntimeGraph.from(app).coordinator
            coordinator.onRuntimeStateChanged()
            val first = manager.expectActions(1)
            val next = first.actions.single().actionIntent
            next.deliver()
            awaitRuntimeSystemState("waiting for manual transition") {
                manager
                    .current()
                    ?.actions
                    ?.singleOrNull()
                    ?.title == display.getString(R.string.runtime_previous)
            }
            val waiting = manager.expectActions(1)
            assertFalse(waiting.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
            assertTrue(
                waiting.extras
                    .getString(
                        Notification.EXTRA_TEXT,
                    ).orEmpty()
                    .contains(display.getString(R.string.daily_waiting)),
            )
            assertEquals(ActiveSessionState.WAITING_NEXT, store.live.getActiveSession()?.state)
            val facts = store.durableFacts()
            next.deliver()
            assertEquals(facts, store.durableFacts())
            waiting.actions
                .single()
                .actionIntent
                .deliver()
            val restored = store.live.getActiveRuntime() as ActiveSequenceRuntime
            assertEquals(original.execution.currentOccurrenceId, restored.execution.currentOccurrenceId)
            assertEquals(original.currentChild?.id, restored.currentChild?.id)
            assertEquals(ActiveSessionState.RUNNING, restored.session.state)
            val resumed = store.durableFacts()
            next.deliver()
            waiting.actions
                .single()
                .actionIntent
                .deliver()
            assertEquals(resumed, store.durableFacts())
        }

    @Test
    fun transitionCountdownFreezesOnPauseAndNeverOffersCompletionForAFutureStep() =
        withNotifications { _, store, manager ->
            val transition = Duration.ofMinutes(2)
            val original = store.startTwoSteps(SequenceTemplateSettings(beforeEachStepCountdown = transition))
            val first = requireNotNull(original.execution.currentOccurrenceId)
            val changeAt = started.plusSeconds(3)
            store.live.completeCurrentSequenceStep(first, changeAt)
            val coordinator = LifeTracingRuntimeGraph.from(app).coordinator
            coordinator.onRuntimeStateChanged()
            val running = manager.expectActions(1)
            assertEquals(display.getString(R.string.runtime_previous), running.actions.single().title)
            assertTrue(running.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
            assertEquals(changeAt.plus(transition).toEpochMilli(), running.`when`)
            store.live.pauseActiveSequence(original.execution.id, changeAt.plusSeconds(10))
            coordinator.onRuntimeStateChanged()
            awaitRuntimeSystemState("frozen transition") {
                manager.current()?.extras?.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) == false
            }
            val frozen = manager.expectActions(1)
            val detail = frozen.extras.getString(Notification.EXTRA_TEXT).orEmpty()
            assertTrue(detail.contains(display.getString(R.string.daily_pause)))
            assertTrue(detail.contains(display.resources.durationLabel(transition.minusSeconds(10))))
            assertNull((store.live.getActiveRuntime() as ActiveSequenceRuntime).currentChild)
        }

    private fun withNotifications(
        verify: suspend (ManifestRuntimeEnvironment, RuntimeRecoveryStore, NotificationManager) -> Unit,
    ) = runBlocking {
        app.withDisposableRuntime { runtime ->
            RuntimeRecoveryStore(app, runtime.name).use { store ->
                withRuntimeNotificationsEnabled(app) { _, manager ->
                    verify(runtime, store, manager)
                }
            }
        }
    }

    private fun RuntimeRecoveryStore.walk() =
        authoring.createActivityTemplate(
            ActivityTemplateDraft("Walk", null, TimeTrackingMode.STOPWATCH, null),
            createdAt = started,
        )

    private fun RuntimeRecoveryStore.startTwoSteps(
        settings: SequenceTemplateSettings = SequenceTemplateSettings(),
    ): com.alexandr5476.lifetracing.domain.SequenceRuntimeState {
        val walk = walk()
        val nodes =
            (0..1).map { position ->
                SequenceNodeDraft.Step(
                    ActivityStepDraft(
                        DraftIdentity.New("step-" + position),
                        position,
                        StepActivityDraft.FromTemplate(walk.id),
                    ),
                )
            }
        val template =
            authoring.createSequenceTemplate(
                SequenceTemplateDraft("Morning", null, settings = settings, nodes = nodes),
                createdAt = started,
            )
        return library.startSequenceFromTemplate(template.id, started, started, ZoneOffset.UTC, template.revision)
    }

    private fun PendingIntent.deliver() {
        sentBroadcastIntent(this, suppressManifestReceiver = false)
    }

    private fun NotificationManager.current(): Notification? =
        activeNotifications
            .singleOrNull {
                it.id == AndroidRuntimeNotificationPublisher.NOTIFICATION_ID &&
                    it.tag == null
            }?.notification

    private fun NotificationManager.expectActions(count: Int): Notification {
        awaitRuntimeSystemState("active notification") { current() != null }
        assertNotNull("A live notification needs commands", requireNotNull(current()).actions)
        awaitRuntimeSystemState("$count actions for the current step") { current()?.actions?.size == count }
        return requireNotNull(current())
    }
}
