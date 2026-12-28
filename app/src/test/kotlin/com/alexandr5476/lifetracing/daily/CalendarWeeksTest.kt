package com.alexandr5476.lifetracing.daily

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.YearMonth

class CalendarWeeksTest {
    @Test
    fun everyDayIsPresentOnceInItsLocalWeekEvenAtLeapAndYearBoundaries() {
        val months = listOf(YearMonth.of(2023, 12), YearMonth.of(2024, 1), YearMonth.of(2024, 2), YearMonth.of(2026, 8))
        for (first in listOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY)) {
            for (month in months) {
                val weeks = month.calendarWeeks(first)
                assertTrue(weeks.all { week -> week.size == 7 && week.any { it != null } })
                assertEquals((1..month.lengthOfMonth()).map(month::atDay), weeks.flatten().filterNotNull())
                weeks.forEach { week ->
                    week.forEachIndexed { index, date ->
                        if (date != null) assertEquals(first.plus(index.toLong()), date.dayOfWeek)
                    }
                }
            }
        }
    }
}
