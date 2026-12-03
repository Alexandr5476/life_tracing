package com.alexandr5476.lifetracing.ui

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.alexandr5476.lifetracing.daily.DailyController
import com.alexandr5476.lifetracing.daily.DailyLoadState
import java.time.LocalDate

internal fun ComposeTestRule.showHistoryDate(
    controller: DailyController,
    target: LocalDate,
) {
    val dayTab = hasTestTag("primary-tab-day")
    waitUntil(10_000) { onAllNodes(dayTab).fetchSemanticsNodes().isNotEmpty() }
    if (onAllNodes(dayTab and isSelected()).fetchSemanticsNodes().isEmpty()) {
        onNodeWithTag("primary-tab-day").performClick()
    }
    waitUntil(10_000) { onAllNodes(dayTab and isSelected()).fetchSemanticsNodes().isNotEmpty() }
    runOnIdle { controller.selectDate(target) }
    try {
        waitUntil(10_000) {
            controller.state.value.selectedDate == target &&
                controller.state.value.load !is DailyLoadState.Loading
        }
    } catch (error: androidx.compose.ui.test.ComposeTimeoutException) {
        throw AssertionError("Requested $target, published " + controller.state.value, error)
    }
}
