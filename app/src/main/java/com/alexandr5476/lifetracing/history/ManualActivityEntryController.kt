@file:Suppress(
    "CyclomaticComplexMethod",
    "LongParameterList",
    "MaxLineLength",
    "LoopWithTooManyJumpStatements",
    "ReturnCount",
    "ThrowsCount",
    "TooGenericExceptionCaught",
    "TooManyFunctions",
)

package com.alexandr5476.lifetracing.history

import com.alexandr5476.lifetracing.domain.ActivityEntryDefinition
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityEntryValueOverride
import com.alexandr5476.lifetracing.domain.ActivityExecution
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CatalogLocation
import com.alexandr5476.lifetracing.domain.CatalogRequest
import com.alexandr5476.lifetracing.domain.CategoryOptionId
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.Folder
import com.alexandr5476.lifetracing.domain.NewActivityEntry
import com.alexandr5476.lifetracing.domain.PlanHistoricalOverlapException
import com.alexandr5476.lifetracing.domain.ReadCatalog
import com.alexandr5476.lifetracing.domain.StaleLauncherTargetException
import com.alexandr5476.lifetracing.domain.TemplateChoice
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

enum class ManualEntryIssue {
    INVALID_DATE_TIME,
    NONEXISTENT_LOCAL_TIME,
    AMBIGUOUS_LOCAL_TIME,
    FUTURE_COMPLETION,
    REVERSED_INTERVAL,
    INVALID_NUMBER,
    INVALID_CATEGORY,
    TEMPLATE_UNAVAILABLE,
    TEMPLATE_STALE,
    CATALOG_READ_FAILURE,
    TEMPLATE_READ_FAILURE,
    SAVE_FAILURE,
}

sealed interface ManualEntryLoad<out T> {
    data object Idle : ManualEntryLoad<Nothing>

    data object Loading : ManualEntryLoad<Nothing>

    data class Content<T>(
        val value: T,
    ) : ManualEntryLoad<T>

    data class Failure(
        val issue: ManualEntryIssue,
    ) : ManualEntryLoad<Nothing>
}

sealed interface ManualEntryCommand {
    data object Idle : ManualEntryCommand

    data class Invalid(
        val issue: ManualEntryIssue,
        val fieldId: ActivityTemplateFieldId? = null,
    ) : ManualEntryCommand

    data class Overlap(
        val proposal: ManualEntryProposal,
    ) : ManualEntryCommand

    data object Committing : ManualEntryCommand

    data class Failure(
        val issue: ManualEntryIssue,
    ) : ManualEntryCommand

    data class Committed(
        val execution: ActivityExecution,
    ) : ManualEntryCommand
}

data class ManualEntryProposal(
    val source: ActivityEntrySource,
    val expectedTemplateRevision: Long?,
    val startedAt: Instant?,
    val completedAt: Instant,
    val commandAt: Instant,
    val zoneId: ZoneId,
    val values: List<ActivityEntryValueOverride>,
    internal val draftVersion: Long = 0,
    val overlapApproved: Boolean = false,
    val comment: String? = null,
    val saveAsTemplate: ActivityTemplateDraft? = null,
) {
    internal val intervalKey = ManualEntryIntervalKey(startedAt, completedAt, zoneId)
}

internal data class ManualEntryIntervalKey(
    val startedAt: Instant?,
    val completedAt: Instant,
    val zoneId: ZoneId,
)

data class ManualTimeAmbiguity(
    val localDateTime: LocalDateTime,
    val zoneId: ZoneId,
    val offsets: List<ZoneOffset>,
    val selectedOffset: ZoneOffset? = null,
)

data class ManualEntryFieldDraft(
    val type: CustomFieldType,
    val numberText: String = "",
    val selectedOptionId: CategoryOptionId? = null,
    val text: String = "",
    val missing: Boolean = false,
    // Ephemeral source precision, independent of the rounded text presented to the user.
    val originalNumberScaled: Long? = null,
    val numberWasEdited: Boolean = false,
)

