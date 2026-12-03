@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.daily

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.CompletedActivityGroup
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryRoot
import java.time.Duration
import java.time.ZoneId

@Composable
internal fun GroupedHistory(
    roots: List<CompletedHistoryRoot>,
    onChanged: () -> Unit,
    onMore: () -> Unit,
) {
    val repo = LocalPreviewRuntime.current?.preview
    val day = roots.first().primaryLocalDate
    var selection by remember(day) { mutableStateOf(emptyList<ActivityExecutionId>()) }
    var error by remember(day) { mutableStateOf(false) }
    var open by remember(day) { mutableStateOf(emptySet<String>()) }
    var pending by remember(day) { mutableStateOf<CompletedActivityGroup?>(null) }
    var edit by remember(day) { mutableStateOf<CompletedActivityGroup?>(null) }
    val reset = {
        selection = emptyList<ActivityExecutionId>()
        pending = null
        error = false
    }
    BackHandler(selection.isNotEmpty() || pending != null, reset)
    val selectRange = { range: IntRange ->
        val next = contiguousSelection(roots, selection, range)
        error = next == null
        if (next != null) selection = next
    }
    if (repo != null && selection.isNotEmpty()) {
        GroupNameEditor(repo, selection, day, reset) {
            reset()
            onChanged()
        }
    }
    if (error) Text(stringResource(R.string.group_failed), color = MaterialTheme.colorScheme.error)
    val tree = remember(roots) { historyTree(roots, roots.indices, 0) }
    LoadGroupMembers(roots, open, pending, onMore) { range ->
        selectRange(range)
        pending = null
    }
    val state =
        GroupTreeState(
            open = open,
            selection = selection.toSet(),
            editable = repo != null,
            toggle = { id -> open = if (id in open) open - id else open + id },
            select = { node ->
                val group = node.group
                if (group != null &&
                    node.range.count() < group.memberCount
                ) {
                    pending = group
                } else {
                    selectRange(node.range)
                }
            },
            edit = { edit = it },
        )
    HistoryNodes(roots, tree, state, 0)
    val editing = edit
    if (repo != null && editing != null) {
        key(editing.id) {
            GroupDetailsEditor(repo, editing, onDismiss = { edit = null }, onSaved = {
                edit = null
                onChanged()
            })
        }
    }
}

@Composable
private fun LoadGroupMembers(
    roots: List<CompletedHistoryRoot>,
    open: Set<String>,
    pending: CompletedActivityGroup?,
    onMore: () -> Unit,
    onReady: (IntRange) -> Unit,
) {
    LaunchedEffect(roots, open, pending) {
        val paths = roots.map { (it as? CompletedActivityHistoryRoot)?.groupPath.orEmpty() }
        val counts = paths.flatten().groupingBy { it }.eachCount()
        val target = pending
        if (target != null && counts[target] == target.memberCount) {
            onReady(paths.indexOfFirst { target in it }..paths.indexOfLast { target in it })
        } else if (counts.any { (group, count) ->
                (group.id in open || group == target) && count < group.memberCount
            }
        ) {
            onMore()
        }
    }
}

private data class HistoryNode(
    val group: CompletedActivityGroup?,
    val range: IntRange,
    val children: List<HistoryNode> = emptyList(),
)

private fun historyTree(
    roots: List<CompletedHistoryRoot>,
    range: IntRange,
    depth: Int,
): List<HistoryNode> =
    buildList {
        var i = range.first
        while (i <= range.last) {
            val group = (roots[i] as? CompletedActivityHistoryRoot)?.groupPath?.getOrNull(depth)
            var end = i
            if (group != null) {
                while (end < range.last &&
                    (roots[end + 1] as? CompletedActivityHistoryRoot)?.groupPath?.getOrNull(depth) == group
                ) {
                    end++
                }
            }
            add(HistoryNode(group, i..end, if (group != null) historyTree(roots, i..end, depth + 1) else emptyList()))
            i = end + 1
        }
    }

