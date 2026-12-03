package com.alexandr5476.lifetracing.statistics

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString

internal fun SemanticsNodeInteraction.setCalendarValue(
    value: String,
    accepted: Boolean = true,
) {
    performSemanticsAction(SemanticsActions.SetText) { set ->
        org.junit.Assert.assertEquals(accepted, set(AnnotatedString(value)))
    }
}
