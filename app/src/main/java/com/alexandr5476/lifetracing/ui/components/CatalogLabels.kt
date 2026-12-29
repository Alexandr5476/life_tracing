package com.alexandr5476.lifetracing.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LibraryTrackable
import com.alexandr5476.lifetracing.domain.TimeTrackingMode

/** Controls that already name their target only need the type and position to disambiguate namesakes. */
internal data class CatalogLabels(
    val full: String,
    val placement: String,
)

@Composable
internal fun LibraryTrackable.kindLabel() =
    stringResource(if (id is LibraryTemplateId.Activity) R.string.library_activity else R.string.library_sequence)

@Composable
internal fun LibraryTrackable.spokenContext(
    section: Int,
    position: Int,
): CatalogLabels {
    val kind = kindLabel()
    val group = stringResource(section)
    return CatalogLabels(
        stringResource(R.string.library_template_context, kind, name, group, position),
        stringResource(R.string.catalog_placement, kind, group, position),
    )
}

@Composable
internal fun LibraryTrackable.startOptionsLabel() =
    stringResource(
        if (id is LibraryTemplateId.Sequence) R.string.launcher_sequence_options_for else R.string.launcher_options_for,
        name,
    )

/** Prefer the kind of measurement to a redundant Activity caption. */
@Composable
internal fun LibraryTrackable.catalogSummary(): String =
    when (timeTrackingMode) {
        TimeTrackingMode.STOPWATCH -> stringResource(R.string.activity_editor_stopwatch)
        TimeTrackingMode.TIMER -> stringResource(R.string.activity_editor_timer)
        TimeTrackingMode.NO_LIVE_TRACKING -> stringResource(R.string.history_no_live)
        null -> kindLabel()
    }
