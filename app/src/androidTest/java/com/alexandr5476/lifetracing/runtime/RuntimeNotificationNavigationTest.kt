package com.alexandr5476.lifetracing.runtime

import android.app.LocaleManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.LocaleManagerCompat
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.alexandr5476.lifetracing.LifeTracingRuntimeGraph
import com.alexandr5476.lifetracing.MainActivity
import com.alexandr5476.lifetracing.NotificationVisits
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.awaitAppLocaleRecreation
import com.alexandr5476.lifetracing.data.persistence.RuntimeRecoveryStore
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.SequenceNodeDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.ui.appearance.AppLanguage
import com.alexandr5476.lifetracing.ui.appearance.AppLanguageController
import com.alexandr5476.lifetracing.ui.showHistoryDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

class RuntimeNotificationNavigationTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<RuntimeIsolationApplication>()

    @Test
    fun backgroundControlsAndNewLossUseTheLanguageSelectedInSettings() =
        runBlocking {
            app.withDisposableRuntime { runtime ->
                RuntimeRecoveryStore(app, runtime.name).use { store ->
                    val original =
                        AppLanguage.fromLanguageTag(
                            LocaleManagerCompat.getApplicationLocales(app).get(0)?.language,
                        )
                    val russianSystem = LocaleManagerCompat.getSystemLocales(app).get(0)?.language == "ru"
                    val selected = if (russianSystem) AppLanguage.ENGLISH else AppLanguage.RUSSIAN
                    withRuntimeNotificationsEnabled(app) { _, manager ->
                        try {
                            val (action, loss) = changeLanguage(selected)
                            runtime.discardGraph()
                            store.seed(sequence = false)
                            LifeTracingRuntimeGraph.from(app).coordinator.recoverAndSchedule()
                            awaitRuntimeSystemState("restored activity controls") {
                                manager.runtimeNotification()?.actions?.size == 2
                            }
                            val watch =
                                NotificationCompat.WearableExtender(
                                    requireNotNull(manager.runtimeNotification()),
                                )
                            val switch = watch.actions.last()
                            sentBroadcastIntent(requireNotNull(switch.actionIntent), suppressManifestReceiver = false)
                            val current = store.live.getActiveRuntime() as ActiveActivityRuntime
                            assertNull(current.snapshot.sourceTemplateId)
                            assertEquals(listOf(action, loss), listOf(switch.title.toString(), current.snapshot.name))
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                val other = if (russianSystem) AppLanguage.RUSSIAN else AppLanguage.ENGLISH
                                refreshWithoutOpeningAnActivity(manager, other, current, store)
                            }
                        } finally {
                            changeLanguage(original)
                        }
                    }
                }
            }
        }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun refreshWithoutOpeningAnActivity(
        manager: NotificationManager,
        language: AppLanguage,
        current: ActiveActivityRuntime,
        store: RuntimeRecoveryStore,
    ) {
        val locale = Locale.forLanguageTag(language.languageTag)
        val expected =
            app
                .createConfigurationContext(Configuration().apply { setLocale(locale) })
                .getString(R.string.runtime_switch)
        awaitRuntimeSystemState("temporary stopwatch visible in the original language") {
            manager
                .runtimeNotification()
                ?.actions
                ?.lastOrNull()
                ?.title
                ?.toString()
                ?.let { it != expected } == true &&
                manager
                    .runtimeNotification()
                    ?.extras
                    ?.getCharSequence(
                        android.app.Notification.EXTRA_TITLE,
                    )?.toString() ==
                current.snapshot.name
        }
        app.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList(locale)
        awaitRuntimeSystemState("localized phone and wearable controls while the Activity is closed") {
            val active = manager.runtimeNotification() ?: return@awaitRuntimeSystemState false
            active.actions
                ?.lastOrNull()
                ?.title
                ?.toString() == expected &&
                NotificationCompat
                    .WearableExtender(active)
                    .actions
                    .lastOrNull()
                    ?.title
                    ?.toString() == expected
        }
        val actual = store.live.getActiveRuntime() as ActiveActivityRuntime
        assertEquals(current.session, actual.session)
        assertEquals(current.execution, actual.execution)
        assertEquals(current.snapshot, actual.snapshot)
    }

    private fun changeLanguage(language: AppLanguage): Pair<String, String> =
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitAppLocaleRecreation(compose, scenario, language.languageTag) {
                scenario.onActivity { AppLanguageController.apply(language) }
            }
            awaitRuntimeSystemState("app locale saved for use outside an Activity") {
                LocaleManagerCompat.getApplicationLocales(app).toLanguageTags() == language.languageTag
            }
            lateinit var labels: Pair<String, String>
            scenario.onActivity {
                labels =
                    it.getString(R.string.runtime_switch) to it.getString(R.string.continuous_loss)
            }
            labels
        }

    @Test
    fun openingFromLibraryRevealsTodayOnceAndDoesNotReplayAfterRecreation() =
        withLiveNotification { scenario, open ->
            val controller = LifeTracingRuntimeGraph.from(app).dailyController
            compose.showHistoryDate(controller, LocalDate.now().minusDays(1))
            library()
            open.send()
            waitForTab("day")
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Walk").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Walk").assertIsDisplayed()
            assertEquals(LocalDate.now(), controller.state.value.selectedDate)
            library()
            scenario.recreate()
            waitForTab("library")
        }

    @Test
    fun repeatedBodyTapOpensOnlyOneExpandedSequenceAboveTheCurrentScreen() =
        withLiveNotification(sequence = true) { scenario, open ->
            library()
            open.send()
            compose.waitUntil(
                5_000,
            ) { compose.onAllNodesWithTag("expanded-heading").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("expanded-heading").assertIsDisplayed().assertTextContains("Morning")
            // A second tap reaches the Activity while the durable runtime read queues behind a command.
            val gate = LifeTracingRuntimeGraph.from(app).coordinator.mutationGate
            val visit = scenarioNotificationVisits(scenario)
            runBlocking {
                gate.admit().run {
                    open.send()
                    compose.waitUntil(5_000) { visit.pending != null }
                    compose.onNodeWithTag("expanded-heading").assertIsDisplayed()
                    scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                }
            }
            compose.waitUntil(5_000) { visit.pending == null }
            waitForTab("library")

            // Back can also win before the next composition observes the second onNewIntent.
            open.send()
            compose.waitUntil(
                5_000,
            ) { compose.onAllNodesWithTag("expanded-heading").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("expanded-heading").assertIsDisplayed()
            scenario.onActivity {
                visit.request()
                it.onBackPressedDispatcher.onBackPressed()
            }
            compose.waitUntil(5_000) { visit.pending == null }
            waitForTab("library")
        }

    @Test
    fun openingTheCurrentActivityKeepsAnUnfinishedLauncherSearch() =
        withLiveNotification { scenario, open ->
            waitForTab("day")
            compose.onNodeWithText(scenario.label(R.string.daily_start_activity)).performClick()
            compose.onNodeWithTag("launcher-search").performTextReplacement("Unfinished")
            open.send()
            val comment = scenario.label(R.string.live_comment)
            compose.waitUntil(5_000) { compose.onAllNodesWithText(comment).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(comment).assertIsDisplayed().performTextReplacement("Unsaved")
            scenario.recreate()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Unsaved").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(scenario.label(android.R.string.cancel)).performClick()
            compose.onNodeWithTag("launcher-search").assertTextContains("Unfinished")
        }

    @Test
    fun watchSwitchLeavesAnUnsubmittedOverlayDraftVisibleWithoutRebindingItToTheLoss() =
        runBlocking {
            app.withDisposableRuntime { runtime ->
                RuntimeRecoveryStore(app, runtime.name).use { store ->
                    val count =
                        ActivityFieldDraft(
                            DraftIdentity.New("count"),
                            0,
                            "Count",
                            CustomFieldType.NUMBER,
                            displayPrecision = 0,
                        )
                    store.seed(false, listOf(count))
                    val original = store.live.getActiveRuntime() as ActiveActivityRuntime
                    withRuntimeNotificationsEnabled(app) { _, manager ->
                        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                            waitForTab("day")
                            awaitRuntimeSystemState("activity posted") {
                                manager.runtimeNotification()?.contentIntent !=
                                    null
                            }
                            val notification =
                                manager.activeNotifications
                                    .single {
                                        it.id ==
                                            AndroidRuntimeNotificationPublisher.NOTIFICATION_ID
                                    }.notification
                            compose.onNodeWithText(scenario.label(R.string.daily_start_activity)).performClick()
                            compose.onNodeWithTag("launcher-search").performTextReplacement("Keep this query")
                            requireNotNull(notification.contentIntent).send()
                            val comment = scenario.label(R.string.live_comment)
                            compose.waitUntil(
                                5_000,
                            ) { compose.onAllNodesWithText(comment).fetchSemanticsNodes().isNotEmpty() }
                            compose.onNodeWithText(comment).performTextReplacement("Before the switch")
                            compose.onNodeWithText("Count").performScrollTo().performTextReplacement("0")
                            val done = scenario.label(R.string.activity_editor_done)
                            compose.onNodeWithText(done).assertIsEnabled()
                            sentBroadcastIntent(
                                requireNotNull(notification.actions.last().actionIntent),
                                suppressManifestReceiver = false,
                            )
                            awaitRuntimeSystemState("switch committed") {
                                (store.live.getActiveRuntime() as? ActiveActivityRuntime)?.execution?.id?.let { id ->
                                    id !=
                                        original.execution.id
                                } ==
                                    true
                            }
                            compose.waitUntil(
                                5_000,
                            ) {
                                compose
                                    .onAllNodes(
                                        hasText(done) and isNotEnabled(),
                                    ).fetchSemanticsNodes()
                                    .isNotEmpty()
                            }
                            compose.onNodeWithText(done).assertIsNotEnabled()
                            for (raw in listOf("Before the switch", "0")) {
                                compose
                                    .onNodeWithText(raw)
                                    .assertIsEnabled()
                                    .assert(!hasSetTextAction())
                                    .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.SetSelection))
                            }
                            compose.onNodeWithText(scenario.label(android.R.string.cancel)).performClick()
                            compose.onNodeWithTag("launcher-search").assertTextContains("Keep this query")
                            val active = store.live.getActiveRuntime() as ActiveActivityRuntime
                            assertNull(active.snapshot.shortComment)
                            assertTrue(active.execution.values.isEmpty())
                            assertTrue(store.activity(original.execution.id).values.isEmpty())
                            assertEquals(store.activity(original.execution.id).completedAt, active.execution.startedAt)
                        }
                    }
                }
            }
        }

    private fun ActivityScenario<MainActivity>.label(
        @StringRes id: Int,
    ): String {
        lateinit var value: String
        onActivity { value = it.getString(id) }
        return value
    }

    private fun scenarioNotificationVisits(scenario: ActivityScenario<MainActivity>): NotificationVisits {
        lateinit var visits: NotificationVisits
        scenario.onActivity { visits = it.notificationVisits }
        return visits
    }

    private fun library() {
        compose.onNodeWithTag("primary-tab-library").performClick()
        waitForTab("library")
    }

    private fun waitForTab(tab: String) {
        val tag = "primary-tab-" + tab
        compose.waitUntil(
            5_000,
        ) { compose.onAllNodes(hasTestTag(tag) and isSelected()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(tag).assertIsSelected()
    }

    private fun withLiveNotification(
        sequence: Boolean = false,
        verify: (ActivityScenario<MainActivity>, PendingIntent) -> Unit,
    ) = runBlocking {
        app.withDisposableRuntime { runtime ->
            RuntimeRecoveryStore(app, runtime.name).use { store ->
                store.seed(sequence)
                val before = store.durableFacts()
                withRuntimeNotificationsEnabled(app) { _, manager ->
                    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                        waitForTab("day")

                        fun content() = manager.runtimeNotification()?.contentIntent
                        awaitRuntimeSystemState("body intent published") { content() != null }
                        verify(scenario, requireNotNull(content()))
                        assertEquals(before, store.durableFacts())
                    }
                }
            }
        }
    }

    private fun NotificationManager.runtimeNotification() =
        activeNotifications
            .singleOrNull {
                it.id == AndroidRuntimeNotificationPublisher.NOTIFICATION_ID &&
                    it.tag == null
            }?.notification

    private fun RuntimeRecoveryStore.seed(
        sequence: Boolean,
        fields: List<ActivityFieldDraft> = emptyList(),
    ) {
        val at = Instant.ofEpochMilli(System.currentTimeMillis()).minusSeconds(113)
        val walk =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Walk", null, TimeTrackingMode.STOPWATCH, null, fields = fields),
                createdAt = at,
            )
        if (sequence) {
            val step = ActivityStepDraft(DraftIdentity.New("one"), 0, StepActivityDraft.FromTemplate(walk.id))
            val root =
                authoring.createSequenceTemplate(
                    SequenceTemplateDraft("Morning", null, nodes = listOf(SequenceNodeDraft.Step(step))),
                    createdAt = at,
                )
            library.startSequenceFromTemplate(root.id, at, at, ZoneOffset.UTC, root.revision)
        } else {
            activityCommands.startLive(ActivityEntrySource.Template(walk.id), at, at, ZoneOffset.UTC)
        }
    }
}
