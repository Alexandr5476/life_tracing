package com.alexandr5476.lifetracing.ui.components

import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CatalogPrimary
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.LibraryContents
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LibraryTrackable
import com.alexandr5476.lifetracing.domain.SequenceTemplateId
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.catalogActions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class CatalogPolicyTest {
    private val folder = FolderId("folder")
    private val first = item(LibraryTemplateId.Activity(ActivityTemplateId("same")), 0)
    private val hidden = item(LibraryTemplateId.Sequence(SequenceTemplateId("middle")), 1)
    private val last = item(LibraryTemplateId.Activity(ActivityTemplateId("last")), 2).copy(folderId = folder)
    private val loose = item(LibraryTemplateId.Sequence(SequenceTemplateId("same")), null)
    private val pins = listOf(first, hidden, last)

    @Test
    fun rootUsesCompleteTypedPinIdentityAndFolderContentsKeepPinnedMembers() {
        val inside = loose.copy(folderId = folder)
        val archived = hidden.copy(archivedAt = Instant.EPOCH)
        val root = LibraryContents(emptyList(), listOf(first.copy(pinnedRank = null), last), listOf(loose, archived))
        val order = PinnedOrder(pins, LibraryKindFilter.ALL)
        assertEquals(listOf(loose), root.catalogItems(null, order))
        assertEquals(listOf(first, hidden, last), order.visible)
        val nested = LibraryContents(emptyList(), listOf(last), listOf(inside))
        assertEquals(listOf(last, inside), nested.catalogItems(folder, order))
        assertEquals(listOf(first, loose), listOf(first, loose, first, archived).catalogMatches(LibraryKindFilter.ALL))
        assertEquals(listOf(loose), listOf(first, loose).catalogMatches(LibraryKindFilter.SEQUENCES))
    }

    @Test
    fun moveUsesVisibleNeighborsAndLeavesHiddenItemsInTheirSlots() {
        val activities = PinnedOrder(pins, LibraryKindFilter.ACTIVITIES)
        assertEquals(listOf(first, last), activities.visible)
        assertNull(activities.move(first.id, PinMove.UP))
        assertNull(activities.move(last.id, PinMove.DOWN))
        assertNull(activities.move(hidden.id, PinMove.UP))
        val swapped = listOf(last.id, hidden.id, first.id)
        assertEquals(swapped, activities.move(first.id, PinMove.DOWN))
        assertEquals(swapped, activities.move(last.id, PinMove.UP))
        assertEquals(listOf(first.id, last.id, hidden.id), PinnedOrder(pins).move(last.id, PinMove.UP))
        assertEquals(pins, PinnedOrder(pins).visible)
    }

    @Test
    fun bothKindsHaveOptionsOnlyInLaunchContextAndOnlyNoLiveUsesTheCheckmark() {
        val mark = first.copy(timeTrackingMode = TimeTrackingMode.NO_LIVE_TRACKING)
        assertEquals(CatalogPrimary.MARK, mark.catalogActions(false).primary)
        assertEquals(CatalogPrimary.START, hidden.catalogActions(false).primary)
        assertTrue(mark.catalogActions(false).offersOptions)
        assertTrue(hidden.catalogActions(false).offersOptions)
        assertEquals(CatalogPrimary.REPLACE, mark.catalogActions(true).primary)
        assertFalse(mark.catalogActions(true).offersOptions)
        assertFalse(mark.catalogActions(true).canOrganize)
        assertNull(hidden.catalogActions(true).primary)
    }

    private fun item(
        id: LibraryTemplateId,
        rank: Int?,
    ) = LibraryTrackable(id, "Same", null, null, emptySet(), rank, null, null)
}
