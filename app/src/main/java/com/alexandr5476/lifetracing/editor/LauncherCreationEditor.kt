@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.launcher.AuthoredLaunch
import com.alexandr5476.lifetracing.ui.components.LabeledSwitch

internal class LauncherCreationEditor(
    val submit: (AuthoredLaunch) -> Unit,
) {
    var saveToLibrary by mutableStateOf(true)
}

internal val LocalLauncherCreation = staticCompositionLocalOf<LauncherCreationEditor?> { null }

@Composable
internal fun SaveToLibrarySwitch(
    checked: Boolean,
    enabled: Boolean,
    change: (Boolean) -> Unit,
) {
    LabeledSwitch(stringResource(R.string.creation_save_to_library), checked, enabled, change = change)
}
