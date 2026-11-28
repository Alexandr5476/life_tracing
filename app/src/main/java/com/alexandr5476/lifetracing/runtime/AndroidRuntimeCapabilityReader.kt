package com.alexandr5476.lifetracing.runtime

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.AlarmManagerCompat
import androidx.core.content.ContextCompat

enum class RuntimeAuthorization {
    NOT_REQUIRED,
    AUTHORIZED,
    UNAUTHORIZED,

    /** Authorization applies on this API, but the platform query failed. */
    UNKNOWN,
    ;

    internal val allowsOperation: Boolean
        get() = this == NOT_REQUIRED || this == AUTHORIZED
}

enum class RuntimeAvailability {
    AVAILABLE,
    UNAVAILABLE,
    UNKNOWN,
}

enum class RuntimeNotificationChannelAvailability {
    AVAILABLE,
    BLOCKED,
    MISSING,
    UNKNOWN,
}

data class RuntimeNotificationCapability(
    val permission: RuntimeAuthorization,
    val appNotifications: RuntimeAvailability,
    val channel: RuntimeNotificationChannelAvailability,
) {
    /** Availability to post through the runtime channel. Android still controls delivery. */
    val delivery: RuntimeAvailability
        get() =
            when {
                permission == RuntimeAuthorization.UNAUTHORIZED ||
                    appNotifications == RuntimeAvailability.UNAVAILABLE ||
                    channel == RuntimeNotificationChannelAvailability.BLOCKED ||
                    channel == RuntimeNotificationChannelAvailability.MISSING -> RuntimeAvailability.UNAVAILABLE
                permission.allowsOperation &&
                    appNotifications == RuntimeAvailability.AVAILABLE &&
                    channel == RuntimeNotificationChannelAvailability.AVAILABLE -> RuntimeAvailability.AVAILABLE
                else -> RuntimeAvailability.UNKNOWN
            }
}

data class RuntimeCapabilities(
    val notifications: RuntimeNotificationCapability,
    /** Ability to request exact alarms, including Android exemptions. Android still controls when they arrive. */
    val exactAlarmAuthorization: RuntimeAuthorization,
)

/** Reads current Android capability facts without retaining state or invoking runtime effects. */
class AndroidRuntimeCapabilityReader internal constructor(
    private val sdkInt: Int,
    private val platform: RuntimeCapabilityPlatform,
) {
    constructor(context: Context) : this(Build.VERSION.SDK_INT, AndroidRuntimeCapabilityPlatform(context))

    fun read(): RuntimeCapabilities = RuntimeCapabilities(readNotifications(), readExactAlarmAuthorization())

    internal fun readNotifications(): RuntimeNotificationCapability =
        RuntimeNotificationCapability(
            permission = readNotificationAuthorization(),
            appNotifications =
                inspect(RuntimeAvailability.UNKNOWN) {
                    if (platform.appNotificationsEnabled()) {
                        RuntimeAvailability.AVAILABLE
                    } else {
                        RuntimeAvailability.UNAVAILABLE
                    }
                },
            channel = inspect(RuntimeNotificationChannelAvailability.UNKNOWN, platform::runtimeNotificationChannel),
        )

    internal fun readNotificationAuthorization(): RuntimeAuthorization =
        readAuthorization(Build.VERSION_CODES.TIRAMISU, platform::notificationPermissionGranted)

    internal fun readExactAlarmAuthorization(): RuntimeAuthorization =
        readAuthorization(Build.VERSION_CODES.S, platform::exactAlarmSchedulingAllowed)

    private fun readAuthorization(
        minimumSdk: Int,
        query: () -> Boolean,
    ): RuntimeAuthorization =
        if (sdkInt < minimumSdk) {
            RuntimeAuthorization.NOT_REQUIRED
        } else {
            inspect(RuntimeAuthorization.UNKNOWN) {
                if (query()) RuntimeAuthorization.AUTHORIZED else RuntimeAuthorization.UNAUTHORIZED
            }
        }

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // A failed platform query is exposed in its own field.
    private inline fun <T> inspect(
        unknown: T,
        query: () -> T,
    ): T =
        try {
            query()
        } catch (_: RuntimeException) {
            unknown
        }
}

internal interface RuntimeCapabilityPlatform {
    fun notificationPermissionGranted(): Boolean

    fun appNotificationsEnabled(): Boolean

    fun runtimeNotificationChannel(): RuntimeNotificationChannelAvailability

    fun exactAlarmSchedulingAllowed(): Boolean
}

private class AndroidRuntimeCapabilityPlatform(
    context: Context,
) : RuntimeCapabilityPlatform {
    private val applicationContext = context.applicationContext
    private val notifications: NotificationManager
        get() = requireNotNull(applicationContext.getSystemService(NotificationManager::class.java))

    override fun notificationPermissionGranted(): Boolean =
        ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    override fun appNotificationsEnabled(): Boolean = notifications.areNotificationsEnabled()

    override fun runtimeNotificationChannel(): RuntimeNotificationChannelAvailability {
        val channel = notifications.getNotificationChannel(AndroidRuntimeNotificationPublisher.CHANNEL_ID)
        return when (channel?.importance) {
            null -> RuntimeNotificationChannelAvailability.MISSING
            NotificationManager.IMPORTANCE_NONE -> RuntimeNotificationChannelAvailability.BLOCKED
            else -> RuntimeNotificationChannelAvailability.AVAILABLE
        }
    }

    override fun exactAlarmSchedulingAllowed(): Boolean {
        val alarms = requireNotNull(applicationContext.getSystemService(AlarmManager::class.java))
        return AlarmManagerCompat.canScheduleExactAlarms(alarms)
    }
}
