@file:Suppress("FunctionNaming", "LongParameterList", "TooManyFunctions")

package com.alexandr5476.lifetracing.statistics

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.CountRatio
import com.alexandr5476.lifetracing.domain.NumberFieldStatistics
import com.alexandr5476.lifetracing.domain.StatisticsCategoryOptionId
import com.alexandr5476.lifetracing.domain.StatisticsFieldDetail
import com.alexandr5476.lifetracing.ui.components.RecordList
import java.math.BigInteger
import java.util.Locale

@Composable
internal fun FieldContent(
    row: DetailFieldRow.Field,
    focus: StatisticsOverviewFocus,
    admission: StatisticsActionAdmission,
) {
    val name = fieldContext(row)
    val field = row.detail
    val type = stringResource(fieldTypeLabel(field))
    val context = stringResource(R.string.statistics_detail_field_context, name, type)
    RecordList {
        Text(
            context,
            detailReadTarget(focus, row.key, admission)
                .testTag("statistics-field-${row.key.tag}")
                .semantics {
                    heading()
                    this[DetailFieldIdentity] = field.field.id
                },
            style = MaterialTheme.typography.titleSmall,
        )
        FieldMetrics(row.key, context, field, focus, admission)
    }
}

@Composable
private fun FieldMetrics(
    fieldKey: DetailFieldKey,
    context: String,
    field: StatisticsFieldDetail,
    focus: StatisticsOverviewFocus,
    admission: StatisticsActionAdmission,
) {
    val locale = LocalConfiguration.current.locales[0]
    for (metric in field.displayMetrics()) {
        val target = DetailFieldMetricKey(fieldKey, metric)
        key(target) {
            val modifier = detailReadTarget(focus, target, admission, context)
            Text(
                field.describe(metric, locale),
                if (metric == FieldMetric.OPTIONS) modifier.semantics { heading() } else modifier,
            )
        }
    }
}

@Composable
private fun StatisticsFieldDetail.describe(
    metric: FieldMetric,
    locale: Locale,
): String =
    when (this) {
        is StatisticsFieldDetail.Text -> stringResource(metric.label)
        is StatisticsFieldDetail.Category ->
            when (metric) {
                FieldMetric.OPTIONS -> stringResource(metric.label)
                else -> sampleMetric(metric, statistics.coverage, statistics.missingCount, locale)
            }
        is StatisticsFieldDetail.Number ->
            when (metric) {
                FieldMetric.COVERAGE, FieldMetric.MISSING ->
                    sampleMetric(metric, statistics.coverage, statistics.missingCount, locale)
                FieldMetric.UNIT -> stringResource(metric.label, requireNotNull(field.unit))
                FieldMetric.PRECISION -> {
                    val precision = field.displayPrecision
                    val label = if (precision == null) R.string.statistics_detail_default_precision else metric.label
                    stringResource(label, (precision ?: DETAIL_NUMBER_STORAGE_SCALE).toString())
                }
                else -> stringResource(metric.label, statistics.quantity(metric, locale))
            }
    }

@Composable
private fun sampleMetric(
    metric: FieldMetric,
    coverage: CountRatio,
    missing: Long,
    locale: Locale,
): String {
    val value =
        when (metric) {
            FieldMetric.COVERAGE -> ratioText(coverage, locale)
            FieldMetric.MISSING -> statisticsCount(missing, locale)
            else -> error("Not a field sample count")
        }
    return stringResource(metric.label, value)
}

@Composable
private fun NumberFieldStatistics.quantity(
    metric: FieldMetric,
    locale: Locale,
): String {
    val precision = field.displayPrecision
    val value =
        when (metric) {
            FieldMetric.TOTAL ->
                values.totalScaled.takeIf { values.sampleCount > 0 }?.let {
                    statisticsScaledInteger(
                        it,
                        locale,
                    )
                }
            FieldMetric.AVERAGE -> values.averageScaled?.let { statisticsScaledExact(it, precision, locale) }
            FieldMetric.MEDIAN -> values.medianScaled?.let { statisticsScaledExact(it, precision, locale) }
            FieldMetric.MINIMUM -> values.minimumScaled?.let { statisticsScaledInteger(BigInteger.valueOf(it), locale) }
            FieldMetric.MAXIMUM -> values.maximumScaled?.let { statisticsScaledInteger(BigInteger.valueOf(it), locale) }
            else -> error("Not a numeric field quantity")
        } ?: return stringResource(R.string.statistics_unavailable)
    val unit = field.unit
    return if (unit.isNullOrBlank()) value else stringResource(R.string.statistics_detail_number_unit, value, unit)
}

@Composable
internal fun CategoryContent(
    row: DetailFieldRow.Option,
    focus: StatisticsOverviewFocus,
    admission: StatisticsActionAdmission,
) {
    val option = row.value
    val locale = LocalConfiguration.current.locales[0]
    val provenance =
        when (option.id) {
            is StatisticsCategoryOptionId.ActivitySource -> R.string.statistics_category_activity_source
            is StatisticsCategoryOptionId.SequenceSource -> R.string.statistics_category_sequence_source
            is StatisticsCategoryOptionId.SnapshotFallback -> R.string.statistics_category_snapshot_source
        }
    val label =
        if (row.duplicateLabel) {
            stringResource(R.string.statistics_detail_duplicate_name, option.displayLabel, row.ordinal)
        } else {
            option.displayLabel
        }
    val context =
        stringResource(R.string.statistics_category_context, fieldContext(row.owner), stringResource(provenance))
    Text(
        stringResource(
            R.string.statistics_category_recorded_share,
            label,
            ratioText(option.recordedShare, locale),
        ),
        detailReadTarget(focus, row.key, admission, context)
            .testTag("statistics-category-${row.key.field.tag}-${row.key.optionTag}")
            .semantics {
                this[DetailFieldIdentity] = row.owner.detail.field.id
                this[DetailOptionIdentity] = option.id
            },
    )
}

@Composable
private fun ratioText(
    value: CountRatio,
    locale: Locale,
): String {
    val percent = statisticsPercent(value, locale) ?: stringResource(R.string.statistics_unavailable)
    return stringResource(
        R.string.statistics_detail_ratio,
        statisticsCount(value.numerator, locale),
        statisticsCount(value.denominator, locale),
        percent,
    )
}

@Composable
private fun fieldContext(row: DetailFieldRow.Field): String {
    val field = row.detail.field
    return if (row.duplicateName) {
        stringResource(R.string.statistics_detail_duplicate_name, field.displayName, row.ordinal)
    } else {
        field.displayName
    }
}

private fun fieldTypeLabel(field: StatisticsFieldDetail): Int =
    when (field) {
        is StatisticsFieldDetail.Number -> R.string.statistics_detail_number_field
        is StatisticsFieldDetail.Category -> R.string.statistics_detail_category_field
        is StatisticsFieldDetail.Text -> R.string.statistics_detail_text_field
    }
