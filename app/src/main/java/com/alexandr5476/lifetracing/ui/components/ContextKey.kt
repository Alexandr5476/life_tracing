package com.alexandr5476.lifetracing.ui.components

import android.view.KeyEvent
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onKeyEvent

/** Keyboard counterpart of a row's labelled native long-click semantics. */
internal fun Modifier.contextKey(open: (() -> Unit)?): Modifier =
    if (open == null) {
        this
    } else {
        onKeyEvent {
            val event = it.nativeKeyEvent
            val context =
                event.keyCode == KeyEvent.KEYCODE_MENU ||
                    (event.keyCode == KeyEvent.KEYCODE_F10 && event.isShiftPressed)
            if (context && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) open()
            context
        }
    }
