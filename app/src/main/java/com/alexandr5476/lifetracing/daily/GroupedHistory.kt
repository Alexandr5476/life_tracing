@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.daily

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.data.persistence.PreviewRepository
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.CompletedActivityGroup
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryRoot
import com.alexandr5476.lifetracing.domain.GroupComposition
import com.alexandr5476.lifetracing.domain.GroupRestriction
import com.alexandr5476.lifetracing.domain.RecordedTime
import com.alexandr5476.lifetracing.ui.components.CompletedContent
import com.alexandr5476.lifetracing.ui.components.DisclosureIndicator
import com.alexandr5476.lifetracing.ui.components.LifeTracingIconButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.RecordedResult
import com.alexandr5476.lifetracing.ui.components.contextKey
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

internal val LocalGroupRepository = staticCompositionLocalOf<PreviewRepository?> { null }
internal val LocalDayGroups = staticCompositionLocalOf<DayGroups> { error("Missing day selection") }

@Composable
internal fun rememberDayGroups(date: LocalDate): DayGroups =
    // The date must also be part of the restoration key. Inputs alone only invalidate live state.
    key(date) {
        val selected = rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
        val open = rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
        val pending = rememberSaveable { mutableStateOf<String?>(null) }
        val editing = retain { mutableStateOf<CompletedActivityGroup?>(null) }
        remember { DayGroups(selected, open, pending, editing) }
    }

@Composable
internal fun DaySelectionBar(
    load: DailyLoadState,
    day: LocalDate,
    onChanged: () -> Unit,
) {
    val state = LocalDayGroups.current
    val roots = load.dailyOrNull()?.completedHistory.orEmpty()
    val selected = state.selectedIds
    val members =
        remember(roots, selected) {
            val ids = selected.toSet()
            roots.filterIsInstance<CompletedActivityHistoryRoot>().filter { it.executionId.value in ids }
        }
    val reason =
        remember(roots, members, selected, state.rejected) {
            val first = members.firstOrNull()?.let(roots::indexOf) ?: -1
            val contiguous = first >= 0 && roots.subList(first, first + members.size) == members
            if (state.rejected || !contiguous || members.map { it.executionId.value } != selected) {
                GroupRestriction.NON_CONTIGUOUS
            } else {
                GroupComposition.restriction(members.size, members.map { it.groupPath })
            }
        }
    val blocker =
        when {
            load is DailyLoadState.Failure -> R.string.daily_read_failure
            load is DailyLoadState.Loading -> R.string.daily_loading
            state.pendingId != null -> R.string.group_loading
            else -> reason?.messageId()
        }
    GroupSelection(GroupProposal(members, blocker), day, state::reset) {
        state.reset()
        onChanged()
    }
}

@Composable
internal fun GroupedHistory(
    roots: List<CompletedHistoryRoot>,
    onMore: (Int) -> Unit,
) {
    val repo = LocalGroupRepository.current
    val groups = LocalDayGroups.current
    val selection = remember(groups.selectedIds) { groups.selectedIds.map(::ActivityExecutionId).toSet() }
    val open = remember(groups.openIds) { groups.openIds.toSet() }
    val pendingId = groups.pendingId
    val pending =
        remember(roots, pendingId) {
            pendingId?.let { id ->
                roots.filterIsInstance<CompletedActivityHistoryRoot>().firstNotNullOfOrNull { root ->
                    root.groupPath.find { it.id == id }
                }
            }
        }
    LaunchedEffect(pendingId, pending) {
        if (pendingId != null && pending == null) {
            groups.pendingId = null
            groups.rejected = true
        }
    }
    val tree = remember(roots) { historyTree(roots, roots.indices, 0) }
    LoadGroupMembers(roots, open, pending, onMore) { range ->
        groups.select(roots, range)
        groups.pendingId = null
    }
    val state =
        GroupTreeState(
            open = open,
            selection = selection,
            editable = repo != null,
            toggle = { id -> groups.openIds = (if (id in open) open - id else open + id).toList() },
            select = { node ->
                if (groups.pendingId == null) {
                    if (node.hasUnloadedMembers) groups.pendingId = node.group?.id else groups.select(roots, node.range)
                }
            },
            edit = { groups.editing = it },
        )
    HistoryNodes(roots, tree, state, 0)
}

@Composable
internal fun GroupEditor(
    groups: DayGroups,
    onChanged: () -> Unit,
) {
    val repo = LocalGroupRepository.current ?: return
    val editing = groups.editing ?: return
    key(editing.id) {
        GroupDetailsEditor(repo, editing, onDismiss = { groups.editing = null }, onSaved = {
            groups.editing = null
            onChanged()
        })
    }
}

