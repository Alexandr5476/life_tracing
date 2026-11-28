package com.alexandr5476.lifetracing

import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavKey
import com.alexandr5476.lifetracing.runtime.TimerOffer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TimerOfferNavigationTest {
    @Test
    fun `an asynchronous read cannot admit on a different visit to the same destination`() =
        runBlocking {
            val nav = navigation()
            val oldDaily = nav.visit
            val offer = TimerOffer()
            val read = CompletableDeferred<Boolean>()
            val probe =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    if (read.await()) nav.rememberAdmission(oldDaily, offer)
                }
            nav.openLibrary()
            assertFalse(nav.owns(oldDaily))
            nav.removeLibrary()
            assertNotEquals(oldDaily.journey, nav.visit.journey)
            read.complete(true)
            probe.join()
            assertFalse(nav.admitted(offer))
            nav.rememberAdmission(nav.visit, offer)
            assertTrue(nav.admitted(offer))
        }

    @Test
    fun `cover and departure permanently revoke earlier runtime callbacks`() {
        val nav = navigation()
        val visit = nav.visit
        val before = visit.inputAdmission { nav.owns(visit) }
        assertTrue(before())
        visit.blockInput(true)
        val during = visit.inputAdmission { nav.owns(visit) }
        assertFalse(before())
        assertFalse(during())
        visit.blockInput(false)
        val after = visit.inputAdmission { nav.owns(visit) }
        assertFalse(before())
        assertFalse(during())
        assertTrue(after())
        nav.openLibrary()
        nav.removeLibrary()
        assertFalse(after())
    }

    private fun navigation(): TimerOfferNavigation =
        TimerOfferNavigation(
            mutableListOf<NavKey>(DailyRoot),
            null,
            mutableStateOf(null),
            onCurrentDay = { true },
            ownsActivity = { true },
        ).apply { attach() }
}
