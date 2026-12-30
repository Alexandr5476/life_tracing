@file:Suppress("FunctionNaming", "LongMethod", "LongParameterList")

package com.alexandr5476.lifetracing.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.CustomFieldType

internal val LocalSequenceStepActions = staticCompositionLocalOf<SequenceStepActions> { error("Step actions missing") }
internal val LocalSequenceStepContext = staticCompositionLocalOf { "" }

@Composable
internal fun stepControlDescription(
    label: Int,
    context: String = LocalSequenceStepContext.current,
): String = editorDescription(label, context)

@Composable
@Suppress("CyclomaticComplexMethod") // One Field row keeps its type, provenance and logical lease together.
internal fun LocalActivityFields(
    step: ActivityStepDraft,
    activity: ActivitySnapshotDraft,
    controller: SequenceTemplateEditorController,
    editable: Boolean,
) = FieldSection(R.string.sequence_editor_local_fields) {
    val actions = LocalSequenceStepActions.current
    val state by controller.state.collectAsState()
    val stepContext = LocalSequenceStepContext.current
    val parentExists = LocalEditorTargetExists.current
    activity.fields.forEachIndexed { ordinal, field ->
        key(field.identity, field.type) {
            val lease =
                rememberSequenceEditorActions(controller, state, available = {
                    actions.available() && actions.fieldExists(field)
                })
            val fieldActions =
                remember(controller, lease, step.identity) { SequenceStepActions(controller, lease, step.identity) }
            val fieldName = field.localNameOverride ?: field.nameAtCreation
            val heading = fieldLabel(ordinal + 1, field.type, fieldName, stepContext)
            val context = heading.spoken
            CompositionLocalProvider(
                LocalSequenceStepContext provides context,
                LocalSequenceEditorActions provides lease,
                LocalSequenceStepActions provides fieldActions,
                LocalEditorTargetExists provides { parentExists?.invoke() != false && actions.fieldExists(field) },
            ) {
                FieldGroup(heading, editable, remove = { fieldActions.removeField(field) }) {
                    EditorInput(fieldName, R.string.activity_editor_field_name, context, editable) { name ->
                        fieldActions.field(field) { current ->
                            if (current.sourceFieldId == null) {
                                current.copy(nameAtCreation = name)
                            } else {
                                current.copy(localNameOverride = name.ifBlank { null })
                            }
                        }
                    }
                    if (field.sourceFieldId == null) {
                        FieldTypeChoices(field.type, context, editable) { type ->
                            fieldActions.field(field) { current ->
                                if (current.sourceFieldId == null) {
                                    current
                                        .withCompatibleTypeReplacement(
                                            type,
                                            controller.newKey("local-field-replacement"),
                                        ).normalized()
                                } else {
                                    current
                                }
                            }
                        }
                    }
                    when (field.type) {
                        CustomFieldType.NUMBER -> SnapshotNumberField(field, controller, editable)
                        CustomFieldType.CATEGORY -> SnapshotCategoryField(field, controller, editable)
                        CustomFieldType.TEXT ->
                            EditorInput(
                                field.defaultText.orEmpty(),
                                R.string.activity_editor_default,
                                context,
                                editable,
                            ) { text ->
                                fieldActions.field(field) { it.copy(defaultText = text.ifBlank { null }) }
                            }
                    }
                }
            }
        }
    }
    AddFieldActions(
        editable,
        stepContext,
        checkbox = { yesLabel, noLabel ->
            actions.activity { current ->
                val position = nextEditorPosition(current.fields.map(ActivitySnapshotFieldDraft::position))
                val yes = ActivitySnapshotCategoryOptionDraft(controller.newKey("yes"), null, 0, yesLabel)
                val no = ActivitySnapshotCategoryOptionDraft(controller.newKey("no"), null, 1, noLabel)
                val field =
                    ActivitySnapshotFieldDraft(
                        controller.newKey("local-field"),
                        null,
                        position,
                        "",
                        type = CustomFieldType.CATEGORY,
                        defaultCategoryOption = no.identity,
                        categoryOptions = listOf(yes, no),
                    )
                current.copy(fields = current.fields + field)
            }
        },
    ) { type ->
        actions.activity { current ->
            current.copy(
                fields =
                    current.fields +
                        ActivitySnapshotFieldDraft(
                            controller.newKey("local-field"),
                            null,
                            nextEditorPosition(
                                current.fields.map(ActivitySnapshotFieldDraft::position),
                            ),
                            "",
                            type = type,
                        ),
            )
        }
    }
}

