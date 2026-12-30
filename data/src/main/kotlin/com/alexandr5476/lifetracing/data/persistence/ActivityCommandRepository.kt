@file:Suppress("ComplexCondition", "LongParameterList", "TooManyFunctions", "ThrowsCount")

package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityEntryFieldReference
import com.alexandr5476.lifetracing.domain.ActivityEntryOptionReference
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityEntryValue
import com.alexandr5476.lifetracing.domain.ActivityEntryValueOverride
import com.alexandr5476.lifetracing.domain.ActivityExecution
import com.alexandr5476.lifetracing.domain.ActivityExecutionFactory
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityExecutionValidator
import com.alexandr5476.lifetracing.domain.ActivityExecutionValueOverride
import com.alexandr5476.lifetracing.domain.ActivityExecutionValuePolicy
import com.alexandr5476.lifetracing.domain.ActivityHistoricalSnapshotPolicy
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrection
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrectionPolicy
import com.alexandr5476.lifetracing.domain.ActivityHistoryItem
import com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFactory
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.ExpiredFinishTimerStartException
import com.alexandr5476.lifetracing.domain.LiveActivityTimingEdit
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.PlanActionIdentity
import com.alexandr5476.lifetracing.domain.PlanEntry
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanHistoricalOverlapException
import com.alexandr5476.lifetracing.domain.PlanTrackableKind
import com.alexandr5476.lifetracing.domain.PlanningPrecision
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineFeedback
import com.alexandr5476.lifetracing.domain.StaleLauncherTargetException
import com.alexandr5476.lifetracing.domain.StalePlanActionException
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.TimerZeroBehavior
import com.alexandr5476.lifetracing.domain.actionIdentity
import com.alexandr5476.lifetracing.domain.editLiveTiming
import com.alexandr5476.lifetracing.domain.localKey
import com.alexandr5476.lifetracing.domain.toOneOffDraft
import com.alexandr5476.lifetracing.domain.withRecordedPauses
import java.time.Instant
import java.time.ZoneId
import java.util.ConcurrentModificationException
import java.util.UUID
import java.util.concurrent.Callable

