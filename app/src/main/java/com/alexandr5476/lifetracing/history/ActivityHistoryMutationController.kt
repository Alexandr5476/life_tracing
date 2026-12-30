@file:Suppress(
    "CyclomaticComplexMethod",
    "ComplexCondition",
    "LongMethod",
    "LongParameterList",
    "ReturnCount",
    "TooGenericExceptionCaught",
    "TooManyFunctions",
)

package com.alexandr5476.lifetracing.history

import androidx.lifecycle.ViewModel
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrection
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrectionPolicy
import com.alexandr5476.lifetracing.domain.ActivityHistoryDetail
import com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.HistoryReplacementActivity
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

enum class ActivityHistoryMutationIssue {
    INVALID_DATE_TIME,
    NONEXISTENT_LOCAL_TIME,
    AMBIGUOUS_LOCAL_TIME,
    FUTURE_COMPLETION,
    REVERSED_INTERVAL,
    INVALID_PAUSE,
    INVALID_NUMBER,
    INVALID_CATEGORY,
    STALE,
    SAVE_FAILURE,
    DELETE_FAILURE,
}

data class ActivityHistoryFieldDraft(
    val type: CustomFieldType,
    val numberText: String = "",
    val selectedOptionId: ActivitySnapshotCategoryOptionId? = null,
    val text: String = "",
    val missing: Boolean = false,
    val numberWasEdited: Boolean = false,
    val originalNumberText: String = numberText,
)

data class ActivityHistoryCorrectionDraft(
    val executionId: ActivityExecutionId,
    val expectedUpdatedAt: Instant,
    val eventZoneId: ZoneId,
    val startedText: String?,
    val completedText: String,
    val startedOffset: ZoneOffset? = null,
    val completedOffset: ZoneOffset? = null,
    val startedOffsets: List<ZoneOffset> = emptyList(),
    val completedOffsets: List<ZoneOffset> = emptyList(),
    val values: Map<ActivitySnapshotFieldId, ActivityHistoryFieldDraft>,
    val shortComment: String,
    val originalShortComment: String?,
    val shortCommentWasEdited: Boolean = false,
    val endZoneId: ZoneId = eventZoneId,
    val replacement: HistoryReplacementActivity? = null,
    val priorValues: Map<ActivitySnapshotFieldId, ActivityHistoryFieldDraft>? = null,
    val pauses: List<PauseDraft> = emptyList(),
)

enum class RecordBoundary { STARTED, COMPLETED }

data class ActivityHistoryMutationState(
    val publication: Long = 0,
    val draftGeneration: Long = 0,
    val correctionCommitted: Boolean = false,
    val issueFieldId: ActivitySnapshotFieldId? = null,
    val issueEndpoint: RecordBoundary? = null,
    val load: HistoryDetailLoad<ActivityHistoryDetail> = HistoryDetailLoad.Loading,
    val draft: ActivityHistoryCorrectionDraft? = null,
    val deleteConfirmation: Boolean = false,
    val overlapWarning: Boolean = false,
    val isMutating: Boolean = false,
    val issue: ActivityHistoryMutationIssue? = null,
    val refreshGeneration: Long = 0,
    val deleted: Boolean = false,
    val supportsPlanDetails: Boolean = false,
    val directEditor: Boolean = false,
)

sealed interface ActivityHistoryMutationAction {
    data object Retry : ActivityHistoryMutationAction

    data object BeginCorrection : ActivityHistoryMutationAction

    data class ChooseActivity(
        val candidate: HistoryReplacementActivity,
    ) : ActivityHistoryMutationAction

    data object Cancel : ActivityHistoryMutationAction

    data class EditStarted(
        val text: String,
    ) : ActivityHistoryMutationAction

    data class EditCompleted(
        val text: String,
    ) : ActivityHistoryMutationAction

    data class EditComment(
        val text: String,
    ) : ActivityHistoryMutationAction

    data class SelectStartedOffset(
        val offset: ZoneOffset,
    ) : ActivityHistoryMutationAction

    data class SelectCompletedOffset(
        val offset: ZoneOffset,
    ) : ActivityHistoryMutationAction

    data class EditPause(
        val id: ActivityExecutionPauseId,
        val part: PausePart,
        val text: String,
        val offset: ZoneOffset? = null,
    ) : ActivityHistoryMutationAction

