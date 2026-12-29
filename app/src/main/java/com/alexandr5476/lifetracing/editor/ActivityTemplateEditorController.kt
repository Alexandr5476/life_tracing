@file:Suppress("LongParameterList", "MagicNumber", "ReturnCount", "TooGenericExceptionCaught", "TooManyFunctions")

package com.alexandr5476.lifetracing.editor

import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.HistoricalFieldChoiceRequired
import com.alexandr5476.lifetracing.domain.HistoricalFieldDecision
import com.alexandr5476.lifetracing.domain.HistoricalFieldReview
import com.alexandr5476.lifetracing.domain.TemplateAuthoringDraftValidator
import com.alexandr5476.lifetracing.domain.TemplateLibraryPlacement
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.toAuthoringDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

sealed interface ActivityTemplateEditorTarget {
    data object New : ActivityTemplateEditorTarget

    data class Existing(
        val id: ActivityTemplateId,
    ) : ActivityTemplateEditorTarget
}

sealed interface ActivityTemplateEditorLoad {
    data object Loading : ActivityTemplateEditorLoad

    data class Ready(
        val draft: ActivityTemplateDraft,
        val expectedRevision: Long?,
        val original: ActivityTemplateDraft,
    ) : ActivityTemplateEditorLoad

    data class Failure(
        val message: String,
    ) : ActivityTemplateEditorLoad
}

sealed interface ActivityTemplateEditorSave {
    data object Idle : ActivityTemplateEditorSave

    data object Saving : ActivityTemplateEditorSave

    data object Committed : ActivityTemplateEditorSave

    data class Failure(
        val message: String,
        val isConflict: Boolean,
    ) : ActivityTemplateEditorSave
}

data class ActivityTemplateEditorState(
    val generation: Long = 0,
    val load: ActivityTemplateEditorLoad = ActivityTemplateEditorLoad.Loading,
    val save: ActivityTemplateEditorSave = ActivityTemplateEditorSave.Idle,
    val discardConfirmationVisible: Boolean = false,
    val timerTargetText: String = "",
    val timerTargetError: Boolean = false,
    val numberInputs: Map<String, EditorTextInput> = emptyMap(),
    val historyReview: HistoricalFieldReview? = null,
) {
    private val invalidNumber get() = numberInputs.values.any { !it.isValid }
    internal val inputsValid get() = !timerTargetError && !invalidNumber

    internal val canSave: Boolean
        get() =
            load is ActivityTemplateEditorLoad.Ready &&
                historyReview == null &&
                !discardConfirmationVisible &&
                save !is ActivityTemplateEditorSave.Saving &&
                save !is ActivityTemplateEditorSave.Committed &&
                inputsValid

    /** Group, launcher and live step all accept a named transient activity before their own commit. */
    internal val canUseDraft: Boolean get() = canSave && !readyDraft()?.name.isNullOrBlank()

    internal fun allowsSubmission(asDraft: Boolean) = if (asDraft) canUseDraft else canSave

    internal val dirty: Boolean
        get() {
            val ready = load as? ActivityTemplateEditorLoad.Ready ?: return false
            return ready.draft != ready.original || invalidNumber || (timerTargetError && timerTargetText.isNotEmpty())
        }
}

internal fun ActivityFieldDraft.precisionKey() = "precision:${identity.editorKey()}"

