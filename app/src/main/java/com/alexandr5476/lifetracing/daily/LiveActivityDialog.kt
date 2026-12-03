@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.daily

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivitySnapshotField
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.launcher.parseLauncherNumber
import com.alexandr5476.lifetracing.ui.components.CategoryCheckbox
import com.alexandr5476.lifetracing.ui.components.asCheckboxOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun LiveActivityDialog(
    runtime: ActiveActivityRuntime,
    save: SaveLiveDetails,
    onReplace: () -> Unit,
    onDismiss: () -> Unit,
) {
    var comment by remember { mutableStateOf(runtime.snapshot.shortComment.orEmpty()) }
    val pause = runtime.execution.pauses.singleOrNull { it.endedAt == null }
    var pauseComment by remember(pause?.id) { mutableStateOf(pause?.comment.orEmpty()) }
    val values = remember(runtime) { liveValueMap(runtime) }
    val invalid = remember { mutableStateMapOf<ActivitySnapshotFieldId, Boolean>() }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(runtime.snapshot.name) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NoteInput(comment, { comment = it }, busy, R.string.live_comment)
                LiveFields(runtime, values, invalid, busy)
                if (pause != null) {
                    NoteInput(pauseComment, { pauseComment = it }, busy, R.string.live_pause_comment)
                }
                TextButton(enabled = !busy, onClick = onReplace) { Text(stringResource(R.string.live_replace)) }
                if (failure) Text(stringResource(R.string.live_edit_failed), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && invalid.values.none { it }, onClick = {
                busy = true
                scope.launch {
                    try {
                        save(
                            runtime,
                            comment.trim().ifEmpty { null },
                            values.values.sortedBy { it.snapshotFieldId.value },
                            pauseComment.trim().ifEmpty { null },
                        )
                        onDismiss()
                    } catch (
                        cancel: CancellationException,
                    ) {
                        throw cancel
                    } catch (_: Exception) {
                        failure = true
                    } finally {
                        busy = false
                    }
                }
            }) { Text(stringResource(R.string.activity_editor_done)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
private fun LiveFields(
    runtime: ActiveActivityRuntime,
    values: MutableMap<ActivitySnapshotFieldId, ActivityExecutionFieldValue>,
    invalid: MutableMap<ActivitySnapshotFieldId, Boolean>,
    busy: Boolean,
) {
    runtime.snapshot.fields.sortedBy { it.position }.forEach { field ->
        key(field.id) {
            LiveValueField(
                field,
                values[field.id],
                !busy,
                onInvalid = { invalid[field.id] = it },
            ) { value ->
                if (value == null) values.remove(field.id) else values[field.id] = value
            }
        }
    }
}

@Composable
internal fun LiveValueField(
    field: ActivitySnapshotField,
    value: ActivityExecutionFieldValue?,
    enabled: Boolean,
    onInvalid: (Boolean) -> Unit,
    update: (ActivityExecutionFieldValue?) -> Unit,
) {
    val name = field.localNameOverride ?: field.nameAtCreation
    when (field.type) {
        CustomFieldType.TEXT ->
            OutlinedTextField(
                (value as? TextExecutionValue)?.value.orEmpty(),
                { update(it.takeIf(String::isNotEmpty)?.let { text -> TextExecutionValue(field.id, text) }) },
                Modifier.fillMaxWidth(),
                label = { Text(name) },
                enabled = enabled,
            )
        CustomFieldType.NUMBER -> {
            var input by remember {
                mutableStateOf(
                    formatLauncherNumber((value as? NumberExecutionValue)?.scaledValue, field.displayPrecision),
                )
            }
            val invalid = input.isNotBlank() && parseLauncherNumber(input, field.displayPrecision) == null
            OutlinedTextField(
                input,
                { raw ->
                    input = raw
                    val number = parseLauncherNumber(raw, field.displayPrecision)
                    onInvalid(raw.isNotBlank() && number == null)
                    update(number?.let { NumberExecutionValue(field.id, it) })
                },
                Modifier.fillMaxWidth(),
                label = {
                    Text(listOfNotNull(name, field.unit).joinToString(" · "))
                },
                enabled = enabled,
                isError = invalid,
                singleLine = true,
                keyboardOptions =
                    androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal,
                    ),
            )
        }
        CustomFieldType.CATEGORY -> LiveCategoryField(field, value, enabled, update)
    }
}

@Composable
private fun LiveCategoryField(
    field: ActivitySnapshotField,
    value: ActivityExecutionFieldValue?,
    enabled: Boolean,
    update: (ActivityExecutionFieldValue?) -> Unit,
) {
    val name = field.localNameOverride ?: field.nameAtCreation
    val selected = (value as? CategoryExecutionValue)?.optionId
    val options = field.categoryOptions.sortedBy { it.position }
    val checkbox = options.asCheckboxOptions { it.localLabelOverride ?: it.labelAtCreation }
    if (checkbox != null) {
        CategoryCheckbox(name, selected?.let { it == checkbox.yes.id }, enabled) { checked ->
            update(CategoryExecutionValue(field.id, if (checked) checkbox.yes.id else checkbox.no.id))
        }
    } else {
        var expanded by remember { mutableStateOf(false) }
        val choice = options.find { it.id == selected }
        androidx.compose.foundation.layout.Box {
            TextButton(enabled = enabled, onClick = { expanded = true }) {
                Text(
                    name + " · " +
                        (
                            choice?.localLabelOverride ?: choice?.labelAtCreation
                                ?: stringResource(R.string.field_unanswered)
                        ),
                )
            }
            DropdownMenu(expanded, { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.localLabelOverride ?: option.labelAtCreation) },
                        onClick = {
                            expanded = false
                            update(CategoryExecutionValue(field.id, option.id))
                        },
                    )
                }
            }
        }
    }
    if (value !=
        null
    ) {
        TextButton(
            onClick = { update(null) },
            enabled = enabled,
        ) { Text(stringResource(R.string.live_clear_value)) }
    }
}

private fun liveValueMap(runtime: ActiveActivityRuntime) =
    mutableStateMapOf<ActivitySnapshotFieldId, ActivityExecutionFieldValue>().apply {
        putAll(runtime.execution.values.associateBy { it.snapshotFieldId })
    }

@Composable
internal fun LiveFieldSummary(runtime: ActiveActivityRuntime) {
    val actual = remember(runtime.execution.values) { runtime.execution.values.associateBy { it.snapshotFieldId } }
    runtime.snapshot.fields.sortedBy { it.position }.forEach { field ->
        val value =
            when (val stored = actual[field.id]) {
                is NumberExecutionValue ->
                    listOfNotNull(
                        formatLauncherNumber(stored.scaledValue, field.displayPrecision),
                        field.unit,
                    ).joinToString(" ")
                is CategoryExecutionValue ->
                    field.categoryOptions.single { it.id == stored.optionId }.let {
                        it.localLabelOverride
                            ?: it.labelAtCreation
                    }
                is TextExecutionValue -> stored.value
                null -> stringResource(R.string.field_unanswered)
            }
        Text(
            (field.localNameOverride ?: field.nameAtCreation) + " · " + value,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun NoteInput(
    value: String,
    change: (String) -> Unit,
    busy: Boolean,
    label: Int,
) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), enabled = !busy, label = { Text(stringResource(label)) })
}