class ActivityCommandRepository internal constructor(
    private val database: LifeTracingDatabase,
    private val liveSessions: LiveSessionRepository,
    private val snapshotFactory: ActivitySnapshotFactory,
    nextExecutionId: () -> ActivityExecutionId,
) {
    private val executionFactory = ActivityExecutionFactory(nextExecutionId)

    fun startLive(
        source: ActivityEntrySource,
        startedAt: Instant,
        createdAt: Instant,
        eventZoneId: ZoneId,
        valueOverrides: List<ActivityEntryValueOverride> = emptyList(),
        expectedTemplateRevision: Long? = null,
        overlapApproved: Boolean = true,
        comment: String? = null,
    ): ActivityExecution =
        liveSessions.transactionWithTimerStarts {
            if (!overlapApproved &&
                overlapsCompletedHistory(startedAt, createdAt)
            ) {
                throw PlanHistoricalOverlapException()
            }
            val prepared =
                prepare(
                    source,
                    createdAt,
                    expectedTemplateRevision,
                    staleOnUnavailableTemplate = expectedTemplateRevision != null,
                    comment = comment,
                )
            require(prepared.snapshot.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING) {
                "NO_LIVE_TRACKING Activity cannot start live"
            }
            requireUnambiguousLiveStart(prepared.snapshot, startedAt, createdAt)
            val resolved = resolveValueOverrides(prepared, valueOverrides)
            val execution =
                when (source) {
                    is ActivityEntrySource.Plan ->
                        liveSessions.startActivityFromPlan(
                            source.id,
                            startedAt,
                            createdAt,
                            eventZoneId,
                            resolved,
                        )
                    else ->
                        liveSessions.startStandaloneTimedActivityFromSnapshot(
                            prepared.snapshot.id,
                            startedAt,
                            createdAt,
                            eventZoneId,
                            resolved,
                        )
                }
            prepared.directTemplateId?.let { templateId ->
                check(database.libraryDao().touchActivity(templateId, createdAt.toEpochMilli()) == 1) {
                    "ActivityTemplate is missing user state"
                }
            }
            execution
        }

    fun addManualTimed(
        source: ActivityEntrySource,
        startedAt: Instant,
        completedAt: Instant,
        createdAt: Instant,
        eventZoneId: ZoneId,
        valueOverrides: List<ActivityEntryValueOverride> = emptyList(),
        expectedTemplateRevision: Long? = null,
        overlapApproved: Boolean = true,
        comment: String? = null,
        saveAsTemplate: ActivityTemplateDraft? = null,
    ): ActivityExecution =
        transaction {
            val prepared =
                prepareManual(source, createdAt, expectedTemplateRevision, comment, saveAsTemplate)
            require(prepared.snapshot.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING) {
                "Timed history requires a timed Activity"
            }
            if (!overlapApproved && overlapsCompletedHistory(startedAt, completedAt)) {
                throw PlanHistoricalOverlapException()
            }
            val generated =
                executionFactory.createManualTimed(
                    prepared.snapshot,
                    startedAt,
                    completedAt,
                    createdAt,
                    eventZoneId,
                    prepared.plan?.id,
                )
            persistManual(prepared, generated, valueOverrides, createdAt)
        }

    fun addManualNoLive(
        source: ActivityEntrySource,
        completedAt: Instant,
        createdAt: Instant,
        eventZoneId: ZoneId,
        valueOverrides: List<ActivityEntryValueOverride> = emptyList(),
        expectedTemplateRevision: Long? = null,
        comment: String? = null,
        saveAsTemplate: ActivityTemplateDraft? = null,
    ): ActivityExecution =
        transaction {
            val prepared =
                prepareManual(source, createdAt, expectedTemplateRevision, comment, saveAsTemplate)
            require(prepared.snapshot.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
                "No-live history requires a NO_LIVE_TRACKING Activity"
            }
            val generated =
                executionFactory.createManualNoLiveHistory(
                    prepared.snapshot,
                    completedAt,
                    createdAt,
                    eventZoneId,
                    prepared.plan?.id,
                )
            persistManual(prepared, generated, valueOverrides, createdAt)
        }

    private fun prepareManual(
        source: ActivityEntrySource,
        at: Instant,
        revision: Long?,
        comment: String?,
        saveAsTemplate: ActivityTemplateDraft?,
    ): PreparedSource {
        if (saveAsTemplate == null) {
            return prepare(source, at, revision, staleOnUnavailableTemplate = revision != null, comment = comment)
        }
        require(source is ActivityEntrySource.OneOff && revision == null && saveAsTemplate.name.isNotBlank())
        require(saveAsTemplate.toOneOffDraft() == source.draft)
        val authoring = TemplateAuthoringRepository(database, TemplateAuthoringIds.random())
        val template = authoring.createActivityTemplate(saveAsTemplate, createdAt = at)
        val prepared = prepare(ActivityEntrySource.Template(template.id), at, template.revision, comment = comment)
        return prepared.bindCreatedFields(saveAsTemplate)
    }

    fun startLiveFromPlan(
        expected: PlanActionIdentity,
        startedAt: Instant,
        commandAt: Instant,
        eventZoneId: ZoneId,
        valueOverrides: List<ActivityExecutionValueOverride> = emptyList(),
    ): ActivityExecution =
        liveSessions.startActivityFromPlan(expected, startedAt, commandAt, eventZoneId, valueOverrides)

    /** Selected Plan history uses the frozen snapshot and checks the prepared identity in the write transaction. */
    fun addManualTimedFromPlan(
        expected: PlanActionIdentity,
        startedAt: Instant,
        completedAt: Instant,
        commandAt: Instant,
        eventZoneId: ZoneId,
        valueOverrides: List<ActivityExecutionValueOverride> = emptyList(),
        overlapApproved: Boolean = false,
    ): ActivityExecution =
        transaction {
            val prepared = prepareSelectedPlan(expected, commandAt)
            require(prepared.snapshot.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING) {
                "Timed history requires a timed Activity"
            }
            if (!overlapApproved && overlapsCompletedHistory(startedAt, completedAt)) {
                throw PlanHistoricalOverlapException()
            }
            require(completedAt >= requireNotNull(prepared.plan).createdAt) {
                "Historical Plan completion precedes Plan creation"
            }
            val generated =
                executionFactory.createManualTimed(
                    prepared.snapshot,
                    startedAt,
                    completedAt,
                    commandAt,
                    eventZoneId,
                    expected.planEntryId,
                )
            database.persistHistory(prepared, generated, valueOverrides, commandAt, selectedPlan = true)
        }

    fun addManualNoLiveFromPlan(
        expected: PlanActionIdentity,
        completedAt: Instant,
        commandAt: Instant,
        eventZoneId: ZoneId,
        valueOverrides: List<ActivityExecutionValueOverride> = emptyList(),
    ): ActivityExecution =
        transaction {
            val prepared = prepareSelectedPlan(expected, commandAt)
            require(prepared.snapshot.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
                "No-live history requires a NO_LIVE_TRACKING Activity"
            }
            require(completedAt >= requireNotNull(prepared.plan).createdAt) {
                "Historical Plan completion precedes Plan creation"
            }
            val generated =
                executionFactory.createManualNoLiveHistory(
                    prepared.snapshot,
                    completedAt,
                    commandAt,
                    eventZoneId,
                    expected.planEntryId,
                )
            database.persistHistory(prepared, generated, valueOverrides, commandAt, selectedPlan = true)
        }

    private fun prepareSelectedPlan(
        expected: PlanActionIdentity,
        commandAt: Instant,
    ): PreparedSource {
        val plan =
            database.planEntryDao().getById(expected.planEntryId.value)?.toDomain()
                ?: throw StalePlanActionException()
        if (plan.actionIdentity() != expected ||
            plan.status != PlanEntryStatus.PLANNED ||
            plan.kind != PlanTrackableKind.ACTIVITY
        ) {
            throw StalePlanActionException()
        }
        require(plan.target.precision != PlanningPrecision.MONTH) { "Month Plan actions are deferred" }
        require(commandAt >= plan.updatedAt) { "Plan command time is out of order" }
        if (database.planEntryDao().hasLiveActivity(plan.id.value)) throw StalePlanActionException()
        val snapshot = loadSnapshot(requireNotNull(plan.activitySnapshotId))
        plan.requireSnapshotProvenance(
            snapshot.sourceTemplateId?.value,
            snapshot.sourceRevision,
            "Activity snapshot",
        )
        return PreparedSource(snapshot, plan = plan)
    }

    /** Current one-off completion owns only its frozen execution graph and never acquires the live slot. */
    fun completeOneOffNoLiveNow(
        draft: ActivitySnapshotDraft,
        completedAt: Instant,
        eventZoneId: ZoneId,
        valueOverrides: List<ActivityEntryValueOverride> = emptyList(),
    ): ActivityExecution =
        transaction {
            val prepared = prepare(ActivityEntrySource.OneOff(draft), completedAt)
            require(prepared.snapshot.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
                "Current one-off completion requires NO_LIVE_TRACKING"
            }
            val execution =
                ActivityExecutionValuePolicy.apply(
                    executionFactory.completeNoLiveNow(
                        prepared.snapshot,
                        completedAt,
                        eventZoneId,
                        createdAt = completedAt,
                    ),
                    prepared.snapshot,
                    resolveValueOverrides(prepared, valueOverrides),
                )
            database.activityExecutionDao().insertAggregate(execution.toEntityAggregate())
            execution
        }

    fun overlapsCompletedHistory(
        startedAt: Instant,
        completedAt: Instant,
        excludingExecutionId: ActivityExecutionId? = null,
    ): Boolean {
        val startMs = startedAt.toEpochMilli()
        val endMs = completedAt.toEpochMilli()
        require(startMs <= endMs) { "Proposed overlap interval must be ordered" }
        return database.activityExecutionDao().overlapsCompletedStandalone(
            startMs,
            endMs,
            excludingExecutionId?.value,
        )
    }

    fun getHistory(id: ActivityExecutionId): ActivityHistoryItem? = historyItem(id, display = true)

    private fun historyItem(
        id: ActivityExecutionId,
        display: Boolean,
    ): ActivityHistoryItem? =
        transaction {
            val execution =
                database.activityExecutionDao().getAggregate(id.value)?.toDomain()
                    ?: return@transaction null
            val original =
                if (display) {
                    requireNotNull(
                        database.activitySnapshotDao().displayAggregate(execution.snapshotId.value),
                    ).toDomain()
                } else {
                    loadSnapshot(execution.snapshotId)
                }
            val snapshot = database.historicalFields(listOf(id.value)).project(execution, original)
            ActivityExecutionValidator.requireValid(execution, snapshot)
            ActivityHistoryItem(execution, snapshot)
        }

    fun replaceLive(
        expected: ActivityExecution,
        source: ActivityEntrySource,
        at: Instant,
        expectedRevision: Long? = null,
        overrides: List<ActivityEntryValueOverride> = emptyList(),
    ): ActivityExecution =
        transaction {
            require(source !is ActivityEntrySource.Plan)
            val active = liveSessions.getActiveRuntimeLocked() as? ActiveActivityRuntime
            if (active?.execution != expected) throw ConcurrentModificationException("Active activity changed")
            val editedAt = maxOf(Instant.ofEpochMilli(at.toEpochMilli()), expected.updatedAt.plusMillis(1))
            val target = prepare(source, editedAt, expectedRevision, staleOnUnavailableTemplate = true)
            val replacement =
                ActivityExecutionValuePolicy.apply(
                    com.alexandr5476.lifetracing.domain
                        .replaceLiveActivity(expected, target.snapshot, editedAt),
                    target.snapshot,
                    resolveValueOverrides(target, overrides),
                )
            database.previewDao().releaseAutomatic(expected.id.value)
            database.saveLiveReplacement(replacement, target.directTemplateId)
            pruneActivitySnapshot(expected.snapshotId)
            replacement
        }

    fun updateLiveDetails(
        expected: ActivityExecution,
        shortComment: String?,
        values: List<ActivityExecutionFieldValue>,
        at: Instant,
        pauseComment: String? = expected.pauses.singleOrNull { it.endedAt == null }?.comment,
        timing: LiveActivityTimingEdit? = null,
    ): RuntimeDeadlineFeedback? =
        transaction {
            val active = liveSessions.getActiveRuntimeLocked() as? ActiveActivityRuntime
            if (active?.execution != expected) throw ConcurrentModificationException("Active activity changed")
            val change =
                timing ?: LiveActivityTimingEdit(
                    requireNotNull(expected.startedAt),
                    expected.pauses.filter { it.endedAt == null }.associate { it.id to pauseComment },
                )
            val revised = expected.editLiveTiming(change, active.snapshot, at)
            val saved =
                database.writeActualDetails(
                    snapshotFactory,
                    ::pruneActivitySnapshot,
                    expected,
                    active.snapshot,
                    shortComment,
                    values,
                    at,
                    revised,
                )
            check(database.activeSessionDao().updateState(saved.status.name, saved.updatedAt.toEpochMilli()) == 1)
            liveSessions.reconcileActiveSession(at).appliedEvents.singleOrNull()
        }

    fun updateCompletedPlanDetails(
        id: ActivityExecutionId,
        correction: ActivityHistoryCorrection,
        at: Instant,
    ) = transaction {
        val item = requireNotNull(historyItem(id, display = false))
        val current = item.execution
        require(current.planEntryId != null && current.deletedAt == null && current.completedAt != null)
        if (correction.expectedUpdatedAt != current.updatedAt) throw ConcurrentModificationException("History changed")
        require(correction.eventZoneId == current.originalZoneId)
        when (val time = correction.time) {
            is ActivityHistoryTimeCorrection.Timed ->
                require(time.startedAt == current.startedAt && time.completedAt == current.completedAt)
            is ActivityHistoryTimeCorrection.NoLive ->
                require(current.startedAt == null && time.completedAt == current.completedAt)
        }
        if (correction.replacement != null) {
            replaceCompleted(item, correction, at)
            return@transaction
        }
        database.writeActualDetails(
            snapshotFactory,
            ::pruneActivitySnapshot,
            current,
            item.snapshot,
            correction.shortComment,
            correction.values,
            at,
            current.withRecordedPauses(correction),
        )
        Unit
    }

    fun correctHistory(
        id: ActivityExecutionId,
        correction: ActivityHistoryCorrection,
        correctedAt: Instant,
    ): ActivityHistoryItem =
        transaction {
            val current = requireNotNull(getHistory(id)) { "Unknown Activity history: ${id.value}" }
            val expectedUpdatedAt = Instant.ofEpochMilli(correction.expectedUpdatedAt.toEpochMilli())
            if (current.execution.updatedAt != expectedUpdatedAt) {
                throw ConcurrentModificationException("Activity history changed concurrently")
            }
            if (database.previewDao().isGroup(id.value)) requireDerivedGroupTime(current.execution, correction)
            ActivityHistoryCorrectionPolicy.requireEligible(current.execution)
            if (correction.replacement != null) return@transaction replaceCompleted(current, correction, correctedAt)
            if (ActivityHistoryCorrectionPolicy.isNoOp(current.execution, current.snapshot, correction)) {
                return@transaction current
            }
            var corrected =
                ActivityHistoryCorrectionPolicy.correct(
                    current.execution,
                    current.snapshot,
                    correction,
                    correctedAt,
                )
            var snapshot = current.snapshot
            if (correction.shortComment != current.snapshot.shortComment) {
                val frozen = loadSnapshot(current.snapshot.id)
                val replacement =
                    snapshotFactory.replaceShortComment(
                        frozen,
                        correction.shortComment,
                        correctedAt,
                    )
                // Only the returned projection follows a rename. The replacement is derived from frozen bytes.
                snapshot =
                    database.historicalFields(listOf(id.value)).project(
                        current.execution,
                        replacement.snapshot.copy(name = current.snapshot.name),
                    )
                require(ActivityHistoricalSnapshotPolicy.isCommentOnlyReplacement(frozen, replacement.snapshot)) {
                    "Historical Short Comment replacement changed frozen Activity configuration"
                }
                corrected =
                    corrected.copy(
                        snapshotId = snapshot.id,
                        values =
                            corrected.values
                                .map { value -> value.remap(replacement.fieldIds, replacement.optionIds) }
                                .sortedBy { it.snapshotFieldId.value },
                    )
                ActivityExecutionValidator.requireValid(corrected, snapshot)
                database.activitySnapshotDao().insertAggregate(replacement.snapshot.toEntityAggregate())
            }
            database.activityExecutionDao().correctCompletedStandalone(
                expectedUpdatedAt.toEpochMilli(),
                current.snapshot.id.value,
                corrected.toEntityAggregate(),
            )
            if (snapshot.id != current.snapshot.id) pruneActivitySnapshot(current.snapshot.id)
            ActivityHistoryItem(corrected, snapshot)
        }

    private fun replaceCompleted(
        item: ActivityHistoryItem,
        correction: ActivityHistoryCorrection,
        at: Instant,
    ): ActivityHistoryItem {
        val saved = database.reassignHistory(item, correction, at)
        if (saved.snapshot.id != item.snapshot.id) pruneActivitySnapshot(item.snapshot.id)
        return saved
    }

    private fun requireDerivedGroupTime(
        execution: ActivityExecution,
        correction: ActivityHistoryCorrection,
    ) {
        val time = correction.time as? ActivityHistoryTimeCorrection.Timed
        require(
            time?.startedAt == execution.startedAt &&
                time?.completedAt == execution.completedAt &&
                correction.eventZoneId == execution.originalZoneId,
        ) {
            "History group dates are derived from its members"
        }
    }

    fun softDeleteHistory(
        id: ActivityExecutionId,
        expectedUpdatedAt: Instant,
        deletedAt: Instant,
    ): ActivityExecution =
        transaction {
            require(!database.previewDao().isGroup(id.value)) { "A group is maintained through its members" }
            database.activityExecutionDao().softDeleteCompletedStandalone(
                id.value,
                expectedUpdatedAt.toEpochMilli(),
                deletedAt.toEpochMilli(),
            )
            requireNotNull(database.activityExecutionDao().getAggregate(id.value)).toDomain()
        }

    private fun persistManual(
        prepared: PreparedSource,
        generated: ActivityExecution,
        valueOverrides: List<ActivityEntryValueOverride>,
        commandAt: Instant,
    ): ActivityExecution =
        database.persistHistory(prepared, generated, resolveValueOverrides(prepared, valueOverrides), commandAt)

    private fun prepare(
        source: ActivityEntrySource,
        createdAt: Instant,
        expectedTemplateRevision: Long? = null,
        staleOnUnavailableTemplate: Boolean = false,
        comment: String? = null,
    ): PreparedSource =
        when (source) {
            is ActivityEntrySource.Template -> {
                val aggregate = database.activityTemplateDao().getAggregate(source.id.value)
                if (aggregate == null && staleOnUnavailableTemplate) throw StaleLauncherTargetException()
                val template =
                    requireNotNull(aggregate) { "Unknown ActivityTemplate: ${source.id.value}" }.toDomain()
                if (template.deletedAt != null && staleOnUnavailableTemplate) {
                    throw StaleLauncherTargetException()
                }
                require(template.deletedAt == null) { "Archived ActivityTemplate cannot be used directly" }
                if (expectedTemplateRevision != null && template.revision != expectedTemplateRevision) {
                    throw StaleLauncherTargetException()
                }
                val snapshot =
                    snapshotFactory.fromTemplate(template, createdAt).let { frozen ->
                        if (comment == null) frozen else frozen.copy(shortComment = comment.trim().ifEmpty { null })
                    }
                database.activitySnapshotDao().insertAggregate(snapshot.toEntityAggregate())
                PreparedSource(snapshot, directTemplateId = source.id.value)
            }
            is ActivityEntrySource.Plan -> {
                val plan =
                    requireNotNull(database.planEntryDao().getById(source.id.value)) {
                        "Unknown Plan: ${source.id.value}"
                    }.toDomain()
                require(plan.kind == PlanTrackableKind.ACTIVITY && plan.status == PlanEntryStatus.PLANNED) {
                    "Plan is not a planned Activity"
                }
                require(!database.planEntryDao().hasLiveActivity(plan.id.value)) {
                    "Plan already has a linked live execution"
                }
                PreparedSource(loadSnapshot(requireNotNull(plan.activitySnapshotId)), plan = plan)
            }
            is ActivityEntrySource.OneOff -> {
                val draft =
                    if (comment == null) {
                        source.draft
                    } else {
                        source.draft.copy(shortComment = comment.trim().ifEmpty { null })
                    }
                val built = snapshotFactory.fromOneOff(draft, createdAt)
                database.activitySnapshotDao().insertAggregate(built.snapshot.toEntityAggregate())
                PreparedSource(
                    built.snapshot,
                    oneOffFieldIds = built.fieldIdsByKey,
                    oneOffOptionIds = built.optionIdsByKey,
                )
            }
        }

    private fun loadSnapshot(id: ActivitySnapshotId): ActivityConfigSnapshot =
        requireNotNull(database.activitySnapshotDao().getAggregate(id.value)) {
            "Unknown ActivitySnapshot: ${id.value}"
        }.toDomain()

    private fun pruneActivitySnapshot(id: ActivitySnapshotId) {
        val references = database.planEntryDao()
        if (
            !references.hasActivityPlanReference(id.value) &&
            !references.hasSequenceNodeReference(id.value) &&
            !references.hasSequenceSnapshotNodeReference(id.value) &&
            !references.hasActivityExecutionReference(id.value) &&
            !references.hasSequenceOccurrenceReference(id.value)
        ) {
            check(database.activitySnapshotDao().hardDelete(id.value) == 1)
        }
    }

    private fun <T> transaction(block: () -> T): T = database.runInTransaction(Callable(block))

    companion object {
        fun create(
            context: Context,
            onTimerStarted: ((CommittedLiveTimerStart) -> Unit)? = null,
        ): ActivityCommandRepository =
            create(LifeTracingDatabase.builder(context.applicationContext, "lifetracing.db").build(), onTimerStarted)

        internal fun create(
            database: LifeTracingDatabase,
            onTimerStarted: ((CommittedLiveTimerStart) -> Unit)? = null,
        ): ActivityCommandRepository = create(database, LiveSessionRepository.create(database, onTimerStarted))

        internal fun create(
            database: LifeTracingDatabase,
            live: LiveSessionRepository,
        ): ActivityCommandRepository =
            ActivityCommandRepository(
                database,
                live,
                ActivitySnapshotFactory(
                    { ActivitySnapshotId(uuid()) },
                    { ActivitySnapshotFieldId(uuid()) },
                    { ActivitySnapshotCategoryOptionId(uuid()) },
                ),
                { ActivityExecutionId(uuid()) },
            )

        private fun uuid(): String = UUID.randomUUID().toString()
    }
}

