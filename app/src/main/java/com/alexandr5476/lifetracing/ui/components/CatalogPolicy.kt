package com.alexandr5476.lifetracing.ui.components

import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.LibraryContents
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LibraryTrackable

internal fun List<LibraryTrackable>.catalogMatches(filter: LibraryKindFilter): List<LibraryTrackable> =
    filterNot(LibraryTrackable::isArchived)
        .filter {
            when (filter) {
                LibraryKindFilter.ALL -> true
                LibraryKindFilter.ACTIVITIES -> it.id is LibraryTemplateId.Activity
                LibraryKindFilter.SEQUENCES -> it.id is LibraryTemplateId.Sequence
            }
        }.distinctBy(LibraryTrackable::id)

internal enum class PinMove { UP, DOWN }

/** Keep the full permutation even when the catalog is filtered. Only the two visible slots change. */
internal class PinnedOrder(
    pinned: List<LibraryTrackable>,
    val filter: LibraryKindFilter = LibraryKindFilter.ALL,
) {
    private val ids = pinned.catalogMatches(LibraryKindFilter.ALL).map(LibraryTrackable::id)
    private val slots = ids.withIndex().associate { (index, id) -> id to index }
    val visible = pinned.catalogMatches(filter)

    fun contains(id: LibraryTemplateId) = id in slots

    fun move(
        id: LibraryTemplateId,
        direction: PinMove,
    ): List<LibraryTemplateId>? {
        val from = visible.indexOfFirst { it.id == id }
        if (from < 0) return null
        val to = if (direction == PinMove.UP) from - 1 else from + 1
        return visible.getOrNull(to)?.id?.let { neighbor ->
            ids.toMutableList().apply {
                this[slots.getValue(id)] = neighbor
                this[slots.getValue(neighbor)] = id
            }
        }
    }
}

internal fun LibraryContents.catalogItems(
    folder: FolderId?,
    order: PinnedOrder,
): List<LibraryTrackable> = (activities + sequences).catalogItems(folder, order)

internal fun List<LibraryTrackable>.catalogItems(
    folder: FolderId?,
    order: PinnedOrder,
): List<LibraryTrackable> =
    catalogMatches(order.filter).filter {
        // The folder query already scopes its rows to direct descendants. Pins stay visible there.
        folder != null || (it.folderId == null && it.pinnedRank == null && !order.contains(it.id))
    }