data class ManualActivityEntryState(
    val catalog: ManualEntryLoad<List<TemplateChoice>> = ManualEntryLoad.Idle,
    val location: CatalogLocation = CatalogLocation(),
    val folder: Folder? = null,
    val folders: List<Folder> = emptyList(),
    val nextCatalogCursor: TemplateChoice? = null,
    val catalogPageNumber: Int = 1,
    val catalogReplacing: Boolean = false,
    val selected: ManualEntryLoad<ActivityEntryDefinition> = ManualEntryLoad.Idle,
    val comment: String = "",
    val selectedTemplateId: ActivityTemplateId? = null,
    val entryZoneId: ZoneId = ZoneId.systemDefault(),
    val startedText: String = "",
    val completedText: String = "",
    val startedAmbiguity: ManualTimeAmbiguity? = null,
    val completedAmbiguity: ManualTimeAmbiguity? = null,
    val startedIssue: ManualEntryIssue? = null,
    val completedIssue: ManualEntryIssue? = null,
    val values: Map<ActivityTemplateFieldId, ManualEntryFieldDraft> = emptyMap(),
    val command: ManualEntryCommand = ManualEntryCommand.Idle,
    internal val draftVersion: Long = 0,
    // Fast Loading -> identical Failure cycles must still publish fresh action ownership.
    internal val timesInitialized: Boolean = false,
    internal val publicationVersion: Long = 0,
) {
    val canLoadMore: Boolean get() = nextCatalogCursor != null
    val blocksExit: Boolean get() = command is ManualEntryCommand.Committing || command is ManualEntryCommand.Committed
}

sealed interface ManualActivityEntryAction {
    data class Browse(
        val location: CatalogLocation,
    ) : ManualActivityEntryAction

    data object RetryCatalog : ManualActivityEntryAction

    data object LoadMore : ManualActivityEntryAction

    data class Select(
        val id: ActivityTemplateId,
    ) : ManualActivityEntryAction

    data class Create(
        val draft: ActivityTemplateDraft,
        val saveToLibrary: Boolean,
    ) : ManualActivityEntryAction

    data class EditComment(
        val text: String,
    ) : ManualActivityEntryAction

    data class EditStarted(
        val text: String,
    ) : ManualActivityEntryAction

    data class EditCompleted(
        val text: String,
    ) : ManualActivityEntryAction

    data class SelectStartedOffset(
        val offset: ZoneOffset,
    ) : ManualActivityEntryAction

    data class SelectCompletedOffset(
        val offset: ZoneOffset,
    ) : ManualActivityEntryAction

    data class EditNumber(
        val id: ActivityTemplateFieldId,
        val text: String,
    ) : ManualActivityEntryAction

    data class EditText(
        val id: ActivityTemplateFieldId,
        val text: String,
    ) : ManualActivityEntryAction

    data class SelectCategory(
        val id: ActivityTemplateFieldId,
        val optionId: CategoryOptionId,
    ) : ManualActivityEntryAction

    data class SetMissing(
        val id: ActivityTemplateFieldId,
    ) : ManualActivityEntryAction

    data class SetPresent(
        val id: ActivityTemplateFieldId,
    ) : ManualActivityEntryAction

    data object Save : ManualActivityEntryAction

    data object ProceedOverlap : ManualActivityEntryAction

    data object CancelOverlap : ManualActivityEntryAction

    data object ReviewStaleTemplate : ManualActivityEntryAction
}