private data class GroupTreeState(
    val open: Set<String>,
    val selection: Set<ActivityExecutionId>,
    val editable: Boolean,
    val toggle: (String) -> Unit,
    val select: (HistoryNode) -> Unit,
    val edit: (CompletedActivityGroup) -> Unit,
)

@Composable
private fun HistoryNodes(
    roots: List<CompletedHistoryRoot>,
    nodes: List<HistoryNode>,
    state: GroupTreeState,
    depth: Int,
) {
    nodes.forEachIndexed { index, node ->
        val root = roots[node.range.first]
        val group = node.group
        val selectedRow = node.isSelected(roots, state.selection)
        val color = if (selectedRow) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
        val row = Modifier.background(color).semantics { if (state.selection.isNotEmpty()) selected = selectedRow }
        val hold: (() -> Unit)? =
            if (state.editable &&
                root is CompletedActivityHistoryRoot
            ) {
                ({ state.select(node) })
            } else {
                null
            }
        if (index > 0) HorizontalDivider()
        if (group == null) {
            CompletedRow(root, row, select = if (state.selection.isEmpty()) null else hold ?: {}, hold = hold)
        } else {
            val expanded = group.id in state.open
            val outline =
                if (expanded) {
                    Modifier
                        .clip(
                            MaterialTheme.shapes.small,
                        ).border(1.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small)
                } else {
                    Modifier
                }
            Column(outline.fillMaxWidth()) {
                GroupHeader(group, root.originalZoneId, row, hold) {
                    if (state.selection.isEmpty()) state.toggle(group.id) else hold?.invoke()
                }
                if (expanded) {
                    if (state.editable && state.selection.isEmpty()) {
                        TextButton(
                            onClick = { state.edit(group) },
                        ) { Text(stringResource(R.string.group_edit_activity)) }
                    }
                    HorizontalDivider()
                    Column(Modifier.padding(start = if (depth == 0) 16.dp else 0.dp)) {
                        HistoryNodes(roots, node.children, state, depth + 1)
                    }
                }
            }
        }
    }
}

private fun HistoryNode.isSelected(
    roots: List<CompletedHistoryRoot>,
    selection: Set<ActivityExecutionId>,
): Boolean =
    selection.isNotEmpty() && range.all { (roots[it] as? CompletedActivityHistoryRoot)?.executionId in selection }

@Composable
private fun GroupHeader(
    group: CompletedActivityGroup,
    zone: ZoneId,
    row: Modifier,
    hold: (() -> Unit)?,
    toggle: () -> Unit,
) {
    Row(
        row.fillMaxWidth().combinedClickable(onClick = toggle, onLongClick = hold).padding(vertical = 8.dp),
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

internal fun contiguousSelection(
    roots: List<CompletedHistoryRoot>,
    selected: List<ActivityExecutionId>,
    index: Int,
): List<ActivityExecutionId>? = contiguousSelection(roots, selected, index..index)

private fun contiguousSelection(
    roots: List<CompletedHistoryRoot>,
    selected: List<ActivityExecutionId>,
    range: IntRange,
): List<ActivityExecutionId>? {
    val ids = roots.map { (it as? CompletedActivityHistoryRoot)?.executionId }
    if (range.isEmpty() || range.first !in ids.indices || range.last !in ids.indices) return null
    val previous = if (selected.isEmpty()) null else ids.indexOf(selected.first())..ids.indexOf(selected.last())
    return updatedSelection(previous, range)?.let { next ->
        val values = ids.slice(next)
        values.filterNotNull().takeIf { it.size == values.size }
    }
}

private fun updatedSelection(
    previous: IntRange?,
    added: IntRange,
): IntRange? =
    when {
        previous == null -> added
        previous.first < 0 || previous.isEmpty() -> null
        added.first == previous.first && added.last <= previous.last -> added.last + 1..previous.last
        added.last == previous.last && added.first >= previous.first -> previous.first until added.first
        added.first >= previous.first && added.last <= previous.last -> null
        else -> minOf(previous.first, added.first)..maxOf(previous.last, added.last)
    }
