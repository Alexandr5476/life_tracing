@file:Suppress("FunctionNaming", "MatchingDeclarationName")

package com.alexandr5476.lifetracing.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorization
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorizationAction
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorizationController
import com.alexandr5476.lifetracing.runtime.RuntimeAvailability
import com.alexandr5476.lifetracing.runtime.RuntimeCapabilityFacts
import com.alexandr5476.lifetracing.runtime.RuntimeCapabilityPublication
import com.alexandr5476.lifetracing.runtime.RuntimeNotificationCapability
import com.alexandr5476.lifetracing.runtime.RuntimeNotificationChannelAvailability
import com.alexandr5476.lifetracing.ui.theme.spacing

internal enum class CapabilitySection(
    val tag: String,
    val title: Int,
    val explanation: Int,
    val retryLabel: Int,
) {
    NOTIFICATIONS(
        "settings-runtime-notifications",
        R.string.settings_runtime_notifications,
        R.string.settings_notification_explanation,
        R.string.settings_check_notifications_again,
    ),
    EXACT_ALARMS(
        "settings-exact-alarms",
        R.string.settings_exact_alarms,
        R.string.settings_exact_alarm_explanation,
        R.string.settings_check_exact_alarms_again,
    ),
    ;

    val actionTag: String get() = "$tag-action"
    val retryTag: String get() = "$tag-retry"

    fun action(facts: RuntimeCapabilityFacts): RuntimeAuthorizationAction? =
        when (this) {
            NOTIFICATIONS -> facts.notificationAction
            EXACT_ALARMS -> facts.exactAlarmAction
        }

    fun needsRetry(facts: RuntimeCapabilityFacts): Boolean =
        when (this) {
            NOTIFICATIONS ->
                facts.notificationInspectionFailed ||
                    facts.capabilities.notifications.channel == RuntimeNotificationChannelAvailability.MISSING
            EXACT_ALARMS -> facts.capabilities.exactAlarmAuthorization == RuntimeAuthorization.UNKNOWN
        }

    fun owns(action: RuntimeAuthorizationAction): Boolean =
        (this == EXACT_ALARMS) == (action == RuntimeAuthorizationAction.EXACT_ALARM_SETTINGS)

    fun offersRetry(publication: RuntimeCapabilityPublication): Boolean =
        needsRetry(publication.facts) ||
            publication.failedAction?.let(::owns) == true ||
            publication.pendingAction?.let(::owns) == true

    fun focusAfterPublication(
        previous: String,
        publication: RuntimeCapabilityPublication?,
    ): String =
        when {
            publication == null || publication.busy -> tag
            previous == actionTag && action(publication.facts) != null -> previous
            previous == retryTag && offersRetry(publication) -> previous
            else -> tag
        }
}

@Composable
internal fun rememberCapabilityPublication(
    controller: RuntimeAuthorizationController?,
    presentation: SettingsPresentation,
): RuntimeCapabilityPublication? {
    var visiblePublication by remember(controller) { mutableStateOf<RuntimeCapabilityPublication?>(null) }
    LaunchedEffect(controller, presentation) {
        if (controller != null && presentation.isCurrent()) {
            controller.state.collect { if (presentation.isCurrent()) visiblePublication = it }
        }
    }
    return visiblePublication
}

@Composable
internal fun RuntimeCapabilitySettings(
    controller: RuntimeAuthorizationController,
    publication: RuntimeCapabilityPublication?,
    presentation: SettingsPresentation,
    focus: SettingsFocus,
) {
    CapabilitySection.entries.forEach { section ->
        Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            Text(
                stringResource(section.title),
                modifier = focus.headingTarget(section.tag),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(stringResource(section.explanation), style = MaterialTheme.typography.bodyMedium)
            if (publication == null) {
                Text(stringResource(R.string.settings_capability_checking))
            } else {
                CapabilityFacts(section, publication, controller, presentation, focus)
            }
        }
    }
}

