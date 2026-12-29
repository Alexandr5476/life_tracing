@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.CatalogActions
import com.alexandr5476.lifetracing.domain.CatalogPrimary
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.LibraryTrackable
import com.alexandr5476.lifetracing.ui.theme.spacing

@Composable
internal fun catalogPagePadding() =
    PaddingValues(horizontal = MaterialTheme.spacing.large, vertical = MaterialTheme.spacing.small)

/** Leave room for search, filters, a disclosure and one full result above the IME.
 * Creation can occupy two more rows in Russian. Navigation stays put if the keyboard
 * is closed, including with a hardware keyboard or in a short landscape window.
 */
@Composable
internal fun catalogNeedsKeyboardSpace(height: Dp): Boolean {
    val minimum = LocalMinimumInteractiveComponentSize.current
    val row = minimum + MaterialTheme.spacing.medium
    return height < row * CATALOG_DOCK_ROWS && WindowInsets.ime.getBottom(LocalDensity.current) > 0
}

private const val CATALOG_DOCK_ROWS = 6

private val LocalCollapsedSections =
    staticCompositionLocalOf<MutableState<List<String>>> { error("Missing catalog state") }

/** Owned outside search, loading and lazy items. An empty section never resets its saved preference. */
@Composable
internal fun CatalogSections(content: @Composable () -> Unit) {
    val collapsed = rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    CompositionLocalProvider(LocalCollapsedSections provides collapsed, content = content)
}

@Composable
internal fun CatalogKindSelector(
    selected: LibraryKindFilter,
    enabled: Boolean = true,
    target: @Composable () -> Modifier = { Modifier },
    onSelect: (LibraryKindFilter) -> Unit,
) {
    FlowRow(
        Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LibraryKindFilter.entries.forEach { kind ->
            val active = selected == kind
            val label =
                when (kind) {
                    LibraryKindFilter.ALL -> R.string.library_filter_all
                    LibraryKindFilter.ACTIVITIES -> R.string.library_filter_activities
                    LibraryKindFilter.SEQUENCES -> R.string.library_filter_sequences
                }
            FilterOption(stringResource(label), active, target(), enabled) { onSelect(kind) }
        }
    }
}

internal class CatalogDisclosure(
    val title: Int,
    val expanded: Boolean,
    private val toggle: () -> Unit,
) {
    @Composable
    fun Heading() {
        DisclosureHeading(stringResource(title), expanded) { toggle() }
    }
}

@Composable
internal fun catalogDisclosure(
    title: Int,
    location: String?,
): CatalogDisclosure {
    val collapsed = LocalCollapsedSections.current
    val key = title.toString() + "/" + location.orEmpty()
    val expanded = key !in collapsed.value
    return CatalogDisclosure(title, expanded) {
        collapsed.value = if (expanded) collapsed.value + key else collapsed.value - key
    }
}

@Composable
internal fun CatalogSection(
    title: Int,
    modifier: Modifier = Modifier,
    location: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val section = catalogDisclosure(title, location)
    RecordList(modifier) {
        section.Heading()
        if (section.expanded) content()
    }
}

@Composable
internal fun CatalogItemsSection(
    title: Int,
    items: List<LibraryTrackable>,
    modifier: Modifier = Modifier,
    location: String? = null,
    row: @Composable (LibraryTrackable, CatalogLabels) -> Unit,
) {
    if (items.isEmpty()) return
    CatalogSection(title, modifier, location) {
        items.forEachIndexed { index, item ->
            key(item.id) {
                if (index > 0) HorizontalDivider()
                row(item, item.spokenContext(title, index + 1))
            }
        }
    }
}

internal data class CatalogTap(
    val label: String,
    val onClick: () -> Unit,
    val modifier: Modifier = Modifier,
    val supportingText: String? = null,
    val actionLabel: String = label,
)

internal data class CatalogControls(
    val open: CatalogTap,
    val play: CatalogTap,
    val options: CatalogTap,
    val organize: CatalogTap?,
)

@Composable
internal fun CatalogTitle(
    item: LibraryTrackable,
    open: CatalogTap,
    menu: CatalogTap?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val subject =
        item.shortComment?.takeIf { it.isNotBlank() }?.let {
            stringResource(R.string.library_template_details, open.label, it)
        } ?: open.label
    val minimum = LocalMinimumInteractiveComponentSize.current
    Column(
        open.modifier
            .then(modifier)
            .heightIn(min = minimum)
            .clip(MaterialTheme.shapes.small)
            .contextKey(menu?.onClick?.takeIf { enabled })
            .combinedClickable(
                role = Role.Button,
                enabled = enabled,
                onClickLabel = open.actionLabel,
                onClick = open.onClick,
                onLongClickLabel = menu?.label,
                onLongClick = menu?.onClick,
            ).semantics { contentDescription = subject }
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        RecordLabel(
            item.name,
            open.supportingText ?: item.shortComment?.takeIf { it.isNotBlank() } ?: item.catalogSummary(),
            reading = RecordReading.ON_PARENT,
        )
    }
}

@Composable
internal fun StartOptionsButton(
    options: CatalogTap,
    enabled: Boolean,
) {
    LifeTracingIconButton(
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
    if (actions.primary == CatalogPrimary.REPLACE) {
        CatalogTitle(item, open, menu = null, enabled = enabled, modifier = Modifier.fillMaxWidth())
        return
    }
    val menu = controls.organize?.takeIf { actions.canOrganize }
    val gap = 6.dp
    AdaptiveActionRow(
        label = { CatalogTitle(item, open, menu, enabled, Modifier.fillMaxWidth()) },
        gap = gap,
        readingWidth = 100.dp,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            if (actions.offersOptions) {
                StartOptionsButton(options, enabled)
            }
            PlayButton(
                play.label,
                play.onClick,
                play.modifier,
                enabled = enabled,
                markComplete = actions.marksComplete,
            )
        }
    }
}
