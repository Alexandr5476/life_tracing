package com.alexandr5476.lifetracing.history

import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryDetail
import com.alexandr5476.lifetracing.domain.ActivityHistoryField
import com.alexandr5476.lifetracing.domain.HistoryReplacementActivity
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.launcher.parseLauncherNumber
import java.time.Instant

internal fun ActivityHistoryCorrectionDraft.fields(detail: ActivityHistoryDetail) = replacement?.fields ?: detail.fields

/** Re-choosing either the current draft or the original source must not re-apply newer defaults. */
internal fun ActivityHistoryCorrectionDraft.withActivity(
    detail: ActivityHistoryDetail,
    candidate: HistoryReplacementActivity,
): ActivityHistoryCorrectionDraft {
    val source = candidate.snapshot.sourceTemplateId ?: return this
    return when {
        source == (replacement?.snapshot?.sourceTemplateId ?: detail.sourceTemplateId) -> this
        source == detail.sourceTemplateId ->
            copy(
                replacement = null,
                values = requireNotNull(priorValues),
                priorValues = null,
            )
        !detail.canReplaceWith(candidate.snapshot.timeTrackingMode) -> this
        else ->
            copy(
                replacement = candidate,
                priorValues = priorValues ?: values,
                values = candidate.fields.associate { it.id to it.actualDraft() },
            )
    }
}

internal val ActivityHistoryMutationState.unsavedChanges: Boolean
    get() {
        val detail = (load as? HistoryDetailLoad.Content)?.value ?: return false
        return draft?.hasChanges(detail) == true
    }

internal fun ActivityHistoryCorrectionDraft.hasChanges(detail: ActivityHistoryDetail): Boolean {
    if (replacement != null || resolvedComment() != detail.root.shortComment) return true
    val start = startedText?.let { resolveHistoricalLocalDateTime(it, eventZoneId, startedOffset) }
    val end = resolveHistoricalLocalDateTime(completedText, endZoneId, completedOffset)
    val endChanged = end !is HistoricalLocalDateTimeResolution.Resolved || end.instant != detail.root.completedAt
    val startChanged =
        start != null &&
            (start !is HistoricalLocalDateTimeResolution.Resolved || start.instant != detail.root.startedAt)
    return endChanged ||
        startChanged ||
        pauses.any { it.resolved(detail.root.completedAt) != it.source } ||
        detail.fields.any { field -> values[field.id]?.matches(field) != true }
}

private fun ActivityHistoryFieldDraft.matches(field: ActivityHistoryField): Boolean {
    if (missing) return field.actualValue == ActivityHistoryActualValue.Missing
    return when (val actual = field.actualValue) {
        ActivityHistoryActualValue.Missing -> false
        is ActivityHistoryActualValue.Number -> scaledNumber(field) == actual.scaledValue
        is ActivityHistoryActualValue.Text -> text == actual.value
        is ActivityHistoryActualValue.Category -> selectedOptionId == actual.optionId
    }
}

internal fun ActivityHistoryCorrectionDraft.resolvedComment(): String? =
    if (!shortCommentWasEdited ||
        shortComment == originalShortComment.orEmpty()
    ) {
        originalShortComment
    } else {
        shortComment.ifBlank { null }
    }

/** The displayed precision can be lower than storage precision, including after undo by typing. */
internal fun ActivityHistoryFieldDraft.scaledNumber(field: ActivityHistoryField): Long? {
    val original = field.actualValue as? ActivityHistoryActualValue.Number
    return if (original != null && !numberWasEdited) {
        original.scaledValue
    } else {
        parseLauncherNumber(numberText, field.displayPrecision)
    }
}

/** Returning the wheels to the original second also restores its hidden milliseconds and DST occurrence. */
internal fun ActivityHistoryCorrectionDraft.withEditedTime(
    text: String,
    original: Instant?,
    start: Boolean,
): ActivityHistoryCorrectionDraft {
    val zone = if (start) eventZoneId else endZoneId
    val restored = original?.restoredSecond(text, zone)
    return if (start) {
        copy(
            startedText = restored?.text ?: text,
            startedOffset = restored?.selectedOffset,
            startedOffsets = restored?.validOffsets.orEmpty(),
        )
    } else {
        copy(
            completedText = restored?.text ?: text,
            completedOffset = restored?.selectedOffset,
            completedOffsets = restored?.validOffsets.orEmpty(),
        )
    }
}

internal fun ActivityHistoryField.actualDraft(): ActivityHistoryFieldDraft =
    when (val actual = actualValue) {
        ActivityHistoryActualValue.Missing -> ActivityHistoryFieldDraft(type, missing = true)
        is ActivityHistoryActualValue.Number ->
            ActivityHistoryFieldDraft(type, numberText = formatLauncherNumber(actual.scaledValue, displayPrecision))
        is ActivityHistoryActualValue.Category ->
            ActivityHistoryFieldDraft(type, selectedOptionId = actual.optionId)
        is ActivityHistoryActualValue.Text -> ActivityHistoryFieldDraft(type, text = actual.value)
    }
