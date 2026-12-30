package com.alexandr5476.lifetracing.editor

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.data.persistence.RuntimeRecoveryStore
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

class HistoricalFieldChoiceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun cancelThenFillZeroAndLeaveTextMissingSurvivesReopen() {
        val name = "history-choice-" + UUID.randomUUID() + ".db"
        val context = compose.activity.applicationContext
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val id =
                RuntimeRecoveryStore(context, name).use { store ->
                    val now = Instant.parse("2026-05-15T12:00:00Z")
                    val activity =
                        store.authoring.createActivityTemplate(
                            ActivityTemplateDraft("Walk", null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                            createdAt = now,
                        )
                    val fact =
                        store.library.completeNoLiveActivityFromTemplate(
                            activity.id,
                            now.plusSeconds(5),
                            now.plusSeconds(6),
                            ZoneOffset.UTC,
                            expectedRevision = activity.revision,
                        )
                    val editor =
                        ActivityTemplateEditorController(
                            scope,
                            ActivityTemplateEditorTarget.Existing(activity.id),
                            store.authoring::getActivityTemplate,
                            store.authoring::createActivityTemplate,
                            store.authoring::saveActivityTemplate,
                            { now.plusSeconds(10) },
                        )
                    try {
                        compose.setEditorContent { LifeTracingTheme { ActivityTemplateEditorRoute(editor) {} } }
                        compose.waitUntil(5_000) { editor.state.value.load is ActivityTemplateEditorLoad.Ready }
                        compose.runOnIdle {
                            editor.updateDraft { draft ->
                                draft.copy(
                                    name = "Walking",
                                    fields =
                                        listOf(
                                            ActivityFieldDraft(
                                                DraftIdentity.New("zero"),
                                                0,
                                                "Distance",
                                                CustomFieldType.NUMBER,
                                                "m",
                                                0,
                                                0,
                                            ),
                                            ActivityFieldDraft(
                                                DraftIdentity.New("text"),
                                                1,
                                                "Note",
                                                CustomFieldType.TEXT,
                                                defaultText = "Test",
                                            ),
                                        ),
                                )
                            }
                        }
                        review(editor)
                        chooseZero()
                        dialogButton(R.string.creation_save).assertIsNotEnabled()
                        dialogButton(R.string.launcher_cancel).performClick()
                        compose.waitUntil(5_000) { editor.state.value.historyReview == null }
                        assertEquals(activity, store.authoring.getActivityTemplate(activity.id))
                        assertTrue(requireNotNull(store.history.getActivityDetail(fact.id)).fields.isEmpty())
                        review(editor)
                        chooseZero()
                        choice(
                            "Note",
                            compose.activity.getString(R.string.history_field_empty),
                        ).performScrollTo().performClick()
                        dialogButton(R.string.creation_save).performClick()
                        compose.waitUntil(5_000) { editor.state.value.save is ActivityTemplateEditorSave.Committed }
                    } finally {
                        editor.close()
                    }
                    fact.id
                }
            RuntimeRecoveryStore(context, name).use { store ->
                val detail = requireNotNull(store.history.getActivityDetail(id))
                assertEquals("Walking", detail.root.title)
                assertEquals(
                    mapOf(
                        "Distance" to ActivityHistoryActualValue.Number(0),
                        "Note" to ActivityHistoryActualValue.Missing,
                    ),
                    detail.fields.associate { it.name to it.actualValue },
                )
            }
        } finally {
            scope.cancel()
            context.deleteDatabase(name)
        }
    }

    private fun review(editor: ActivityTemplateEditorController) {
        compose.onNodeWithTag("activity-editor-save").performScrollTo().performClick()
        compose.waitUntil(5_000) { editor.state.value.historyReview != null }
        dialogButton(R.string.creation_save).assertIsNotEnabled()
        compose.onNode(hasText("Walk") and hasAnyAncestor(isDialog())).assertExists()
        val scope = compose.activity.getString(R.string.history_field_scope, 1)
        compose.onNode(hasText(scope) and hasAnyAncestor(isDialog())).assertExists()
    }

    private fun chooseZero() {
        val fill = compose.activity.getString(R.string.history_field_fill, "0 m")
        choice("Distance", fill).performScrollTo().performClick().assertIsSelected()
        compose
            .onNodeWithContentDescription(
                compose.activity.getString(R.string.history_field_choice, "Distance", fill),
                useUnmergedTree = true,
            ).assertIsSelected()
    }

    private fun choice(
        field: String,
        label: String,
    ) = compose.onNodeWithContentDescription(
        compose.activity.getString(R.string.history_field_choice, field, label),
    )

    private fun dialogButton(label: Int) =
        compose.onNode(hasText(compose.activity.getString(label)) and hasAnyAncestor(isDialog()))
}