@Composable
private fun CapabilityFacts(
    section: CapabilitySection,
    publication: RuntimeCapabilityPublication,
    controller: RuntimeAuthorizationController,
    presentation: SettingsPresentation,
    focus: SettingsFocus,
) {
    val facts = publication.facts
    val action = section.action(facts)
    val statuses =
        when (section) {
            CapabilitySection.NOTIFICATIONS -> facts.notificationStatuses()
            CapabilitySection.EXACT_ALARMS -> listOf(facts.capabilities.exactAlarmAuthorization.exactAlarmStatus())
        }
    Column(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        statuses.forEach { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
        val failure = publication.failedAction?.takeIf(section::owns)
        if (failure != null) {
            Text(
                stringResource(failure.failureLabel()),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    val readCurrent = remember(controller) { { controller.state.value ?: controller } }
    val admission = presentation.rememberAdmission(publication, readCurrent)
    val canInteract =
        remember(admission, controller, publication) {
            { admission.isCurrent() && controller.canRetry(publication) }
        }
    // Retire the Material nodes too, so an in-flight press cannot adopt a new callback.
    key(admission) {
        if (action != null) {
            SettingsActionButton(
                canInteract,
                {
                    focus.retainCapabilityFocus(section.actionTag, publication)
                    controller.invokeFromSettings(publication, action, presentation::isCurrent)
                },
                focus.target(section.actionTag, !publication.busy, admission).testTag(section.actionTag),
                enabled = !publication.busy,
            ) {
                Text(stringResource(action.label()))
            }
        }
        if (section.offersRetry(publication)) {
            val retryEnabled = !publication.busy || publication.pendingAction?.let(section::owns) == true
            SettingsActionButton(
                canInteract,
                {
                    focus.retainCapabilityFocus(section.retryTag, publication)
                    controller.retryFromSettings(publication, presentation::isCurrent)
                },
                focus.target(section.retryTag, retryEnabled, admission).testTag(section.retryTag),
                enabled = retryEnabled,
            ) {
                Text(stringResource(section.retryLabel))
            }
        }
    }
}

internal fun RuntimeCapabilityFacts.notificationStatuses(): List<Int> =
    buildList {
        val notifications = capabilities.notifications
        add(notifications.delivery.notificationDeliveryStatus())
        when (notifications.permission) {
            RuntimeAuthorization.NOT_REQUIRED -> add(R.string.settings_notification_permission_not_required)
            RuntimeAuthorization.UNAUTHORIZED -> add(R.string.settings_notification_permission_missing)
            RuntimeAuthorization.AUTHORIZED, RuntimeAuthorization.UNKNOWN -> Unit
        }
        if (notifications.appNotifications == RuntimeAvailability.UNAVAILABLE) {
            add(R.string.settings_app_notifications_disabled)
        }
        addChannelStatus(notifications)
        if (notificationInspectionFailed) add(R.string.settings_notification_inspection_failed)
    }

private fun MutableList<Int>.addChannelStatus(notifications: RuntimeNotificationCapability) {
    when (notifications.channel) {
        RuntimeNotificationChannelAvailability.BLOCKED -> add(R.string.settings_runtime_channel_blocked)
        RuntimeNotificationChannelAvailability.MISSING -> add(R.string.settings_runtime_channel_missing)
        RuntimeNotificationChannelAvailability.AVAILABLE, RuntimeNotificationChannelAvailability.UNKNOWN -> Unit
    }
}

private fun RuntimeAvailability.notificationDeliveryStatus(): Int =
    when (this) {
        RuntimeAvailability.AVAILABLE -> R.string.settings_notification_delivery_available
        RuntimeAvailability.UNAVAILABLE -> R.string.settings_notification_delivery_unavailable
        RuntimeAvailability.UNKNOWN -> R.string.settings_notification_delivery_unknown
    }

internal fun RuntimeAuthorization.exactAlarmStatus(): Int =
    when (this) {
        RuntimeAuthorization.NOT_REQUIRED -> R.string.settings_exact_alarm_not_required
        RuntimeAuthorization.AUTHORIZED -> R.string.settings_exact_alarm_authorized
        RuntimeAuthorization.UNAUTHORIZED -> R.string.settings_exact_alarm_fallback
        RuntimeAuthorization.UNKNOWN -> R.string.settings_exact_alarm_inspection_failed
    }

private fun RuntimeAuthorizationAction.label(): Int =
    when (this) {
        RuntimeAuthorizationAction.REQUEST_NOTIFICATIONS -> R.string.settings_request_notifications
        RuntimeAuthorizationAction.APP_NOTIFICATION_SETTINGS -> R.string.settings_open_app_notification_settings
        RuntimeAuthorizationAction.RUNTIME_CHANNEL_SETTINGS -> R.string.settings_open_runtime_channel_settings
        RuntimeAuthorizationAction.EXACT_ALARM_SETTINGS -> R.string.settings_open_exact_alarm_settings
    }

private fun RuntimeAuthorizationAction.failureLabel(): Int =
    when (this) {
        RuntimeAuthorizationAction.REQUEST_NOTIFICATIONS -> R.string.settings_notification_request_failed
        RuntimeAuthorizationAction.EXACT_ALARM_SETTINGS -> R.string.settings_exact_alarm_settings_failed
        else -> R.string.settings_notification_settings_failed
    }
