package com.alexandr5476.lifetracing.daily

import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.CalendarTemporalContext
import com.alexandr5476.lifetracing.domain.DailyActive
import com.alexandr5476.lifetracing.domain.DailyActiveSequenceState
import com.alexandr5476.lifetracing.domain.DailyQuery
import com.alexandr5476.lifetracing.domain.DailyRead
import com.alexandr5476.lifetracing.domain.PlanEntry
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import com.alexandr5476.lifetracing.domain.WallClock
import com.alexandr5476.lifetracing.domain.canCompleteStep
import com.alexandr5476.lifetracing.live.forRuntime
import com.alexandr5476.lifetracing.runtime.RuntimeMutationGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong

enum class DailyDateRelation {
    PAST,
    TODAY,
    FUTURE,
}

/** Identity of one published date selection and its relation to the current local day. */
internal class DailyDateContext(
    val selectedDate: LocalDate,
    val relation: DailyDateRelation,
)

sealed interface DailyLoadState {
    data object Loading : DailyLoadState

    data class Empty(
        val daily: DailyRead,
    ) : DailyLoadState

    data class Content(
        val daily: DailyRead,
    ) : DailyLoadState

    data class Failure(
        val message: String,
    ) : DailyLoadState
}

sealed interface DailyCommandFailure {
    val message: String

    data class Rejected(
        override val message: String,
    ) : DailyCommandFailure

    data class Coordination(
        override val message: String,
    ) : DailyCommandFailure
}

data class DailyPresentationState(
    val selectedDate: LocalDate,
    val dateRelation: DailyDateRelation,
    val load: DailyLoadState,
    val runtimeDisplayBaseline: RuntimeDisplayBaseline? = null,
    val commandInFlight: Boolean = false,
    val commandFailure: DailyCommandFailure? = null,
    val mayHaveMoreHistory: Boolean = false,
    val revealGeneration: Long = 0,
)

sealed interface DailyAction {
    data class MoreHistory(
        val minimum: Int = 0,
    ) : DailyAction

    data object HistoryChanged : DailyAction

    data object PreviousDay : DailyAction

    data object NextDay : DailyAction

    data class SelectDate(
        val date: LocalDate,
    ) : DailyAction

    data object Today : DailyAction

    data object Retry : DailyAction

    data object Visible : DailyAction

    data object Hidden : DailyAction

    sealed interface Runtime : DailyAction

    data object PauseActivity : Runtime

    data object ResumeActivity : Runtime

    data object FinishActivity : Runtime

    data object PauseSequence : Runtime

    data object ResumeSequence : Runtime

    data class EndPausedSequence(
        val target: RuntimeDisplayIdentity.Sequence,
    ) : Runtime

    data object StartNextSequenceStep : Runtime

    data class CompleteCurrentSequenceStep(
        val occurrenceId: SequenceOccurrenceId,
    ) : Runtime
}

internal sealed interface DailyRuntimeCommand {
    val at: Instant
    val expected: RuntimeDisplayIdentity

    data class PauseActivity(
        val pauseId: ActivityExecutionPauseId,
        override val at: Instant,
        override val expected: RuntimeDisplayIdentity,
    ) : DailyRuntimeCommand

    data class ResumeActivity(
        override val at: Instant,
        override val expected: RuntimeDisplayIdentity,
    ) : DailyRuntimeCommand

    data class FinishActivity(
        override val at: Instant,
        override val expected: RuntimeDisplayIdentity,
    ) : DailyRuntimeCommand

    data class PauseSequence(
        override val at: Instant,
        override val expected: RuntimeDisplayIdentity,
    ) : DailyRuntimeCommand

    data class ResumeSequence(
        override val at: Instant,
        override val expected: RuntimeDisplayIdentity,
    ) : DailyRuntimeCommand

    data class EndPausedSequence(
        override val at: Instant,
        override val expected: RuntimeDisplayIdentity,
    ) : DailyRuntimeCommand

