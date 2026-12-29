package com.alexandr5476.lifetracing.daily

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.CompletedActivityGroup
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryRoot

internal class DayGroups(
    selected: MutableState<List<String>>,
    open: MutableState<List<String>>,
    pending: MutableState<String?>,
    editingGroup: MutableState<CompletedActivityGroup?>,
) {
    var selectedIds by selected
    var openIds by open
    var pendingId by pending
    var editing by editingGroup
    var rejected by mutableStateOf(false)
    val selecting: Boolean get() = selectedIds.isNotEmpty() || pendingId != null

    fun reset() {
        selectedIds = emptyList()
        pendingId = null
        rejected = false
    }

    fun select(
        roots: List<CompletedHistoryRoot>,
        range: IntRange,
    ) {
        val next = contiguousSelection(roots, selectedIds.map(::ActivityExecutionId), range)
        rejected = next == null
        if (next != null) selectedIds = next.map { it.value }
    }
}

internal fun contiguousSelection(
    roots: List<CompletedHistoryRoot>,
    selected: List<ActivityExecutionId>,
    range: IntRange,
): List<ActivityExecutionId>? {
    val ids = roots.map { (it as? CompletedActivityHistoryRoot)?.executionId }
    if (range.isEmpty() || range.first !in ids.indices || range.last !in ids.indices) return null
    val previous = if (selected.isEmpty()) null else ids.indexOf(selected.first())..ids.indexOf(selected.last())
    return if (previous != null && !previous.matches(ids, selected)) null else selectRange(ids, previous, range)
}

private fun IntRange.matches(
    ids: List<ActivityExecutionId?>,
    selected: List<ActivityExecutionId>,
): Boolean = first >= 0 && !isEmpty() && ids.slice(this) == selected

private fun selectRange(
    ids: List<ActivityExecutionId?>,
    previous: IntRange?,
    range: IntRange,
): List<ActivityExecutionId>? =
    updatedSelection(previous, range)?.let { next ->
        val values = ids.slice(next)
        values.filterNotNull().takeIf { it.size == values.size }
    }

private fun updatedSelection(
    previous: IntRange?,
    added: IntRange,
): IntRange? =
    when {
        previous == null -> added
        added.first == previous.first && added.last <= previous.last -> added.last + 1..previous.last
        added.last == previous.last && added.first >= previous.first -> previous.first until added.first
        added.first >= previous.first && added.last <= previous.last -> null
        else -> minOf(previous.first, added.first)..maxOf(previous.last, added.last)
    }

internal data class GroupProposal(
    val members: List<CompletedActivityHistoryRoot>,
    val blocker: Int?,
)
