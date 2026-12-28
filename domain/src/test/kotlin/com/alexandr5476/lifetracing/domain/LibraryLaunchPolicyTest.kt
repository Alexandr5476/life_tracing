package com.alexandr5476.lifetracing.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class LibraryLaunchPolicyTest {
    private val sequence = LibraryTemplateId.Sequence(SequenceTemplateId("shared"))
    private val activity = LibraryTemplateId.Activity(ActivityTemplateId("shared"))

    @Test
    fun loadedTargetAndCatalogAgreeForBothKindsIncludingSameRawIdentity() {
        for (mode in TimeTrackingMode.entries) {
            val loaded = LibraryLaunchTarget.Activity(activity, "Entry", Duration.ZERO, mode, null)
            val actions = row(activity, mode).catalogActions(replacing = false)
            assertEquals(actions, loaded.catalogActions())
            assertEquals(mode == TimeTrackingMode.NO_LIVE_TRACKING, actions.marksComplete)
            assertEquals(mode != TimeTrackingMode.NO_LIVE_TRACKING, actions.startsLive)
            assertTrue(actions.offersOptions && actions.canOrganize)
        }
        val loaded = LibraryLaunchTarget.Sequence(sequence, "Entry", Duration.ZERO)
        val actions = row(sequence, null).catalogActions(replacing = false)
        assertEquals(actions, loaded.catalogActions())
        assertTrue(actions.startsLive && actions.offersOptions)
        assertFalse(actions.marksComplete)
    }

    @Test
    fun archivedAndReplacementRowsHaveNoLaunchOrOrganizationPath() {
        val mark = row(activity, TimeTrackingMode.NO_LIVE_TRACKING)
        val run = row(sequence, null)
        for (item in listOf(mark, run)) {
            val replace = item.catalogActions(replacing = true)
            assertEquals(if (item == mark) CatalogPrimary.REPLACE else null, replace.primary)
            assertFalse(replace.offersOptions || replace.canOrganize || replace.startsLive || replace.marksComplete)
            val archived = item.copy(archivedAt = Instant.EPOCH)
            for (replacing in listOf(false, true)) {
                val actions = archived.catalogActions(replacing)
                assertNull(actions.primary)
                assertFalse(actions.offersOptions || actions.canOrganize)
            }
        }
    }

    private fun row(
        id: LibraryTemplateId,
        mode: TimeTrackingMode?,
    ) = LibraryTrackable(id, "Entry", null, null, emptySet(), null, null, null, mode)
}
