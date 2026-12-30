@file:Suppress("FunctionNaming") // Jetpack Compose uses PascalCase for content functions.

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.domain.RecordedTime
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.ui.describedByParent
import com.alexandr5476.lifetracing.ui.theme.spacing

internal enum class RecordStyle { STANDARD, SELECTED, ACTIVE, UPCOMING, INFO, NOTICE, ERROR }

@Composable
private fun RecordStyle.background(): Color =
    with(MaterialTheme.colorScheme) {
        when (this@background) {
            RecordStyle.STANDARD -> surfaceContainerLow
            RecordStyle.SELECTED, RecordStyle.UPCOMING -> surfaceContainer
            RecordStyle.ACTIVE -> primaryContainer
            RecordStyle.INFO -> secondaryContainer
            RecordStyle.NOTICE -> tertiaryContainer
            RecordStyle.ERROR -> errorContainer
        }
    }

@Composable
internal fun RecordList(
    modifier: Modifier = Modifier,
    style: RecordStyle = RecordStyle.STANDARD,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val surface = modifier.fillMaxWidth().semantics { isTraversalGroup = true }
    val border =
        if (style == RecordStyle.SELECTED) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        }
    val colors =
        CardDefaults.cardColors(
            containerColor = style.background(),
        )
    val elevation = CardDefaults.cardElevation(0.dp)
    val body: @Composable ColumnScope.() -> Unit = {
        Column(
            Modifier.padding(horizontal = MaterialTheme.spacing.large, vertical = MaterialTheme.spacing.small),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
            content = content,
        )
    }
    if (onClick == null) {
        Card(surface, border = border, colors = colors, elevation = elevation, content = body)
    } else {
        Card(onClick, surface, enabled, border = border, colors = colors, elevation = elevation, content = body)
    }
}

@Composable
internal fun RecordLabel(
    title: String,
    comment: String?,
    supporting: String? = null,
    titleModifier: Modifier = Modifier,
    reading: RecordReading = RecordReading.FULL,
) {
    RecordedResult(title, comment, null, supporting).Label(titleModifier, reading)
}

@Composable
private fun RecordedResult.Label(
    titleModifier: Modifier = Modifier,
    reading: RecordReading = RecordReading.ON_PARENT,
) {
    val identity = Modifier.describedByParent(reading != RecordReading.FULL)
    Text(title, identity.then(titleModifier), style = MaterialTheme.typography.titleSmall.readableWords(title))
    val facts = Modifier.describedByParent(reading == RecordReading.ON_PARENT)
    highlight?.let {
        Text(it, facts, style = MaterialTheme.typography.labelLarge.readableWords(it))
    }
    comment?.takeIf(String::isNotBlank)?.let {
        val paragraph = MaterialTheme.typography.bodySmall.readableWords(it)
        val compact = paragraph.copy(lineHeight = paragraph.fontSize * 1.28f, lineBreak = LineBreak.Paragraph)
        Text(it, facts, style = compact)
    }
    supporting?.takeIf(String::isNotBlank)?.let {
        Text(it, identity, style = MaterialTheme.typography.labelMedium.readableWords(it))
    }
}

/** A surrounding button may already identify the execution or read the entire record. */
internal enum class RecordReading { FULL, FACTS_ONLY, ON_PARENT }

@Composable
internal fun CompletedContent(
    root: CompletedHistoryRoot,
    modifier: Modifier = Modifier,
    reading: RecordReading = RecordReading.FULL,
) {
    val status =
        if (root is CompletedSequenceHistoryRoot && root.status == SequenceExecutionStatus.ENDED_EARLY) {
            stringResource(R.string.daily_ended_early)
        } else {
            null
        }
    CompletedContent(
        RecordedResult(
            root.title,
            root.shortComment,
            root.recordedTime(),
            status,
            (root as? CompletedActivityHistoryRoot)?.highlight?.displayText(),
        ),
        modifier,
        reading,
    )
}

private val sideBySideWidth = 272.dp
private const val TIME_SHARE = 0.44f

internal data class RecordedResult(
    val title: String,
    val comment: String?,
    val time: RecordedTime?,
    val supporting: String? = null,
    val highlight: String? = null,
    val spokenHighlight: String? = null,
)

@Composable
internal fun CompletedContent(
    result: RecordedResult,
    modifier: Modifier = Modifier,
    reading: RecordReading = RecordReading.FULL,
) {
    val (title, comment, time) = result
    val supporting = result.supporting
    val description =
        if (reading == RecordReading.ON_PARENT) {
            null
        } else {
            listOfNotNull(
                title.takeIf { reading == RecordReading.FULL },
                result.spokenHighlight ?: result.highlight,
                comment,
                supporting,
                time?.let { spokenTime(it) },
            ).filter(String::isNotBlank).joinToString(". ").takeIf(String::isNotBlank)
        }
    val row = if (description != null) modifier.semantics { contentDescription = description } else modifier
    BoxWithConstraints(
        row
            .fillMaxWidth()
            .heightIn(
                min = LocalMinimumInteractiveComponentSize.current,
            ).padding(vertical = MaterialTheme.spacing.small),
        contentAlignment = Alignment.CenterStart,
    ) {
        val space = MaterialTheme.spacing.small
        if (time == null || maxWidth < sideBySideWidth * LocalDensity.current.fontScale) {
            Column {
                result.Label()
                if (time != null) TimeContent(time, inline = true)
            }
        } else {
            val maxTimeWidth = maxWidth * TIME_SHARE
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(space),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    Modifier.weight(1f),
                ) { result.Label() }
                Column(Modifier.widthIn(max = maxTimeWidth), horizontalAlignment = Alignment.End) {
                    TimeContent(time, inline = false)
                }
            }
        }
    }
}
