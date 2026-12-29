package com.alexandr5476.lifetracing.runtime

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveRuntime
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineFeedback
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineKind
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity
import com.alexandr5476.lifetracing.domain.availableControls
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeNotificationPublisher.Companion.CHANNEL_ID
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeNotificationPublisher.Companion.NOTIFICATION_ID
import com.alexandr5476.lifetracing.ui.appearance.AppLanguageController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

interface RuntimeNotificationPublisher {
    fun publish(
        runtime: ActiveRuntime?,
        completion: RuntimeDeadlineFeedback?,
    )

    fun canPostRuntimeNotifications(): Boolean

    suspend fun awaitDelivery() = Unit

    /** Refresh current runtime without replaying completion feedback. */
    fun synchronize(runtime: ActiveRuntime?) {
        publish(runtime, null)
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
        if (!canPostRuntimeNotifications()) {
            backend.discardPending()
            return
        }
        if (runtime == null && completion == null) {
            backend.cancel()
        } else {
            backend.post(runtime, completion)
        }
    }

    override fun synchronize(runtime: ActiveRuntime?) {
        if (runtime == null) {
            backend.cancelActive()
        } else {
            publish(runtime, null)
        }
    }

    override fun canPostRuntimeNotifications(): Boolean = backend.canPost()

    override suspend fun awaitDelivery() = backend.awaitDelivery()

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

    fun cancelActive()

    fun discardPending() = Unit

    suspend fun awaitDelivery() = Unit
}

private const val ACTIVE_PROJECTION = "com.alexandr5476.lifetracing.ACTIVE_PROJECTION"

/** Older previews used the ongoing flag. A terminal alert shares the slot without being a control. */
internal fun NotificationManager.hasRuntimeControls(): Boolean =
    activeNotifications.any {
        it.id == NOTIFICATION_ID &&
            it.tag == null &&
            it.notification.channelId == CHANNEL_ID &&
            (it.isOngoing || it.notification.extras.getBoolean(ACTIVE_PROJECTION))
    }

private class AndroidRuntimeNotificationBackend(
    context: Context,
) : RuntimeNotificationBackend {
    private val applicationContext = context.applicationContext
    private val manager = applicationContext.getSystemService(NotificationManager::class.java)
    private val capabilities = AndroidRuntimeCapabilityReader(applicationContext)

    init {
        val display = AppLanguageController.forBackground(applicationContext)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                display.getString(R.string.runtime_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = display.getString(R.string.runtime_notification_channel_description)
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
        val display = AppLanguageController.forBackground(applicationContext)
        val builder =
            NotificationCompat
                .Builder(display, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_runtime_notification)
                .setOnlyAlertOnce(runtime != null)
                .setSilent(true)
                .setShowWhen(false)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
                .setContentIntent(RuntimeNotificationIntents.open(applicationContext))
        if (runtime == null) {
            builder
                .setContentTitle(display.getString(R.string.runtime_notification_due))
                .setContentText(display.getString(R.string.runtime_notification_completed))
                .setAutoCancel(true)
        } else {
            val presentation =
                display.liveNotification(
                    runtime,
                    Instant.ofEpochMilli(System.currentTimeMillis()),
                )
            val expanded =
                when (completion?.deadline?.kind) {
                    RuntimeDeadlineKind.ACTIVITY_TIMER_ZERO, RuntimeDeadlineKind.SEQUENCE_TIMER_ZERO ->
                        presentation.detail + "\n" + display.getString(R.string.runtime_notification_due)
                    else -> presentation.detail
                }
            builder
                .setContentTitle(presentation.title)
                .setContentText(presentation.detail)
                .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            presentation.chronometerAt?.let { at ->
                builder
                    .setWhen(at.toEpochMilli())
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(presentation.countDown)
            }
            val target = RuntimeDisplayIdentity.capture(runtime)
            builder
                .addExtras(Bundle().apply { putBoolean(ACTIVE_PROJECTION, true) })
                .setDeleteIntent(RuntimeNotificationIntents.broadcast(applicationContext, target, null))
            builder.runtimeActions(display, target, runtime.availableControls())
        }
        val notification = builder.build()
        deliveries.post(active = runtime != null) {
            if (canPost()) manager.notify(NOTIFICATION_ID, notification)
        }
    }

    override suspend fun awaitDelivery() = deliveries.awaitDelivery()

    override fun discardPending() = deliveries.clear(activeOnly = false) {}

    override fun cancel() = deliveries.clear(activeOnly = false) { manager.cancel(NOTIFICATION_ID) }

    override fun cancelActive() =
        deliveries.clear(activeOnly = true) {
            if (manager.hasRuntimeControls()) manager.cancel(NOTIFICATION_ID)
        }

    private companion object {
        // A package shares one framework quota across receiver and Activity graph lifetimes.
        // A pending action holds just the application backend and the built notification.
        val scope = CoroutineScope(Dispatchers.IO)
        val deliveries =
            NotificationDelivery(SystemClock::elapsedRealtime) { wait, flush ->
                scope.launch {
                    delay(wait)
                    runtimeEffect("runtime_notification_failed", { Log.w("LifeTracingRuntime", it) }, flush)
                }
            }
    }
}
