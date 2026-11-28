package com.alexandr5476.lifetracing

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavKey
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
    var blockingInput by mutableStateOf(false)
        private set
    private var inputOwner = Any()

    fun blockInput(block: Boolean) {
        if (blockingInput == block) return
        inputOwner = Any()
        blockingInput = block
    }

    fun inputAdmission(isCurrent: () -> Boolean): () -> Boolean {
        val expected = inputOwner
        return { isCurrent() && inputOwner === expected && !blockingInput }
    }
}

/** Navigation3 keeps the saved stack. Every top change synchronously retires the previous visit. */
@Suppress("TooManyFunctions") // List mutations and Timer admission share the same top-of-stack boundary.
internal class TimerOfferNavigation(
    private val savedStack: MutableList<NavKey>,
    private val authorization: RuntimeAuthorizationController?,
    private val admittedOffer: MutableState<String?>,
    private val onCurrentDay: () -> Boolean,
    private val ownsActivity: () -> Boolean,
) : AbstractMutableList<NavKey>() {
    var visit by mutableStateOf(TimerOfferVisit(savedStack.lastOrNull()))
        private set
    private var attached = false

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

    fun attach() {
        attached = true
        publishJourney()
    }

    fun detach() {
        attached = false
        authorization?.updateTimerJourney(null)
    }

    fun owns(expected: TimerOfferVisit): Boolean = attached && visit === expected

    fun ownsRuntime(expected: TimerOfferVisit): Boolean {
        val eligibleRoute = expected.route != TimerOfferRoute.Daily || onCurrentDay()
        return owns(expected) && ownsActivity() && eligibleRoute
    }

    fun bridgeAcceptedStart(
        from: TimerOfferVisit,
        offer: TimerOffer?,
    ) {
        if (offer?.foregroundJourney == from.journey && visit.route == TimerOfferRoute.Daily) {
            visit.acceptedOfferId = offer.id
        }
    }

    fun dailyDateChanged() {
        if (visit.route == TimerOfferRoute.Daily) replaceVisit(visit.destination)
    }

    fun endForegroundVisit() {
        if (visit.route != null) replaceVisit(visit.destination)
    }

    fun rememberAdmission(
        expected: TimerOfferVisit,
        offer: TimerOffer,
    ) {
        if (owns(expected)) admittedOffer.value = offer.id
    }

    fun admitted(offer: TimerOffer): Boolean = admittedOffer.value == offer.id

    private fun destinationChanged() {
        val destination = savedStack.lastOrNull()
        if (destination === visit.destination) return
        replaceVisit(destination)
    }

    private fun replaceVisit(destination: NavKey?) {
        admittedOffer.value = null
        visit = TimerOfferVisit(destination)
        publishJourney()
    }

    private fun publishJourney() {
        if (attached) {
            val route = visit.route
            authorization?.updateTimerJourney(
                visit.journey.takeIf { route != null && (route != TimerOfferRoute.Daily || onCurrentDay()) },
            )
        }
    }
}
