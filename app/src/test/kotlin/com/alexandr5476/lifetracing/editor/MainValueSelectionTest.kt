package com.alexandr5476.lifetracing.editor

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MainValueSelectionTest {
    @Test
    fun mainFieldIsExclusiveAndAStaleUncheckOnlyTargetsItsOwnIdentity() {
        val original = listOf(Field("distance", true), Field("speed", false))
        val selected = original.select("speed", true)
        assertEquals(listOf(Field("distance", false), Field("speed", true)), selected)
        assertEquals(selected, selected.select("distance", false))
        assertEquals(selected, selected.select("speed", true))
        assertEquals(listOf(false, false), selected.select("speed", false).map { it.main })
        assertEquals(listOf(true, false), original.map { it.main })
    }

    @Test
    fun uncheckingOneOfSeveralInvalidMainValuesResetsTheSelection() {
        val invalid = listOf(Field("first", true), Field("second", true))
        assertEquals(listOf(false, false), invalid.select("second", false).map { it.main })
    }

    @Test
    fun missingIneligibleOrAmbiguousTargetDoesNotDisplaceTheCurrentChoice() {
        val original = listOf(Field("first", true), Field("second", false))
        assertEquals(original, original.select("deleted", true))
        assertEquals(original, original.select("second", true, eligible = false))
        val ambiguous = original + Field("second", false)
        assertEquals(ambiguous, ambiguous.select("second", true))
    }

    private data class Field(
        val id: String,
        val main: Boolean,
    )

    private fun List<Field>.select(
        id: String,
        checked: Boolean,
        eligible: Boolean = true,
    ): List<Field> =
        withMainValue(checked, {
            it.id == id && eligible
        }, Field::main) { field, main -> field.copy(main = main) }
}