/** One retained, non-durable History entry flow. Durable writes remain in ActivityCommandRepository. */
class ManualActivityEntryController internal constructor(
    private val scope: CoroutineScope,
    private val readCatalog: ReadCatalog,
    private val readTemplate: suspend (ActivityTemplateId) -> ActivityTemplate?,
    private val overlaps: suspend (Instant, Instant) -> Boolean,
    private val writeTimed: suspend (ManualEntryProposal) -> ActivityExecution,
    private val writeNoLive: suspend (ManualEntryProposal) -> ActivityExecution,
    private val now: () -> Instant = Instant::now,
    private val zoneId: () -> ZoneId = ZoneId::systemDefault,
    private val pageSize: Int = MANUAL_ACTIVITY_CATALOG_PAGE_SIZE,
    private val entryDate: java.time.LocalDate? = null,
) {
    private val mutableState = MutableStateFlow(ManualActivityEntryState())
    val state: StateFlow<ManualActivityEntryState> = mutableState
    private var mutation: Job? = null
    private var mutationInFlight = false
    private var catalogGeneration = 0L
    private var catalogRequestCursor: TemplateChoice? = null

    // One bounded displayed page survives continuation Loading/Failure; successful pages replace it.
    private var displayedCatalogPage: List<TemplateChoice>? = null
    private var staleTemplateId: ActivityTemplateId? = null
    private var closed = false

    init {
        loadCatalog(null)
    }

    fun dispatch(action: ManualActivityEntryAction) {
        if (closed) return
        if (mutableState.value.blocksExit) return
        mutableState.update { it.copy(publicationVersion = it.publicationVersion + 1) }
        when (action) {
            is ManualActivityEntryAction.Browse -> loadCatalog(null, action.location)
            ManualActivityEntryAction.RetryCatalog -> loadCatalog(catalogRequestCursor)
            ManualActivityEntryAction.LoadMore -> mutableState.value.nextCatalogCursor?.let(::loadCatalog)
            is ManualActivityEntryAction.Select -> select(action.id)
            is ManualActivityEntryAction.Create -> acceptCreation(action)
            is ManualActivityEntryAction.EditComment -> editComment(action.text)
            is ManualActivityEntryAction.EditStarted -> editTime(started = action.text)
            is ManualActivityEntryAction.EditCompleted -> editTime(completed = action.text)
            is ManualActivityEntryAction.SelectStartedOffset -> selectOffset(started = action.offset)
            is ManualActivityEntryAction.SelectCompletedOffset -> selectOffset(completed = action.offset)
            is ManualActivityEntryAction.EditNumber -> editNumber(action.id, action.text)
            is ManualActivityEntryAction.EditText -> editText(action.id, action.text)
            is ManualActivityEntryAction.SelectCategory -> editCategory(action.id, action.optionId)
            is ManualActivityEntryAction.SetMissing -> setMissing(action.id, true)
            is ManualActivityEntryAction.SetPresent -> setMissing(action.id, false)
            ManualActivityEntryAction.Save -> save()
            ManualActivityEntryAction.ProceedOverlap ->
                (mutableState.value.command as? ManualEntryCommand.Overlap)?.let { save(it.proposal.intervalKey) }
            ManualActivityEntryAction.CancelOverlap ->
                mutableState.update {
                    it.copy(
                        command = ManualEntryCommand.Idle,
                    )
                }
            ManualActivityEntryAction.ReviewStaleTemplate -> staleTemplateId?.let(::select)
        }
    }

    /** Refresh presentation on resume; Save still resolves against the current zone itself. */
    fun refreshZoneContext() {
        if (closed || mutableState.value.blocksExit) return
        val zone = zoneId()
        mutableState.update {
            if (it.entryZoneId == zone) {
                it
            } else {
                it.copy(
                    entryZoneId = zone,
                    startedAmbiguity = null,
                    completedAmbiguity = null,
                    startedIssue = null,
                    completedIssue = null,
                    command = it.command.dropOverlap(),
                    draftVersion = it.draftVersion + 1,
                )
            }
        }
    }

    fun close() {
        closed = true
        mutation?.cancel()
    }

    private fun loadCatalog(
        cursor: TemplateChoice?,
        location: CatalogLocation = mutableState.value.location,
    ) {
        if (mutableState.value.catalog is ManualEntryLoad.Loading && mutableState.value.location == location) return
        val generation = ++catalogGeneration
        val retainedPage = displayedCatalogPage.takeIf { location == mutableState.value.location }
        catalogRequestCursor = cursor
        mutableState.update {
            it.copy(
                catalog = ManualEntryLoad.Loading,
                location = location,
                catalogReplacing =
                    cursor != null,
                folder = it.folder?.takeIf { folder -> folder.id == location.folderId },
                folders = if (cursor == null) emptyList() else it.folders,
                nextCatalogCursor = null,
            )
        }
        scope.launch {
            try {
                val result = readCatalog(CatalogRequest(location, limit = pageSize, after = cursor))
                val page = result.items
                require(page.size <= pageSize) { "Catalog page exceeded its declared bound" }
                if (!closed && catalogGeneration == generation) {
                    val shown = retainedPage.takeIf { cursor != null && page.isEmpty() && !it.isNullOrEmpty() } ?: page
                    val next = page.lastOrNull().takeIf { page.size == pageSize && it != cursor }
                    displayedCatalogPage = shown
                    mutableState.update {
                        it.copy(
                            catalog = ManualEntryLoad.Content(shown),
                            folders = if (cursor == null) result.folders else it.folders,
                            folder = result.folder,
                            nextCatalogCursor = next,
                            catalogPageNumber =
                                if (cursor ==
                                    null
                                ) {
                                    1
                                } else {
                                    it.catalogPageNumber + if (page.isEmpty()) 0 else 1
                                },
                            catalogReplacing = false,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!closed && catalogGeneration == generation) {
                    mutableState.update {
                        it.copy(
                            catalog = ManualEntryLoad.Failure(ManualEntryIssue.CATALOG_READ_FAILURE),
                            nextCatalogCursor = null,
                        )
                    }
                }
            }
        }
    }

    private fun select(id: ActivityTemplateId) {
        if (mutationInFlight || mutableState.value.selected is ManualEntryLoad.Loading) return
        staleTemplateId = null
        mutableState.update {
            it.copy(selected = ManualEntryLoad.Loading, selectedTemplateId = id, command = ManualEntryCommand.Idle)
        }
        scope.launch {
            try {
                val template = readTemplate(id)
                if (!closed) {
                    mutableState.value =
                        if (template == null || template.deletedAt != null) {
                            mutableState.value.copy(
                                selected = ManualEntryLoad.Failure(ManualEntryIssue.TEMPLATE_UNAVAILABLE),
                            )
                        } else {
                            template.initialState()
                        }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!closed) {
                    mutableState.update {
                        it.copy(selected = ManualEntryLoad.Failure(ManualEntryIssue.TEMPLATE_READ_FAILURE))
                    }
                }
            }
        }
    }

    private fun acceptCreation(action: ManualActivityEntryAction.Create) {
        if (mutationInFlight || mutableState.value.selected is ManualEntryLoad.Loading) return
        staleTemplateId = null
        val entry = NewActivityEntry(action.draft, action.saveToLibrary, now())
        mutableState.value = entry.initialState()
    }

    private fun editComment(text: String) {
        mutableState.update {
            it.copy(comment = text, draftVersion = it.draftVersion + 1, command = it.command.dropOverlap())
        }
    }

    private fun ActivityEntryDefinition.initialState(): ManualActivityEntryState {
        val zone = zoneId()
        val localNow = LocalDateTime.ofInstant(now(), zone)
        val timestamp =
            DATE_TIME.format(
                (entryDate ?: localNow.toLocalDate()).atTime(localNow.toLocalTime()).withNano(0),
            )
        val draft = mutableState.value
        val sameZone = draft.entryZoneId == zone
        return draft.copy(
            selected = ManualEntryLoad.Content(this),
            selectedTemplateId = id,
            comment = shortComment.orEmpty(),
            command = ManualEntryCommand.Idle,
            entryZoneId = zone,
            startedText = if (draft.timesInitialized) draft.startedText else timestamp,
            completedText = if (draft.timesInitialized) draft.completedText else timestamp,
            startedAmbiguity = draft.startedAmbiguity.takeIf { sameZone },
            completedAmbiguity = draft.completedAmbiguity.takeIf { sameZone },
            startedIssue = null,
            completedIssue = null,
            timesInitialized = true,
            values = initialEntryValues(),
            draftVersion = draft.draftVersion + 1,
        )
    }

    // Ordering depends on both instants. A gap or unchosen offset belongs to a single clock.
    private fun ManualEntryIssue?.afterTimeEdit(editedHere: Boolean): ManualEntryIssue? =
        this?.takeUnless { editedHere || it == ManualEntryIssue.REVERSED_INTERVAL }

    private fun editTime(
        started: String? = null,
        completed: String? = null,
    ) = mutableState.update {
        it.copy(
            startedText = started ?: it.startedText,
            completedText = completed ?: it.completedText,
            startedAmbiguity = if (started != null) null else it.startedAmbiguity,
            completedAmbiguity = if (completed != null) null else it.completedAmbiguity,
            startedIssue = it.startedIssue.afterTimeEdit(started != null),
            completedIssue = it.completedIssue.afterTimeEdit(completed != null),
            command = it.command.dropOverlap(),
            draftVersion = it.draftVersion + 1,
        )
    }

    private fun selectOffset(
        started: ZoneOffset? = null,
        completed: ZoneOffset? = null,
    ) = mutableState.update { state ->
        val startChoice = started?.let { state.startedAmbiguity?.select(it) } ?: state.startedAmbiguity
        val completionChoice = completed?.let { state.completedAmbiguity?.select(it) } ?: state.completedAmbiguity
        state.copy(
            startedAmbiguity = startChoice,
            completedAmbiguity = completionChoice,
            startedIssue = state.startedIssue.afterTimeEdit(started != null),
            completedIssue = state.completedIssue.afterTimeEdit(completed != null),
            command = state.command.dropOverlap(),
            draftVersion = state.draftVersion + 1,
        )
    }

    private fun ManualTimeAmbiguity.select(offset: ZoneOffset): ManualTimeAmbiguity {
        require(offset in offsets) { "Offset is not valid for this local time" }
        return copy(selectedOffset = offset)
    }

    private fun editNumber(
        id: ActivityTemplateFieldId,
        text: String,
    ) = editValue(id) { it.withNumberText(text) }

    private fun editText(
        id: ActivityTemplateFieldId,
        text: String,
    ) = editValue(id) { it.copy(text = text, missing = false) }

    private fun editCategory(
        id: ActivityTemplateFieldId,
        option: CategoryOptionId,
    ) = editValue(id) { it.copy(selectedOptionId = option, missing = false) }

    private fun setMissing(
        id: ActivityTemplateFieldId,
        missing: Boolean,
    ) = editValue(id) { it.copy(missing = missing) }

    private fun editValue(
        id: ActivityTemplateFieldId,
        transform: (ManualEntryFieldDraft) -> ManualEntryFieldDraft,
    ) = mutableState.update { state ->
        state.copy(
            values = state.values[id]?.let { state.values + (id to transform(it)) } ?: state.values,
            command = if (state.command is ManualEntryCommand.Invalid) ManualEntryCommand.Idle else state.command,
            draftVersion = state.draftVersion + 1,
        )
    }

    @Suppress("LongMethod")
    private fun save(approvedInterval: ManualEntryIntervalKey? = null) {
        if (mutationInFlight) return
        val template = (mutableState.value.selected as? ManualEntryLoad.Content)?.value ?: return
        mutationInFlight = true
        mutation =
            scope.launch {
                try {
                    var approval = approvedInterval
                    while (!closed) {
                        val checked = buildProposal(template)
                        if (checked.startedAt != null && approval != checked.intervalKey) {
                            if (overlaps(checked.startedAt, checked.completedAt)) {
                                if (!checked.isCurrent()) {
                                    approval = null
                                    continue
                                }
                                mutableState.update { it.copy(command = ManualEntryCommand.Overlap(checked)) }
                                return@launch
                            }
                        }
                        val fresh = buildProposal(template)
                        if (fresh.intervalKey != checked.intervalKey || !fresh.isCurrent()) {
                            approval = null
                            continue
                        }
                        mutableState.update { it.copy(command = ManualEntryCommand.Committing) }
                        val result =
                            if (fresh.startedAt == null) {
                                writeNoLive(fresh)
                            } else {
                                writeTimed(fresh.copy(overlapApproved = approval == fresh.intervalKey))
                            }
                        if (!closed) mutableState.update { it.copy(command = ManualEntryCommand.Committed(result)) }
                        return@launch
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (invalid: ManualEntryIssueException) {
                    if (!closed) invalid.present()
                } catch (_: PlanHistoricalOverlapException) {
                    if (!closed) {
                        val proposal = runCatching { buildProposal(template) }.getOrNull()
                        val nextCommand =
                            if (proposal != null) {
                                ManualEntryCommand.Overlap(proposal)
                            } else {
                                ManualEntryCommand.Failure(ManualEntryIssue.SAVE_FAILURE)
                            }
                        mutableState.update { it.copy(command = nextCommand) }
                    }
                } catch (_: StaleLauncherTargetException) {
                    if (!closed) {
                        staleTemplateId = template.id
                        mutableState.update {
                            it.copy(
                                selected = ManualEntryLoad.Failure(ManualEntryIssue.TEMPLATE_STALE),
                                values = emptyMap(),
                                command = ManualEntryCommand.Failure(ManualEntryIssue.TEMPLATE_STALE),
                            )
                        }
                    }
                } catch (_: Exception) {
                    if (!closed) {
                        mutableState.update {
                            it.copy(command = ManualEntryCommand.Failure(ManualEntryIssue.SAVE_FAILURE))
                        }
                    }
                } finally {
                    mutationInFlight = false
                }
            }
    }

    private fun ManualEntryProposal.isCurrent(): Boolean =
        mutableState.value.draftVersion == draftVersion && zoneId() == zoneId

    private fun ManualEntryIssueException.present() {
        mutableState.update { state ->
            state.copy(
                startedAmbiguity =
                    if (point == TimePoint.STARTED && (ambiguity != null || clearAmbiguity)) {
                        ambiguity
                    } else {
                        state.startedAmbiguity
                    },
                completedAmbiguity =
                    if (point == TimePoint.COMPLETED && (ambiguity != null || clearAmbiguity)) {
                        ambiguity
                    } else {
                        state.completedAmbiguity
                    },
                startedIssue = if (point == TimePoint.STARTED) issue else state.startedIssue,
                completedIssue = if (point == TimePoint.COMPLETED) issue else state.completedIssue,
                command = ManualEntryCommand.Invalid(issue, fieldId),
            )
        }
    }

    private fun buildProposal(template: ActivityEntryDefinition): ManualEntryProposal {
        val commandAt = now()
        refreshZoneContext()
        val zone = zoneId()
        val state = mutableState.value
        val completed = resolveTime(state.completedText, zone, state.completedAmbiguity, TimePoint.COMPLETED)
        val started =
            if (template.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
                null
            } else {
                resolveTime(state.startedText, zone, state.startedAmbiguity, TimePoint.STARTED)
            }
        mutableState.update {
            it.copy(
                startedAmbiguity = started?.ambiguity,
                completedAmbiguity = completed.ambiguity,
                startedIssue = null,
                completedIssue = null,
            )
        }
        if (completed.instant > commandAt) {
            throw ManualEntryIssueException(ManualEntryIssue.FUTURE_COMPLETION, TimePoint.COMPLETED)
        }
        if (started != null && started.instant > completed.instant) {
            throw ManualEntryIssueException(ManualEntryIssue.REVERSED_INTERVAL, TimePoint.STARTED)
        }
        val overrides =
            when (val proposed = template.proposeEntryValues(state.values)) {
                is TemplateEntryValues.Valid -> proposed.values
                is TemplateEntryValues.Invalid -> throw ManualEntryIssueException(
                    when (proposed.issue) {
                        TemplateEntryValueIssue.MISSING_DRAFT -> ManualEntryIssue.SAVE_FAILURE
                        TemplateEntryValueIssue.INVALID_NUMBER -> ManualEntryIssue.INVALID_NUMBER
                        TemplateEntryValueIssue.INVALID_CATEGORY -> ManualEntryIssue.INVALID_CATEGORY
                    },
                    fieldId = proposed.fieldId,
                )
            }
        val newActivity = template as? NewActivityEntry
        return ManualEntryProposal(
            newActivity?.source ?: ActivityEntrySource.Template(requireNotNull(template.id)),
            template.revision,
            started?.instant,
            completed.instant,
            commandAt,
            zone,
            overrides,
            state.draftVersion,
            comment = state.comment,
            saveAsTemplate = newActivity?.takeIf { it.saveToLibrary }?.draft,
        )
    }

    private fun resolveTime(
        text: String,
        zone: ZoneId,
        previous: ManualTimeAmbiguity?,
        point: TimePoint,
    ): ResolvedTime {
        val local =
            try {
                LocalDateTime.parse(text.trim().replace(' ', 'T'), DATE_TIME)
            } catch (_: DateTimeParseException) {
                throw ManualEntryIssueException(
                    ManualEntryIssue.INVALID_DATE_TIME,
                    point = point,
                    clearAmbiguity = true,
                )
            }
        val offsets = zone.rules.getValidOffsets(local)
        return when (offsets.size) {
            0 -> throw ManualEntryIssueException(
                ManualEntryIssue.NONEXISTENT_LOCAL_TIME,
                point = point,
                clearAmbiguity = true,
            )
            1 -> ResolvedTime(local.toInstant(offsets.single()), null)
            2 -> {
                val selected =
                    previous
                        ?.takeIf { it.localDateTime == local && it.zoneId == zone && it.offsets == offsets }
                        ?.selectedOffset
                        ?.takeIf(offsets::contains)
                val ambiguity = ManualTimeAmbiguity(local, zone, offsets, selected)
                if (selected == null) {
                    throw ManualEntryIssueException(
                        ManualEntryIssue.AMBIGUOUS_LOCAL_TIME,
                        point,
                        ambiguity,
                    )
                }
                ResolvedTime(local.toInstant(selected), ambiguity)
            }
            else -> error("ZoneRules returned ${offsets.size} valid offsets")
        }
    }

    private fun ManualEntryCommand.dropOverlap(): ManualEntryCommand =
        if (this is ManualEntryCommand.Overlap || this is ManualEntryCommand.Invalid) ManualEntryCommand.Idle else this

    private data class ResolvedTime(
        val instant: Instant,
        val ambiguity: ManualTimeAmbiguity?,
    )

    private enum class TimePoint { STARTED, COMPLETED }

    private class ManualEntryIssueException(
        val issue: ManualEntryIssue,
        val point: TimePoint? = null,
        val ambiguity: ManualTimeAmbiguity? = null,
        val clearAmbiguity: Boolean = false,
        val fieldId: ActivityTemplateFieldId? = null,
    ) : IllegalArgumentException()
}

internal const val MANUAL_ACTIVITY_CATALOG_PAGE_SIZE = 50
private val DATE_TIME: DateTimeFormatter =
    DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm[:ss]").withResolverStyle(ResolverStyle.STRICT)
