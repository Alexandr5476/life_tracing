@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.CatalogLocation
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.Folder
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LibraryTrackable
import com.alexandr5476.lifetracing.domain.TemplateChoice
import com.alexandr5476.lifetracing.ui.describedByParent

internal class StepCatalogActions(
    val browse: (CatalogLocation) -> Unit,
    val nextPage: () -> Unit,
    val destination: String? = null,
    val retryTarget: @Composable () -> Modifier = { Modifier },
)

internal class PickerControls(
    val onQuery: (String) -> Unit,
    val onFolder: (FolderId?) -> Unit,
    val searchModifier: Modifier = Modifier,
    val enabled: Boolean = true,
)

@Composable
internal fun PickerBackHandler(
    location: CatalogLocation,
    page: CatalogPage,
    controls: PickerControls,
) {
    BackHandler(controls.enabled && !location.atRoot) {
        if (location.searching) controls.onQuery("") else controls.onFolder(page.folder?.parentFolderId)
    }
}

/** One directory UI for selection. The host owns read lifetimes, paging and the effect of a choice. */
@Composable
internal fun TemplatePicker(
    location: CatalogLocation,
    page: CatalogPage,
    controls: PickerControls,
    status: @Composable () -> Unit = {},
    select: @Composable (TemplateChoice, String) -> CatalogTap,
) {
    PickerNavigation(location, page, controls)
    status()
    CatalogSections {
        val choices = page.items.associateBy { it.id }
        val labels = catalogDescriptions(page.items)
        page.pickerSections(location).forEach { section ->
            if (section.folders.isNotEmpty()) {
                CatalogFolders(section.folders, location.folderId, controls.enabled, { controls.onFolder(it.id) })
            } else {
                CatalogItemsSection(section.title, section.rows, location = section.location) { item, context ->
                    val tap = select(choices.getValue(item.id), labels.getValue(item.id))
                    PickerTitle(item, context, controls.enabled, tap)
                }
            }
        }
    }
}

@Composable
internal fun PickerNavigation(
    location: CatalogLocation,
    page: CatalogPage,
    controls: PickerControls,
) {
    CatalogSearchField(location.query, controls.onQuery, controls.searchModifier, controls.enabled)
    if (!location.searching && location.folderId != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            PeriodButton(
                true,
                stringResource(R.string.catalog_up),
                { controls.onFolder(page.folder?.parentFolderId) },
                enabled = controls.enabled,
            )
            page.folder?.let { Text(it.name, style = MaterialTheme.typography.titleMedium) }
        }
    }
}

internal data class PickerSection(
    val title: Int,
    val location: String? = null,
    val rows: List<LibraryTrackable> = emptyList(),
    val folders: List<Folder> = emptyList(),
)

private fun CatalogPage.membership(rows: List<LibraryTrackable>): CatalogMembership {
    val pinned = rows.filter { it.pinnedRank != null }.sortedBy { it.pinnedRank }
    val recent =
        items
            .filter { it.recentRank != null }
            .sortedBy { it.recentRank }
            .map(TemplateChoice::asTrackable)
    return CatalogMembership(pinned, recent)
}

internal fun CatalogPage.pickerSections(location: CatalogLocation): List<PickerSection> =
    buildList {
        val rows = items.map(TemplateChoice::asTrackable)
        if (location.searching) {
            if (rows.isNotEmpty()) add(PickerSection(R.string.library_search_results, rows = rows))
        } else {
            val catalog = membership(rows)
            if (location.atRoot && catalog.pins.visible.isNotEmpty()) {
                add(PickerSection(R.string.library_pinned, rows = catalog.pins.visible))
            }
            if (location.atRoot && catalog.recent.isNotEmpty()) {
                add(PickerSection(R.string.launcher_recent, rows = catalog.recent))
            }
            val folder = location.folderId
            if (folders.isNotEmpty()) add(PickerSection(R.string.library_folders, folder?.value, folders = folders))
            val remaining = catalog.remaining(rows, folder)
            if (remaining.isNotEmpty()) {
                val title = if (location.atRoot) R.string.library_all else R.string.catalog_contents
                add(PickerSection(title, folder?.value, remaining))
            }
        }
    }

@Composable
internal fun PickerTitle(
    item: LibraryTrackable,
    context: CatalogLabels,
    enabled: Boolean,
    tap: CatalogTap,
) {
    val placement =
        if (item.timeTrackingMode == null || tap.supportingText != null) {
            context.placement
        } else {
            listOf(context.placement, item.catalogSummary()).joinToString(", ")
        }
    CatalogTitle(
        item,
        tap.copy(modifier = tap.modifier.semantics { stateDescription = placement }),
        menu = null,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun CatalogFolders(
    folders: List<Folder>,
    location: FolderId?,
    enabled: Boolean,
    onFolder: (Folder) -> Unit,
) {
    if (folders.isEmpty()) return
    CatalogSection(R.string.library_folders, location = location?.value) {
        folders.forEachIndexed { index, child ->
            key(child.id) { PickerFolder(child, index, enabled, onFolder) }
        }
    }
}

@Composable
internal fun PickerFolder(
    child: Folder,
    index: Int,
    enabled: Boolean,
    onFolder: (Folder) -> Unit,
) {
    val label = stringResource(R.string.library_open_folder, child.name, index + 1)
    LifeTracingTextButton(
        onClick = { onFolder(child) },
        enabled = enabled,
        modifier =
            Modifier.fillMaxWidth().testTag("catalog-folder-${child.id.value}").semantics {
                contentDescription = label
            },
    ) {
        Text(child.name, Modifier.weight(1f).describedByParent())
        DisclosureIndicator(false)
    }
}

/** Two linear passes over loaded pages, with no source hydration or identity derived from names. */
@Composable
private fun catalogDescriptions(items: List<TemplateChoice>): Map<LibraryTemplateId, String> {
    val names =
        items.map { item ->
            stringResource(
                R.string.plan_catalog_result,
                item.name,
                stringResource(
                    if (item.id is LibraryTemplateId.Activity) {
                        R.string.plan_execution_activity_kind
                    } else {
                        R.string.plan_execution_sequence
                    },
                ),
            )
        }
    val counts = names.groupingBy { it }.eachCount()
    val positions = mutableMapOf<String, Int>()
    return names
        .mapIndexed { index, name ->
            val count = counts.getValue(name)
            val ordinal = positions.getOrDefault(name, 0) + 1
            positions[name] = ordinal
            items[index].id to
                if (count == 1) name else stringResource(R.string.plan_catalog_ordinal, name, ordinal, count)
        }.toMap()
}
