@file:Suppress("FunctionNaming") // Compose UI entry points.

package com.alexandr5476.lifetracing.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setText
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityTemplateField
import com.alexandr5476.lifetracing.domain.CategoryOptionId
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.launcher.inputPrecision
import com.alexandr5476.lifetracing.ui.components.CategoryCheckbox
import com.alexandr5476.lifetracing.ui.components.LifeTracingChoiceButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.asCheckboxOptions
import com.alexandr5476.lifetracing.ui.theme.spacing

internal class EntryFieldActions<Id>(
    val enabled: Boolean,
    val input: (String) -> Boolean,
    val choose: (Id) -> Unit,
    val toggleMissing: () -> Unit,
)

/** A reusable template and a frozen snapshot have different identities. Only display facts cross this boundary. */
internal data class FactInput(
    val name: String,
    val type: CustomFieldType,
    val options: List<Pair<String, String>>,
    val value: String?,
    val warning: String?,
    val context: String = name,
    val hint: String = "",
    val missing: Boolean = value == null,
)

internal class FieldTargets(
    val root: String,
    val input: String = root,
    val option: (String) -> String = { "$root-option-$it" },
)

@Composable
internal fun TemplateEntryField(
    field: ActivityTemplateField,
    draft: ManualEntryFieldDraft,
    actions: EntryFieldActions<CategoryOptionId>,
    issue: Int?,
    focus: @Composable (input: Boolean) -> Modifier = { Modifier },
) {
    val tag = "entry-field-${field.id.value}"
    val name = fieldCaption(field.name, field.unit)
    val facts =
        listOfNotNull(
            if (field.type == CustomFieldType.NUMBER) {
                stringResource(R.string.entry_precision, inputPrecision(field.displayPrecision))
            } else {
                null
            },
            if (field.hasDifferentDefault(draft)) {
                stringResource(R.string.manual_history_configured, field.configuredText())
            } else {
                null
            },
        )
    val display =
        FactInput(
            name,
            field.type,
            field.categoryOptions.filterNot { it.isArchived }.map { it.id.value to it.label },
            draft.valueText(),
            issue?.let { stringResource(it) },
            context = stringResource(R.string.manual_history_field_context, field.position + 1, name),
            hint = facts.joinToString(" · "),
            missing = draft.missing,
        )
    FactValueField(
        display,
        FieldTargets(tag, "$tag-actual") { "entry-option-$it" },
        EntryFieldActions(
            actions.enabled,
            actions.input,
            { actions.choose(CategoryOptionId(it)) },
            actions.toggleMissing,
        ),
        focus,
    )
}

@Composable
internal fun FactValueField(
    field: FactInput,
    targets: FieldTargets,
    actions: EntryFieldActions<String>,
    focus: @Composable (input: Boolean) -> Modifier = { if (it) manualEntryInputTarget(actions.enabled) else Modifier },
) {
    val enabled = actions.enabled
    val presence = stringResource(fieldPresence(field.value, field.type))
    val warning = field.warning
    val number = field.type == CustomFieldType.NUMBER
    Column(
        Modifier.testTag("${targets.root}-group").semantics { warning?.let { this.error(it) } },
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        if (field.type == CustomFieldType.CATEGORY) {
            FieldCategories(field, targets, enabled, actions.choose) { focus(false) }
            if (warning != null) Text(warning, color = MaterialTheme.colorScheme.error)
        } else {
            LifeTracingOutlinedTextField(
                field.value.orEmpty(),
                { actions.input(it) },
                enabled = enabled,
                singleLine = number,
                keyboardOptions =
                    if (number) {
                        KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                        )
                    } else {
                        KeyboardOptions.Default
                    },
                isError = warning != null,
                modifier =
                    focus(true).fillMaxWidth().testTag(targets.input).semantics {
                        stateDescription = presence
                        contentDescription = field.context
                        warning?.let { this.error(it) }
                        setText { enabled && actions.input(it.text) }
                    },
                label = { Text(field.name) },
                supportingText =
                    warning?.let {
                        { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                    },
            )
        }
        FieldAvailability(field, actions, focus(false).testTag("${targets.root}-missing"))
    }
}

@Composable
private fun FieldAvailability(
    field: FactInput,
    actions: EntryFieldActions<String>,
    target: Modifier,
) {
    val presenceId = fieldPresence(field.value, field.type)
    val presence = stringResource(presenceId)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (presenceId != R.string.manual_history_present_value) {
            Text(
                presence,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (field.hint.isNotEmpty()) Text(field.hint, style = MaterialTheme.typography.bodySmall)
        val label =
            stringResource(
                if (field.missing) R.string.manual_history_restore_value else R.string.manual_history_set_missing,
            )
        val action = stringResource(R.string.launcher_field_action, field.name, label)
        TextButton(
            onClick = actions.toggleMissing,
            enabled = actions.enabled,
            modifier =
                target.semantics {
                    contentDescription = action
                    stateDescription = presence
                },
        ) { Text(label) }
    }
}

@Composable
private fun FieldCategories(
    field: FactInput,
    targets: FieldTargets,
    enabled: Boolean,
    choose: (String) -> Unit,
    focus: @Composable () -> Modifier,
) {
    val binary = field.options.asCheckboxOptions { it.second }
    if (binary != null) {
        CategoryCheckbox(field.name, field.value?.let { it == binary.yes.first }, enabled) {
            choose(if (it) binary.yes.first else binary.no.first)
        }
    } else {
        Text(field.name, style = MaterialTheme.typography.titleSmall)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            field.options.forEachIndexed { index, (id, label) ->
                key(id) {
                    val active = field.value == id
                    val description =
                        stringResource(R.string.manual_history_option_context, field.context, index + 1, label)
                    LifeTracingChoiceButton(
                        active,
                        { choose(id) },
                        focus().testTag(targets.option(id)).semantics {
                            selected = active
                            role = Role.RadioButton
                            contentDescription = description
                        },
                        enabled,
                    ) { Text(label) }
                }
            }
        }
    }
}

@Composable
private fun ActivityTemplateField.configuredText(): String =
    when (type) {
        CustomFieldType.NUMBER -> formatLauncherNumber(defaultNumberScaled, displayPrecision)
        CustomFieldType.CATEGORY ->
            categoryOptions.firstOrNull { it.id == defaultCategoryOptionId }?.label
                ?: stringResource(R.string.field_unanswered)
        CustomFieldType.TEXT -> defaultText.orEmpty().ifEmpty { stringResource(R.string.manual_history_present_empty) }
    }
