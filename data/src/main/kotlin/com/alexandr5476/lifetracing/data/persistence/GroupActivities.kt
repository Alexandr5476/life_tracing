package com.alexandr5476.lifetracing.data.persistence

import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFactory
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.CatalogRequest
import com.alexandr5476.lifetracing.domain.GroupActivityDraft
import com.alexandr5476.lifetracing.domain.TemplateAuthoringDraftValidator
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.toOneOffDraft
import java.time.Instant

/** The picker only prepares transient drafts. Freeze runs in the transaction inserting members and execution. */
class GroupActivities internal constructor(
    private val db: LifeTracingDatabase,
) {
    private val catalog = SequenceHistoryCommandRepository(db)
    private val ids = TemplateAuthoringIds.random()
    private val factory =
        ActivitySnapshotFactory(
            ids.nextActivitySnapshotId,
            ids.nextActivitySnapshotFieldId,
            ids.nextActivitySnapshotCategoryOptionId,
        )

    fun choices(request: CatalogRequest): CatalogPage = db.templateCatalog(request)

    fun prepare(id: ActivityTemplateId): GroupActivityDraft =
        GroupActivityDraft(catalog.prepareReplacement(id.value, Instant.now()).snapshot)

    fun prepare(newTemplate: ActivityTemplateDraft): GroupActivityDraft {
        TemplateAuthoringDraftValidator.requireValid(newTemplate)
        return GroupActivityDraft(factory.fromOneOff(newTemplate.toOneOffDraft(), Instant.now()).snapshot, newTemplate)
    }

    internal fun freeze(
        draft: GroupActivityDraft,
        now: Instant,
    ): ActivityConfigSnapshot {
        check(db.inTransaction())
        val authoring = TemplateAuthoringRepository(db, ids)
        val creating = draft.creation
        val snapshot =
            when {
                creating == null -> {
                    val id = requireNotNull(draft.snapshot.sourceTemplateId)
                    val template = requireNotNull(authoring.getActivityTemplate(id))
                    require(
                        template.deletedAt == null &&
                            template.revision == draft.snapshot.sourceRevision &&
                            template.name == draft.snapshot.name,
                    ) { "Group activity has changed" }
                    factory.fromTemplate(template, now)
                }
                draft.saveToLibrary ->
                    factory.fromTemplate(authoring.createActivityTemplate(creating, createdAt = now), now)
                else -> factory.fromOneOff(creating.toOneOffDraft(), now).snapshot
            }
        return snapshot.copy(shortComment = draft.comment?.trim()?.ifEmpty { null }).forGroup()
    }
}

/** A group has its own measured span even when the source normally records instant completions. */
internal fun ActivityConfigSnapshot.forGroup(): ActivityConfigSnapshot =
    if (timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
        copy(timeTrackingMode = TimeTrackingMode.STOPWATCH, locallyModified = true)
    } else {
        this
    }
