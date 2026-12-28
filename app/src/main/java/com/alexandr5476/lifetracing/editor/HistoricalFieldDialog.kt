@file:Suppress("FunctionNaming") // Jetpack Compose uses PascalCase for content functions.

package com.alexandr5476.lifetracing.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.HistoricalFieldDecision
import com.alexandr5476.lifetracing.domain.HistoricalFieldReview
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.ui.components.LifeTracingAlertDialog

internal fun ActivityFieldDraft.historicalDefaultLabel(): String =
    when (type) {
        CustomFieldType.NUMBER ->
            listOfNotNull(
                formatLauncherNumber(requireNotNull(defaultNumberScaled), displayPrecision),
                unit?.takeIf(String::isNotBlank),
            ).joinToString(" ")
        CustomFieldType.CATEGORY -> categoryOptions.single { it.identity == defaultCategoryOption }.label
        CustomFieldType.TEXT -> requireNotNull(defaultText)
    }

@Composable
internal fun HistoricalFieldDialog(
    review: HistoricalFieldReview,
    onResult: (HistoricalFieldDecision?) -> Unit,
) {
    var choices by rememberSaveable(review) { mutableStateOf(emptyMap<String, Boolean>()) }
    LifeTracingAlertDialog(
        onDismissRequest = { onResult(null) },
        title = { Text(stringResource(R.string.history_field_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.history_field_scope, review.originalName, review.executionCount))
                for (field in review.defaults) {
                    val key = (field.identity as DraftIdentity.New).key
                    HistoryDefaultChoice(field, choices[key]) { choices = choices + (key to it) }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = review.defaults.size == choices.size,
                onClick = { onResult(HistoricalFieldDecision(review, choices)) },
            ) { Text(stringResource(R.string.creation_save)) }
        },
        dismissButton = {
            TextButton(onClick = { onResult(null) }) { Text(stringResource(R.string.launcher_cancel)) }
        },
    )
}

@Composable
private fun HistoryDefaultChoice(
    field: ActivityFieldDraft,
    choice: Boolean?,
    onSelect: (Boolean) -> Unit,
) {
    Column(Modifier.selectableGroup()) {
        Text(field.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        for (fill in listOf(true, false)) {
            val label =
                if (fill) {
                    stringResource(R.string.history_field_fill, field.historicalDefaultLabel())
                } else {
                    stringResource(R.string.history_field_empty)
                }
            val description = stringResource(R.string.history_field_choice, field.name, label)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = LocalMinimumInteractiveComponentSize.current)
                    .selectable(selected = choice == fill, role = Role.RadioButton, onClick = { onSelect(fill) })
                    .semantics { contentDescription = description },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RadioButton(selected = choice == fill, onClick = null)
                Text(label)
            }
        }
    }
}
