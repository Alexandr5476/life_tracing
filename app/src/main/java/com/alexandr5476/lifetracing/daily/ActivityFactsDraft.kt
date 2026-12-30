@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.daily

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivitySnapshotField
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.launcher.parseLauncherNumber
import com.alexandr5476.lifetracing.ui.components.FieldEdits
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.SnapshotInput
import com.alexandr5476.lifetracing.ui.components.SnapshotValueEditor
import com.alexandr5476.lifetracing.ui.components.caption

/** A group and a running activity edit the same execution facts. Raw numeric input belongs to this draft. */
internal class ActivityFactsDraft(
    initialComment: String?,
    initialValues: List<ActivityExecutionFieldValue>,
) {
    var comment by mutableStateOf(initialComment.orEmpty())
    private val invalid = mutableStateMapOf<ActivitySnapshotFieldId, Boolean>()
    val valid get() = invalid.values.none { it }
    private val byField =
        mutableStateMapOf<ActivitySnapshotFieldId, ActivityExecutionFieldValue>().apply {
            putAll(initialValues.associateBy { it.snapshotFieldId })
        }
    val values get() = byField.values.toList()

    fun differsFrom(
        snapshot: ActivityConfigSnapshot,
        original: List<ActivityExecutionFieldValue>,
    ): Boolean =
        !valid ||
            comment != snapshot.shortComment.orEmpty() ||
            byField.size != original.size ||
            original.any { it != byField[it.snapshotFieldId] }

    fun value(id: ActivitySnapshotFieldId) = byField[id]

    fun update(
        id: ActivitySnapshotFieldId,
        value: ActivityExecutionFieldValue?,
        invalidNumber: Boolean = false,
    ) {
        invalid[id] = invalidNumber
        if (value == null) byField.remove(id) else byField[id] = value
    }
}

@Composable
internal fun ActivityFactsDraft.Inputs(
    item: ActivityConfigSnapshot,
    enabled: Boolean,
    readOnly: Boolean = false,
    afterComment: @Composable () -> Unit = {},
) {
    NoteInput(comment, stringResource(R.string.live_comment), enabled, readOnly) { comment = it }
    afterComment()
    item.fields.sortedBy { it.position }.forEach { field ->
        key(field.id) { ValueInput(field, enabled, readOnly) }
    }
}

@Composable
private fun ActivityFactsDraft.ValueInput(
    field: ActivitySnapshotField,
    enabled: Boolean,
    readOnly: Boolean,
) {
    val value = value(field.id)
    var numberText by retain(this, field.id) {
        mutableStateOf(formatLauncherNumber((value as? NumberExecutionValue)?.scaledValue, field.displayPrecision))
    }
    val number = field.type == CustomFieldType.NUMBER
    val invalid = number && numberText.isNotBlank() && parseLauncherNumber(numberText, field.displayPrecision) == null
    val input = SnapshotInput(field, value, numberText, invalid)
    if (readOnly) {
        val raw = if (value is CategoryExecutionValue) field.optionLabel(value) else input.text
        NoteInput(raw, field.caption(), enabled, readOnly = true) {}
        return
    }
    SnapshotValueEditor(
        input,
        FieldEdits(
            enabled = enabled,
            input = { raw ->
                if (number) {
                    numberText = raw
                    val parsed = parseLauncherNumber(raw, field.displayPrecision)
                    update(
                        field.id,
                        parsed?.let { NumberExecutionValue(field.id, it) },
                        raw.isNotBlank() && parsed == null,
                    )
                } else {
                    update(field.id, raw.takeIf(String::isNotEmpty)?.let { TextExecutionValue(field.id, it) })
                }
            },
            choose = { update(field.id, CategoryExecutionValue(field.id, it)) },
            clear = {
                if (number) numberText = ""
                update(field.id, null)
            },
        ),
    )
}

internal fun ActivitySnapshotField.optionLabel(value: CategoryExecutionValue) =
    categoryOptions.single { it.id == value.optionId }.caption()

@Composable
internal fun NoteInput(
    value: String,
    label: String,
    enabled: Boolean,
    readOnly: Boolean,
    change: (String) -> Unit,
) {
    if (readOnly && value.isBlank()) return
    LifeTracingOutlinedTextField(
        value,
        { if (!readOnly) change(it) },
        Modifier.fillMaxWidth(),
        enabled = enabled,
        readOnly = readOnly,
        label = label,
    )
}
