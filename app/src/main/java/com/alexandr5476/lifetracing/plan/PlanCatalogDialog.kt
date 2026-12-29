@file:Suppress("FunctionNaming", "LongMethod")

package com.alexandr5476.lifetracing.plan

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.ui.components.CatalogTap
import com.alexandr5476.lifetracing.ui.components.LifeTracingAlertDialog
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.PickerControls
import com.alexandr5476.lifetracing.ui.components.TemplatePicker
import com.alexandr5476.lifetracing.ui.components.onFocusTargetAttachmentChanged
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.util.concurrent.atomic.AtomicLong

/** One native window owns focus. Publication only recovers an actually removed keyboard target. */
private class CatalogFocus {
    val search = FocusRequester()
    val close = FocusRequester()
    var owner: Any? = null
    var removed by mutableStateOf<Any?>(null)
}

@Composable
private fun catalogFocusTarget(
    focus: CatalogFocus,
    fallbackToClose: Boolean = false,
): Modifier {
    val token = remember { Any() }
    return Modifier
        .onFocusTargetAttachmentChanged { attached ->
            if (!attached && focus.owner === token) focus.removed = fallbackToClose
        }.onFocusChanged {
            // A framework fallback assigned during removal must not cancel explicit recovery.
            if (it.isFocused && focus.removed == null) focus.owner = token
        }
}

/** Preserve multiline editing while making native Tab a traversal event, as in the editor. */
@Composable
private fun catalogSearchFocusTarget(focus: CatalogFocus): Modifier {
    val manager = LocalFocusManager.current
    return catalogFocusTarget(focus)
        .focusRequester(focus.search)
        .onPreviewKeyEvent {
            if (it.key == Key.Tab) {
                if (it.type == KeyEventType.KeyDown) {
                    focus.removed = null
                    manager.moveFocus(if (it.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
                }
                true
            } else {
                false
            }
        }.semantics { testTag = "plan-catalog-search" }
}

@Composable
internal fun PlanCatalogDialog(
    catalog: PlanCatalogState,
    onAction: (PlanAction) -> Unit,
) {
    val focus = remember { CatalogFocus() }
    val searchEvents = remember(catalog.context) { AtomicLong() }
    val scroll = rememberScrollState()
    val search: (String) -> Unit = {
        onAction(PlanAction.SearchCatalog(it, catalog.context, editSequence = searchEvents.incrementAndGet()))
    }
    val browse: (FolderId?) -> Unit = { onAction(PlanAction.BrowseCatalog(it, catalog.context)) }
    LifeTracingAlertDialog(
        onDismissRequest = {
            when {
                catalog.location.searching -> search("")
                catalog.folderId != null -> browse(catalog.folder?.parentFolderId)
                else -> onAction(PlanAction.DismissCatalog(catalog.context))
            }
        },
        title = { Text(stringResource(R.string.plan_choose_template)) },
        text = {
            com.alexandr5476.lifetracing.ui.components
                .PendingScreenRead(catalog.loading)
            val window = LocalWindowInfo.current
            val mode = LocalInputModeManager.current.inputMode
            var landing by remember { mutableStateOf(true) }
            LaunchedEffect(window.isWindowFocused, mode, focus.removed, landing) {
                if (window.isWindowFocused && (landing || focus.removed != null)) {
                    val target = if (focus.removed == true) focus.close else focus.search
                    if (target === focus.search) scroll.scrollTo(0)
                    withFrameNanos { }
                    focus.removed = null
                    focus.owner = null
                    landing = !target.requestFocus()
                }
            }
            Column(
                Modifier.fillMaxWidth().verticalScroll(scroll).focusGroup(),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
            ) {
                TemplatePicker(
                    catalog.location,
                    CatalogPage(catalog.items, catalog.folders, catalog.folder),
                    PickerControls(search, browse, catalogSearchFocusTarget(focus)),
                    status = { CatalogStatus(catalog) },
                ) { item, label ->
                    CatalogTap(
                        label,
                        { onAction(PlanAction.SelectCatalogItem(item, catalog.context)) },
                        catalogFocusTarget(focus).semantics { testTag = catalogResultTag(item.id) },
                    )
                }
                if (catalog.failure != null || catalog.retrying) {
                    LifeTracingTextButton(
                        modifier = catalogFocusTarget(focus).semantics { testTag = "plan-catalog-retry" },
                        onClick = {
                            if (!catalog.loading) {
                                if (catalog.items.isEmpty()) {
                                    onAction(PlanAction.SearchCatalog(catalog.query, catalog.context, retry = true))
                                } else {
                                    onAction(PlanAction.LoadMoreCatalog(catalog.context))
                                }
                            }
                        },
                    ) { Text(stringResource(R.string.plan_retry)) }
                }
                if (catalog.hasNextPage) {
                    LifeTracingTextButton(
                        modifier =
                            catalogFocusTarget(focus, fallbackToClose = true)
                                .semantics { testTag = "plan-catalog-more" },
                        onClick = { onAction(PlanAction.LoadMoreCatalog(catalog.context)) },
                    ) { Text(stringResource(R.string.plan_load_more)) }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            LifeTracingTextButton(
                modifier =
                    catalogFocusTarget(focus)
                        .focusRequester(focus.close)
                        .semantics { testTag = "plan-catalog-close" },
                onClick = { onAction(PlanAction.DismissCatalog(catalog.context)) },
            ) { Text(stringResource(R.string.plan_close)) }
        },
    )
}

@Composable
private fun CatalogStatus(catalog: PlanCatalogState) {
    val message =
        when {
            catalog.retrying -> R.string.plan_catalog_retrying
            catalog.loading -> catalog.loadingMessage()
            catalog.failure != null && catalog.items.isNotEmpty() -> R.string.plan_catalog_append_failed
            catalog.failure != null -> R.string.plan_catalog_search_failed
            catalog.items.isEmpty() && catalog.folders.isEmpty() -> R.string.plan_catalog_empty
            catalog.location.searching || catalog.hasNextPage -> R.string.plan_catalog_results
            else -> return
        }
    Text(
        stringResource(message, catalog.items.size + catalog.folders.size),
        Modifier.semantics {
            liveRegion = LiveRegionMode.Polite
            testTag = "plan-catalog-status"
        },
    )
}

private fun PlanCatalogState.loadingMessage(): Int =
    when {
        items.isNotEmpty() -> R.string.plan_catalog_appending
        location.searching -> R.string.plan_catalog_searching
        else -> R.string.plan_catalog_loading
    }

internal fun catalogResultTag(id: LibraryTemplateId): String =
    "plan-catalog-${if (id is LibraryTemplateId.Activity) "activity" else "sequence"}-${id.value}"
