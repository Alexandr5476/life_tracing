package com.alexandr5476.lifetracing.ui.components

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.theme.LifeTracingTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RecordDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun longObjectNameCannotPushTheMenuOutsideTheScrollableArea() {
        val name = "Утренняя прогулка по набережной между старым мостом и парком ".repeat(4).trim()
        var presses = 0
        var closes = 0
        lateinit var close: String
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                LifeTracingTheme {
                    close = stringResource(R.string.library_close_menu)
                    CatalogOrganizationDialog(name, { closes++ }) {
                        TextButton(onClick = { presses++ }) { Text("Organize") }
                    }
                }
            }
        }
        compose.onNodeWithText(name).assertExists()
        compose
            .onNodeWithText("Organize")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.onNodeWithText(close).assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1, presses)
            assertEquals(1, closes)
        }
    }
}
