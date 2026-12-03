package com.alexandr5476.lifetracing.runtime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.provider.Settings
import android.util.Log
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.alexandr5476.lifetracing.LifeTracingApplication
import com.alexandr5476.lifetracing.LifeTracingRuntimeGraph
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/** Owns capability presentation and Android result registration for exactly one Activity. */
@Suppress("LongParameterList") // Instrumentation replaces individual Android boundaries in the real Activity adapter.
internal class ActivityRuntimeAuthorization(
    activity: ComponentActivity,
    pendingState: RuntimeAuthorizationPending,
    registry: ActivityResultRegistry = activity.activityResultRegistry,
    readCapabilities: () -> RuntimeCapabilities = AndroidRuntimeCapabilityReader(activity)::read,
    requestHistory: NotificationRequestHistory = NotificationRequestHistory.from(activity),
    rationale: () -> Boolean = {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
    },
    allowsWindowAdmission: () -> Boolean = { true },
    runtimeGraph: () -> LifeTracingRuntimeGraph = { LifeTracingRuntimeGraph.from(activity) },
) : DefaultLifecycleObserver {
    constructor(activity: ComponentActivity, savedState: Bundle?) : this(
        activity,
        ViewModelProvider(activity)[RuntimeAuthorizationContinuity::class.java].restore(savedState),
    )

    private val results = RuntimeAuthorizationResults(activity, registry)
    private val decorView = activity.window.decorView
    val controller =
        RuntimeAuthorizationController(
            object : RuntimeAuthorizationPlatform {
                override fun readCapabilities() = readCapabilities()

                override fun notificationRationale() = rationale()

                override fun notificationRequestSubmitted() = requestHistory.wasSubmitted()

                override fun recordNotificationRequest() = requestHistory.record()

                override fun canLaunch(): Boolean {
                    val active = !activity.isFinishing && !activity.isDestroyed
                    return active && activity.hasWindowFocus() && allowsWindowAdmission()
                }

                override fun launch(
                    interaction: RuntimeAuthorizationInteraction,
                    onReturn: () -> Unit,
                ) = results.launch(interaction, onReturn)

                override fun retire(interaction: RuntimeAuthorizationInteraction) = results.retire(interaction)
            },
            pendingState,
        ) {
            val graph = runtimeGraph()
            graph.scope.launch { graph.coordinator.onAuthorizationBoundary() }
        }
    private val windowFocusListener =
        ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (focused) controller.windowFocusReturned() else controller.windowFocusLost()
        }

    init {
        // Registry keys survive recreation. Registration reconnects a result and never submits a request.
        controller.pending?.let { interaction -> results.restore(interaction) { controller.returned(interaction) } }
        decorView.viewTreeObserver.addOnWindowFocusChangeListener(windowFocusListener)
        activity.lifecycle.addObserver(this)
    }

    override fun onResume(owner: LifecycleOwner) = controller.resume()

    override fun onPause(owner: LifecycleOwner) = controller.pause()

    override fun onDestroy(owner: LifecycleOwner) {
        controller.destroy()
        decorView.viewTreeObserver.removeOnWindowFocusChangeListener(windowFocusListener)
        results.close()
    }

    fun saveState(outState: Bundle) {
        controller.pending?.let {
            outState.putString(INTERACTION_ID, it.id)
            outState.putString(INTERACTION_ACTION, it.action.name)
        }
    }
}

private const val INTERACTION_ID = "runtime.authorization.interaction"
private const val INTERACTION_ACTION = "runtime.authorization.action"

/** Keeps a late result from being superseded by an older saved bundle on configuration change. */
internal class RuntimeAuthorizationContinuity : ViewModel() {
    private var pending: RuntimeAuthorizationPending? = null

    fun restore(savedState: Bundle?): RuntimeAuthorizationPending =
        pending ?: RuntimeAuthorizationPending(savedState?.restoredAuthorizationInteraction()).also { pending = it }
}

private fun Bundle.restoredAuthorizationInteraction(): RuntimeAuthorizationInteraction? {
    val id = getString(INTERACTION_ID)
    val actionName = getString(INTERACTION_ACTION)
    val action = RuntimeAuthorizationAction.entries.find { it.name == actionName }
    return if (id != null && action != null) RuntimeAuthorizationInteraction(id, action) else null
}

