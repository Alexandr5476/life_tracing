package com.alexandr5476.lifetracing.data.persistence

import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrection
import com.alexandr5476.lifetracing.domain.ActivityHistoryItem
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFactory
import com.alexandr5476.lifetracing.domain.HistoryReplacementActivity
import com.alexandr5476.lifetracing.domain.materializedDefaults
import com.alexandr5476.lifetracing.domain.replacePerformedActivity
import java.time.Instant

/** Allocate draft IDs once so field and option references survive edits and repeated steps. No inserts. */
internal fun LifeTracingDatabase.historyCandidate(
    id: String,
    at: Instant,
): HistoryReplacementActivity {
    val template = requireNotNull(activityTemplateDao().getAggregate(id)).toDomain()
    require(template.deletedAt == null)
    val ids = TemplateAuthoringIds.random()
    val snapshot =
        ActivitySnapshotFactory(
            ids.nextActivitySnapshotId,
            ids.nextActivitySnapshotFieldId,
            ids.nextActivitySnapshotCategoryOptionId,
        ).fromTemplate(template, at)
    return HistoryReplacementActivity(
        snapshot,
        with(HistoryReadRepository(this)) { snapshot.toHistoryFields(snapshot.materializedDefaults()) },
    )
}

/** A transient choice never authorizes arbitrary schema, value IDs or a stale library configuration. */
internal fun LifeTracingDatabase.verifiedHistoryCandidate(activity: ActivityConfigSnapshot): ActivityConfigSnapshot {
    check(inTransaction())
    val template = activityTemplateDao().getAggregate(requireNotNull(activity.sourceTemplateId).value)?.toDomain()
    if (template == null || template.revision != activity.sourceRevision || template.deletedAt != null) {
        throw ConcurrentModificationException("Selected Activity changed")
    }
    val fields = activity.fields.iterator()
    val options = activity.fields.flatMap { it.categoryOptions }.iterator()
    val verified =
        ActivitySnapshotFactory({ activity.id }, { fields.next().id }, { options.next().id })
            .fromTemplate(template, activity.createdAt)
    require(activity.copy(name = verified.name) == verified)
    return verified
}

internal fun LifeTracingDatabase.reassignHistory(
    current: ActivityHistoryItem,
    correction: ActivityHistoryCorrection,
    at: Instant,
): ActivityHistoryItem {
    check(inTransaction())
    val before = current.execution
    val selected = requireNotNull(correction.replacement)
    if (current.snapshot.sourceTemplateId != null && selected.sourceTemplateId == current.snapshot.sourceTemplateId) {
        return current
    }
    val verified = verifiedHistoryCandidate(selected)
    val performed = if (previewDao().isGroup(before.id.value)) verified.forGroup() else verified
    val result =
        current.replacePerformedActivity(
            correction.copy(replacement = performed),
            maxOf(at, before.updatedAt.plusMillis(1)),
        )
    val snapshot = result.snapshot
    val plan = before.planEntryId
    if (plan != null) {
        val stored = requireNotNull(PlanRepository.create(this) { before.originalZoneId }.getPlan(plan))
        require(stored.fulfilledActivityExecutionId == before.id && stored.fulfilledAt == before.completedAt)
    }
    activitySnapshotDao().insertAggregate(snapshot.toEntityAggregate())
    if (plan != null) {
        activityExecutionDao().authorizeReplacement(
            PlanActivityReplacement(before.id.value, plan.value, snapshot.id.value),
        )
    }
    historyFieldDao().detach(before.id.value)
    activityExecutionDao().replaceActivityAggregate(result.execution.toEntityAggregate())
    recordReplacementUse(snapshot, at)
    return result
}

/** Older templates can have no organization row. Never mutate the template to create Recent metadata. */
internal fun LifeTracingDatabase.recordReplacementUse(
    snapshot: ActivityConfigSnapshot,
    at: Instant,
) {
    check(inTransaction())
    val source = requireNotNull(snapshot.sourceTemplateId).value
    if (planEntryDao().touchActivitySource(source, at.toEpochMilli()) == 0) {
        activityTemplateDao().insertUserState(ActivityTemplateUserStateEntity(source, null, at.toEpochMilli()))
    }
}
