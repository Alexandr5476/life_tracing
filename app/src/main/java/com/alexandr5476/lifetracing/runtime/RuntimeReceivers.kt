package com.alexandr5476.lifetracing.runtime

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.alexandr5476.lifetracing.LifeTracingRuntimeGraph
import com.alexandr5476.lifetracing.domain.LiveControl
import com.alexandr5476.lifetracing.domain.RuntimeDeadline
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity
import kotlinx.coroutines.launch

internal typealias RuntimeBroadcastLauncher = (Context, RuntimeBroadcastOperation, () -> Unit) -> Unit

class RuntimeDeadlineReceiver internal constructor(
    private val launchBroadcast: RuntimeBroadcastLauncher,
) : BroadcastReceiver() {
    constructor() : this(::launchRuntimeBroadcast)

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val operation = RuntimeBroadcastOperation.deadline(intent)
        if (operation == null) {
            android.util.Log.w(TAG, "malformed_runtime_alarm_ignored")
            return
        }
        val pending = goAsync()
        launchBroadcast(context, operation, pending::finish)
    }
}

class RuntimeNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val operation = RuntimeNotificationIntents.decode(intent) ?: return
        val pending = goAsync()
        launchRuntimeBroadcast(context, operation, pending::finish)
    }
}

open class RuntimeRecoveryReceiver internal constructor(
    private val launchBroadcast: RuntimeBroadcastLauncher,
) : BroadcastReceiver() {
    constructor() : this(::launchRuntimeBroadcast)

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val operation = RuntimeBroadcastOperation.recovery(intent.action) ?: return
        // Device locale changes reach every installed app. Leave a cold database closed if there is no live UI.
        if (operation == RuntimeBroadcastOperation.LanguageChanged && !context.hasPostedControls()) return
        val pending = goAsync()
        launchBroadcast(context, operation, pending::finish)
    }
}

private fun Context.hasPostedControls(): Boolean {
    var posted = false
    runtimeEffect("runtime_notification_failed", { android.util.Log.w(TAG, it) }) {
        posted = getSystemService(NotificationManager::class.java).hasRuntimeControls()
    }
    return posted
}

/** Receivers use this allowlist and dispatch boundary before acquiring the cold runtime graph. */
internal sealed interface RuntimeBroadcastOperation {
    data class Deadline(
        val expected: RuntimeDeadline,
    ) : RuntimeBroadcastOperation

    data class Notification(
        val expected: RuntimeDisplayIdentity,
        val action: LiveControl?,
    ) : RuntimeBroadcastOperation

    data object Boot : RuntimeBroadcastOperation

    data object LanguageChanged : RuntimeBroadcastOperation

    data object TimeChanged : RuntimeBroadcastOperation

    data object Reschedule : RuntimeBroadcastOperation

    suspend fun dispatch(coordinator: AndroidRuntimeCoordinator) {
        when (this) {
            is Deadline -> coordinator.onDeadlineSignal(expected)
            is Notification -> coordinator.onNotification(expected, action)
            Boot -> coordinator.onBootCompleted()
            LanguageChanged -> coordinator.onLanguageChanged()
            TimeChanged -> coordinator.onSystemTimeChanged()
            Reschedule -> coordinator.recoverAndSchedule()
        }
    }

    companion object {
        fun deadline(intent: Intent): RuntimeBroadcastOperation? =
            RuntimeDeadlineIntentCodec.decode(intent)?.let(::Deadline)

        fun recovery(
            action: String?,
            sdkInt: Int = Build.VERSION.SDK_INT,
        ): RuntimeBroadcastOperation? =
            when (action) {
                Intent.ACTION_BOOT_COMPLETED -> Boot
                Intent.ACTION_MY_PACKAGE_REPLACED -> Reschedule
                Intent.ACTION_LOCALE_CHANGED -> LanguageChanged
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> TimeChanged
                AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED ->
                    Reschedule.takeIf { sdkInt >= Build.VERSION_CODES.S }
                else -> null
            }
    }
}

private fun launchRuntimeBroadcast(
    context: Context,
    operation: RuntimeBroadcastOperation,
    finish: () -> Unit,
) {
    launchRuntimeBroadcast(operation, finish) { LifeTracingRuntimeGraph.from(context) }
}

/** The receiver seam retains the real goAsync result and this production coroutine lifetime. */
@Suppress("TooGenericExceptionCaught") // Graph initialization failure must still finish the broadcast.
internal fun launchRuntimeBroadcast(
    operation: RuntimeBroadcastOperation,
    finish: () -> Unit,
    acquireGraph: () -> LifeTracingRuntimeGraph,
) {
    val graph =
        try {
            acquireGraph()
        } catch (error: RuntimeException) {
            finish()
            throw error
        }
    graph.scope.launch {
        finishBroadcast(finish) {
            operation.dispatch(graph.coordinator)
            graph.coordinator.awaitNotificationDelivery()
        }
    }
}

internal suspend fun finishBroadcast(
    finish: () -> Unit,
    block: suspend () -> Unit,
) {
    try {
        block()
    } finally {
        finish()
    }
}

private const val TAG = "LifeTracingRuntime"
