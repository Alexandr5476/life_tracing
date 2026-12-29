@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package com.alexandr5476.lifetracing

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.alexandr5476.lifetracing.data.persistence.RuntimeRecoveryStore
import com.alexandr5476.lifetracing.domain.ActiveRuntime
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.NextRuntimeDeadlineResolver
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineFeedback
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.runtime.ActivityRuntimeAuthorization
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeCapabilityReader
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeCoordinator
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeNotificationPublisher
import com.alexandr5476.lifetracing.runtime.NotificationRequestHistory
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorization
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorizationContinuity
import com.alexandr5476.lifetracing.runtime.RuntimeAvailability
import com.alexandr5476.lifetracing.runtime.RuntimeCapabilities
import com.alexandr5476.lifetracing.runtime.RuntimeCapabilityFacts
import com.alexandr5476.lifetracing.runtime.RuntimeCoordinatorRecoveryTest
import com.alexandr5476.lifetracing.runtime.RuntimeFeedbackDispatcher
import com.alexandr5476.lifetracing.runtime.RuntimeIsolationApplication
import com.alexandr5476.lifetracing.runtime.RuntimeNotificationBackend
import com.alexandr5476.lifetracing.runtime.RuntimeNotificationCapability
import com.alexandr5476.lifetracing.runtime.RuntimeNotificationChannelAvailability
import com.alexandr5476.lifetracing.settings.CapabilitySection
import com.alexandr5476.lifetracing.settings.SETTINGS_ARCHIVE
import com.alexandr5476.lifetracing.settings.exactAlarmStatus
import com.alexandr5476.lifetracing.settings.notificationStatuses
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
import com.alexandr5476.lifetracing.ui.revealInViewport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

class RuntimeAuthorizationProductionRouteTest {
    private val compose = createEmptyComposeRule(effectContext = StandardTestDispatcher())
    private val keyboard = KeyboardInputFixture(compose)
    private val notifications = CapabilitySection.NOTIFICATIONS
    private val exactAlarms = CapabilitySection.EXACT_ALARMS

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(keyboard).around(compose)

    @Test
    fun keyboardLaunchAndPausedResultUseFreshFactsAndRestoreFocusToTheCurrentSection() =
        withSettings { scenario, fixture ->
            assertText(scenario, expectedNotificationActionLabel())
            checkExactAction(scenario)
            val heading = compose.onNodeWithTag(notifications.tag).performScrollTo()
            keyboard.enter(heading)
            heading.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            val action = compose.onNodeWithTag(notifications.actionTag)
            heading.performKeyInput { pressKey(Key.Tab) }
            keyboard.awaitFocus(action)
            val oldClick = nativeClick(notifications.actionTag)
            action.performKeyInput { pressKey(Key.Enter) }
            scenario.onActivity {
                fixture.assertNotificationLaunch()
                assertFalse(oldClick())
            }

            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.onActivity {
                fixture.facts = fixture.facts.deliverable()
                fixture.registry.negativeResult()
                assertFalse(oldClick())
            }
            scenario.moveToState(Lifecycle.State.RESUMED)
            await(notifications.tag)
            keyboard.awaitFocus(heading)
            assertText(scenario, R.string.settings_notification_delivery_available)
            action.assertDoesNotExist()
            checkExactAction(scenario)
            scenario.onActivity { assertEquals(1, fixture.registry.launches.size) }
        }

