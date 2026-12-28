@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.CatalogActions
import com.alexandr5476.lifetracing.domain.CatalogPrimary
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LibraryTrackable
import com.alexandr5476.lifetracing.ui.theme.spacing

@Composable
internal fun catalogPagePadding() =
    PaddingValues(horizontal = MaterialTheme.spacing.large, vertical = MaterialTheme.spacing.small)

private val LocalCollapsedSections =
    staticCompositionLocalOf<MutableState<ArrayList<String>>> { error("Missing catalog state") }

/** Owned outside search, loading and lazy items. An empty section never resets its saved preference. */
@Composable
internal fun CatalogSections(content: @Composable () -> Unit) {
    val collapsed = rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    CompositionLocalProvider(LocalCollapsedSections provides collapsed, content = content)
}

@Composable
internal fun CatalogKindSelector(
    selected: LibraryKindFilter,
    enabled: Boolean = true,
    target: @Composable () -> Modifier = { Modifier },
    onSelect: (LibraryKindFilter) -> Unit,
) {
    val minimum = LocalMinimumInteractiveComponentSize.current
    FlowRow(
        Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LibraryKindFilter.entries.forEach { kind ->
            val active = selected == kind
            val colors = MaterialTheme.colorScheme
            val label =
                when (kind) {
                    LibraryKindFilter.ALL -> R.string.library_filter_all
                    LibraryKindFilter.ACTIVITIES -> R.string.library_filter_activities
                    LibraryKindFilter.SEQUENCES -> R.string.library_filter_sequences
                }
            Box(
                target()
                    .sizeIn(minWidth = minimum, minHeight = minimum)
                    .clip(MaterialTheme.shapes.medium)
                    .background(if (active) colors.secondaryContainer else colors.surfaceContainerLow)
                    .selectable(active, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(kind) })
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(label),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) colors.onSecondaryContainer else colors.onSurface,
                )
            }
        }
    }
}

@Composable
internal fun CatalogSection(
    title: Int,
    modifier: Modifier = Modifier,
    location: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val collapsed = LocalCollapsedSections.current
    val key = title.toString() + "/" + location.orEmpty()
    val expanded = key !in collapsed.value
    RecordList(modifier) {
        DisclosureHeading(stringResource(title), expanded) {
            collapsed.value = ArrayList(collapsed.value).also { if (expanded) it.add(key) else it.remove(key) }
        }
        if (expanded) content()
    }
}

@Composable
internal fun CatalogItemsSection(
    title: Int,
    items: List<LibraryTrackable>,
    modifier: Modifier = Modifier,
    location: String? = null,
    row: @Composable (LibraryTrackable, Int) -> Unit,
) {
    if (items.isEmpty()) return
    CatalogSection(title, modifier, location) {
        items.forEachIndexed { index, item ->
            key(item.id) {
                if (index > 0) HorizontalDivider()
                row(item, index + 1)
            }
        }
    }
}

@Composable
internal fun LibraryTrackable.startOptionsLabel() =
    stringResource(
        if (id is LibraryTemplateId.Sequence) R.string.launcher_sequence_options_for else R.string.launcher_options_for,
        name,
    )

internal data class CatalogTap(
    val label: String,
    val onClick: () -> Unit,
    val modifier: Modifier = Modifier,
)

internal data class CatalogControls(
    val open: CatalogTap,
    val play: CatalogTap,
    val options: CatalogTap,
    val organize: CatalogTap?,
)

@Composable
private fun CatalogTitle(
    item: LibraryTrackable,
    open: CatalogTap,
    menu: CatalogTap?,
    enabled: Boolean,
    size: Modifier,
) {
    val subject =
        item.shortComment?.takeIf { it.isNotBlank() }?.let {
            stringResource(R.string.library_template_details, open.label, it)
        } ?: open.label
    val minimum = LocalMinimumInteractiveComponentSize.current
    Column(
        open.modifier
            .then(size)
            .heightIn(min = minimum)
            .clip(MaterialTheme.shapes.small)
            .contextKey(menu?.onClick?.takeIf { enabled })
            .combinedClickable(
                role = Role.Button,
                enabled = enabled,
                onClickLabel = open.label,
                onClick = open.onClick,
                onLongClickLabel = menu?.label,
                onLongClick = menu?.onClick,
            ).semantics { contentDescription = subject }
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        RecordLabel(
            item.name,
            item.shortComment?.takeIf { it.isNotBlank() } ?: stringResource(
                if (item.id is LibraryTemplateId.Activity) R.string.library_activity else R.string.library_sequence,
            ),
        )
    }
}

@Composable
internal fun StartOptionsButton(
    options: CatalogTap,
    enabled: Boolean,
) {
    IconButton(
        onClick = options.onClick,
        enabled = enabled,
        modifier = options.modifier.semantics { contentDescription = options.label },
    ) {
        Icon(painterResource(R.drawable.ic_catalog_more), contentDescription = null)
    }
}

@Composable
internal fun CatalogRow(
    item: LibraryTrackable,
    actions: CatalogActions,
    controls: CatalogControls,
    enabled: Boolean = true,
) {
    if (actions.primary == null) return
    val (open, play, options) = controls
    val menu = controls.organize?.takeIf { actions.canOrganize }
    val minimum = LocalMinimumInteractiveComponentSize.current
    val label: @Composable (Modifier) -> Unit = { size -> CatalogTitle(item, open, menu, enabled, size) }
    val buttons: @Composable () -> Unit = {
        if (actions.offersOptions) {
            StartOptionsButton(options, enabled)
        }
        PlayButton(
            play.label,
            play.onClick,
            play.modifier,
            enabled = enabled,
            markComplete = actions.primary == CatalogPrimary.MARK,
        )
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 6.dp
        val reserved = (minimum + gap) * (if (actions.offersOptions) 2 else 1)
        if (maxWidth - reserved < 100.dp * LocalDensity.current.fontScale) {
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                label(Modifier.fillMaxWidth())
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap, Alignment.End),
                ) { buttons() }
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                label(Modifier.weight(1f))
                buttons()
            }
        }
    }
}