@Composable
private fun SnapshotNumberField(
    field: ActivitySnapshotFieldDraft,
    controller: SequenceTemplateEditorController,
    editable: Boolean,
) {
    val actions = LocalSequenceStepActions.current
    val state by controller.state.collectAsState()
    val defaultKey = actions.numberDefaultKey(field)
    val precisionKey = actions.numberPrecisionKey(field)
    val context = LocalSequenceStepContext.current
    NumberEditorInputs(
        NumberEditorValues(
            field.defaultNumberScaled,
            field.displayPrecision,
            state.textInputs[defaultKey],
            state.textInputs[precisionKey],
            field.unit,
            field.isMainValue,
        ),
        context,
        editable,
        NumberEditorActions(
            onUnit = { unit ->
                actions.field(field) {
                    it.withCompatibleUnitReplacement(
                        unit.ifBlank { null },
                        controller.newKey("local-field-replacement"),
                    )
                }
            },
            onPrecision = { text -> actions.numberPrecision(field, text) },
            onDefault = { text -> actions.numberDefault(field, text) },
            onMainValue = { checked ->
                actions.mainValue(field, checked)
            },
        ),
    )
}

@Composable
private fun SnapshotCategoryField(
    field: ActivitySnapshotFieldDraft,
    controller: SequenceTemplateEditorController,
    editable: Boolean,
) {
    val actions = LocalSequenceStepActions.current
    val state by controller.state.collectAsState()
    val context = LocalSequenceStepContext.current
    val parentExists = LocalEditorTargetExists.current
    val options =
        CategoryOptions(field.categoryOptions, field.defaultCategoryOption, { it.identity }) {
            it.localLabelOverride ?: it.labelAtCreation
        }

    fun choose(
        requested: ActivitySnapshotCategoryOptionDraft?,
        owner: SequenceStepActions = actions,
    ) {
        owner.field(field) { current ->
            val id = options.selection(requested, current.defaultCategoryOption, current.categoryOptions)
            current.copy(defaultCategoryOption = id)
        }
    }

    options.CategoryFields(
        context,
        editable,
        choose = { choose(it) },
        add = {
            actions.field(field) { current ->
                current.copy(
                    categoryOptions =
                        current.categoryOptions +
                            ActivitySnapshotCategoryOptionDraft(
                                controller.newKey("local-option"),
                                null,
                                nextEditorPosition(
                                    current.categoryOptions.map(ActivitySnapshotCategoryOptionDraft::position),
                                ),
                                "",
                            ),
                )
            }
        },
    ) { option, row ->
        val lease =
            rememberSequenceEditorActions(controller, state, available = {
                actions.available() && actions.optionExists(field, option)
            })
        val optionActions = remember(actions, lease) { actions.scoped(lease) }
        CompositionLocalProvider(
            LocalSequenceStepContext provides row.context,
            LocalSequenceEditorActions provides lease,
            LocalEditorTargetExists provides
                { parentExists?.invoke() != false && actions.optionExists(field, option) },
        ) {
            CategoryOptionEditor(
                row,
                editable,
                rename = { label ->
                    optionActions.option(field, option) { current, target ->
                        current.copy(
                            categoryOptions =
                                current.categoryOptions.map {
                                    if (it.identity != target.identity) {
                                        it
                                    } else if (it.sourceOptionId == null) {
                                        it.copy(labelAtCreation = label)
                                    } else {
                                        it.copy(localLabelOverride = label.ifBlank { null })
                                    }
                                },
                        )
                    }
                },
                remove = {
                    optionActions.option(field, option) { current, target ->
                        current.copy(
                            categoryOptions =
                                current.categoryOptions
                                    .filterNot {
                                        it.identity == target.identity
                                    }.mapIndexed { position, value -> value.copy(position = position) },
                            defaultCategoryOption =
                                current.defaultCategoryOption.takeUnless {
                                    it == target.identity
                                },
                        )
                    }
                },
                select = { choose(it, optionActions) },
            )
        }
    }
}

private fun ActivitySnapshotFieldDraft.normalized() =
    when (type) {
        CustomFieldType.NUMBER -> copy(defaultCategoryOption = null, defaultText = null, categoryOptions = emptyList())
        CustomFieldType.CATEGORY ->
            copy(
                unit = null,
                displayPrecision = null,
                defaultNumberScaled = null,
                defaultText = null,
                isMainValue = false,
            )
        CustomFieldType.TEXT ->
            copy(
                unit = null,
                displayPrecision = null,
                defaultNumberScaled = null,
                defaultCategoryOption = null,
                categoryOptions = emptyList(),
                isMainValue = false,
            )
    }
