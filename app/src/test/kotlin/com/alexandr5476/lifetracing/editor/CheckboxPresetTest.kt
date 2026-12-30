package com.alexandr5476.lifetracing.editor

import com.alexandr5476.lifetracing.domain.CustomFieldType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CheckboxPresetTest {
    @Test
    fun uncheckedIsAnExplicitCategoryAndClearingItIsMissing() {
        val field = newCheckboxField(2, "Yes", "No")
        val (yes, no) = field.categoryOptions
        assertEquals(CustomFieldType.CATEGORY, field.type)
        assertEquals(2, field.position)
        assertEquals(no.identity, field.defaultCategoryOption)
        assertNotEquals(yes.identity, no.identity)
        assertEquals(yes.identity, field.copy(defaultCategoryOption = yes.identity).defaultCategoryOption)
        assertNull(field.copy(defaultCategoryOption = null).defaultCategoryOption)
        assertNotEquals(no.identity, newCheckboxField(3, "Да", "Нет").categoryOptions.last().identity)
    }

    @Test
    fun defaultActionsReferToTheOptionsAndSelectionFromWhichTheyWereIssued() {
        val field = newCheckboxField(0, "Yes", "No")
        val items = field.categoryOptions
        val (yes, no) = items
        val options = CategoryOptions(items, no.identity, { it.identity }, { it.label })

        assertEquals(yes.identity, options.selection(yes, no.identity, items))
        assertNull(options.selection(null, no.identity, items))
        assertEquals(yes.identity, options.selection(null, yes.identity, items))
        assertNull(options.selection(yes, null, items))
        val renamed = listOf(yes.copy(label = "Other"), no)
        assertEquals(no.identity, options.selection(yes, no.identity, renamed))
        val foreign = newCheckboxField(1, "Yes", "No").categoryOptions.first()
        assertEquals(no.identity, options.selection(foreign, no.identity, items))
    }
}
