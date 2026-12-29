@file:Suppress(
    "LongParameterList",
    "TooManyFunctions",
    "CyclomaticComplexMethod",
    "ReturnCount",
    "SwallowedException",
    "TooGenericExceptionCaught",
)

package com.alexandr5476.lifetracing.live

import com.alexandr5476.lifetracing.domain.ActiveSequenceState
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivityExecutionValueOverride
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotField
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.ExpandedLiveSequence
import com.alexandr5476.lifetracing.domain.ExpandedLiveSequenceOccurrence
import com.alexandr5476.lifetracing.domain.ExpandedLiveSequenceRead
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.ReusableActivityCatalogItem
import com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity
import com.alexandr5476.lifetracing.domain.RuntimeInsertionPlacement
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceIntervalId
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import com.alexandr5476.lifetracing.domain.StaleSequenceRouteException
import com.alexandr5476.lifetracing.domain.StaleSequenceTargetException
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.WallClock
import com.alexandr5476.lifetracing.domain.canCompleteStep
import com.alexandr5476.lifetracing.domain.previousCompletedStep
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.launcher.parseLauncherNumber
import com.alexandr5476.lifetracing.runtime.RuntimeMutationGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

internal sealed interface ExpandedSequenceFailure {
    data class Rejected(
        val message: String,
    ) : ExpandedSequenceFailure

    data class StaleTarget(
        val message: String,
    ) : ExpandedSequenceFailure

    data class Coordination(
        val message: String,
    ) : ExpandedSequenceFailure
}

internal sealed interface ExpandedSequenceConfirmation {
    data class GoNow(
        val occurrenceId: SequenceOccurrenceId,
    ) : ExpandedSequenceConfirmation

    data object EndEarly : ExpandedSequenceConfirmation
}

internal data class CurrentValueDraft(
    val occurrenceId: SequenceOccurrenceId,
    val values: Map<ActivitySnapshotFieldId, ActivityExecutionFieldValue?>,
    val numberTexts: Map<ActivitySnapshotFieldId, String>,
    val invalidNumberFields: Set<ActivitySnapshotFieldId> = emptySet(),
) {
    fun overrides(fields: List<ActivitySnapshotField>): List<ActivityExecutionValueOverride> =
        fields.map { ActivityExecutionValueOverride(it.id, values[it.id]) }
}

internal data class ExpandedLiveSequenceState(
    val sequence: ExpandedLiveSequence? = null,
    val loading: Boolean = true,
    val stale: Boolean = false,
    val readFailure: String? = null,
    val displayBaseline: RuntimeDisplayBaseline? = null,
    val commandInFlight: Boolean = false,
    val commandFailure: ExpandedSequenceFailure? = null,
    val currentValueDraft: CurrentValueDraft? = null,
    val confirmation: ExpandedSequenceConfirmation? = null,
    val catalog: List<ReusableActivityCatalogItem>? = null,
    val catalogLoading: Boolean = false,
    val catalogCanLoadMore: Boolean = false,
    val catalogFailure: String? = null,
) {
    // Retained data is not command authority until the latest canonical read succeeds.
    val confirmedSequence: ExpandedLiveSequence?
        get() = sequence.takeUnless { loading || stale || readFailure != null }
}

internal sealed interface ExpandedSequenceCommand {
    val expected: RuntimeDisplayIdentity.Sequence
    val executionId: SequenceExecutionId get() = expected.executionId
    val at: Instant

    data class Pause(
        override val expected: RuntimeDisplayIdentity.Sequence,
        override val at: Instant,
    ) : ExpandedSequenceCommand

    data class Resume(
        override val expected: RuntimeDisplayIdentity.Sequence,
        override val at: Instant,
    ) : ExpandedSequenceCommand

    data class Previous(
        override val expected: RuntimeDisplayIdentity.Sequence,
        val previous: SequenceOccurrenceId,
        val current: SequenceOccurrenceId?,
        val expectedUpdate: Instant,
        override val at: Instant,
    ) : ExpandedSequenceCommand

