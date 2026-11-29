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
    val contextualRequestOwner: Any? = null,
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
    private val windowReady = MutableStateFlow<Any?>(null)
    val contextualWindowReady = windowReady.asStateFlow()

    val pending: RuntimeAuthorizationInteraction? get() = pendingState.interaction.takeIf { isOwner() }

    private var resumed = false
    private var destroyed = false

    private var boundaryCapabilities: RuntimeCapabilities? = null
    private var synchronizedInteraction: RuntimeAuthorizationInteraction? = null

    private var timerJourney: String? = null
    private var timerRationale: Boolean? = null
    private val timerFacts =
        MutableStateFlow<TimerNotificationOpportunity.ActivityAccess?>(
            TimerNotificationOpportunity.ActivityAccess(null),
        )
    val timerAccess = timerFacts.asStateFlow()

    fun updateTimerJourney(journey: String?) {
        if (!isOwner()) return
        timerJourney = journey
        publishTimerAccess()
    }

    fun resume() {
        resumed = true
        refreshAfterForeground(forcePublication = true)
        updateWindowAdmission()
    }

    fun pause() {
        resumed = false
        windowFocusLost()
    }

    fun destroy() {
        pause()
        destroyed = true
        timerFacts.value = null
        if (pendingState.owner === owner) pendingState.owner = null
    }

    fun refresh(clearFailure: Boolean = false) {
        if (isOwner()) publish(readFacts(), publication.value?.failedAction.takeUnless { clearFailure })
    }

    fun windowFocusReturned() {
        if (resumed) {
            refreshAfterForeground(forcePublication = false)
            updateWindowAdmission()
        }
    }

    fun windowFocusLost() {
        windowReady.value = null
        timerRationale = null
        publishTimerAccess()
    }

    private fun updateWindowAdmission() {
        windowReady.value = if (hasForegroundWindow()) windowReady.value ?: Any() else null
        publishTimerAccess()
    }

    private fun publishTimerAccess() {
        timerFacts.value =
            if (isOwner()) {
                val foreground = windowReady.value != null && hasForegroundWindow()
                val foregroundJourney = timerJourney.takeIf { foreground }
                val permissionRequestPending = pending?.action == RuntimeAuthorizationAction.REQUEST_NOTIFICATIONS
                val rationale = timerRationale.takeIf { foreground && !permissionRequestPending }
                TimerNotificationOpportunity.ActivityAccess(rationale, foregroundJourney)
            } else {
                null
            }
    }

    private fun canInvoke(expected: RuntimeCapabilityPublication): Boolean = pending == null && canRetry(expected)

    fun canRetry(expected: RuntimeCapabilityPublication): Boolean =
        publication.value === expected && hasForegroundWindow()

    private fun hasForegroundWindow(): Boolean = isOwner() && resumed && platform.canLaunch()

    fun ownsContextualWindow(window: Any): Boolean = windowReady.value === window && hasForegroundWindow()

    fun ownsContextualRequest(
        expected: RuntimeCapabilityPublication,
        window: Any,
    ): Boolean {
        val requestOwner = expected.contextualRequestOwner ?: return false
        val currentOwner = publication.value?.contextualRequestOwner
        return ownsContextualWindow(window) && pending == null && requestOwner === currentOwner
    }

    fun prepareContextualNotification(): RuntimeCapabilityPublication? {
        if (pending != null || windowReady.value == null || !hasForegroundWindow()) return null
        val facts = readFacts()
        if (publication.value?.facts != facts) publish(facts, publication.value?.failedAction)
        return publication.value
    }

    fun invokeContextualNotification(
        expected: RuntimeCapabilityPublication,
        ownsPresentation: () -> Boolean,
    ): ContextualNotificationResult {
        val window = windowReady.value
        if (window == null || !ownsPresentation() || !ownsContextualRequest(expected, window)) {
            return ContextualNotificationResult.RETIRED
        }
        val actual = readFacts()
        return when {
            !ownsPresentation() || !ownsContextualRequest(expected, window) -> ContextualNotificationResult.RETIRED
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
        } else {
            synchronizeChangedCapabilities(facts.capabilities)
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
            synchronizeChangedCapabilities(readFacts().capabilities)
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
        val contextualOwner =
            if (pending == null && facts.notificationRequestRoute == NotificationRequestRoute.REQUEST) {
                publication.value?.contextualRequestOwner ?: Any()
            } else {
                null
            }
        publication.value = RuntimeCapabilityPublication(facts, pending?.action, failure, contextualOwner)
        publishTimerAccess()
    }

    private fun readFacts(): RuntimeCapabilityFacts {
        val capabilities = platform.readCapabilities()
        timerRationale = null
        val requestRoute =
            if (capabilities.notifications.permission == RuntimeAuthorization.UNAUTHORIZED) {
                readNotificationRoute()
            } else {
                publishTimerAccess()
                null
            }
        return RuntimeCapabilityFacts(capabilities, requestRoute)
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // The Activity can temporarily lose rationale access.
    private fun readNotificationRoute(): NotificationRequestRoute {
        val route =
            try {
                val rationale = platform.notificationRationale()
                val canRequest = rationale || !platform.notificationRequestSubmitted()
                timerRationale = rationale
                if (canRequest) NotificationRequestRoute.REQUEST else NotificationRequestRoute.SETTINGS
            } catch (_: RuntimeException) {
                NotificationRequestRoute.UNKNOWN
            }
        publishTimerAccess()
        return route
    }
}

internal val RuntimeCapabilityFacts.contextualInspectionUnknown: Boolean
    get() =
        capabilities.notifications.permission == RuntimeAuthorization.UNKNOWN ||
            notificationRequestRoute == NotificationRequestRoute.UNKNOWN
