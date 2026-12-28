@file:Suppress("LongMethod", "MagicNumber", "TooManyFunctions", "LargeClass", "MaxLineLength")

@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package com.alexandr5476.lifetracing.history

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityExecutionPause
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityExecutionStatus
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryConfiguredValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryField
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.NoLiveTimeAccounting
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.PlanEntryId
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceHistoryChildActivity
import com.alexandr5476.lifetracing.domain.SequenceHistoryChildMutationFacts
import com.alexandr5476.lifetracing.domain.SequenceHistoryDetail
import com.alexandr5476.lifetracing.domain.SequenceHistoryOccurrence
import com.alexandr5476.lifetracing.domain.SequenceHistoryOccurrenceActivity
import com.alexandr5476.lifetracing.domain.SequenceHistoryStructuralRemovalMode
import com.alexandr5476.lifetracing.domain.SequenceInterval
import com.alexandr5476.lifetracing.domain.SequenceIntervalId
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotNodeId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotSettings
import com.alexandr5476.lifetracing.domain.SequenceTimelineEdit
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.TimelineSpan
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.onFocusTargetAttachmentChanged
import com.alexandr5476.lifetracing.ui.exactHistoricalTimestamp
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class SequenceHistoryPresentationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun longTitleDoesNotPushTimelineOutOfTheViewport() {
        val density = Density(2f, 2f)
        val name = "Прогулка по набережной между мостом и центральным парком ".repeat(4).trim()
        val base = detail()
        val load = HistoryDetailLoad.Content(base.copy(root = base.root.copy(title = name), intervals = emptyList()))
        val state = SequenceHistoryMutationState(load = load)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides density) {
                TestTheme {
                    Box(Modifier.size(320.dp, 520.dp)) {
                        SequenceHistoryDetailSurface(state, {}, {}, load, {}, true, true) {}
                    }
                }
            }
        }
        compose.onNodeWithTag("history-heading").assertIsDisplayed().assertTextContains(name)
        val list = compose.onNodeWithTag("sequence-history-detail-list").assertIsDisplayed()
        list.performScrollToKey("occurrence:o0")
        val row = compose.onNodeWithTag("history-occurrence-o0").assertIsDisplayed().fetchSemanticsNode()
        val readableTargetHeight = with(density) { 48.dp.toPx() }
        assertTrue(
            "Title leaves only ${row.boundsInRoot.height}px of the target",
            row.boundsInRoot.height >= readableTargetHeight,
        )
    }

    @Test
    fun compactRowsOpenSeparateDraftsAndOnlySequenceSaveWrites() {
        val first = occurrence(0)
        val second = occurrence(1).copy(enteredAt = end, completedAt = end.plusSeconds(30))
        val detail = detail(listOf(second, first)).copy(intervals = emptyList())
        val draft = mutableStateOf(SequenceTimelineEdit())
        var submitted: SequenceTimelineEdit? = null
        compose.setContent {
            TestTheme {
                CompositionLocalProvider(
                    LocalTimelineActions provides
                        TimelineActions(
                            { _, edit -> draft.value = edit },
                            { submitted = draft.value },
                        ),
                ) { SequenceDetail(detail, edit = draft.value) }
            }
        }
        val earlier = compose.onNodeWithTag("history-occurrence-o0")
        val later = compose.onNodeWithTag("history-occurrence-o1")
        assertTrue(earlier.fetchSemanticsNode().positionInRoot.y < later.fetchSemanticsNode().positionInRoot.y)
        earlier.performClick()
        compose.onNodeWithTag("timeline-comment").performTextReplacement("First only")
        compose.onNodeWithTag("timeline-field-frozen-child-field").revealInViewport().performTextReplacement("12")
        compose.onNodeWithTag("timeline-apply").performClick()
        later.performClick()
        compose.onNodeWithTag("timeline-comment").assert(hasText("Frozen child"))
        compose.onNodeWithTag("timeline-end").performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.wheel_minute)).assertExists()
        androidx.test.espresso.Espresso
            .pressBack()
        compose.onNodeWithTag("timeline-apply").performClick()
        compose.runOnIdle { assertEquals(null, submitted) }
        compose.onNodeWithTag("timeline-save").performClick()
        compose.runOnIdle {
            assertEquals(mapOf(first.occurrenceId to "First only"), submitted!!.stepComments)
            assertEquals(
                listOf(NumberExecutionValue(activityField().id, 12_000)),
                submitted!!.stepValues[first.occurrenceId],
            )
            assertTrue(submitted!!.stepTimes.isEmpty())
        }
    }

    @Test
    fun fieldOnlyEditDoesNotSubmitTimingEvenAtSharedMillisecondBoundary() {
        val boundary = end.plusMillis(327)
        val first =
            occurrence(
                0,
            ).let { it.copy(completedAt = boundary, child = it.child!!.copy(completedAt = boundary)) }
        val second =
            occurrence(1).let {
                it.copy(
                    enteredAt = boundary,
                    completedAt = boundary.plusSeconds(30),
                    repeatIteration = 2,
                    child = it.child!!.copy(startedAt = boundary, completedAt = boundary.plusSeconds(30)),
                )
            }
        val detail = detail(listOf(first, second)).copy(intervals = emptyList())
        val draft = mutableStateOf(SequenceTimelineEdit())
        var submitted: SequenceTimelineEdit? = null
        compose.setContent {
            TestTheme {
                CompositionLocalProvider(
                    LocalTimelineActions provides
                        TimelineActions(
                            { _, edit -> draft.value = edit },
                            { submitted = draft.value },
                        ),
                ) { SequenceDetail(detail, edit = draft.value) }
            }
        }
        compose.onNodeWithTag("history-occurrence-o1").revealInViewport().performClick()
        compose.onNodeWithTag("timeline-field-frozen-child-field").revealInViewport().performTextReplacement("12")
        compose.onNodeWithTag("timeline-apply").performClick()
        compose.runOnIdle {
            assertEquals(
                SequenceTimelineEdit(
                    stepValues =
                        mapOf(
                            second.occurrenceId to listOf(NumberExecutionValue(activityField().id, 12_000)),
                        ),
                ),
                draft.value,
            )
        }
        compose.onNodeWithTag("timeline-save").performClick()
        compose.runOnIdle { assertEquals(draft.value, submitted) }
    }

    @Test
    fun editedPausePreviewsTheSameActiveDurationsInSummaryAndStep() {
        val original = occurrence(0)
        val finish = start.plusSeconds(120)
        val before = start.plusSeconds(30)
        val after = before.plusSeconds(20)
        val child = requireNotNull(original.child)
        val active = Duration.ofSeconds(100)
        val step =
            original.copy(
                completedAt = finish,
                child = child.copy(completedAt = finish, activeDuration = active),
                childMutationFacts =
                    SequenceHistoryChildMutationFacts(
                        child.executionId,
                        start,
                        finish,
                        listOf(ActivityExecutionPause(ActivityExecutionPauseId("p"), before, after)),
                    ),
            )
        val pause =
            SequenceInterval(SequenceIntervalId("pause"), SequenceIntervalKind.EXPLICIT_PAUSE, before, after, null)
        val source = detail(listOf(step))
        val history =
            source.copy(
                root =
                    source.root.copy(
                        completedAt = finish,
                        activeDuration = active,
                        pauseDuration = Duration.ofSeconds(20),
                        wallDuration = Duration.ofSeconds(120),
                    ),
                intervals =
                    listOf(
                        SequenceInterval(
                            SequenceIntervalId("a"),
                            SequenceIntervalKind.ACTIVE_STEP,
                            start,
                            before,
                            step.occurrenceId,
                        ),
                        pause,
                        SequenceInterval(
                            SequenceIntervalId("b"),
                            SequenceIntervalKind.ACTIVE_STEP,
                            after,
                            finish,
                            step.occurrenceId,
                        ),
                    ),
            )
        val edit = SequenceTimelineEdit(intervalTimes = mapOf(pause.id to TimelineSpan(before, after.plusSeconds(20))))
        compose.setContent { TestTheme { SequenceDetail(history, edit = edit) } }
        val minute = compose.activity.getString(R.string.record_minutes, 1)
        val seconds = compose.activity.getString(R.string.record_seconds, 20)
        compose.onNodeWithTag("history-occurrence-o0").assertTextContains("$minute $seconds")
        val duration =
            android.text.format.DateUtils
                .formatElapsedTime(80)
        compose.onNodeWithText(compose.activity.getString(R.string.history_active_duration, duration)).assertExists()
        compose.onNodeWithTag("history-occurrence-o0").performClick()
        compose
            .onNodeWithText(
                compose.activity.getString(R.string.history_actual_duration, duration),
            ).revealInViewport()
            .assertIsDisplayed()
    }

    @Test
    fun explicitPauseIsStagedInItsChosenGapAndSavedOnce() {
        val detail = detail().copy(intervals = emptyList())
        var writes = 0
        val draft = mutableStateOf(SequenceTimelineEdit())
        compose.setContent {
            TestTheme {
                CompositionLocalProvider(
                    LocalTimelineActions provides TimelineActions({ _, edit -> draft.value = edit }, { writes++ }),
                ) { SequenceDetail(detail, edit = draft.value) }
            }
        }
        compose.onNodeWithText(compose.activity.getString(R.string.timeline_add_pause)).performClick()

        fun choose(
            tag: String,
            value: String,
        ) {
            compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.SetText) {
                assertTrue(
                    it(
                        androidx.compose.ui.text
                            .AnnotatedString(value),
                    ),
                )
            }
        }
        choose("timeline-start", "2026-10-25T04:00")
        choose("timeline-end", "2026-10-25T04:05")
        compose.onNodeWithTag("timeline-apply").performClick()
        val pause = compose.runOnIdle { draft.value.addedPauses.single() }
        assertEquals(Instant.parse("2026-10-25T03:00:00Z"), pause.startedAt)
        assertEquals(Duration.ofMinutes(5), Duration.between(pause.startedAt, pause.endedAt))
        assertEquals(SequenceIntervalKind.EXPLICIT_PAUSE, pause.kind)
        assertEquals(0, writes)
        compose.onNodeWithTag("history-interval-${pause.id.value}").assertExists()
        compose.onNodeWithTag("timeline-save").performClick()
        compose.runOnIdle { assertEquals(1, writes) }
    }

    @Test
    fun unavailableCanonicalReadKeepsBackAndStatusReachable() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val controller =
            SequenceHistoryMutationController(
                scope,
                SequenceExecutionId("root"),
                { null },
                { _, _, _ -> },
                { _, _, _ -> },
                { _, _, _ -> },
            )
        try {
            compose.setContent {
                TestTheme {
                    SequenceHistoryDetailRoute(
                        SequenceHistoryMutationRouteSession(controller.executionId, controller),
                        {},
                        {},
                    )
                }
            }
            compose.waitUntil { controller.state.value.load is HistoryDetailLoad.Unavailable }
            compose.onNodeWithText(compose.activity.getString(R.string.history_unavailable)).assertExists()
            compose.onNodeWithTag("history-heading").assertIsDisplayed()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun loadingFailureRetryAndReplacementContentReadOncePerRequestedLoad() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val gate = CompletableDeferred<Unit>()
        var reads = 0
        val controller =
            SequenceHistoryMutationController(scope, SequenceExecutionId("root"), {
                reads++
                if (reads == 1) {
                    gate.await()
                    error("read failure")
                }
                detail()
            }, { _, _, _ -> }, { _, _, _ -> }, { _, _, _ -> })
        try {
            compose.setContent {
                TestTheme {
                    SequenceHistoryDetailRoute(
                        SequenceHistoryMutationRouteSession(controller.executionId, controller),
                        {},
                        {},
                    )
                }
            }
            compose.onNodeWithText(compose.activity.getString(R.string.history_detail_loading)).assertExists()
            compose.runOnIdle { gate.complete(Unit) }
            compose.waitUntil { controller.state.value.load is HistoryDetailLoad.Failure }
            compose.onNodeWithTag("history-retry").performClick()
            compose.waitUntil { controller.state.value.load is HistoryDetailLoad.Content }
            compose
                .onNodeWithText(
                    compose.activity.getString(R.string.sequence_history_execution_id, "root"),
                ).assertDoesNotExist()
            compose.runOnIdle { assertEquals(2, reads) }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun replacementNativeAttachmentObserverReceivesCurrentStateWithoutReattachment() {
        val observer = mutableStateOf(0)
        val showing = mutableStateOf(true)
        val events = listOf(mutableListOf<Boolean>(), mutableListOf<Boolean>())
        compose.setContent {
            val current = observer.value
            if (showing.value) {
                Box(Modifier.fillMaxSize().onFocusTargetAttachmentChanged { events[current] += it })
            }
        }
        compose.runOnIdle {
            assertEquals(listOf(true), events[0])
            assertTrue(events[1].isEmpty())
            observer.value = 1
        }
        compose.runOnIdle {
            assertEquals("Updating the callback must not detach the native node", listOf(true), events[0])
            assertEquals(listOf(true), events[1])
            showing.value = false
        }
        compose.runOnIdle { assertEquals(listOf(true, false), events[1]) }
    }

    @Composable
    private fun TestTheme(content: @Composable () -> Unit) {
        val focus = remember { HistoryFocus() }
        CompositionLocalProvider(LocalHistoryFocus provides focus) {
            LifeTracingAccessibleTargets { LifeTracingTheme(content = content) }
        }
    }

    @Test
    fun closeGapReviewExposesMovedIntervalOwnersAndExactEndpointsInBothLanguages() {
        val base = closeGapIntervalDetail()
        val destinationZone = ZoneId.of("Asia/Yekaterinburg")
        val selected =
            base.copy(
                occurrences = base.occurrences.map { it.copy(child = it.child?.copy(endZoneId = destinationZone)) },
            )
        val target = selected.occurrences.first()
        val unperformed = selected.occurrences.drop(2)
        val locale = mutableStateOf(Locale.US)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var writes = 0
        val controller =
            SequenceHistoryMutationController(
                scope,
                selected.root.executionId,
                { selected },
                { _, _, _ -> writes++ },
                { _, _, _ -> writes++ },
                { _, _, _ -> writes++ },
            )
        val session = SequenceHistoryMutationRouteSession(selected.root.executionId, controller)
        try {
            compose.setContent {
                val configuration = Configuration(LocalConfiguration.current).apply { setLocale(locale.value) }
                val context = LocalContext.current.createConfigurationContext(configuration)
                CompositionLocalProvider(LocalConfiguration provides configuration, LocalContext provides context) {
                    TestTheme { SequenceHistoryDetailRoute(session, {}, {}) }
                }
            }
            compose.waitUntil { controller.state.value.load is HistoryDetailLoad.Content }
            compose
                .onNodeWithTag(
                    "sequence-history-detail-list",
                ).performScrollToKey("occurrence:${target.occurrenceId.value}")
            compose.onNodeWithTag("history-occurrence-${target.occurrenceId.value}").performClick()
            compose
                .onNodeWithTag("sequence-history-remove-occurrence-${target.occurrenceId.value}")
                .revealInViewport()
                .performSemanticsAction(SemanticsActions.OnClick)
            compose
                .onNodeWithTag("sequence-structural-target")
                .assert(hasText("Asia/Tokyo", substring = true) and hasText("Asia/Yekaterinburg", substring = true))
            compose.onNodeWithTag("sequence-history-close-gap").performSemanticsAction(SemanticsActions.OnClick)
            compose.onNodeWithTag("sequence-structural-placements-list").performScrollToKey("choice:ownerless")
            compose
                .onNodeWithTag("sequence-history-ownerless-ownerless-translated")
                .revealInViewport()
                .performSemanticsAction(SemanticsActions.OnClick)

            val proposal = requireNotNull(controller.state.value.structuralProposal)
            val command = requireNotNull(proposal.command)
            val performed = selected.occurrences[1]
            assertEquals(SequenceHistoryStructuralRemovalMode.CLOSE_GAP, command.mode)
            assertEquals(performed.occurrenceId, command.occurrenceTimings.single().occurrenceId)
            assertEquals(performed.child?.executionId, command.childTimings.single().executionId)
            assertTrue(
                proposal.changes.none { change ->
                    change is SequenceHistoryPreviewChange.Timestamp &&
                        unperformed.any { owner ->
                            val key = timestampTargetKey(change.target)
                            key.startsWith("occurrence-${owner.occurrenceId.value}-") ||
                                key.startsWith("child-${owner.occurrenceId.value}-")
                        }
                },
            )
            val list = compose.onNodeWithTag("sequence-structural-review-list")
            val confirm = compose.onNodeWithTag("sequence-history-confirm-structural")
            val retainedConfirm = requireNotNull(confirm.fetchSemanticsNode().config[SemanticsActions.OnClick].action)

            val russian = Locale.forLanguageTag("ru")
            for (language in listOf(Locale.US, russian)) {
                compose.runOnIdle { locale.value = language }
                val configuration = Configuration(compose.activity.resources.configuration)
                configuration.setLocale(language)
                val context = compose.activity.createConfigurationContext(configuration)
                val key = "timestamp:child-${performed.occurrenceId.value}-completed"
                list.performScrollToKey(key)
                val ended = requireNotNull(performed.child?.completedAt)
                compose
                    .onNodeWithTag("sequence-structural-change-$key")
                    .assert(hasText(exactHistoricalTimestamp(ended, destinationZone), substring = true))
                    .assert(
                        hasText(exactHistoricalTimestamp(ended.minusSeconds(60), destinationZone), substring = true),
                    )
                for (interval in selected.intervals.drop(1)) {
                    val owner = selected.occurrences.firstOrNull { it.occurrenceId == interval.occurrenceId }
                    val ownerText =
                        if (owner == null) {
                            context.getString(R.string.sequence_history_ownerless)
                        } else {
                            val ownerId =
                                context.getString(
                                    R.string.history_occurrence,
                                    owner.runtimePosition + 1,
                                    owner.activity.title,
                                )
                            val status = context.getString(occurrenceStatusResource(owner.status))
                            val statusLabel = if (language == russian) "Статус владельца" else "Owner status"
                            "$ownerId. $statusLabel: $status"
                        }
                    val kind = context.getString(intervalKindResource(interval.kind))
                    val endpoints = listOf("started" to interval.startedAt, "ended" to requireNotNull(interval.endedAt))
                    for ((endpoint, before) in endpoints) {
                        val key = "timestamp:interval-${interval.id.value}-$endpoint"
                        list.performScrollToKey(key)
                        val row = compose.onNodeWithTag("sequence-structural-change-$key")
                        val label =
                            context.getString(
                                if (endpoint == "started") {
                                    R.string.sequence_history_interval_started
                                } else {
                                    R.string.sequence_history_interval_ended
                                },
                                exactHistoricalTimestamp(interval.startedAt, zone),
                            )
                        val expected =
                            context.getString(
                                R.string.sequence_timing_before_after,
                                "$label. $kind. $ownerText",
                                exactHistoricalTimestamp(before, zone),
                                exactHistoricalTimestamp(before.minusSeconds(60), zone),
                            )
                        row.assertIsDisplayed().assert(hasText(expected))
                    }
                }
            }
            compose.onNodeWithTag("sequence-structural-cancel").performSemanticsAction(SemanticsActions.OnClick)
            compose.runOnIdle {
                retainedConfirm()
                assertEquals(null, controller.state.value.structuralProposal)
                assertEquals(0, writes)
            }
        } finally {
            scope.cancel()
        }
    }

    private fun closeGapIntervalDetail(): SequenceHistoryDetail {
        fun timed(
            index: Int,
            startSeconds: Long,
            endSeconds: Long,
        ): SequenceHistoryOccurrence {
            val base = occurrence(index)
            val entered = start.plusSeconds(startSeconds)
            val completed = start.plusSeconds(endSeconds)
            return base.copy(
                enteredAt = entered,
                completedAt = completed,
                child =
                    requireNotNull(base.child).copy(
                        startedAt = entered,
                        completedAt = completed,
                        activeDuration = Duration.between(entered, completed),
                    ),
                childMutationFacts =
                    requireNotNull(base.childMutationFacts).copy(startedAt = entered, completedAt = completed),
            )
        }
        val target = timed(0, 10, 70)
        val performed = timed(1, 1_600, 1_660)
        val notStarted = occurrence(2, RuntimeOccurrenceStatus.NOT_STARTED)
        val skipped = occurrence(3, RuntimeOccurrenceStatus.SKIPPED)
        return detail(listOf(target, performed, notStarted, skipped)).copy(
            intervals =
                listOf(
                    SequenceInterval(
                        SequenceIntervalId("target"),
                        SequenceIntervalKind.ACTIVE_STEP,
                        requireNotNull(target.enteredAt),
                        target.completedAt,
                        target.occurrenceId,
                    ),
                    SequenceInterval(
                        SequenceIntervalId("active"),
                        SequenceIntervalKind.ACTIVE_STEP,
                        requireNotNull(performed.enteredAt),
                        performed.completedAt,
                        performed.occurrenceId,
                    ),
                    SequenceInterval(
                        SequenceIntervalId("not-started-countdown"),
                        SequenceIntervalKind.TRANSITION_COUNTDOWN,
                        start.plusSeconds(1_800),
                        start.plusSeconds(1_810),
                        notStarted.occurrenceId,
                    ),
                    SequenceInterval(
                        SequenceIntervalId("skipped-countdown"),
                        SequenceIntervalKind.TRANSITION_COUNTDOWN,
                        start.plusSeconds(1_820),
                        start.plusSeconds(1_830),
                        skipped.occurrenceId,
                    ),
                    SequenceInterval(
                        SequenceIntervalId("ownerless"),
                        SequenceIntervalKind.EXPLICIT_PAUSE,
                        start.plusSeconds(1_900),
                        start.plusSeconds(1_910),
                        null,
                    ),
                ),
        )
    }

    private fun activityField() =
        ActivityHistoryField(
            ActivitySnapshotFieldId("frozen-child-field"),
            "Same field",
            CustomFieldType.NUMBER,
            null,
            0,
            true,
            ActivityHistoryConfiguredValue.Number(2_000),
            ActivityHistoryActualValue.Number(7_000),
            emptyList(),
        )

    private fun occurrence(
        index: Int,
        status: RuntimeOccurrenceStatus = RuntimeOccurrenceStatus.COMPLETED,
    ): SequenceHistoryOccurrence {
        val id = SequenceOccurrenceId("o$index")
        val performed = status == RuntimeOccurrenceStatus.COMPLETED
        val childId = ActivityExecutionId("child-o$index")
        return SequenceHistoryOccurrence(
            id,
            index,
            ActivitySnapshotId("same-snapshot"),
            SequenceSnapshotNodeId("frozen-step"),
            SequenceSnapshotNodeId("frozen-repeat"),
            1,
            false,
            false,
            status,
            if (performed) start else null,
            if (performed) end else null,
            null,
            SequenceHistoryOccurrenceActivity(
                ActivitySnapshotId("same-snapshot"),
                "Same activity",
                "Frozen child",
                TimeTrackingMode.STOPWATCH,
                null,
                ActivityTemplateSettings(),
                null,
            ),
            if (performed) {
                SequenceHistoryChildActivity(
                    childId,
                    ActivityExecutionStatus.COMPLETED,
                    start,
                    end,
                    Duration.ofSeconds(30),
                    listOf(activityField()),
                    ZoneId.of("Asia/Tokyo"),
                    540,
                )
            } else {
                null
            },
            if (performed) SequenceHistoryChildMutationFacts(childId, start, end, emptyList()) else null,
        )
    }

    private fun detail(occurrences: List<SequenceHistoryOccurrence> = listOf(occurrence(0))) =
        SequenceHistoryDetail(
            CompletedSequenceHistoryRoot(
                SequenceExecutionId("root"),
                SequenceSnapshotId("frozen-root"),
                LocalDate.parse("2026-10-25"),
                end,
                start,
                SequenceExecutionStatus.COMPLETED,
                Duration.ofSeconds(30),
                Duration.ofMinutes(59).plusSeconds(30),
                Duration.ofHours(1),
                PlanEntryId("plan"),
                "Frozen root",
                "Frozen comment",
                zone,
                120,
            ),
            end,
            zone,
            SequenceSnapshotSettings(
                true,
                Duration.ZERO,
                Duration.ZERO,
                true,
                true,
                false,
                true,
                true,
                NoLiveTimeAccounting.ACTIVE,
            ),
            emptyList(),
            occurrences,
            SequenceIntervalKind.entries.mapIndexed {
                index,
                kind,
                ->
                SequenceInterval(SequenceIntervalId("i$index"), kind, start, end, null)
            },
        )

    private companion object {
        val zone: ZoneId = ZoneId.of("Europe/Berlin")
        val start: Instant = Instant.parse("2026-10-25T00:30:12.123Z")
        val end: Instant = Instant.parse("2026-10-25T01:30:12.124Z")
    }
}