    data class PauseComment(
        override val expected: RuntimeDisplayIdentity.Sequence,
        val pause: SequenceIntervalId,
        val text: String?,
        override val at: Instant,
    ) : ExpandedSequenceCommand

    data class StartNext(
        override val expected: RuntimeDisplayIdentity.Sequence,
        override val at: Instant,
    ) : ExpandedSequenceCommand

    data class Complete(
        override val expected: RuntimeDisplayIdentity.Sequence,
        val occurrenceId: SequenceOccurrenceId,
        val values: List<ActivityExecutionValueOverride>,
        override val at: Instant,
    ) : ExpandedSequenceCommand

    data class GoNow(
        override val expected: RuntimeDisplayIdentity.Sequence,
        val occurrenceId: SequenceOccurrenceId,
        override val at: Instant,
    ) : ExpandedSequenceCommand

    data class MakeNext(
        override val expected: RuntimeDisplayIdentity.Sequence,
        val occurrenceId: SequenceOccurrenceId,
        override val at: Instant,
    ) : ExpandedSequenceCommand

    data class DoAgain(
        override val expected: RuntimeDisplayIdentity.Sequence,
        val occurrenceId: SequenceOccurrenceId,
        val placement: RuntimeInsertionPlacement,
        override val at: Instant,
    ) : ExpandedSequenceCommand

    data class RuntimeAddAuthored(
        override val expected: RuntimeDisplayIdentity.Sequence,
        val draft: ActivityTemplateDraft,
        val saveToLibrary: Boolean,
        val placement: RuntimeInsertionPlacement,
        override val at: Instant,
    ) : ExpandedSequenceCommand

    data class RuntimeAdd(
        override val expected: RuntimeDisplayIdentity.Sequence,
        val source: ActivityEntrySource,
        val placement: RuntimeInsertionPlacement,
        override val at: Instant,
    ) : ExpandedSequenceCommand

    data class SaveValues(
        override val expected: RuntimeDisplayIdentity.Sequence,
        val occurrenceId: SequenceOccurrenceId,
        val values: List<ActivityExecutionValueOverride>,
        override val at: Instant,
    ) : ExpandedSequenceCommand

    data class EndEarly(
        override val expected: RuntimeDisplayIdentity.Sequence,
        override val at: Instant,
    ) : ExpandedSequenceCommand
}

internal data class ExpandedSequenceActions(
    val pause: Boolean = false,
    val resume: Boolean = false,
    val startNext: Boolean = false,
    val completeCurrent: Boolean = false,
    val editCurrentValues: Boolean = false,
    val goNow: Boolean = false,
    val makeNext: Boolean = false,
    val runtimeAdd: Boolean = false,
    val doAgain: Boolean = false,
    val endEarly: Boolean = true,
)

internal fun expandedActions(state: ActiveSequenceState): ExpandedSequenceActions =
    when (state) {
        ActiveSequenceState.RUNNING_CURRENT ->
            ExpandedSequenceActions(
                pause = true,
                completeCurrent = state.canCompleteStep,
                editCurrentValues = true,
                goNow = true,
                makeNext = true,
                runtimeAdd = true,
                doAgain = true,
            )
        ActiveSequenceState.PAUSED_CURRENT -> ExpandedSequenceActions(resume = true, editCurrentValues = true)
        ActiveSequenceState.WAITING_NEXT ->
            ExpandedSequenceActions(startNext = true, goNow = true, runtimeAdd = true, doAgain = true)
        ActiveSequenceState.RUNNING_TRANSITION_COUNTDOWN ->
            ExpandedSequenceActions(pause = true, goNow = true, runtimeAdd = true, doAgain = true)
        ActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN -> ExpandedSequenceActions(resume = true)
    }

internal fun validRuntimePlacements(state: ActiveSequenceState): Set<RuntimeInsertionPlacement> =
    when (state) {
        ActiveSequenceState.RUNNING_CURRENT ->
            setOf(RuntimeInsertionPlacement.TO_END, RuntimeInsertionPlacement.AFTER_CURRENT)
        ActiveSequenceState.WAITING_NEXT,
        ActiveSequenceState.RUNNING_TRANSITION_COUNTDOWN,
        -> setOf(RuntimeInsertionPlacement.TO_END, RuntimeInsertionPlacement.START_NOW)
        ActiveSequenceState.PAUSED_CURRENT,
        ActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN,
        -> emptySet()
    }