    data class StartNextSequenceStep(
        override val at: Instant,
        override val expected: RuntimeDisplayIdentity,
    ) : DailyRuntimeCommand

    data class CompleteCurrentSequenceStep(
        val occurrenceId: SequenceOccurrenceId,
        override val at: Instant,
        override val expected: RuntimeDisplayIdentity,
    ) : DailyRuntimeCommand
}

internal fun interface LocalDateBoundaryScheduler {
    fun arm(
        now: Instant,
        zoneId: ZoneId,
        exactBoundary: Instant?,
        onBoundary: () -> Unit,
    )

    fun cancel() = Unit
}

internal class CoroutineLocalDateBoundaryScheduler(
    private val scope: CoroutineScope,
) : LocalDateBoundaryScheduler {
    private var job: Job? = null

    @Synchronized
    override fun arm(
        now: Instant,
        zoneId: ZoneId,
        exactBoundary: Instant?,
        onBoundary: () -> Unit,
    ) {
        job?.cancel()
        val boundary = minOf(nextLocalDateBoundary(now, zoneId), exactBoundary ?: Instant.MAX)
        val delayMillis = Duration.between(now, boundary).toMillis().coerceAtLeast(1L)
        job =
            scope.launch {
                delay(delayMillis)
                onBoundary()
            }
    }

    @Synchronized
    override fun cancel() {
        job?.cancel()
        job = null
    }
}

internal fun nextLocalDateBoundary(
    now: Instant,
    zoneId: ZoneId,
): Instant =
    now
        .atZone(zoneId)
        .toLocalDate()
        .plusDays(1)
        .atStartOfDay(zoneId)
        .toInstant()

internal fun nextPlanTemporalBoundary(
    plans: Iterable<PlanEntry>,
    projectionAt: Instant,
    zoneId: ZoneId,
): Instant =
    plans
        .mapNotNull { plan ->
            (plan.target as? PlanTarget.ExactDay)
                ?.takeIf { plan.status == PlanEntryStatus.PLANNED }
                ?.scheduledAt
                ?.plusMillis(1)
                ?.takeIf { it > projectionAt }
        }.minOrNull()
        ?.let { minOf(it, nextLocalDateBoundary(projectionAt, zoneId)) }
        ?: nextLocalDateBoundary(projectionAt, zoneId)