private fun ActivityExecutionFieldValue.remap(
    fieldIds: Map<ActivitySnapshotFieldId, ActivitySnapshotFieldId>,
    optionIds: Map<ActivitySnapshotCategoryOptionId, ActivitySnapshotCategoryOptionId>,
): ActivityExecutionFieldValue =
    if (snapshotFieldId !in fieldIds) {
        this
    } else {
        when (this) {
            is NumberExecutionValue -> NumberExecutionValue(fieldIds.getValue(snapshotFieldId), scaledValue)
            is CategoryExecutionValue ->
                CategoryExecutionValue(fieldIds.getValue(snapshotFieldId), optionIds.getValue(optionId))
            is TextExecutionValue -> TextExecutionValue(fieldIds.getValue(snapshotFieldId), value)
        }
    }

internal fun resolveDirectTemplateValueOverrides(
    snapshot: ActivityConfigSnapshot,
    overrides: List<ActivityEntryValueOverride>,
): List<ActivityExecutionValueOverride> =
    overrides.map { override ->
        val reference =
            override.field as? ActivityEntryFieldReference.Template
                ?: throw IllegalArgumentException("Template Field reference requires direct Template use")
        val field =
            snapshot.fields.singleOrNull { it.sourceFieldId == reference.id }
                ?: throw IllegalArgumentException("Unknown Activity entry Field reference")
        ActivityExecutionValueOverride(
            field.id,
            when (val value = override.value) {
                ActivityEntryValue.Missing -> null
                is ActivityEntryValue.Number -> NumberExecutionValue(field.id, value.scaledValue)
                is ActivityEntryValue.Text -> TextExecutionValue(field.id, value.value)
                is ActivityEntryValue.Category -> {
                    val option =
                        value.option as? ActivityEntryOptionReference.Template
                            ?: throw IllegalArgumentException(
                                "Template option reference requires direct Template use",
                            )
                    val snapshotOption =
                        field.categoryOptions.singleOrNull { it.sourceOptionId == option.id }
                            ?: throw IllegalArgumentException("Category option must belong to the selected Field")
                    CategoryExecutionValue(field.id, snapshotOption.id)
                }
            },
        )
    }

