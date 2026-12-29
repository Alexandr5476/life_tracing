package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.ui.assertTextFitsLayout
import com.alexandr5476.lifetracing.ui.renderedTextLayout
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AdaptiveInputTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun adjacentBinaryFieldsHaveSeparateFullSizeTargetsAtReducedInterfaceScale() {
        val events = mutableListOf<Pair<String, Boolean>>()
        compose.setContent {
            val scaled = Density(LocalDensity.current.density * 0.9f, 0.9f)
            CompositionLocalProvider(LocalDensity provides scaled) {
                LifeTracingAccessibleTargets {
                    LifeTracingTheme {
                        Column {
                            CategoryCheckbox("First", null, true) { events += "first" to it }
                            CategoryCheckbox("Second", true, true) { events += "second" to it }
                        }
                    }
                }
            }
        }
        val first = compose.onNodeWithText("First", substring = true)
        val second = compose.onNodeWithText("Second", substring = true)
        val a = first.fetchSemanticsNode().touchBoundsInRoot
        val b = second.fetchSemanticsNode().touchBoundsInRoot
        val minimum = 48f * compose.density.density - 1
        assertTrue("Targets too small $a, $b", minOf(a.width, a.height, b.width, b.height) >= minimum)
        assertTrue("Touch targets overlap $a, $b", a.bottom <= b.top)
        first.performClick()
        second.performClick()
        compose.runOnIdle { assertEquals(listOf("first" to true, "second" to false), events) }
    }

    @Test
    fun editableNameSurvivesClippingThePrintedLabelAndDoesNotReplaceTheValue() {
        val label = "Название"
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f, 1.5f)) {
                LifeTracingTheme {
                    val text = remember { mutableStateOf("") }
                    Column(Modifier.width(248.dp).height(160.dp).verticalScroll(rememberScrollState())) {
                        Spacer(Modifier.height(144.dp))
                        LifeTracingOutlinedTextField(
                            value = text.value,
                            onValueChange = { text.value = it },
                            modifier = Modifier.fillMaxWidth().testTag("name"),
                            label = label,
                        )
                    }
                }
            }
        }
        val field = compose.onNodeWithTag("name", useUnmergedTree = true)
        field.assertHasClickAction().assertContentDescriptionEquals(label)
        field.performScrollTo().performTextReplacement("Чтение")
        field.assertContentDescriptionEquals(label)
        assertEquals("Чтение", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        compose.onNodeWithTag("name").assertTextContains(label).assertTextContains("Чтение")
    }

    @Test
    fun multilineLabelReservesSpaceAboveAValueAndBelowItsPreviousField() {
        val longName = "Комментарий по умолчанию к утренней прогулке вдоль набережной"
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f, 1.5f)) {
                LifeTracingTheme {
                    Column(Modifier.width(248.dp)) {
                        LifeTracingOutlinedTextField(
                            "Зарядка",
                            {},
                            Modifier.fillMaxWidth().testTag("previous"),
                            label = "Название",
                        )
                        LifeTracingOutlinedTextField(
                            "Утро",
                            {},
                            Modifier.fillMaxWidth().testTag("notes"),
                            label = longName,
                        )
                    }
                }
            }
        }
        val previousEnd = compose.onNodeWithTag("previous").getUnclippedBoundsInRoot().bottom
        val label = compose.onNodeWithText(longName, useUnmergedTree = true)
        label.renderedTextLayout().assertTextFitsLayout()
        val labelStart = label.getUnclippedBoundsInRoot().top
        assertTrue(
            "Next label starts at $labelStart before the previous input ends at $previousEnd",
            labelStart >= previousEnd,
        )
        compose.onNodeWithTag("notes").assertTextContains(longName).assertTextContains("Утро")
    }
}
