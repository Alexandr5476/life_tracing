package com.alexandr5476.lifetracing.runtime

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alexandr5476.lifetracing.LifeTracingApplication
import com.alexandr5476.lifetracing.domain.ActiveSessionKind
import com.alexandr5476.lifetracing.domain.RuntimeDeadline
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineFeedback
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineKind
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class RuntimePlatformAndroidTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @get:Rule
    val platformFixture: TestRule = RuntimePlatformFixtureRule(context)

    @Test
    fun pendingIntentReplacementDeliversUpdatedPayloadAndNoUpdateControlRetainsObsoletePayload() {
        val first = deadline("execution-1", "occurrence-1", 60)
        val replacement = deadline("execution-2", "occurrence-2", 120)

        assertManifestDeadlineIntent(context, RuntimeDeadlineIntentCodec.intent(context, first))
        assertEquals(first, RuntimeDeadlineIntentCodec.decode(RuntimeDeadlineIntentCodec.intent(context, first)))
        val token = RuntimeDeadlineIntentCodec.pendingIntent(context, first)
        // A real no-update control demonstrates why token equality alone is insufficient.
        val unchanged =
            android.app.PendingIntent.getBroadcast(
                context,
                0,
                RuntimeDeadlineIntentCodec.intent(context, replacement),
                android.app.PendingIntent.FLAG_IMMUTABLE,
            )
        assertEquals(token, unchanged)
        assertEquals(first, deliveredDeadline(unchanged))
        assertEquals(token, RuntimeDeadlineIntentCodec.pendingIntent(context, replacement))
        assertEquals(token, RuntimeDeadlineIntentCodec.existingPendingIntent(context))
        assertEquals(replacement, deliveredDeadline(token))
    }

    @Test
    fun manifestDeclaresOnlyRuntimePermissionsAndReceiversNeededByTheAdapters() {
        assertEquals(LifeTracingApplication::class.java.name, installedApplicationClassName(context))
        val info =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            }
        val permissions = info.requestedPermissions.orEmpty().toSet()

        assertTrue(Manifest.permission.SCHEDULE_EXACT_ALARM in permissions)
        assertTrue(Manifest.permission.RECEIVE_BOOT_COMPLETED in permissions)
        assertTrue(Manifest.permission.VIBRATE in permissions)
        assertTrue(Manifest.permission.POST_NOTIFICATIONS in permissions)
        assertFalse(Manifest.permission.READ_MEDIA_AUDIO in permissions)
        assertFalse(Manifest.permission.READ_EXTERNAL_STORAGE in permissions)
        assertFalse(Manifest.permission.ACCESS_NOTIFICATION_POLICY in permissions)
        assertFalse(Manifest.permission.MODIFY_AUDIO_SETTINGS in permissions)
        // Keep the same receiver assertions on both sides of the API-33 overload boundary.
        val receivers =
            listOf(
                RuntimeDeadlineReceiver::class.java,
                RuntimeRecoveryReceiver::class.java,
                RuntimeNotificationReceiver::class.java,
            )
        for (receiver in receivers) {
            val component = ComponentName(context, receiver)
            val receiverInfo =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.getReceiverInfo(component, PackageManager.ComponentInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getReceiverInfo(component, 0)
                }
            assertNotNull(receiverInfo)
            assertFalse(receiverInfo.exported)
            assertTrue(receiverInfo.enabled)
        }
        for (action in listOf(Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_LOCALE_CHANGED)) {
            val update = Intent(action).setPackage(context.packageName)

            @Suppress("DEPRECATION")
            val handlers = context.packageManager.queryBroadcastReceivers(update, 0)
            assertTrue(action, handlers.any { it.activityInfo.name == RuntimeRecoveryReceiver::class.java.name })
        }
        @Suppress("DEPRECATION")
        val legacyPermissions =
            context.packageManager
                .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions
        assertEquals(legacyPermissions.orEmpty().toSet(), permissions)
    }

    @Test
    fun runtimeNotificationChannelHasStablePrivacySafeBoundary() {
        AndroidRuntimeNotificationPublisher(context)

        val channel =
            context
                .getSystemService(NotificationManager::class.java)
                .getNotificationChannel(AndroidRuntimeNotificationPublisher.CHANNEL_ID)

        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertEquals(null, channel.sound)
        assertEquals(false, channel.shouldVibrate())
    }

    @Test
    fun silentDueNotificationDoesNotOwnSoundOrVibrationFeedback() {
        var sounds = 0
        var vibrations = 0
        val due = RuntimeDeadlineFeedback(deadline("execution", "occurrence", 60), false, false)
        val dispatcher =
            AndroidRuntimeFeedbackDispatcher(
                RuntimeSoundPlayer { sounds++ },
                RuntimeVibrator { vibrations++ },
            )

        dispatcher.dispatch(due)
        AndroidRuntimeNotificationPublisher(context).publish(null, due)

        assertEquals(0, sounds)
        assertEquals(0, vibrations)
    }

    private fun deadline(
        executionId: String,
        occurrenceId: String,
        seconds: Long,
    ) = RuntimeDeadline(
        Instant.ofEpochSecond(seconds),
        RuntimeDeadlineKind.SEQUENCE_TIMER_ZERO,
        ActiveSessionKind.SEQUENCE,
        executionId,
        SequenceOccurrenceId(occurrenceId),
    )
}
