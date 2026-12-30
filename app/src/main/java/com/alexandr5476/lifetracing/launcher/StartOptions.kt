@file:Suppress("ReturnCount", "CyclomaticComplexMethod", "ComplexCondition", "MaxLineLength")

package com.alexandr5476.lifetracing.launcher

import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityEntryValueOverride
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.history.HistoricalLocalDateTime
import com.alexandr5476.lifetracing.history.ManualEntryFieldDraft
import com.alexandr5476.lifetracing.history.TemplateEntryValueIssue
import com.alexandr5476.lifetracing.history.TemplateEntryValues
import com.alexandr5476.lifetracing.history.initialEntryValues
import com.alexandr5476.lifetracing.history.proposeEntryValues
import com.alexandr5476.lifetracing.history.toHistoricalLocalDateTime
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

enum class StartOptionsIssue {
    INVALID_START,
    INVALID_ELAPSED,
    INVALID_END,
    NONEXISTENT_START,
    NONEXISTENT_END,
    AMBIGUOUS_START,
    AMBIGUOUS_END,
    FUTURE_START,
    FUTURE_END,
    REVERSED_INTERVAL,
    INVALID_NUMBER,
    INVALID_CATEGORY,
    EXPIRED_FINISH,
    STALE_TEMPLATE,
    ZONE_CHANGED,
    READ_FAILURE,
    SAVE_FAILURE,
}

data class StartOptionsDraft(
    val template: ActivityTemplate,
    val zoneId: ZoneId,
    val startedText: String,
    val completedText: String,
    val startedOffset: ZoneOffset? = null,
    val completedOffset: ZoneOffset? = null,
    val startedOffsets: List<ZoneOffset> = emptyList(),
    val completedOffsets: List<ZoneOffset> = emptyList(),
    val values: Map<ActivityTemplateFieldId, ManualEntryFieldDraft>,
    val issue: StartOptionsIssue? = null,
    val overlap: StartOptionsProposal? = null,
    val draftVersion: Long = 0,
    val stale: Boolean = false,
    val comment: String = template.shortComment.orEmpty(),
    val issueFieldId: ActivityTemplateFieldId? = null,
)

data class StartOptionsProposal(
    val source: ActivityEntrySource.Template,
    val expectedRevision: Long,
    val startedAt: Instant?,
    val completedAt: Instant?,
    val commandAt: Instant,
    val zoneId: ZoneId,
    val values: List<ActivityEntryValueOverride>,
    val draftVersion: Long,
    val comment: String? = null,
) {
    val isLive: Boolean get() = startedAt != null && completedAt == null
    val interval: Pair<Instant, Instant>? get() = startedAt?.let { it to (completedAt ?: commandAt) }

    fun approves(other: StartOptionsProposal): Boolean =
        source == other.source &&
            expectedRevision == other.expectedRevision &&
            zoneId == other.zoneId &&
            startedAt == other.startedAt &&
            completedAt == other.completedAt &&
            draftVersion == other.draftVersion
}

internal sealed interface StartOptionsValidation {
    data class Valid(
        val proposal: StartOptionsProposal,
    ) : StartOptionsValidation

    data class Invalid(
        val issue: StartOptionsIssue,
        val offsets: List<ZoneOffset> = emptyList(),
        val fieldId: ActivityTemplateFieldId? = null,
    ) : StartOptionsValidation
}

/** Capture once at Room's millisecond precision. Display rounding belongs to the input control. */
internal fun Instant.optionTime(zone: ZoneId) = Instant.ofEpochMilli(toEpochMilli()).toHistoricalLocalDateTime(zone)

internal fun ActivityTemplate.initialStartOptions(
    now: Instant,
    zone: ZoneId,
): StartOptionsDraft {
    val times = timeTrackingMode.initialLaunchTimes(now, zone)
    val completion = requireNotNull(times.end)
    return StartOptionsDraft(
        template = this,
        zoneId = zone,
        startedText = times.start?.text.orEmpty(),
        completedText = completion.text,
        startedOffset = times.start?.selectedOffset,
        completedOffset = completion.selectedOffset,
        startedOffsets = times.start?.validOffsets.orEmpty(),
        completedOffsets = completion.validOffsets,
        values = initialEntryValues(),
    )
}

internal fun StartOptionsDraft.launchTimes() =
    LaunchTimes(
        zoneId,
        HistoricalLocalDateTime(startedText, startedOffset, startedOffsets)
            .takeUnless { template.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING },
        HistoricalLocalDateTime(completedText, completedOffset, completedOffsets),
        issue,
    )

internal fun StartOptionsDraft.withStart(text: String): StartOptionsDraft =
    if (text == startedText) {
        this
    } else {
        copy(startedText = text, startedOffset = null, startedOffsets = candidateOffsets(text, zoneId))
    }

internal fun StartOptionsDraft.withEnd(text: String): StartOptionsDraft =
    if (text == completedText) {
        this
    } else {
        copy(completedText = text, completedOffset = null, completedOffsets = candidateOffsets(text, zoneId))
    }

internal fun StartOptionsDraft.reviewIssue(
    invalid: StartOptionsValidation.Invalid,
    currentZone: () -> ZoneId,
): StartOptionsDraft {
    val marked = copy(issue = invalid.issue, issueFieldId = invalid.fieldId)
    return when (invalid.issue) {
        StartOptionsIssue.ZONE_CHANGED ->
            marked.copy(
                zoneId = currentZone(),
                startedOffset = null,
                completedOffset = null,
                startedOffsets = emptyList(),
                completedOffsets = emptyList(),
                overlap = null,
                draftVersion = draftVersion + 1,
            )
        StartOptionsIssue.STALE_TEMPLATE -> marked.copy(stale = true)
        StartOptionsIssue.AMBIGUOUS_START -> marked.copy(startedOffsets = invalid.offsets)
        StartOptionsIssue.AMBIGUOUS_END -> marked.copy(completedOffsets = invalid.offsets)
        else -> marked
    }
}

internal fun StartOptionsDraft.validate(
    commandAt: Instant,
    zone: ZoneId,
): StartOptionsValidation {
    if (zoneId != zone) return StartOptionsValidation.Invalid(StartOptionsIssue.ZONE_CHANGED)

    val (startedAt, completedAt) =
        when (val times = launchTimes().resolve(commandAt, allowImmediateStart = false)) {
            is LaunchTimeResult.Valid -> times
            is LaunchTimeResult.Invalid -> return StartOptionsValidation.Invalid(times.issue, times.offsets)
        }
    val overrides =
        when (val proposed = template.proposeEntryValues(values)) {
            is TemplateEntryValues.Valid -> proposed.values
            is TemplateEntryValues.Invalid -> return StartOptionsValidation.Invalid(
                when (proposed.issue) {
                    TemplateEntryValueIssue.MISSING_DRAFT -> StartOptionsIssue.STALE_TEMPLATE
                    TemplateEntryValueIssue.INVALID_NUMBER -> StartOptionsIssue.INVALID_NUMBER
                    TemplateEntryValueIssue.INVALID_CATEGORY -> StartOptionsIssue.INVALID_CATEGORY
                },
                fieldId = proposed.fieldId.takeUnless { proposed.issue == TemplateEntryValueIssue.MISSING_DRAFT },
            )
        }
    return StartOptionsValidation.Valid(
        StartOptionsProposal(
            ActivityEntrySource.Template(template.id),
            template.revision,
            startedAt,
            completedAt,
            commandAt,
            zone,
            overrides,
            draftVersion,
            comment,
        ),
    )
}
