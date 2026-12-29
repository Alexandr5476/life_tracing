package com.alexandr5476.lifetracing.statistics

import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.StatisticsFieldDetail

internal enum class FieldMetric(
    val label: Int,
) {
    COVERAGE(R.string.statistics_field_coverage),
    MISSING(R.string.statistics_field_missing),
    UNIT(R.string.statistics_detail_unit),
    TOTAL(R.string.statistics_number_total),
    AVERAGE(R.string.statistics_number_average),
    MEDIAN(R.string.statistics_number_median),
    MINIMUM(R.string.statistics_number_minimum),
    MAXIMUM(R.string.statistics_number_maximum),
    PRECISION(R.string.statistics_detail_precision),
    OPTIONS(R.string.statistics_category_values),
    TEXT(R.string.statistics_field_text),
}

/** One recorded/relevant ratio carries both counts. Keep missing distinct from a recorded zero. */
internal fun StatisticsFieldDetail.displayMetrics(): List<FieldMetric> =
    when (this) {
        is StatisticsFieldDetail.Text -> listOf(FieldMetric.TEXT)
        is StatisticsFieldDetail.Category -> listOf(FieldMetric.COVERAGE, FieldMetric.MISSING, FieldMetric.OPTIONS)
        is StatisticsFieldDetail.Number ->
            buildList {
                add(FieldMetric.COVERAGE)
                add(FieldMetric.MISSING)
                add(FieldMetric.TOTAL)
                if (statistics.recordedCount == 0L && !field.unit.isNullOrBlank()) add(FieldMetric.UNIT)
                if (PeriodSamples(statistics.relevantExecutionCount, statistics.recordedCount).hasDistribution) {
                    add(FieldMetric.AVERAGE)
                    add(FieldMetric.MEDIAN)
                    add(FieldMetric.MINIMUM)
                    add(FieldMetric.MAXIMUM)
                    add(FieldMetric.PRECISION)
                }
            }
    }
