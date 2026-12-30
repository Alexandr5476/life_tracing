package com.alexandr5476.lifetracing.runtime

import android.app.Application
import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.runner.AndroidJUnitRunner
import com.alexandr5476.lifetracing.LifeTracingApplication
import com.alexandr5476.lifetracing.LifeTracingRuntimeGraph
import com.alexandr5476.lifetracing.RuntimeGraphOwner
import com.alexandr5476.lifetracing.data.persistence.LiveSessionRepository
import com.alexandr5476.lifetracing.data.persistence.RuntimeRecoveryStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import java.io.File
import java.util.UUID

/** Only instrumentation substitutes the Application; installed debug/release startup is unchanged. */
class RuntimeIsolationTestRunner : AndroidJUnitRunner() {
    override fun newApplication(
        cl: ClassLoader,
        className: String,
        context: Context,
    ): Application = super.newApplication(cl, RuntimeIsolationApplication::class.java.name, context)
}

/** Enclose Activity startup, recreation and teardown in one database and platform lease. */
internal fun TestRule.inDisposableRuntime(): TestRule =
    TestRule { base, description ->
        val scenario = apply(base, description)
        object : Statement() {
            override fun evaluate() {
                val app = ApplicationProvider.getApplicationContext<RuntimeIsolationApplication>()
                runBlocking { app.withDisposableRuntime { scenario.evaluate() } }
                RuntimePlatformFixture.requireVacant(app)
            }
        }
    }

/** Real manifest acquisition and production repositories share one disposable physical database. */
class RuntimeIsolationApplication : LifeTracingApplication() {
    @Volatile
    private var environment: ManifestRuntimeEnvironment? = null

    internal override val runtimeGraphOwner: RuntimeGraphOwner
        get() = environment?.owner ?: super.runtimeGraphOwner

    internal override fun createTimerNotificationOpportunity(): TimerNotificationOpportunity? =
        environment?.timerOffer?.createOpportunity { timerAuthorizationAccess }

    internal override fun createRuntimeAuthorization(
        activity: ComponentActivity,
        savedState: Bundle?,
    ): ActivityRuntimeAuthorization =
        environment?.timerOffer?.createAuthorization(activity, savedState)
            ?: super.createRuntimeAuthorization(activity, savedState)

    override fun getDatabasePath(name: String): File = super.getDatabasePath(scopedName(name))

    override fun openOrCreateDatabase(
        name: String,
        mode: Int,
        factory: SQLiteDatabase.CursorFactory?,
    ): SQLiteDatabase = super.openOrCreateDatabase(scopedName(name), mode, factory)

    override fun openOrCreateDatabase(
        name: String,
        mode: Int,
        factory: SQLiteDatabase.CursorFactory?,
        errorHandler: DatabaseErrorHandler?,
    ): SQLiteDatabase = super.openOrCreateDatabase(scopedName(name), mode, factory, errorHandler)

    internal suspend fun <T> withDisposableRuntime(
        notificationCue: RuntimeNotificationCue? = null,
        timerOffer: TimerOfferFixture? = null,
        block: suspend (ManifestRuntimeEnvironment) -> T,
    ): T =
        RuntimePlatformFixture.acquire(this).use {
            withEnvironment(platformOwned = true, block, notificationCue, timerOffer)
        }

    /** Baselines may own durable facts but must never acquire production runtime adapters. */
    internal suspend fun <T> withDisposableDatabase(block: suspend (ManifestRuntimeEnvironment) -> T): T =
        withEnvironment(platformOwned = false, block)

    private suspend fun <T> withEnvironment(
        platformOwned: Boolean,
        block: suspend (ManifestRuntimeEnvironment) -> T,
        notificationCue: RuntimeNotificationCue? = null,
        timerOffer: TimerOfferFixture? = null,
    ): T {
        val previous = environment
        val owned = ManifestRuntimeEnvironment(platformOwned, notificationCue, timerOffer)
        environment = owned
        try {
            return block(owned)
        } finally {
            withContext(NonCancellable) {
                try {
                    owned.close()
                } finally {
                    environment = previous
                    if (getDatabasePath(owned.name).exists()) {
                        check(deleteDatabase(owned.name)) { "Could not remove fixture database ${owned.name}" }
                    }
                    check(!getDatabasePath(owned.name).exists())
                    check(!getDatabasePath(owned.name + "-wal").exists())
                    check(!getDatabasePath(owned.name + "-shm").exists())
                }
            }
        }
    }

    private fun scopedName(name: String): String = if (name == "lifetracing.db") environment?.name ?: name else name
}

/** Cold owner uses the production factory, clocks and repositories, with an optional audio-only fault. */
internal class ManifestRuntimeEnvironment(
    private val platformOwned: Boolean,
    private val notificationCue: RuntimeNotificationCue? = null,
    val timerOffer: TimerOfferFixture? = null,
) {
    val name = "manifest-runtime-" + UUID.randomUUID()
    var acquisitions = 0
        private set
    private var graph: LifeTracingRuntimeGraph? = null
    lateinit var repository: LiveSessionRepository
        private set
    private var closeRuntimeDatabase: () -> Unit = {}

    @Volatile
    var owner = newOwner()
        private set

    private fun newOwner() =
        RuntimeGraphOwner { context ->
            check(platformOwned) { "Database-only fixture cannot acquire Android runtime resources" }
            acquisitions++
            LifeTracingRuntimeGraph
                .create(
                    context,
                    notificationCue,
                    inspectTimer = { read -> timerOffer?.inspectTimer(read) ?: read() },
                ) { repository ->
                    this.repository = repository
                    closeRuntimeDatabase = { RuntimeRecoveryStore.closeProductionRuntimeRepository(repository) }
                }.also { graph = it }
        }

    suspend fun discardGraph() =
        withContext(NonCancellable) {
            close()
            owner = newOwner()
        }

    suspend fun close() {
        try {
            graph
                ?.scope
                ?.coroutineContext
                ?.get(Job)
                ?.cancelAndJoin()
        } finally {
            val close = closeRuntimeDatabase
            graph = null
            closeRuntimeDatabase = {}
            close()
            // The outer platform lease cleans only after successful vacancy preflight and after
            // this graph has stopped. Rejected acquisition never enters fixture teardown.
        }
    }
}