private fun LifeTracingDatabase.persistHistory(
    prepared: PreparedSource,
    generated: ActivityExecution,
    valueOverrides: List<ActivityExecutionValueOverride>,
    commandAt: Instant,
    selectedPlan: Boolean = false,
): ActivityExecution {
    val execution = ActivityExecutionValuePolicy.apply(generated, prepared.snapshot, valueOverrides)
    activityExecutionDao().insertAggregate(execution.toEntityAggregate())
    val at = commandAt.toEpochMilli()
    val plan = prepared.plan
    if (selectedPlan) checkNotNull(plan)
    if (plan != null) {
        val changed =
            planEntryDao().fulfillHistoricalActivity(
                plan.id.value,
                prepared.snapshot.id.value,
                execution.id.value,
                plan.updatedAt.toEpochMilli(),
                requireNotNull(execution.completedAt).toEpochMilli(),
                at,
            )
        if (selectedPlan && changed != 1) throw StalePlanActionException()
        check(changed == 1) { "Plan changed before manual completion" }
        plan.sourceActivityTemplateId?.let {
            check(planEntryDao().touchActivitySource(it.value, at) == 1) { "Plan source is missing user state" }
        }
    }
    prepared.directTemplateId?.let {
        check(libraryDao().touchActivity(it, at) == 1) { "ActivityTemplate is missing user state" }
    }
    return execution
}

