@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.LibraryTemplateId

@Composable
internal fun CatalogOrderActions(
    order: PinnedOrder?,
    id: LibraryTemplateId,
    context: String,
    button: @Composable (String, String, List<LibraryTemplateId>?) -> Unit,
) {
    if (order == null || order.visible.size < 2) return
    for (direction in PinMove.entries) {
        val up = direction == PinMove.UP
        button(
            stringResource(if (up) R.string.library_move_up else R.string.library_move_down),
            stringResource(if (up) R.string.library_pinned_move_up else R.string.library_pinned_move_down, context),
            order.move(id, direction),
        )
    }
}

@Composable
internal fun CatalogOrganizationDialog(
    name: String,
    close: () -> Unit,
    content: @Composable () -> Unit,
) {
    RecordDialog(
        title = name,
        onDismissRequest = close,
        confirmButton = {
            TextButton(onClick = close) { Text(stringResource(R.string.library_close_menu)) }
        },
    ) { content() }
}
