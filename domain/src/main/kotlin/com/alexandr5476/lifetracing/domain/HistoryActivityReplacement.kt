package com.alexandr5476.lifetracing.domain

import java.time.Instant

/** No duration and a measured duration of zero are different facts. */
fun TimeTrackingMode.canReplaceInHistory(candidate: TimeTrackingMode): Boolean =
    (this == TimeTrackingMode.NO_LIVE_TRACKING) == (candidate == TimeTrackingMode.NO_LIVE_TRACKING)

/** Only the explicit replacement command changes the schema and Series of a standalone fact. */
fun ActivityHistoryItem.replacePerformedActivity(
    correction: ActivityHistoryCorrection,
    changedAt: Instant,
): ActivityHistoryItem {
    require(execution.context == ActivityExecutionContext.STANDALONE)
    require(execution.status == ActivityExecutionStatus.COMPLETED && execution.deletedAt == null)
    if (execution.updatedAt != correction.expectedUpdatedAt) throw ConcurrentModificationException("History changed")
    val selected = requireNotNull(correction.replacement)
    val source = requireNotNull(selected.sourceTemplateId)
    if (snapshot.sourceTemplateId == source) return this
    require(snapshot.timeTrackingMode.canReplaceInHistory(selected.timeTrackingMode))
    require(selected.id != execution.snapshotId && selected.sourceRevision != null)
    val target = selected.copy(shortComment = correction.shortComment)
    val stamp = Instant.ofEpochMilli(changedAt.toEpochMilli())
    require(stamp > execution.updatedAt)
    val reassigned =
        execution.copy(
            snapshotId = target.id,
            statisticsSeriesId = requireNotNull(target.statisticsSeriesId),
            values = correction.values.sortedBy { it.snapshotFieldId.value },
        )
    val result =
        if (execution.planEntryId == null) {
            ActivityHistoryCorrectionPolicy.correct(reassigned, target, correction.copy(replacement = null), stamp)
        } else {
            require(ActivityHistoryCorrectionPolicy.sameTime(execution, correction))
            reassigned.withRecordedPauses(correction).copy(updatedAt = stamp).also {
                ActivityExecutionValidator.requireValid(it, target)
            }
        }
    return ActivityHistoryItem(result, target)
}