private fun LifeTracingDatabase.writeActualDetails(
    snapshotFactory: ActivitySnapshotFactory,
    pruneActivitySnapshot: (ActivitySnapshotId) -> Unit,
    current: ActivityExecution,
    snapshot: ActivityConfigSnapshot,
    shortComment: String?,
    values: List<ActivityExecutionFieldValue>,
    at: Instant,
    timed: ActivityExecution,
): ActivityExecution {
    val editedAt = maxOf(Instant.ofEpochMilli(at.toEpochMilli()), current.updatedAt.plusMillis(1))
    var edited = timed.copy(values = values, updatedAt = editedAt)
    ActivityExecutionValidator.requireValid(edited, snapshot)
    if (shortComment != snapshot.shortComment) {
        val frozen = requireNotNull(activitySnapshotDao().getAggregate(snapshot.id.value)).toDomain()
        val replacement = snapshotFactory.replaceShortComment(frozen, shortComment, editedAt)
        activitySnapshotDao().insertAggregate(replacement.snapshot.toEntityAggregate())
        edited =
            edited.copy(
                snapshotId = replacement.snapshot.id,
                values = values.map { it.remap(replacement.fieldIds, replacement.optionIds) },
            )
    }
    activityExecutionDao().updateActualDetails(
        current.toEntityAggregate().execution,
        edited.toEntityAggregate(),
    )
    if (edited.snapshotId != current.snapshotId) pruneActivitySnapshot(current.snapshotId)
    return edited
}

