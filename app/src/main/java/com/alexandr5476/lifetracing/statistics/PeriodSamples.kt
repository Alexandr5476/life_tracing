package com.alexandr5476.lifetracing.statistics

import com.alexandr5476.lifetracing.domain.ActivitySeriesStatistics
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.SequenceSeriesStatistics
import com.alexandr5476.lifetracing.domain.StatisticsSeriesDetail
import com.alexandr5476.lifetracing.domain.StatisticsSeriesKind
import com.alexandr5476.lifetracing.domain.StatisticsSeriesPeriodSummary

/** A missing measurement still matters for a recorded execution, including a no-live activity. */
internal class PeriodSamples(
    private val executions: Long,
    private val measurements: Long,
) {
    val hasExecutions get() = executions > 0
    val hasSeveralExecutions get() = executions > 1
    val hasMixedMeasurements get() = measurements in 1L until executions
    val hasDistribution get() = measurements > 1
}

internal inline fun <T> StatisticsSeriesDetail.fact(
    activity: ActivitySeriesStatistics.() -> T,
    sequence: SequenceSeriesStatistics.() -> T,
): T =
    when (this) {
        is StatisticsSeriesDetail.Activity -> activity(statistics)
        is StatisticsSeriesDetail.Sequence -> sequence(statistics)
    }

internal val StatisticsSeriesPeriodSummary.samples get() = PeriodSamples(executionCount, durationSampleCount)

internal fun List<StatisticsSeriesPeriodSummary>.rowsForPeriod(
    filter: LibraryKindFilter,
): List<StatisticsSeriesPeriodSummary> {
    val recorded = mutableListOf<StatisticsSeriesPeriodSummary>()
    val empty = mutableListOf<StatisticsSeriesPeriodSummary>()
    for (row in this) {
        val sequence = row.series.kind == StatisticsSeriesKind.SEQUENCE
        if (filter != LibraryKindFilter.ALL && sequence != (filter == LibraryKindFilter.SEQUENCES)) continue
        if (row.samples.hasExecutions) recorded.add(row) else empty.add(row)
    }
    recorded.addAll(empty)
    return recorded
}
