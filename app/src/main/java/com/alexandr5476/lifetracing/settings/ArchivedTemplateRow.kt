@file:Suppress("FunctionNaming", "LongParameterList")

package com.alexandr5476.lifetracing.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LibraryTrackable
import com.alexandr5476.lifetracing.ui.theme.spacing

@Composable
internal fun ArchivedRow(
    row: LibraryTrackable,
    ordinal: Int?,
    restoring: Boolean,
    enabled: Boolean,
    focus: ArchiveFocus,
    ownsRestore: (LibraryTemplateId) -> Boolean,
    onRestore: (LibraryTemplateId) -> Unit,
) {
    val id = row.id
    val rowKey = id.archivedRowKey()
    val target = row.archiveTarget(ordinal)
    val details =
        row.shortComment?.let { stringResource(R.string.archived_templates_row_with_comment, target, it) }
            ?: stringResource(R.string.archived_templates_row, target)
    val action = stringResource(R.string.archived_templates_restore_target, target)
    val pending = stringResource(R.string.archived_templates_restoring_row)
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("archived-row-$rowKey"),
    ) {
        Column(
            modifier = Modifier.padding(MaterialTheme.spacing.large),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        ) {
            ArchivedDetails(row, ordinal, details)
            SettingsActionButton(
                { ownsRestore(id) },
                onClick = { onRestore(id) },
                enabled = enabled,
                modifier =
                    focus
                        .target(rowKey, enabled)
                        .testTag("archived-restore-$rowKey")
                        .semantics {
                            contentDescription = action
                            if (restoring) stateDescription = pending
                        },
            ) {
                Text(if (restoring) pending else stringResource(R.string.archived_templates_restore))
            }
        }
    }
}

@Composable
private fun ArchivedDetails(
    row: LibraryTrackable,
    ordinal: Int?,
    details: String,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .testTag("archived-details-${row.id.archivedRowKey()}")
            .clearAndSetSemantics { contentDescription = details },
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        Text(
            stringResource(row.id.archiveKindResource),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(row.name, style = MaterialTheme.typography.titleMedium)
        if (ordinal !=
            null
        ) {
            Text(
                stringResource(R.string.archive_duplicate_number, ordinal),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        row.shortComment?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
internal fun LibraryTrackable.archiveTarget(ordinal: Int?): String {
    val kind = stringResource(id.archiveKindResource)
    return if (ordinal != null) {
        stringResource(
            R.string.archived_templates_numbered_target,
            kind,
            name,
            ordinal,
        )
    } else {
        stringResource(R.string.archived_templates_target, kind, name)
    }
}

private val LibraryTemplateId.archiveKindResource: Int
    get() =
        when (this) {
            is LibraryTemplateId.Activity -> R.string.library_activity
            is LibraryTemplateId.Sequence -> R.string.library_sequence
        }
