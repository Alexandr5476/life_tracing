@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.CatalogLocation
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.TemplateChoice
import com.alexandr5476.lifetracing.ui.theme.spacing

/** The insertion target and its spoken description stay with the owning editor. */
@Composable
internal fun StepCatalogPicker(
    catalog: ActivityCatalog,
    actions: StepCatalogActions,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    select: @Composable (TemplateChoice, Int) -> CatalogTap,
) {
    // The live editor also has a scrollable form below the choices. Bound the lazy viewport, not its rows.
    val windowHeight =
        with(LocalDensity.current) {
            LocalWindowInfo.current.containerSize.height
                .toDp()
        }
    val catalogHeight = (windowHeight / 2).coerceIn(192.dp, 400.dp)
    val browse = actions.browse
    val page = catalog.page ?: CatalogPage()
    val location = catalog.location
    val scroll = rememberLazyListState()
    val positions = remember(page) { page.items.mapIndexed { index, item -> item.id to index }.toMap() }
    LaunchedEffect(location) { scroll.scrollToItem(0) }
    val controls =
        PickerControls(
            { browse(location.copy(query = it)) },
            { browse(CatalogLocation(folderId = it)) },
            Modifier.testTag("step-catalog-search"),
            enabled,
        )
    PickerBackHandler(location, page, controls)
    CatalogSections {
        val sections = remember(page, location) { page.pickerSections(location) }
        val groups = sections.map { it to catalogDisclosure(it.title, it.location) }
        RecordList {
            LazyColumn(
                modifier.fillMaxWidth().heightIn(max = catalogHeight),
                state = scroll,
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
            ) {
                actions.destination?.let { context -> item("destination") { Text(context) } }
                item("search") { PickerNavigation(location, page, controls) }
                groups.forEach { (section, disclosure) ->
                    item("heading-${section.title}") { disclosure.Heading() }
                    if (disclosure.expanded) {
                        val folders = section.folders
                        itemsIndexed(folders, key = { _, c -> "folder-${c.id.value}" }) { index, child ->
                            PickerFolder(child, index, enabled) { controls.onFolder(it.id) }
                        }
                        itemsIndexed(section.rows, key = { _, item -> "choice-${item.id.value}" }) { index, item ->
                            if (index > 0) HorizontalDivider()
                            val position = positions.getValue(item.id)
                            PickerTitle(
                                item,
                                item.spokenContext(section.title, index + 1),
                                enabled,
                                select(page.items[position], position + 1),
                            )
                        }
                    }
                }
                item("page") { PageActions(catalog, enabled, actions.nextPage, actions.retryTarget) }
            }
        }
    }
}

@Composable
private fun PageActions(
    catalog: ActivityCatalog,
    enabled: Boolean,
    nextPage: () -> Unit,
    retryTarget: @Composable () -> Modifier,
) {
    val message =
        when {
            catalog.loading -> R.string.sequence_step_picker_loading
            catalog.failed -> R.string.sequence_step_picker_failure
            catalog.page?.empty == false -> null
            catalog.location.atRoot -> R.string.sequence_step_picker_empty
            else -> R.string.history_step_no_results
        }
    message?.let { Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    if (catalog.failed || catalog.canLoadMore) {
        LifeTracingTextButton(
            onClick = nextPage,
            enabled = enabled && !catalog.loading,
            modifier = retryTarget().fillMaxWidth(),
        ) {
            Text(
                stringResource(
                    if (catalog.failed) R.string.sequence_editor_retry else R.string.sequence_editor_load_more,
                ),
            )
        }
    }
}
