package com.alexandr5476.lifetracing.domain

import java.time.Duration
import java.time.Instant

/** An existing template or a validated local definition, before any execution has been recorded. */
sealed interface ActivityEntryDefinition {
    val id: ActivityTemplateId?
    val name: String
    val shortComment: String?
    val timeTrackingMode: TimeTrackingMode
    val timerTarget: Duration?
    val revision: Long?
    val fields: List<ActivityTemplateField>
}

/** The same local field/option keys identify the controls and their future one-off snapshot. */
class NewActivityEntry(
    val draft: ActivityTemplateDraft,
    val saveToLibrary: Boolean,
    preparedAt: Instant,
) : ActivityEntryDefinition {
    init {
        require(draft.name.isNotBlank())
        TemplateAuthoringDraftValidator.requireValid(draft)
    }

    val source = ActivityEntrySource.OneOff(draft.toOneOffDraft())
    override val id: ActivityTemplateId? = null
    override val revision: Long? = null
    override val name = draft.name
    override val shortComment = draft.shortComment
    override val timeTrackingMode = draft.timeTrackingMode
    override val timerTarget = draft.timerTarget
    override val fields =
        draft.fields.map { field ->
            ActivityTemplateField(
                ActivityTemplateFieldId(field.identity.localKey()),
                field.position,
                field.name,
                field.type,
                field.unit,
                field.displayPrecision,
                field.defaultNumberScaled,
                field.defaultCategoryOption?.let { CategoryOptionId(it.localKey()) },
                field.defaultText,
                field.isMainValue,
                preparedAt,
                preparedAt,
                categoryOptions =
                    field.categoryOptions.map { option ->
                        CategoryOption(CategoryOptionId(option.identity.localKey()), option.position, option.label)
                    },
            )
        }
}

fun DraftIdentity<*>.localKey(): String {
    require(this is DraftIdentity.New)
    return key
}
