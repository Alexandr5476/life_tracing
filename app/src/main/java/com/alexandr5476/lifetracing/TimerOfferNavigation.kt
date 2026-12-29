package com.alexandr5476.lifetracing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.navigation3.runtime.NavKey
import com.alexandr5476.lifetracing.daily.DailyDateContext
import com.alexandr5476.lifetracing.daily.DailyDateRelation
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorizationController
import com.alexandr5476.lifetracing.runtime.TimerOffer
import java.util.UUID

internal class TimerOfferVisit(
    val destination: NavKey?,
) {
    val journey: String = UUID.randomUUID().toString()
    val route =
        when (destination) {
            DailyRoot -> TimerOfferRoute.Daily
            is ExpandedLiveSequenceRoot -> TimerOfferRoute.Expanded(SequenceExecutionId(destination.executionId))
            StartActivityRoot, is PlanExecutionRoot -> TimerOfferRoute.Setup
            else -> null
        }
    var acceptedOfferId by mutableStateOf<String?>(null)

    private class InputOwnership(
        val cover: Any? = null,
    )

    private var input by mutableStateOf(InputOwnership())
    val inputGeneration: Any get() = input
    val blockingInput: Boolean get() = input.cover != null

    fun coverInput(owner: Any) {
        if (!ownsInput(owner)) input = InputOwnership(owner)
    }

    fun releaseInput(owner: Any) {
        if (ownsInput(owner)) input = InputOwnership()
    }

    fun ownsInput(owner: Any): Boolean = input.cover === owner

    fun inputAdmission(isCurrent: () -> Boolean): () -> Boolean {
        val expected = input
        return { isCurrent() && input === expected && expected.cover == null }
    }
}

/** Configuration continuity keeps only the identity of an explanation that reached the UI. */
internal class TimerOfferContinuity : ViewModel() {
    var presented: PresentedTimerOffer? = null
    var owner: Any? = null
}

internal data class PresentedTimerOffer(
    val destination: NavKey?,
    val dateContext: DailyDateContext?,
    val offerId: String,
)

/** Navigation3 keeps the saved stack. Every top change synchronously retires the previous visit. */
@Suppress("TooManyFunctions") // List mutations and Timer admission share the same top-of-stack boundary.
internal class TimerOfferNavigation(
    private val savedStack: MutableList<NavKey>,
    private val authorization: RuntimeAuthorizationController?,
    private val continuity: TimerOfferContinuity,
    private val dailyDateContext: () -> DailyDateContext,
    private val ownsActivity: () -> Boolean,
    private val refreshDailyDateContext: () -> Unit = {},
) : AbstractMutableList<NavKey>() {
    var visit by mutableStateOf(TimerOfferVisit(savedStack.lastOrNull()))
        private set
    private val owner = Any()
    private var onNavigation: (() -> Unit)? = null
    private val attached: Boolean get() = continuity.owner === owner

    override val size: Int get() = savedStack.size

    override fun get(index: Int): NavKey = savedStack[index]

    override fun add(
        index: Int,
        element: NavKey,
    ) {
        savedStack.add(index, element)
        modCount++
        destinationChanged()
    }

    override fun removeAt(index: Int): NavKey =
        savedStack.removeAt(index).also {
            modCount++
            destinationChanged()
        }

    override fun set(
        index: Int,
        element: NavKey,
    ): NavKey = savedStack.set(index, element).also { destinationChanged() }

    fun attach(onNavigation: (() -> Unit)? = null) {
        this.onNavigation = onNavigation
        if (visit.route == TimerOfferRoute.Daily) refreshDailyDateContext()
        continuity.owner = owner
        val presented = continuity.presented
        if (presented != null && !presented.matches(visit)) continuity.presented = null
        publishJourney()
    }

    fun detach(recreating: Boolean = false) {
        onNavigation = null
        if (attached) {
            if (!recreating) continuity.presented = null
            continuity.owner = null
            authorization?.updateTimerJourney(null)
        }
    }

    fun owns(expected: TimerOfferVisit): Boolean = attached && visit === expected

    fun ownsRuntime(expected: TimerOfferVisit): Boolean {
        val eligibleRoute =
            expected.route != TimerOfferRoute.Daily || dailyDateContext().relation == DailyDateRelation.TODAY
        return owns(expected) && ownsActivity() && eligibleRoute
    }

    fun bridgeAcceptedStart(
        from: TimerOfferVisit,
        offer: TimerOffer?,
        transition: () -> Unit,
    ) {
        val bridgeRoute = from.route == TimerOfferRoute.Setup || from.route is TimerOfferRoute.Expanded
        val accepted = offer?.takeIf { bridgeRoute && ownsRuntime(from) && it.foregroundJourney == from.journey }
        transition()
        if (accepted != null && visit.route == TimerOfferRoute.Daily && ownsRuntime(visit)) {
            visit.acceptedOfferId = accepted.id
        }
    }

    fun dailyDateChanged() {
        if (visit.route == TimerOfferRoute.Daily) replaceVisit(visit.destination)
    }

    fun endForegroundVisit() {
        if (visit.route != null) replaceVisit(visit.destination)
    }

    fun rememberPresentation(
        expected: TimerOfferVisit,
        offerId: String,
    ) {
        if (ownsRuntime(expected)) {
            continuity.presented = PresentedTimerOffer(expected.destination, dateContextFor(expected), offerId)
        }
    }

    fun wasPresented(
        expected: TimerOfferVisit,
        offer: TimerOffer,
    ): Boolean =
        ownsRuntime(expected) &&
            continuity.presented?.let { it.offerId == offer.id && it.matches(expected) } == true

    private fun PresentedTimerOffer.matches(expected: TimerOfferVisit): Boolean =
        destination == expected.destination && dateContext === dateContextFor(expected)

    private fun dateContextFor(expected: TimerOfferVisit): DailyDateContext? =
        if (expected.route == TimerOfferRoute.Daily) dailyDateContext() else null

    private fun destinationChanged() {
        val destination = savedStack.lastOrNull()
        if (destination === visit.destination) return
        if (attached) onNavigation?.invoke()
        if (destination === DailyRoot) refreshDailyDateContext()
        replaceVisit(destination)
    }

    private fun replaceVisit(destination: NavKey?) {
        if (attached) continuity.presented = null
        visit = TimerOfferVisit(destination)
        publishJourney()
    }

    private fun publishJourney() {
        if (attached) {
            val eligible =
                visit.route != null &&
                    (visit.route != TimerOfferRoute.Daily || dailyDateContext().relation == DailyDateRelation.TODAY)
            authorization?.updateTimerJourney(visit.journey.takeIf { eligible })
        }
    }
}