class ActivityTemplateEditorController internal constructor(
    private val scope: CoroutineScope,
    internal val target: ActivityTemplateEditorTarget,
    private val loadTemplate: suspend (ActivityTemplateId) -> ActivityTemplate?,
    private val createTemplate: suspend (ActivityTemplateDraft, TemplateLibraryPlacement, Instant) -> ActivityTemplate,
    private val saveTemplate: suspend (ActivityTemplateId, Long, ActivityTemplateDraft, Instant) -> ActivityTemplate,
    private val now: () -> Instant,
) {
    private val mutableState = MutableStateFlow(ActivityTemplateEditorState())
    val state: StateFlow<ActivityTemplateEditorState> = mutableState
    private val saving = AtomicBoolean()
    private var reviewDraft: ActivityTemplateDraft? = null
    private val newIdentity = AtomicLong()
    private val loadGeneration = AtomicLong()

    @Volatile
    private var closed = false

    init {
        load()
    }

    fun close() {
        closed = true
        loadGeneration.incrementAndGet()
    }

    fun retry() {
        if (canEdit()) load()
    }

    fun updateDraft(transform: (ActivityTemplateDraft) -> ActivityTemplateDraft) = editDraft(transform = transform)

    private fun editDraft(
        numbers: Map<String, EditorTextInput> = emptyMap(),
        timerText: String? = null,
        transform: (ActivityTemplateDraft) -> ActivityTemplateDraft,
    ) {
        val ready = mutableState.value.load as? ActivityTemplateEditorLoad.Ready ?: return
        if (!canEdit()) return
        val proposed = transform(ready.draft)
        val draft = normalizeDraft(proposed)
        val numberKeys =
            draft.fields
                .filter { it.type == CustomFieldType.NUMBER }
                .flatMap { listOf(it.identity.editorKey(), it.precisionKey()) }
                .toSet()
        mutableState.update {
            it.copy(
                load = ready.copy(draft = draft),
                save = ActivityTemplateEditorSave.Idle,
                timerTargetText =
                    if (draft.timeTrackingMode ==
                        TimeTrackingMode.TIMER
                    ) {
                        timerText ?: it.timerTargetText
                    } else {
                        ""
                    },
                timerTargetError = draft.timeTrackingMode == TimeTrackingMode.TIMER && draft.timerTarget == null,
                numberInputs = (it.numberInputs + numbers).filterKeys(numberKeys::contains),
            )
        }
    }

    fun setTimeTrackingMode(mode: TimeTrackingMode) =
        updateDraft {
            it.copy(
                timeTrackingMode = mode,
                timerTarget = if (mode == TimeTrackingMode.TIMER) it.timerTarget else null,
            )
        }

    fun setTimerTargetSeconds(text: String) {
        if (!canEdit() || mutableState.value.readyDraft()?.timeTrackingMode != TimeTrackingMode.TIMER) return
        val seconds = text.toLongOrNull()?.takeIf { it > 0 }
        editDraft(timerText = text) { it.copy(timerTarget = seconds?.let(Duration::ofSeconds)) }
    }

    fun setNumberDefault(
        field: ActivityFieldDraft,
        text: String,
    ) = editNumber(field, text, editingPrecision = false)

    fun setDisplayPrecision(
        field: ActivityFieldDraft,
        text: String,
    ) = editNumber(field, text, editingPrecision = true)

    private fun editNumber(
        field: ActivityFieldDraft,
        text: String,
        editingPrecision: Boolean,
    ) {
        if (!canEdit()) return
        val current = currentNumber(field) ?: return
        val edit =
            numberFieldEdit(
                mutableState.value.numberInputs,
                current.identity.editorKey(),
                current.precisionKey(),
                current.defaultNumberScaled,
                current.displayPrecision,
                text,
                editingPrecision,
            )
        editDraft(numbers = edit.inputs) { draft ->
            draft.withField(current.identity) {
                it.copy(displayPrecision = edit.value.precision, defaultNumberScaled = edit.value.number)
            }
        }
    }

    fun requestBack(onExit: () -> Unit) {
        if (closed || saving.get() || mutableState.value.save is ActivityTemplateEditorSave.Committed) return
        val input = mutableState.value
        if (input.historyReview != null) return
        if (!input.dirty) {
            onExit()
        } else {
            mutableState.update { it.copy(discardConfirmationVisible = true) }
        }
    }

    fun dismissDiscard() {
        if (closed || saving.get()) return
        mutableState.update { it.copy(discardConfirmationVisible = false) }
    }

    fun discard(onExit: () -> Unit) {
        if (closed || saving.get() || !mutableState.value.discardConfirmationVisible) return
        mutableState.update { it.copy(discardConfirmationVisible = false) }
        onExit()
    }

    fun save() = submit(null)

    internal fun resolveHistory(
        review: HistoricalFieldReview,
        decision: HistoricalFieldDecision?,
    ) {
        if (closed || review !== mutableState.value.historyReview || saving.get()) return
        require(decision == null || decision.review === review)
        val submitted = requireNotNull(reviewDraft)
        reviewDraft = null
        mutableState.update { it.copy(historyReview = null) }
        if (decision != null) submitDraft(null, submitted.copy(historyDecision = decision))
    }

    internal fun submit(onLaunch: ((ActivityTemplateDraft) -> Unit)?) = submitDraft(onLaunch, null)

    private fun submitDraft(
        onLaunch: ((ActivityTemplateDraft) -> Unit)?,
        reviewed: ActivityTemplateDraft?,
    ) {
        val state = mutableState.value
        val ready = state.load as? ActivityTemplateEditorLoad.Ready ?: return
        if (closed || !state.allowsSubmission(asDraft = onLaunch != null)) return
        if (!saving.compareAndSet(false, true)) return
        val submittedDraft = reviewed ?: ready.submittedDraft()
        if (!validSubmission(submittedDraft)) {
            saving.set(false)
            return
        }
        if (onLaunch != null) {
            saving.set(false)
            onLaunch(submittedDraft)
            return
        }
        commitTemplate(ready, submittedDraft)
    }

    private fun commitTemplate(
        ready: ActivityTemplateEditorLoad.Ready,
        submittedDraft: ActivityTemplateDraft,
    ) {
        mutableState.update { it.copy(save = ActivityTemplateEditorSave.Saving) }
        scope.launch {
            try {
                when (target) {
                    ActivityTemplateEditorTarget.New ->
                        createTemplate(submittedDraft, TemplateLibraryPlacement(), now())
                    is ActivityTemplateEditorTarget.Existing ->
                        saveTemplate(target.id, requireNotNull(ready.expectedRevision), submittedDraft, now())
                }
                if (!closed) mutableState.update { it.copy(save = ActivityTemplateEditorSave.Committed) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (required: HistoricalFieldChoiceRequired) {
                awaitHistoryChoice(required.review, submittedDraft)
            } catch (failure: Exception) {
                if (!closed) mutableState.update { it.copy(save = failure.toSaveFailure()) }
            } finally {
                saving.set(false)
            }
        }
    }

    private fun awaitHistoryChoice(
        review: HistoricalFieldReview,
        submitted: ActivityTemplateDraft,
    ) {
        if (closed) return
        reviewDraft = submitted
        mutableState.update { it.copy(save = ActivityTemplateEditorSave.Idle, historyReview = review) }
    }

    private fun validSubmission(draft: ActivityTemplateDraft): Boolean =
        try {
            TemplateAuthoringDraftValidator.requireValid(draft)
            true
        } catch (failure: IllegalArgumentException) {
            mutableState.update { it.copy(save = failure.toSaveFailure()) }
            false
        }

    internal fun ownsGeneration(generation: Long): Boolean = !closed && mutableState.value.generation == generation

    private fun currentNumber(field: ActivityFieldDraft): ActivityFieldDraft? =
        mutableState.value.readyDraft()?.fields?.firstOrNull {
            it.identity == field.identity && it.type == CustomFieldType.NUMBER
        }

    private fun canEdit(): Boolean =
        !closed &&
            !saving.get() &&
            mutableState.value.historyReview == null &&
            !mutableState.value.discardConfirmationVisible &&
            mutableState.value.save !is ActivityTemplateEditorSave.Committed

    private fun load() {
        if (closed) return
        val generation = loadGeneration.incrementAndGet()
        mutableState.value = ActivityTemplateEditorState(generation = generation)
        scope.launch {
            try {
                val template = (target as? ActivityTemplateEditorTarget.Existing)?.let { loadTemplate(it.id) }
                require(
                    target !is ActivityTemplateEditorTarget.Existing || template != null,
                ) { "Activity template is unavailable" }
                val draft =
                    template?.toAuthoringDraft() ?: ActivityTemplateDraft("", null, TimeTrackingMode.STOPWATCH, null)
                mutableState.update { current ->
                    if (!closed && current.generation == generation) {
                        ActivityTemplateEditorState(
                            generation = generation,
                            load = ActivityTemplateEditorLoad.Ready(draft, template?.revision, draft),
                            timerTargetText =
                                draft.timerTarget
                                    ?.seconds
                                    ?.toString()
                                    .orEmpty(),
                            timerTargetError =
                                draft.timeTrackingMode == TimeTrackingMode.TIMER && draft.timerTarget == null,
                        )
                    } else {
                        current
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutableState.update { current ->
                    if (!closed && current.generation == generation) {
                        ActivityTemplateEditorState(
                            generation = generation,
                            load =
                                ActivityTemplateEditorLoad.Failure(
                                    failure.message ?: "Unknown error",
                                ),
                        )
                    } else {
                        current
                    }
                }
            }
        }
    }

    private fun normalizeDraft(proposed: ActivityTemplateDraft): ActivityTemplateDraft =
        proposed.copy(
            fields =
                proposed.fields.map { it.normalizedMetadata() },
        )

    private fun ActivityFieldDraft.replacement() =
        copy(
            identity = DraftIdentity.New("field-replacement-${newIdentity.incrementAndGet()}"),
        )

    private fun ActivityTemplateEditorLoad.Ready.submittedDraft(): ActivityTemplateDraft {
        val originalFields =
            original.fields.associateBy { (it.identity as? DraftIdentity.Existing)?.id }
        return draft.copy(
            fields =
                draft.fields.map { field ->
                    val originalField = originalFields[(field.identity as? DraftIdentity.Existing)?.id]
                    if (originalField != null &&
                        (field.type != originalField.type || field.unit != originalField.unit)
                    ) {
                        field.replacement()
                    } else {
                        field
                    }
                },
        )
    }

    private fun ActivityFieldDraft.normalizedMetadata() =
        when (type) {
            CustomFieldType.NUMBER ->
                copy(
                    defaultCategoryOption = null,
                    defaultText = null,
                    categoryOptions = emptyList(),
                )
            CustomFieldType.CATEGORY ->
                copy(
                    unit = null,
                    displayPrecision = null,
                    defaultNumberScaled = null,
                    defaultText = null,
                    isMainValue = false,
                )
            CustomFieldType.TEXT ->
                copy(
                    unit = null,
                    displayPrecision = null,
                    defaultNumberScaled = null,
                    defaultCategoryOption = null,
                    categoryOptions = emptyList(),
                    isMainValue = false,
                )
        }

    private fun ActivityTemplateDraft.withField(
        identity: DraftIdentity<ActivityTemplateFieldId>,
        transform: (ActivityFieldDraft) -> ActivityFieldDraft,
    ) = copy(fields = fields.map { if (it.identity == identity) transform(it) else it })

    private fun Exception.toSaveFailure(): ActivityTemplateEditorSave.Failure {
        val message = message ?: "Unable to save the activity template"
        return ActivityTemplateEditorSave.Failure(
            message,
            this is ConcurrentModificationException ||
                message.contains("revision changed concurrently", ignoreCase = true),
        )
    }
}

internal fun DraftIdentity<*>.editorKey(): String =
    when (this) {
        is DraftIdentity.Existing -> "existing-$id"
        is DraftIdentity.New -> "new-$key"
    }

internal fun ActivityTemplateEditorState.readyDraft(): ActivityTemplateDraft? =
    (load as? ActivityTemplateEditorLoad.Ready)?.draft
