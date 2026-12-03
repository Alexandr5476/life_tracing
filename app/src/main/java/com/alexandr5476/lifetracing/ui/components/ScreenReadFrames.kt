package com.alexandr5476.lifetracing.ui.components

import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import java.util.WeakHashMap

// Window-local and UI-thread confined. Fast local reads keep the last submitted buffer;
// a slow or failed read can always present its normal loading or recovery surface.
internal object ScreenReadFrames {
    private const val MAX_HOLD_MS = 220L
    private val windows = WeakHashMap<View, Hold>()

    private class Hold(
        val until: Long,
        var readers: Int = 0,
    )

    fun holding(view: View): Boolean = (windows[view.rootView]?.until ?: 0) > SystemClock.uptimeMillis()

    fun begin(view: View): () -> Unit {
        val root = view.rootView
        val hold = windows.getOrPut(root) { Hold(SystemClock.uptimeMillis() + MAX_HOLD_MS) }
        hold.readers++
        val observer = root.viewTreeObserver
        val listener =
            ViewTreeObserver.OnPreDrawListener {
                val ready = !holding(root)
                if (!ready) root.postInvalidateOnAnimation()
                ready
            }
        observer.addOnPreDrawListener(listener)
        return {
            if (observer.isAlive) observer.removeOnPreDrawListener(listener)
            if (--hold.readers == 0) windows.remove(root)
            root.postInvalidateOnAnimation()
        }
    }
}

@Composable
@Suppress("FunctionNaming")
internal fun PendingScreenRead(pending: Boolean) {
    if (pending) {
        val view = LocalView.current
        DisposableEffect(view) {
            val release = ScreenReadFrames.begin(view)
            onDispose(release)
        }
    }
}
