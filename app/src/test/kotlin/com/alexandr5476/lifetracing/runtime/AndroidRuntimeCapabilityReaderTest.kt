package com.alexandr5476.lifetracing.runtime

import com.alexandr5476.lifetracing.domain.ActiveRuntime
import com.alexandr5476.lifetracing.domain.ActiveSessionKind
import com.alexandr5476.lifetracing.domain.RuntimeDeadline
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineFeedback
import com.alexandr5476.lifetracing.domain.RuntimeDeadlineKind
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorization.AUTHORIZED
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorization.NOT_REQUIRED
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorization.UNAUTHORIZED
import com.alexandr5476.lifetracing.runtime.RuntimeAvailability.AVAILABLE
import com.alexandr5476.lifetracing.runtime.RuntimeAvailability.UNAVAILABLE
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class AndroidRuntimeCapabilityReaderTest {
    @Test
    fun injectedApiLevelControlsWhichAuthorizationQueriesApply() {
        for (api in listOf(26, 30, 31, 32, 33, 35, 36)) {
            for (granted in listOf(true, false)) {
                val platform = FakePlatform(permissionGranted = granted, exactAllowed = !granted)
                val report = AndroidRuntimeCapabilityReader(api, platform).read()
                val expectedPermission =
                    when {
                        api < 33 -> NOT_REQUIRED
                        granted -> AUTHORIZED
                        else -> UNAUTHORIZED
                    }
                val expectedExact =
                    when {
                        api < 31 -> NOT_REQUIRED
                        granted -> UNAUTHORIZED
                        else -> AUTHORIZED
                    }
                assertEquals(expectedPermission, report.notifications.permission, "API $api")
                assertEquals(expectedExact, report.exactAlarmAuthorization, "API $api")
                assertEquals(if (api >= 33) 1 else 0, platform.calls.count { it == Query.PERMISSION })
                assertEquals(if (api >= 31) 1 else 0, platform.calls.count { it == Query.EXACT })
                assertEquals(1, platform.calls.count { it == Query.APP })
                assertEquals(1, platform.calls.count { it == Query.CHANNEL })
            }
        }
    }

    @Test
    fun appAndChannelBlocksAreIndependentOfNotificationPermission() {
        for (api in listOf(26, 33)) {
            val platform = FakePlatform(appEnabled = false)
            val reader = AndroidRuntimeCapabilityReader(api, platform)
            val expectedPermission = if (api == 26) NOT_REQUIRED else AUTHORIZED
            assertEquals(
                RuntimeNotificationCapability(
                    expectedPermission,
                    UNAVAILABLE,
                    RuntimeNotificationChannelAvailability.AVAILABLE,
                ),
                reader.read().notifications,
            )
            assertEquals(UNAVAILABLE, reader.read().notifications.delivery)

            platform.appEnabled = true
            val unavailableChannels =
                listOf(RuntimeNotificationChannelAvailability.BLOCKED, RuntimeNotificationChannelAvailability.MISSING)
            for (channel in unavailableChannels) {
                platform.channel = channel
                val report = reader.read().notifications
                assertEquals(RuntimeNotificationCapability(expectedPermission, AVAILABLE, channel), report)
                assertEquals(UNAVAILABLE, report.delivery)
            }
        }
    }

    @Test
    fun eachFailedQueryLeavesSuccessfulObservationsIntact() {
        for (failure in Query.entries) {
            val platform = FakePlatform(failure = failure)
            val report = AndroidRuntimeCapabilityReader(36, platform).read()
            val expected =
                RuntimeCapabilities(
                    RuntimeNotificationCapability(
                        if (failure == Query.PERMISSION) RuntimeAuthorization.UNKNOWN else AUTHORIZED,
                        if (failure == Query.APP) RuntimeAvailability.UNKNOWN else AVAILABLE,
                        if (failure == Query.CHANNEL) {
                            RuntimeNotificationChannelAvailability.UNKNOWN
                        } else {
                            RuntimeNotificationChannelAvailability.AVAILABLE
                        },
                    ),
                    if (failure == Query.EXACT) RuntimeAuthorization.UNKNOWN else AUTHORIZED,
                )
            assertEquals(expected, report)
            val expectedDelivery = if (failure == Query.EXACT) AVAILABLE else RuntimeAvailability.UNKNOWN
            assertEquals(expectedDelivery, report.notifications.delivery)
            assertEquals(failure != Query.EXACT, report.exactAlarmAuthorization.allowsOperation)
            assertEquals(Query.entries.toSet(), platform.calls.toSet())
        }
    }

    @Test
    fun freshReadsSeeRevocationAndRecoveryWithoutChangingPreviousReports() {
        val platform = FakePlatform()
        val reader = AndroidRuntimeCapabilityReader(35, platform)
        val original = reader.read()
        assertEquals(AVAILABLE, original.notifications.delivery)
        assertEquals(AUTHORIZED, original.exactAlarmAuthorization)

        platform.permissionGranted = false
        platform.exactAllowed = false
        val revoked = reader.read()
        assertEquals(UNAUTHORIZED, revoked.notifications.permission)
        assertEquals(UNAVAILABLE, revoked.notifications.delivery)
        assertEquals(UNAUTHORIZED, revoked.exactAlarmAuthorization)

        platform.permissionGranted = true
        platform.exactAllowed = true
        assertEquals(original, reader.read())
        assertEquals(AVAILABLE, original.notifications.delivery)
        assertEquals(UNAVAILABLE, revoked.notifications.delivery)
    }

    @Test
    fun publisherChecksCurrentDeliverabilityBeforePostingOrCancelling() {
        val platform = FakePlatform(permissionGranted = false)
        val reader = AndroidRuntimeCapabilityReader(33, platform)
        val backend = RecordingNotificationBackend(reader)
        val publisher = AndroidRuntimeNotificationPublisher(backend)
        val deadline =
            RuntimeDeadline(
                Instant.EPOCH,
                RuntimeDeadlineKind.ACTIVITY_TIMER_ZERO,
                ActiveSessionKind.ACTIVITY,
                "capability-test",
            )
        val feedback = RuntimeDeadlineFeedback(deadline, soundEnabled = true, vibrationEnabled = true)

        assertFalse(publisher.canPostRuntimeNotifications())
        publisher.publish(null, feedback)
        platform.permissionGranted = true
        platform.channel = RuntimeNotificationChannelAvailability.BLOCKED
        assertFalse(publisher.canPostRuntimeNotifications())
        publisher.publish(null, feedback)
        platform.channel = RuntimeNotificationChannelAvailability.AVAILABLE
        platform.failure = Query.APP
        assertFalse(publisher.canPostRuntimeNotifications())
        publisher.publish(null, feedback)
        publisher.publish(null, null)
        assertEquals(emptyList<RuntimeDeadlineFeedback?>(), backend.posts)
        assertEquals(0, backend.cancellations)
        assertEquals(4, backend.discarded)

        platform.failure = null
        assertTrue(publisher.canPostRuntimeNotifications())
        assertEquals(emptyList<RuntimeDeadlineFeedback?>(), backend.posts)
        publisher.publish(null, feedback)
        publisher.publish(null, null)
        assertEquals(listOf(feedback), backend.posts)
        assertEquals(1, backend.cancellations)
        assertFalse(Query.EXACT in platform.calls)
    }

    private enum class Query {
        PERMISSION,
        APP,
        CHANNEL,
        EXACT,
    }

    private class FakePlatform(
        var permissionGranted: Boolean = true,
        var appEnabled: Boolean = true,
        var channel: RuntimeNotificationChannelAvailability = RuntimeNotificationChannelAvailability.AVAILABLE,
        var exactAllowed: Boolean = true,
        var failure: Query? = null,
    ) : RuntimeCapabilityPlatform {
        val calls = mutableListOf<Query>()

        override fun notificationPermissionGranted(): Boolean = observe(Query.PERMISSION, permissionGranted)

        override fun appNotificationsEnabled(): Boolean = observe(Query.APP, appEnabled)

        override fun runtimeNotificationChannel(): RuntimeNotificationChannelAvailability =
            observe(Query.CHANNEL, channel)

        override fun exactAlarmSchedulingAllowed(): Boolean = observe(Query.EXACT, exactAllowed)

        private fun <T> observe(
            query: Query,
            value: T,
        ): T {
            calls += query
            if (query == failure) throw SecurityException("Injected inspection failure: $query")
            return value
        }
    }

    private class RecordingNotificationBackend(
        private val reader: AndroidRuntimeCapabilityReader,
    ) : RuntimeNotificationBackend {
        val posts = mutableListOf<RuntimeDeadlineFeedback?>()
        var cancellations = 0
        var discarded = 0

        override fun discardPending() {
            discarded++
        }

        override fun canPost(): Boolean = reader.readNotifications().delivery == AVAILABLE

        override fun post(
            runtime: ActiveRuntime?,
            completion: RuntimeDeadlineFeedback?,
        ) {
            posts += completion
        }

        override fun cancel() {
            cancellations++
        }

        override fun cancelActive() = Unit
    }
}
