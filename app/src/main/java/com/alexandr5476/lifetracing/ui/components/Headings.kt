@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.isSpecified
import com.alexandr5476.lifetracing.ui.theme.spacing

/** The app language can differ from Android's default. Keep the original string for speech and search. */
@Composable
internal fun TextStyle.readableWords(text: String? = null): TextStyle {
    val language = LocalConfiguration.current.locales[0].toLanguageTag()
    // Balance even without a dictionary. Prefer spaces to inserting hyphens into short phrases.
    val isolatedWord = text != null && text.none(Char::isWhitespace)
    return remember(this, language, isolatedWord) {
        copy(
            localeList = LocaleList(Locale(language)),
            lineBreak = LineBreak.Heading,
            hyphens = if (isolatedWord) Hyphens.Auto else Hyphens.None,
        )
    }
}

/** Fixed titles and titles that scroll with a long form use the same visual and accessibility role. */
@Composable
internal fun DialogHeading(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable () -> Unit,
) {
    Box(modifier.semantics(mergeDescendants = true) { heading() }) {
        ProvideTextStyle(MaterialTheme.typography.headlineSmall.readableWords(title), content)
    }
}

/** Navigation and focus belong to the host. A heading alone has no click action. */
@Composable
internal fun ScreenHeading(
    title: String,
    modifier: Modifier = Modifier,
) = Heading(title, MaterialTheme.typography.headlineSmall, modifier, MaterialTheme.colorScheme.onSurface)

@Composable
internal fun ItemHeading(
    title: String,
    modifier: Modifier = Modifier,
) = Heading(title, MaterialTheme.typography.titleLarge, modifier)

@Composable
internal fun SectionHeading(
    title: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) = Heading(title, MaterialTheme.typography.titleMedium, modifier, color)

@Composable
private fun Heading(
    title: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    Text(title, modifier.semantics { heading() }, style = style.readableWords(title), color = color)
}

/**
 * Keep whole words beside the action when possible. A catalogue can reserve a minimum
 * reading width for long names and keep its icon group together at its natural size.
 */
@Composable
internal fun AdaptiveActionRow(
    label: @Composable () -> Unit,
    gap: Dp = MaterialTheme.spacing.small,
    readingWidth: Dp = Dp.Unspecified,
    actions: @Composable () -> Unit,
) {
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Box { label() }
            Box { actions() }
        },
    ) { (caption, controls), bounds ->
        val spacing = gap.roundToPx()
        val loose = bounds.copy(minWidth = 0, minHeight = 0)
        val available =
            if (readingWidth.isSpecified) {
                bounds.maxWidth
            } else {
                bounds.maxWidth -
                    caption.minIntrinsicWidth(Int.MAX_VALUE) -
                    spacing
            }
        val actionSpace =
            if (available < bounds.maxWidth && controls.minIntrinsicWidth(Int.MAX_VALUE) <= available) {
                loose.copy(maxWidth = available)
            } else {
                loose
            }
        val buttons = controls.measure(actionSpace)
        val remaining = if (buttons.width == 0) bounds.maxWidth else bounds.maxWidth - buttons.width - spacing
        val stacked =
            if (readingWidth.isSpecified) {
                remaining < (readingWidth * fontScale).roundToPx() &&
                    caption.maxIntrinsicWidth(Int.MAX_VALUE) > remaining
            } else {
                buttons.width > 0 && buttons.width > available
            }
        val labelWidth = if (stacked) bounds.maxWidth else remaining
        val title = caption.measure(loose.copy(minWidth = labelWidth, maxWidth = labelWidth))
        val height = if (stacked) title.height + spacing + buttons.height else maxOf(title.height, buttons.height)
        layout(bounds.maxWidth, bounds.constrainHeight(height)) {
            title.placeRelative(0, if (stacked) 0 else (height - title.height) / 2)
            buttons.placeRelative(
                bounds.maxWidth - buttons.width,
                if (stacked) title.height + spacing else (height - buttons.height) / 2,
            )
        }
    }
}
