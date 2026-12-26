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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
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
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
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
    HEADER,
    STATUS,
    PERIOD,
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
            if (kindFilter == LibraryKindFilter.ALL) {
                overview
            } else {
                overview?.copy(
                    series =
                        overview.series.filter { row ->
                            val isSequence = row.series.kind == StatisticsSeriesKind.SEQUENCE
                            isSequence == (kindFilter == LibraryKindFilter.SEQUENCES)
                        },
                )
            }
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
                item(StatisticsOverviewItem.HEADER) {
                    StatisticsHeader(
                        null,
                        "statistics",
                        admission,
                        onRefresh,
                        focus.otherTarget().focusGroup(),
                    )
                }
                item(StatisticsOverviewItem.STATUS) {
                    OverviewStatus(state.load, periodDescription, admission, focus, onRetry)
                }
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
                if (visibleOverview != null) {
                    item(StatisticsOverviewItem.GLOBAL) { GlobalMetrics(visibleOverview.global) }
                    item(StatisticsOverviewItem.SERIES_HEADING) {
                        SeriesFilter(kindFilter) { kindFilter = it }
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
internal fun StatisticsHeader(
    title: Int?,
    tag: String,
    admission: StatisticsActionAdmission,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        if (title != null) {
            Text(
                stringResource(title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            StatisticsTextButton(admission, onRefresh, Modifier.testTag("$tag-refresh")) {
                Text(stringResource(R.string.statistics_refresh))
            }
        }
    }
}

@Composable
internal fun StatisticsResultStatus(
    message: Int,
    periodDescription: String,
    modifier: Modifier,
) {
    Text(
        stringResource(message),
        modifier.semantics {
            liveRegion = LiveRegionMode.Polite
            stateDescription = periodDescription
        },
        color =
            if (message == R.string.statistics_failure) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onBackground
            },
    )
}

@Composable
private fun OverviewStatus(
    load: StatisticsLoadState,
    periodDescription: String,
    admission: StatisticsActionAdmission,
    focus: StatisticsOverviewFocus,
    onRetry: () -> Unit,
) {
    val (label, tag) =
        when (load) {
            StatisticsLoadState.Loading -> R.string.statistics_loading to "statistics-loading"
            StatisticsLoadState.Failure -> R.string.statistics_failure to "statistics-failure"
            is StatisticsLoadState.Empty -> R.string.statistics_empty to "statistics-empty"
            is StatisticsLoadState.Content -> R.string.statistics_loaded to "statistics-content"
        }
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        StatisticsResultStatus(
            label,
            periodDescription,
            focus
                .target(StatisticsOverviewFocusAnchor.STATUS)
                .focusable()
                .testTag(tag),
        )
        if (load == StatisticsLoadState.Failure) {
            StatisticsSecondaryButton(
                admission,
                onRetry,
                focus.target(StatisticsOverviewFocusAnchor.RETRY).testTag("statistics-retry"),
            ) { Text(stringResource(R.string.statistics_retry)) }
        }
    }
}

@Composable
private fun GlobalMetrics(global: GlobalStatistics) {
    val locale = LocalConfiguration.current.locales[0]
    Card(Modifier.fillMaxWidth().testTag("statistics-global")) {
        Column(
            Modifier.padding(MaterialTheme.spacing.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        ) {
            Text(
                stringResource(R.string.statistics_global_title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            Metric(R.string.statistics_tracked_time, statisticsDuration(global.totalTrackedDuration, locale))
            Metric(R.string.statistics_top_level_executions, statisticsCount(global.topLevelExecutionCount, locale))
            Metric(R.string.statistics_active_days, statisticsCount(global.activeDayCount, locale))
            Metric(
                R.string.statistics_average_per_active_day,
                global.averageTrackedMillisecondsPerActiveDay?.let { statisticsAverageDuration(it, locale) }
                    ?: stringResource(R.string.statistics_unavailable),
            )
            Metric(
                R.string.statistics_sequence_pause_idle,
                statisticsDuration(global.totalSequencePauseIdleDuration, locale),
            )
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
    val kind =
        when (series.kind) {
            StatisticsSeriesKind.ACTIVITY -> R.string.statistics_kind_activity
            StatisticsSeriesKind.SEQUENCE -> R.string.statistics_kind_sequence
            StatisticsSeriesKind.ONE_OFF_BUCKET -> R.string.statistics_kind_one_off
        }
    val oneOff = series.kind == StatisticsSeriesKind.ONE_OFF_BUCKET
    val modifier =
        Modifier
            .fillMaxWidth()
            .testTag("statistics-series-${series.id.value}")
            .then(focus.target(series.id))
            .semantics(mergeDescendants = true) { stateDescription = periodDescription }
    val content: @Composable () -> Unit = {
        Column(
            Modifier.padding(MaterialTheme.spacing.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (!oneOff) Text(stringResource(kind))
            Text(stringResource(sourceLabel(series.sourceState)))
            Metric(R.string.statistics_executions, statisticsCount(summary.executionCount, locale))
            Metric(
                R.string.statistics_duration_total,
                if (summary.durationSampleCount == 0L) {
                    stringResource(R.string.statistics_no_duration_samples)
                } else {
                    statisticsDuration(summary.totalDuration, locale)
                },
            )
            Metric(
                R.string.statistics_duration_average,
                summary.averageDurationMilliseconds?.let { statisticsAverageDuration(it, locale) }
                    ?: stringResource(R.string.statistics_unavailable),
            )
            Metric(R.string.statistics_active_days, statisticsCount(summary.activeDayCount, locale))
        }
    }
    if (oneOff) {
        Card(modifier.focusable()) { content() }
    } else {
        val action = admission.action { onOpenSeries(series.id, period) }
        Card(
            onClick = { action() },
            modifier =
                modifier
                    .semantics { role = Role.Button }
                    .statisticsActionSemantics(action),
            enabled = admission.isCurrent(),
        ) { content() }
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
    Column(
        modifier.clearAndSetSemantics {
            text =
                androidx.compose.ui.text
                    .AnnotatedString("$name: $value")
        },
    ) {
        Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SeriesFilter(
    selectedKind: LibraryKindFilter,
    change: (LibraryKindFilter) -> Unit,
) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        LibraryKindFilter.entries.forEach { kind ->
            val label =
                when (kind) {
                    LibraryKindFilter.ALL -> R.string.library_filter_all
                    LibraryKindFilter.ACTIVITIES -> R.string.library_filter_activities
                    LibraryKindFilter.SEQUENCES -> R.string.library_filter_sequences
                }
            TextButton(
                onClick = { change(kind) },
                modifier = Modifier.semantics { selected = kind == selectedKind },
                colors =
                    ButtonDefaults.textButtonColors(
                        containerColor =
                            if (kind ==
                                selectedKind
                            ) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                Color.Transparent
                            },
                    ),
            ) {
                Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
