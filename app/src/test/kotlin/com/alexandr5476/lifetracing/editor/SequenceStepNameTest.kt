package com.alexandr5476.lifetracing.editor

import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSourceStatus
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.SequenceNodeId
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.TemplateChoice
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SequenceStepNameTest {
    private val source = ActivityTemplateId("walk")
    private val local = ActivitySnapshotDraft("Walking", null, TimeTrackingMode.STOPWATCH, null)
    private val edited = StepActivityDraft.Existing(ActivitySnapshotId("a"), local, source, 2, locallyModified = true)

    @Test
    fun linkedStepAndItsDuplicateShowTheSourceNameWithoutDestroyingTheEditableConfiguration() {
        val duplicate = StepActivityDraft.Duplicate(SequenceNodeId("a"), local, source, 2, null, true)
        for (archived in listOf(true, false)) {
            val sources = mapOf(source to ActivityTemplateSourceStatus(source, 4, archived, "Walking outside"))
            assertEquals("Walking outside", edited.displayName(sources, null))
            assertEquals("Walking outside", duplicate.displayName(sources, null))
            assertEquals("Walking", StepActivityDraft.Local(local).displayName(sources, null))
            assertEquals(local, edited.configuration)
        }
    }

    @Test
    fun missingSourceUsesTheStoredNameAndAnUnrelatedPickerChoiceCannotSupplyIt() {
        val other = TemplateChoice(ActivityTemplateId("other"), "Walking outside")
        assertEquals("Walking", edited.displayName(emptyMap(), other))
        val pending = StepActivityDraft.FromTemplate(source)
        assertNull(pending.displayName(emptyMap(), other))
        assertEquals(
            "Walking outside",
            pending.displayName(emptyMap(), other.copy(id = LibraryTemplateId.Activity(source))),
        )
    }
}