    @Test
    @Suppress("LongMethod")
    fun denialAndLaunchFailureLeaveNavigationUsableAndCannotReviveRetainedActions() =
        withSettings { scenario, fixture ->
            val first = nativeClick(notifications.actionTag)
            compose.runOnIdle { assertTrue(first()) }
            scenario.onActivity {
                fixture.assertNotificationLaunch()
                fixture.registry.negativeResult()
            }
            assertText(scenario, R.string.settings_open_app_notification_settings)
            val retired = nativeClick(notifications.actionTag)
            val archive = nativeClick(SETTINGS_ARCHIVE)
            compose.runOnIdle {
                assertTrue(archive())
                assertFalse(retired())
            }
            await("archived-heading")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            await(notifications.actionTag)
            compose.runOnIdle { assertFalse(retired()) }

            val prePause = nativeClick(notifications.actionTag)
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.onActivity { assertFalse(prePause()) }
            scenario.moveToState(Lifecycle.State.RESUMED)
            await(notifications.actionTag)
            compose.runOnIdle { assertFalse(prePause()) }

            scenario.onActivity {
                assertEquals(1, fixture.registry.launches.size)
                fixture.registry.reject = true
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                touch(exactAlarms.actionTag)
                assertText(scenario, R.string.settings_exact_alarm_settings_failed)
                scenario.onActivity {
                    assertEquals(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        fixture.registry.lastIntent.action,
                    )
                }
            } else {
                compose.onNodeWithTag(exactAlarms.actionTag).assertDoesNotExist()
                touch(notifications.actionTag)
                assertText(scenario, R.string.settings_notification_settings_failed)
            }

            val preRecreation = nativeClick(notifications.actionTag)
            scenario.recreate()
            await(notifications.tag)
            val actual = readActualCapabilities(scenario)
            actual.notificationStatuses().forEach { assertText(scenario, it) }
            assertText(scenario, actual.capabilities.exactAlarmAuthorization.exactAlarmStatus())
            compose.runOnIdle { assertFalse(preRecreation()) }
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            await("primary-tab-settings")
            scenario.onActivity { assertEquals(2, fixture.registry.launches.size) }
        }

