package com.alexandr5476.lifetracing.data.persistence

import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFactory
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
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

    fun choices(
        query: String,
        offset: Int,
    ) = catalog.replacementChoices(query, offset)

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
        val template =
            draft.creation?.let { authoring.createActivityTemplate(it, createdAt = now) }
                ?: requireNotNull(authoring.getActivityTemplate(requireNotNull(draft.snapshot.sourceTemplateId))).also {
                    require(
                        it.deletedAt == null &&
                            it.revision == draft.snapshot.sourceRevision &&
                            it.name == draft.snapshot.name,
                    ) {
                        "Group activity has changed"
                    }
                }
        val frozen = factory.fromTemplate(template, now).copy(shortComment = draft.comment?.trim()?.ifEmpty { null })
        // A group's elapsed span exists even if its reusable Activity normally records instant completions.
        return if (frozen.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
            frozen.copy(timeTrackingMode = TimeTrackingMode.STOPWATCH, locallyModified = true)
        } else {
            frozen
        }
    }
}
