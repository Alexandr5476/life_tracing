package com.alexandr5476.lifetracing.runtime

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.alexandr5476.lifetracing.MainActivity
import com.alexandr5476.lifetracing.domain.ActiveSessionState
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.LiveControl
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import java.time.Instant

/** Extras are excluded from PendingIntent identity. Keep the target and command in immutable data. */
internal object RuntimeNotificationIntents {
    const val OPEN = "com.alexandr5476.lifetracing.action.OPEN_ACTIVE"
    private const val CONTROL = "com.alexandr5476.lifetracing.action.ACTIVE_CONTROL"
    private const val DISMISS = "dismiss"

    fun open(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .setAction(OPEN)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )

    fun broadcast(
        context: Context,
        expected: RuntimeDisplayIdentity,
        action: LiveControl?,
    ): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, RuntimeNotificationReceiver::class.java)
                .setAction(CONTROL)
                .setData(address(expected, action)),
            PendingIntent.FLAG_IMMUTABLE,
        )

    private fun address(
        expected: RuntimeDisplayIdentity,
        action: LiveControl?,
    ): Uri {
        val uri =
            Uri
                .Builder()
                .scheme("lifetracing")
                .authority("active")
                .appendPath("v1")
                .appendPath(action?.name ?: DISMISS)
        with(expected) {
            when (this) {
                is RuntimeDisplayIdentity.Activity ->
                    uri
                        .appendPath("activity")
                        .appendPath(executionId.value)
                        .version(sessionState, sessionUpdatedAt, executionUpdatedAt)
                is RuntimeDisplayIdentity.Sequence -> {
                    uri
                        .appendPath("sequence")
                        .appendPath(executionId.value)
                        .version(sessionState, sessionUpdatedAt, executionUpdatedAt)
                    currentOccurrenceId?.let { uri.appendQueryParameter("step", it.value) }
                    currentChildExecutionId?.let { uri.appendQueryParameter("child", it.value) }
                    currentChildUpdatedAt?.let { uri.appendQueryParameter("childAt", it.toEpochMilli().toString()) }
                    transitionCountdownTargetId?.let { uri.appendQueryParameter("next", it.value) }
                }
            }
        }
        return uri.build()
    }

    private fun Uri.Builder.version(
        state: ActiveSessionState,
        sessionAt: Instant,
        updatedAt: Instant,
    ) = appendPath(
        state.name,
    ).appendPath(sessionAt.toEpochMilli().toString()).appendPath(updatedAt.toEpochMilli().toString())

    private const val ADDRESS_SEGMENTS = 7

    fun decode(intent: Intent): RuntimeBroadcastOperation.Notification? {
        val uri = intent.data?.takeIf { intent.action == CONTROL && it.isHierarchical } ?: return null
        return try {
            val path = uri.pathSegments
            require(path.size == ADDRESS_SEGMENTS)
            val parts = path.iterator()
            require(parts.next() == "v1")
            val action = parts.next().takeUnless { it == DISMISS }?.let(LiveControl::valueOf)
            val kind = parts.next()
            val id = parts.next().also { require(it.isNotBlank()) }
            val state = ActiveSessionState.valueOf(parts.next())
            val sessionAt = Instant.ofEpochMilli(parts.next().toLong())
            val updatedAt = Instant.ofEpochMilli(parts.next().toLong())
            val expected =
                if (kind == "activity") {
                    RuntimeDisplayIdentity.Activity(ActivityExecutionId(id), updatedAt, state, sessionAt)
                } else {
                    RuntimeDisplayIdentity.Sequence(
                        SequenceExecutionId(id),
                        updatedAt,
                        state,
                        sessionAt,
                        uri.getQueryParameter("step")?.let(::SequenceOccurrenceId),
                        uri.getQueryParameter("child")?.let(::ActivityExecutionId),
                        uri.getQueryParameter("childAt")?.let { Instant.ofEpochMilli(it.toLong()) },
                        uri.getQueryParameter("next")?.let(::SequenceOccurrenceId),
                    )
                }
            RuntimeBroadcastOperation.Notification(expected, action).takeIf { address(expected, action) == uri }
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
