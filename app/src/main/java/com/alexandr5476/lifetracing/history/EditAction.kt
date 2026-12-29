@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.theme.spacing

internal data class EditAction(
    val click: () -> Unit,
    val modifier: Modifier = Modifier,
    val enabled: Boolean = true,
)

@Composable
internal fun HistoryEditActions(
    dirty: Boolean,
    discard: EditAction,
    save: EditAction,
    saveLabel: String,
    delete: @Composable () -> Unit,
) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        if (dirty) {
            HistoryActionButton(HistoryActionRole.OTHER, discard.click, discard.modifier, discard.enabled) {
                Text(stringResource(R.string.timeline_discard))
            }
            HistoryActionButton(HistoryActionRole.CONFIRM, save.click, save.modifier, save.enabled) {
                Text(saveLabel)
            }
        } else {
            delete()
        }
    }
}
