package com.alexandr5476.lifetracing.statistics

import com.alexandr5476.lifetracing.domain.ActivitySeriesStatistics
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.CountRatio
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.NumberFieldStatistics
import com.alexandr5476.lifetracing.domain.StatisticsDistributionCalculator
import com.alexandr5476.lifetracing.domain.StatisticsFieldDescriptor
import com.alexandr5476.lifetracing.domain.StatisticsFieldDetail
import com.alexandr5476.lifetracing.domain.StatisticsFieldId
import com.alexandr5476.lifetracing.domain.StatisticsSeriesDetail
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.StatisticsSeriesKind
import com.alexandr5476.lifetracing.domain.StatisticsSeriesPeriodSummary
import com.alexandr5476.lifetracing.domain.StatisticsSeriesSourceState
import com.alexandr5476.lifetracing.domain.StatisticsSeriesSummary
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class StatisticsPeriodRowsTest {
    @Test
    fun anEmptyPeriodKeepsItsCountWithoutAListOfMissingMeasurements() {
        assertEquals(listOf(DetailSeriesMetric.EXECUTIONS), metrics(0, emptyList()))
    }

    @Test
    fun oneExecutionShowsItsDateOnceAndKeepsTheMeasurementState() {
        for (samples in listOf(emptyList(), listOf(0L))) {
            val rows = metrics(1, samples)
            assertTrue(DetailSeriesMetric.LAST_PERFORMED in rows)
            assertFalse(DetailSeriesMetric.FIRST_PERFORMED in rows)
            assertTrue(DetailSeriesMetric.DURATION_TOTAL in rows)
            assertFalse(DetailSeriesMetric.DURATION_SAMPLES in rows)
            assertFalse(DetailSeriesMetric.DURATION_AVERAGE in rows)
        }
        val repeated = metrics(2, listOf(0, 2))
        assertTrue(DetailSeriesMetric.FIRST_PERFORMED in repeated)
        assertTrue(DetailSeriesMetric.LAST_PERFORMED in repeated)
        assertTrue(DetailSeriesMetric.DURATION_AVERAGE in repeated)
    }

    @Test
    fun theMeasurementCountOnlyAddsInformationForAMixedSeries() {
        for (count in 0L..4L) {
            val measured = List(count.toInt()) { 0L }
            val rows = metrics(4, measured)
            assertTrue(DetailSeriesMetric.EXECUTIONS in rows)
            assertEquals(count in 1L..3L, DetailSeriesMetric.DURATION_SAMPLES in rows)
            assertTrue(DetailSeriesMetric.DURATION_TOTAL in rows)
        }
    }

    @Test
    fun recordedRowsLeadEachFilterWithoutSortingByTitleOrLosingEmptySources() {
        fun row(
            id: String,
            kind: StatisticsSeriesKind,
            count: Long,
        ): StatisticsSeriesPeriodSummary {
            val source =
                when (kind) {
                    StatisticsSeriesKind.ONE_OFF_BUCKET -> StatisticsSeriesSourceState.SYSTEM_ONE_OFF
                    else -> StatisticsSeriesSourceState.ACTIVE_SOURCE
                }
            val series = StatisticsSeriesSummary(StatisticsSeriesId(id), kind, "Same", null, source)
            return StatisticsSeriesPeriodSummary(series, count, 0, Duration.ZERO, null, count.coerceAtMost(1))
        }
        val system = row("fallback", StatisticsSeriesKind.ONE_OFF_BUCKET, 0)
        val sequence = row("sequence", StatisticsSeriesKind.SEQUENCE, 2)
        val zero = row("zero", StatisticsSeriesKind.SEQUENCE, 0)
        val noLive = row("instant", StatisticsSeriesKind.ACTIVITY, 1)
        val catalog = listOf(system, sequence, zero, noLive)
        assertEquals(listOf(sequence, noLive, system, zero), catalog.rowsForPeriod(LibraryKindFilter.ALL))
        assertEquals(listOf(sequence, zero), catalog.rowsForPeriod(LibraryKindFilter.SEQUENCES))
        assertEquals(listOf(noLive, system), catalog.rowsForPeriod(LibraryKindFilter.ACTIVITIES))
    }

    @Test
    fun fieldDistributionAndFocusFollowRecordedValuesIncludingZero() {
        val field =
            StatisticsFieldDescriptor(
                StatisticsFieldId.Activity(ActivityTemplateFieldId("pages")),
                CustomFieldType.NUMBER,
                "Pages",
                "pp",
                0,
            )
        val key = DetailFieldKey(field.id)
        val median = DetailFieldMetricKey(key, FieldMetric.MEDIAN)
        for (count in 0L..3L) {
            val amounts = StatisticsDistributionCalculator.numbers(List(count.toInt()) { 0L })
            val numbers =
                StatisticsFieldDetail.Number(
                    NumberFieldStatistics(field, 3L, count, 3L - count, CountRatio(count, 3L), amounts),
                )
            val metrics = numbers.displayMetrics()
            assertTrue(FieldMetric.COVERAGE in metrics && FieldMetric.MISSING in metrics)
            assertTrue(FieldMetric.TOTAL in metrics)
            assertEquals(count == 0L, FieldMetric.UNIT in metrics)
            assertEquals(count > 1, FieldMetric.PRECISION in metrics)
            val layout = rows(3L, emptyList(), listOf(numbers))
            assertEquals(count > 1, layout.index(median) != null)
            assertEquals(if (count > 1) median else key, layout.survivingTarget(median))
        }
    }

    private fun metrics(
        count: Long,
        samples: List<Long>,
    ): List<DetailSeriesMetric> = rows(count, samples).metrics

    private fun rows(
        count: Long,
        samples: List<Long>,
        fields: List<StatisticsFieldDetail> = emptyList(),
    ): StatisticsDetailRows {
        val series =
            StatisticsSeriesSummary(
                StatisticsSeriesId("walk"),
                StatisticsSeriesKind.ACTIVITY,
                "Walk",
                null,
                StatisticsSeriesSourceState.ACTIVE_SOURCE,
            )
        val date = Instant.EPOCH.takeIf { count != 0L }
        val facts =
            ActivitySeriesStatistics(
                series,
                count,
                StatisticsDistributionCalculator.durations(samples),
                if (date == null) 0 else 1,
                null,
                date,
                date?.plusSeconds(count - 1),
            )
        return StatisticsDetailRows(StatisticsSeriesDetail.Activity(facts, fields))
    }
}
