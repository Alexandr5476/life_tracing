package com.alexandr5476.lifetracing.runtime

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Process-local platform facts with real Activity ownership and an isolated no-backup marker. */
internal class TimerOfferFixture(
    context: Context,
) : AutoCloseable {
    private val marker = File(context.noBackupFilesDir, "timer-opportunity-test-${UUID.randomUUID()}")
    private val submittedMarker = File(marker.path + "-request")
    private val store = FileTimerOpportunityStore(marker)
    private val requestHistory = NotificationRequestHistory(submittedMarker)
    private var nextWindowAdmission: WindowAdmission? = null
    lateinit var registry: RecordingRegistry
        private set
    lateinit var controller: RuntimeAuthorizationController
        private set

    @Volatile var permission =
        if (Build.VERSION.SDK_INT >= 33) RuntimeAuthorization.UNAUTHORIZED else RuntimeAuthorization.NOT_REQUIRED
    var rationale: Boolean? = false

    @Volatile private var delayedProbe: TimerProbe? = null

    fun holdCurrentTimerProbe(): TimerProbe = TimerProbe().also { delayedProbe = it }

    suspend fun inspectTimer(read: () -> Boolean): Boolean {
        val hasTimer = read()
        val probe = delayedProbe
        if (hasTimer && probe != null) {
            probe.read.complete(Unit)
            withContext(NonCancellable) { probe.release.await() }
            probe.returned.complete(Unit)
        }
        return hasTimer
    }

    class TimerProbe {
        val read = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val returned = CompletableDeferred<Unit>()
    }

    fun createOpportunity(activityAccess: () -> TimerNotificationOpportunity.ActivityAccess?) =
        TimerNotificationOpportunity(store, { permission }, requestHistory::wasSubmitted, activityAccess)

    fun deferNextWindowAdmission(): WindowAdmission = WindowAdmission().also { nextWindowAdmission = it }

    fun createAuthorization(
        activity: ComponentActivity,
        savedState: Bundle?,
    ): ActivityRuntimeAuthorization {
        val admission = nextWindowAdmission
        nextWindowAdmission = null
        return ActivityRuntimeAuthorization(
            activity,
            ViewModelProvider(activity)[RuntimeAuthorizationContinuity::class.java].restore(savedState),
            registry = RecordingRegistry(activity).also { registry = it },
            readCapabilities = {
                RuntimeCapabilities(
                    RuntimeNotificationCapability(
                        permission,
                        RuntimeAvailability.AVAILABLE,
                        RuntimeNotificationChannelAvailability.AVAILABLE,
                    ),
                    RuntimeAuthorization.UNAUTHORIZED,
                )
            },
            requestHistory = requestHistory,
            rationale = { checkNotNull(rationale) { "Rationale inspection is unavailable" } },
            allowsWindowAdmission = { admission?.allowsLaunch() ?: true },
        ).also { controller = it.controller }
    }

    class WindowAdmission {
        @Volatile var observed = false
            private set

        @Volatile private var released = false

        fun allowsLaunch(): Boolean {
            val allowed = released
            if (!allowed) observed = true
            return allowed
        }

        fun release() {
            released = true
        }
    }

    fun submitted() = requestHistory.wasSubmitted()

    fun recordRequest() = requestHistory.record()

    fun status() = store.read()

    fun restoredOffer(): TimerOffer? =
        TimerNotificationOpportunity(FileTimerOpportunityStore(marker), { permission }, ::submitted).run {
            restore()
            state.value
        }

    override fun close() {
        delayedProbe?.release?.complete(Unit)
        for (file in listOf(marker, File(marker.path + ".new"), File(marker.path + ".bak"), submittedMarker)) {
            if (file.exists()) check(file.delete())
        }
    }

    class RecordingRegistry(
        private val activity: ComponentActivity,
    ) : ActivityResultRegistry() {
        var launch: Pair<Int, Intent>? = null
            private set
        var attempts = 0
            private set
        var rejectNext = false

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            attempts++
            if (rejectNext) {
                rejectNext = false
                error("Registry rejected permission launch")
            }
            check(launch == null) { "A second authorization launch was submitted" }
            launch = requestCode to contract.createIntent(activity, input)
        }

        fun dismiss(): Boolean = dispatchResult(checkNotNull(launch).first, Activity.RESULT_CANCELED, null)
    }
}
