package com.alexandr5476.lifetracing.runtime

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveRuntime
import com.alexandr5476.lifetracing.domain.ActiveSessionKind
import com.alexandr5476.lifetracing.domain.ActiveSessionState
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineFeedback
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeNotificationPublisher.Companion.CHANNEL_ID
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeNotificationPublisher.Companion.NOTIFICATION_ID

interface RuntimeNotificationPublisher {
    fun publish(
        runtime: ActiveRuntime?,
        completion: RuntimeDeadlineFeedback?,
    )

    fun canPostRuntimeNotifications(): Boolean

    /** Refresh current runtime without replaying completion feedback. */
    fun synchronize(runtime: ActiveRuntime?) {
        if (runtime != null) publish(runtime, null)
    }
}

class AndroidRuntimeNotificationPublisher internal constructor(
    private val backend: RuntimeNotificationBackend,
) : RuntimeNotificationPublisher {
    constructor(context: Context) : this(AndroidRuntimeNotificationBackend(context))

    override fun publish(
        runtime: ActiveRuntime?,
        completion: RuntimeDeadlineFeedback?,
    ) {
        if (!canPostRuntimeNotifications()) return
        if (runtime == null && completion == null) {
            backend.cancel()
        } else {
            backend.post(runtime, completion)
        }
    }

    override fun synchronize(runtime: ActiveRuntime?) {
        if (runtime == null) {
            backend.cancelOngoing()
        } else {
            publish(runtime, null)
        }
    }

    override fun canPostRuntimeNotifications(): Boolean = backend.canPost()

    companion object {
        const val CHANNEL_ID = "active_runtime"
        const val NOTIFICATION_ID = 1001
    }
}

/** Non-durable capability and delivery boundary, analogous to RuntimeAlarmBackend. */
internal interface RuntimeNotificationBackend {
    fun canPost(): Boolean

    fun post(
        runtime: ActiveRuntime?,
        completion: RuntimeDeadlineFeedback?,
    )

    fun cancel()

    fun cancelOngoing()
}

private class AndroidRuntimeNotificationBackend(
    context: Context,
) : RuntimeNotificationBackend {
    private val applicationContext = context.applicationContext
    private val manager = applicationContext.getSystemService(NotificationManager::class.java)
    private val capabilities = AndroidRuntimeCapabilityReader(applicationContext)

    init {
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                applicationContext.getString(R.string.runtime_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = applicationContext.getString(R.string.runtime_notification_channel_description)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    override fun canPost(): Boolean = capabilities.readNotifications().delivery == RuntimeAvailability.AVAILABLE

    override fun post(
        runtime: ActiveRuntime?,
        completion: RuntimeDeadlineFeedback?,
    ) {
        val title =
            if (completion != null) {
                R.string.runtime_notification_due
            } else if (runtime?.session?.kind == ActiveSessionKind.SEQUENCE) {
                R.string.runtime_notification_sequence
            } else {
                R.string.runtime_notification_activity
            }
        val state =
            when (runtime?.session?.state) {
                ActiveSessionState.PAUSED -> R.string.runtime_notification_paused
                ActiveSessionState.WAITING_NEXT -> R.string.runtime_notification_waiting
                ActiveSessionState.RUNNING -> R.string.runtime_notification_running
                null -> R.string.runtime_notification_completed
            }
        val notification =
            NotificationCompat
                .Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_runtime_notification)
                .setContentTitle(applicationContext.getString(title))
                .setContentText(applicationContext.getString(state))
                .setOngoing(runtime != null)
                .setOnlyAlertOnce(completion == null)
                .setSilent(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
                .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    override fun cancel() {
        manager.cancel(NOTIFICATION_ID)
    }

    override fun cancelOngoing() {
        // The existing terminal completion is the only non-ongoing projection in this slot.
        val hasOngoing =
            manager.activeNotifications.any {
                it.id == NOTIFICATION_ID && it.tag == null && it.notification.channelId == CHANNEL_ID && it.isOngoing
            }
        if (hasOngoing) cancel()
    }
}
