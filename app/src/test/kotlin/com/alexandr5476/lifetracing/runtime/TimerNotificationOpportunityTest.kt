package com.alexandr5476.lifetracing.runtime

import com.alexandr5476.lifetracing.data.persistence.CommittedLiveTimerStart
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorization.AUTHORIZED
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorization.NOT_REQUIRED
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorization.UNAUTHORIZED
import com.alexandr5476.lifetracing.runtime.TimerOpportunityStatus.HANDLED
import com.alexandr5476.lifetracing.runtime.TimerOpportunityStatus.PENDING
import com.alexandr5476.lifetracing.runtime.TimerOpportunityStatus.UNSEEN
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.io.IOException

class TimerNotificationOpportunityTest {
    @Test
    fun `cold first use with no prior request persists an unanswered offer across process loss`() {
        val fixture = Fixture()
        fixture.newProcess().restore()
        assertEquals(UNSEEN, fixture.store.status)

        val cold = fixture.newProcess()
        cold.accepted(first)
        assertEquals(first, cold.state.value?.start)
        assertNull(cold.state.value?.foregroundJourney)
        assertEquals(PENDING, fixture.store.status)

        val restored = fixture.newProcess()
        restored.restore()
        assertNotNull(restored.state.value)
        assertNull(restored.state.value?.start)
        restored.accepted(first)
        restored.accepted(second)
        assertEquals(listOf(PENDING), fixture.store.writes)
        restored.handled()
        restored.restore()
        assertFalse(fixture.submitted)

        val again = fixture.newProcess()
        again.restore()
        again.accepted(first)
        assertNull(again.state.value)
        assertEquals(listOf(PENDING, HANDLED), fixture.store.writes)
    }

    @Test
    fun `already granted or unsupported first use permanently skips even when permission later becomes applicable`() {
        for (permission in listOf(AUTHORIZED, NOT_REQUIRED)) {
            val fixture = Fixture(permission)
            fixture.newProcess().accepted(first)
            assertEquals(HANDLED, fixture.store.status)
            fixture.permission = UNAUTHORIZED
            fixture.newProcess().run {
                accepted(second)
                assertNull(state.value)
            }
        }
    }

    @Test
    fun `prior ordinary request needs current rationale and cold unknown permanently skips`() {
        val cold = Fixture(submitted = true)
        cold.newProcess().accepted(first)
        val fresh = cold.newProcess()
        cold.activity = TimerNotificationOpportunity.ActivityAccess({ true })
        fresh.accepted(second)
        assertEquals(HANDLED, cold.store.status)
        assertNull(fresh.state.value)

        val eligible = Fixture(submitted = true)
        eligible.activity = TimerNotificationOpportunity.ActivityAccess({ true }, { "journey" })
        eligible.newProcess().run {
            accepted(first)
            assertEquals("journey", state.value?.foregroundJourney)
        }
        val ineligible = Fixture(submitted = true)
        ineligible.activity = TimerNotificationOpportunity.ActivityAccess({ false })
        ineligible.newProcess().run {
            accepted(first)
            assertNull(state.value)
        }
        assertEquals(PENDING, eligible.store.status)
        assertEquals(HANDLED, ineligible.store.status)
    }

    @Test
    fun `storage failures preserve bounded evidence and retry without promoting a second use`() {
        val fixture = Fixture()
        val opportunity = fixture.newProcess()
        fixture.store.failingRead = true
        opportunity.accepted(first)
        assertNull(opportunity.state.value)
        fixture.permission = AUTHORIZED
        opportunity.accepted(second)
        fixture.store.failingRead = false
        fixture.store.failingWrite = true
        opportunity.restore()
        assertEquals(first, opportunity.state.value?.start)
        assertEquals(UNSEEN, fixture.store.status)
        fixture.store.failingWrite = false
        opportunity.restore()
        assertEquals(PENDING, fixture.store.status)
        opportunity.handled()
        fixture.store.failingWrite = true
        opportunity.restore()
        opportunity.accepted(second)
        assertNull(opportunity.state.value)
        fixture.store.failingWrite = false
        opportunity.restore()
        assertEquals(HANDLED, fixture.store.status)
    }

    private class Store : TimerOpportunityStore {
        var status = UNSEEN
        var failingRead = false
        var failingWrite = false
        val writes = mutableListOf<TimerOpportunityStatus>()

        override fun read(): TimerOpportunityStatus {
            if (failingRead) throw IOException("read unavailable")
            return status
        }

        override fun write(status: TimerOpportunityStatus) {
            if (failingWrite) throw IOException("write unavailable")
            this.status = status
            writes.add(status)
        }
    }

    private class Fixture(
        var permission: RuntimeAuthorization = UNAUTHORIZED,
        var submitted: Boolean = false,
    ) {
        val store = Store()
        var activity: TimerNotificationOpportunity.ActivityAccess? = null

        fun newProcess() = TimerNotificationOpportunity(store, { permission }, { submitted }, { activity }) {}
    }

    private companion object {
        val first = CommittedLiveTimerStart(ActivityExecutionId("first"))
        val second = CommittedLiveTimerStart(ActivityExecutionId("second"))
    }
}
