@file:Suppress(
    "FunctionNaming",
    "LongMethod",
    "MagicNumber",
    "MaxLineLength",
    "CyclomaticComplexMethod",
    "TooManyFunctions",
    "LongParameterList",
)

package com.alexandr5476.lifetracing.statistics

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.GlobalStatistics
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.StatisticsPeriod
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.StatisticsSeriesKind
import com.alexandr5476.lifetracing.domain.StatisticsSeriesPeriodSummary
import com.alexandr5476.lifetracing.domain.StatisticsSeriesSourceState
import com.alexandr5476.lifetracing.domain.StatisticsSeriesSummary
import com.alexandr5476.lifetracing.ui.components.CatalogKindSelector
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.shortDuration
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.io.Serializable

@Composable
internal fun StatisticsRoute(
    controller: StatisticsController,
    onOpenSeries: (StatisticsSeriesId, StatisticsPeriod) -> Unit = { _, _ -> },
    isRouteVisible: Boolean = true,
    ownsRoute: () -> Boolean = { true },
    returnFocus: StatisticsOverviewReturnFocus = remember { StatisticsOverviewReturnFocus() },
    onBack: () -> Unit,
) {
    val state by controller.state.collectAsState()
    PendingScreenRead(state.load == StatisticsLoadState.Loading)
    val admission = rememberStatisticsActionAdmission(state, { controller.state.value }, isRouteVisible, ownsRoute)
    val exit = {
        onBack()
        if (!ownsRoute()) admission.revoke()
    }
    val back = admission.action(onClick = exit)
    BackHandler(enabled = admission.isCurrent()) { back() }
    StatisticsScreen(
        state,
        controller::selectPeriod,
        controller::retry,
        exit,
        controller::refresh,
        { id, period ->
            onOpenSeries(id, period)
            if (!ownsRoute()) {
                returnFocus.series = id
                admission.revoke()
            }
        },
        admission,
        returnFocus,
    )
}

/** Bundle-compatible lazy identity backed by the canonical typed Series ID. */
internal data class StatisticsSeriesItemKey(
    val id: StatisticsSeriesId,
) : Serializable {
    private companion object {
        const val serialVersionUID = 1L
    }
}

internal enum class StatisticsOverviewItem {
    PERIOD,
    STATUS,
    GLOBAL,
    SERIES_HEADING,
}

@Composable
internal fun StatisticsScreen(
    state: StatisticsPresentationState,
    onSelectPeriod: (StatisticsPeriod) -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit = {},
    onRefresh: () -> Unit = onRetry,
    onOpenSeries: (StatisticsSeriesId, StatisticsPeriod) -> Unit = { _, _ -> },
    admission: StatisticsActionAdmission = rememberStatisticsActionAdmission(state, { state }),
    returnFocus: StatisticsOverviewReturnFocus = remember { StatisticsOverviewReturnFocus() },
) {
    val appliedPeriod = state.selectedPeriod
    var kindFilter by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableStateOf(LibraryKindFilter.ALL)
    }
    val editor = remember(appliedPeriod) { StatisticsPeriodEditor(appliedPeriod) }
    val periodFocus = remember { StatisticsPeriodFocus() }
    val listState = rememberLazyListState()
    val focus = remember { StatisticsOverviewFocus() }
    val overview =
        when (val load = state.load) {
            is StatisticsLoadState.Content -> load.overview
            is StatisticsLoadState.Empty -> load.overview
            else -> null
        }
    val visibleOverview =
        remember(overview, kindFilter) {
            overview?.copy(series = overview.series.rowsForPeriod(kindFilter))
        }
    RestoreStatisticsOverviewFocus(state, visibleOverview, admission, listState, focus, returnFocus)
    androidx.activity.compose.BackHandler(enabled = admission.isCurrent(), onBack = onBack)
    val periodDescription = statisticsPeriodDescription(appliedPeriod)
    val oneOffName = stringResource(R.string.statistics_kind_one_off)
    val duplicateOrdinals =
        remember(overview, oneOffName) {
            buildMap {
                overview
                    ?.series
                    .orEmpty()
                    .groupBy { it.series.overviewDisplayName(oneOffName) }
                    .values
                    .filter { it.size > 1 }
                    .forEach { group ->
                        group.sortedBy { it.series.id.value }.forEachIndexed { index, row ->
                            put(
                                row.series.id,
                                index + 1,
                            )
                        }
                    }
            }
        }
    LifeTracingAccessibleTargets {
        Surface(color = MaterialTheme.colorScheme.background) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().testTag("statistics-list"),
                contentPadding = PaddingValues(MaterialTheme.spacing.large),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
            ) {
                item(StatisticsOverviewItem.PERIOD) {
                    StatisticsPeriodControls(
                        editor,
                        periodFocus,
                        admission,
                        "statistics",
                        onSelectPeriod,
                        focus.otherTarget().focusGroup(),
                    )
                }
                item(StatisticsOverviewItem.STATUS) {
                    OverviewStatus(state.load, periodDescription, admission, focus, onRetry, onRefresh)
                }
                if (visibleOverview != null) {
                    item(StatisticsOverviewItem.GLOBAL) { GlobalMetrics(visibleOverview.global) }
                    item(StatisticsOverviewItem.SERIES_HEADING) {
                        CatalogKindSelector(kindFilter, enabled = admission.isCurrent()) { next ->
                            admission.run(true) { kindFilter = next }
                        }
                    }
                    items(
                        visibleOverview.series,
                        key = { StatisticsSeriesItemKey(it.series.id) },
                    ) { row ->
                        val name = row.series.overviewDisplayName(oneOffName)
                        val title =
                            duplicateOrdinals[row.series.id]?.let { ordinal ->
                                stringResource(R.string.statistics_detail_duplicate_name, name, ordinal)
                            } ?: name
                        SeriesRow(row, title, appliedPeriod, periodDescription, admission, focus, onOpenSeries)
                    }
                }
            }
        }
    }
}

