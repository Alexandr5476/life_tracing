@file:Suppress(
    "ComplexCondition",
    "ReturnCount",
    "TooGenericExceptionCaught",
    "LargeClass",
    "CyclomaticComplexMethod",
    "MaxLineLength",
    "SwallowedException",
    "ThrowsCount",
)

package com.alexandr5476.lifetracing.launcher

import com.alexandr5476.lifetracing.domain.ActiveSession
import com.alexandr5476.lifetracing.domain.ActivityEntryValue
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.ActivityTemplateValidator
import com.alexandr5476.lifetracing.domain.CatalogPrimary
import com.alexandr5476.lifetracing.domain.CategoryOptionId
import com.alexandr5476.lifetracing.domain.ExpiredFinishTimerStartException
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.LibraryContents
import com.alexandr5476.lifetracing.domain.LibraryLaunchTarget
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LibraryTrackable
import com.alexandr5476.lifetracing.domain.LiveSessionConflictException
import com.alexandr5476.lifetracing.domain.PlanHistoricalOverlapException
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.StaleLauncherTargetException
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.WallClock
import com.alexandr5476.lifetracing.domain.catalogActions
import com.alexandr5476.lifetracing.history.ManualEntryFieldDraft
import com.alexandr5476.lifetracing.history.withNumberText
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
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicLong

sealed interface LauncherLoad<out T> {
    data object Idle : LauncherLoad<Nothing>

    data object Loading : LauncherLoad<Nothing>

    data class Content<T>(
        val value: T,
    ) : LauncherLoad<T>

    data class Failure(
        val message: String,
    ) : LauncherLoad<Nothing>
}

data class LauncherHome(
    val recent: List<LibraryTrackable>,
    val pinned: List<LibraryTrackable>,
    val hasBrowseableContents: Boolean = true,
)

sealed interface QuickMainValue {
    data object Missing : QuickMainValue

    data class Number(
        val scaledValue: Long,
    ) : QuickMainValue
}

data class QuickMainValueOverride(
    val fieldId: ActivityTemplateFieldId,
    val value: QuickMainValue,
)

sealed interface LauncherCommit {
    val isLive: Boolean

    data class Activity(
        val executionId: ActivityExecutionId,
        override val isLive: Boolean,
    ) : LauncherCommit

    data class Sequence(
        val executionId: SequenceExecutionId,
        override val isLive: Boolean = true,
    ) : LauncherCommit
}

sealed interface LauncherCommandState {
    data object Idle : LauncherCommandState

    data class Checking(
        val attemptId: Long,
    ) : LauncherCommandState

    data class Preflight(
        override val attemptId: Long,
        val targetId: LibraryTemplateId?,
        override val duration: Duration,
        val startedAt: Instant,
        override val endsAt: Instant,
    ) : LauncherCommandState,
        PreflightTiming

    data class Committing(
        val attemptId: Long,
    ) : LauncherCommandState

    data class Conflict(
        val message: String,
        val overlapApproved: Boolean = false,
    ) : LauncherCommandState

    data class Rejected(
        val message: String,
    ) : LauncherCommandState

    data class Committed(
        val result: LauncherCommit,
    ) : LauncherCommandState

    data class CommittedCoordinationFailure(
        val result: LauncherCommit,
        val message: String,
    ) : LauncherCommandState
}

internal enum class LauncherRouteExitDecision {
    BACK,
    WAIT_FOR_COMMIT,
    DELIVER_COMMIT,
}

internal enum class LauncherReadChannel {
    HOME,
    SEARCH,
    BROWSE,
    SELECTED,
}

private const val MILLIS_PER_MINUTE = 60_000L

data class OneOffDraft(
    val name: String = "",
    val shortComment: String = "",
    val mode: TimeTrackingMode = TimeTrackingMode.STOPWATCH,
    val timerMinutes: String = "",
) {
    fun configuration(): ActivitySnapshotDraft {
        require(name.isNotBlank()) { "Activity name is required" }
        val target =
            if (mode == TimeTrackingMode.TIMER) {
                val minutes = timerMinutes.toLongOrNull()
                require(minutes != null && minutes > 0 && minutes <= Long.MAX_VALUE / MILLIS_PER_MINUTE) {
                    "Timer target must be positive and representable in milliseconds"
                }
                Duration.ofMinutes(minutes)
            } else {
                null
            }
        ActivityTemplateValidator.requireValidTracking(mode, target)
        return ActivitySnapshotDraft(name.trim(), shortComment.trim().ifBlank { null }, mode, target)
    }
}

data class StartActivityState(
    val home: LauncherLoad<LauncherHome> = LauncherLoad.Loading,
    val searchQuery: String = "",
    val search: LauncherLoad<List<LibraryTrackable>> = LauncherLoad.Idle,
    val browseFolderId: FolderId? = null,
    val browse: LauncherLoad<LibraryContents> = LauncherLoad.Idle,
    val selected: LauncherLoad<LibraryLaunchTarget> = LauncherLoad.Idle,
    val command: LauncherCommandState = LauncherCommandState.Idle,
    val options: LauncherLoad<StartOptionsDraft> = LauncherLoad.Idle,
    val oneOff: OneOffDraft? = null,
    val organizationInFlight: Boolean = false,
    val organizationFailure: String? = null,
    val sequenceOptions: CatalogSequenceStart? = null,
) {
    val hasOptions: Boolean get() = sequenceOptions != null || options != LauncherLoad.Idle

    internal fun canSelect(quickEditorOpen: Boolean = false): Boolean =
        !organizationInFlight &&
            !quickEditorOpen &&
            !hasOptions &&
            oneOff == null &&
            selected !is LauncherLoad.Loading &&
            command == LauncherCommandState.Idle
}

sealed interface StartActivityAction {
    data object Retry : StartActivityAction

    data class Search(
        val query: String,
    ) : StartActivityAction

    data class Browse(
        val folderId: FolderId?,
    ) : StartActivityAction

    data class Select(
        val id: LibraryTemplateId,
    ) : StartActivityAction

    data class ReorderPinned(
        val completeOrderedIds: List<LibraryTemplateId>,
    ) : StartActivityAction

    data class Launch(
        val mainValueOverride: QuickMainValueOverride? = null,
    ) : StartActivityAction

    data object OpenOneOff : StartActivityAction

    data object CloseOneOff : StartActivityAction

    data class EditOneOffName(
        val value: String,
    ) : StartActivityAction

    data class EditOneOffComment(
        val value: String,
    ) : StartActivityAction

    data class EditOneOffMode(
        val value: TimeTrackingMode,
    ) : StartActivityAction

    data class EditOneOffTimerMinutes(
        val value: String,
    ) : StartActivityAction

    data object ExecuteOneOff : StartActivityAction

    data object RetryLaunch : StartActivityAction

    data class ConfirmSwitch(
        val expected: ActiveSession?,
    ) : StartActivityAction

