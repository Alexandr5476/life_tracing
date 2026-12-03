package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import com.alexandr5476.lifetracing.domain.ActiveSessionKind
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.CompletedActivityGroup
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryQuery
import com.alexandr5476.lifetracing.domain.CompletedHistoryRoot
import com.alexandr5476.lifetracing.domain.HistoryDateRange
import com.alexandr5476.lifetracing.domain.RuntimeDeadline
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineKind
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.cursor
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.Callable

class PreviewRepository internal constructor(
    private val db: LifeTracingDatabase,
) {
    private val dao = db.previewDao()
    private val live = LiveSessionRepository.create(db)
    private val commands = ActivityCommandRepository.create(db)

    fun measurementEnabled(): Boolean = dao.continuous() != null

    fun setMeasurement(
        enabled: Boolean,
        at: Instant,
        title: String,
        zone: ZoneId,
    ) = db.runInTransaction {
        if (enabled == measurementEnabled()) return@runInTransaction
        if (enabled) {
            dao.set(
                ContinuousState(
                    idleSince =
                        at.toEpochMilli().takeIf {
                            db.activeSessionDao().get() == null
                        },
                    automaticId = null,
                ),
            )
        } else {
            reconcileMeasurement(at, title, zone)
            val automatic = dao.continuous()?.automaticId
            if (automatic != null &&
                db
                    .activeSessionDao()
                    .get()
                    ?.activityExecutionId
                    ?.value == automatic
            ) {
                live.completeActiveActivity(at)
            }
            dao.disable()
        }
    }

    fun measurementDeadline(): RuntimeDeadline? =
        db.runInTransaction(
            Callable {
                val state = dao.continuous() ?: return@Callable null
                val automatic = state.automaticId
                if (automatic != null) {
                    val start = db.activityExecutionDao().getById(automatic)?.startedAtMs ?: return@Callable null
                    RuntimeDeadline(
                        Instant.ofEpochMilli(start).plus(MAXIMUM),
                        RuntimeDeadlineKind.CONTINUOUS_LIMIT,
                        ActiveSessionKind.ACTIVITY,
                        automatic,
                    )
                } else {
                    state.idleSince?.let {
                        RuntimeDeadline(
                            Instant.ofEpochMilli(it).plus(GRACE),
                            RuntimeDeadlineKind.CONTINUOUS_IDLE,
                            ActiveSessionKind.ACTIVITY,
                            it.toString(),
                        )
                    }
                }
            },
        )

    fun reconcileMeasurement(
        at: Instant,
        title: String,
        zone: ZoneId,
    ) = db.runInTransaction {
        val due = measurementDeadline() ?: return@runInTransaction
        if (at < due.at) return@runInTransaction
        if (due.kind == RuntimeDeadlineKind.CONTINUOUS_IDLE) {
            if (db.activeSessionDao().get() != null) return@runInTransaction
            val start = due.at.minus(GRACE)
            val source =
                ActivityEntrySource.OneOff(
                    ActivitySnapshotDraft(title, null, TimeTrackingMode.STOPWATCH, null),
                )
            val result = commands.startLive(source, start, start, zone)
            dao.set(ContinuousState(idleSince = null, automaticId = result.id.value))
            if (at < start.plus(MAXIMUM)) return@runInTransaction
            live.completeActiveActivity(start.plus(MAXIMUM))
        } else {
            if (db
                    .activeSessionDao()
                    .get()
                    ?.activityExecutionId
                    ?.value != due.executionId
            ) {
                return@runInTransaction
            }
            live.completeActiveActivity(due.at)
        }
        dao.disable()
    }

    fun sequenceNote(
        id: SequenceExecutionId,
        text: String,
    ) = db.runInTransaction {
        require(db.activeSessionDao().get()?.sequenceExecutionId == id)
        db.sequenceExecutionDao().setHistoryComment(SequenceHistoryComment(id.value, ROOT_COMMENT, text.trim()))
    }

    fun group(
        name: String,
        ids: List<ActivityExecutionId>,
        day: LocalDate,
    ) = db.runInTransaction {
        require(name.isNotBlank() && ids.size >= 2 && ids.distinct().size == ids.size)
        val history = HistoryReadRepository(db)
        val first = requireNotNull(history.getActivityDetail(ids.first())).root
        require(first.primaryLocalDate == day)
        var cursor = first.cursor()
        for (chunk in ids.drop(1).chunked(HistoryReadRepository.MAXIMUM_RESULT_LIMIT)) {
            val next =
                history.getCompletedRootsLocked(
                    CompletedHistoryQuery(HistoryDateRange(day, day), chunk.size, cursor),
                )
            require(next.map { (it as? CompletedActivityHistoryRoot)?.executionId } == chunk)
            cursor = next.last().cursor()
        }
        val membership = ids.map { it.value }.chunked(GROUP_QUERY_BATCH).flatMap { dao.groups(day.toString(), it) }
        if (membership.isNotEmpty()) {
            val valid = dao.validGroupSizes(day)
            membership.map { it.groupId }.distinct().forEach {
                require(it !in valid) { "Activity already belongs to a group" }
                dao.removeGroup(it)
            }
        }
        val groupId = UUID.randomUUID().toString()
        dao.insert(HistoryGroupEntity(groupId, name.trim()))
        dao.attach(ids.map { HistoryGroupMember(it.value, groupId) })
    }

    companion object {
        private val GRACE = Duration.ofMinutes(1)
        internal val MAXIMUM = Duration.ofHours(5)

        fun create(context: Context): PreviewRepository =
            PreviewRepository(LifeTracingDatabase.builder(context.applicationContext, "lifetracing.db").build())
    }
}

internal fun LifeTracingDatabase.withHistoryGroups(
    roots: List<CompletedHistoryRoot>,
    day: LocalDate,
): List<CompletedHistoryRoot> {
    val ids = roots.filterIsInstance<CompletedActivityHistoryRoot>().map { it.executionId.value }
    val memberships =
        ids
            .chunked(GROUP_QUERY_BATCH)
            .flatMap {
                previewDao().groups(day.toString(), it)
            }.associateBy { it.executionId }
    if (memberships.isEmpty()) return roots
    val valid = previewDao().validGroupSizes(day)
    return roots.map { root ->
        val member = (root as? CompletedActivityHistoryRoot)?.let { memberships[it.executionId.value] }
        if (root is CompletedActivityHistoryRoot && member != null && member.groupId in valid) {
            root.copy(
                group =
                    CompletedActivityGroup(
                        member.groupId,
                        member.name,
                        Instant.ofEpochMilli(member.firstMs),
                        Instant.ofEpochMilli(member.lastMs),
                        valid.getValue(member.groupId),
                    ),
            )
        } else {
            root
        }
    }
}

private const val GROUP_QUERY_BATCH = 800

private fun PreviewDao.validGroupSizes(day: LocalDate): Map<String, Int> {
    val ranks =
        groupOrder(
            day.toString(),
        ).withIndex().filter { it.value.isNotEmpty() }.groupBy({ it.value }, { it.index })
    return ranks
        .mapNotNull { (id, positions) ->
            val size = positions.size
            if (size >= 2 &&
                positions.last() - positions.first() + 1 == size &&
                groupSize(id) == size
            ) {
                id to size
            } else {
                null
            }
        }.toMap()
}
