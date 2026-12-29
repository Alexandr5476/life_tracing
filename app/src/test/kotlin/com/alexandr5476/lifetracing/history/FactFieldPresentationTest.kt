package com.alexandr5476.lifetracing.history

import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryConfiguredValue
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivityTemplateField
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.CustomFieldType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class FactFieldPresentationTest {
    @Test
    fun missingEmptyAndZeroRetainDistinctStatesAndDefaultContext() {
        val missing = ActivityHistoryActualValue.Missing
        val zero = ActivityHistoryConfiguredValue.Number(0)
        val empty = ActivityHistoryConfiguredValue.Text("")
        assertFalse(ActivityHistoryConfiguredValue.Missing.differsFrom(missing))
        assertTrue(zero.differsFrom(missing))
        assertTrue(empty.differsFrom(missing))
        assertFalse(zero.differsFrom(ActivityHistoryActualValue.Number(0)))
        assertFalse(empty.differsFrom(ActivityHistoryActualValue.Text("")))
        assertEquals(R.string.manual_history_present_empty, fieldPresence("", CustomFieldType.TEXT))
        assertEquals(R.string.manual_history_present_value, fieldPresence("0", CustomFieldType.NUMBER))
        assertEquals(R.string.manual_history_missing_value, fieldPresence(null, CustomFieldType.TEXT))
        val field =
            ActivityTemplateField(
                ActivityTemplateFieldId("field"),
                0,
                "Duration",
                CustomFieldType.NUMBER,
                defaultNumberScaled = 0L,
                displayPrecision = 0,
                createdAt = Instant.EPOCH,
                updatedAt = Instant.EPOCH,
            )
        val answer = ManualEntryFieldDraft(CustomFieldType.NUMBER, numberText = "0", originalNumberScaled = 0L)
        val absent = answer.copy(missing = true)
        assertEquals("0", answer.valueText())
        assertNull(absent.valueText())
        assertTrue(canRestoreField(CustomFieldType.NUMBER, absent.retainedValue(), false))
        assertFalse(canRestoreField(CustomFieldType.NUMBER, "", false))
        assertFalse(canRestoreField(CustomFieldType.CATEGORY, null, false))
        assertTrue(canRestoreField(CustomFieldType.CATEGORY, "option-b", false))
        assertFalse(canRestoreField(CustomFieldType.TEXT, "", false))
        assertTrue(canRestoreField(CustomFieldType.TEXT, "", true))
        assertFalse(field.hasDifferentDefault(answer))
        assertTrue(field.hasDifferentDefault(absent))
        assertFalse(field.copy(defaultNumberScaled = null).hasDifferentDefault(absent))
        assertTrue(field.copy(defaultNumberScaled = 1L).hasDifferentDefault(answer))
    }

    @Test
    fun compareCategoriesByIdentityAndKeepLabelsReadableWithOrWithoutUnits() {
        val first = ActivitySnapshotCategoryOptionId("a")
        val second = ActivitySnapshotCategoryOptionId("b")
        val configured = ActivityHistoryConfiguredValue.Category(first)
        assertFalse(configured.differsFrom(ActivityHistoryActualValue.Category(first, "Same")))
        assertTrue(configured.differsFrom(ActivityHistoryActualValue.Category(second, "Same")))
        assertEquals("Count", fieldCaption("Count", null))
        assertEquals("Count", fieldCaption("Count", " "))
        assertEquals("Distance (km)", fieldCaption("Distance", "km"))
    }
}
