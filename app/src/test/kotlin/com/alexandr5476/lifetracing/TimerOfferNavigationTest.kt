package com.alexandr5476.lifetracing

import androidx.navigation3.runtime.NavKey
import com.alexandr5476.lifetracing.daily.DailyDateContext
import com.alexandr5476.lifetracing.daily.DailyDateRelation
import com.alexandr5476.lifetracing.runtime.TimerOffer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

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
                    if (read.await()) nav.rememberPresentation(oldDaily, offer.id)
                }
            nav.openLibrary()
            assertFalse(nav.owns(oldDaily))
            nav.removeLibrary()
            assertNotEquals(oldDaily.journey, nav.visit.journey)
            read.complete(true)
            probe.join()
            assertFalse(nav.wasPresented(nav.visit, offer))
            nav.rememberPresentation(nav.visit, offer.id)
            assertTrue(nav.wasPresented(nav.visit, offer))
        }

    @Test
    fun `ineligible Daily context cannot inherit a setup Timer bridge`() {
        var context = today
        val nav = navigation { context }
        nav.openStartActivity()
        val setup = nav.visit
        val offer = TimerOffer(foregroundJourney = setup.journey)
        context = yesterday
        nav.bridgeAcceptedStart(setup, offer, nav::removeStartActivity)
        assertFalse(nav.visit.acceptedOfferId == offer.id)
    }

    @Test
    fun `only the current setup visit can bridge a matching Timer when returning to Today`() {
        var context = yesterday
        val nav = navigation { context }
        nav.openStartActivity()
        val obsolete = nav.visit
        nav.removeStartActivity()
        nav.openStartActivity()
        val oldOffer = TimerOffer(foregroundJourney = obsolete.journey)
        nav.bridgeAcceptedStart(obsolete, oldOffer, nav::removeStartActivity)
        assertFalse(nav.visit.acceptedOfferId == oldOffer.id)

        nav.openStartActivity()
        val current = nav.visit
        val currentOffer = TimerOffer(foregroundJourney = current.journey)
        nav.bridgeAcceptedStart(current, currentOffer) {
            context = today
            nav.removeStartActivity()
        }
        assertTrue(nav.visit.acceptedOfferId == currentOffer.id)
    }

    @Test
    fun `restoring an explanation needs its original temporal context and configuration owner`() {
        val continuity = TimerOfferContinuity()
        val original = navigation(continuity)
        val offer = TimerOffer()
        original.rememberPresentation(original.visit, offer.id)
        original.detach(recreating = true)
        val replacement = navigation(continuity)
        original.detach()
        original.endForegroundVisit()
        assertFalse(original.wasPresented(original.visit, offer))
        assertTrue(replacement.wasPresented(replacement.visit, offer))
        val restarted = navigation()
        assertFalse(restarted.wasPresented(restarted.visit, offer))

        val sameDateAfterReturning = DailyDateContext(today.selectedDate, today.relation)
        val later = navigation(continuity) { sameDateAfterReturning }
        assertFalse(later.wasPresented(later.visit, offer))
    }

    @Test
    fun `ordinary attachment replacement cannot restore an earlier explanation at an equal destination`() {
        val continuity = TimerOfferContinuity()
        val original = navigation(continuity)
        val offer = TimerOffer()
        original.rememberPresentation(original.visit, offer.id)
        original.detach()

        val replacement = navigation(continuity)
        assertTrue(original.last() == replacement.last())
        assertFalse(replacement.wasPresented(replacement.visit, offer))
    }

    @Test
    fun `cover and departure permanently revoke earlier runtime callbacks`() {
        val nav = navigation()
        val visit = nav.visit
        val before = visit.inputAdmission { nav.owns(visit) }
        assertTrue(before())
        val cover = Any()
        visit.coverInput(cover)
        val during = visit.inputAdmission { nav.owns(visit) }
        assertFalse(before())
        assertFalse(during())
        visit.releaseInput(Any())
        assertFalse(during())
        visit.releaseInput(cover)
        val after = visit.inputAdmission { nav.owns(visit) }
        assertFalse(before())
        assertFalse(during())
        assertTrue(after())
        nav.openLibrary()
        nav.removeLibrary()
        assertFalse(after())
    }

    @Test
    fun `only newer navigation in the attached stack supersedes an open from the shade`() {
        val continuity = TimerOfferContinuity()
        val visits = NotificationVisits()
        val original = navigation(continuity)
        original.attach(visits::cancelPending)
        original.openLibrary()
        original.openExpandedLiveSequence("id")
        visits.request()
        val first = requireNotNull(visits.pending)
        original.removeExpandedLiveSequence("id")
        assertFalse(visits.consume(first))

        val replacement = navigation(continuity)
        replacement.attach(visits::cancelPending)
        visits.request()
        val second = requireNotNull(visits.pending)
        original.removeLibrary()
        replacement.dailyDateChanged()
        replacement.endForegroundVisit()
        assertTrue(visits.consume(second))
        assertFalse(visits.consume(second))
    }

    private val today = DailyDateContext(LocalDate.parse("2026-11-29"), DailyDateRelation.TODAY)
    private val yesterday = DailyDateContext(today.selectedDate.minusDays(1), DailyDateRelation.PAST)

    private fun navigation(
        continuity: TimerOfferContinuity = TimerOfferContinuity(),
        context: () -> DailyDateContext = { today },
    ): TimerOfferNavigation =
        TimerOfferNavigation(
            mutableListOf<NavKey>(DailyRoot),
            null,
            continuity,
            dailyDateContext = context,
            ownsActivity = { true },
        ).apply { attach() }
}
