@file:Suppress("FunctionNaming", "LongParameterList")

package com.alexandr5476.lifetracing.statistics

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.DurationDistribution
import com.alexandr5476.lifetracing.domain.ExactValue
import com.alexandr5476.lifetracing.domain.StatisticsSeriesDetail
import com.alexandr5476.lifetracing.ui.shortDuration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
internal fun seriesMetric(
    detail: StatisticsSeriesDetail,
    metric: DetailSeriesMetric,
): Pair<String, String> {
    val locale = LocalConfiguration.current.locales[0]
    val unavailable = stringResource(R.string.statistics_unavailable)
    val noSamples = stringResource(R.string.statistics_no_duration_samples)
    val value =
        when (metric) {
            DetailSeriesMetric.EXECUTIONS ->
                statisticsCount(detail.fact({ executionCount }, { executionCount }), locale)
            DetailSeriesMetric.ACTIVE_DAYS ->
                statisticsCount(detail.fact({ activeDayCount }, { activeDayCount }), locale)
            DetailSeriesMetric.FREQUENCY ->
                detail
                    .fact({ averageExecutionsPerActiveDay }, { averageExecutionsPerActiveDay })
                    ?.let { statisticsExact(it, locale) } ?: unavailable
            DetailSeriesMetric.FIRST_PERFORMED ->
                performed(detail.fact({ firstPerformedAt }, { firstPerformedAt }), locale)
            DetailSeriesMetric.LAST_PERFORMED ->
                performed(detail.fact({ lastPerformedAt }, { lastPerformedAt }), locale)
            DetailSeriesMetric.PAUSE_TOTAL -> {
                val sequence = (detail as StatisticsSeriesDetail.Sequence).statistics
                shortDuration(sequence.totalPauseIdleDuration)
            }
            DetailSeriesMetric.PAUSE_AVERAGE -> {
                val sequence = (detail as StatisticsSeriesDetail.Sequence).statistics
                averageDuration(sequence.averagePauseIdleMilliseconds)
            }
            else -> durationMetric(detail.fact({ durations }, { activeDurations }), metric, locale, noSamples)
        }
    val label = if (detail is StatisticsSeriesDetail.Sequence) metric.sequenceLabel else metric.activityLabel
    return stringResource(label, "") to (value ?: unavailable)
}

@Composable
private fun durationMetric(
    distribution: DurationDistribution,
    metric: DetailSeriesMetric,
    locale: Locale,
    noSamples: String,
): String? =
    when (metric) {
        DetailSeriesMetric.DURATION_SAMPLES -> statisticsCount(distribution.sampleCount, locale)
        DetailSeriesMetric.DURATION_TOTAL ->
            if (distribution.sampleCount == 0L) noSamples else shortDuration(distribution.total)
        DetailSeriesMetric.DURATION_AVERAGE -> averageDuration(distribution.averageMilliseconds)
        DetailSeriesMetric.DURATION_MEDIAN -> averageDuration(distribution.medianMilliseconds)
        DetailSeriesMetric.DURATION_MINIMUM -> distribution.minimum?.let { shortDuration(it) }
        DetailSeriesMetric.DURATION_MAXIMUM -> distribution.maximum?.let { shortDuration(it) }
        else -> error("Expected a duration metric, found $metric")
    }

@Composable
private fun averageDuration(value: ExactValue?): String? = value?.let { statisticsAverageDuration(it) }

private fun performed(
    value: Instant?,
    locale: Locale,
): String? =
    value?.let {
        DateTimeFormatter
            .ofLocalizedDateTime(FormatStyle.MEDIUM)
            .withLocale(locale)
            .withZone(ZoneId.systemDefault())
            .format(it)
    }
