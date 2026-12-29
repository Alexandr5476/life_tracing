package com.alexandr5476.lifetracing.daily

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.data.persistence.RuntimeRecoveryStore
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DailyQuery
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class GroupSelectionPersistenceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val keyboard = KeyboardInputFixture(compose)

    @Test
    fun restoredSelectionAndDisclosureBelongOnlyToTheOriginalDay() {
        val restoration = StateRestorationTester(compose)
        var day = query.selectedDate
        lateinit var groups: DayGroups
        restoration.setContent { groups = rememberDayGroups(day) }
        compose.runOnIdle {
            groups.selectedIds = arrayListOf("first", "next")
            groups.openIds = arrayListOf("outer")
            groups.pendingId = "inner"
        }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertEquals(listOf("first", "next"), groups.selectedIds)
            assertEquals(listOf("outer"), groups.openIds)
            assertEquals("inner", groups.pendingId)
            day = day.plusDays(1)
        }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertFalse(groups.selecting)
            assertTrue(groups.openIds.isEmpty())
            assertNull(groups.pendingId)
        }
    }

    @Test
    fun creatingAGroupRejectsAnUnnamedDraftAndCancellationDoesNotPersistTheChoice() {
        val context = compose.activity.applicationContext
        val day = query.selectedDate
        val name = "group-create-" + UUID.randomUUID() + ".db"
        try {
            RuntimeRecoveryStore(context, name).use { store ->
                val draft = ActivityTemplateDraft("Walk", null, TimeTrackingMode.NO_LIVE_TRACKING, null)
                val source = store.authoring.createActivityTemplate(draft, createdAt = time)
                for (instant in listOf(time, time.plusSeconds(5))) {
                    store.library.completeNoLiveActivityFromTemplate(source.id, instant, instant, ZoneOffset.UTC)
                }
                val members =
                    store.daily
                        .getDaily(
                            query,
                        ).completedHistory
                        .filterIsInstance<CompletedActivityHistoryRoot>()
                val before = store.durableFacts()
                compose.setContent {
                    CompositionLocalProvider(
                        LocalGroupRepository provides store.preview,
                        LocalDayGroups provides rememberDayGroups(day),
                    ) {
                        LifeTracingTheme {
                            GroupSelection(GroupProposal(members, null), day, {}, { error("Unexpected commit") })
                        }
                    }
                }
                compose.onNodeWithTag("group-merge").performClick()
                compose.onNodeWithText(compose.activity.getString(R.string.group_create_activity)).performClick()
                val done = compose.onNodeWithText(compose.activity.getString(R.string.activity_editor_done))
                done.assertIsDisplayed().assertIsNotEnabled()
                val field = compose.onNodeWithTag("activity-editor-name")
                field.performTextInput("Weekend")
                done.assertIsEnabled().performClick()
                val confirm = compose.onNodeWithTag("group-confirm").assertIsEnabled()
                val oldMerge =
                    confirm
                        .fetchSemanticsNode()
                        .config[SemanticsActions.OnClick]
                        .action!!
                keyboard.enter(confirm)
                keyboard.dismissDialogWithBack(confirm)
                compose.onNodeWithTag("activity-editor-name").assertTextContains("Weekend")
                compose.onNodeWithText(compose.activity.getString(R.string.group_reselect)).performClick()
                compose
                    .onNode(
                        hasText(compose.activity.getString(R.string.manual_history_cancel)) and
                            hasAnyAncestor(isDialog()),
                    ).performClick()
                compose.onNode(isDialog()).assertDoesNotExist()
                compose.runOnIdle { oldMerge() }
                assertEquals(before, store.durableFacts())
                assertEquals(
                    LibraryTemplateId.Activity(source.id),
                    store.library
                        .getAll()
                        .single()
                        .id,
                )
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun collapsedSelectionSpansPagesAndSurvivesReloadBeforeOneConfirmation() {
        val context = compose.activity.applicationContext
        val name = "group-selection-" + UUID.randomUUID() + ".db"
        try {
            RuntimeRecoveryStore(context, name).use { exerciseSelection(it) }
            RuntimeRecoveryStore(context, name).use { store ->
                val roots =
                    store.daily
                        .getDaily(
                            query,
                        ).completedHistory
                        .filterIsInstance<CompletedActivityHistoryRoot>()
                val group = requireNotNull(roots.first().group)
                assertEquals(3, group.memberCount)
                assertEquals("Journey", group.name)
                assertEquals("On foot", group.shortComment)
                assertTrue(roots.all { it.group == group && it.shortComment == null })
                assertEquals(2, roots.count { it.nestedGroups.singleOrNull()?.name == "Transfer" })
                val facts = requireNotNull(store.preview.groupDetails(ActivityExecutionId(group.id)))
                assertEquals("Train", (facts.execution.values.single() as TextExecutionValue).value)
                assertNull(store.live.getActiveSession())
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private val time = Instant.parse("2026-06-06T12:00:00Z")
    private val query = DailyQuery(LocalDate.parse("2026-06-06"), time.plusSeconds(600), 10, ZoneOffset.UTC)

    private fun exerciseSelection(store: RuntimeRecoveryStore) {
        val draft = ActivityTemplateDraft("Walk", null, TimeTrackingMode.NO_LIVE_TRACKING, null)
        val walk = store.authoring.createActivityTemplate(draft, createdAt = time)
        val journey =
            store.authoring.createActivityTemplate(
                draft.copy(
                    name = "Journey",
                    fields =
                        listOf(
                            ActivityFieldDraft(DraftIdentity.New("text"), 0, "Transport", CustomFieldType.TEXT),
                        ),
                ),
                createdAt = time,
            )
        val ids =
            (1L..3L).map {
                val instant = time.plusSeconds(it)
                store.library.completeNoLiveActivityFromTemplate(walk.id, instant, instant, ZoneOffset.UTC).id
            }
        store.preview.group("Transfer", ids.takeLast(2).reversed(), query.selectedDate)
        val full = DailyLoadState.Content(store.daily.getDaily(query))
        val initial = DailyLoadState.Content(store.daily.getDaily(query.copy(completedHistoryLimit = 1)))
        val load = mutableStateOf<DailyLoadState>(initial)
        val saved = AtomicBoolean(false)
        val visible = mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalGroupRepository provides store.preview) {
                LifeTracingTheme {
                    if (visible.value) {
                        DailyScreen(
                            DailyPresentationState(
                                query.selectedDate,
                                DailyDateRelation.PAST,
                                load.value,
                                mayHaveMoreHistory =
                                    load.value == initial,
                            ),
                            { action ->
                                when (action) {
                                    is DailyAction.MoreHistory -> {
                                        assertEquals(1, action.minimum)
                                        load.value = full
                                    }
                                    DailyAction.HistoryChanged -> saved.set(true)
                                    else -> error("Unexpected action " + action)
                                }
                            },
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("group-merge").assertDoesNotExist()
        compose.onNodeWithText("Transfer").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitUntil(5_000) { load.value == full }
        compose.onNodeWithTag("group-merge").assertIsNotEnabled()
        compose.onNodeWithText("Transfer").assertIsSelected()
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.record_group_more)).performClick()
        compose.onNodeWithText("Transfer").assertIsSelected()
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.record_group_less)).performClick()
        compose.onNodeWithText("Walk").performClick()
        compose.onNodeWithTag("group-merge").assertIsEnabled()
        compose.runOnIdle { load.value = DailyLoadState.Loading }
        compose.runOnIdle { load.value = full }
        compose.onNodeWithTag("group-merge").assertIsDisplayed().performClick()
        compose.onNodeWithTag("history-replacement-search").performTextInput("Jour")
        val choice = "history-replacement-choice-" + journey.id.value
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(choice).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(choice).performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("group-confirm").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(compose.activity.getString(R.string.live_comment)).performTextInput("On foot")
        compose.onNodeWithText("Transport").performScrollTo().performTextInput("Train")
        compose.runOnIdle { load.value = DailyLoadState.Loading }
        compose.onNodeWithTag("group-confirm").assertIsNotEnabled()
        compose.runOnIdle { load.value = full }
        compose.onNodeWithText("Transport").assertTextContains("Train")
        compose.onNodeWithText(compose.activity.getString(R.string.live_comment)).assertTextContains("On foot")
        compose.onNodeWithTag("group-confirm").performClick()
        compose.waitUntil(5_000) { saved.get() }
        compose.runOnIdle { visible.value = false }
        compose.waitForIdle()
    }
}