@Suppress("LongParameterList", "TooManyFunctions") // One state holder owns the complete Daily application boundary.
class DailyController internal constructor(
    private val scope: CoroutineScope,
    private val readDaily: suspend (DailyQuery) -> DailyRead,
    private val executeRuntimeCommand: suspend (DailyRuntimeCommand) -> Unit,
    private val coordinateRuntimeStateChanged: suspend () -> Unit,
    private val semanticGeneration: StateFlow<Long>,
    private val displayBaseline: () -> RuntimeDisplayBaseline?,
    private val wallClock: WallClock,
    private val zoneId: () -> ZoneId,
    private val nextPauseId: () -> ActivityExecutionPauseId,
    private val dateBoundaryScheduler: LocalDateBoundaryScheduler,
    private val completedHistoryLimit: Int = DEFAULT_COMPLETED_HISTORY_LIMIT,
    private val mutationGate: RuntimeMutationGate = RuntimeMutationGate(),
) {
    private val loadGeneration = AtomicLong()
    private val commandCaptureLock = Any()
    private var commandReservations = 0
    private var publishedSemantic: Long? = null
    private var publishedZone: ZoneId? = null
    private var publishedDate: LocalDate? = null
    private var routeOwner: Any? = null
    private var validUntil = Instant.MIN

    @Volatile
    private var visible = true

    private var closed = false

    private val initialNow = wallClock.now()
    private val initialToday = initialNow.atZone(zoneId()).toLocalDate()
    private val mutableState =
        MutableStateFlow(
            DailyPresentationState(initialToday, DailyDateRelation.TODAY, DailyLoadState.Loading),
        )
    val state: StateFlow<DailyPresentationState> = mutableState
    internal var dateContext = DailyDateContext(initialToday, DailyDateRelation.TODAY)
        private set
    private val dateContextObservers = mutableSetOf<() -> Unit>()
    private val initialSemanticGeneration = semanticGeneration.value

    private val invalidationJob =
        scope.launch {
            var handled = initialSemanticGeneration
            semanticGeneration.collect { generation ->
                if (generation != handled) {
                    handled = generation
                    if (visible) {
                        refresh()
                    }
                }
            }
        }

    private var historyLimit = completedHistoryLimit

    init {
        require(completedHistoryLimit > 0) { "Daily completed-history limit must be positive" }
        refresh(initialNow)
    }

    fun dispatch(action: DailyAction): Unit =
        synchronized(commandCaptureLock) {
            when (action) {
                is DailyAction.MoreHistory -> {
                    if (mutableState.value.mayHaveMoreHistory) {
                        historyLimit =
                            (
                                historyLimit.toLong() +
                                    maxOf(
                                        completedHistoryLimit,
                                        action.minimum,
                                    )
                            ).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                        refresh(keepCurrentDay = true)
                    }
                }
                DailyAction.PreviousDay -> selectDate(mutableState.value.selectedDate.minusDays(1))
                DailyAction.NextDay -> selectDate(mutableState.value.selectedDate.plusDays(1))
                is DailyAction.SelectDate -> selectDate(action.date)
                DailyAction.Today -> selectDate(today())
                DailyAction.Retry -> refresh()
                DailyAction.HistoryChanged -> refresh(keepCurrentDay = true)
                DailyAction.Visible -> onVisible()
                DailyAction.Hidden -> onHidden()
                is DailyAction.Runtime -> submitRuntimeCommand(action)
            }
        }

    /** Retains a delivered route result as feedback; never retries the committed command. */
    internal fun onCommittedCoordinationFailure(message: String): Unit =
        synchronized(commandCaptureLock) {
            if (!closed) mutableState.update { it.copy(commandFailure = DailyCommandFailure.Coordination(message)) }
        }

    fun onVisible(): Unit =
        synchronized(commandCaptureLock) {
            if (closed) return
            visible = true
            refresh(keepCurrentDay = true)
        }

    internal fun onRouteEntered(owner: Any = this): Unit =
        synchronized(commandCaptureLock) {
            routeOwner = owner
            if (!visible) onVisible()
        }

    internal fun onRouteLeft(owner: Any): Unit =
        synchronized(commandCaptureLock) {
            if (routeOwner === owner) onHidden()
        }

    /** Foreground owners are updated synchronously at the existing temporal publication boundary. */
    internal fun observeDateContext(observer: () -> Unit): () -> Unit {
        synchronized(commandCaptureLock) { dateContextObservers.add(observer) }
        return { synchronized(commandCaptureLock) { dateContextObservers.remove(observer) } }
    }

    internal fun refreshDateContext(): Unit =
        synchronized(commandCaptureLock) {
            val current = mutableState.value
            val next = relation(current.selectedDate, today())
            if (!closed && current.dateRelation != next) {
                if (visible) refresh() else publishTemporalState(current.copy(dateRelation = next))
            }
        }

    fun onHidden(): Unit =
        synchronized(commandCaptureLock) {
            visible = false
            routeOwner = null
            loadGeneration.incrementAndGet()
            dateBoundaryScheduler.cancel()
        }

    fun close(): Unit =
        synchronized(commandCaptureLock) {
            closed = true
            onHidden()
            invalidationJob.cancel()
            dateBoundaryScheduler.cancel()
        }

    internal fun revealActiveToday() {
        synchronized(commandCaptureLock) {
            mutableState.update { it.copy(revealGeneration = it.revealGeneration + 1) }
            selectDate(today())
        }
    }

    internal fun selectDate(date: LocalDate): Unit =
        synchronized(commandCaptureLock) {
            if (mutableState.value.selectedDate != date) historyLimit = completedHistoryLimit
            val current = mutableState.value
            publishTemporalState(
                current.copy(
                    selectedDate = date,
                    dateRelation = relation(date, today()),
                    load = if (current.selectedDate == date) current.load else DailyLoadState.Loading,
                ),
            )
            refresh()
        }

    private fun publishTemporalState(next: DailyPresentationState) {
        if (dateContext.selectedDate != next.selectedDate || dateContext.relation != next.dateRelation) {
            dateContext = DailyDateContext(next.selectedDate, next.dateRelation)
            dateContextObservers.forEach { it() }
        }
        mutableState.value = next
    }

    @Suppress("TooGenericExceptionCaught") // Any reader failure becomes bounded presentation failure.
    private fun refresh(now: Instant = wallClock.now(), keepCurrentDay: Boolean = false): Unit =
        synchronized(commandCaptureLock) {
            if (closed || !visible) return
            val generation = loadGeneration.incrementAndGet()
            val limit = historyLimit
            val selectedDate = mutableState.value.selectedDate
            val context = CalendarTemporalContext(now, zoneId())
            val semantic = semanticGeneration.value
            if (!keepCurrentDay || !canRetainDay(context, semantic)) {
                publishTemporalState(
                    mutableState.value.copy(
                        dateRelation = relation(selectedDate, context.today),
                        load = DailyLoadState.Loading,
                        runtimeDisplayBaseline = null,
                    ),
                )
            }
            armDateBoundary(
                context = context,
                generation = generation,
                semantic = semantic,
                selectedDate = selectedDate,
            )
            scope.launch {
                try {
                    val daily = readDaily(DailyQuery(selectedDate, now, limit, context.zoneId))
                    synchronized(commandCaptureLock) {
                        if (ownsRead(generation, selectedDate, context, semantic)) {
                            if (daily.temporalContext != null && daily.temporalContext != context) {
                                refresh()
                            } else {
                                publish(daily, selectedDate, context, generation, semantic)
                            }
                        } else {
                            retryChangedZone(generation, semantic, context)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    synchronized(commandCaptureLock) {
                        if (ownsRead(generation, selectedDate, context, semantic)) {
                            mutableState.update {
                                it.copy(load = DailyLoadState.Failure(failure.message()), runtimeDisplayBaseline = null)
                            }
                        } else {
                            retryChangedZone(generation, semantic, context)
                        }
                    }
                }
            }
        }

    private fun canRetainDay(
        context: CalendarTemporalContext,
        semantic: Long,
    ): Boolean {
        val current = mutableState.value
        return semantic == publishedSemantic &&
            current.selectedDate == publishedDate &&
            context.zoneId == publishedZone &&
            context.now < validUntil &&
            current.loadedDaily() != null &&
            current.dateRelation == relation(current.selectedDate, context.today)
    }

    private fun ownsRead(
        generation: Long,
        selectedDate: LocalDate,
        context: CalendarTemporalContext,
        semantic: Long,
    ): Boolean =
        !closed &&
            visible &&
            loadGeneration.get() == generation &&
            mutableState.value.selectedDate == selectedDate &&
            semanticGeneration.value == semantic &&
            zoneId() == context.zoneId

    private fun retryChangedZone(
        generation: Long,
        semantic: Long,
        context: CalendarTemporalContext,
    ) {
        val ownsGeneration = !closed && visible && loadGeneration.get() == generation
        if (ownsGeneration && semanticGeneration.value == semantic && zoneId() != context.zoneId) {
            refresh()
        }
    }

    private fun publish(
        daily: DailyRead,
        selectedDate: LocalDate,
        context: CalendarTemporalContext,
        generation: Long,
        semantic: Long,
    ) {
        val today = context.today
        val empty =
            daily.dayPlans.isEmpty() &&
                daily.weekPlans.isEmpty() &&
                daily.completedHistory.isEmpty() &&
                daily.active == null
        val baseline =
            daily.active
                ?.runtime
                ?.takeIf { selectedDate == today }
                ?.let { runtime -> displayBaseline().forRuntime(runtime) }
        if (!ownsRead(generation, selectedDate, context, semantic)) return
        publishTemporalState(
            mutableState.value.copy(
                dateRelation = relation(selectedDate, today),
                load = if (empty) DailyLoadState.Empty(daily) else DailyLoadState.Content(daily),
                mayHaveMoreHistory = daily.completedHistory.size >= historyLimit && historyLimit < Int.MAX_VALUE,
                runtimeDisplayBaseline = baseline,
            ),
        )
        armDateBoundary(
            daily = daily,
            context = context,
            generation = generation,
            semantic = semantic,
            selectedDate = selectedDate,
        )
    }

    @Suppress("TooGenericExceptionCaught") // The boundary must distinguish both failure phases without crashing UI.
    private fun submitRuntimeCommand(action: DailyAction.Runtime) {
        val admission =
            synchronized(commandCaptureLock) {
                mutationGate.admit {
                    if (commandReservations > 0) {
                        mutableState.update {
                            it.copy(
                                commandFailure =
                                    DailyCommandFailure.Rejected("A runtime command is already in progress"),
                            )
                        }
                        null
                    } else {
                        command(action)?.also {
                            commandReservations++
                            mutableState.update { state ->
                                state.copy(commandInFlight = true, commandFailure = null)
                            }
                        } ?: run {
                            mutableState.update {
                                it.copy(
                                    commandFailure =
                                        DailyCommandFailure.Rejected(
                                            "Action is not valid for the loaded runtime",
                                        ),
                                )
                            }
                            null
                        }
                    }
                }
            }
        admission ?: return
        scope.launch { runCommand(admission.command, admission.turn) }
    }

    @Suppress("TooGenericExceptionCaught") // Presentation boundary maps repository and coordination failures.
    private suspend fun runCommand(
        command: DailyRuntimeCommand,
        turn: com.alexandr5476.lifetracing.runtime.RuntimeMutationTurn,
    ) {
        var rejection: Exception? = null
        try {
            turn.run { executeRuntimeCommand(command) }
        } catch (cancelled: CancellationException) {
            finishCommand(null)
            throw cancelled
        } catch (failure: Exception) {
            rejection = failure
        }

        try {
            coordinateRuntimeStateChanged()
        } catch (cancelled: CancellationException) {
            finishCommand(null)
            throw cancelled
        } catch (failure: Exception) {
            finishCommand(DailyCommandFailure.Coordination(failure.message()))
            refresh()
            return
        }
        finishCommand(rejection?.let { failure -> DailyCommandFailure.Rejected(failure.message()) })
    }

    private fun finishCommand(failure: DailyCommandFailure?) {
        synchronized(commandCaptureLock) {
            check(commandReservations > 0)
            commandReservations--
            mutableState.update {
                it.copy(commandInFlight = commandReservations > 0, commandFailure = failure)
            }
        }
    }

    @Suppress("CyclomaticComplexMethod") // Exhaustive typed action/state validation is intentionally centralized.
    private fun command(action: DailyAction.Runtime): DailyRuntimeCommand? {
        val active = mutableState.value.loadedDaily()?.active ?: return null
        val at = wallClock.now()
        val expected = RuntimeDisplayIdentity.capture(active.runtime)
        return when (action) {
            DailyAction.PauseActivity ->
                (active as? DailyActive.Activity)
                    ?.takeIf {
                        it.runtime.session.state ==
                            com.alexandr5476.lifetracing.domain.ActiveSessionState.RUNNING
                    }?.let { DailyRuntimeCommand.PauseActivity(nextPauseId(), at, expected) }
            DailyAction.ResumeActivity ->
                (active as? DailyActive.Activity)
                    ?.takeIf {
                        it.runtime.session.state == com.alexandr5476.lifetracing.domain.ActiveSessionState.PAUSED
                    }?.let { DailyRuntimeCommand.ResumeActivity(at, expected) }
            DailyAction.FinishActivity ->
                (active as? DailyActive.Activity)?.let { DailyRuntimeCommand.FinishActivity(at, expected) }
            DailyAction.PauseSequence ->
                (active as? DailyActive.Sequence)
                    ?.takeIf {
                        it.state == DailyActiveSequenceState.RUNNING_CURRENT ||
                            it.state == DailyActiveSequenceState.RUNNING_TRANSITION_COUNTDOWN
                    }?.let { DailyRuntimeCommand.PauseSequence(at, expected) }
            DailyAction.ResumeSequence ->
                (active as? DailyActive.Sequence)
                    ?.takeIf {
                        it.state == DailyActiveSequenceState.PAUSED_CURRENT ||
                            it.state == DailyActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN
                    }?.let { DailyRuntimeCommand.ResumeSequence(at, expected) }
            is DailyAction.EndPausedSequence ->
                (active as? DailyActive.Sequence)
                    ?.takeIf {
                        action.target == expected &&
                            (
                                it.state == DailyActiveSequenceState.PAUSED_CURRENT ||
                                    it.state == DailyActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN
                            )
                    }?.let { DailyRuntimeCommand.EndPausedSequence(at, expected) }
            DailyAction.StartNextSequenceStep ->
                (active as? DailyActive.Sequence)
                    ?.takeIf { it.state == DailyActiveSequenceState.WAITING_NEXT }
                    ?.let { DailyRuntimeCommand.StartNextSequenceStep(at, expected) }
            is DailyAction.CompleteCurrentSequenceStep ->
                (active as? DailyActive.Sequence)
                    ?.takeIf {
                        it.state.canCompleteStep &&
                            it.current?.occurrence?.id == action.occurrenceId
                    }?.let { DailyRuntimeCommand.CompleteCurrentSequenceStep(action.occurrenceId, at, expected) }
        }
    }

    private fun armDateBoundary(
        daily: DailyRead? = null,
        context: CalendarTemporalContext,
        generation: Long,
        semantic: Long,
        selectedDate: LocalDate,
    ) {
        if (!ownsRead(generation, selectedDate, context, semantic)) return
        val plans = daily?.let { it.dayPlans.map { plan -> plan.plan } + it.weekPlans.map { plan -> plan.plan } }
        val boundary = plans?.let { nextPlanTemporalBoundary(it, context.now, context.zoneId) }
        if (daily != null) {
            publishedSemantic = semantic
            publishedZone = context.zoneId
            publishedDate = selectedDate
            validUntil = requireNotNull(boundary)
        }
        dateBoundaryScheduler.arm(
            wallClock.now(),
            context.zoneId,
            boundary,
        ) {
            synchronized(commandCaptureLock) {
                if (ownsRead(generation, selectedDate, context, semantic)) refresh()
            }
        }
    }

    private fun today(): LocalDate = wallClock.now().atZone(zoneId()).toLocalDate()

    private fun DailyPresentationState.loadedDaily(): DailyRead? =
        when (val current = load) {
            is DailyLoadState.Content -> current.daily
            is DailyLoadState.Empty -> current.daily
            is DailyLoadState.Failure,
            DailyLoadState.Loading,
            -> null
        }

    private fun Throwable.message(): String = message ?: javaClass.simpleName

    private fun relation(
        selectedDate: LocalDate,
        today: LocalDate,
    ): DailyDateRelation =
        when {
            selectedDate < today -> DailyDateRelation.PAST
            selectedDate > today -> DailyDateRelation.FUTURE
            else -> DailyDateRelation.TODAY
        }

    private companion object {
        const val DEFAULT_COMPLETED_HISTORY_LIMIT = 100
    }
}
