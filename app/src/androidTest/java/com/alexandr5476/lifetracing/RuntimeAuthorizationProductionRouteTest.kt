@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package com.alexandr5476.lifetracing

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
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
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.alexandr5476.lifetracing.runtime.ActivityRuntimeAuthorization
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeCapabilityReader
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeNotificationPublisher
import com.alexandr5476.lifetracing.runtime.NotificationRequestHistory
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorization
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorizationContinuity
import com.alexandr5476.lifetracing.runtime.RuntimeAvailability
import com.alexandr5476.lifetracing.runtime.RuntimeCapabilities
import com.alexandr5476.lifetracing.runtime.RuntimeCapabilityFacts
import com.alexandr5476.lifetracing.runtime.RuntimeNotificationCapability
import com.alexandr5476.lifetracing.runtime.RuntimeNotificationChannelAvailability
import com.alexandr5476.lifetracing.settings.CapabilitySection
import com.alexandr5476.lifetracing.settings.SETTINGS_ARCHIVE
import com.alexandr5476.lifetracing.settings.SETTINGS_BACK
import com.alexandr5476.lifetracing.settings.exactAlarmStatus
import com.alexandr5476.lifetracing.settings.notificationStatuses
import com.alexandr5476.lifetracing.ui.KeyboardInputFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import java.io.File
import java.util.UUID

class RuntimeAuthorizationProductionRouteTest {
    private val compose = createEmptyComposeRule()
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
            await("archived-back")
            touch("archived-back", scroll = false)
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
            touch(SETTINGS_BACK)
            await("daily-settings")
            scenario.onActivity { assertEquals(2, fixture.registry.launches.size) }
        }

    @Test
    fun inspectionRetryAndArchiveReentryPublishNewFactsWithoutLaunching() =
        withSettings { scenario, fixture ->
            scenario.onActivity { with(fixture) { facts = facts.withFailedInspection() } }
            touch(SETTINGS_ARCHIVE)
            await("archived-back")
            touch("archived-back", scroll = false)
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

    private fun withSettings(block: (ActivityScenario<MainActivity>, Fixture) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val marker = File(context.noBackupFilesDir, "settings-authorization-test-${UUID.randomUUID()}")
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val fixture = Fixture(marker)
                scenario.onActivity {
                    fixture.registry = RecordingRegistry(it)
                    it.showContent(fixture.attach(it).controller)
                }
                await("daily-settings")
                keyboard.awaitWindowFocus(compose.onNodeWithTag("daily-settings"))
                touch("daily-settings")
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

    private fun touch(
        tag: String,
        scroll: Boolean = true,
    ) {
        val node = compose.onNodeWithTag(tag)
        if (scroll) node.performScrollTo()
        node.assertIsDisplayed().performTouchInput { click() }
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
                rationale = { false },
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
        var reject = false

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            launches += RecordedLaunch(requestCode, contract.createIntent(activity, input))
            if (reject) throw ActivityNotFoundException("Controlled unavailable Android Settings activity")
        }

        fun negativeResult(requestCode: Int = launches.single().requestCode) {
            // Empty/canceled data also represents a dismissed permission prompt.
            assertTrue(dispatchResult(requestCode, Activity.RESULT_CANCELED, null))
        }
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
