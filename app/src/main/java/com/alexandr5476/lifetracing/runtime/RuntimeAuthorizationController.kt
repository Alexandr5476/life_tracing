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
    val busy: Boolean,
    val failedAction: RuntimeAuthorizationAction?,
)

internal data class RuntimeAuthorizationInteraction(
    val id: String,
    val action: RuntimeAuthorizationAction,
)

internal class RuntimeAuthorizationPending(
    var interaction: RuntimeAuthorizationInteraction? = null,
)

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
}

/** Activity-owned and main-thread confined. Platform results mark a read boundary only. */
internal class RuntimeAuthorizationController(
    private val platform: RuntimeAuthorizationPlatform,
    private val pendingState: RuntimeAuthorizationPending = RuntimeAuthorizationPending(),
) {
    private val publication = MutableStateFlow<RuntimeCapabilityPublication?>(null)
    val state = publication.asStateFlow()

    val pending: RuntimeAuthorizationInteraction? get() = pendingState.interaction
    private var resumed = false
    private var destroyed = false

    fun resume() {
        resumed = true
        if (publication.value != null || pending != null) refresh()
    }

    fun pause() {
        resumed = false
    }

    fun destroy() {
        pause()
        destroyed = true
    }

    fun refresh() {
        if (!destroyed) publish(readFacts(), publication.value?.failedAction)
    }

    fun canInvoke(expected: RuntimeCapabilityPublication): Boolean =
        resumed && !destroyed && pending == null && publication.value === expected && platform.canLaunch()

    fun invokeFromSettings(
        expected: RuntimeCapabilityPublication,
        action: RuntimeAuthorizationAction,
        ownsRoute: () -> Boolean,
    ) {
        if (!ownsRoute() || !canInvoke(expected) || !expected.facts.offers(action)) return
        val actual = readFacts()
        if (!ownsRoute() || !canInvoke(expected)) return
        if (actual == expected.facts) start(action, actual) else publish(actual)
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // Surface platform launch rejection in Settings.
    private fun start(action: RuntimeAuthorizationAction, actual: RuntimeCapabilityFacts) {
        val interaction = RuntimeAuthorizationInteraction(UUID.randomUUID().toString(), action)
        pendingState.interaction = interaction
        publish(actual)
        try {
            platform.launch(interaction) { returned(interaction) }
        } catch (_: RuntimeException) {
            pendingState.interaction = null
            publish(readFacts(), action)
            return
        }
        if (action == RuntimeAuthorizationAction.REQUEST_NOTIFICATIONS) {
            platform.recordNotificationRequest()
            if (pending == null) refresh() // Also tolerate a launcher delivering a synchronous result.
        }
    }

    fun returned(interaction: RuntimeAuthorizationInteraction) {
        if (destroyed || pending !== interaction) return
        pendingState.interaction = null
        publish(readFacts())
    }

    private fun publish(
        facts: RuntimeCapabilityFacts,
        failure: RuntimeAuthorizationAction? = null,
    ) {
        publication.value = RuntimeCapabilityPublication(facts, pending != null, failure?.takeIf(facts::offers))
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
