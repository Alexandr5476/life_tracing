package com.alexandr5476.lifetracing.daily

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.alexandr5476.lifetracing.LifeTracingRuntimeGraph
import com.alexandr5476.lifetracing.MainActivity
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.data.persistence.RuntimeRecoveryStore
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DailyQuery
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.runtime.RuntimeIsolationApplication
import com.alexandr5476.lifetracing.ui.label
import com.alexandr5476.lifetracing.ui.revealInViewport
import com.alexandr5476.lifetracing.ui.showHistoryDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class GroupRecreationTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<RuntimeIsolationApplication>()
    private val time = Instant.parse("2026-04-07T09:00:00Z")
    private val query = DailyQuery(LocalDate.parse("2026-04-07"), time.plusSeconds(600), 10, ZoneOffset.UTC)
    private val field get() = compose.onNode(hasSetTextAction() and hasText("Transport"))

    @Test
    fun chosenActivityAndInitialFactsSurviveRecreationBeforeOneAtomicConfirmation() =
        runBlocking {
            app.withDisposableRuntime { runtime ->
                RuntimeRecoveryStore(app, runtime.name).use { store ->
                    val ids = seed(store)
                    val draft = ActivityTemplateDraft("Journey", null, TimeTrackingMode.NO_LIVE_TRACKING, null)
                    val text = ActivityFieldDraft(DraftIdentity.New("text"), 0, "Transport", CustomFieldType.TEXT)
                    val group =
                        store.authoring.createActivityTemplate(
                            draft.copy(fields = listOf(text)),
                            createdAt = time,
                        )
                    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                        showDay()
                        choose(ids, group.id.value)
                        scenario.comment().performTextInput("Across town")
                        field.revealInViewport().performTextInput("Train")
                        scenario.recreate()
                        compose.onNodeWithTag("group-confirm").assertIsDisplayed()
                        field.assertTextContains("Train")
                        scenario.comment().assertTextContains("Across town")
                        assertEquals(2L to 0L, store.executionCounts())
                        compose.onNodeWithTag("group-confirm").assertIsEnabled().performClick()
                        compose.waitUntil(5_000) {
                            compose.onAllNodesWithTag("group-merge").fetchSemanticsNodes().isEmpty() &&
                                compose.onAllNodesWithText("Journey").fetchSemanticsNodes().isNotEmpty()
                        }
                        compose.onNodeWithText("Across town").revealInViewport().assertIsDisplayed()
                    }
                }
                RuntimeRecoveryStore(app, runtime.name).use { reopened ->
                    assertEquals(3L to 0L, reopened.executionCounts())
                    val roots =
                        reopened.daily
                            .getDaily(
                                query,
                            ).completedHistory
                            .filterIsInstance<CompletedActivityHistoryRoot>()
                    assertEquals(2, roots.size)
                    val id = ActivityExecutionId(requireNotNull(roots.map { it.group }.distinct().single()).id)
                    val facts = requireNotNull(reopened.preview.groupDetails(id))
                    assertEquals("Journey", facts.snapshot.name)
                    assertEquals("Across town", facts.snapshot.shortComment)
                    assertEquals("Train", (facts.execution.values.single() as TextExecutionValue).value)
                    assertNull(reopened.live.getActiveSession())
                }
            }
        }

    @Test
    fun editingAnExpandedGroupSurvivesRecreationAndCancelLeavesStoredFactsUntouched() =
        runBlocking {
            app.withDisposableRuntime { runtime ->
                RuntimeRecoveryStore(app, runtime.name).use { store ->
                    val id = store.preview.group("Transfer", seed(store), query.selectedDate)
                    val before = store.preview.groupDetails(id)
                    assertNotNull(before)
                    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                        showDay()
                        scenario.openGroup()
                        val note = compose.onNodeWithTag("history-correction-comment")
                        note.revealInViewport().performTextReplacement("Not yet saved")
                        scenario.recreate()
                        note.assertTextContains("Not yet saved")
                        compose.onNodeWithTag("history-correction-cancel").assertIsEnabled().performClick()
                        compose.onNodeWithTag("history-correction-save").assertDoesNotExist()
                        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                        scenario.awaitExpandedGroup()
                        assertEquals(before, store.preview.groupDetails(id))
                        assertEquals(3L to 0L, store.executionCounts())
                    }
                }
            }
        }

    @Test
    fun replacingTheGroupActivityKeepsTheSameExpandedMembersAndReadOnlyInterval() =
        runBlocking {
            app.withDisposableRuntime { runtime ->
                RuntimeRecoveryStore(app, runtime.name).use { store ->
                    val members = seed(store)
                    val id = store.preview.group("Transfer", members, query.selectedDate)
                    val original = requireNotNull(store.preview.groupDetails(id))
                    val walk = requireNotNull(store.activityCommands.getHistory(members.first())).snapshot
                    val target = requireNotNull(walk.sourceTemplateId)
                    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                        showDay()
                        scenario.openGroup()
                        compose.onNodeWithTag("history-correction-started").assertDoesNotExist()
                        compose.onNodeWithTag("history-correction-completed").assertDoesNotExist()
                        compose.onNodeWithTag("history-delete").assertDoesNotExist()
                        compose.onNodeWithTag("history-correction-save").assertDoesNotExist()
                        compose.onNodeWithTag("history-replace").performClick()
                        val tag = "history-replacement-choice-" + target.value
                        compose.waitUntil(5_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
                        compose.onNodeWithTag(tag).revealInViewport().performClick()
                        compose.waitUntil(5_000) {
                            compose.onAllNodesWithTag("history-correction-save").fetchSemanticsNodes().isNotEmpty()
                        }
                        val note = compose.onNodeWithTag("history-correction-comment")
                        note.revealInViewport().performTextReplacement("Same route")
                        scenario.recreate()
                        note.assertTextContains("Same route")
                        assertEquals(original, store.preview.groupDetails(id))
                        compose.onNodeWithTag("history-correction-save").assertIsEnabled().performClick()
                        compose.waitUntil(5_000) {
                            compose.onAllNodesWithTag("history-replace").fetchSemanticsNodes().isNotEmpty() &&
                                compose.onAllNodesWithTag("history-correction-save").fetchSemanticsNodes().isEmpty()
                        }
                        compose.onNodeWithTag("history-heading").assertTextContains("Walk")
                        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                        scenario.awaitExpandedGroup()
                        members.forEach {
                            compose
                                .onNodeWithTag(
                                    "daily-history-activity-" + it.value,
                                ).revealInViewport()
                                .assertIsDisplayed()
                        }
                    }
                    val saved = requireNotNull(store.preview.groupDetails(id))
                    assertEquals(original.execution.startedAt, saved.execution.startedAt)
                    assertEquals(original.execution.completedAt, saved.execution.completedAt)
                    assertEquals("Same route", saved.snapshot.shortComment)
                    assertEquals(target, saved.snapshot.sourceTemplateId)
                    assertEquals(3L to 0L, store.executionCounts())
                    assertNull(store.live.getActiveSession())
                }
            }
        }

    private fun ActivityScenario<MainActivity>.comment() =
        compose.onNode(hasSetTextAction() and hasText(label(R.string.live_comment)))

    private fun ActivityScenario<MainActivity>.openGroup() {
        compose.onNodeWithText("Transfer").revealInViewport().performClick()
        compose.onNodeWithText(label(R.string.group_edit_activity)).revealInViewport().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("history-replace").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun ActivityScenario<MainActivity>.awaitExpandedGroup() {
        val edit = label(R.string.group_edit_activity)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(edit).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(edit).revealInViewport().assertIsDisplayed()
    }

    private fun showDay() {
        compose.showHistoryDate(LifeTracingRuntimeGraph.from(app).dailyController, query.selectedDate)
    }

    private fun seed(store: RuntimeRecoveryStore): List<ActivityExecutionId> {
        val draft = ActivityTemplateDraft("Walk", null, TimeTrackingMode.NO_LIVE_TRACKING, null)
        val walk = store.authoring.createActivityTemplate(draft, createdAt = time)
        return listOf(2L, 1L).map {
            val at = time.plusSeconds(it)
            store.library.completeNoLiveActivityFromTemplate(walk.id, at, at, ZoneOffset.UTC).id
        }
    }

    private fun choose(
        ids: List<ActivityExecutionId>,
        template: String,
    ) {
        fun row(id: ActivityExecutionId) =
            compose.onNodeWithTag("daily-history-activity-" + id.value).revealInViewport()
        row(ids.first()).performSemanticsAction(SemanticsActions.OnLongClick)
        row(ids.last()).performClick()
        compose.onNodeWithTag("group-merge").performClick()
        compose.onNodeWithTag("history-replacement-search").performTextInput("Jour")
        val choice = "history-replacement-choice-" + template
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(choice).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(choice).revealInViewport().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("group-confirm").fetchSemanticsNodes().isNotEmpty() }
    }
}
