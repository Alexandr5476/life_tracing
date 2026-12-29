package com.alexandr5476.lifetracing.history

import android.content.Context
import com.alexandr5476.lifetracing.data.persistence.HistoryReadRepository
import com.alexandr5476.lifetracing.data.persistence.LiveSessionRepository
import com.alexandr5476.lifetracing.data.persistence.PlanReadRepository
import com.alexandr5476.lifetracing.data.persistence.PlanRepository
import com.alexandr5476.lifetracing.data.persistence.TemplateAuthoringRepository
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.PlanEntry
import com.alexandr5476.lifetracing.domain.PlanSchedule
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceNodeDraft
import com.alexandr5476.lifetracing.domain.SequenceRepeatBlockDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplate
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import org.junit.Assert.assertEquals
import java.time.Instant
import java.time.ZoneId

internal class MeasuredRepeatFixture(
    val id: SequenceExecutionId,
    val activity: ActivityTemplate,
    val boundary: Instant,
    private val plans: PlanRepository,
    private val fulfilled: PlanEntry,
    private val history: HistoryReadRepository,
) {
    fun read() = requireNotNull(history.getSequenceDetail(id))

    fun assertPlanUnchanged() = assertEquals(fulfilled, plans.getPlan(fulfilled.id))
}

internal fun createMeasuredRepeat(context: Context): MeasuredRepeatFixture {
    val start = Instant.parse("2025-10-26T00:59:40.123Z")
    val zone = ZoneId.of("Europe/Berlin")
    val (activity, sequence) = repeatWithMeasurement(context, start)
    val plans = PlanRepository.create(context)
    val plan =
        plans.createSequencePlanFromTemplate(
            sequence.id,
            PlanSchedule.FloatingDay(start.atZone(zone).toLocalDate()),
            start.minusSeconds(1),
        )
    val live = LiveSessionRepository.create(context)
    val first =
        live.startSequenceFromPlan(
            PlanReadRepository.create(context).getFocusedAction(plan.id).identity,
            start,
            start,
            zone,
        )
    val id = first.execution.id
    val boundary = start.plusMillis(20_204)
    val second = live.completeCurrentSequenceStep(requireNotNull(first.execution.currentOccurrenceId), boundary)
    live.pauseActiveSequence(id, boundary.plusSeconds(4))
    live.resumeActiveSequence(id, boundary.plusSeconds(9))
    live.completeCurrentSequenceStep(requireNotNull(second.execution.currentOccurrenceId), boundary.plusSeconds(14))

    val fulfilled = requireNotNull(plans.getPlan(plan.id))
    assertEquals(id, fulfilled.fulfilledSequenceExecutionId)
    return MeasuredRepeatFixture(id, activity, boundary, plans, fulfilled, HistoryReadRepository.create(context))
}

private fun repeatWithMeasurement(
    context: Context,
    start: Instant,
): Pair<ActivityTemplate, SequenceTemplate> {
    val authoring = TemplateAuthoringRepository.create(context)
    val suffix = System.nanoTime()
    val number = ActivityFieldDraft(DraftIdentity.New("count"), 0, "Count", CustomFieldType.NUMBER, null, 0, 2_000)
    val activity =
        authoring.createActivityTemplate(
            ActivityTemplateDraft("Walk $suffix", null, TimeTrackingMode.STOPWATCH, null, fields = listOf(number)),
            createdAt = start.minusSeconds(3),
        )
    val child = ActivityStepDraft(DraftIdentity.New("walk"), 0, StepActivityDraft.FromTemplate(activity.id))
    val repeat =
        SequenceNodeDraft.Repeat(
            SequenceRepeatBlockDraft(DraftIdentity.New("repeat"), 0, 2, listOf(child)),
        )
    return activity to
        authoring.createSequenceTemplate(
            SequenceTemplateDraft("Round trip $suffix", null, nodes = listOf(repeat)),
            createdAt = start.minusSeconds(2),
        )
}
