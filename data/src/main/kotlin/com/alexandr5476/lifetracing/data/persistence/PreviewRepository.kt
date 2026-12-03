package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import com.alexandr5476.lifetracing.domain.ActiveSessionKind
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityExecutionFactory
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityHistoryCorrection
import com.alexandr5476.lifetracing.domain.ActivityHistoryItem
import com.alexandr5476.lifetracing.domain.ActivityHistoryTimeCorrection
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFactory
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CompletedActivityGroup
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryQuery
import com.alexandr5476.lifetracing.domain.CompletedHistoryRoot
import com.alexandr5476.lifetracing.domain.HistoryDateRange
import com.alexandr5476.lifetracing.domain.ReusableActivityCatalogItem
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
        occurrence: com.alexandr5476.lifetracing.domain.SequenceOccurrenceId? = null,
    ) = db.runInTransaction {
        require(db.activeSessionDao().get()?.sequenceExecutionId == id)
        if (occurrence !=
            null
        ) {
            require(
                db.sequenceExecutionDao().getAggregate(id.value)?.occurrences?.any {
                    it.id == occurrence.value &&
                        !it.isDeletedFromHistory
                } ==
                    true,
            )
        }
        db.sequenceExecutionDao().setHistoryComment(
            SequenceHistoryComment(
                id.value,
                occurrence?.let { stepCommentKey(it.value) } ?: ROOT_COMMENT,
                text.trim(),
            ),
        )
    }

    fun group(
        name: String,
        ids: List<ActivityExecutionId>,
        day: LocalDate,
        templateId: ActivityTemplateId? = null,
    ): ActivityExecutionId =
        db.runInTransaction(
            Callable {
                val members = contiguousMembers(ids, day)
                val membership = db.groupMembership(ids.map { it.value })
                require(membership.values.all { it.size < MAX_GROUP_DEPTH }) { "Groups are limited to three levels" }
                membership.values.flatten().groupingBy { it }.eachCount().forEach { (group, count) ->
                    require(count == ids.size || count == group.memberCount) { "Group boundaries cannot cross" }
                    require(count != ids.size || count != group.memberCount) { "These activities are already grouped" }
                }

                val now = Instant.now()
                val factoryIds = TemplateAuthoringIds.random()
                val authoring = TemplateAuthoringRepository(db, factoryIds)
                val template =
                    if (templateId != null) {
                        requireNotNull(authoring.getActivityTemplate(templateId)).also { require(it.deletedAt == null) }
                    } else {
                        require(name.isNotBlank())
                        authoring.createActivityTemplate(
                            ActivityTemplateDraft(name.trim(), null, TimeTrackingMode.STOPWATCH, null),
                            createdAt = now,
                        )
                    }
                val frozen =
                    ActivitySnapshotFactory(
                        factoryIds.nextActivitySnapshotId,
                        factoryIds.nextActivitySnapshotFieldId,
                        factoryIds.nextActivitySnapshotCategoryOptionId,
                    ).fromTemplate(template, now)
                // A group's elapsed span exists even when its reusable Activity normally records instant completions.
                val snapshot =
                    if (frozen.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
                        frozen.copy(timeTrackingMode = TimeTrackingMode.STOPWATCH, locallyModified = true)
                    } else {
                        frozen
                    }
                val earliest = members.minBy { it.startedAt ?: it.completedAt }
                val execution =
                    ActivityExecutionFactory { ActivityExecutionId(UUID.randomUUID().toString()) }.createManualTimed(
                        snapshot,
                        earliest.startedAt ?: earliest.completedAt,
                        members.maxOf { it.completedAt },
                        now,
                        earliest.originalZoneId,
                    )
                val leaves = ids.map { it.value }
                leaves.chunked(GROUP_QUERY_BATCH).forEach { dao.detachInvalidGroups(it) }
                // Register the group before its execution so the insertion keeps existing groups contiguous.
                if (!dao.hasGroups()) installHistoryGroupTriggers(db.openHelper.writableDatabase)
                dao.insert(HistoryGroupEntity(execution.id.value, snapshot.name))
                dao.attach(leaves.map { HistoryGroupMember(it, execution.id.value) })
                db.activitySnapshotDao().insertAggregate(snapshot.toEntityAggregate())
                db.activityExecutionDao().insertAggregate(execution.toEntityAggregate())
                check(db.libraryDao().touchActivity(template.id.value, now.toEpochMilli()) == 1)
                execution.id
            },
        )

    private fun contiguousMembers(
        ids: List<ActivityExecutionId>,
        day: LocalDate,
    ): List<CompletedActivityHistoryRoot> {
        require(ids.size >= 2 && ids.distinct().size == ids.size)
        val history = HistoryReadRepository(db)
        val first = requireNotNull(history.getActivityDetail(ids.first())).root
        require(first.primaryLocalDate == day && !dao.isGroup(first.executionId.value))
        val members = mutableListOf(first)
        for (chunk in ids.drop(1).chunked(HistoryReadRepository.MAXIMUM_RESULT_LIMIT)) {
            val next =
                history.getCompletedRootsLocked(
                    CompletedHistoryQuery(HistoryDateRange(day, day), chunk.size, members.last().cursor()),
                )
            require(next.map { (it as? CompletedActivityHistoryRoot)?.executionId } == chunk)
            members.addAll(next.filterIsInstance<CompletedActivityHistoryRoot>())
        }
        return members
    }

    fun groupTemplates(after: ReusableActivityCatalogItem? = null): List<ReusableActivityCatalogItem> =
        LibraryRepository.create(db).getReusableActivityCatalog(GROUP_PICKER_PAGE, after)

    fun groupDetails(id: ActivityExecutionId): ActivityHistoryItem? =
        commands.getHistory(id)?.takeIf { dao.isGroup(id.value) && it.execution.deletedAt == null }

    fun saveGroupDetails(
        item: ActivityHistoryItem,
        comment: String?,
        values: List<ActivityExecutionFieldValue>,
    ) = db.runInTransaction {
        val execution = item.execution
        val latest = requireNotNull(groupDetails(execution.id)).execution
        require(
            latest.startedAt == execution.startedAt &&
                latest.completedAt == execution.completedAt &&
                latest.originalZoneId == execution.originalZoneId,
        )
        commands.correctHistory(
            execution.id,
            ActivityHistoryCorrection(
                execution.updatedAt,
                ActivityHistoryTimeCorrection.Timed(
                    requireNotNull(execution.startedAt),
                    requireNotNull(execution.completedAt),
                ),
                execution.originalZoneId,
                values,
                comment?.trim()?.ifEmpty { null },
            ),
            maxOf(Instant.now(), execution.updatedAt.plusMillis(1)),
        )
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
    val ids =
        roots
            .filterIsInstance<CompletedActivityHistoryRoot>()
            .filter {
                it.primaryLocalDate == day
            }.map { it.executionId.value }
    val membership = groupMembership(ids)
    if (membership.isEmpty()) return roots
    return roots.map { root ->
        val path = (root as? CompletedActivityHistoryRoot)?.let { membership[it.executionId.value] }
        if (root is CompletedActivityHistoryRoot && !path.isNullOrEmpty()) {
            root.copy(group = path.first(), nestedGroups = path.drop(1))
        } else {
            root
        }
    }
}

private fun LifeTracingDatabase.groupMembership(ids: List<String>): Map<String, List<CompletedActivityGroup>> =
    ids
        .chunked(GROUP_QUERY_BATCH)
        .flatMap { previewDao().groups(it) }
        .groupBy({ it.executionId }) {
            CompletedActivityGroup(
                it.groupId,
                it.name,
                Instant.ofEpochMilli(it.firstMs),
                Instant.ofEpochMilli(it.lastMs),
                it.memberCount,
            )
        }.mapValues { (_, path) -> path.sortedByDescending { it.memberCount } }

private const val GROUP_QUERY_BATCH = 800
private const val GROUP_PICKER_PAGE = 30
private const val MAX_GROUP_DEPTH = 3
