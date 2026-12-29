package com.alexandr5476.lifetracing.runtime

import kotlinx.coroutines.CompletableDeferred

/**
 * One package-wide notification ID. Deliver an isolated change immediately. During a burst the
 * next available turn belongs to the latest state, never to an obsolete command or a clock tick.
 * All state transitions, including cancellation, are serialized with the actual framework call.
 */
internal class NotificationDelivery(
    private val elapsed: () -> Long,
    private val after: (Long, () -> Unit) -> Unit,
) {
    private class Update(
        val active: Boolean,
        val send: () -> Unit,
    )

    private var nextPostAt = 0L
    private var pending: Update? = null
    private var wake: CompletableDeferred<Unit>? = null

    @Synchronized
    fun post(
        active: Boolean,
        send: () -> Unit,
    ) {
        pending = Update(active, send)
        if (wake == null) drain()
    }

    @Synchronized
    fun clear(
        activeOnly: Boolean,
        cancel: () -> Unit,
    ) {
        if (!activeOnly || pending?.active == true) pending = null
        cancel()
    }

    /** A cold broadcast keeps the process alive without holding the runtime mutation gate. */
    suspend fun awaitDelivery() {
        synchronized(this) { wake }?.await()
    }

    @Synchronized
    private fun drain() {
        val remaining = nextPostAt - elapsed()
        if (remaining > 0L && pending != null) {
            if (wake == null) wake = CompletableDeferred()
            after(remaining, ::drain)
            return
        }
        val signal = wake
        wake = null
        val update = pending
        pending = null
        try {
            if (update != null) {
                nextPostAt = elapsed() + MIN_POST_INTERVAL_MS
                update.send()
            }
        } finally {
            signal?.complete(Unit)
        }
    }

    private companion object {
        // Leave headroom below the five updates/second quota on the reference Android 15 device.
        const val MIN_POST_INTERVAL_MS = 250L
    }
}
