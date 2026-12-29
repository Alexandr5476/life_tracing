package com.alexandr5476.lifetracing.runtime

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NotificationDeliveryTest {
    private var now = 1_000L
    private val writes = mutableListOf<String>()
    private val alarms = ArrayDeque<Pair<Long, () -> Unit>>()
    private val delivery = NotificationDelivery({ now }) { wait, flush -> alarms.add(now + wait to flush) }

    private fun next() {
        val (time, flush) = alarms.removeFirst()
        now = time
        flush()
    }

    @Test
    fun onlyLastProjectionIsSentWithoutDelayingTheFirstOrReschedulingEveryChange() =
        runBlocking {
            delivery.post(true) { writes += "first" }
            assertEquals(listOf("first"), writes)
            repeat(20) { version ->
                delivery.post(true) { writes += "version $version" }
            }
            val broadcast = async(start = CoroutineStart.UNDISPATCHED) { delivery.awaitDelivery() }
            assertFalse(broadcast.isCompleted)
            assertEquals(1, alarms.size)
            next()
            broadcast.await()
            assertEquals(listOf("first", "version 19"), writes)
            assertTrue(alarms.isEmpty())
            now += 1000
            delivery.post(true) { writes += "next" }
            assertEquals("next", writes.last())
            assertTrue(alarms.isEmpty())
        }

    @Test
    fun completionCanClearBothVisibleAndQueuedControlsButNotAnUpcomingTerminalAlert() {
        delivery.post(true) { writes += "active" }
        delivery.post(true) { writes += "obsolete" }
        delivery.clear(activeOnly = true) { writes += "clear" }
        next()
        assertEquals(listOf("active", "clear"), writes)

        delivery.post(true) { writes += "timer" }
        delivery.post(false) { writes += "due" }
        delivery.clear(activeOnly = true) { writes += "clear" }
        next()
        assertEquals(listOf("active", "clear", "timer", "clear", "due"), writes)
    }

    @Test
    fun revocationDropsAllPendingActionsAndTheNextSessionCannotReceiveAnOldUpdate() {
        delivery.post(true) { writes += "active" }
        delivery.post(false) { writes += "old" }
        delivery.clear(activeOnly = false) {}
        next()
        assertEquals(listOf("active"), writes)
        delivery.post(true) { writes += "other" }
        assertEquals(listOf("active", "other"), writes)
    }

    @Test
    fun failedPlatformDeliveryReleasesWaitingReceiverAndDoesNotDisableLaterWork() =
        runBlocking {
            delivery.post(true) {}
            delivery.post(true) { error("Permission changed while posting") }
            val waiting = async(start = CoroutineStart.UNDISPATCHED) { delivery.awaitDelivery() }
            assertFalse(waiting.isCompleted)
            val failure = runCatching { next() }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            waiting.await()
            delivery.post(true) { writes += "recovered" }
            next()
            assertEquals(listOf("recovered"), writes)
        }
}
