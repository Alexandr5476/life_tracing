@file:Suppress("FunctionNaming", "LongMethod", "LongParameterList")

package com.alexandr5476.lifetracing.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.SequenceCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.SequenceFieldDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft

@Composable
internal fun SequenceFields(
    draft: SequenceTemplateDraft,
    controller: SequenceTemplateEditorController,
    parentActions: SequenceTemplateEditorActions,
    editable: Boolean,
) = FieldSection {
    val state by controller.state.collectAsState()
    draft.fields.forEachIndexed { ordinal, field ->
        val epoch = state.sequenceFieldEpochs[field.identity] ?: 0
        key(field.identity, epoch) {
            val actions = remember(parentActions, epoch) { parentActions.forSequenceFields(epoch, field.identity) }
            DisposableEffect(actions) { onDispose { actions.attached = false } }
            CompositionLocalProvider(LocalEditorTargetExists provides { actions.fieldExists(field) }) {
                val heading = fieldLabel(ordinal + 1, field.type, field.name)
                val context = heading.spoken
                FieldGroup(heading, editable, remove = { actions.removeField(field) }) {
                    EditorInput(field.name, R.string.activity_editor_field_name, context, editable) { name ->
                        actions.field(field) { it.copy(name = name) }
                    }
                    FieldTypeChoices(field.type, context, editable) { type ->
                        actions.field(field) { it.copy(type = type).normalized() }
                    }
                    key(field.type) {
                        CompositionLocalProvider(
                            LocalEditorTargetExists provides { actions.fieldExists(field, requireType = true) },
                        ) {
                            when (field.type) {
                                CustomFieldType.NUMBER ->
                                    SequenceNumberField(field, context, controller, actions, editable)
                                CustomFieldType.CATEGORY ->
                                    SequenceCategoryField(
                                        field,
                                        context,
                                        controller,
                                        actions,
                                        editable,
                                    )
                                CustomFieldType.TEXT ->
                                    EditorInput(
                                        field.defaultText.orEmpty(),
                                        R.string.activity_editor_default,
                                        context,
                                        editable,
                                    ) { text -> actions.field(field) { it.copy(defaultText = text.ifBlank { null }) } }
                            }
                        }
                    }
                }
            }
        }
    }
    AddFieldActions(
        editable,
        checkbox = { yesLabel, noLabel ->
            parentActions.update { current ->
                val position = nextEditorPosition(current.fields.map(SequenceFieldDraft::position))
                val yes = SequenceCategoryOptionDraft(controller.newKey("yes"), 0, yesLabel)
                val no = SequenceCategoryOptionDraft(controller.newKey("no"), 1, noLabel)
                val field =
                    SequenceFieldDraft(
                        controller.newKey("field"),
                        position,
                        "",
                        CustomFieldType.CATEGORY,
                        defaultCategoryOption = no.identity,
                        categoryOptions = listOf(yes, no),
                    )
                current.copy(fields = current.fields + field)
            }
        },
    ) { type ->
        parentActions.update { current ->
            current.copy(
                fields =
                    current.fields +
                        SequenceFieldDraft(
                            controller.newKey("field"),
                            nextEditorPosition(current.fields.map(SequenceFieldDraft::position)),
                            "",
                            type,
                        ).normalized(),
            )
        }
    }
}

@Composable
private fun SequenceNumberField(
    field: SequenceFieldDraft,
    context: String,
    controller: SequenceTemplateEditorController,
    actions: SequenceTemplateEditorActions,
    editable: Boolean,
) {
    val state by controller.state.collectAsState()
    val defaultKey = SequenceNumberInputKey.default(field)
    val precisionKey = SequenceNumberInputKey.precision(field)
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
                actions.field(field) { it.copy(unit = unit.ifBlank { null }) }
            },
            onPrecision = { text -> actions.numberPrecision(field, text) },
            onDefault = { text -> actions.numberDefault(field, text) },
            onMainValue = { checked ->
                actions.update { draft ->
                    val fields =
                        draft.fields.withMainValue(
                            checked,
                            { it.identity == field.identity && it.type == CustomFieldType.NUMBER },
                            { it.isMainValue },
                        ) { target, main -> target.copy(isMainValue = main) }
                    draft.copy(fields = fields)
                }
            },
        ),
    )
}

@Composable
private fun SequenceCategoryField(
    field: SequenceFieldDraft,
    context: String,
    controller: SequenceTemplateEditorController,
    actions: SequenceTemplateEditorActions,
    editable: Boolean,
) {
    val options = CategoryOptions(field.categoryOptions, field.defaultCategoryOption, { it.identity }, { it.label })

    fun choose(requested: SequenceCategoryOptionDraft?) {
        actions.field(field) { current ->
            val id = options.selection(requested, current.defaultCategoryOption, current.categoryOptions)
            current.copy(defaultCategoryOption = id)
        }
    }

    options.CategoryFields(
        context,
        editable,
        choose = ::choose,
        add = {
            actions.field(field) { current ->
                current.copy(
                    categoryOptions =
                        current.categoryOptions +
                            SequenceCategoryOptionDraft(
                                controller.newKey("option"),
                                nextEditorPosition(current.categoryOptions.map(SequenceCategoryOptionDraft::position)),
                                "",
                            ),
                )
            }
        },
    ) { option, row ->
        CompositionLocalProvider(LocalEditorTargetExists provides { actions.optionExists(field, option) }) {
            CategoryOptionEditor(
                row,
                editable,
                rename = { label ->
                    actions.option(field, option) { current, _ ->
                        current.copy(
                            categoryOptions =
                                current.categoryOptions.map {
                                    if (it.identity == option.identity) it.copy(label = label) else it
                                },
                        )
                    }
                },
                remove = {
                    actions.option(field, option) { current, _ ->
                        current.copy(
                            categoryOptions =
                                current.categoryOptions
                                    .filterNot { it.identity == option.identity }
                                    .mapIndexed { position, value -> value.copy(position = position) },
                            defaultCategoryOption =
                                current.defaultCategoryOption.takeUnless {
                                    it == option.identity
                                },
                        )
                    }
                },
                select = ::choose,
            )
        }
    }
}

private fun SequenceFieldDraft.normalized() =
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
