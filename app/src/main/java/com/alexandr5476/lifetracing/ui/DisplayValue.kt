package com.alexandr5476.lifetracing.ui

import androidx.annotation.StringRes
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle

/** Keep the short printed value together with its localized reading for accessibility. */
internal data class DisplayValue(
    val visible: String,
    val spoken: String = visible,
)

@Composable
internal fun DisplayValue.formatted(
    @StringRes label: Int,
) = DisplayValue(stringResource(label, visible), stringResource(label, spoken))

@Composable
@Suppress("FunctionNaming")
internal fun ValueText(
    value: DisplayValue,
    style: TextStyle = LocalTextStyle.current,
) {
    Text(
        value.visible,
        modifier = Modifier.semantics { contentDescription = value.spoken },
        style = style,
    )
}

/** Give a group of Text nodes one reading that can merge with a surrounding heading and actions. */
internal fun Modifier.spokenText(value: String): Modifier = clearAndSetSemantics { text = AnnotatedString(value) }

/** Keep the printed label for layout, selection and search. Its control already supplies the complete reading. */
internal fun Modifier.describedByParent(described: Boolean = true): Modifier =
    if (described) semantics { hideFromAccessibility() } else this
