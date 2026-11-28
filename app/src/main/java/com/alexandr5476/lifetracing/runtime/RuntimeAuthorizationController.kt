package com.alexandr5476.lifetracing.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

internal enum class RuntimeAuthorizationAction {
    REQUEST_NOTIFICATIONS,
    APP_NOTIFICATION_SETTINGS,
    RUNTIME_CHANNEL_SETTINGS,
    EXACT_ALARM_SETTINGS,
}

internal enum class NotificationRequestRoute {
    REQUEST,
    SETTINGS,
    UNKNOWN,
}

internal enum class ContextualNotificationResult {
    SUBMITTED,
    INAPPLICABLE,
    RETIRED,
    FAILED,
}

internal data class RuntimeCapabilityFacts(
    val capabilities: RuntimeCapabilities,
    val notificationRequestRoute: NotificationRequestRoute? = null,
) {
    val notificationAction: RuntimeAuthorizationAction?
        get() {
            val notifications = capabilities.notifications
            return when {
                notifications.permission == RuntimeAuthorization.UNAUTHORIZED ->
                    if (notificationRequestRoute == NotificationRequestRoute.REQUEST) {
                        RuntimeAuthorizationAction.REQUEST_NOTIFICATIONS
                    } else {
                        RuntimeAuthorizationAction.APP_NOTIFICATION_SETTINGS
                    }
                notifications.appNotifications == RuntimeAvailability.UNAVAILABLE ->
                    RuntimeAuthorizationAction.APP_NOTIFICATION_SETTINGS
                notifications.channel == RuntimeNotificationChannelAvailability.BLOCKED ->
                    RuntimeAuthorizationAction.RUNTIME_CHANNEL_SETTINGS
                else -> null
            }
        }

    val exactAlarmAction: RuntimeAuthorizationAction?
        get() =
            RuntimeAuthorizationAction.EXACT_ALARM_SETTINGS.takeIf {
                capabilities.exactAlarmAuthorization == RuntimeAuthorization.UNAUTHORIZED
            }

    val notificationInspectionFailed: Boolean
        get() =
            capabilities.notifications.permission == RuntimeAuthorization.UNKNOWN ||
                capabilities.notifications.appNotifications == RuntimeAvailability.UNKNOWN ||
                capabilities.notifications.channel == RuntimeNotificationChannelAvailability.UNKNOWN ||
                notificationRequestRoute == NotificationRequestRoute.UNKNOWN

    fun offers(action: RuntimeAuthorizationAction) = action == notificationAction || action == exactAlarmAction
}

// An action captures this specific publication, even if a later platform read reports equal facts.
internal class RuntimeCapabilityPublication(
    val facts: RuntimeCapabilityFacts,
    val pendingAction: RuntimeAuthorizationAction?,
    val failedAction: RuntimeAuthorizationAction?,
) {
    val busy: Boolean get() = pendingAction != null
}

internal data class RuntimeAuthorizationInteraction(
    val id: String,
    val action: RuntimeAuthorizationAction,
)

internal class RuntimeAuthorizationPending(
    var interaction: RuntimeAuthorizationInteraction? = null,
) {
    // The retained state can move to a replacement without retaining the previous controller.
    var owner: Any? = null
}

internal interface RuntimeAuthorizationPlatform {
    fun readCapabilities(): RuntimeCapabilities

    fun notificationRationale(): Boolean

    fun notificationRequestSubmitted(): Boolean

    fun recordNotificationRequest()

    fun canLaunch(): Boolean

    fun launch(
        interaction: RuntimeAuthorizationInteraction,
        onReturn: () -> Unit,
    )

    fun retire(interaction: RuntimeAuthorizationInteraction)
}