private fun LifeTracingDatabase.saveLiveReplacement(
    replacement: ActivityExecution,
    templateId: String?,
) {
    val editedAt = replacement.updatedAt.toEpochMilli()
    activityExecutionDao().replaceActivityAggregate(replacement.toEntityAggregate())
    if (replacement.completedAt != null) {
        check(activeSessionDao().clear() == 1)
    } else {
        check(activeSessionDao().updateState(replacement.status.name, editedAt) == 1)
    }
    templateId?.let { check(libraryDao().touchActivity(it, editedAt) == 1) }
}

private data class PreparedSource(
    val snapshot: ActivityConfigSnapshot,
    val plan: PlanEntry? = null,
    val directTemplateId: String? = null,
    val oneOffFieldIds: Map<String, ActivitySnapshotFieldId> = emptyMap(),
    val oneOffOptionIds: Map<String, ActivitySnapshotCategoryOptionId> = emptyMap(),
)

/** A just-created definition retains its field and option positions inside this transaction. */
private fun PreparedSource.bindCreatedFields(draft: ActivityTemplateDraft): PreparedSource {
    val fields = mutableMapOf<String, ActivitySnapshotFieldId>()
    val options = mutableMapOf<String, ActivitySnapshotCategoryOptionId>()
    val targets = snapshot.fields.associateBy { it.position }
    require(targets.size == draft.fields.size)
    for (field in draft.fields) {
        val recorded = targets.getValue(field.position)
        require(recorded.type == field.type)
        require(fields.put(field.identity.localKey(), recorded.id) == null)
        val choices = recorded.categoryOptions.associateBy { it.position }
        require(choices.size == field.categoryOptions.size)
        for (option in field.categoryOptions) {
            val target = choices.getValue(option.position)
            require(options.put(option.identity.localKey(), target.id) == null)
        }
    }
    return copy(oneOffFieldIds = fields, oneOffOptionIds = options)
}

