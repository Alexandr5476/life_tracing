package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFactory
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.HistoryReplacementActivity
import com.alexandr5476.lifetracing.domain.PlanEntry
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanTrackableKind
import com.alexandr5476.lifetracing.domain.SequenceChildHistoryDeletionCommand
import com.alexandr5476.lifetracing.domain.SequenceChildHistoryDeletionPolicy
import com.alexandr5476.lifetracing.domain.SequenceChildHistoryDeletionResult
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceHistoryChildExecution
import com.alexandr5476.lifetracing.domain.SequenceHistoryStructuralRemovalCommand
import com.alexandr5476.lifetracing.domain.SequenceHistoryStructuralRemovalPolicy
import com.alexandr5476.lifetracing.domain.SequenceHistoryStructuralRemovalResult
import com.alexandr5476.lifetracing.domain.SequenceHistoryTimingCorrection
import com.alexandr5476.lifetracing.domain.SequenceHistoryTimingCorrectionPolicy
import com.alexandr5476.lifetracing.domain.SequenceHistoryTimingCorrectionResult
import com.alexandr5476.lifetracing.domain.SequenceTimelineEdit
import com.alexandr5476.lifetracing.domain.materializedDefaults
import java.time.Instant
import java.util.ConcurrentModificationException
import java.util.concurrent.Callable