/** Activity-owned and main-thread confined. Results admit advisory synchronization only. */
@Suppress("TooManyFunctions") // One owner handles lifecycle, Settings admission, and results.
internal class RuntimeAuthorizationController(
    private val platform: RuntimeAuthorizationPlatform,
    private val pendingState: RuntimeAuthorizationPending = RuntimeAuthorizationPending(),
    private val onAuthorizationBoundary: () -> Unit = {},
) {
    private val owner = Any().also { pendingState.owner = it }
    private val publication = MutableStateFlow<RuntimeCapabilityPublication?>(null)
    val state = publication.asStateFlow()
    private val windowReady = MutableStateFlow(false)
    val contextualWindowReady = windowReady.asStateFlow()

    val pending: RuntimeAuthorizationInteraction? get() = pendingState.interaction.takeIf { isOwner() }

    @Volatile private var resumed = false

    @Volatile private var destroyed = false

    private var boundaryCapabilities: RuntimeCapabilities? = null
    private var synchronizedInteraction: RuntimeAuthorizationInteraction? = null

    @Volatile var timerJourney: String? = null

    val timerAccess =
        TimerNotificationOpportunity.ActivityAccess(
            { if (destroyed) null else platform.notificationRationale() },
            { timerJourney.takeIf { ownsContextualInteraction() } },
        )

    fun resume() {
        resumed = true
        refreshAfterForeground(forcePublication = true)
        windowReady.value = hasForegroundWindow()
    }

    fun pause() {
        resumed = false
        windowReady.value = false
    }

    fun destroy() {
        pause()
        destroyed = true
        if (pendingState.owner === owner) pendingState.owner = null
    }

    fun refresh(clearFailure: Boolean = false) {
        if (isOwner()) publish(readFacts(), publication.value?.failedAction.takeUnless { clearFailure })
    }

    fun windowFocusReturned() {
        if (resumed) {
            refreshAfterForeground(forcePublication = false)
            windowReady.value = hasForegroundWindow()
        }
    }

    fun windowFocusLost() {
        windowReady.value = false
    }

    private fun canInvoke(expected: RuntimeCapabilityPublication): Boolean = pending == null && canRetry(expected)

    fun canRetry(expected: RuntimeCapabilityPublication): Boolean =
        publication.value === expected && hasForegroundWindow()

    fun ownsContextualInteraction(): Boolean = isOwner() && resumed

    private fun hasForegroundWindow(): Boolean = ownsContextualInteraction() && platform.canLaunch()

    fun prepareContextualNotification(): RuntimeCapabilityPublication? {
        if (pending != null || !hasForegroundWindow()) return null
        val facts = readFacts()
        if (publication.value?.facts != facts) publish(facts, publication.value?.failedAction)
        return publication.value
    }

    fun invokeContextualNotification(
        expected: RuntimeCapabilityPublication,
        ownsPresentation: () -> Boolean,
    ): ContextualNotificationResult {
        if (!ownsPresentation() ||
            !canInvoke(expected) ||
            expected.facts.notificationRequestRoute != NotificationRequestRoute.REQUEST
        ) {
            return ContextualNotificationResult.RETIRED
        }
        val actual = readFacts()
        return when {
            !ownsPresentation() || !canInvoke(expected) -> ContextualNotificationResult.RETIRED
            actual.notificationRequestRoute != NotificationRequestRoute.REQUEST -> {
                publish(actual, expected.failedAction)
                if (actual.contextualInspectionUnknown) {
                    ContextualNotificationResult.RETIRED
                } else {
                    ContextualNotificationResult.INAPPLICABLE
                }
            }
            start(RuntimeAuthorizationAction.REQUEST_NOTIFICATIONS, actual) -> ContextualNotificationResult.SUBMITTED
            else -> ContextualNotificationResult.FAILED
        }
    }

    fun retryFromSettings(
        expected: RuntimeCapabilityPublication,
        ownsRoute: () -> Boolean,
    ) {
        if (!ownsRoute() || !canRetry(expected)) return
        val retired = pending
        if (retired != null) {
            // A foreground user can recover a launch whose result Android may never deliver.
            pendingState.interaction = null
            platform.retire(retired)
        }
        val facts = readFacts()
        publish(facts)
        if (retired != null) {
            // An explicit check can recover an advisory effect from an earlier observation.
            synchronizedInteraction = null
            synchronizeReturn(retired, facts.capabilities)
        }
    }

    fun invokeFromSettings(
        expected: RuntimeCapabilityPublication,
        action: RuntimeAuthorizationAction,
        ownsRoute: () -> Boolean,
    ) {
        if (!ownsRoute() || !canInvoke(expected) || !expected.facts.offers(action)) return
        val actual = readFacts()
        if (!ownsRoute() || !canInvoke(expected)) return
        if (actual == expected.facts) start(action, actual) else publish(actual, expected.failedAction)
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // Surface platform launch rejection in Settings.
    private fun start(
        action: RuntimeAuthorizationAction,
        actual: RuntimeCapabilityFacts,
    ): Boolean {
        val interaction = RuntimeAuthorizationInteraction(UUID.randomUUID().toString(), action)
        pendingState.interaction = interaction
        publish(actual)
        var launching = true
        var synchronousResult = false
        try {
            platform.launch(interaction) {
                if (launching) synchronousResult = true else returned(interaction)
            }
        } catch (_: RuntimeException) {
            if (pending === interaction) {
                pendingState.interaction = null
                val facts = readFacts()
                publish(facts, action)
                synchronizeChangedCapabilities(facts.capabilities)
            }
            return false
        } finally {
            launching = false
        }
        if (action == RuntimeAuthorizationAction.REQUEST_NOTIFICATIONS) {
            platform.recordNotificationRequest()
        }
        if (synchronousResult) returned(interaction)
        return true
    }

    fun returned(interaction: RuntimeAuthorizationInteraction) {
        if (pending !== interaction) return
        pendingState.interaction = null
        val facts = readFacts()
        publish(facts)
        synchronizeReturn(interaction, facts.capabilities)
    }

    private fun isOwner(): Boolean = !destroyed && pendingState.owner === owner

    private fun refreshAfterForeground(forcePublication: Boolean) {
        if (!isOwner()) return
        val previous = publication.value
        if (previous == null && pending == null) {
            // Foreground can return from an external change even before Settings has been visited.
            synchronizeChangedCapabilities(platform.readCapabilities())
        } else {
            val facts = readFacts()
            if (forcePublication || previous?.facts != facts) publish(facts, previous?.failedAction)
            synchronizeChangedCapabilities(facts.capabilities)
        }
    }

    private fun synchronizeChangedCapabilities(capabilities: RuntimeCapabilities) {
        val previous = boundaryCapabilities
        if (previous != capabilities) {
            boundaryCapabilities = capabilities
            if (previous != null) {
                synchronizedInteraction = pending
                onAuthorizationBoundary()
            }
        }
    }

    private fun synchronizeReturn(
        interaction: RuntimeAuthorizationInteraction,
        capabilities: RuntimeCapabilities,
    ) {
        val alreadySynchronized = synchronizedInteraction === interaction && boundaryCapabilities == capabilities
        synchronizedInteraction = null
        boundaryCapabilities = capabilities
        if (!alreadySynchronized) onAuthorizationBoundary()
    }

    private fun publish(
        facts: RuntimeCapabilityFacts,
        failure: RuntimeAuthorizationAction? = null,
    ) {
        if (boundaryCapabilities == null) boundaryCapabilities = facts.capabilities
        publication.value = RuntimeCapabilityPublication(facts, pending?.action, failure)
    }

    private fun readFacts(): RuntimeCapabilityFacts {
        val capabilities = platform.readCapabilities()
        val requestRoute =
            if (capabilities.notifications.permission == RuntimeAuthorization.UNAUTHORIZED) {
                platform.notificationRoute()
            } else {
                null
            }
        return RuntimeCapabilityFacts(capabilities, requestRoute)
    }
}

internal val RuntimeCapabilityFacts.contextualInspectionUnknown: Boolean
    get() =
        capabilities.notifications.permission == RuntimeAuthorization.UNKNOWN ||
            notificationRequestRoute == NotificationRequestRoute.UNKNOWN

@Suppress("TooGenericExceptionCaught", "SwallowedException") // Rationale inspection is advisory.
private fun RuntimeAuthorizationPlatform.notificationRoute(): NotificationRequestRoute =
    try {
        // A false rationale is also the normal state before the first request. After a submitted
        // request, offer Settings when Android provides no rationale, including after dismissal.
        if (notificationRationale() || !notificationRequestSubmitted()) {
            NotificationRequestRoute.REQUEST
        } else {
            NotificationRequestRoute.SETTINGS
        }
    } catch (_: RuntimeException) {
        NotificationRequestRoute.UNKNOWN
    }
