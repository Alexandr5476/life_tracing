package com.alexandr5476.lifetracing.history

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextReplacement
import com.alexandr5476.lifetracing.LifeTracingRuntimeGraph
import com.alexandr5476.lifetracing.data.persistence.SequenceHistoryCommandRepository
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.SequenceHistoryTimingCorrection
import com.alexandr5476.lifetracing.domain.SequenceTimelineEdit
import com.alexandr5476.lifetracing.domain.TimelineSpan
import com.alexandr5476.lifetracing.runtime.RuntimeIsolationApplication
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class SequenceHistoryRestoreTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun fieldEditAfterReloadCannotOverlapThePreviousRepeat() =
        runBlocking {
            val application = compose.activity.application as RuntimeIsolationApplication
            application.withDisposableRuntime { checkRestoredEditor() }
        }

    private fun checkRestoredEditor() {
        val fixture = createMeasuredRepeat(compose.activity)
        val id = fixture.id
        val before = fixture.read()
        val (first, second) = before.occurrences
        val target = second.occurrenceId
        val field = requireNotNull(second.child).fields.single()
        val controller = LifeTracingRuntimeGraph.from(compose.activity).createSequenceHistoryDetailController(id)
        val session = SequenceHistoryMutationRouteSession(id, controller)
        val visible = mutableStateOf(true)

        fun waitForRead() = compose.waitUntil(5_000) { controller.state.value.load is HistoryDetailLoad.Content }

        fun openSecond() {
            compose.onNodeWithTag("sequence-history-detail-list").performScrollToKey("occurrence:${target.value}")
            compose.onNodeWithTag("history-occurrence-${target.value}").performClick()
            compose.onNodeWithTag("timeline-apply").assertIsDisplayed()
        }
        try {
            compose.setContent {
                LifeTracingTheme {
                    val pages = rememberSaveableStateHolder()
                    if (visible.value) {
                        pages.SaveableStateProvider(id.value) { SequenceHistoryDetailRoute(session, {}, {}) }
                    }
                }
            }
            waitForRead()
            openSecond()
            compose.runOnIdle { visible.value = false }
            compose.onNodeWithTag("timeline-apply").assertDoesNotExist()

            // A separate correction moves both ends together inside the very same displayed second.
            val boundary = fixture.boundary.plusMillis(400)
            val end = requireNotNull(second.completedAt)
            val shift =
                mapOf(
                    first.occurrenceId to TimelineSpan(requireNotNull(first.enteredAt), boundary),
                    target to TimelineSpan(boundary, end),
                )
            SequenceHistoryCommandRepository.create(compose.activity).correctTiming(
                id,
                SequenceHistoryTimingCorrection(before.updatedAt, timeline = SequenceTimelineEdit(stepTimes = shift)),
                end.plusSeconds(1),
            )
            val latest = fixture.read()
            assertEquals(boundary, latest.occurrences.first().completedAt)
            assertEquals(boundary, latest.occurrences.last().enteredAt)
            compose.runOnIdle { controller.dispatch(SequenceHistoryMutationAction.Retry) }
            waitForRead()
            assertEquals(latest, (controller.state.value.load as HistoryDetailLoad.Content).value)
            compose.runOnIdle { visible.value = true }

            if (compose.onAllNodesWithTag("timeline-apply").fetchSemanticsNodes().isEmpty()) openSecond()
            compose.onNodeWithTag("timeline-field-${field.id.value}").revealInViewport().performTextReplacement("0")
            compose.onNodeWithTag("timeline-apply").performClick()
            val edit = compose.runOnIdle { controller.state.value.timelineEdit }
            assertEquals(latest, fixture.read())
            compose.onNodeWithTag("timeline-save").revealInViewport().performClick()
            compose.waitUntil(5_000) {
                val state = controller.state.value
                state.issue != null || (!state.isMutating && state.timelineEdit == SequenceTimelineEdit())
            }
            assertNull(controller.state.value.issue)
            // The loaded record itself shows the new value. Reading it must retire transient write status.
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).assertDoesNotExist()
            assertEquals(
                SequenceTimelineEdit(stepValues = mapOf(target to listOf(NumberExecutionValue(field.id, 0)))),
                edit,
            )
            val saved = fixture.read()
            val step = latest.occurrences.last()
            val child =
                requireNotNull(step.child).copy(
                    fields = listOf(field.copy(actualValue = ActivityHistoryActualValue.Number(0))),
                )
            assertEquals(
                latest.copy(
                    updatedAt = saved.updatedAt,
                    occurrences = listOf(latest.occurrences.first(), step.copy(child = child)),
                ),
                saved,
            )
            fixture.assertPlanUnchanged()
        } finally {
            controller.close()
        }
    }
}