private fun resolveValueOverrides(
    prepared: PreparedSource,
    overrides: List<ActivityEntryValueOverride>,
): List<ActivityExecutionValueOverride> {
    if (prepared.directTemplateId != null && prepared.oneOffFieldIds.isEmpty()) {
        return resolveDirectTemplateValueOverrides(prepared.snapshot, overrides)
    }
    return overrides.map { override ->
        val field =
            when (val reference = override.field) {
                is ActivityEntryFieldReference.Template -> {
                    throw IllegalArgumentException("Template Field reference requires direct Template use")
                }
                is ActivityEntryFieldReference.Snapshot -> {
                    require(prepared.plan != null) { "Snapshot Field reference requires Plan snapshot use" }
                    prepared.snapshot.fields.singleOrNull { it.id == reference.id }
                }
                is ActivityEntryFieldReference.OneOff -> {
                    require(prepared.oneOffFieldIds.isNotEmpty()) { "One-off Field reference requires one-off use" }
                    prepared.oneOffFieldIds[reference.key]?.let { id ->
                        prepared.snapshot.fields.singleOrNull { it.id == id }
                    }
                }
            } ?: throw IllegalArgumentException("Unknown Activity entry Field reference")
        ActivityExecutionValueOverride(
            field.id,
            when (val value = override.value) {
                ActivityEntryValue.Missing -> null
                is ActivityEntryValue.Number -> NumberExecutionValue(field.id, value.scaledValue)
                is ActivityEntryValue.Text -> TextExecutionValue(field.id, value.value)
                is ActivityEntryValue.Category ->
                    CategoryExecutionValue(field.id, resolveOption(prepared, field.id, value.option))
            },
        )
    }
}