    data class OpenOptions(
        val id: LibraryTemplateId,
    ) : StartActivityAction {
        constructor(id: ActivityTemplateId) : this(LibraryTemplateId.Activity(id))
    }

    data class EditElapsed(
        val text: String,
    ) : StartActivityAction

    data object CloseOptions : StartActivityAction

    data class EditOptionComment(
        val value: String,
    ) : StartActivityAction

    data class EditOptionStart(
        val text: String,
    ) : StartActivityAction

    data class EditOptionEnd(
        val text: String,
    ) : StartActivityAction

    data class ChooseOptionStartOffset(
        val offset: ZoneOffset,
    ) : StartActivityAction

    data class ChooseOptionEndOffset(
        val offset: ZoneOffset,
    ) : StartActivityAction

    data class EditOptionNumber(
        val fieldId: ActivityTemplateFieldId,
        val text: String,
    ) : StartActivityAction

    data class EditOptionText(
        val fieldId: ActivityTemplateFieldId,
        val text: String,
    ) : StartActivityAction

    data class ChooseOptionCategory(
        val fieldId: ActivityTemplateFieldId,
        val optionId: CategoryOptionId,
    ) : StartActivityAction

    data class SetOptionMissing(
        val fieldId: ActivityTemplateFieldId,
        val missing: Boolean,
    ) : StartActivityAction

    data object SaveOptions : StartActivityAction

    data object ConfirmOptionsOverlap : StartActivityAction

    data object CancelOptionsOverlap : StartActivityAction

    data object ReviewOptionsTemplate : StartActivityAction

    data object CancelPreflight : StartActivityAction

    data object Visible : StartActivityAction

    data object Hidden : StartActivityAction
}

internal sealed interface LauncherDurableCommand {
    val at: Instant
    val zoneId: ZoneId

    data class StartActivity(
        val templateId: com.alexandr5476.lifetracing.domain.ActivityTemplateId,
        val expectedRevision: Long,
        override val at: Instant,
        override val zoneId: ZoneId,
    ) : LauncherDurableCommand

    data class CompleteNoLive(
        val templateId: com.alexandr5476.lifetracing.domain.ActivityTemplateId,
        val override: QuickMainValueOverride?,
        val expectedRevision: Long,
        override val at: Instant,
        override val zoneId: ZoneId,
    ) : LauncherDurableCommand

    data class StartOptionsLive(
        val proposal: StartOptionsProposal,
        val overlapApproved: Boolean = false,
    ) : LauncherDurableCommand {
        override val at: Instant = proposal.commandAt
        override val zoneId: ZoneId = proposal.zoneId
    }

    data class StartOptionsTimed(
        val proposal: StartOptionsProposal,
        val overlapApproved: Boolean,
    ) : LauncherDurableCommand {
        override val at: Instant = proposal.commandAt
        override val zoneId: ZoneId = proposal.zoneId
    }

    data class StartOptionsNoLive(
        val proposal: StartOptionsProposal,
    ) : LauncherDurableCommand {
        override val at: Instant = proposal.commandAt
        override val zoneId: ZoneId = proposal.zoneId
    }

    data class Authored(
        val creation: AuthoredLaunch,
        override val at: Instant,
        override val zoneId: ZoneId,
    ) : LauncherDurableCommand

    data class OneOff(
        val draft: ActivitySnapshotDraft,
        override val at: Instant,
        override val zoneId: ZoneId,
    ) : LauncherDurableCommand

    data class StartSequence(
        val templateId: com.alexandr5476.lifetracing.domain.SequenceTemplateId,
        val expectedRevision: Long,
        override val at: Instant,
        override val zoneId: ZoneId,
        val startedAt: Instant = at,
    ) : LauncherDurableCommand
}

internal fun interface PreflightHandle {
    fun cancel()
}

internal fun interface PreflightScheduler {
    fun schedule(
        duration: Duration,
        onBoundary: () -> Unit,
    ): PreflightHandle
}

internal class CoroutinePreflightScheduler(
    private val scope: CoroutineScope,
) : PreflightScheduler {
    override fun schedule(
        duration: Duration,
        onBoundary: () -> Unit,
    ): PreflightHandle {
        val job =
            scope.launch {
                delay(duration.toMillis())
                onBoundary()
            }
        return PreflightHandle(job::cancel)
    }
}