    @Test
    fun inspectionRetryAndArchiveReentryPublishNewFactsWithoutLaunching() =
        withSettings { scenario, fixture ->
            scenario.onActivity { with(fixture) { facts = facts.withFailedInspection() } }
            touch(SETTINGS_ARCHIVE)
            await("archived-heading")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            await(notifications.retryTag)
            assertText(scenario, R.string.settings_notification_inspection_failed)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                assertText(scenario, R.string.settings_exact_alarm_inspection_failed)
                compose.onNodeWithTag(exactAlarms.actionTag).assertDoesNotExist()
            }
            scenario.onActivity { fixture.facts = fixture.facts.deliverable() }
            val retry = compose.onNodeWithTag(notifications.retryTag).performScrollTo()
            keyboard.enter(retry)
            retry.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            retry.performKeyInput { pressKey(Key.Enter) }
            assertText(scenario, R.string.settings_notification_delivery_available)
            keyboard.awaitFocus(compose.onNodeWithTag(notifications.tag))
            await("settings-language-SYSTEM")
            compose.onNodeWithTag("settings-theme-SYSTEM").assertIsEnabled()
            compose.onNodeWithTag("settings-language-SYSTEM").assertIsEnabled()
            scenario.onActivity { assertTrue(fixture.registry.launches.isEmpty()) }
        }

    @Test
    fun replacementPublicationRetiresAHeldPressAndCurrentChannelRecoveryCanLaunch() =
        withSettings { scenario, fixture ->
            val action = compose.onNodeWithTag(notifications.actionTag).performScrollTo()
            action.performTouchInput { down(center) }
            try {
                // Even equal facts retire the previous control without moving its hit target.
                scenario.onActivity { fixture.authorization.controller.refresh() }
                compose.waitForIdle()
            } finally {
                action.performTouchInput { up() }
            }
            scenario.onActivity { assertTrue(fixture.registry.launches.isEmpty()) }
            scenario.onActivity {
                val deliverable = fixture.facts.deliverable()
                fixture.facts =
                    deliverable.copy(
                        notifications =
                            deliverable.notifications.copy(
                                channel = RuntimeNotificationChannelAvailability.BLOCKED,
                            ),
                    )
                fixture.authorization.controller.refresh()
            }
            assertText(scenario, R.string.settings_runtime_channel_blocked)
            assertText(scenario, R.string.settings_open_runtime_channel_settings)
            touch(notifications.actionTag)
            scenario.onActivity {
                val intent = fixture.registry.lastIntent
                assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, intent.action)
                assertEquals(it.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
                assertEquals(
                    AndroidRuntimeNotificationPublisher.CHANNEL_ID,
                    intent.getStringExtra(Settings.EXTRA_CHANNEL_ID),
                )
                fixture.registry.negativeResult()
            }
            assertText(scenario, R.string.settings_runtime_channel_blocked)
        }

    @Test
    fun permissionResultRefreshesTheRunningTimerWithoutStartingTheActivityAgain() =
        withSettings { scenario, fixture ->
            withTimer(scenario, fixture) { timer ->
                for (denied in listOf(true, false)) {
                    touch(notifications.actionTag)
                    scenario.onActivity {
                        fixture.showRationale = true
                        if (denied && usesPermissionPrompt()) {
                            fixture.registry.deniedPermissionResult()
                        } else {
                            fixture.registry.negativeResult(fixture.registry.lastRequestCode)
                        }
                    }
                    timer.drain()
                    assertTrue(timer.notification.posts.isEmpty())
                    assertEquals(timer.before, timer.store.live.getActiveRuntime())
                }

                touch(notifications.actionTag)
                val departedAction = nativeClick(SETTINGS_ARCHIVE)
                scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                await("primary-tab-settings")
                compose.runOnIdle { assertFalse(departedAction()) }
                scenario.onActivity {
                    fixture.facts = fixture.facts.deliverable()
                    timer.notification.allowed = true
                    fixture.registry.negativeResult(fixture.registry.lastRequestCode)
                }
                timer.drain()
                assertEquals(listOf(timer.before), timer.notification.posts)
                assertEquals(timer.before, timer.store.live.getActiveRuntime())
                assertEquals(List(4) { timer.deadline }, timer.scheduler.deadlines)
                assertEquals(timer.deadline, timer.local.deadline)
                assertEquals(1L, timer.coordinator.semanticGeneration.value)
                compose.onNodeWithTag(notifications.tag).assertDoesNotExist()
                scenario.onActivity {
                    assertEquals(1, timer.starts)
                    fixture.registry.deliver(fixture.registry.lastRequestCode)
                }
                timer.drain()
                assertEquals(listOf(timer.before), timer.notification.posts)
                assertEquals(List(4) { timer.deadline }, timer.scheduler.deadlines)
            }
        }

    @Test
    fun pendingAuthorizationPreservesPlanSequenceCompletionAcrossPhysicalReopen() =
        withSettings { scenario, fixture ->
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val name = "authorization-plan-sequence-" + UUID.randomUUID()
            try {
                val (completed, journey) =
                    RuntimeRecoveryStore(context, name).use { store ->
                        SequenceAuthorizationJourney(store).use { journey ->
                            journey.assertAccepted()
                            scenario.onActivity { fixture.graph = journey.graph }
                            touch(notifications.actionTag)
                            scenario.onActivity {
                                fixture.assertNotificationLaunch()
                                fixture.registry.negativeResult()
                            }
                            journey.assertAuthorizationOnly()

                            touch(notifications.actionTag)
                            val earlier =
                                fixture.registry.launches
                                    .first()
                                    .requestCode
                            scenario.onActivity {
                                val pending = checkNotNull(fixture.authorization.controller.pending)
                                fixture.registry.deliver(earlier)
                                assertSame(pending, fixture.authorization.controller.pending)
                            }
                            journey.assertAuthorizationOnly()
                            journey.completeWhilePending()
                            val facts = journey.readCompleted(store)
                            scenario.onActivity {
                                assertTrue(
                                    fixture.authorization.controller.state.value
                                        ?.busy == true,
                                )
                                fixture.facts = fixture.facts.deliverable()
                                journey.enableDeliveryAfterCompletion()
                                val latest = fixture.registry.lastRequestCode
                                fixture.registry.negativeResult(latest)
                                fixture.registry.deliver(latest)
                                fixture.registry.deliver(earlier)
                                assertNull(fixture.authorization.controller.pending)
                                assertEquals(2, fixture.registry.launches.size)
                            }
                            journey.assertLateAuthorizationIsAdvisory()
                            assertEquals(facts, journey.readCompleted(store))
                            facts to journey
                        }
                    }
                RuntimeRecoveryStore(context, name).use { reopened ->
                    assertEquals(completed, journey.readCompleted(reopened))
                }
            } finally {
                scenario.onActivity { fixture.graph = null }
                context.deleteDatabase(name)
            }
        }

    @Test
    fun exactAlarmSettingsReturnUsesCurrentFactsAndIgnoresTheEarlierResult() =
        withSettings { scenario, fixture ->
            checkExactAction(scenario)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@withSettings
            touch(exactAlarms.actionTag)
            scenario.onActivity {
                val destination = fixture.registry.lastIntent
                assertEquals(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, destination.action)
                assertEquals("package:${it.packageName}", destination.dataString)
                fixture.registry.negativeResult()
            }
            assertText(scenario, R.string.settings_exact_alarm_fallback)
            touch(exactAlarms.actionTag)
            scenario.onActivity {
                val pending = checkNotNull(fixture.authorization.controller.pending)
                val earlier = fixture.registry.launches.first()
                fixture.registry.deliver(earlier.requestCode)
                assertSame(pending, fixture.authorization.controller.pending)
                fixture.facts = fixture.facts.copy(exactAlarmAuthorization = RuntimeAuthorization.AUTHORIZED)
                fixture.registry.negativeResult(fixture.registry.lastRequestCode)
                assertNull(fixture.authorization.controller.pending)
                assertEquals(2, fixture.registry.launches.size)
            }
            assertText(scenario, R.string.settings_exact_alarm_authorized)
            compose.onNodeWithTag(exactAlarms.actionTag).assertDoesNotExist()
        }

    @Test
    fun unchangedCapabilityActionRegainsKeyboardFocusWhenItStillOwnsTheReturn() =
        withSettings { scenario, fixture ->
            val heading = compose.onNodeWithTag(notifications.tag).performScrollTo()
            keyboard.enter(heading)
            heading.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            heading.performKeyInput { pressKey(Key.Tab) }
            val action = compose.onNodeWithTag(notifications.actionTag)
            keyboard.awaitFocus(action)
            action.performKeyInput { pressKey(Key.Enter) }
            keyboard.awaitFocus(heading)
            scenario.onActivity {
                fixture.showRationale = true
                fixture.registry.negativeResult()
            }
            keyboard.awaitFocus(action)
            action.assertIsEnabled()
        }

    @Test
    fun keyboardTraversalWhilePendingKeepsTheNewSettingsTargetAfterTheResult() =
        withSettings { scenario, fixture ->
            val heading = compose.onNodeWithTag(notifications.tag).performScrollTo()
            keyboard.enter(heading)
            heading.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            val action = compose.onNodeWithTag(notifications.actionTag)
            heading.performKeyInput { pressKey(Key.Tab) }
            keyboard.awaitFocus(action)
            action.performKeyInput { pressKey(Key.Enter) }
            keyboard.awaitFocus(heading)
            heading.performKeyInput {
                keyDown(Key.ShiftLeft)
                pressKey(Key.Tab)
                keyUp(Key.ShiftLeft)
            }
            val textScale = compose.onNodeWithTag("settings-text-130")
            keyboard.awaitFocus(textScale)
            scenario.onActivity {
                fixture.facts = fixture.facts.deliverable()
                fixture.registry.negativeResult()
            }
            await(notifications.tag)
            action.assertDoesNotExist()
            keyboard.awaitFocus(textScale)
            textScale.performKeyInput { pressKey(Key.Tab) }
            keyboard.awaitFocus(heading)
        }

    @Test
    fun launchFailureStaysVisibleWithChangedFactsAndArchiveReturnClearsIt() =
        withSettings { scenario, fixture ->
            val heading = compose.onNodeWithTag(notifications.tag).performScrollTo()
            keyboard.enter(heading)
            heading.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            heading.performKeyInput { pressKey(Key.Tab) }
            val action = compose.onNodeWithTag(notifications.actionTag)
            keyboard.awaitFocus(action)
            val retired = nativeClick(notifications.actionTag)
            scenario.onActivity {
                fixture.registry.onLaunchAction = { fixture.facts = fixture.facts.deliverable() }
                fixture.registry.reject = true
            }
            action.performKeyInput { pressKey(Key.Enter) }
            keyboard.awaitFocus(heading)
            assertText(
                scenario,
                if (usesPermissionPrompt()) {
                    R.string.settings_notification_request_failed
                } else {
                    R.string.settings_notification_settings_failed
                },
            )
            assertText(scenario, R.string.settings_notification_delivery_available)
            action.assertDoesNotExist()
            compose.runOnIdle { assertFalse(retired()) }
            heading.performKeyInput { pressKey(Key.Tab) }
            keyboard.awaitFocus(compose.onNodeWithTag(notifications.retryTag))
            touch(SETTINGS_ARCHIVE)
            await("archived-heading")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            await(notifications.tag)
            assertText(scenario, R.string.settings_notification_delivery_available)
            compose.onNodeWithTag(notifications.retryTag).assertDoesNotExist()
        }

    @Test
    fun checkAgainRetiresLostLaunchAndItsLateResultCannotSettleTheNextLaunch() =
        withSettings { scenario, fixture ->
            touch(notifications.actionTag)
            val first = fixture.registry.lastRequestCode
            touch(notifications.retryTag)
            scenario.onActivity {
                assertNull(fixture.authorization.controller.pending)
                assertEquals(1, fixture.registry.launches.size)
            }
            touch(notifications.actionTag)
            scenario.onActivity {
                val newer = fixture.authorization.controller.pending
                assertEquals(2, fixture.registry.launches.size)
                fixture.registry.deliver(first)
                assertSame(newer, fixture.authorization.controller.pending)
                fixture.registry.negativeResult(fixture.registry.lastRequestCode)
                assertNull(fixture.authorization.controller.pending)
            }
        }

    @Test
    fun aRestoredRegistryCanDeliverDuringRegistrationOrHaveNoResultToDeliver() =
        withSettings { scenario, fixture ->
            touch(notifications.actionTag)
            val saved = Bundle()
            val registryState = Bundle()
            val previousRegistry = fixture.registry
            val oldAuthorization = fixture.authorization
            scenario.onActivity {
                oldAuthorization.saveState(saved)
                previousRegistry.onSaveInstanceState(registryState)
            }
            scenario.recreate()
            keyboard.awaitWindowFocus(compose.onNodeWithTag(notifications.tag))
            scenario.onActivity {
                assertNull(oldAuthorization.controller.pending)
                fixture.registry = RecordingRegistry(it)
                val withoutResult = fixture.attach(it, saved, RuntimeAuthorizationContinuity())
                val state = requireNotNull(withoutResult.controller.state.value)
                assertTrue(state.busy)
                withoutResult.controller.retryFromSettings(state) { true }
                assertNull(withoutResult.controller.pending)
                assertTrue(fixture.registry.launches.isEmpty())

                fixture.registry =
                    RecordingRegistry(it).apply {
                        onRestoreInstanceState(registryState)
                        negativeResult(previousRegistry.lastRequestCode)
                    }
                val withBufferedResult = fixture.attach(it, saved, RuntimeAuthorizationContinuity())
                assertNull(withBufferedResult.controller.pending)
                assertTrue(fixture.registry.launches.isEmpty())
            }
        }

    @Test
    fun registryLaunchCanDeliverSynchronouslyWithoutSubmittingAgain() =
        withSettings { scenario, fixture ->
            scenario.onActivity {
                fixture.registry.onLaunchAction = { fixture.registry.negativeResult() }
            }
            touch(notifications.actionTag)
            scenario.onActivity {
                assertNull(fixture.authorization.controller.pending)
                assertEquals(1, fixture.registry.launches.size)
                assertEquals(usesPermissionPrompt(), NotificationRequestHistory(fixture.marker).wasSubmitted())
            }
        }

    @Test
    fun savedInteractionReconnectsAfterActivityRecreationAndHistoryRemainsInstallationLocal() =
        withSettings { scenario, fixture ->
            touch(notifications.actionTag)
            val saved = Bundle()
            val registryState = Bundle()
            val previousRegistry = fixture.registry
            scenario.onActivity {
                fixture.authorization.saveState(saved)
                previousRegistry.onSaveInstanceState(registryState)
                assertEquals(usesPermissionPrompt(), NotificationRequestHistory(fixture.marker).wasSubmitted())
            }
            scenario.recreate()
            scenario.onActivity {
                fixture.registry = RecordingRegistry(it).apply { onRestoreInstanceState(registryState) }
                val restored = fixture.attach(it, saved, RuntimeAuthorizationContinuity())
                assertTrue(requireNotNull(restored.controller.state.value).busy)
                assertTrue(fixture.registry.launches.isEmpty())
                fixture.facts = fixture.facts.deliverable()
                fixture.registry.negativeResult(previousRegistry.launches.single().requestCode)
                assertFalse(requireNotNull(restored.controller.state.value).busy)
                assertEquals(
                    RuntimeAvailability.AVAILABLE,
                    requireNotNull(restored.controller.state.value)
                        .facts.capabilities.notifications.delivery,
                )
            }
        }

    @Test
    fun aResultAfterSavingCannotRestoreTheFinishedInteractionAsPending() =
        withSettings { scenario, fixture ->
            touch(notifications.actionTag)
            val stale = Bundle()
            scenario.onActivity {
                fixture.authorization.saveState(stale)
                fixture.registry.negativeResult()
            }
            scenario.recreate()
            scenario.onActivity {
                fixture.registry = RecordingRegistry(it)
                val replacement = fixture.attach(it, stale)
                assertEquals(null, replacement.controller.pending)
                assertTrue(fixture.registry.launches.isEmpty())
            }
        }

    private fun checkExactAction(scenario: ActivityScenario<MainActivity>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            assertText(scenario, R.string.settings_exact_alarm_fallback)
            assertText(scenario, R.string.settings_open_exact_alarm_settings)
        } else {
            assertText(scenario, R.string.settings_exact_alarm_not_required)
            compose.onNodeWithTag(exactAlarms.actionTag).assertDoesNotExist()
        }
    }

    private fun readActualCapabilities(scenario: ActivityScenario<MainActivity>): RuntimeCapabilityFacts {
        var facts: RuntimeCapabilityFacts? = null
        scenario.onActivity { facts = RuntimeCapabilityFacts(AndroidRuntimeCapabilityReader(it).read()) }
        return requireNotNull(facts)
    }

    private fun withTimer(
        scenario: ActivityScenario<MainActivity>,
        fixture: Fixture,
        block: (TimerRuntime) -> Unit,
    ) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "authorization-result-" + UUID.randomUUID()
        try {
            RuntimeRecoveryStore(context, name).use { store ->
                val timer = TimerRuntime(store)
                try {
                    scenario.onActivity {
                        fixture.graph = timer.graph
                        it.lifecycle.addObserver(
                            LifecycleEventObserver { _, event ->
                                if (event == Lifecycle.Event.ON_START) timer.starts++
                            },
                        )
                    }
                    runBlocking { timer.coordinator.onForeground() }
                    block(timer)
                } finally {
                    timer.scope.cancel()
                    timer.drain()
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun withSettings(block: (ActivityScenario<MainActivity>, Fixture) -> Unit) =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<RuntimeIsolationApplication>()
            app.withDisposableRuntime { openSettings(block) }
        }

    private fun openSettings(block: (ActivityScenario<MainActivity>, Fixture) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val marker = File(context.noBackupFilesDir, "settings-authorization-test-${UUID.randomUUID()}")
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val fixture = Fixture(marker)
                scenario.onActivity {
                    fixture.registry = RecordingRegistry(it)
                    it.showContent(fixture.attach(it).controller)
                }
                await("primary-tab-settings")
                keyboard.awaitWindowFocus(compose.onNodeWithTag("primary-tab-settings"))
                touch("primary-tab-settings")
                await("settings-page")
                await(notifications.actionTag)
                block(scenario, fixture)
            }
        } finally {
            if (marker.exists()) check(marker.delete())
        }
    }

    private fun await(tag: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size == 1 }
    }

    private fun touch(tag: String) {
        compose
            .onNodeWithTag(tag)
            .revealInViewport()
            .assertIsDisplayed()
            .performTouchInput { click() }
    }

    private fun nativeClick(tag: String): () -> Boolean =
        requireNotNull(
            compose
                .onNodeWithTag(tag)
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action,
        )

    private fun assertText(
        scenario: ActivityScenario<MainActivity>,
        resource: Int,
    ) {
        var label = ""
        scenario.onActivity { label = it.getString(resource) }
        compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
    }

    private class Fixture(
        val marker: File,
    ) {
        private val retainedInteraction = RuntimeAuthorizationContinuity()
        lateinit var registry: RecordingRegistry
        lateinit var authorization: ActivityRuntimeAuthorization
        var graph: LifeTracingRuntimeGraph? = null
        var showRationale = false
        var facts =
            RuntimeCapabilities(
                RuntimeNotificationCapability(
                    if (usesPermissionPrompt()) {
                        RuntimeAuthorization.UNAUTHORIZED
                    } else {
                        RuntimeAuthorization.NOT_REQUIRED
                    },
                    RuntimeAvailability.UNAVAILABLE,
                    RuntimeNotificationChannelAvailability.AVAILABLE,
                ),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    RuntimeAuthorization.UNAUTHORIZED
                } else {
                    RuntimeAuthorization.NOT_REQUIRED
                },
            )

        fun attach(
            activity: MainActivity,
            saved: Bundle? = null,
            continuity: RuntimeAuthorizationContinuity = retainedInteraction,
        ): ActivityRuntimeAuthorization =
            ActivityRuntimeAuthorization(
                activity = activity,
                pendingState = continuity.restore(saved),
                registry = registry,
                readCapabilities = { facts },
                requestHistory = NotificationRequestHistory(marker),
                rationale = { showRationale },
                runtimeGraph = { graph ?: LifeTracingRuntimeGraph.from(activity) },
            ).also { authorization = it }

        fun assertNotificationLaunch() {
            val intent = registry.launches.single().intent
            if (usesPermissionPrompt()) {
                val contract = ActivityResultContracts.RequestPermission()
                val expected = contract.createIntent(registry.activity, Manifest.permission.POST_NOTIFICATIONS)
                assertEquals(expected.action, intent.action)
                assertEquals(
                    listOf(Manifest.permission.POST_NOTIFICATIONS),
                    intent
                        .getStringArrayExtra(
                            ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSIONS,
                        )?.toList(),
                )
            } else {
                assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, intent.action)
                assertEquals(registry.activity.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
            }
        }
    }

    private data class RecordedLaunch(
        val requestCode: Int,
        val intent: Intent,
    )

    private class RecordingRegistry(
        val activity: MainActivity,
    ) : ActivityResultRegistry() {
        val launches = mutableListOf<RecordedLaunch>()
        val lastIntent: Intent get() = launches.last().intent
        val lastRequestCode: Int get() = launches.last().requestCode
        var reject = false
        var onLaunchAction: () -> Unit = {}

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            launches += RecordedLaunch(requestCode, contract.createIntent(activity, input))
            onLaunchAction()
            if (reject) throw ActivityNotFoundException("Controlled unavailable Android Settings activity")
        }

        fun negativeResult(requestCode: Int = launches.single().requestCode) {
            // Empty/canceled data also represents a dismissed permission prompt.
            assertTrue(deliver(requestCode))
        }

        fun deniedPermissionResult() {
            val intent =
                Intent().putExtra(
                    ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSION_GRANT_RESULTS,
                    intArrayOf(PackageManager.PERMISSION_DENIED),
                )
            assertTrue(dispatchResult(lastRequestCode, Activity.RESULT_OK, intent))
        }

        fun deliver(requestCode: Int): Boolean = dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
    }

    private class TimerRuntime(
        val store: RuntimeRecoveryStore,
    ) {
        private val dispatcher = StandardTestDispatcher()
        val scope = CoroutineScope(dispatcher)
        val scheduler = RuntimeCoordinatorRecoveryTest.RecordingScheduler()
        val local = RuntimeCoordinatorRecoveryTest.RecordingLocalDriver()
        val notification = RecordingNotificationBackend()
        val before = startTimer()
        val deadline = requireNotNull(NextRuntimeDeadlineResolver.resolve(before))
        val coordinator =
            AndroidRuntimeCoordinator(
                store.live,
                { Instant.EPOCH.plusSeconds(5) },
                { 5_000 },
                scheduler,
                local,
                RuntimeFeedbackDispatcher { error("Authorization must not emit deadline feedback") },
                AndroidRuntimeNotificationPublisher(notification),
            )
        val graph =
            LifeTracingRuntimeGraph(
                scope,
                coordinator,
                DailyControllerOwner { error("Authorization must not read UI state") },
                { _ -> error("Unused") },
                { error("Unused") },
                { _ -> error("Unused") },
            )
        var starts = 0

        fun drain() = dispatcher.scheduler.runCurrent()

        private fun startTimer(): ActiveRuntime {
            val draft =
                ActivityTemplateDraft("Authorization Timer", null, TimeTrackingMode.TIMER, Duration.ofMinutes(1))
            val template = store.authoring.createActivityTemplate(draft, createdAt = Instant.EPOCH)
            store.activityCommands.startLive(
                ActivityEntrySource.Template(template.id),
                Instant.EPOCH,
                Instant.EPOCH,
                ZoneOffset.UTC,
            )
            return requireNotNull(store.live.getActiveRuntime())
        }
    }

    private class RecordingNotificationBackend : RuntimeNotificationBackend {
        val posts = mutableListOf<ActiveRuntime>()
        var allowed = false

        override fun canPost() = allowed

        override fun post(
            runtime: ActiveRuntime?,
            completion: RuntimeDeadlineFeedback?,
        ) {
            assertNull(completion)
            posts += requireNotNull(runtime)
        }

        override fun cancel() = Unit

        override fun cancelActive() = Unit
    }
}

private fun usesPermissionPrompt() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

private fun expectedNotificationActionLabel() =
    if (usesPermissionPrompt()) {
        R.string.settings_request_notifications
    } else {
        R.string.settings_open_app_notification_settings
    }

private fun RuntimeCapabilities.deliverable() =
    copy(
        notifications =
            RuntimeNotificationCapability(
                if (usesPermissionPrompt()) RuntimeAuthorization.AUTHORIZED else RuntimeAuthorization.NOT_REQUIRED,
                RuntimeAvailability.AVAILABLE,
                RuntimeNotificationChannelAvailability.AVAILABLE,
            ),
    )

private fun RuntimeCapabilities.withFailedInspection() =
    copy(
        notifications =
            RuntimeNotificationCapability(
                if (usesPermissionPrompt()) RuntimeAuthorization.UNKNOWN else RuntimeAuthorization.NOT_REQUIRED,
                RuntimeAvailability.UNKNOWN,
                RuntimeNotificationChannelAvailability.UNKNOWN,
            ),
        exactAlarmAuthorization =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                RuntimeAuthorization.UNKNOWN
            } else {
                RuntimeAuthorization.NOT_REQUIRED
            },
    )