@Composable
private fun LoadGroupMembers(
    roots: List<CompletedHistoryRoot>,
    open: Set<String>,
    pending: CompletedActivityGroup?,
    onMore: (Int) -> Unit,
    onReady: (IntRange) -> Unit,
) {
    LaunchedEffect(roots, open, pending) {
        val paths = roots.map { (it as? CompletedActivityHistoryRoot)?.groupPath.orEmpty() }
        val counts = paths.flatten().groupingBy { it }.eachCount()
        val target = pending
        if (target != null && counts[target] == target.memberCount) {
            onReady(paths.indexOfFirst { target in it }..paths.indexOfLast { target in it })
        } else {
            val missing =
                counts.maxOfOrNull { (group, count) ->
                    if (group.id in open || group == target) group.memberCount - count else 0
                } ?: 0
            if (missing > 0) onMore(missing)
        }
    }
}

private data class HistoryNode(
    val group: CompletedActivityGroup?,
    val range: IntRange,
    val children: List<HistoryNode> = emptyList(),
) {
    val hasUnloadedMembers: Boolean get() = group?.let { range.count() < it.memberCount } == true
}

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
) {
    fun selectionAction(
        root: CompletedHistoryRoot,
        node: HistoryNode,
    ): (() -> Unit)? = if (editable && root is CompletedActivityHistoryRoot) ({ select(node) }) else null
}

@Composable
private fun HistoryNodes(
    roots: List<CompletedHistoryRoot>,
    nodes: List<HistoryNode>,
    state: GroupTreeState,
    depth: Int,
) {
    val groups = LocalDayGroups.current
    nodes.forEachIndexed { index, node ->
        val root = roots[node.range.first]
        val group = node.group
        val hold = state.selectionAction(root, node)
        val check = if (groups.selecting && hold != null) node.checkState(roots, state.selection) else null
        val selectedRow = check == ToggleableState.On
        val color = if (selectedRow) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
        val row =
            Modifier.clip(MaterialTheme.shapes.small).background(color).semantics {
                if (check != null) {
                    selected = selectedRow
                    toggleableState = check
                }
            }
        if (index > 0) HorizontalDivider()
        if (group == null) {
            CompletedRow(
                root,
                row,
                select = if (!groups.selecting) null else hold ?: { groups.rejected = true },
                hold = hold.takeUnless { groups.selecting },
                check = check,
            )
        } else {
            val expanded = group.id in state.open
            val outline =
                if (expanded) {
                    Modifier
                        .clip(
                            MaterialTheme.shapes.small,
                        ).border(1.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small)
                        .padding(MaterialTheme.spacing.small)
                } else {
                    Modifier
                }
            Column(outline.fillMaxWidth()) {
                GroupHeader(node, root.originalZoneId, state, row, check)
                if (expanded) {
                    if (state.editable && !groups.selecting) {
                        LifeTracingTextButton(
                            onClick = { state.edit(group) },
                        ) { Text(stringResource(R.string.group_edit_activity)) }
                    }
                    HorizontalDivider()
                    Column(Modifier.padding(start = if (depth == 0) MaterialTheme.spacing.small else 0.dp)) {
                        HistoryNodes(roots, node.children, state, depth + 1)
                    }
                }
            }
        }
    }
}

private fun HistoryNode.checkState(
    roots: List<CompletedHistoryRoot>,
    selection: Set<ActivityExecutionId>,
): ToggleableState {
    val checked = range.count { (roots[it] as? CompletedActivityHistoryRoot)?.executionId in selection }
    return when {
        checked == 0 -> ToggleableState.Off
        checked == range.count() && !hasUnloadedMembers -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
}

@Composable
internal fun HistoryCheck(check: ToggleableState?) {
    if (check != null) {
        TriStateCheckbox(check, onClick = null, modifier = Modifier.padding(horizontal = MaterialTheme.spacing.small))
    }
}

@Composable
private fun GroupHeader(
    node: HistoryNode,
    zone: ZoneId,
    tree: GroupTreeState,
    row: Modifier,
    check: ToggleableState?,
) {
    val group = requireNotNull(node.group)
    val hold = if (tree.editable) ({ tree.select(node) }) else null
    val expanded = group.id in tree.open
    val toggle = { tree.toggle(group.id) }
    val state = stringResource(if (expanded) R.string.library_expanded else R.string.library_collapsed)
    val action = stringResource(if (expanded) R.string.record_group_less else R.string.record_group_more)
    val selecting = check != null
    val longPress = hold.takeUnless { selecting }
    Row(
        row.fillMaxWidth().contextKey(longPress).semantics { stateDescription = state }.combinedClickable(
            onClick = if (selecting && hold != null) hold else toggle,
            onClickLabel = if (selecting) null else action,
            onLongClickLabel = longPress?.let { stringResource(R.string.record_group_select) },
            onLongClick = longPress,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HistoryCheck(check)
        if (selecting) {
            LifeTracingIconButton(onClick = toggle) { DisclosureIndicator(expanded, action) }
        } else {
            DisclosureIndicator(expanded)
        }
        CompletedContent(
            RecordedResult(
                group.name,
                group.shortComment,
                RecordedTime(
                    group.start,
                    group.end,
                    group.zoneId ?: zone,
                    group.endZoneId,
                    Duration.between(group.start, group.end),
                ),
            ),
            modifier = if (selecting) Modifier.padding(end = MaterialTheme.spacing.small) else Modifier,
        )
    }
}
