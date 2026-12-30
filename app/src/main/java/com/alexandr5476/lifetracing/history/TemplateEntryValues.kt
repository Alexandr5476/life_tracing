package com.alexandr5476.lifetracing.history

import com.alexandr5476.lifetracing.domain.ActivityEntryDefinition
import com.alexandr5476.lifetracing.domain.ActivityEntryFieldReference
import com.alexandr5476.lifetracing.domain.ActivityEntryOptionReference
import com.alexandr5476.lifetracing.domain.ActivityEntryValue
import com.alexandr5476.lifetracing.domain.ActivityEntryValueOverride
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.launcher.parseLauncherNumber

internal enum class TemplateEntryValueIssue { MISSING_DRAFT, INVALID_NUMBER, INVALID_CATEGORY }

internal sealed interface TemplateEntryValues {
    data class Valid(
        val values: List<ActivityEntryValueOverride>,
    ) : TemplateEntryValues

    data class Invalid(
        val issue: TemplateEntryValueIssue,
        val fieldId: ActivityTemplateFieldId? = null,
    ) : TemplateEntryValues
}

internal fun ActivityEntryDefinition.initialEntryValues(): Map<ActivityTemplateFieldId, ManualEntryFieldDraft> =
    fields.filter { it.deletedAt == null }.associate { field ->
        field.id to
            ManualEntryFieldDraft(
                field.type,
                formatLauncherNumber(field.defaultNumberScaled, field.displayPrecision),
                field.defaultCategoryOptionId,
                field.defaultText.orEmpty(),
                originalNumberScaled = field.defaultNumberScaled,
                missing =
                    when (field.type) {
                        CustomFieldType.NUMBER -> field.defaultNumberScaled == null
                        CustomFieldType.CATEGORY -> field.defaultCategoryOptionId == null
                        CustomFieldType.TEXT -> field.defaultText == null
                    },
            )
    }

/** Same-text callbacks preserve Present values; input from Missing is always an explicit edit. */
internal fun ManualEntryFieldDraft.withNumberText(text: String): ManualEntryFieldDraft =
    copy(numberText = text, missing = false, numberWasEdited = numberWasEdited || missing || numberText != text)

internal fun ManualEntryFieldDraft.proposedNumber(displayPrecision: Int?): Long? =
    if (!numberWasEdited &&
        originalNumberScaled != null &&
        numberText == formatLauncherNumber(originalNumberScaled, displayPrecision)
    ) {
        originalNumberScaled
    } else {
        parseLauncherNumber(numberText, displayPrecision)
    }

@Suppress("ReturnCount")
internal fun ActivityEntryDefinition.proposeEntryValues(
    drafts: Map<ActivityTemplateFieldId, ManualEntryFieldDraft>,
): TemplateEntryValues {
    val values = mutableListOf<ActivityEntryValueOverride>()
    for (field in fields.filter { it.deletedAt == null }) {
        val draft =
            drafts[field.id] ?: return TemplateEntryValues.Invalid(TemplateEntryValueIssue.MISSING_DRAFT, field.id)
        val value =
            when {
                draft.missing -> ActivityEntryValue.Missing
                field.type == CustomFieldType.NUMBER -> {
                    val number =
                        draft.proposedNumber(field.displayPrecision)
                            ?: return TemplateEntryValues.Invalid(TemplateEntryValueIssue.INVALID_NUMBER, field.id)
                    ActivityEntryValue.Number(number)
                }
                field.type == CustomFieldType.CATEGORY -> {
                    val selected =
                        draft.selectedOptionId?.takeIf { id ->
                            field.categoryOptions.any { it.id == id && !it.isArchived }
                        } ?: return TemplateEntryValues.Invalid(TemplateEntryValueIssue.INVALID_CATEGORY, field.id)
                    val option =
                        if (id == null) {
                            ActivityEntryOptionReference.OneOff(selected.value)
                        } else {
                            ActivityEntryOptionReference.Template(selected)
                        }
                    ActivityEntryValue.Category(option)
                }
                else -> ActivityEntryValue.Text(draft.text)
            }
        val reference =
            if (id == null) {
                ActivityEntryFieldReference.OneOff(field.id.value)
            } else {
                ActivityEntryFieldReference.Template(field.id)
            }
        values += ActivityEntryValueOverride(reference, value)
    }
    return TemplateEntryValues.Valid(values)
}
