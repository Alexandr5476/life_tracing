package com.alexandr5476.lifetracing.data.persistence

import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityExecution
import com.alexandr5476.lifetracing.domain.ActivityExecutionDurationCalculator
import com.alexandr5476.lifetracing.domain.ActivityExecutionPause
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityExecutionValidator
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.RuntimeOccurrence
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import com.alexandr5476.lifetracing.domain.SequenceConfigSnapshot
import com.alexandr5476.lifetracing.domain.SequenceExecution
import com.alexandr5476.lifetracing.domain.SequenceExecutionValidator
import com.alexandr5476.lifetracing.domain.SequenceHistoricalTimingGraphValidator
import com.alexandr5476.lifetracing.domain.SequenceHistoryChildExecution
import com.alexandr5476.lifetracing.domain.SequenceHistoryDraftOperation
import com.alexandr5476.lifetracing.domain.SequenceHistoryStructuralRemovalMode
import com.alexandr5476.lifetracing.domain.SequenceHistoryStructuralRemovalPolicy
import com.alexandr5476.lifetracing.domain.SequenceHistoryTimingCorrection
import com.alexandr5476.lifetracing.domain.SequenceHistoryTimingCorrectionPolicy
import com.alexandr5476.lifetracing.domain.SequenceInterval
import com.alexandr5476.lifetracing.domain.SequenceIntervalId
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.domain.SequenceTimelineCalculator
import com.alexandr5476.lifetracing.domain.SequenceTimelineEdit
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.TimelineSpan
import com.alexandr5476.lifetracing.domain.isStepClassification
import com.alexandr5476.lifetracing.domain.materializedDefaults
import com.alexandr5476.lifetracing.domain.sequenceCommentValue
import com.alexandr5476.lifetracing.domain.stepIntervalKind
import com.alexandr5476.lifetracing.domain.uncoveredBy
import java.time.Instant

