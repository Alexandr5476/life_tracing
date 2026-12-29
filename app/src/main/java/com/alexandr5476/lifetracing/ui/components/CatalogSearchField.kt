package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.describedByParent

@Composable
@Suppress("FunctionNaming")
internal fun CatalogSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val hint = stringResource(R.string.library_search_hint)
    val query = remember { CatalogQuery(value) }
    val notify by rememberUpdatedState(onValueChange)
    SideEffect { query.receive(value) }
    LaunchedEffect(query) {
        snapshotFlow { query.field.text.toString() }.collect { text -> query.publish(text, notify) }
    }
    BasicTextField(
        state = query.field,
        enabled = enabled,
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(showKeyboardOnFocus = false),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = modifier.fillMaxWidth().semantics { contentDescription = hint },
        decorator = { input ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = LocalMinimumInteractiveComponentSize.current)
                    .padding(vertical = 4.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.field.text.isEmpty()) {
                    Text(
                        hint,
                        Modifier.describedByParent(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                input()
            }
        },
    )
}

// Android owns the edit buffer, selection and composing range. A search result may acknowledge
// an older query while the user is already typing the next one.
private class CatalogQuery(
    initial: String,
) {
    val field = TextFieldState(initial)
    private val pending = ArrayDeque<String>()
    private var published = initial
    private var received = initial

    fun publish(
        text: String,
        notify: (String) -> Unit,
    ) {
        if (text != published) {
            published = text
            pending.addLast(text)
            notify(text)
        }
    }

    fun receive(text: String) {
        if (text == received) return
        received = text
        when {
            text == published -> pending.clear()
            text in pending -> {
                while (pending.removeFirst() != text) {
                    // Earlier edits have also been acknowledged.
                }
            }
            else -> {
                pending.clear()
                published = text
                field.setTextAndPlaceCursorAtEnd(text)
            }
        }
    }
}
