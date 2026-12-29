package com.alexandr5476.lifetracing.runtime

import android.app.PendingIntent
import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import androidx.core.app.NotificationCompat
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.LiveControl
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity

internal data class ControlLabel(
    val command: LiveControl,
    val title: String,
)

/** Prefer full verbs. Reserve room for finish and previous before offering switch on a final step. */
internal fun phoneLabels(
    labels: List<ControlLabel>,
    shorten: (LiveControl) -> String,
    fits: (List<ControlLabel>) -> Boolean,
): List<ControlLabel> {
    if (fits(labels)) return labels
    val compact = labels.map { it.copy(title = shorten(it.command)) }
    val hasExtra =
        labels.firstOrNull()?.command == LiveControl.COMPLETE_STEP &&
            labels.lastOrNull()?.command == LiveControl.SWITCH &&
            labels.any { it.command == LiveControl.PREVIOUS_STEP }
    return if (hasExtra && !fits(compact)) {
        labels.dropLast(1).takeIf(fits) ?: compact.dropLast(1)
    } else {
        compact
    }
}

private const val ACTION_SP = 14f
private const val ACTION_INSET_DP = 28f
private const val LIST_INSET_DP = 48
private const val MINIMUM_ACTION_DP = 48f

/** Standard SystemUI uses a single row of uppercase actions. No custom RemoteViews or smaller type. */
private fun Context.actionSpace(): (List<ControlLabel>) -> Boolean {
    val metrics = resources.displayMetrics
    val config = resources.configuration
    val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, ACTION_SP, metrics)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
    return { labels ->
        val width =
            labels.sumOf {
                val text = paint.measureText(it.title.uppercase(config.locales[0])) / metrics.density
                maxOf(MINIMUM_ACTION_DP, text + ACTION_INSET_DP).toDouble()
            }
        width <= config.screenWidthDp - LIST_INSET_DP
    }
}

private fun LiveControl.label(short: Boolean): Int =
    when (this) {
        LiveControl.FINISH_ACTIVITY -> if (short) R.string.runtime_done else R.string.daily_finish
        LiveControl.COMPLETE_STEP -> if (short) R.string.runtime_done else R.string.daily_complete_step
        LiveControl.PREVIOUS_STEP -> if (short) R.string.runtime_back else R.string.runtime_previous
        LiveControl.SWITCH -> R.string.runtime_switch
    }

// Core 1.17 copies only Action.extras when marshalling wearable actions. Without this entry
// WearableExtender decodes showsUserInterface as true, even for a background broadcast.
private const val SHOWS_UI_EXTRA = "android.support.action.showsUserInterface"

private fun ControlLabel.asAction(token: PendingIntent): NotificationCompat.Action {
    val icon =
        when (command) {
            LiveControl.FINISH_ACTIVITY, LiveControl.COMPLETE_STEP -> R.drawable.ic_check
            LiveControl.PREVIOUS_STEP -> R.drawable.ic_previous_step
            LiveControl.SWITCH -> R.drawable.ic_switch
        }
    return NotificationCompat.Action
        .Builder(icon, title, token)
        .setShowsUserInterface(false)
        .addExtras(Bundle().apply { putBoolean(SHOWS_UI_EXTRA, false) })
        .build()
}

internal fun NotificationCompat.Builder.runtimeActions(
    context: Context,
    target: RuntimeDisplayIdentity,
    controls: List<LiveControl>,
) {
    if (controls.isEmpty()) return
    val tokens = controls.associateWith { RuntimeNotificationIntents.broadcast(context, target, it) }
    val full = controls.map { ControlLabel(it, context.getString(it.label(short = false))) }
    val phone = phoneLabels(full, { context.getString(it.label(short = true)) }, context.actionSpace())

    fun action(label: ControlLabel) = label.asAction(tokens.getValue(label.command))
    phone.forEach { addAction(action(it)) }
    // Explicit watch actions replace the phone set on the bridge. Both surfaces send the very same token.
    extend(NotificationCompat.WearableExtender().addActions(full.map(::action)))
}