/** Installation-local hint. Cleared with app data and excluded from backup and device transfer. */
internal class NotificationRequestHistory(
    private val marker: File,
) {
    @Volatile private var submitted = false

    fun wasSubmitted(): Boolean = submitted || marker.exists()

    fun record() {
        submitted = true
        try {
            marker.createNewFile()
        } catch (exception: IOException) {
            Log.w("RuntimeAuthorization", "Could not persist notification request submission", exception)
        } catch (exception: SecurityException) {
            Log.w("RuntimeAuthorization", "Could not persist notification request submission", exception)
        }
    }

    companion object {
        fun from(context: Context): NotificationRequestHistory =
            (context.applicationContext as? LifeTracingApplication)?.notificationRequestHistory ?: create(context)

        fun create(context: Context): NotificationRequestHistory =
            NotificationRequestHistory(File(context.noBackupFilesDir, "runtime_notification_request_submitted"))
    }
}

/** One registration per interaction keeps duplicate results isolated from later actions. */
private class RuntimeAuthorizationResults(
    private val activity: ComponentActivity,
    private val registry: ActivityResultRegistry,
) {
    private val handler = Handler(activity.mainLooper)
    private var active: Registration? = null

    private class Registration(
        val interaction: RuntimeAuthorizationInteraction,
        var launcher: ActivityResultLauncher<*>? = null,
        var delivered: Boolean = false,
    )

    fun launch(
        interaction: RuntimeAuthorizationInteraction,
        onReturn: () -> Unit,
    ) {
        if (interaction.action == RuntimeAuthorizationAction.REQUEST_NOTIFICATIONS &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            register(interaction, ActivityResultContracts.RequestPermission(), onReturn)
                .submit(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val intent = requireNotNull(runtimeAuthorizationSettingsIntent(interaction.action, activity.packageName))
            // Attempt the actual launch. Package visibility can filter a resolveActivity preflight.
            register(interaction, ActivityResultContracts.StartActivityForResult(), onReturn).submit(intent)
        }
    }

    fun restore(
        interaction: RuntimeAuthorizationInteraction,
        onReturn: () -> Unit,
    ) {
        if (interaction.action == RuntimeAuthorizationAction.REQUEST_NOTIFICATIONS) {
            register(interaction, ActivityResultContracts.RequestPermission(), onReturn)
        } else {
            register(interaction, ActivityResultContracts.StartActivityForResult(), onReturn)
        }
    }

    fun close() {
        active?.launcher?.unregister()
        active = null
    }

    fun retire(interaction: RuntimeAuthorizationInteraction) {
        if (active?.interaction === interaction) close()
    }

    private fun <I, O> register(
        interaction: RuntimeAuthorizationInteraction,
        contract: ActivityResultContract<I, O>,
        onReturn: () -> Unit,
    ): ActivityResultLauncher<I> {
        close()
        val registration = Registration(interaction)
        active = registration
        val launcher =
            registry.register("runtime.authorization:${interaction.id}", contract) {
                if (active === registration && !registration.delivered) {
                    registration.delivered = true
                    // Registration itself can deliver a saved result before returning the launcher.
                    handler.post { if (active === registration) close() }
                    onReturn()
                }
            }
        if (active === registration) registration.launcher = launcher else launcher.unregister()
        return launcher
    }

    private fun <I> ActivityResultLauncher<I>.submit(input: I) {
        var submitted = false
        try {
            launch(input)
            submitted = true
        } finally {
            if (!submitted && active?.launcher === this) close()
        }
    }
}

internal fun runtimeAuthorizationSettingsIntent(
    action: RuntimeAuthorizationAction,
    packageName: String,
): Intent? =
    when (action) {
        RuntimeAuthorizationAction.REQUEST_NOTIFICATIONS -> null
        RuntimeAuthorizationAction.APP_NOTIFICATION_SETTINGS ->
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        RuntimeAuthorizationAction.RUNTIME_CHANNEL_SETTINGS ->
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, AndroidRuntimeNotificationPublisher.CHANNEL_ID)
        RuntimeAuthorizationAction.EXACT_ALARM_SETTINGS ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", packageName, null))
            } else {
                null
            }
    }