internal data class HistoryDraftGraph(
    val root: SequenceExecution,
    val snapshot: SequenceConfigSnapshot,
    val children: List<SequenceHistoryChildExecution>,
    val activities: Map<ActivitySnapshotId, ActivityConfigSnapshot>,
    val comments: Map<String, String>,
) {
    fun apply(
        edit: SequenceTimelineEdit,
        at: Instant,
    ): HistoryDraftGraph {
        var graph = this
        var stamp = maxOf(Instant.ofEpochMilli(at.toEpochMilli()), root.updatedAt.plusMillis(1))
        for (op in edit.operations + SequenceHistoryDraftOperation.Edit(edit.copy(operations = emptyList()))) {
            graph =
                when (op) {
                    is SequenceHistoryDraftOperation.Edit -> graph.edit(op.edit, stamp)
                    is SequenceHistoryDraftOperation.Replace -> graph.replace(op, stamp)
                    is SequenceHistoryDraftOperation.Remove -> graph.remove(op, stamp)
                }
            stamp = stamp.plusMillis(1)
        }
        val intervals =
            graph.root.intervals.sortedWith(
                compareBy<SequenceInterval> { it.startedAt }.thenBy { it.id.value },
            )
        return graph.copy(root = graph.root.copy(intervals = intervals))
    }

    private fun withUpdatedExecutions(updated: List<ActivityExecution>): List<SequenceHistoryChildExecution> {
        val byExecution = children.associateBy { it.execution.id }
        return updated.map { byExecution.getValue(it.id).copy(execution = it) }
    }

    private fun edit(
        edit: SequenceTimelineEdit,
        stamp: Instant,
    ): HistoryDraftGraph {
        require(edit.operations.isEmpty())
        val result =
            SequenceHistoryTimingCorrectionPolicy.correct(
                root,
                snapshot,
                children,
                SequenceHistoryTimingCorrection(root.updatedAt, timeline = edit),
                stamp,
            )
        val notes = comments.toMutableMap()
        edit.rootComment?.let { notes[ROOT_COMMENT] = it.sequenceCommentValue() }
        edit.stepComments.forEach { (id, text) -> notes[stepCommentKey(id.value)] = text.sequenceCommentValue() }
        return copy(
            root = result.execution,
            children = withUpdatedExecutions(result.children),
            comments = notes,
        )
    }

    private fun remove(
        op: SequenceHistoryDraftOperation.Remove,
        stamp: Instant,
    ): HistoryDraftGraph {
        val result =
            SequenceHistoryStructuralRemovalPolicy.remove(
                root,
                snapshot,
                children,
                op.command.copy(expectedUpdatedAt = root.updatedAt),
                stamp,
            )
        val target = root.occurrences.single { it.id == op.command.occurrenceId }
        val finalIntervals = result.execution.intervals + op.pauses
        val span = TimelineSpan(requireNotNull(target.enteredAt), requireNotNull(target.completedAt))
        val requiredPauses =
            if (op.command.mode ==
                SequenceHistoryStructuralRemovalMode.LEAVE_GAP
            ) {
                span.uncoveredBy(result.execution.intervals)
            } else {
                emptyList()
            }
        require(op.pauses.all { it.kind == SequenceIntervalKind.EXPLICIT_PAUSE && it.occurrenceId == null })
        require(op.pauses.map { TimelineSpan(it.startedAt, requireNotNull(it.endedAt)) } == requiredPauses) {
            "Replacement pauses must cover exactly the uncovered performed span"
        }
        val durations =
            SequenceTimelineCalculator.calculate(
                result.execution.startedAt,
                requireNotNull(result.execution.endedAt),
                finalIntervals,
            )
        return copy(
            root =
                result.execution.copy(
                    intervals = finalIntervals,
                    activeDuration = durations.active,
                    pauseDuration = durations.pause,
                    wallDuration = durations.wall,
                ),
            children = withUpdatedExecutions(result.children),
        )
    }

    private fun replace(
        op: SequenceHistoryDraftOperation.Replace,
        stamp: Instant,
    ): HistoryDraftGraph {
        val occurrence = root.occurrences.single { it.id == op.occurrenceId }
        require(occurrence.status == RuntimeOccurrenceStatus.COMPLETED && !occurrence.isDeletedFromHistory)
        val activity = op.candidate.snapshot
        val after =
            children.map { child ->
                if (child.execution.sequenceOccurrenceId !=
                    occurrence.id
                ) {
                    child
                } else {
                    SequenceHistoryChildExecution(
                        replacementChild(root, child.execution, occurrence, activity, stamp),
                        activity,
                    )
                }
            }
        val intervals = replacementIntervals(occurrence, activity)
        val times = SequenceTimelineCalculator.calculate(root.startedAt, requireNotNull(root.endedAt), intervals)
        return copy(
            root =
                root.copy(
                    occurrences =
                        root.occurrences.map {
                            if (it.id ==
                                occurrence.id
                            ) {
                                it.copy(activitySnapshotId = activity.id, isHistoryReplacement = true)
                            } else {
                                it
                            }
                        },
                    intervals = intervals,
                    activeDuration = times.active,
                    pauseDuration = times.pause,
                    wallDuration = times.wall,
                    updatedAt = stamp,
                ),
            children = after,
            activities = activities + (activity.id to activity),
            comments =
                comments + (stepCommentKey(occurrence.id.value) to activity.shortComment.orEmpty()),
        )
    }

    private fun replacementIntervals(
        occurrence: RuntimeOccurrence,
        activity: ActivityConfigSnapshot,
    ): List<SequenceInterval> {
        val classified =
            root.intervals.map {
                if (it.occurrenceId == occurrence.id &&
                    it.isStepClassification
                ) {
                    it.copy(kind = stepIntervalKind(activity, snapshot.settings.noLiveTimeAccounting))
                } else {
                    it
                }
            }
        return if (activity.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
            val previous = children.single { it.execution.sequenceOccurrenceId == occurrence.id }.execution
            classified + retainedChildPauses(previous, classified)
        } else {
            classified
        }
    }

    companion object {
        private const val SQLITE_BIND_CHUNK_SIZE = 900

        fun load(
            database: LifeTracingDatabase,
            before: SequenceExecutionAggregateEntity,
        ): HistoryDraftGraph {
            val root = before.toDomain()
            val snapshot = requireNotNull(database.sequenceSnapshotDao().getAggregate(root.snapshotId.value)).toDomain()
            val activities =
                root.occurrences
                    .map { it.activitySnapshotId.value }
                    .distinct()
                    .chunked(SQLITE_BIND_CHUNK_SIZE)
                    .flatMap(
                        database.activitySnapshotDao()::displayAggregates,
                    ).map(ActivitySnapshotAggregateEntity::toDomain)
                    .associateBy {
                        it.id
                    }
            val rows = database.activityExecutionDao().getSequenceChildAggregates(root.id.value)
            val supplements = database.historicalFields(rows.map { it.execution.id })
            val children =
                rows.map { row ->
                    val child = row.toDomain()
                    val original =
                        requireNotNull(activities[child.snapshotId]) {
                            "Child snapshot does not match its occurrence"
                        }
                    SequenceHistoryChildExecution(child, supplements.project(child, original))
                }
            SequenceExecutionValidator.requireValid(root, snapshot)
            children.forEach { ActivityExecutionValidator.requireValid(it.execution, it.snapshot) }
            SequenceHistoricalTimingGraphValidator.requireValid(root, snapshot, children)
            return HistoryDraftGraph(
                root,
                snapshot,
                children,
                activities,
                database.sequenceExecutionDao().historyComments(root.id.value).associate {
                    it.target to
                        it.text
                },
            )
        }
    }
}

