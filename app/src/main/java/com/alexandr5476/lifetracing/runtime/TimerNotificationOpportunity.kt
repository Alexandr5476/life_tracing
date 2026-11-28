package com.alexandr5476.lifetracing.runtime

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.alexandr5476.lifetracing.LifeTracingApplication
import com.alexandr5476.lifetracing.data.persistence.CommittedLiveTimerStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID

internal enum class TimerOpportunityStatus {
    UNSEEN,
    PENDING,
    HANDLED,
}

internal interface TimerOpportunityStore {
    fun read(): TimerOpportunityStatus

    fun write(status: TimerOpportunityStatus)
}

internal data class TimerOffer(
    val start: CommittedLiveTimerStart? = null,
    val foregroundJourney: String? = null,
    val id: String = UUID.randomUUID().toString(),
)

/** Serialized at the post-commit boundary and accessible only via a foreground runtime journey. */
internal class TimerNotificationOpportunity(
    private val store: TimerOpportunityStore,
    private val permission: () -> RuntimeAuthorization,
    private val requestSubmitted: () -> Boolean,
    private val activityAccess: () -> ActivityAccess? = { null },
    private val onStorageFailure: (Exception) -> Unit = {
        Log.w("RuntimeAuthorization", "Could not access the Timer notification opportunity", it)
    },
) {
    internal data class ActivityAccess(
        val rationale: Boolean?,
        val foregroundJourney: String? = null,
    )

    private val offer = MutableStateFlow<TimerOffer?>(null)
    val state = offer.asStateFlow()
    private val settling = MutableStateFlow(false)
    val settlementInProgress = settling.asStateFlow()
    private var status: TimerOpportunityStatus? = null
    private var dirty = false
    private var unrecorded: Pair<TimerOffer, Boolean>? = null

    @Synchronized
    fun restore() {
        if (status == null) {
            when (readStatus()) {
                TimerOpportunityStatus.UNSEEN ->
                    unrecorded?.let { (candidate, applicable) -> admit(candidate, applicable) }
                TimerOpportunityStatus.PENDING -> offer.value = unrecorded?.first ?: TimerOffer()
                else -> Unit
            }
            if (status != null) unrecorded = null
        }
        persist()
    }

    @Synchronized
    fun accepted(start: CommittedLiveTimerStart) {
        if (status == TimerOpportunityStatus.HANDLED) {
            persist()
            return
        }
        val owner = activityAccess()
        val candidate = TimerOffer(start, owner?.foregroundJourney)
        if (readStatus() == null) {
            if (unrecorded == null) unrecorded = candidate to canOffer(owner)
            return
        }
        if (status == TimerOpportunityStatus.UNSEEN) {
            val deferred = unrecorded
            if (deferred == null) admit(candidate, canOffer(owner)) else admit(deferred.first, deferred.second)
        }
        unrecorded = null
        if (status == TimerOpportunityStatus.PENDING && !settling.value) {
            offer.value = offer.value?.let { candidate.copy(id = it.id) } ?: candidate
        }
        persist()
    }

    /** Claim on the UI thread. The process graph owns the single write across route and Activity disposal. */
    fun settle(scope: CoroutineScope): Job? {
        if (offer.value == null || !settling.compareAndSet(expect = false, update = true)) return null
        return scope.launch(Dispatchers.IO) {
            try {
                handled()
            } finally {
                settling.value = false
            }
        }
    }

    @Synchronized
    fun handled() {
        if (status == TimerOpportunityStatus.PENDING) {
            status = TimerOpportunityStatus.HANDLED
            dirty = true
        }
        persist()
        offer.value = null
    }

    private fun admit(
        candidate: TimerOffer,
        applicable: Boolean,
    ) {
        status = if (applicable) TimerOpportunityStatus.PENDING else TimerOpportunityStatus.HANDLED
        dirty = true
        if (applicable) offer.value = candidate
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // Foreground revalidates temporarily unreadable facts.
    private fun canOffer(owner: ActivityAccess?): Boolean =
        try {
            when (permission()) {
                RuntimeAuthorization.AUTHORIZED, RuntimeAuthorization.NOT_REQUIRED -> false
                RuntimeAuthorization.UNAUTHORIZED -> !requestSubmitted() || (owner != null && owner.rationale != false)
                RuntimeAuthorization.UNKNOWN -> true
            }
        } catch (_: RuntimeException) {
            true
        }

    private fun readStatus(): TimerOpportunityStatus? {
        if (status == null) {
            storage { status = store.read() }
        }
        return status
    }

    private fun persist() {
        if (dirty) {
            storage {
                store.write(checkNotNull(status))
                dirty = false
            }
        }
    }

    private inline fun storage(operation: () -> Unit) {
        try {
            operation()
        } catch (failure: IOException) {
            onStorageFailure(failure)
        } catch (failure: SecurityException) {
            onStorageFailure(failure)
        }
    }

    companion object {
        fun create(context: Context): TimerNotificationOpportunity =
            TimerNotificationOpportunity(
                FileTimerOpportunityStore(File(context.noBackupFilesDir, "timer_notification_opportunity")),
                AndroidRuntimeCapabilityReader(context)::readNotificationAuthorization,
                NotificationRequestHistory.from(context)::wasSubmitted,
                { (context as? LifeTracingApplication)?.timerAuthorizationAccess },
            )
    }
}

internal class FileTimerOpportunityStore(
    file: File,
) : TimerOpportunityStore {
    private val file = AtomicFile(file)

    @Synchronized
    override fun read(): TimerOpportunityStatus =
        try {
            when (file.openRead().use { it.read() }) {
                PENDING -> TimerOpportunityStatus.PENDING
                HANDLED -> TimerOpportunityStatus.HANDLED
                else -> throw IOException("Invalid Timer opportunity marker")
            }
        } catch (missing: FileNotFoundException) {
            if (file.baseFile.exists()) throw missing
            TimerOpportunityStatus.UNSEEN
        }

    @Synchronized
    @Suppress("TooGenericExceptionCaught") // Restore the previous marker on any failed atomic write.
    override fun write(status: TimerOpportunityStatus) {
        val value =
            when (status) {
                TimerOpportunityStatus.PENDING -> PENDING
                TimerOpportunityStatus.HANDLED -> HANDLED
                TimerOpportunityStatus.UNSEEN -> error("The absence of a marker represents first use")
            }
        val output = file.startWrite()
        try {
            output.write(value)
            file.finishWrite(output)
        } catch (failure: Exception) {
            file.failWrite(output)
            throw failure
        }
        if (read() != status) throw IOException("Timer opportunity marker was not replaced")
    }
}

private const val PENDING = 1
private const val HANDLED = 2
