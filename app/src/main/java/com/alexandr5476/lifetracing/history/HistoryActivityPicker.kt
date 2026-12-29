@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.history

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.CatalogLocation
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.ReadCatalog
import com.alexandr5476.lifetracing.ui.components.ActivityCatalog
import com.alexandr5476.lifetracing.ui.components.CatalogTap
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
import com.alexandr5476.lifetracing.ui.components.PickerBackHandler
import com.alexandr5476.lifetracing.ui.components.PickerControls
import com.alexandr5476.lifetracing.ui.components.TemplatePicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** A choice is a read. Only the owning editor can apply the resulting draft. */
@Composable
internal fun <T> HistoryActivityPicker(
    choices: ReadCatalog,
    prepare: suspend (String) -> T,
    choose: (T) -> Unit,
    incompatible: (T) -> Int? = { null },
) {
    var query by rememberSaveable { mutableStateOf("") }
    var directory by rememberSaveable { mutableStateOf<String?>(null) }
    val location = CatalogLocation(query, directory?.let(::FolderId))
    var catalog by remember(location) { mutableStateOf(ActivityCatalog(location, loading = true)) }
    var request by remember { mutableIntStateOf(0) }
    val page = catalog.page ?: CatalogPage()
    val selection = remember(location) { HistorySelection() }
    val scope = rememberCoroutineScope()
    val onChoice by rememberUpdatedState(choose)
    val current by rememberUpdatedState(catalog)
    val displayed = catalog

    LaunchedEffect(location, request) {
        val result = displayed.read(choices)
        ensureActive()
        catalog = result
    }

    fun loadPage() {
        val pending = catalog.request(append = catalog.page != null) ?: return
        catalog = pending
        selection.clearError()
        request++
    }
    val controls =
        PickerControls(
            onQuery = { if (!selection.preparing) query = it },
            onFolder = { if (!selection.preparing) directory = it?.value },
            searchModifier = Modifier.testTag("history-replacement-search"),
            enabled = !selection.preparing,
        )
    PickerBackHandler(location, page, controls)
    PendingScreenRead(catalog.loading || selection.preparing)
    TemplatePicker(
        location,
        page,
        controls,
        status = { HistoryPickerStatus(catalog, selection, ::loadPage) },
    ) { item, label ->
        val id = item.activityId.value
        CatalogTap(
            label,
            {
                if (current === displayed && !catalog.loading) {
                    scope.launch {
                        selection.resolve({ prepare(id) }, incompatible) {
                            if (current === displayed) onChoice(it)
                        }
                    }
                }
            },
            Modifier.testTag("history-replacement-choice-$id"),
        )
    }
    if (catalog.canLoadMore && !catalog.failed) {
        LifeTracingTextButton(enabled = !catalog.loading && !selection.preparing, onClick = ::loadPage) {
            Text(stringResource(R.string.manual_history_load_more))
        }
    }
}

private class HistorySelection {
    private var consumed = false
    var preparing by mutableStateOf(false)
        private set
    var issue by mutableStateOf<Int?>(null)
        private set

    fun clearError() {
        issue = null
    }

    suspend fun <T> resolve(
        prepare: suspend () -> T,
        incompatible: (T) -> Int?,
        choose: (T) -> Unit,
    ) {
        if (preparing || consumed) return
        preparing = true
        issue = null
        try {
            val candidate = prepare()
            currentCoroutineContext().ensureActive()
            issue = incompatible(candidate)
            if (issue == null) {
                consumed = true
                choose(candidate)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            consumed = false
            issue = R.string.manual_history_template_failure
        } finally {
            preparing = false
        }
    }
}

@Composable
private fun HistoryPickerStatus(
    catalog: ActivityCatalog,
    selection: HistorySelection,
    retry: () -> Unit,
) {
    val issue = if (catalog.failed) R.string.manual_history_catalog_failure else selection.issue
    val message =
        when {
            issue != null -> issue
            catalog.loading -> R.string.manual_history_loading
            selection.preparing -> R.string.manual_history_template_loading
            catalog.page?.empty != false -> R.string.history_step_no_results
            else -> null
        } ?: return
    val target = remember { BringIntoViewRequester() }
    LaunchedEffect(issue) {
        if (issue != null) target.bringIntoView()
    }
    Text(
        stringResource(message),
        Modifier.bringIntoViewRequester(target).semantics { liveRegion = LiveRegionMode.Polite },
        color = if (issue == null) LocalContentColor.current else MaterialTheme.colorScheme.error,
    )
    if (catalog.failed) {
        LifeTracingTextButton(onClick = retry) { Text(stringResource(R.string.history_retry)) }
    }
}