@Composable
internal fun StatisticsResultStatus(
    message: Int,
    periodDescription: String,
    modifier: Modifier,
    action: @Composable () -> Unit,
) {
    val failure = message == R.string.statistics_failure
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(message),
            Modifier.weight(1f).then(modifier).semantics {
                liveRegion = LiveRegionMode.Polite
                stateDescription = periodDescription
                heading()
            },
            style = MaterialTheme.typography.titleMedium,
            color = if (failure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
        )
        action()
    }
}

@Composable
internal fun StatisticsRefresh(
    admission: StatisticsActionAdmission,
    failure: Boolean,
    tag: String,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    if (failure) {
        StatisticsSecondaryButton(admission, onClick, modifier.testTag("$tag-retry")) {
            Text(stringResource(R.string.statistics_retry))
        }
    } else {
        StatisticsTextButton(admission, onClick, modifier.testTag("$tag-refresh")) {
            Text(stringResource(R.string.statistics_refresh))
        }
    }
}

@Composable
private fun OverviewStatus(
    load: StatisticsLoadState,
    periodDescription: String,
    admission: StatisticsActionAdmission,
    focus: StatisticsOverviewFocus,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
) {
    val (label, tag) =
        when (load) {
            StatisticsLoadState.Loading -> R.string.statistics_loading to "statistics-loading"
            StatisticsLoadState.Failure -> R.string.statistics_failure to "statistics-failure"
            is StatisticsLoadState.Empty -> R.string.statistics_empty to "statistics-empty"
            is StatisticsLoadState.Content -> R.string.statistics_global_title to "statistics-content"
        }
    val failure = load == StatisticsLoadState.Failure
    StatisticsResultStatus(
        label,
        periodDescription,
        focus.target(StatisticsOverviewFocusAnchor.STATUS).focusable().testTag(tag),
    ) {
        StatisticsRefresh(
            admission,
            failure,
            "statistics",
            if (failure) focus.target(StatisticsOverviewFocusAnchor.RETRY) else focus.otherTarget(),
            if (failure) onRetry else onRefresh,
        )
    }
}

