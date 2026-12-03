package com.alexandr5476.lifetracing.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.alexandr5476.lifetracing.ui.components.ScreenReadFrames
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ScreenReadFramesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun overlappingFastReadsReleaseTogetherAndSlowReadsCanDraw() {
        val view = compose.activity.window.decorView
        lateinit var release: () -> Unit
        compose.runOnUiThread {
            val first = ScreenReadFrames.begin(view)
            release = ScreenReadFrames.begin(view)
            assertTrue(ScreenReadFrames.holding(view))
            first()
            assertTrue(ScreenReadFrames.holding(view))
            release()
            assertFalse(ScreenReadFrames.holding(view))
            release = ScreenReadFrames.begin(view)
        }
        compose.waitUntil(timeoutMillis = 2000) {
            compose.runOnUiThread { !ScreenReadFrames.holding(view) }
        }
        compose.runOnUiThread { release() }
    }
}