private fun retainedChildPauses(
    child: ActivityExecution,
    intervals: List<SequenceInterval>,
): List<SequenceInterval> {
    val explicit = intervals.filter { it.kind == SequenceIntervalKind.EXPLICIT_PAUSE }
    return child.pauses.flatMap { pause ->
        val span = TimelineSpan(pause.startedAt, requireNotNull(pause.endedAt))
        span.uncoveredBy(explicit).map { part ->
            val key = listOf(child.id.value, pause.id.value, part.start, part.end).joinToString(":")
            val id =
                SequenceIntervalId(
                    java.util.UUID
                        .nameUUIDFromBytes(key.toByteArray())
                        .toString(),
                )
            SequenceInterval(id, SequenceIntervalKind.EXPLICIT_PAUSE, part.start, part.end, null, pause.comment)
        }
    }
}

private fun replacementChild(
    root: SequenceExecution,
    child: ActivityExecution,
    occurrence: RuntimeOccurrence,
    snapshot: ActivityConfigSnapshot,
    at: Instant,
): ActivityExecution {
    val start = requireNotNull(occurrence.enteredAt)
    val end = requireNotNull(occurrence.completedAt)
    val timed = snapshot.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING
    val pauses =
        when {
            !timed -> emptyList()
            child.startedAt != null -> child.pauses
            else -> {
                val retained = root.intervals.filter { it.occurrenceId == occurrence.id && it.isStepClassification }
                TimelineSpan(start, end).uncoveredBy(retained).map { gap ->
                    val key = listOf(child.id.value, snapshot.id.value, gap.start, gap.end).joinToString(":")
                    val pauseId =
                        java.util.UUID
                            .nameUUIDFromBytes(key.toByteArray())
                            .toString()
                    ActivityExecutionPause(ActivityExecutionPauseId(pauseId), gap.start, gap.end)
                }
            }
        }
    val event = if (timed) start else end
    return child.copy(
        snapshotId = snapshot.id,
        statisticsSeriesId = snapshot.statisticsSeriesId,
        startedAt = start.takeIf { timed },
        activeDuration = if (timed) ActivityExecutionDurationCalculator.calculate(start, end, pauses) else null,
        originalUtcOffsetMinutes = event.atZone(child.originalZoneId).offset.totalSeconds / SECONDS_PER_MINUTE,
        primaryLocalDate = event.atZone(child.originalZoneId).toLocalDate(),
        updatedAt = at,
        pauses = pauses,
        values = snapshot.materializedDefaults(),
    )
}

private const val SECONDS_PER_MINUTE = 60
