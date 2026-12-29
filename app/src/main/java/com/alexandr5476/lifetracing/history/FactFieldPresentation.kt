package com.alexandr5476.lifetracing.history

import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryConfiguredValue
import com.alexandr5476.lifetracing.domain.ActivityTemplateField
import com.alexandr5476.lifetracing.domain.CustomFieldType

internal fun fieldCaption(
    name: String,
    unit: String?,
): String = unit?.takeIf(String::isNotBlank)?.let { "$name ($it)" } ?: name

internal fun fieldPresence(
    value: String?,
    type: CustomFieldType,
): Int =
    when {
        value == null -> R.string.manual_history_missing_value
        value.isEmpty() && type == CustomFieldType.TEXT -> R.string.manual_history_present_empty
        else -> R.string.manual_history_present_value
    }

/** Compare source values, never rounded numbers, translated placeholders or category labels. */
internal fun ActivityHistoryConfiguredValue.differsFrom(actual: ActivityHistoryActualValue): Boolean =
    when (this) {
        ActivityHistoryConfiguredValue.Missing -> false
        is ActivityHistoryConfiguredValue.Number ->
            scaledValue !=
                (actual as? ActivityHistoryActualValue.Number)?.scaledValue
        is ActivityHistoryConfiguredValue.Category ->
            optionId !=
                (actual as? ActivityHistoryActualValue.Category)?.optionId
        is ActivityHistoryConfiguredValue.Text -> value != (actual as? ActivityHistoryActualValue.Text)?.value
    }

internal fun ManualEntryFieldDraft.retainedValue(): String? =
    when (type) {
        CustomFieldType.NUMBER -> numberText
        CustomFieldType.CATEGORY -> selectedOptionId?.value
        CustomFieldType.TEXT -> text
    }

internal fun ManualEntryFieldDraft.valueText(): String? = retainedValue().takeUnless { missing }

/** No value and a previously cleared value have different available actions, even when both look empty. */
internal fun canRestoreField(
    type: CustomFieldType,
    retained: String?,
    clearedEmptyText: Boolean,
): Boolean = !retained.isNullOrEmpty() || (type == CustomFieldType.TEXT && clearedEmptyText)

internal fun ActivityTemplateField.hasDifferentDefault(draft: ManualEntryFieldDraft): Boolean =
    when (type) {
        CustomFieldType.NUMBER ->
            defaultNumberScaled != null &&
                (draft.missing || defaultNumberScaled != draft.proposedNumber(displayPrecision))
        CustomFieldType.CATEGORY ->
            defaultCategoryOptionId != null &&
                (draft.missing || defaultCategoryOptionId != draft.selectedOptionId)
        CustomFieldType.TEXT -> defaultText != null && (draft.missing || defaultText != draft.text)
    }
