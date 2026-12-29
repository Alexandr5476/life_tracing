package com.alexandr5476.lifetracing.runtime

import com.alexandr5476.lifetracing.domain.LiveControl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RuntimeActionLabelsTest {
    private val full =
        listOf(
            ControlLabel(LiveControl.COMPLETE_STEP, "Complete step"),
            ControlLabel(LiveControl.PREVIOUS_STEP, "Previous step"),
            ControlLabel(LiveControl.SWITCH, "Switch"),
        )
    private val short = listOf("Done", "Back", "Switch")

    private fun fit(
        labels: List<ControlLabel>,
        space: Int,
    ): List<ControlLabel> =
        phoneLabels(
            labels,
            { command -> short[full.indexOfFirst { it.command == command }] },
            { row -> row.sumOf { it.title.length } <= space },
        )

    @Test
    fun readableVerbsThenShorterLabelsThenPriorityPair() {
        assertEquals(full, fit(full, 32))
        val compact = fit(full, 14)
        assertEquals(short, compact.map { it.title })
        assertEquals(full.map { it.command }, compact.map { it.command })
        assertEquals(compact.take(2), fit(full, 13))
        assertEquals(compact.take(2), fit(full, 1))
    }

    @Test
    fun aShortDisplayCannotRemoveTheOnlyPreviousOrSwitchAction() {
        for (options in listOf(emptyList(), full.take(2), full.drop(1), listOf(full.first(), full.last()))) {
            assertEquals(options.map { it.command }, fit(options, 1).map { it.command })
        }
    }
}