internal class ExpandedLiveSequenceController(
    private val scope: CoroutineScope,
    val executionId: SequenceExecutionId,
    private val read: suspend (SequenceExecutionId) -> ExpandedLiveSequenceRead,
    private val execute: suspend (ExpandedSequenceCommand) -> Unit,
    private val coordinateRuntimeStateChanged: suspend () -> Unit,
    semanticGeneration: StateFlow<Long>,
    private val displayBaseline: () -> RuntimeDisplayBaseline?,
    private val readCatalog: suspend (ReusableActivityCatalogItem?) -> List<ReusableActivityCatalogItem>,
    private val wallClock: WallClock,
    private val onCurrentValueCommandCaptured: (() -> Unit)? = null,
    private val mutationGate: RuntimeMutationGate = RuntimeMutationGate(),
) {
    private val loadGeneration = AtomicLong()
    private val commandCaptureLock = Any()
    private var commandReservations = 0
    private val mutableState = MutableStateFlow(ExpandedLiveSequenceState())
    val state: StateFlow<ExpandedLiveSequenceState> = mutableState
    private val initialSemanticGeneration = semanticGeneration.value
    private val invalidationJob: Job =
        scope.launch {
            var handled = initialSemanticGeneration
            semanticGeneration.collect { generation ->
                if (generation != handled) {
                    handled = generation
                    refresh()
                }
            }
        }

    init {
        refresh()
    }

    fun refresh() {
        val generation =
            synchronized(commandCaptureLock) {
                loadGeneration.incrementAndGet().also {
                    mutableState.update { state -> state.copy(loading = true, readFailure = null, confirmation = null) }
                }
            }
        scope.launch {
            try {
                when (val result = read(executionId)) {
                    is ExpandedLiveSequenceRead.Active -> {
                        synchronized(commandCaptureLock) {
                            if (loadGeneration.get() == generation) publish(result.value)
                        }
                    }
                    ExpandedLiveSequenceRead.StaleOrInactive -> {
                        synchronized(commandCaptureLock) {
                            if (loadGeneration.get() == generation) {
                                mutableState.update {
                                    it.copy(
                                        loading = false,
                                        stale = true,
                                        displayBaseline = null,
                                        currentValueDraft = null,
                                    )
                                }
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                synchronized(commandCaptureLock) {
                    if (loadGeneration.get() == generation) {
                        mutableState.update { it.copy(loading = false, readFailure = failure.message()) }
                    }
                }
            }
        }
    }

    fun loadRuntimeAddCatalog() {
        if (mutableState.value.catalog != null || mutableState.value.catalogLoading) return
        loadRuntimeAddCatalogPage(null)
    }

    fun loadMoreRuntimeAddCatalog() {
        val catalog = mutableState.value.catalog ?: return
        if (!mutableState.value.catalogCanLoadMore || mutableState.value.catalogLoading) return
        loadRuntimeAddCatalogPage(catalog.last())
    }

    private fun loadRuntimeAddCatalogPage(after: ReusableActivityCatalogItem?) {
        mutableState.update { it.copy(catalogLoading = true) }
        scope.launch {
            try {
                val page = readCatalog(after)
                mutableState.update {
                    it.copy(
                        catalog = if (after == null) page else it.catalog.orEmpty() + page,
                        catalogLoading = false,
                        catalogCanLoadMore = page.size == ACTIVITY_PICKER_PAGE_SIZE,
                        catalogFailure = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutableState.update { it.copy(catalogLoading = false, catalogFailure = failure.message()) }
            }
        }
    }

    private val ExpandedLiveSequence.target get() = RuntimeDisplayIdentity.capture(runtime)

    fun pause() =
        submit { sequence ->
            ExpandedSequenceCommand
                .Pause(sequence.target, wallClock.now())
                .takeIf { expandedActions(sequence.state).pause }
        }

    fun resume() =
        submit { sequence ->
            ExpandedSequenceCommand
                .Resume(sequence.target, wallClock.now())
                .takeIf { expandedActions(sequence.state).resume }
        }

    fun previous() =
        submit { sequence ->
            val root = sequence.runtime.execution
            root.previousCompletedStep()?.let {
                ExpandedSequenceCommand.Previous(
                    sequence.target,
                    it.id,
                    root.currentOccurrenceId,
                    root.updatedAt,
                    wallClock.now(),
                )
            }
        }

    fun savePauseComment(
        pause: SequenceIntervalId,
        text: String?,
    ) = submit { sequence ->
        ExpandedSequenceCommand.PauseComment(sequence.target, pause, text, wallClock.now())
    }

    fun startNext() =
        submit { sequence ->
            ExpandedSequenceCommand
                .StartNext(sequence.target, wallClock.now())
                .takeIf { expandedActions(sequence.state).startNext }
        }

    fun completeCurrent() =
        submit(capturesCurrentValues = true) { sequence ->
            val occurrenceId = sequence.runtime.execution.currentOccurrenceId ?: return@submit null
            val draft = mutableState.value.currentValueDraft?.takeIf { it.occurrenceId == occurrenceId }
            if (draft?.invalidNumberFields?.isNotEmpty() == true) return@submit null
            ExpandedSequenceCommand
                .Complete(
                    sequence.target,
                    occurrenceId,
                    draft
                        ?.overrides(
                            sequence.occurrences
                                .single { it.occurrence.id == occurrenceId }
                                .activity.fields,
                        ).orEmpty(),
                    wallClock.now(),
                ).takeIf { expandedActions(sequence.state).completeCurrent }
        }

    fun requestGoNow(occurrenceId: SequenceOccurrenceId) =
        synchronized(commandCaptureLock) {
            val sequence = active() ?: return@synchronized reject()
            if (!canGoNow(sequence, occurrenceId)) return@synchronized reject()
            if (sequence.runtime.snapshot.settings.confirmJump) {
                mutableState.update { it.copy(confirmation = ExpandedSequenceConfirmation.GoNow(occurrenceId)) }
            } else {
                goNowConfirmed(occurrenceId)
            }
        }

    fun makeNext(occurrenceId: SequenceOccurrenceId) =
        submit { sequence ->
            ExpandedSequenceCommand
                .MakeNext(sequence.target, occurrenceId, wallClock.now())
                .takeIf {
                    expandedActions(sequence.state).makeNext &&
                        occurrence(sequence, occurrenceId)?.occurrence?.status == RuntimeOccurrenceStatus.NOT_STARTED
                }
        }

    fun doAgain(
        occurrenceId: SequenceOccurrenceId,
        placement: RuntimeInsertionPlacement,
    ) = submit { sequence ->
        ExpandedSequenceCommand
            .DoAgain(sequence.target, occurrenceId, placement, wallClock.now())
            .takeIf {
                expandedActions(sequence.state).doAgain &&
                    placement in validRuntimePlacements(sequence.state) &&
                    occurrence(sequence, occurrenceId)?.occurrence?.status == RuntimeOccurrenceStatus.COMPLETED
            }
    }

    fun runtimeAddTemplate(
        templateId: ActivityTemplateId,
        placement: RuntimeInsertionPlacement,
        expectedSequence: ExpandedLiveSequence? = null,
        onAdmitted: () -> Unit = {},
    ) = runtimeAdd(ActivityEntrySource.Template(templateId), placement, expectedSequence, onAdmitted)

    fun runtimeAddOneOff(
        draft: ActivitySnapshotDraft,
        placement: RuntimeInsertionPlacement,
        expectedSequence: ExpandedLiveSequence? = null,
        onAdmitted: () -> Unit = {},
    ) = runtimeAdd(ActivityEntrySource.OneOff(draft), placement, expectedSequence, onAdmitted)

    fun runtimeAddAuthored(
        draft: ActivityTemplateDraft,
        saveToLibrary: Boolean,
        placement: RuntimeInsertionPlacement,
        expectedSequence: ExpandedLiveSequence?,
        onAdmitted: () -> Unit,
    ) = submitRuntimeAdd(placement, expectedSequence, onAdmitted) { target ->
        ExpandedSequenceCommand.RuntimeAddAuthored(target, draft, saveToLibrary, placement, wallClock.now())
    }

    fun requestEndEarly() =
        synchronized(commandCaptureLock) {
            val sequence = active() ?: return@synchronized reject()
            if (!expandedActions(sequence.state).endEarly) return@synchronized reject()
            if (sequence.runtime.snapshot.settings.confirmEarlyEnd) {
                mutableState.update { it.copy(confirmation = ExpandedSequenceConfirmation.EndEarly) }
            } else {
                endEarlyConfirmed()
            }
        }

    fun confirmPending() =
        synchronized(commandCaptureLock) {
            when (val confirmation = mutableState.value.confirmation) {
                is ExpandedSequenceConfirmation.GoNow -> goNowConfirmed(confirmation.occurrenceId)
                ExpandedSequenceConfirmation.EndEarly -> endEarlyConfirmed()
                null -> return@synchronized
            }
            mutableState.update { it.copy(confirmation = null) }
        }

    fun dismissConfirmation() {
        mutableState.update { it.copy(confirmation = null) }
    }

    fun editNumber(
        fieldId: ActivitySnapshotFieldId,
        text: String,
    ) = editDraft(fieldId) { field, draft ->
        require(field.type == CustomFieldType.NUMBER)
        val parsed = text.takeUnless(String::isBlank)?.let { parseLauncherNumber(it, field.displayPrecision) }
        draft.copy(
            values = draft.values + (fieldId to parsed?.let { NumberExecutionValue(fieldId, it) }),
            numberTexts = draft.numberTexts + (fieldId to text),
            invalidNumberFields =
                if (text.isBlank() || parsed != null) {
                    draft.invalidNumberFields - fieldId
                } else {
                    draft.invalidNumberFields + fieldId
                },
        )
    }

    fun editText(
        fieldId: ActivitySnapshotFieldId,
        text: String,
    ) = editDraft(fieldId) { field, draft ->
        require(field.type == CustomFieldType.TEXT)
        draft.copy(values = draft.values + (fieldId to TextExecutionValue(fieldId, text)))
    }

    fun editCategory(
        fieldId: ActivitySnapshotFieldId,
        optionId: ActivitySnapshotCategoryOptionId?,
    ) = editDraft(fieldId) { field, draft ->
        require(field.type == CustomFieldType.CATEGORY)
        require(optionId == null || field.categoryOptions.any { it.id == optionId })
        draft.copy(values = draft.values + (fieldId to optionId?.let { CategoryExecutionValue(fieldId, it) }))
    }

    fun markMissing(fieldId: ActivitySnapshotFieldId) =
        editDraft(fieldId) { _, draft ->
            draft.copy(
                values = draft.values + (fieldId to null),
                numberTexts = draft.numberTexts + (fieldId to ""),
                invalidNumberFields = draft.invalidNumberFields - fieldId,
            )
        }

    fun saveCurrentValues() =
        submit(capturesCurrentValues = true) { sequence ->
            val occurrenceId = sequence.runtime.execution.currentOccurrenceId ?: return@submit null
            val row = occurrence(sequence, occurrenceId) ?: return@submit null
            val draft =
                mutableState.value.currentValueDraft?.takeIf { it.occurrenceId == occurrenceId } ?: return@submit null
            ExpandedSequenceCommand
                .SaveValues(
                    sequence.target,
                    occurrenceId,
                    draft.overrides(row.activity.fields),
                    wallClock.now(),
                ).takeIf {
                    expandedActions(sequence.state).editCurrentValues &&
                        row.activity.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING &&
                        draft.invalidNumberFields.isEmpty()
                }
        }

    fun close() {
        invalidationJob.cancel()
    }

    private fun goNowConfirmed(occurrenceId: SequenceOccurrenceId) =
        submit { sequence ->
            ExpandedSequenceCommand
                .GoNow(sequence.target, occurrenceId, wallClock.now())
                .takeIf { canGoNow(sequence, occurrenceId) }
        }

    private fun endEarlyConfirmed() =
        submit { sequence ->
            ExpandedSequenceCommand
                .EndEarly(sequence.target, wallClock.now())
                .takeIf { expandedActions(sequence.state).endEarly }
        }

    private fun runtimeAdd(
        source: ActivityEntrySource,
        placement: RuntimeInsertionPlacement,
        expectedSequence: ExpandedLiveSequence?,
        onAdmitted: () -> Unit,
    ) = submitRuntimeAdd(placement, expectedSequence, onAdmitted) { target ->
        ExpandedSequenceCommand.RuntimeAdd(target, source, placement, wallClock.now())
    }

    private fun submitRuntimeAdd(
        placement: RuntimeInsertionPlacement,
        expectedSequence: ExpandedLiveSequence?,
        onAdmitted: () -> Unit,
        command: (RuntimeDisplayIdentity.Sequence) -> ExpandedSequenceCommand,
    ) = synchronized(commandCaptureLock) {
        // Authority can disappear before Compose disposes an enabled callback.
        // A suspended/repeated attempt neither consumes the draft nor creates feedback.
        if (mutableState.value.loading || mutableState.value.commandInFlight) return@synchronized
        submit(onAdmitted = onAdmitted) { sequence ->
            val matchesContext =
                expectedSequence == null ||
                    (
                        expectedSequence.runtime.execution.id == sequence.runtime.execution.id &&
                            expectedSequence.runtime.execution.currentOccurrenceId ==
                            sequence.runtime.execution.currentOccurrenceId &&
                            expectedSequence.state == sequence.state
                    )
            command(sequence.target).takeIf {
                matchesContext &&
                    expandedActions(sequence.state).runtimeAdd &&
                    placement in validRuntimePlacements(sequence.state)
            }
        }
    }

    private fun editDraft(
        fieldId: ActivitySnapshotFieldId,
        transform: (ActivitySnapshotField, CurrentValueDraft) -> CurrentValueDraft,
    ) {
        synchronized(commandCaptureLock) {
            if (mutableState.value.commandInFlight) return
            val sequence = active() ?: return reject()
            if (!expandedActions(sequence.state).editCurrentValues) return reject()
            val occurrenceId = sequence.runtime.execution.currentOccurrenceId ?: return reject()
            val row = occurrence(sequence, occurrenceId) ?: return reject()
            val field = row.activity.fields.singleOrNull { it.id == fieldId } ?: return reject()
            val draft =
                mutableState.value.currentValueDraft?.takeIf { it.occurrenceId == occurrenceId }
                    ?: return reject()
            try {
                mutableState.update { it.copy(currentValueDraft = transform(field, draft), commandFailure = null) }
            } catch (failure: IllegalArgumentException) {
                mutableState.update { it.copy(commandFailure = ExpandedSequenceFailure.Rejected(failure.message())) }
            }
        }
    }

    private fun canGoNow(
        sequence: ExpandedLiveSequence,
        occurrenceId: SequenceOccurrenceId,
    ): Boolean =
        expandedActions(sequence.state).goNow &&
            occurrence(sequence, occurrenceId)?.occurrence?.status == RuntimeOccurrenceStatus.NOT_STARTED

    private fun occurrence(
        sequence: ExpandedLiveSequence,
        id: SequenceOccurrenceId,
    ): ExpandedLiveSequenceOccurrence? = sequence.occurrences.singleOrNull { it.occurrence.id == id }

    private fun active(): ExpandedLiveSequence? = mutableState.value.confirmedSequence

    private fun reject() {
        mutableState.update {
            it.copy(commandFailure = ExpandedSequenceFailure.Rejected("Action is not valid for the loaded runtime"))
        }
    }

    private fun submit(
        capturesCurrentValues: Boolean = false,
        onAdmitted: () -> Unit = {},
        build: (ExpandedLiveSequence) -> ExpandedSequenceCommand?,
    ) {
        val admission =
            synchronized(commandCaptureLock) {
                mutationGate.admit {
                    if (capturesCurrentValues && mutableState.value.commandInFlight) {
                        reject()
                        return@admit null
                    }
                    val command = active()?.let(build)
                    if (command == null || command.executionId != executionId) {
                        reject()
                        return@admit null
                    }
                    if (capturesCurrentValues) onCurrentValueCommandCaptured?.invoke()
                    reserveCommand()
                    command
                }
            }
        admission ?: return
        // This reports FIFO command admission, never an attempted or completed write.
        onAdmitted()
        scope.launch {
            var commandFailure: ExpandedSequenceFailure? = null
            try {
                admission.turn.run {
                    mutableState.update { it.copy(commandFailure = null) }
                    try {
                        execute(admission.command)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: StaleSequenceRouteException) {
                        mutableState.update { it.copy(stale = true, currentValueDraft = null) }
                    } catch (failure: StaleSequenceTargetException) {
                        commandFailure = ExpandedSequenceFailure.StaleTarget(failure.message())
                    } catch (failure: Exception) {
                        commandFailure = ExpandedSequenceFailure.Rejected(failure.message())
                    }
                }
                try {
                    coordinateRuntimeStateChanged()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    commandFailure = ExpandedSequenceFailure.Coordination(failure.message())
                    refresh()
                }
            } finally {
                releaseCommand(commandFailure)
            }
        }
    }

    private fun reserveCommand() {
        commandReservations++
        mutableState.update { it.copy(commandInFlight = true, commandFailure = null) }
    }

    private fun releaseCommand(commandFailure: ExpandedSequenceFailure?) {
        synchronized(commandCaptureLock) {
            check(commandReservations > 0)
            commandReservations--
            mutableState.update {
                it.copy(
                    commandInFlight = commandReservations > 0,
                    commandFailure = commandFailure,
                )
            }
        }
    }

    private fun publish(sequence: ExpandedLiveSequence) {
        require(sequence.runtime.execution.id == executionId)
        val currentId = sequence.runtime.execution.currentOccurrenceId
        val priorDraft = mutableState.value.currentValueDraft?.takeIf { it.occurrenceId == currentId }
        val draft =
            priorDraft ?: currentId?.let { id -> draftFor(sequence.occurrences.single { it.occurrence.id == id }) }
        mutableState.update {
            it.copy(
                sequence = sequence,
                loading = false,
                stale = false,
                readFailure = null,
                displayBaseline = displayBaseline().forRuntime(sequence.runtime),
                currentValueDraft = draft,
            )
        }
    }

    private fun draftFor(row: ExpandedLiveSequenceOccurrence): CurrentValueDraft {
        val actual =
            (row.childExecution?.values ?: row.occurrence.pendingValues)
                ?.associateBy(ActivityExecutionFieldValue::snapshotFieldId)
                .orEmpty()
        val values =
            row.activity.fields.associate { field ->
                field.id to
                    if (row.childExecution != null ||
                        row.occurrence.pendingValues != null
                    ) {
                        actual[field.id]
                    } else {
                        field.defaultValue()
                    }
            }
        return CurrentValueDraft(
            row.occurrence.id,
            values,
            row.activity.fields.filter { it.type == CustomFieldType.NUMBER }.associate { field ->
                val number = values[field.id] as? NumberExecutionValue
                field.id to formatLauncherNumber(number?.scaledValue, field.displayPrecision)
            },
        )
    }

    private fun ActivitySnapshotField.defaultValue(): ActivityExecutionFieldValue? =
        when (type) {
            CustomFieldType.NUMBER -> defaultNumberScaled?.let { NumberExecutionValue(id, it) }
            CustomFieldType.CATEGORY -> defaultCategoryOptionId?.let { CategoryExecutionValue(id, it) }
            CustomFieldType.TEXT -> defaultText?.let { TextExecutionValue(id, it) }
        }

    private fun Throwable.message(): String = message ?: javaClass.simpleName
}

private const val ACTIVITY_PICKER_PAGE_SIZE = 50
