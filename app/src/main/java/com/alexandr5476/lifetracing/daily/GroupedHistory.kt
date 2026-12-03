@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.daily

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryRoot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration

@Composable
internal fun GroupedHistory(
    roots: List<CompletedHistoryRoot>,
    onChanged: () -> Unit,
    onMore: () -> Unit,
) {
    val editable = LocalPreviewRuntime.current?.preview != null
    val day = roots.first().primaryLocalDate
    var selectedIds by remember(day) { mutableStateOf(emptyList<ActivityExecutionId>()) }
    var error by remember(day) { mutableStateOf(false) }
    var open by remember(day) { mutableStateOf(emptySet<String>()) }
    val selecting = selectedIds.isNotEmpty()
    val reset = {
        selectedIds = emptyList<ActivityExecutionId>()
        error = false
    }
    BackHandler(selecting) { reset() }
    if (selecting) {
        GroupNameEditor(selectedIds, day, {
            reset()
            onChanged()
        }, error) { error = it }
    }
    LaunchedEffect(open, roots.size) {
        val groups =
            roots
                .filterIsInstance<CompletedActivityHistoryRoot>()
                .mapNotNull {
                    it.group
                }.groupingBy { it }
                .eachCount()
        if (groups.any { (group, visible) -> group.id in open && visible < group.memberCount }) onMore()
    }
    roots.forEachIndexed { index, root ->
        val group = (root as? CompletedActivityHistoryRoot)?.group
        val prev = (roots.getOrNull(index - 1) as? CompletedActivityHistoryRoot)?.group
        if (group != null && group != prev) {
            if (index > 0) HorizontalDivider()
            GroupHeader(group, root.originalZoneId) {
                open = if (group.id in open) open - group.id else open + group.id
            }
        }
        if (group == null || group.id in open) {
            if (index > 0 || group != null) HorizontalDivider()
            GroupMember(root, selectedIds, editable) {
                val ids = contiguousSelection(roots, selectedIds, index)
                error = ids == null
                if (ids != null) selectedIds = ids
            }
        }
    }
}

@Composable
private fun GroupNameEditor(
    selectedIds: List<ActivityExecutionId>,
    date: java.time.LocalDate,
    onChanged: () -> Unit,
    error: Boolean,
    setError: (Boolean) -> Unit,
) {
    val repo = LocalPreviewRuntime.current?.preview
    var name by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(name, {
            name = it
        }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.group_title)) })
        TextButton(enabled = !saving && selectedIds.size > 1 && name.isNotBlank(), onClick = {
            val ids = selectedIds
            saving = true
            scope.launch {
                try {
                    withContext(
                        Dispatchers.IO,
                    ) { requireNotNull(repo).group(name, ids, date) }
                    onChanged()
                } catch (
                    cancel: CancellationException,
                ) {
                    throw cancel
                } catch (_: Exception) {
                    setError(true)
                } finally {
                    saving = false
                }
            }
        }) { Text(stringResource(R.string.activity_editor_done)) }
    }
    if (error) Text(stringResource(R.string.group_failed))
}

@Composable
private fun GroupHeader(
    group: com.alexandr5476.lifetracing.domain.CompletedActivityGroup,
    zone: java.time.ZoneId,
    toggle: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = toggle).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.history_folder), null, Modifier.size(22.dp))
        Text(group.name, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleSmall)
        Column(horizontalAlignment = Alignment.End) {
            HistoricalDuration(Duration.between(group.start, group.end))
            Text(dayClockRange(group.start, group.end, zone), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun GroupMember(
    root: CompletedHistoryRoot,
    selection: List<ActivityExecutionId>,
    editable: Boolean,
    toggle: () -> Unit,
) {
    val activity = root as? CompletedActivityHistoryRoot
    val grouped = activity?.group != null
    val selectedRow = activity?.executionId in selection
    val hold = toggle.takeIf { editable && activity != null && !grouped }
    val color = if (selectedRow) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    val inset = if (grouped) 20.dp else 0.dp
    CompletedRow(
        root,
        Modifier.padding(start = inset).background(color).semantics {
            if (selection.isNotEmpty()) selected = selectedRow
        },
        select = if (selection.isEmpty()) null else hold ?: {},
        hold = hold,
    )
}

internal fun contiguousSelection(
    roots: List<CompletedHistoryRoot>,
    selected: List<ActivityExecutionId>,
    index: Int,
): List<ActivityExecutionId>? {
    val ids = roots.map { (it as? CompletedActivityHistoryRoot)?.takeIf { row -> row.group == null }?.executionId }
    val candidate = ids[index] ?: return null
    val first = ids.indexOf(selected.firstOrNull())
    val last = ids.indexOf(selected.lastOrNull())
    return when {
        selected.isEmpty() -> listOf(candidate)
        first < 0 || last < first -> null
        index == first -> selected.drop(1)
        index == last -> selected.dropLast(1)
        index in first..last -> null
        else ->
            ids.subList(minOf(index, first), maxOf(index, last) + 1).let { range ->
                range.filterNotNull().takeIf { it.size == range.size }
            }
    }
}