    data class EditNumber(
        val id: ActivitySnapshotFieldId,
        val text: String,
    ) : ActivityHistoryMutationAction

    data class EditText(
        val id: ActivitySnapshotFieldId,
        val text: String,
    ) : ActivityHistoryMutationAction

    data class SelectCategory(
        val id: ActivitySnapshotFieldId,
        val optionId: ActivitySnapshotCategoryOptionId,
    ) : ActivityHistoryMutationAction

    data class SetMissing(
        val id: ActivitySnapshotFieldId,
        val missing: Boolean,
    ) : ActivityHistoryMutationAction

    data object Save : ActivityHistoryMutationAction

    data object ProceedOverlap : ActivityHistoryMutationAction

    data object CancelOverlap : ActivityHistoryMutationAction

    data object RequestDelete : ActivityHistoryMutationAction

    data object ConfirmDelete : ActivityHistoryMutationAction
}

class ActivityHistoryMutationController internal constructor(
    private val scope: CoroutineScope,
    val executionId: ActivityExecutionId,
    private val readDetail: suspend (ActivityExecutionId) -> ActivityHistoryDetail?,
    private val correct: suspend (ActivityExecutionId, ActivityHistoryCorrection, Instant) -> Unit,
    private val softDelete: suspend (ActivityExecutionId, Instant, Instant) -> Unit,
    private val now: () -> Instant = Instant::now,
    private val overlaps: suspend (Instant, Instant, ActivityExecutionId) -> Boolean = { _, _, _ -> false },
    internal val replacements: HistoryReplacementSource? = null,
    private val correctPlanDetails: (suspend (ActivityExecutionId, ActivityHistoryCorrection, Instant) -> Unit)? = null,
) {
    private val mutableState =
        MutableStateFlow(
            ActivityHistoryMutationState(
                supportsPlanDetails =
                    correctPlanDetails != null,
            ),
        )
    val state: StateFlow<ActivityHistoryMutationState> = mutableState
    private var operation: Job? = null
    private var pendingCorrection: PendingCorrection? = null
    private var pendingDelete: Pair<ActivityExecutionId, Instant>? = null
    private var closed = false

    init {
        reload()
    }

    fun dispatch(action: ActivityHistoryMutationAction) {
        if (closed || mutableState.value.deleted) return
        val detail = (mutableState.value.load as? HistoryDetailLoad.Content)?.value
        if (detail?.canEditTime == false && action.editsTime()) return
        // A non-durable publication prevents an immediate retry/failure from retaining old actions.
        mutableState.update { it.copy(publication = it.publication + 1) }
        when (action) {
            ActivityHistoryMutationAction.Retry -> reload()
            ActivityHistoryMutationAction.BeginCorrection -> beginCorrection()
            ActivityHistoryMutationAction.Cancel -> cancelTransient()
            is ActivityHistoryMutationAction.ChooseActivity ->
                if (detail != null) {
                    editDraft { withActivity(detail, action.candidate) }
                }
            is ActivityHistoryMutationAction.EditStarted ->
                editDraft {
                    if (startedText ==
                        action.text
                    ) {
                        this
                    } else {
                        withEditedTime(action.text, detail?.root?.startedAt, start = true)
                    }
                }
            is ActivityHistoryMutationAction.EditCompleted ->
                editDraft {
                    if (completedText ==
                        action.text
                    ) {
                        this
                    } else {
                        withEditedTime(action.text, detail?.root?.completedAt, start = false)
                    }
                }
            is ActivityHistoryMutationAction.EditPause ->
                editDraft {
                    copy(pauses = pauses.map { if (it.source.id == action.id) it.edit(action) else it })
                }
            is ActivityHistoryMutationAction.EditComment ->
                editDraft { copy(shortComment = action.text, shortCommentWasEdited = true) }
            is ActivityHistoryMutationAction.SelectStartedOffset -> editDraft { copy(startedOffset = action.offset) }
            is ActivityHistoryMutationAction.SelectCompletedOffset ->
                editDraft {
                    copy(
                        completedOffset = action.offset,
                    )
                }
            is ActivityHistoryMutationAction.EditNumber ->
                editValue(
                    action.id,
                ) {
                    copy(
                        numberText = action.text,
                        missing = false,
                        numberWasEdited =
                            when {
                                missing -> true
                                numberText == action.text -> numberWasEdited
                                else -> originalNumberText != action.text
                            },
                    )
                }
            is ActivityHistoryMutationAction.EditText ->
                editValue(
                    action.id,
                ) { copy(text = action.text, missing = false) }
            is ActivityHistoryMutationAction.SelectCategory ->
                editValue(action.id) {
                    copy(selectedOptionId = action.optionId, missing = false)
                }
            is ActivityHistoryMutationAction.SetMissing -> editValue(action.id) { copy(missing = action.missing) }
            ActivityHistoryMutationAction.Save -> save()
            ActivityHistoryMutationAction.ProceedOverlap -> proceedOverlap()
            ActivityHistoryMutationAction.CancelOverlap -> cancelOverlap()
            ActivityHistoryMutationAction.RequestDelete -> requestDelete()
            ActivityHistoryMutationAction.ConfirmDelete -> delete()
        }
    }

    internal fun enterEditor() {
        mutableState.update { it.copy(directEditor = true) }
        beginCorrection()
    }

    fun handleBack(): Boolean {
        val state = mutableState.value
        if (state.isMutating) return true
        if (state.draft != null &&
            (!state.directEditor || state.unsavedChanges) ||
            state.deleteConfirmation ||
            state.overlapWarning
        ) {
            cancelTransient()
            return true
        }
        return false
    }

    fun close() {
        closed = true
        operation?.cancel()
    }

    private fun reload(issue: ActivityHistoryMutationIssue? = null) {
        if (closed || mutableState.value.isMutating) return
        operation?.cancel()
        pendingCorrection = null
        pendingDelete = null
        mutableState.update {
            it.copy(
                refreshGeneration = it.refreshGeneration + if (issue == ActivityHistoryMutationIssue.STALE) 1 else 0,
                load = HistoryDetailLoad.Loading,
                draft = null,
                deleteConfirmation = false,
                overlapWarning = false,
            )
        }
        operation =
            scope.launch {
                try {
                    val detail = readCanonicalDetail()
                    if (!closed) {
                        publishCanonical(detail, issue)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (!closed) {
                        mutableState.update {
                            it.copy(
                                load = HistoryDetailLoad.Failure("read"),
                                issue = issue,
                            )
                        }
                    }
                }
            }
    }

    private fun publishCanonical(
        detail: ActivityHistoryDetail?,
        issue: ActivityHistoryMutationIssue? = null,
    ) {
        mutableState.update {
            it.copy(
                load =
                    detail?.let(HistoryDetailLoad<ActivityHistoryDetail>::Content) ?: HistoryDetailLoad.Unavailable,
                issue = issue,
            )
        }
        if (mutableState.value.directEditor) beginCorrection()
    }

    private fun beginCorrection() {
        val state = mutableState.value
        if (state.isMutating || state.draft != null || state.overlapWarning || state.deleteConfirmation) return
        val detail = (state.load as? HistoryDetailLoad.Content)?.value ?: return
        if (detail.root.executionId != executionId ||
            (detail.root.planEntryId != null && correctPlanDetails == null)
        ) {
            return
        }
        val zone = detail.originalZoneId
        val startedOccurrence = detail.root.startedAt?.toHistoricalLocalDateTime(zone)
        val endZone = detail.root.endZoneId ?: zone
        val completedOccurrence = detail.root.completedAt.toHistoricalLocalDateTime(endZone)
        mutableState.update {
            it.copy(
                draft =
                    ActivityHistoryCorrectionDraft(
                        executionId,
                        detail.updatedAt,
                        zone,
                        startedOccurrence?.text,
                        completedOccurrence.text,
                        endZoneId = endZone,
                        startedOffset = startedOccurrence?.selectedOffset,
                        completedOffset = completedOccurrence.selectedOffset,
                        startedOffsets = startedOccurrence?.validOffsets.orEmpty(),
                        completedOffsets = completedOccurrence.validOffsets,
                        values = detail.fields.associate { field -> field.id to field.actualDraft() },
                        shortComment = detail.root.shortComment.orEmpty(),
                        originalShortComment = detail.root.shortComment,
                        pauses = detail.pauseDrafts(),
                    ),
                deleteConfirmation = false,
                draftGeneration = it.draftGeneration + 1,
                correctionCommitted = false,
                issue = it.issue.takeIf { issue -> issue == ActivityHistoryMutationIssue.STALE },
                issueFieldId = null,
                issueEndpoint = null,
            )
        }
    }

    private fun requestDelete() {
        val state = mutableState.value
        if (!state.canRequestActivityDeletion(executionId)) return
        val detail = (state.load as HistoryDetailLoad.Content).value
        pendingDelete = executionId to detail.updatedAt
        mutableState.update { it.copy(deleteConfirmation = true, issue = null) }
    }

    private fun cancelTransient() {
        if (mutableState.value.isMutating) return
        pendingCorrection = null
        pendingDelete = null
        mutableState.update {
            it.copy(
                draft =
                    if (it.directEditor &&
                        (it.deleteConfirmation || it.overlapWarning)
                    ) {
                        it.draft
                    } else {
                        null
                    },
                deleteConfirmation = false,
                overlapWarning = false,
                issue = null,
            )
        }
        if (mutableState.value.directEditor && mutableState.value.draft == null) beginCorrection()
    }

    private fun editDraft(transform: ActivityHistoryCorrectionDraft.() -> ActivityHistoryCorrectionDraft) {
        val state = mutableState.value
        if (state.isMutating || state.overlapWarning || state.deleteConfirmation) return
        val detail = (state.load as? HistoryDetailLoad.Content)?.value ?: return
        if (detail.root.executionId != executionId ||
            (detail.root.planEntryId != null && correctPlanDetails == null)
        ) {
            return
        }
        if (state.draft?.executionId != executionId) return
        mutableState.update {
            it.copy(draft = it.draft?.transform(), issue = null, issueFieldId = null, issueEndpoint = null)
        }
    }

    private fun editValue(
        id: ActivitySnapshotFieldId,
        transform: ActivityHistoryFieldDraft.() -> ActivityHistoryFieldDraft,
    ) = editDraft { copy(values = values[id]?.let { values + (id to it.transform()) } ?: values) }

    private fun save() {
        if (mutableState.value.isMutating ||
            mutableState.value.overlapWarning ||
            mutableState.value.deleteConfirmation
        ) {
            return
        }
        val detail = (mutableState.value.load as? HistoryDetailLoad.Content)?.value ?: return
        val draft = mutableState.value.draft ?: return
        if (detail.root.executionId != executionId ||
            draft.executionId != executionId ||
            (detail.root.planEntryId != null && correctPlanDetails == null)
        ) {
            return
        }
        val commandAt = now()
        val correction = buildCorrection(detail, draft, commandAt) ?: return
        mutableState.update { it.copy(isMutating = true, issue = null) }
        operation =
            scope.launch {
                try {
                    val timed = ActivityHistoryCorrectionPolicy.intervalToCheck(detail, correction)
                    if (timed != null && overlaps(timed.startedAt, timed.completedAt, executionId)) {
                        pendingCorrection = PendingCorrection(correction, commandAt)
                        mutableState.update { it.copy(isMutating = false, overlapWarning = true) }
                    } else {
                        commitCorrection(correction, commandAt)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: ConcurrentModificationException) {
                    if (!closed) {
                        mutableState.update { it.copy(isMutating = false, draft = null) }
                        reload(ActivityHistoryMutationIssue.STALE)
                    }
                } catch (_: Exception) {
                    if (!closed) {
                        mutableState.update {
                            it.copy(
                                isMutating = false,
                                issue = ActivityHistoryMutationIssue.SAVE_FAILURE,
                            )
                        }
                    }
                }
            }
    }

    private fun proceedOverlap() {
        if (mutableState.value.isMutating) return
        val pending = pendingCorrection ?: return
        pendingCorrection = null
        mutableState.update { it.copy(isMutating = true, overlapWarning = false, issue = null) }
        operation =
            scope.launch {
                try {
                    commitCorrection(pending.correction, pending.commandAt)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: ConcurrentModificationException) {
                    if (!closed) {
                        mutableState.update { it.copy(isMutating = false, draft = null) }
                        reload(ActivityHistoryMutationIssue.STALE)
                    }
                } catch (_: Exception) {
                    if (!closed) {
                        mutableState.update {
                            it.copy(isMutating = false, issue = ActivityHistoryMutationIssue.SAVE_FAILURE)
                        }
                    }
                }
            }
    }

    private fun cancelOverlap() {
        if (mutableState.value.isMutating) return
        pendingCorrection = null
        mutableState.update { it.copy(overlapWarning = false, issue = null) }
    }

    private suspend fun commitCorrection(
        correction: ActivityHistoryCorrection,
        commandAt: Instant,
    ) {
        val detail = (mutableState.value.load as HistoryDetailLoad.Content).value
        val save = if (detail.root.planEntryId == null) correct else requireNotNull(correctPlanDetails)
        save(executionId, correction, commandAt)
        if (!closed) {
            mutableState.update {
                it.copy(
                    load = HistoryDetailLoad.Loading,
                    draft = null,
                    isMutating = false,
                    overlapWarning = false,
                    refreshGeneration = it.refreshGeneration + 1,
                    correctionCommitted = true,
                )
            }
            val canonical =
                try {
                    readCanonicalDetail()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    mutableState.update { it.copy(load = HistoryDetailLoad.Failure("read")) }
                    return
                }
            if (!closed) {
                publishCanonical(canonical)
            }
        }
    }

    private fun delete() {
        val state = mutableState.value
        if (!state.canConfirmActivityDeletion(executionId)) return
        val detail = (state.load as HistoryDetailLoad.Content).value
        val target = pendingDelete ?: return
        if (target.first != executionId || target.second != detail.updatedAt) return
        val commandAt = now()
        mutableState.update { it.copy(isMutating = true, issue = null) }
        operation =
            scope.launch {
                try {
                    softDelete(target.first, target.second, commandAt)
                    pendingDelete = null
                    if (!closed) {
                        mutableState.update {
                            it.copy(
                                isMutating = false,
                                deleteConfirmation = false,
                                refreshGeneration = it.refreshGeneration + 1,
                                deleted = true,
                                load = HistoryDetailLoad.Unavailable,
                            )
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: ConcurrentModificationException) {
                    if (!closed) {
                        mutableState.update { it.copy(isMutating = false, deleteConfirmation = false) }
                        reload(ActivityHistoryMutationIssue.STALE)
                    }
                } catch (_: Exception) {
                    if (!closed) {
                        mutableState.update {
                            it.copy(
                                isMutating = false,
                                issue = ActivityHistoryMutationIssue.DELETE_FAILURE,
                            )
                        }
                    }
                }
            }
    }

    private fun buildCorrection(
        detail: ActivityHistoryDetail,
        draft: ActivityHistoryCorrectionDraft,
        commandAt: Instant,
    ): ActivityHistoryCorrection? {
        val completed = resolve(draft.completedText, draft.endZoneId, draft.completedOffset, false) ?: return null
        val started =
            draft.startedText?.let {
                resolve(
                    it,
                    draft.eventZoneId,
                    draft.startedOffset,
                    true,
                ) ?: return null
            }
        if (completed >
            commandAt
        ) {
            return invalid(
                ActivityHistoryMutationIssue.FUTURE_COMPLETION,
                endpoint = RecordBoundary.COMPLETED,
            )
        }
        if (started != null &&
            started > completed
        ) {
            return invalid(
                ActivityHistoryMutationIssue.REVERSED_INTERVAL,
                endpoint = RecordBoundary.STARTED,
            )
        }
        val pauses =
            if (draft.pauses.isEmpty()) {
                null
            } else {
                val result =
                    started?.let { draft.pauses.preview(it, completed) }
                        ?: return invalid(ActivityHistoryMutationIssue.INVALID_PAUSE)
                result.pauses.takeUnless { it == detail.pauses }
            }
        val values =
            draft.fields(detail).mapNotNull { field ->
                val value = draft.values[field.id] ?: return invalid(ActivityHistoryMutationIssue.SAVE_FAILURE)
                if (value.missing) return@mapNotNull null
                when (field.type) {
                    CustomFieldType.NUMBER -> {
                        val number = value.scaledNumber(field)
                        NumberExecutionValue(
                            field.id,
                            number ?: return invalid(ActivityHistoryMutationIssue.INVALID_NUMBER, fieldId = field.id),
                        )
                    }
                    CustomFieldType.CATEGORY -> {
                        val option =
                            value.selectedOptionId?.takeIf { id -> field.categoryOptions.any { it.id == id } }
                                ?: return invalid(ActivityHistoryMutationIssue.INVALID_CATEGORY, fieldId = field.id)
                        CategoryExecutionValue(field.id, option)
                    }
                    CustomFieldType.TEXT -> TextExecutionValue(field.id, value.text)
                }
            }
        return ActivityHistoryCorrection(
            draft.expectedUpdatedAt,
            if (detail.root.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
                ActivityHistoryTimeCorrection.NoLive(completed)
            } else {
                ActivityHistoryTimeCorrection.Timed(requireNotNull(started), completed)
            },
            draft.eventZoneId,
            values,
            draft.resolvedComment(),
            draft.replacement?.snapshot,
            pauses,
        )
    }

    private fun resolve(
        text: String,
        zone: ZoneId,
        selectedOffset: ZoneOffset?,
        started: Boolean,
    ): Instant? {
        val endpoint = if (started) RecordBoundary.STARTED else RecordBoundary.COMPLETED
        return when (val result = resolveHistoricalLocalDateTime(text, zone, selectedOffset)) {
            is HistoricalLocalDateTimeResolution.Resolved -> result.instant
            HistoricalLocalDateTimeResolution.Invalid ->
                invalid(
                    ActivityHistoryMutationIssue.INVALID_DATE_TIME,
                    endpoint = endpoint,
                )
            HistoricalLocalDateTimeResolution.Nonexistent ->
                invalid(ActivityHistoryMutationIssue.NONEXISTENT_LOCAL_TIME, endpoint = endpoint)
            is HistoricalLocalDateTimeResolution.Ambiguous -> {
                mutableState.update { state ->
                    state.copy(
                        draft =
                            state.draft?.let {
                                if (started) {
                                    it.copy(startedOffsets = result.offsets)
                                } else {
                                    it.copy(completedOffsets = result.offsets)
                                }
                            },
                        issue = ActivityHistoryMutationIssue.AMBIGUOUS_LOCAL_TIME,
                        issueEndpoint = endpoint,
                    )
                }
                null
            }
        }
    }

    private suspend fun readCanonicalDetail(): ActivityHistoryDetail? =
        readDetail(executionId)?.also {
            require(it.root.executionId == executionId) { "History detail identity does not match the route" }
        }

    private fun <T> invalid(
        issue: ActivityHistoryMutationIssue,
        fieldId: ActivitySnapshotFieldId? = null,
        endpoint: RecordBoundary? = null,
    ): T? {
        mutableState.update { it.copy(issue = issue, issueFieldId = fieldId, issueEndpoint = endpoint) }
        return null
    }

    private data class PendingCorrection(
        val correction: ActivityHistoryCorrection,
        val commandAt: Instant,
    )
}

internal class ActivityHistoryMutationRouteSessionOwner : ViewModel() {
    private var session: ActivityHistoryMutationRouteSession? = null

    val activeSession: ActivityHistoryMutationRouteSession?
        get() = session

    fun acquire(
        executionId: ActivityExecutionId,
        create: () -> ActivityHistoryMutationController,
    ): ActivityHistoryMutationRouteSession {
        session?.takeIf { it.executionId == executionId }?.let { return it }
        val previous = session?.controller
        check(previous == null || !previous.state.value.isMutating) { "History writer still owns its route session" }
        session?.controller?.close()
        return ActivityHistoryMutationRouteSession(executionId, create()).also { session = it }
    }

    fun release(expected: ActivityHistoryMutationRouteSession) {
        if (session !== expected || expected.controller.state.value.isMutating) return
        expected.controller.close()
        session = null
    }

    override fun onCleared() {
        session?.controller?.close()
        session = null
    }
}

internal class ActivityHistoryMutationRouteSession(
    val executionId: ActivityExecutionId,
    val controller: ActivityHistoryMutationController,
) {
    init {
        require(controller.executionId == executionId) { "History session identity does not match its controller" }
    }

    private var deliveredRefreshGeneration = 0L
    private var deliveredDelete = false

    fun deliverRefresh(
        generation: Long,
        refresh: () -> Unit,
    ) {
        if (generation <= deliveredRefreshGeneration) return
        deliveredRefreshGeneration = generation
        refresh()
    }

    fun deliverDelete(delete: () -> Unit) {
        if (deliveredDelete) return
        deliveredDelete = true
        delete()
    }
}

internal fun ActivityHistoryMutationAction.editsTime(): Boolean =
    this is ActivityHistoryMutationAction.EditStarted ||
        this is ActivityHistoryMutationAction.EditCompleted ||
        this is ActivityHistoryMutationAction.SelectStartedOffset ||
        this is ActivityHistoryMutationAction.SelectCompletedOffset
