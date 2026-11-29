package com.alexandr5476.lifetracing.runtime

import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorizationAction.APP_NOTIFICATION_SETTINGS
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorizationAction.EXACT_ALARM_SETTINGS
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorizationAction.REQUEST_NOTIFICATIONS
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorizationAction.RUNTIME_CHANNEL_SETTINGS
import com.alexandr5476.lifetracing.settings.CapabilitySection
import com.alexandr5476.lifetracing.settings.exactAlarmStatus
import com.alexandr5476.lifetracing.settings.notificationStatuses
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class RuntimeAuthorizationControllerTest {
    @ParameterizedTest
    @ValueSource(ints = [26, 31, 33, 35, 36])
    fun `capabilities and actions apply at the independent API boundaries`(api: Int) {
        val platform = Platform(api)
        val controller = platform.openSettings()
        val initial = controller.current.facts
        val notifications = initial.capabilities.notifications
        val exact = initial.capabilities.exactAlarmAuthorization
        if (api < 33) {
            assertEquals(RuntimeAuthorization.NOT_REQUIRED, notifications.permission)
            assertEquals(RuntimeAvailability.AVAILABLE, notifications.delivery)
            assertNull(initial.notificationAction)
            assertTrue(R.string.settings_notification_permission_not_required in initial.notificationStatuses())
        } else {
            assertEquals(RuntimeAuthorization.UNAUTHORIZED, notifications.permission)
            assertEquals(RuntimeAvailability.UNAVAILABLE, notifications.delivery)
            assertEquals(REQUEST_NOTIFICATIONS, initial.notificationAction)
            assertTrue(R.string.settings_notification_permission_missing in initial.notificationStatuses())
        }
        if (api < 31) {
            assertEquals(R.string.settings_exact_alarm_not_required, exact.exactAlarmStatus())
            assertNull(initial.exactAlarmAction)
        } else {
            assertEquals(R.string.settings_exact_alarm_fallback, exact.exactAlarmStatus())
            assertEquals(EXACT_ALARM_SETTINGS, initial.exactAlarmAction)
        }
        assertTrue(platform.launches.isEmpty())
    }

    @Test
    fun `app and channel availability remain independent of notification permission`() {
        val platform = Platform(api = 26)
        platform.appEnabled = false
        platform.channel = RuntimeNotificationChannelAvailability.BLOCKED
        val controller = platform.openSettings()
        val disabled = controller.current.facts
        assertEquals(APP_NOTIFICATION_SETTINGS, disabled.notificationAction)
        assertEquals(
            listOf(
                R.string.settings_notification_delivery_unavailable,
                R.string.settings_notification_permission_not_required,
                R.string.settings_app_notifications_disabled,
                R.string.settings_runtime_channel_blocked,
            ),
            disabled.notificationStatuses(),
        )

        platform.appEnabled = true
        controller.refresh()
        assertEquals(RUNTIME_CHANNEL_SETTINGS, controller.current.facts.notificationAction)
        platform.channel = RuntimeNotificationChannelAvailability.MISSING
        controller.refresh()
        val missing = controller.current.facts
        assertNull(missing.notificationAction)
        assertTrue(R.string.settings_runtime_channel_missing in missing.notificationStatuses())
        assertTrue(R.string.settings_notification_permission_missing !in missing.notificationStatuses())
    }

    @Test
    fun `failed inspection can be retried and does not fabricate authorization`() {
        val platform = Platform(api = 35)
        platform.failCapabilities = true
        val controller = platform.openSettings()
        val unknown = controller.current.facts
        assertEquals(RuntimeAvailability.UNKNOWN, unknown.capabilities.notifications.delivery)
        assertEquals(RuntimeNotificationChannelAvailability.UNKNOWN, unknown.capabilities.notifications.channel)
        assertTrue(CapabilitySection.NOTIFICATIONS.needsRetry(unknown))
        assertTrue(R.string.settings_notification_inspection_failed in unknown.notificationStatuses())
        assertEquals(
            R.string.settings_exact_alarm_inspection_failed,
            unknown.capabilities.exactAlarmAuthorization.exactAlarmStatus(),
        )
        assertNull(unknown.exactAlarmAction)
        assertNull(unknown.notificationAction)

        platform.failCapabilities = false
        platform.granted = true
        platform.exact = true
        controller.refresh()
        val current = controller.current.facts
        assertEquals(listOf(R.string.settings_notification_delivery_available), current.notificationStatuses())
        assertEquals(
            R.string.settings_exact_alarm_authorized,
            current.capabilities.exactAlarmAuthorization.exactAlarmStatus(),
        )
        assertFalse(CapabilitySection.NOTIFICATIONS.needsRetry(current))
        assertTrue(platform.launches.isEmpty())
    }

    @Test
    fun `false rationale routes differently after a local submission`() {
        val installation = RequestHistory()
        val first = Platform(33, installation)
        val controller = first.openSettings()
        assertEquals(REQUEST_NOTIFICATIONS, controller.current.facts.notificationAction)
        controller.invokeFromSettings(controller.current, REQUEST_NOTIFICATIONS) { true }
        first.launches.single().returned()
        assertEquals(APP_NOTIFICATION_SETTINGS, controller.current.facts.notificationAction)
        assertEquals(listOf(REQUEST_NOTIFICATIONS), first.launches.map { it.action })

        val recreated = Platform(33, installation)
        val restored = recreated.openSettings()
        assertEquals(APP_NOTIFICATION_SETTINGS, restored.current.facts.notificationAction)
        recreated.failRationale = true
        restored.refresh()
        assertTrue(restored.current.facts.notificationInspectionFailed)
        assertEquals(APP_NOTIFICATION_SETTINGS, restored.current.facts.notificationAction)
        recreated.failRationale = false
        recreated.showRationale = true
        restored.refresh()
        assertEquals(REQUEST_NOTIFICATIONS, restored.current.facts.notificationAction)
        recreated.granted = true
        restored.refresh()
        assertNull(restored.current.facts.notificationAction)
        assertTrue(recreated.launches.isEmpty())
        assertEquals(
            REQUEST_NOTIFICATIONS,
            Platform(33)
                .openSettings()
                .current.facts.notificationAction,
        )
    }

    @Test
    fun `unavailable destination and rejected request leave a recoverable current publication`() {
        val platform = Platform(35)
        val controller = platform.openSettings()
        platform.launchFailure = IllegalStateException("Activity is unavailable")
        controller.invokeFromSettings(controller.current, EXACT_ALARM_SETTINGS) { true }
        assertEquals(EXACT_ALARM_SETTINGS, controller.current.failedAction)
        assertEquals(RuntimeAuthorization.UNAUTHORIZED, controller.current.facts.capabilities.exactAlarmAuthorization)
        assertFalse(controller.current.busy)

        platform.launchFailure = SecurityException("Request rejected")
        controller.invokeFromSettings(controller.current, REQUEST_NOTIFICATIONS) { true }
        assertEquals(REQUEST_NOTIFICATIONS, controller.current.failedAction)
        assertFalse(platform.notificationRequestSubmitted())
        platform.launchFailure = null
        controller.invokeFromSettings(controller.current, REQUEST_NOTIFICATIONS) { true }
        assertTrue(controller.current.busy)
        assertNull(controller.current.failedAction)
    }

    @Test
    fun `launch failure survives a fresh read that removes the action`() {
        val platform = Platform(35)
        val controller = platform.openSettings()
        platform.rejectLaunch = {
            platform.granted = true
            SecurityException("Request rejected as platform facts changed")
        }

        controller.invokeFromSettings(controller.current, REQUEST_NOTIFICATIONS) { true }

        assertEquals(RuntimeAvailability.AVAILABLE, controller.current.facts.capabilities.notifications.delivery)
        assertNull(controller.current.facts.notificationAction)
        assertEquals(REQUEST_NOTIFICATIONS, controller.current.failedAction)
        assertFalse(controller.current.busy)
        assertFalse(platform.notificationRequestSubmitted())

        controller.refresh()
        assertEquals(REQUEST_NOTIFICATIONS, controller.current.failedAction)
        controller.retryFromSettings(controller.current) { true }
        assertNull(controller.current.failedAction)
        assertTrue(platform.launches.isEmpty())
    }

    @Test
    fun `launch failure and a new recovery action remain independently current`() {
        val platform = Platform(35)
        val controller = platform.openSettings()
        platform.rejectLaunch = {
            platform.granted = true
            platform.channel = RuntimeNotificationChannelAvailability.BLOCKED
            SecurityException("Request rejected")
        }
        controller.invokeFromSettings(controller.current, REQUEST_NOTIFICATIONS) { true }
        assertEquals(REQUEST_NOTIFICATIONS, controller.current.failedAction)
        assertEquals(RUNTIME_CHANNEL_SETTINGS, controller.current.facts.notificationAction)

        platform.rejectLaunch = null
        controller.invokeFromSettings(controller.current, RUNTIME_CHANNEL_SETTINGS) { true }
        assertEquals(RUNTIME_CHANNEL_SETTINGS, platform.launches.single().action)
        assertNull(controller.current.failedAction)
        platform.launches.single().returned()
        assertFalse(controller.current.busy)
        assertNull(controller.current.failedAction)
    }

    @Test
    fun `foreground check retires only the lost interaction and permits one new deliberate action`() {
        val platform = Platform(35)
        val shared = RuntimeAuthorizationPending()
        var boundaries = 0
        val original = RuntimeAuthorizationController(platform, shared) { boundaries++ }
        original.resume()
        original.refresh()
        original.invokeFromSettings(original.current, REQUEST_NOTIFICATIONS) { true }
        val lost = requireNotNull(original.pending)
        val late = platform.launches.single()

        val replacement = RuntimeAuthorizationController(platform, shared) { boundaries++ }
        original.destroy()
        replacement.resume()
        assertTrue(replacement.current.busy)
        replacement.pause()
        replacement.retryFromSettings(replacement.current) { true }
        replacement.resume()
        platform.foreground = false
        replacement.retryFromSettings(replacement.current) { true }
        assertEquals(lost, replacement.pending)
        assertEquals(0, boundaries)

        platform.foreground = true
        replacement.retryFromSettings(replacement.current) { true }
        assertFalse(replacement.current.busy)
        assertEquals(listOf(lost), platform.retirements)
        assertEquals(listOf(REQUEST_NOTIFICATIONS), platform.launches.map { it.action })
        replacement.invokeFromSettings(replacement.current, APP_NOTIFICATION_SETTINGS) { true }
        val newer = replacement.current
        late.returned()
        replacement.returned(lost)
        assertSame(newer, replacement.current)
        assertEquals(1, boundaries)
        platform.launches.last().returned()
        assertEquals(2, boundaries)
        assertFalse(replacement.current.busy)
    }

    @Test
    fun `synchronous launch result sees submitted history and enters advisory boundary once`() {
        val platform = Platform(35)
        var boundaries = 0
        val controller = platform.openSettings { boundaries++ }
        platform.synchronousResult = true
        controller.invokeFromSettings(controller.current, REQUEST_NOTIFICATIONS) { true }
        assertEquals(APP_NOTIFICATION_SETTINGS, controller.current.facts.notificationAction)
        assertEquals(1, boundaries)
        assertFalse(controller.current.busy)
        platform.launches.single().returned()
        assertEquals(1, boundaries)
    }

    @Test
    fun `external return observes platform changes without consuming a legitimately pending result`() {
        val platform = Platform(35)
        var boundaries = 0
        val controller = platform.openSettings { boundaries++ }
        controller.invokeFromSettings(controller.current, EXACT_ALARM_SETTINGS) { true }
        platform.exact = true
        controller.refresh()
        assertNull(controller.current.facts.exactAlarmAction)
        assertEquals(0, boundaries)
        controller.windowFocusReturned()
        assertEquals(1, boundaries)
        assertTrue(controller.current.busy)
        controller.resume()
        assertEquals(1, boundaries)
        platform.launches.single().returned()
        assertEquals(1, boundaries)
        assertFalse(controller.current.busy)
    }

    @Test
    fun `explicit check retries synchronization after a previous observation of the pending interaction`() {
        val platform = Platform(35)
        var boundaries = 0
        val controller = platform.openSettings { boundaries++ }
        controller.invokeFromSettings(controller.current, EXACT_ALARM_SETTINGS) { true }
        val interaction = requireNotNull(controller.pending)
        platform.exact = true
        controller.windowFocusReturned()
        assertEquals(1, boundaries)

        controller.retryFromSettings(controller.current) { true }
        assertEquals(2, boundaries)
        assertEquals(listOf(interaction), platform.retirements)
        assertNull(controller.pending)
        platform.launches.single().returned()
        assertEquals(2, boundaries)
    }

    @Test
    fun `explicit check synchronizes recovered capability facts without a pending interaction`() {
        val platform = Platform(35)
        platform.failCapabilities = true
        var boundaries = 0
        val controller = platform.openSettings { boundaries++ }
        val retry = controller.current
        assertNull(controller.pending)

        platform.failCapabilities = false
        platform.granted = true
        platform.exact = true
        controller.retryFromSettings(retry) { false }
        assertSame(retry, controller.current)
        assertEquals(0, boundaries)

        controller.retryFromSettings(retry) { true }
        assertEquals(RuntimeAvailability.AVAILABLE, controller.current.facts.capabilities.notifications.delivery)
        assertEquals(RuntimeAuthorization.AUTHORIZED, controller.current.facts.capabilities.exactAlarmAuthorization)
        assertEquals(1, boundaries)
        controller.retryFromSettings(retry) { true }
        controller.windowFocusReturned()
        assertEquals(1, boundaries)
        assertTrue(platform.launches.isEmpty())
    }

    @Test
    fun `changed platform facts and stale publications require a new deliberate action`() {
        val platform = Platform(35)
        val controller = platform.openSettings()
        val published = controller.current
        platform.exact = true
        controller.invokeFromSettings(published, EXACT_ALARM_SETTINGS) { true }
        assertNull(controller.current.facts.exactAlarmAction)
        controller.invokeFromSettings(published, REQUEST_NOTIFICATIONS) { true }
        assertTrue(platform.launches.isEmpty())

        val beforeEqualRefresh = controller.current
        controller.refresh()
        assertNotSame(beforeEqualRefresh, controller.current)
        controller.invokeFromSettings(beforeEqualRefresh, REQUEST_NOTIFICATIONS) { true }
        assertTrue(platform.launches.isEmpty())
    }

    @Test
    fun `pending and obsolete callbacks cannot start or settle a second interaction`() {
        val platform = Platform(36)
        val controller = platform.openSettings()
        val old = controller.current
        controller.invokeFromSettings(old, REQUEST_NOTIFICATIONS) { true }
        controller.invokeFromSettings(old, REQUEST_NOTIFICATIONS) { true }
        controller.invokeFromSettings(controller.current, EXACT_ALARM_SETTINGS) { true }
        val permission = platform.launches.single()
        platform.granted = true
        permission.returned()
        assertEquals(RuntimeAuthorization.AUTHORIZED, controller.current.facts.capabilities.notifications.permission)
        assertEquals(1, platform.launches.size)

        controller.invokeFromSettings(controller.current, EXACT_ALARM_SETTINGS) { true }
        val exact = platform.launches.last()
        val pending = controller.current
        permission.returned()
        assertSame(pending, controller.current)
        exact.returned()
        val unchanged = controller.current
        assertEquals(EXACT_ALARM_SETTINGS, unchanged.facts.exactAlarmAction)
        exact.returned()
        assertSame(unchanged, controller.current)
        assertEquals(listOf(REQUEST_NOTIFICATIONS, EXACT_ALARM_SETTINGS), platform.launches.map { it.action })
    }

    @Test
    fun `route departure pause and losing foreground prevent new launches but a result can refresh off route`() {
        val platform = Platform(35)
        val controller = platform.openSettings()
        val original = controller.current
        controller.invokeFromSettings(original, REQUEST_NOTIFICATIONS) { false }
        platform.foreground = false
        controller.invokeFromSettings(original, REQUEST_NOTIFICATIONS) { true }
        platform.foreground = true
        controller.pause()
        controller.invokeFromSettings(original, REQUEST_NOTIFICATIONS) { true }
        controller.resume()
        controller.invokeFromSettings(original, REQUEST_NOTIFICATIONS) { true }
        assertTrue(platform.launches.isEmpty())

        controller.invokeFromSettings(controller.current, REQUEST_NOTIFICATIONS) { true }
        controller.pause()
        platform.granted = true
        platform.launches.single().returned()
        assertEquals(RuntimeAvailability.AVAILABLE, controller.current.facts.capabilities.notifications.delivery)
        assertNull(controller.current.facts.notificationAction)
        controller.invokeFromSettings(controller.current, EXACT_ALARM_SETTINGS) { false }
        assertEquals(1, platform.launches.size)
    }

    @Test
    fun `a recreated owner reconnects pending interaction without a launch and retired owner ignores a result`() {
        val platform = Platform(35)
        val old = platform.openSettings()
        old.invokeFromSettings(old.current, REQUEST_NOTIFICATIONS) { true }
        val savedInteraction = requireNotNull(old.pending).copy()
        val lastOldPublication = old.current
        old.destroy()
        val recreated = RuntimeAuthorizationController(platform, RuntimeAuthorizationPending(savedInteraction))
        recreated.resume()
        assertTrue(recreated.current.busy)
        assertEquals(1, platform.launches.size)
        platform.launches.single().returned()
        assertSame(lastOldPublication, old.current)
        assertTrue(recreated.current.busy)
        platform.granted = true
        recreated.returned(savedInteraction)
        assertFalse(recreated.current.busy)
        assertEquals(RuntimeAuthorization.AUTHORIZED, recreated.current.facts.capabilities.notifications.permission)
    }

    private val RuntimeAuthorizationController.current: RuntimeCapabilityPublication
        get() = requireNotNull(state.value)

    @Test
    fun `native window admission updates independently of the capability publication`() {
        val platform = Platform(33).apply { foreground = false }
        val controller = RuntimeAuthorizationController(platform)
        controller.resume()
        assertNull(controller.contextualWindowReady.value)
        assertNull(controller.prepareContextualNotification())
        assertNull(controller.state.value)

        platform.foreground = true
        controller.windowFocusReturned()
        val firstWindow = requireNotNull(controller.contextualWindowReady.value)
        assertNull(controller.state.value)
        assertEquals(REQUEST_NOTIFICATIONS, controller.prepareContextualNotification()?.facts?.notificationAction)

        controller.windowFocusLost()
        assertNull(controller.contextualWindowReady.value)
        controller.windowFocusReturned()
        assertFalse(controller.ownsContextualWindow(firstWindow))
        assertTrue(controller.ownsContextualWindow(requireNotNull(controller.contextualWindowReady.value)))
        controller.pause()
        controller.windowFocusReturned()
        assertNull(controller.contextualWindowReady.value)
    }

    @Test
    fun `equivalent refresh preserves contextual ownership and a transient unknown retires it`() {
        val platform = Platform(35)
        val controller = platform.openSettings()
        val expected = requireNotNull(controller.prepareContextualNotification())
        val window = requireNotNull(controller.contextualWindowReady.value)
        controller.refresh()
        assertTrue(controller.current !== expected)
        assertTrue(controller.ownsContextualRequest(expected, window))

        platform.failRationale = true
        controller.refresh()
        assertTrue(controller.current.facts.contextualInspectionUnknown)
        assertFalse(controller.ownsContextualRequest(expected, window))
        platform.failRationale = false
        controller.refresh()
        assertEquals(ContextualNotificationResult.RETIRED, controller.invokeContextualNotification(expected) { true })
        assertNull(controller.pending)
        assertTrue(platform.launches.isEmpty())

        val current = requireNotNull(controller.prepareContextualNotification())
        assertTrue(controller.ownsContextualRequest(current, window))
        assertEquals(ContextualNotificationResult.SUBMITTED, controller.invokeContextualNotification(current) { true })
        assertEquals(REQUEST_NOTIFICATIONS, controller.pending?.action)
    }

    @Test
    fun `only the current Activity publishes foreground evidence and focus loss removes its route`() {
        val platform = Platform(35)
        val continuity = RuntimeAuthorizationPending()
        val first = RuntimeAuthorizationController(platform, continuity)
        first.resume()
        first.updateTimerJourney("old")
        assertEquals("old", first.timerAccess.value?.foregroundJourney)
        assertEquals(false, first.timerAccess.value?.rationale)
        first.windowFocusLost()
        platform.showRationale = true
        first.refresh()
        assertNull(first.timerAccess.value?.foregroundJourney)
        assertNull(first.timerAccess.value?.rationale)

        val second = RuntimeAuthorizationController(platform, continuity)
        second.resume()
        second.updateTimerJourney("new")
        first.updateTimerJourney("obsolete")
        first.windowFocusReturned()
        first.destroy()
        assertNull(first.timerAccess.value)
        assertEquals("new", second.timerAccess.value?.foregroundJourney)
        assertEquals(true, second.timerAccess.value?.rationale)
    }

    @Test
    fun `contextual action shares pending owner and never follows changed routing to Settings`() {
        val platform = Platform(35)
        val controller = platform.openSettings()
        val first = requireNotNull(controller.prepareContextualNotification())
        assertEquals(ContextualNotificationResult.RETIRED, controller.invokeContextualNotification(first) { false })
        platform.granted = true
        val inapplicable = controller.invokeContextualNotification(first) { true }
        assertEquals(ContextualNotificationResult.INAPPLICABLE, inapplicable)
        assertTrue(platform.launches.isEmpty())

        platform.granted = false
        val second = requireNotNull(controller.prepareContextualNotification())
        controller.invokeFromSettings(second, EXACT_ALARM_SETTINGS) { true }
        assertNull(controller.prepareContextualNotification())
        val blocked = controller.invokeContextualNotification(second) { true }
        assertEquals(ContextualNotificationResult.RETIRED, blocked)
        platform.launches.single().returned()

        val request = requireNotNull(controller.prepareContextualNotification())
        assertEquals(ContextualNotificationResult.SUBMITTED, controller.invokeContextualNotification(request) { true })
        assertEquals(listOf(EXACT_ALARM_SETTINGS, REQUEST_NOTIFICATIONS), platform.launches.map { it.action })
        platform.launches.last().returned()
        val settingsOnly = requireNotNull(controller.prepareContextualNotification())
        val retired = controller.invokeContextualNotification(settingsOnly) { true }
        assertEquals(ContextualNotificationResult.RETIRED, retired)
        assertEquals(APP_NOTIFICATION_SETTINGS, settingsOnly.facts.notificationAction)
        assertEquals(2, platform.launches.size)
        controller.invokeFromSettings(settingsOnly, APP_NOTIFICATION_SETTINGS) { true }
        assertEquals(APP_NOTIFICATION_SETTINGS, platform.launches.last().action)
    }

    private class RequestHistory(
        var submitted: Boolean = false,
    )

    private data class Launch(
        val action: RuntimeAuthorizationAction,
        val returned: () -> Unit,
    )

    private class Platform(
        api: Int,
        private val history: RequestHistory = RequestHistory(),
    ) : RuntimeAuthorizationPlatform {
        var granted = false
        var exact = false
        var appEnabled = true
        var showRationale = false
        var failRationale = false
        var foreground = true
        var failCapabilities = false
        var channel = RuntimeNotificationChannelAvailability.AVAILABLE
        var launchFailure: RuntimeException? = null
        var rejectLaunch: (() -> RuntimeException)? = null
        var synchronousResult = false
        val launches = mutableListOf<Launch>()
        val retirements = mutableListOf<RuntimeAuthorizationInteraction>()
        private val reader =
            AndroidRuntimeCapabilityReader(
                api,
                object : RuntimeCapabilityPlatform {
                    override fun notificationPermissionGranted() = inspect(granted)

                    override fun appNotificationsEnabled() = inspect(appEnabled)

                    override fun runtimeNotificationChannel() = inspect(channel)

                    override fun exactAlarmSchedulingAllowed() = inspect(exact)
                },
            )

        fun openSettings(onAuthorizationBoundary: () -> Unit = {}) =
            RuntimeAuthorizationController(this, onAuthorizationBoundary = onAuthorizationBoundary).also {
                it.resume()
                it.refresh()
            }

        override fun readCapabilities() = reader.read()

        override fun notificationRationale(): Boolean {
            check(!failRationale)
            return showRationale
        }

        override fun notificationRequestSubmitted() = history.submitted

        override fun recordNotificationRequest() {
            history.submitted = true
        }

        override fun canLaunch() = foreground

        override fun launch(
            interaction: RuntimeAuthorizationInteraction,
            onReturn: () -> Unit,
        ) {
            launchFailure?.let { throw it }
            rejectLaunch?.let { throw it() }
            launches += Launch(interaction.action, onReturn)
            if (synchronousResult) onReturn()
        }

        override fun retire(interaction: RuntimeAuthorizationInteraction) {
            retirements += interaction
        }

        private fun <T> inspect(value: T): T {
            check(!failCapabilities)
            return value
        }
    }
}