@Suppress("TooManyFunctions") // These commands share one history aggregate and its optimistic revision check.
class SequenceHistoryCommandRepository internal constructor(
    private val database: LifeTracingDatabase,
) {
    fun setComment(
        id: SequenceExecutionId,
        occurrence: com.alexandr5476.lifetracing.domain.SequenceOccurrenceId?,
        expected: Instant,
        comment: String,
        at: Instant,
    ) = transaction {
        val dao = database.sequenceExecutionDao()
        val stamp = expected.toEpochMilli()
        if (dao.claimHistoryCommentEdit(id.value, stamp, maxOf(stamp + 1, at.toEpochMilli())) != 1) {
            throw ConcurrentModificationException("Sequence entry changed")
        }
        val key =
            if (occurrence == null) {
                ROOT_COMMENT
            } else {
                require(
                    dao.getHistoryAggregate(id.value)?.occurrences?.any {
                        it.id == occurrence.value &&
                            !it.isDeletedFromHistory
                    } ==
                        true,
                )
                stepCommentKey(occurrence.value)
            }
        dao.setHistoryComment(SequenceHistoryComment(id.value, key, comment.trim()))
    }

    fun deleteSequence(
        id: SequenceExecutionId,
        expectedUpdatedAt: Instant,
        deletedAt: Instant,
    ) = transaction {
        val dao = database.sequenceExecutionDao()
        val root = requireNotNull(dao.getById(id.value))
        val at = deletedAt.toEpochMilli()
        require(at > expectedUpdatedAt.toEpochMilli())
        require(database.activeSessionDao().get()?.sequenceExecutionId != id)
        root.planEntryId?.let { requireCoherentPlan(root, it) }
        if (dao.deleteTerminalRoot(id.value, expectedUpdatedAt.toEpochMilli(), at) != 1) {
            throw ConcurrentModificationException("Sequence history changed concurrently")
        }
        dao.deleteRootChildren(id.value, at)
    }

    fun deleteChildHistory(
        id: SequenceExecutionId,
        command: SequenceChildHistoryDeletionCommand,
        deletedAt: Instant,
    ): SequenceChildHistoryDeletionResult =
        transaction {
            val beforeEntity =
                requireNotNull(database.sequenceExecutionDao().getHistoryAggregate(id.value)) {
                    "Unknown Sequence history: ${id.value}"
                }
            require(database.activeSessionDao().get()?.sequenceExecutionId != id) {
                "Active Sequence history cannot be changed"
            }
            val before = beforeEntity.toDomain()
            val expectedUpdatedAt = Instant.ofEpochMilli(command.expectedUpdatedAt.toEpochMilli())
            if (before.updatedAt != expectedUpdatedAt) {
                throw ConcurrentModificationException("Sequence history changed concurrently")
            }
            val snapshot =
                requireNotNull(database.sequenceSnapshotDao().getAggregate(before.snapshotId.value)) {
                    "Unknown SequenceSnapshot: ${before.snapshotId.value}"
                }.toDomain()
            val childEntities = database.activityExecutionDao().getSequenceChildAggregates(id.value)
            val children = historyChildren(childEntities)
            before.planEntryId?.let { requireCoherentPlan(beforeEntity.execution, it.value) }
            val result =
                SequenceChildHistoryDeletionPolicy.delete(
                    before,
                    snapshot,
                    children,
                    command.copy(expectedUpdatedAt = expectedUpdatedAt),
                    deletedAt,
                )
            database.sequenceExecutionDao().persistHistoricalChildDeletion(
                beforeEntity,
                result.execution.toEntityAggregate(),
                command.occurrenceId.value,
            )
            val beforeChild =
                requireNotNull(childEntities.singleOrNull { it.execution.id == command.childExecutionId.value }) {
                    "Unknown Sequence child: ${command.childExecutionId.value}"
                }
            database.activityExecutionDao().softDeleteCompletedSequenceChild(
                beforeChild,
                result.child.toEntityAggregate(),
            )
            result
        }

    fun replacementChoices(
        query: String,
        offset: Int,
    ) = database.activityTemplateDao().historyReplacementChoices(query, HISTORY_LIBRARY_PAGE_SIZE, offset)

    fun prepareReplacement(
        id: String,
        at: Instant,
    ): HistoryReplacementActivity =
        transaction {
            val template = requireNotNull(database.activityTemplateDao().getAggregate(id)).toDomain()
            require(template.deletedAt == null)

            fun uuid() =
                java.util.UUID
                    .randomUUID()
                    .toString()
            val snapshot =
                ActivitySnapshotFactory(
                    { ActivitySnapshotId(uuid()) },
                    { ActivitySnapshotFieldId(uuid()) },
                    { ActivitySnapshotCategoryOptionId(uuid()) },
                ).fromTemplate(template, at)
            HistoryReplacementActivity(
                snapshot,
                with(HistoryReadRepository(database)) {
                    snapshot.toHistoryFields(snapshot.materializedDefaults())
                },
            )
        }

    private fun saveDraft(
        id: SequenceExecutionId,
        expected: Instant,
        edit: SequenceTimelineEdit,
        at: Instant,
    ): SequenceHistoryTimingCorrectionResult {
        val dao = database.sequenceExecutionDao()
        val before = requireNotNull(dao.getHistoryAggregate(id.value))
        if (before.execution.updatedAtMs !=
            expected.toEpochMilli()
        ) {
            throw ConcurrentModificationException("Sequence history changed")
        }
        require(at.toEpochMilli() > expected.toEpochMilli())
        require(database.activeSessionDao().get()?.sequenceExecutionId != id)
        val plan = before.execution.planEntryId?.let { requireCoherentPlan(before.execution, it) }
        val graph = HistoryDraftGraph.load(database, before)
        val originalChildren = graph.children.associateBy { it.execution.id }
        val result = graph.apply(edit, at)
        val normalized = result.root.copy(updatedAt = at)
        val oldSnapshots = graph.activities.keys
        for (activity in result.children
            .map { it.snapshot }
            .distinctBy { it.id }
            .filter { it.id !in oldSnapshots }) {
            val template =
                requireNotNull(
                    database.activityTemplateDao().getAggregate(requireNotNull(activity.sourceTemplateId).value),
                ).toDomain()
            if (template.revision != activity.sourceRevision || template.deletedAt != null) {
                throw ConcurrentModificationException("Selected Activity changed")
            }
            val fields = activity.fields.iterator()
            val options = activity.fields.flatMap { it.categoryOptions }.iterator()
            val verified =
                ActivitySnapshotFactory({
                    activity.id
                }, { fields.next().id }, { options.next().id }).fromTemplate(template, activity.createdAt)
            require(activity == verified)
            database.activitySnapshotDao().insertAggregate(verified.toEntityAggregate())
            database.planEntryDao().touchActivitySource(template.id.value, at.toEpochMilli())
        }
        dao.persistEditorDraft(before, normalized.toEntityAggregate())
        val children =
            result.children.map { child ->
                val previous = originalChildren.getValue(child.execution.id).execution
                if (child.execution == previous) return@map previous
                child.execution
                    .copy(
                        updatedAt = at,
                        deletedAt = child.execution.deletedAt?.let { previous.deletedAt ?: at },
                    ).also {
                        if (previous.snapshotId != it.snapshotId) {
                            database.historyFieldDao().detach(it.id.value)
                        }
                        database.activityExecutionDao().replaceLiveActivity(it.toEntityAggregate())
                    }
            }
        result.comments.filter { (key, text) -> graph.comments[key] != text }.forEach { (key, text) ->
            dao.setHistoryComment(SequenceHistoryComment(id.value, key, text))
        }
        synchronizePlan(plan, before.execution, normalized.endedAt, at)
        return SequenceHistoryTimingCorrectionResult(normalized, children)
    }

    fun correctTiming(
        id: SequenceExecutionId,
        correction: SequenceHistoryTimingCorrection,
        correctedAt: Instant,
    ): SequenceHistoryTimingCorrectionResult =
        transaction {
            correction.timeline?.takeIf { it.operations.isNotEmpty() }?.let {
                require(correction == SequenceHistoryTimingCorrection(correction.expectedUpdatedAt, timeline = it))
                return@transaction saveDraft(
                    id,
                    correction.expectedUpdatedAt,
                    it,
                    Instant.ofEpochMilli(correctedAt.toEpochMilli()),
                )
            }
            val beforeEntity =
                requireNotNull(database.sequenceExecutionDao().getHistoryAggregate(id.value)) {
                    "Unknown Sequence history: ${id.value}"
                }
            require(database.activeSessionDao().get()?.sequenceExecutionId != id) {
                "Active Sequence history cannot be corrected"
            }
            val before = beforeEntity.toDomain()
            val expectedUpdatedAt = Instant.ofEpochMilli(correction.expectedUpdatedAt.toEpochMilli())
            if (before.updatedAt != expectedUpdatedAt) {
                throw ConcurrentModificationException("Sequence history changed concurrently")
            }
            val snapshot =
                requireNotNull(database.sequenceSnapshotDao().getAggregate(before.snapshotId.value)) {
                    "Unknown SequenceSnapshot: ${before.snapshotId.value}"
                }.toDomain()
            val childEntities = database.activityExecutionDao().getSequenceChildAggregates(id.value)
            val children = historyChildren(childEntities)
            val plan = before.planEntryId?.let { requireCoherentPlan(beforeEntity.execution, it.value) }
            val result =
                SequenceHistoryTimingCorrectionPolicy.correct(
                    before,
                    snapshot,
                    children,
                    correction,
                    correctedAt,
                )

            database.sequenceExecutionDao().persistHistoricalTimingCorrection(
                beforeEntity,
                result.execution.toEntityAggregate(),
            )
            persistCorrectedChildren(childEntities, result, correction.timeline != null)
            correction.timeline?.let { persistTimelineComments(id, it) }
            synchronizePlan(plan, beforeEntity.execution, result.execution.endedAt, result.execution.updatedAt)
            result
        }

    private fun persistCorrectedChildren(
        children: List<ActivityExecutionAggregateEntity>,
        result: SequenceHistoryTimingCorrectionResult,
        editingTimeline: Boolean,
    ) {
        val dao = database.activityExecutionDao()
        val previousById = children.associateBy { it.execution.id }
        val changed =
            result.children.map { it.toEntityAggregate() }.filter {
                it !=
                    previousById.getValue(it.execution.id)
            }
        val scope = dao.sequenceChildValidationScope(changed)
        changed.forEach { after ->
            val previous = previousById.getValue(after.execution.id)
            if (editingTimeline) {
                dao.correctTimelineChild(previous, after, scope)
            } else {
                dao.correctSequenceChildTiming(previous, after, scope)
            }
        }
    }

    private fun persistTimelineComments(
        id: SequenceExecutionId,
        edit: SequenceTimelineEdit,
    ) {
        edit.rootComment?.let { comment ->
            database.sequenceExecutionDao().setHistoryComment(
                SequenceHistoryComment(id.value, ROOT_COMMENT, comment.trim()),
            )
        }
        edit.stepComments.forEach { (step, comment) ->
            database.sequenceExecutionDao().setHistoryComment(
                SequenceHistoryComment(id.value, stepCommentKey(step.value), comment.trim()),
            )
        }
    }

    fun removeOccurrenceHistory(
        id: SequenceExecutionId,
        command: SequenceHistoryStructuralRemovalCommand,
        removedAt: Instant,
    ): SequenceHistoryStructuralRemovalResult =
        transaction {
            val beforeEntity =
                requireNotNull(database.sequenceExecutionDao().getHistoryAggregate(id.value)) {
                    "Unknown Sequence history: ${id.value}"
                }
            require(database.activeSessionDao().get()?.sequenceExecutionId != id) {
                "Active Sequence history cannot be changed"
            }
            val before = beforeEntity.toDomain()
            val expectedUpdatedAt = Instant.ofEpochMilli(command.expectedUpdatedAt.toEpochMilli())
            if (before.updatedAt != expectedUpdatedAt) {
                throw ConcurrentModificationException("Sequence history changed concurrently")
            }
            val snapshot =
                requireNotNull(database.sequenceSnapshotDao().getAggregate(before.snapshotId.value)) {
                    "Unknown SequenceSnapshot: ${before.snapshotId.value}"
                }.toDomain()
            val childEntities = database.activityExecutionDao().getSequenceChildAggregates(id.value)
            val children = historyChildren(childEntities)
            val plan = before.planEntryId?.let { requireCoherentPlan(beforeEntity.execution, it.value) }
            val result =
                SequenceHistoryStructuralRemovalPolicy.remove(
                    before,
                    snapshot,
                    children,
                    command.copy(expectedUpdatedAt = expectedUpdatedAt),
                    removedAt,
                )

            database.sequenceExecutionDao().persistHistoricalStructuralRemoval(
                beforeEntity,
                result.execution.toEntityAggregate(),
                command.occurrenceId.value,
            )
            persistStructuralChildChanges(childEntities, result.children.map { it.toEntityAggregate() })
            synchronizePlan(plan, beforeEntity.execution, result.execution.endedAt, result.execution.updatedAt)
            result
        }

    private fun persistStructuralChildChanges(
        beforeChildren: List<ActivityExecutionAggregateEntity>,
        afterChildren: List<ActivityExecutionAggregateEntity>,
    ) {
        val beforeById = beforeChildren.associateBy { it.execution.id }
        val changed = afterChildren.filter { beforeById.getValue(it.execution.id) != it }
        val validationScope = database.activityExecutionDao().sequenceChildValidationScope(changed)
        changed.forEach { after ->
            val before = beforeById.getValue(after.execution.id)
            if (before.execution.deletedAtMs == null && after.execution.deletedAtMs != null) {
                database.activityExecutionDao().softDeleteCompletedSequenceChild(before, after, validationScope)
            } else {
                database.activityExecutionDao().correctSequenceChildStructuralTiming(before, after, validationScope)
            }
        }
    }

    private fun historyChildren(rows: List<ActivityExecutionAggregateEntity>): List<SequenceHistoryChildExecution> {
        val snapshots = loadChildSnapshots(rows)
        val supplements = database.historicalFields(rows.map { it.execution.id })
        return rows.map { row ->
            val execution = row.toDomain()
            val snapshot =
                requireNotNull(snapshots[execution.snapshotId]) {
                    "Unknown child ActivitySnapshot: ${execution.snapshotId.value}"
                }
            SequenceHistoryChildExecution(execution, supplements.project(execution, snapshot))
        }
    }

    private fun loadChildSnapshots(children: List<ActivityExecutionAggregateEntity>) =
        children
            .map { it.execution.snapshotId }
            .distinct()
            .chunked(SQLITE_SAFE_BIND_COUNT)
            .flatMap(database.activitySnapshotDao()::getAggregates)
            .map(ActivitySnapshotAggregateEntity::toDomain)
            .associateBy { it.id }

    private fun requireCoherentPlan(
        execution: SequenceExecutionEntity,
        planId: String,
    ): PlanEntry =
        requireNotNull(database.planEntryDao().getById(planId)) { "Unknown Plan: $planId" }
            .toDomain()
            .also { plan ->
                require(
                    plan.kind == PlanTrackableKind.SEQUENCE &&
                        plan.status == PlanEntryStatus.FULFILLED &&
                        plan.fulfilledSequenceExecutionId?.value == execution.id &&
                        plan.sequenceSnapshotId?.value == execution.snapshotId &&
                        plan.fulfilledAt?.toEpochMilli() == execution.endedAtMs,
                ) { "Fulfilled Sequence Plan linkage is incoherent" }
            }

    private fun synchronizePlan(
        plan: PlanEntry?,
        before: SequenceExecutionEntity,
        correctedEnd: Instant?,
        correctedAt: Instant,
    ) {
        if (plan == null || correctedEnd?.toEpochMilli() == before.endedAtMs) return
        val end = requireNotNull(correctedEnd)
        val updatedAtMs = correctedAt.toEpochMilli()
        require(updatedAtMs > plan.updatedAt.toEpochMilli()) { "Plan correction time must advance" }
        if (
            database.planEntryDao().correctFulfilledSequenceHistory(
                plan.id.value,
                requireNotNull(plan.sequenceSnapshotId).value,
                before.id,
                requireNotNull(plan.fulfilledAt).toEpochMilli(),
                plan.updatedAt.toEpochMilli(),
                end.toEpochMilli(),
                updatedAtMs,
            ) != 1
        ) {
            throw ConcurrentModificationException("Fulfilled Sequence Plan changed concurrently")
        }
    }

    private fun <T> transaction(block: () -> T): T = database.runInTransaction(Callable(block))

    companion object {
        fun create(context: Context): SequenceHistoryCommandRepository =
            SequenceHistoryCommandRepository(
                LifeTracingDatabase.builder(context.applicationContext, DATABASE_NAME).build(),
            )

        private const val HISTORY_LIBRARY_PAGE_SIZE = 40
        private const val DATABASE_NAME = "lifetracing.db"
        private const val SQLITE_SAFE_BIND_COUNT = 900
    }
}