private fun resolveOption(
    prepared: PreparedSource,
    fieldId: ActivitySnapshotFieldId,
    reference: ActivityEntryOptionReference,
): ActivitySnapshotCategoryOptionId {
    val field = prepared.snapshot.fields.single { it.id == fieldId }
    return when (reference) {
        is ActivityEntryOptionReference.Template -> {
            require(prepared.directTemplateId != null) { "Template option reference requires direct Template use" }
            field.categoryOptions.singleOrNull { it.sourceOptionId == reference.id }?.id
        }
        is ActivityEntryOptionReference.Snapshot -> {
            require(prepared.plan != null) { "Snapshot option reference requires Plan snapshot use" }
            field.categoryOptions.singleOrNull { it.id == reference.id }?.id
        }
        is ActivityEntryOptionReference.OneOff -> {
            require(prepared.oneOffOptionIds.isNotEmpty()) { "One-off option reference requires one-off use" }
            prepared.oneOffOptionIds[reference.key]?.takeIf { id -> field.categoryOptions.any { it.id == id } }
        }
    } ?: throw IllegalArgumentException("Category option must belong to the selected Field")
}

private fun requireUnambiguousLiveStart(
    snapshot: ActivityConfigSnapshot,
    startedAt: Instant,
    createdAt: Instant,
) {
    val startedAtMs = startedAt.toEpochMilli()
    val createdAtMs = createdAt.toEpochMilli()
    require(startedAtMs <= createdAtMs) { "Start must not be in the future" }
    if (
        snapshot.timeTrackingMode == TimeTrackingMode.TIMER &&
        snapshot.settings.timerZeroBehavior == TimerZeroBehavior.FINISH &&
        Math.addExact(startedAtMs, requireNotNull(snapshot.timerTarget).toMillis()) <= createdAtMs
    ) {
        throw ExpiredFinishTimerStartException()
    }
}
