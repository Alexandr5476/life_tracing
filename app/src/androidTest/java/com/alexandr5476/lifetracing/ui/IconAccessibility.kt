package com.alexandr5476.lifetracing.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction

/** A decorative glyph must not become an extra text utterance on a named action. */
internal fun SemanticsNodeInteraction.assertNamedIcon(label: String): SemanticsNodeInteraction =
    assertContentDescriptionEquals(label)
        .assertHasClickAction()
        .assert(
            SemanticsMatcher("No punctuation-only labels on the action") { node ->
                node.config
                    .getOrNull(SemanticsProperties.Text)
                    .orEmpty()
                    .all { it.text.any(Char::isLetterOrDigit) }
            },
        )