@Suppress("LongParameterList", "TooManyFunctions")
class StartActivityController internal constructor(
    private val scope: CoroutineScope,
    private val readRecent: suspend (Int) -> List<LibraryTrackable>,
    private val readPinned: suspend () -> List<LibraryTrackable>,
    private val searchLibrary: suspend (String) -> List<LibraryTrackable>,
    private val browseLibrary: suspend (FolderId?) -> LibraryContents,
    private val readTarget: suspend (LibraryTemplateId) -> LibraryLaunchTarget,
    private val reorderPinned: suspend (List<LibraryTemplateId>) -> Unit,
    private val hasLiveSession: suspend () -> Boolean,
    private val execute: suspend (LauncherDurableCommand) -> LauncherCommit,
    private val coordinateRuntimeStateChanged: suspend () -> Unit,
    private val wallClock: WallClock,
    private val zoneId: () -> ZoneId,
    private val preflightScheduler: PreflightScheduler,
    private val recentLimit: Int = DEFAULT_RECENT_LIMIT,
    private val initialLiveConflict: (suspend (LibraryLaunchTarget) -> Boolean)? = null,
    private val onSelectObserved: (LauncherCommandState) -> Unit = {},
    private val onReadPublicationChecked: (LauncherReadChannel) -> Unit = {},
    private val onReadPublicationArbitrated: (LauncherReadChannel) -> Unit = {},
    private val onPinnedOrderCommitted: () -> Unit = {},
    private val mutationGate: RuntimeMutationGate = RuntimeMutationGate(),
    private val readActivityTemplate: suspend (ActivityTemplateId) -> ActivityTemplate? = { null },
    private val overlapsCompletedHistory: suspend (Instant, Instant) -> Boolean = { _, _ -> false },
    internal val liveSwitchPreviews: kotlinx.coroutines.flow.Flow<LiveSwitchPreview?> = emptyLiveSwitchPreviews,
    private val switchLive: suspend (ActiveSession, LauncherDurableCommand) -> LauncherCommit =
        { _, _ -> error("Switch unavailable") },
    private val hasBrowseableContents: suspend () -> Boolean = { true },
    private val setPinned: suspend (LibraryTemplateId, Boolean) -> Unit = { _, _ -> error("Pinning unavailable") },
) {
    internal var replaceCommand: (suspend (LauncherDurableCommand) -> LauncherCommit)? = null
        private set

    internal fun useForReplacement(commit: suspend (LauncherDurableCommand) -> LauncherCommit) {
        replaceCommand = commit
    }

    private val homeGeneration = AtomicLong()
    private val searchGeneration = AtomicLong()
    private val browseGeneration = AtomicLong()
    private val targetGeneration = AtomicLong()
    private val attemptGeneration = AtomicLong()
    private val optionsGeneration = AtomicLong()
    private val lifecycleLock = Any()
    private val readPublicationLock = Any()
    private val mutableState = MutableStateFlow(StartActivityState())
    val state: StateFlow<StartActivityState> = mutableState

    @Volatile
    private var visible = true

    @Volatile
    private var closed = false

    private var pendingLaunchJob: Job? = null
    private var preflightHandle: PreflightHandle? = null
    private var lastOverride: QuickMainValueOverride? = null

    @Volatile private var approvedSwitch: Pair<Long, ActiveSession>? = null

    private fun nextAttempt(expected: ActiveSession?): Long =
        attemptGeneration.incrementAndGet().also { attempt ->
            approvedSwitch = expected?.let { attempt to it }
        }

    private fun expectedSession(attempt: Long) = approvedSwitch?.takeIf { it.first == attempt }?.second

    private suspend fun executeAttempt(
        attempt: Long,
        command: LauncherDurableCommand,
    ): LauncherCommit =
        expectedSession(attempt)?.let { switchLive(it, command) } ?: (replaceCommand ?: execute)(command)

    private var pendingCreation: AuthoredLaunch? = null
    internal val creationName: String? get() = pendingCreation?.name

    private fun confirmSwitch(expected: ActiveSession?) {
        synchronized(lifecycleLock) {
            if (closed || !visible) return
            val state = mutableState.value
            val conflict = state.command as? LauncherCommandState.Conflict ?: return
            mutableState.update { it.copy(command = LauncherCommandState.Idle) }
            when {
                pendingCreation != null -> launchCreation(requireNotNull(pendingCreation), expected)
                state.oneOff != null -> executeOneOff(expected)
                state.hasOptions -> submitOptions(conflict.overlapApproved, expected)
                else -> launch(lastOverride, expected)
            }
        }
    }

    init {
        require(recentLimit > 0) { "Launcher Recent limit must be positive" }
        refreshHome()
    }

    fun dispatch(action: StartActivityAction) {
        when (action) {
            StartActivityAction.Retry -> retryReads()
            is StartActivityAction.Search -> search(action.query)
            is StartActivityAction.Browse -> browse(action.folderId)
            is StartActivityAction.Select -> select(action.id)
            is StartActivityAction.ReorderPinned -> changePins { reorderPinned(action.completeOrderedIds) }
            is StartActivityAction.Launch -> launch(action.mainValueOverride)
            StartActivityAction.RetryLaunch -> retryLaunch()
            is StartActivityAction.ConfirmSwitch -> confirmSwitch(action.expected)
            StartActivityAction.OpenOneOff -> openOneOff()
            StartActivityAction.CloseOneOff -> closeOneOff()
            is StartActivityAction.EditOneOffName -> editOneOff { it.copy(name = action.value) }
            is StartActivityAction.EditOneOffComment -> editOneOff { it.copy(shortComment = action.value) }
            is StartActivityAction.EditOneOffMode -> editOneOff { it.copy(mode = action.value) }
            is StartActivityAction.EditOneOffTimerMinutes -> editOneOff { it.copy(timerMinutes = action.value) }
            StartActivityAction.ExecuteOneOff -> executeOneOff()
            is StartActivityAction.OpenOptions -> openOptions(action.id)
            is StartActivityAction.EditElapsed -> editSequenceOptions { it.withElapsed(action.text, wallClock.now()) }
            StartActivityAction.CloseOptions -> closeOptions()
            is StartActivityAction.EditOptionComment -> editOptions { it.copy(comment = action.value) }
            is StartActivityAction.EditOptionStart -> editStart(action.text)
            is StartActivityAction.EditOptionEnd ->
                editOptions {
                    if (action.text == it.completedText) {
                        it
                    } else {
                        it.copy(completedText = action.text, completedOffset = null, completedOffsets = emptyList())
                    }
                }
            is StartActivityAction.ChooseOptionStartOffset -> chooseStartOffset(action.offset)
            is StartActivityAction.ChooseOptionEndOffset -> editOptions { it.copy(completedOffset = action.offset) }
            is StartActivityAction.EditOptionNumber ->
                editOptionValue(action.fieldId) {
                    it.withNumberText(action.text)
                }
            is StartActivityAction.EditOptionText ->
                editOptionValue(action.fieldId) {
                    it.copy(text = action.text, missing = false)
                }
            is StartActivityAction.ChooseOptionCategory ->
                editOptionValue(action.fieldId) {
                    it.copy(selectedOptionId = action.optionId, missing = false)
                }
            is StartActivityAction.SetOptionMissing ->
                editOptionValue(
                    action.fieldId,
                ) { it.copy(missing = action.missing) }
            StartActivityAction.SaveOptions -> submitOptions(false)
            StartActivityAction.ConfirmOptionsOverlap -> submitOptions(true)
            StartActivityAction.CancelOptionsOverlap -> editOptions { it }
            StartActivityAction.ReviewOptionsTemplate -> reviewOptionsTemplate()
            StartActivityAction.CancelPreflight -> abandonPendingLaunch()
            StartActivityAction.Visible -> onVisible()
            StartActivityAction.Hidden -> onHidden()
        }
    }

    fun onVisible() {
        if (closed) return
        visible = true
        refreshHome()
    }

    fun onHidden() {
        visible = false
        abandonPendingLaunch()
    }

    fun close() {
        synchronized(readPublicationLock) {
            closed = true
            homeGeneration.incrementAndGet()
            searchGeneration.incrementAndGet()
            browseGeneration.incrementAndGet()
            targetGeneration.incrementAndGet()
            optionsGeneration.incrementAndGet()
        }
        visible = false
        abandonPendingLaunch()
    }

    /** Shares the durable-boundary lock so Back cannot escape a pending launch. */
    internal fun arbitrateRouteExit(): LauncherRouteExitDecision =
        synchronized(lifecycleLock) {
            when (mutableState.value.command) {
                is LauncherCommandState.Committed,
                is LauncherCommandState.CommittedCoordinationFailure,
                -> LauncherRouteExitDecision.DELIVER_COMMIT

                is LauncherCommandState.Committing -> LauncherRouteExitDecision.WAIT_FOR_COMMIT
                is LauncherCommandState.Checking,
                is LauncherCommandState.Preflight,
                -> {
                    cancelPendingLaunchLocked()
                    LauncherRouteExitDecision.BACK
                }

                else -> LauncherRouteExitDecision.BACK
            }
        }

    private fun retryReads() {
        if (mutableState.value.home is LauncherLoad.Failure) refreshHome()
        val search = mutableState.value.search
        if (search is LauncherLoad.Failure && mutableState.value.searchQuery.isNotBlank()) {
            search(mutableState.value.searchQuery)
        }
        if (mutableState.value.browse is LauncherLoad.Failure) browse(mutableState.value.browseFolderId)
        val selected = mutableState.value.selected
        if (selected is LauncherLoad.Failure) {
            val id = selectedTargetId ?: return
            select(id)
        }
    }

    private var selectedTargetId: LibraryTemplateId? = null

    private fun refreshHome() {
        val generation =
            synchronized(readPublicationLock) {
                if (closed) return
                homeGeneration.incrementAndGet().also {
                    mutableState.update { state -> state.copy(home = LauncherLoad.Loading) }
                }
            }
        scope.launch {
            try {
                val recent = readRecent(recentLimit)
                val pinned = readPinned()
                val home =
                    LauncherHome(
                        recent,
                        pinned,
                        recent.isNotEmpty() || pinned.isNotEmpty() || hasBrowseableContents(),
                    )
                publishRead(generation, homeGeneration, LauncherReadChannel.HOME) { state ->
                    state.copy(home = LauncherLoad.Content(home))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                publishRead(generation, homeGeneration, LauncherReadChannel.HOME) { state ->
                    state.copy(home = LauncherLoad.Failure(failure.message()))
                }
            }
        }
    }

    private fun search(query: String) {
        val generation =
            synchronized(readPublicationLock) {
                searchGeneration.incrementAndGet().also {
                    mutableState.update { state ->
                        state.copy(
                            searchQuery = query,
                            search = if (query.isBlank()) LauncherLoad.Idle else LauncherLoad.Loading,
                        )
                    }
                }
            }
        if (query.isBlank() || closed) return
        scope.launch {
            try {
                val results = searchLibrary(query)
                publishRead(generation, searchGeneration, LauncherReadChannel.SEARCH) { state ->
                    state.copy(search = LauncherLoad.Content(results))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                publishRead(generation, searchGeneration, LauncherReadChannel.SEARCH) { state ->
                    state.copy(search = LauncherLoad.Failure(failure.message()))
                }
            }
        }
    }

    private fun browse(folderId: FolderId?) {
        val generation =
            synchronized(readPublicationLock) {
                browseGeneration.incrementAndGet().also {
                    mutableState.update { state ->
                        state.copy(browseFolderId = folderId, browse = LauncherLoad.Loading)
                    }
                }
            }
        if (closed) return
        scope.launch {
            try {
                val contents = browseLibrary(folderId)
                publishRead(generation, browseGeneration, LauncherReadChannel.BROWSE) { state ->
                    state.copy(browse = LauncherLoad.Content(contents))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                publishRead(generation, browseGeneration, LauncherReadChannel.BROWSE) { state ->
                    state.copy(browse = LauncherLoad.Failure(failure.message()))
                }
            }
        }
    }

    private fun select(id: LibraryTemplateId) {
        // A pre-lock observation is deliberately non-authoritative; the locked re-check decides.
        onSelectObserved(mutableState.value.command)
        val generation = synchronized(lifecycleLock) { selectLocked(id) } ?: return
        readSelected(id, generation)
    }

    private fun readSelected(
        id: LibraryTemplateId,
        generation: Long,
    ) {
        if (closed) return
        scope.launch {
            try {
                val target = readTarget(id)
                publishRead(generation, targetGeneration, LauncherReadChannel.SELECTED) { state ->
                    state.copy(selected = LauncherLoad.Content(target))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                publishRead(generation, targetGeneration, LauncherReadChannel.SELECTED) { state ->
                    state.copy(selected = LauncherLoad.Failure(failure.message()))
                }
            }
        }
    }

    private fun selectLocked(id: LibraryTemplateId): Long? {
        if (id.catalogActions(replacing = replaceCommand != null).primary == null) return null
        if (mutableState.value.oneOff != null || mutableState.value.hasOptions || !visible || closed) return null
        when (mutableState.value.command) {
            is LauncherCommandState.Committing,
            is LauncherCommandState.Committed,
            is LauncherCommandState.CommittedCoordinationFailure,
            -> return null

            else -> cancelPendingLaunchLocked()
        }
        return synchronized(readPublicationLock) {
            selectedTargetId = id
            targetGeneration.incrementAndGet().also {
                mutableState.update { state ->
                    state.copy(selected = LauncherLoad.Loading, command = LauncherCommandState.Idle)
                }
            }
        }
    }

    private fun publishRead(
        generation: Long,
        currentGeneration: AtomicLong,
        channel: LauncherReadChannel,
        transform: (StartActivityState) -> StartActivityState,
    ) {
        if (closed || currentGeneration.get() != generation) return
        // This observation is deliberately non-authoritative; ownership and publication share the lock below.
        onReadPublicationChecked(channel)
        synchronized(readPublicationLock) {
            if (!closed && currentGeneration.get() == generation) {
                mutableState.update(transform)
            }
        }
        onReadPublicationArbitrated(channel)
    }

    internal fun changeItemPin(
        id: LibraryTemplateId,
        pinned: Boolean,
    ) {
        changePins {
            setPinned(id, pinned)
            val current = mutableState.value
            if (current.searchQuery.isNotBlank()) search(current.searchQuery)
            if (current.browse is LauncherLoad.Content) browse(current.browseFolderId)
        }
    }

    private fun changePins(change: suspend () -> Unit) {
        mutableState.update {
            if (closed || !visible || replaceCommand != null || !it.canSelect()) return
            it.copy(organizationInFlight = true, organizationFailure = null)
        }
        scope.launch {
            try {
                change()
                onPinnedOrderCommitted()
                mutableState.update { it.copy(organizationInFlight = false) }
                refreshHome()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutableState.update {
                    it.copy(organizationInFlight = false, organizationFailure = failure.message())
                }
            }
        }
    }

    private fun openOneOff() {
        synchronized(lifecycleLock) {
            if (closed ||
                !visible ||
                mutableState.value.command != LauncherCommandState.Idle ||
                mutableState.value.hasOptions ||
                mutableState.value.oneOff != null
            ) {
                return
            }
            synchronized(readPublicationLock) {
                selectedTargetId = null
                targetGeneration.incrementAndGet()
                mutableState.update { it.copy(oneOff = OneOffDraft(), selected = LauncherLoad.Idle) }
            }
        }
    }

    private fun closeOneOff() {
        synchronized(lifecycleLock) {
            if (mutableState.value.command is LauncherCommandState.Committing ||
                mutableState.value.command is LauncherCommandState.Committed ||
                mutableState.value.command is LauncherCommandState.CommittedCoordinationFailure
            ) {
                return
            }
            cancelPendingLaunchLocked()
            mutableState.update { it.copy(oneOff = null, command = LauncherCommandState.Idle) }
        }
    }

    private fun editOneOff(transform: (OneOffDraft) -> OneOffDraft) {
        synchronized(lifecycleLock) {
            val command = mutableState.value.command
            if (command != LauncherCommandState.Idle &&
                command !is LauncherCommandState.Conflict &&
                command !is LauncherCommandState.Rejected
            ) {
                return
            }
            mutableState.update { state ->
                state.oneOff?.let { state.copy(oneOff = transform(it), command = LauncherCommandState.Idle) } ?: state
            }
        }
    }

    private fun executeOneOff(expected: ActiveSession? = null) {
        synchronized(lifecycleLock) {
            if (closed || !visible || mutableState.value.command != LauncherCommandState.Idle) return
            val draft = mutableState.value.oneOff ?: return
            val configuration =
                try {
                    draft.configuration()
                } catch (_: IllegalArgumentException) {
                    mutableState.update {
                        it.copy(command = LauncherCommandState.Rejected("Invalid one-off configuration"))
                    }
                    return
                }
            val attempt = nextAttempt(expected)
            mutableState.update { it.copy(command = LauncherCommandState.Committing(attempt)) }
            pendingLaunchJob = scope.launch { commitOneOff(attempt, configuration) }
        }
    }

    private suspend fun commitOneOff(
        attempt: Long,
        draft: ActivitySnapshotDraft,
    ) {
        val committed =
            try {
                val admission =
                    mutationGate.admit {
                        LauncherDurableCommand.OneOff(draft, wallClock.now(), zoneId())
                    }
                requireNotNull(admission).turn.run { executeAttempt(attempt, admission.command) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (conflict: LiveSessionConflictException) {
                publishCommitResult(attempt, LauncherCommandState.Conflict(conflict.message()))
                return
            } catch (failure: Exception) {
                publishCommitResult(attempt, LauncherCommandState.Rejected(failure.message()))
                return
            }
        finishCommitted(attempt, committed)
    }

    private fun openOptions(id: LibraryTemplateId) {
        val generation =
            synchronized(lifecycleLock) {
                val state = mutableState.value
                if (closed ||
                    !visible ||
                    !id.catalogActions(replacing = replaceCommand != null).offersOptions ||
                    state.hasOptions ||
                    state.oneOff != null ||
                    state.command != LauncherCommandState.Idle
                ) {
                    return
                }
                optionsGeneration.incrementAndGet().also {
                    mutableState.update { it.copy(options = LauncherLoad.Loading) }
                }
            }
        scope.launch {
            try {
                val draft =
                    (id as? LibraryTemplateId.Activity)?.let {
                        readActivityTemplate(it.id)
                            ?.takeIf { template ->
                                template.deletedAt == null && template.id == it.id
                            }?.initialStartOptions(wallClock.now(), zoneId())
                    }
                val sequence =
                    (id as? LibraryTemplateId.Sequence)?.let {
                        val target = readTarget(it)
                        require(target is LibraryLaunchTarget.Sequence && target.id == id)
                        SequenceStartDraft.initial(target, wallClock.now(), zoneId())
                    }
                synchronized(lifecycleLock) {
                    if (closed || optionsGeneration.get() != generation) return@launch
                    mutableState.update { state ->
                        state.copy(
                            options =
                                when {
                                    draft != null -> LauncherLoad.Content(draft)
                                    sequence != null -> LauncherLoad.Idle
                                    else -> LauncherLoad.Failure("Template unavailable")
                                },
                            sequenceOptions = sequence,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                synchronized(lifecycleLock) {
                    if (!closed && optionsGeneration.get() == generation) {
                        mutableState.update { it.copy(options = LauncherLoad.Failure(failure.message())) }
                    }
                }
            }
        }
    }

    private fun closeOptions() {
        synchronized(lifecycleLock) {
            if (mutableState.value.command is LauncherCommandState.Committing ||
                mutableState.value.command is LauncherCommandState.Committed ||
                mutableState.value.command is LauncherCommandState.CommittedCoordinationFailure
            ) {
                return
            }
            optionsGeneration.incrementAndGet()
            cancelPendingLaunchLocked()
            mutableState.update {
                it.copy(options = LauncherLoad.Idle, sequenceOptions = null, command = LauncherCommandState.Idle)
            }
        }
    }

    private fun editOptions(transform: (StartOptionsDraft) -> StartOptionsDraft) {
        synchronized(lifecycleLock) {
            if (mutableState.value.command != LauncherCommandState.Idle) return
            mutableState.update { state ->
                val draft = (state.options as? LauncherLoad.Content)?.value ?: return@update state
                state.copy(
                    options =
                        LauncherLoad.Content(
                            transform(draft).copy(
                                issue = null,
                                overlap = null,
                                draftVersion = draft.draftVersion + 1,
                            ),
                        ),
                )
            }
        }
    }

    private fun editOptionValue(
        id: ActivityTemplateFieldId,
        transform: (ManualEntryFieldDraft) -> ManualEntryFieldDraft,
    ) = editOptions { draft ->
        draft.copy(
            values =
                draft.values[id]?.let { draft.values + (id to transform(it)) } ?: draft.values,
        )
    }

    private fun reviewOptionsTemplate() {
        val id =
            synchronized(lifecycleLock) {
                val state = mutableState.value
                if (state.command != LauncherCommandState.Idle) return
                val activity = (state.options as? LauncherLoad.Content)?.value?.takeIf { it.stale }
                val sequence = state.sequenceOptions?.takeIf { it.issue == StartOptionsIssue.STALE_TEMPLATE }
                val target =
                    activity?.let { LibraryTemplateId.Activity(it.template.id) } ?: sequence?.target?.id ?: return
                mutableState.update { it.copy(options = LauncherLoad.Idle, sequenceOptions = null) }
                target
            }
        openOptions(id)
    }

    private fun editStart(text: String) {
        if (mutableState.value.sequenceOptions != null) {
            editSequenceOptions { it.withLocal(text) }
        } else {
            editOptions {
                if (text ==
                    it.startedText
                ) {
                    it
                } else {
                    it.copy(startedText = text, startedOffset = null, startedOffsets = emptyList())
                }
            }
        }
    }

    private fun chooseStartOffset(offset: ZoneOffset) {
        if (mutableState.value.sequenceOptions != null) {
            editSequenceOptions { it.choose(offset) }
        } else {
            editOptions { it.copy(startedOffset = offset) }
        }
    }

    private fun editSequenceOptions(transform: (CatalogSequenceStart) -> CatalogSequenceStart) {
        synchronized(lifecycleLock) {
            val state = mutableState.value
            val draft = state.sequenceOptions ?: return
            if (!closed &&
                visible &&
                state.command == LauncherCommandState.Idle &&
                draft.issue != StartOptionsIssue.STALE_TEMPLATE
            ) {
                mutableState.update { it.copy(sequenceOptions = transform(draft)) }
            }
        }
    }

    private fun submitSequenceOptions(
        draft: CatalogSequenceStart,
        expected: ActiveSession?,
    ) {
        synchronized(lifecycleLock) {
            val state = mutableState.value
            if (closed ||
                !visible ||
                state.command != LauncherCommandState.Idle ||
                state.sequenceOptions !== draft ||
                draft.issue == StartOptionsIssue.STALE_TEMPLATE
            ) {
                return
            }
            val attempt = nextAttempt(expected)
            mutableState.update { it.copy(command = LauncherCommandState.Checking(attempt)) }
            pendingLaunchJob =
                scope.launch {
                    try {
                        val first = draft.resolve(wallClock.now(), zoneId())
                        if (first.issue != null) {
                            sequenceIssue(attempt, first)
                            return@launch
                        }
                        val conflict = initialLiveConflict?.invoke(draft.target) ?: hasLiveSession()
                        if (conflict && expected == null) {
                            publishAttempt(attempt, checkingAttempt(attempt), LauncherCommandState.Conflict("Occupied"))
                            return@launch
                        }
                        beginDurable(attempt, fromPreflight = false) {
                            commit(attempt, draft.target.id) { at, zone ->
                                val start = draft.resolve(at, zone)
                                if (start.issue != null) throw InvalidSequenceStart(start)
                                LauncherDurableCommand.StartSequence(
                                    draft.target.id.id,
                                    draft.target.revision,
                                    at,
                                    zone,
                                    requireNotNull(start.instant),
                                )
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: StaleLauncherTargetException) {
                        sequenceIssue(attempt, SequenceStartResolution(issue = StartOptionsIssue.STALE_TEMPLATE))
                    } catch (_: Exception) {
                        sequenceIssue(attempt, SequenceStartResolution(issue = StartOptionsIssue.READ_FAILURE))
                    }
                }
        }
    }

    private class InvalidSequenceStart(
        val result: SequenceStartResolution,
    ) : IllegalArgumentException()

    private fun sequenceIssue(
        attempt: Long,
        result: SequenceStartResolution,
    ) {
        synchronized(lifecycleLock) {
            val current = mutableState.value
            val draft = current.sequenceOptions ?: return
            if (attemptGeneration.get() != attempt ||
                (!checkingAttempt(attempt)(current.command) && !committingAttempt(attempt)(current.command))
            ) {
                return
            }
            mutableState.update {
                it.copy(
                    command = LauncherCommandState.Idle,
                    sequenceOptions = draft.reviewIssue(result, zoneId()),
                )
            }
        }
    }

    private fun submitOptions(
        approvedOverlap: Boolean,
        expected: ActiveSession? = null,
    ) {
        mutableState.value.sequenceOptions?.let {
            submitSequenceOptions(it, expected)
            return
        }
        val draft = (mutableState.value.options as? LauncherLoad.Content)?.value ?: return
        val approved = draft.overlap.takeIf { approvedOverlap }
        synchronized(lifecycleLock) {
            if (closed || !visible || mutableState.value.command != LauncherCommandState.Idle || draft.stale) return
            val attempt = nextAttempt(expected)
            mutableState.update { it.copy(command = LauncherCommandState.Checking(attempt)) }
            pendingLaunchJob = scope.launch { prepareOptions(attempt, draft, approved) }
        }
    }

    private suspend fun prepareOptions(
        attempt: Long,
        draft: StartOptionsDraft,
        approved: StartOptionsProposal?,
    ) {
        try {
            val zone = zoneId()
            val first =
                when (val validation = draft.validate(wallClock.now(), zone)) {
                    is StartOptionsValidation.Valid -> validation.proposal
                    is StartOptionsValidation.Invalid -> {
                        optionIssue(attempt, validation)
                        return
                    }
                }
            if (first.isLive && expectedSession(attempt) == null && hasLiveSession()) {
                publishAttempt(
                    attempt,
                    checkingAttempt(attempt),
                    LauncherCommandState.Conflict(
                        "Active session",
                        approved?.approves(first) == true,
                    ),
                )
                return
            }
            val interval = first.interval
            if (interval != null &&
                approved?.approves(first) != true &&
                overlapsCompletedHistory(interval.first, interval.second)
            ) {
                synchronized(lifecycleLock) {
                    if (optionAttemptCurrent(attempt, draft)) {
                        mutableState.update { state ->
                            state.copy(
                                options = LauncherLoad.Content(draft.copy(overlap = first, issue = null)),
                                command = LauncherCommandState.Idle,
                            )
                        }
                    }
                }
                return
            }
            if (zoneId() != zone) {
                optionIssue(attempt, StartOptionsValidation.Invalid(StartOptionsIssue.ZONE_CHANGED))
                return
            }
            synchronized(lifecycleLock) {
                if (!optionAttemptCurrent(attempt, draft)) return
                mutableState.update { it.copy(command = LauncherCommandState.Committing(attempt)) }
            }
            commitOptions(
                attempt,
                draft,
                zone,
                approved?.approves(first) == true,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            optionIssue(attempt, StartOptionsValidation.Invalid(StartOptionsIssue.SAVE_FAILURE))
        }
    }

    private fun optionAttemptCurrent(
        attempt: Long,
        draft: StartOptionsDraft,
    ): Boolean {
        val current = (mutableState.value.options as? LauncherLoad.Content)?.value
        return attemptGeneration.get() == attempt &&
            current?.draftVersion == draft.draftVersion &&
            current.template.id == draft.template.id &&
            mutableState.value.command is LauncherCommandState.Checking
    }

    private fun optionIssue(
        attempt: Long,
        invalid: StartOptionsValidation.Invalid,
    ) {
        synchronized(lifecycleLock) {
            if (attemptGeneration.get() != attempt) return
            val command = mutableState.value.command
            if (command !is LauncherCommandState.Checking && command !is LauncherCommandState.Committing) return
            mutableState.update { state ->
                val draft = (state.options as? LauncherLoad.Content)?.value ?: return@update state
                state.copy(
                    options =
                        LauncherLoad.Content(
                            draft.copy(
                                issue = invalid.issue,
                                stale = draft.stale || invalid.issue == StartOptionsIssue.STALE_TEMPLATE,
                                startedOffsets =
                                    if (invalid.issue ==
                                        StartOptionsIssue.AMBIGUOUS_START
                                    ) {
                                        invalid.offsets
                                    } else {
                                        draft.startedOffsets
                                    },
                                completedOffsets =
                                    if (invalid.issue ==
                                        StartOptionsIssue.AMBIGUOUS_END
                                    ) {
                                        invalid.offsets
                                    } else {
                                        draft.completedOffsets
                                    },
                            ),
                        ),
                    command = LauncherCommandState.Idle,
                )
            }
        }
    }

    @Suppress("LongMethod")
    private suspend fun commitOptions(
        attempt: Long,
        draft: StartOptionsDraft,
        zone: ZoneId,
        overlapApproved: Boolean,
    ) {
        val committed =
            try {
                val admission =
                    mutationGate.admit {
                        if (zoneId() != zone) {
                            throw StartOptionsValidationException(
                                StartOptionsValidation.Invalid(StartOptionsIssue.ZONE_CHANGED),
                            )
                        }
                        when (val validated = draft.validate(wallClock.now(), zone)) {
                            is StartOptionsValidation.Valid -> {
                                val proposal = validated.proposal
                                when {
                                    proposal.isLive ->
                                        LauncherDurableCommand.StartOptionsLive(
                                            proposal,
                                            overlapApproved,
                                        )
                                    proposal.startedAt == null -> LauncherDurableCommand.StartOptionsNoLive(proposal)
                                    else -> LauncherDurableCommand.StartOptionsTimed(proposal, overlapApproved)
                                }
                            }
                            is StartOptionsValidation.Invalid -> throw StartOptionsValidationException(validated)
                        }
                    }
                requireNotNull(admission).turn.run { executeAttempt(attempt, admission.command) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (invalid: StartOptionsValidationException) {
                optionIssue(attempt, invalid.validation)
                return
            } catch (_: PlanHistoricalOverlapException) {
                synchronized(lifecycleLock) {
                    if (attemptGeneration.get() == attempt) {
                        val proposal =
                            (
                                draft.validate(
                                    wallClock.now(),
                                    zone,
                                ) as? StartOptionsValidation.Valid
                            )?.proposal
                        mutableState.update { state ->
                            state.copy(
                                options = LauncherLoad.Content(draft.copy(overlap = proposal, issue = null)),
                                command = LauncherCommandState.Idle,
                            )
                        }
                    }
                }
                return
            } catch (_: ExpiredFinishTimerStartException) {
                optionIssue(attempt, StartOptionsValidation.Invalid(StartOptionsIssue.EXPIRED_FINISH))
                return
            } catch (conflict: LiveSessionConflictException) {
                publishCommitResult(attempt, LauncherCommandState.Conflict(conflict.message(), overlapApproved))
                return
            } catch (_: StaleLauncherTargetException) {
                optionIssue(attempt, StartOptionsValidation.Invalid(StartOptionsIssue.STALE_TEMPLATE))
                return
            } catch (_: Exception) {
                optionIssue(attempt, StartOptionsValidation.Invalid(StartOptionsIssue.SAVE_FAILURE))
                return
            }
        finishCommitted(attempt, committed)
    }

    private class StartOptionsValidationException(
        val validation: StartOptionsValidation.Invalid,
    ) : IllegalArgumentException()

    internal fun resetCreation() {
        synchronized(lifecycleLock) {
            cancelPendingLaunchLocked()
            val command = mutableState.value.command
            if (command is LauncherCommandState.Committing || command.isCommittedResult()) return
            pendingCreation = null
            mutableState.update { it.copy(command = LauncherCommandState.Idle) }
        }
    }

    internal fun launchCreation(
        creation: AuthoredLaunch,
        expected: ActiveSession? = null,
    ) {
        synchronized(lifecycleLock) {
            if (closed || !visible || mutableState.value.command != LauncherCommandState.Idle) return
            pendingCreation = creation
            val attempt = nextAttempt(expected)
            mutableState.update { it.copy(command = LauncherCommandState.Checking(attempt)) }
            pendingLaunchJob =
                scope.launch {
                    try {
                        if (replaceCommand == null && creation.isLive && expected == null && hasLiveSession()) {
                            publishAttempt(attempt, checkingAttempt(attempt), LauncherCommandState.Conflict("Occupied"))
                        } else {
                            val duration = if (replaceCommand == null) creation.countdown else Duration.ZERO
                            scheduleCommit(attempt, null, duration) {
                                commit(
                                    attempt,
                                    null,
                                ) { at, zone -> LauncherDurableCommand.Authored(creation, at, zone) }
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        publishAttempt(
                            attempt,
                            checkingAttempt(attempt),
                            LauncherCommandState.Rejected(failure.message()),
                        )
                    }
                }
        }
    }

    private fun launch(
        override: QuickMainValueOverride?,
        expected: ActiveSession? = null,
    ) {
        val target = (mutableState.value.selected as? LauncherLoad.Content)?.value ?: return
        synchronized(lifecycleLock) {
            if (closed ||
                !visible ||
                mutableState.value.command != LauncherCommandState.Idle ||
                mutableState.value.hasOptions ||
                mutableState.value.oneOff != null
            ) {
                return
            }
            lastOverride = override
            validateOverride(target, override)?.let { rejection ->
                mutableState.update { it.copy(command = LauncherCommandState.Rejected(rejection)) }
                return
            }
            val attemptId = nextAttempt(expected)
            mutableState.update { it.copy(command = LauncherCommandState.Checking(attemptId)) }
            pendingLaunchJob = scope.launch { prepareLaunch(attemptId, target, override) }
        }
    }

    private suspend fun prepareLaunch(
        attemptId: Long,
        target: LibraryLaunchTarget,
        override: QuickMainValueOverride?,
    ) {
        try {
            if (replaceCommand != null) {
                require(target is LibraryLaunchTarget.Activity)
                beginDurable(attemptId, fromPreflight = false) { commit(attemptId, target, override) }
                return
            }
            val hasConflict =
                initialLiveConflict?.invoke(target) ?: (target.catalogActions().startsLive && hasLiveSession())
            if (hasConflict && expectedSession(attemptId) == null) {
                publishAttempt(
                    attemptId,
                    { it is LauncherCommandState.Checking && it.attemptId == attemptId },
                    LauncherCommandState.Conflict("Another live session is already active"),
                )
                return
            }
            scheduleCommit(attemptId, target.id, target.startCountdown) { commit(attemptId, target, override) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (ignored: StaleLauncherTargetException) {
            rehydrateTarget(attemptId, target.id, checkingAttempt(attemptId))
        } catch (failure: Exception) {
            publishAttempt(
                attemptId,
                checkingAttempt(attemptId),
                LauncherCommandState.Rejected(failure.message()),
            )
        }
    }

    private fun scheduleCommit(
        attemptId: Long,
        targetId: LibraryTemplateId?,
        countdown: Duration,
        commit: suspend () -> Unit,
    ) {
        if (countdown.isZero) {
            beginDurable(attemptId, fromPreflight = false, commit)
            return
        }
        val startedAt = wallClock.now()
        val preflight =
            LauncherCommandState.Preflight(
                attemptId,
                targetId,
                countdown,
                startedAt,
                startedAt.plus(countdown),
            )
        if (!publishAttempt(attemptId, checkingAttempt(attemptId), preflight)) return
        val handle =
            preflightScheduler.schedule(countdown) {
                beginDurable(attemptId, fromPreflight = true, commit)
            }
        synchronized(lifecycleLock) {
            val current = mutableState.value.command
            if (attemptGeneration.get() == attemptId &&
                current is LauncherCommandState.Preflight &&
                current.attemptId == attemptId
            ) {
                preflightHandle = handle
            } else {
                handle.cancel()
            }
        }
    }

    private fun beginDurable(
        attemptId: Long,
        fromPreflight: Boolean,
        commit: suspend () -> Unit,
    ) {
        synchronized(lifecycleLock) {
            val current = mutableState.value.command
            val expected =
                if (fromPreflight) {
                    current is LauncherCommandState.Preflight && current.attemptId == attemptId
                } else {
                    current is LauncherCommandState.Checking && current.attemptId == attemptId
                }
            if (!expected || attemptGeneration.get() != attemptId || closed || !visible) return
            preflightHandle?.cancel()
            preflightHandle = null
            mutableState.update { it.copy(command = LauncherCommandState.Committing(attemptId)) }
            pendingLaunchJob = scope.launch { commit() }
        }
    }

    private suspend fun commit(
        attemptId: Long,
        target: LibraryLaunchTarget,
        override: QuickMainValueOverride?,
    ) = commit(attemptId, target.id) { now, zone ->
        when (target) {
            is LibraryLaunchTarget.Activity ->
                if (target.catalogActions().primary == CatalogPrimary.MARK) {
                    LauncherDurableCommand.CompleteNoLive(
                        target.id.id,
                        override,
                        target.revision,
                        now,
                        zone,
                    )
                } else {
                    LauncherDurableCommand.StartActivity(target.id.id, target.revision, now, zone)
                }
            is LibraryLaunchTarget.Sequence ->
                LauncherDurableCommand.StartSequence(target.id.id, target.revision, now, zone)
        }
    }

    private suspend fun commit(
        attemptId: Long,
        targetId: LibraryTemplateId?,
        build: (Instant, ZoneId) -> LauncherDurableCommand,
    ) {
        val committed =
            try {
                val admission = mutationGate.admit { build(wallClock.now(), zoneId()) }
                requireNotNull(admission).turn.run { executeAttempt(attemptId, admission.command) }
            } catch (invalid: InvalidSequenceStart) {
                sequenceIssue(attemptId, invalid.result)
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (conflict: LiveSessionConflictException) {
                publishCommitResult(attemptId, LauncherCommandState.Conflict(conflict.message()))
                return
            } catch (ignored: StaleLauncherTargetException) {
                if (mutableState.value.sequenceOptions != null) {
                    sequenceIssue(attemptId, SequenceStartResolution(issue = StartOptionsIssue.STALE_TEMPLATE))
                } else if (targetId != null) {
                    rehydrateTarget(attemptId, targetId, committingAttempt(attemptId))
                } else {
                    publishCommitResult(attemptId, LauncherCommandState.Rejected(ignored.message()))
                }
                return
            } catch (failure: Exception) {
                if (mutableState.value.sequenceOptions != null) {
                    sequenceIssue(attemptId, SequenceStartResolution(issue = StartOptionsIssue.SAVE_FAILURE))
                } else {
                    publishCommitResult(attemptId, LauncherCommandState.Rejected(failure.message()))
                }
                return
            }
        finishCommitted(attemptId, committed)
    }

    private suspend fun finishCommitted(
        attemptId: Long,
        committed: LauncherCommit,
    ) {
        if (!committed.isLive && replaceCommand == null && expectedSession(attemptId) == null) {
            publishCommitResult(attemptId, LauncherCommandState.Committed(committed))
            return
        }
        try {
            coordinateRuntimeStateChanged()
            publishCommitResult(attemptId, LauncherCommandState.Committed(committed))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            publishCommitResult(
                attemptId,
                LauncherCommandState.CommittedCoordinationFailure(committed, failure.message()),
            )
        }
    }

    private fun publishCommitResult(
        attemptId: Long,
        command: LauncherCommandState,
    ) {
        synchronized(lifecycleLock) {
            if (attemptGeneration.get() == attemptId && committingAttempt(attemptId)(mutableState.value.command)) {
                mutableState.update { it.copy(command = command) }
            }
        }
    }

    private fun rehydrateTarget(
        attemptId: Long,
        id: LibraryTemplateId,
        expected: (LauncherCommandState) -> Boolean,
    ) {
        val generation =
            synchronized(lifecycleLock) {
                if (attemptGeneration.get() != attemptId || !expected(mutableState.value.command)) {
                    return
                }
                selectedTargetId = id
                val next = targetGeneration.incrementAndGet()
                mutableState.update { it.copy(selected = LauncherLoad.Loading, command = LauncherCommandState.Idle) }
                next
            }
        readSelected(id, generation)
    }

    private fun retryLaunch() {
        if (mutableState.value.command !is LauncherCommandState.Conflict &&
            mutableState.value.command !is LauncherCommandState.Rejected
        ) {
            return
        }
        mutableState.update { it.copy(command = LauncherCommandState.Idle) }
        if (mutableState.value.oneOff != null) executeOneOff() else launch(lastOverride)
    }

    private fun abandonPendingLaunch() {
        synchronized(lifecycleLock) {
            cancelPendingLaunchLocked()
        }
    }

    private fun cancelPendingLaunchLocked() {
        val command = mutableState.value.command
        if (command !is LauncherCommandState.Checking && command !is LauncherCommandState.Preflight) return
        attemptGeneration.incrementAndGet()
        pendingLaunchJob?.cancel()
        pendingLaunchJob = null
        preflightHandle?.cancel()
        preflightHandle = null
        mutableState.update { it.copy(command = LauncherCommandState.Idle) }
    }

    private fun publishAttempt(
        attemptId: Long,
        expected: (LauncherCommandState) -> Boolean,
        command: LauncherCommandState,
    ): Boolean =
        synchronized(lifecycleLock) {
            if (attemptGeneration.get() != attemptId || !expected(mutableState.value.command) || closed || !visible) {
                false
            } else {
                mutableState.update { it.copy(command = command) }
                true
            }
        }

    private fun checkingAttempt(attemptId: Long): (LauncherCommandState) -> Boolean =
        { state ->
            state is LauncherCommandState.Checking && state.attemptId == attemptId
        }

    private fun committingAttempt(attemptId: Long): (LauncherCommandState) -> Boolean =
        { state ->
            state is LauncherCommandState.Committing && state.attemptId == attemptId
        }

    private fun validateOverride(
        target: LibraryLaunchTarget,
        override: QuickMainValueOverride?,
    ): String? {
        if (override == null) return null
        val activity = target as? LibraryLaunchTarget.Activity ?: return "Only an Activity accepts Main Value"
        if (activity.catalogActions().primary != CatalogPrimary.MARK) {
            return "Quick Main Value is only accepted for No-live completion"
        }
        if (activity.mainValue?.fieldId != override.fieldId) return "Main Value Field is stale or mismatched"
        return null
    }

    private fun Throwable.message(): String = message ?: javaClass.simpleName

    private companion object {
        const val DEFAULT_RECENT_LIMIT = 12
    }
}

internal fun QuickMainValueOverride.toEntryValue(): ActivityEntryValue =
    when (val value = value) {
        QuickMainValue.Missing -> ActivityEntryValue.Missing
        is QuickMainValue.Number -> ActivityEntryValue.Number(value.scaledValue)
    }