@Composable
private fun GlobalMetrics(global: GlobalStatistics) {
    val locale = LocalConfiguration.current.locales[0]
    RecordList(Modifier.testTag("statistics-global")) {
        Metric(R.string.statistics_tracked_time, shortDuration(global.totalTrackedDuration))
        Metric(R.string.statistics_top_level_executions, statisticsCount(global.topLevelExecutionCount, locale))
        Metric(R.string.statistics_active_days, statisticsCount(global.activeDayCount, locale))
        if (global.activeDayCount > 1) {
            global.averageTrackedMillisecondsPerActiveDay?.let {
                Metric(R.string.statistics_average_per_active_day, statisticsAverageDuration(it))
            }
        }
        if (!global.totalSequencePauseIdleDuration.isZero) {
            Metric(R.string.statistics_sequence_pause_idle, shortDuration(global.totalSequencePauseIdleDuration))
        }
    }
}

@Composable
private fun SeriesRow(
    summary: StatisticsSeriesPeriodSummary,
    title: String,
    period: StatisticsPeriod,
    periodDescription: String,
    admission: StatisticsActionAdmission,
    focus: StatisticsOverviewFocus,
    onOpenSeries: (StatisticsSeriesId, StatisticsPeriod) -> Unit,
) {
    val series = summary.series
    val locale = LocalConfiguration.current.locales[0]
    val oneOff = series.kind == StatisticsSeriesKind.ONE_OFF_BUCKET
    val modifier =
        Modifier
            .fillMaxWidth()
            .testTag("statistics-series-${series.id.value}")
            .then(focus.target(series.id))
            .semantics(mergeDescendants = true) { stateDescription = periodDescription }
    val action = admission.action { onOpenSeries(series.id, period) }
    RecordList(
        modifier =
            if (oneOff) {
                modifier.focusable()
            } else {
                modifier
                    .semantics {
                        role = Role.Button
                    }.statisticsActionSemantics(action)
            },
        onClick =
            if (oneOff) {
                null
            } else {
                { action() }
            },
        enabled = admission.isCurrent(),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        SeriesSource(series)
        Metric(R.string.statistics_executions, statisticsCount(summary.executionCount, locale))
        val samples = summary.samples
        if (!samples.hasExecutions) return@RecordList
        Metric(
            R.string.statistics_duration_total,
            if (summary.durationSampleCount == 0L) {
                stringResource(R.string.statistics_no_duration_samples)
            } else {
                shortDuration(summary.totalDuration)
            },
        )
        if (samples.hasDistribution) {
            summary.averageDurationMilliseconds?.let {
                Metric(R.string.statistics_duration_average, statisticsAverageDuration(it))
            }
        }
        Metric(R.string.statistics_active_days, statisticsCount(summary.activeDayCount, locale))
    }
}

@Composable
internal fun SeriesSource(
    series: StatisticsSeriesSummary,
    detailed: Boolean = false,
) {
    val kind =
        when (series.kind) {
            StatisticsSeriesKind.ACTIVITY -> R.string.statistics_kind_activity
            StatisticsSeriesKind.SEQUENCE -> R.string.statistics_kind_sequence
            StatisticsSeriesKind.ONE_OFF_BUCKET -> null
        }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        if (kind != null) {
            val type = stringResource(kind)
            Text(
                if (detailed) stringResource(R.string.statistics_detail_kind, type) else type,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (detailed || series.sourceState != StatisticsSeriesSourceState.ACTIVE_SOURCE) {
            Text(stringResource(sourceLabel(series.sourceState)), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun StatisticsSeriesSummary.overviewDisplayName(oneOffName: String): String =
    if (kind == StatisticsSeriesKind.ONE_OFF_BUCKET) oneOffName else displayName

private fun sourceLabel(state: StatisticsSeriesSourceState) =
    when (state) {
        StatisticsSeriesSourceState.ACTIVE_SOURCE -> R.string.statistics_source_active
        StatisticsSeriesSourceState.ARCHIVED_SOURCE -> R.string.statistics_source_archived
        StatisticsSeriesSourceState.NO_CURRENT_SOURCE -> R.string.statistics_source_missing
        StatisticsSeriesSourceState.SYSTEM_ONE_OFF -> R.string.statistics_source_system
    }

@Composable
private fun Metric(
    label: Int,
    value: String,
) {
    StatisticsMetric(stringResource(label, ""), value)
}

@Composable
internal fun StatisticsMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val name = label.trimEnd().trimEnd(':')
    FlowRow(
        modifier.fillMaxWidth().clearAndSetSemantics {
            text =
                androidx.compose.ui.text
                    .AnnotatedString("$name: $value")
        },
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}
