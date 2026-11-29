package com.alexandr5476.lifetracing.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.ContextWrapper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.util.Log
import android.view.KeyEvent
import android.view.View
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.printToString
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.pressKey
import androidx.test.espresso.matcher.RootMatchers.withDecorView
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.platform.app.InstrumentationRegistry
import org.hamcrest.Matchers.sameInstance
import org.junit.Assert.assertTrue
import org.junit.rules.ExternalResource
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

/** Enters native keyboard mode after setContent has attached the Compose owner. */
class KeyboardInputFixture(
    private val compose: ComposeTestRule,
) : ExternalResource() {
    private var previousTouchMode: Boolean? = null
    private val activityScreenFlags = mutableMapOf<View, Boolean>()

    // A rule owns its capture budget; later testcases need fresh platform evidence.
    private val systemUiDiagnostics = SystemUiWindowDiagnostics { nativeDiagnosticShell().read(it) }
    private val nativeFocusDiagnostics = NativeFocusDiagnostics { nativeDiagnosticShell().read(it) }

    override fun before() = wakeDisplay()

    private fun wakeDisplay() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (!context.getSystemService(PowerManager::class.java).isInteractive) {
            shell("input keyevent KEYCODE_WAKEUP")
        }
        if (context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            shell("wm dismiss-keyguard")
        }
    }

    private fun shell(command: String): String {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        return ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use {
            it.reader().readText()
        }
    }

    private fun attachedView(target: SemanticsNodeInteraction): View {
        wakeDisplay()
        val view = (target.fetchSemanticsNode().root as ViewRootForTest).view
        compose.runOnIdle {
            val activity =
                generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }
                    .filterIsInstance<Activity>()
                    .firstOrNull()
            // A popup or dialog can have its own root in the same Activity.
            val decor = checkNotNull(activity) { "The keyboard target must have a host Activity" }.window.decorView
            activityScreenFlags.putIfAbsent(decor, decor.keepScreenOn)
            if (!decor.keepScreenOn) decor.keepScreenOn = true
        }
        return view
    }

    fun enter(target: SemanticsNodeInteraction = compose.onRoot()) {
        // Reject foreign windows before changing touch mode or focus, preserving failure evidence.
        val view = keyboardView(target)
        compose.runOnIdle {
            if (previousTouchMode == null) previousTouchMode = view.isInTouchMode
            assertTrue("The attached Compose view must accept keyboard focus", view.requestFocusFromTouch())
        }
        compose.waitUntil(timeoutMillis = 5_000) { compose.runOnIdle { !view.isInTouchMode } }
        awaitWindowFocus(target)
    }

    /** Admits the native root and establishes keyboard mode for each window of an active fixture. */
    fun awaitWindowFocus(target: SemanticsNodeInteraction) {
        keyboardView(target)
    }

    /** Diagnose a publication timeout even when the expected Compose node never exists. */
    internal fun withWindowDiagnosticsOnTimeout(
        message: String,
        view: () -> View,
        wait: () -> Unit,
    ) {
        try {
            wait()
        } catch (failure: ComposeTimeoutException) {
            throw windowFailure(message, view, failure)
        }
    }

    private fun keyboardView(target: SemanticsNodeInteraction): View {
        val view = attachedView(target)
        try {
            onView(isRoot()).inRoot(withDecorView(sameInstance(view.rootView))).check { root, failure ->
                failure?.let { throw it }
                assertTrue("The intended native root must own window focus", root?.hasWindowFocus() == true)
            }
        } catch (failure: RuntimeException) {
            throw windowFailure("Native keyboard window admission failed.", { view }, failure)
        }
        if (previousTouchMode != null && compose.runOnIdle { view.isInTouchMode }) {
            compose.runOnIdle {
                assertTrue("The admitted Compose window must accept keyboard focus", view.requestFocusFromTouch())
            }
            compose.waitUntil(timeoutMillis = 5_000) { compose.runOnIdle { !view.isInTouchMode } }
        }
        return view
    }

    private fun windowFailure(
        message: String,
        view: () -> View,
        failure: Throwable,
    ): AssertionError {
        val diagnostics = runCatching { windowDiagnostics(view()) }.getOrElse { it.toString() }
        val report = nativeFailureReport(diagnostics + nativeFocusDiagnostics.capture())
        return AssertionError("$message $report", failure)
    }

    internal fun windowDiagnostics(view: View): String {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val interactive = context.getSystemService(PowerManager::class.java).isInteractive
        val locked = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val native =
            compose.runOnIdle {
                "attached=${view.isAttachedToWindow}, windowFocused=${view.hasWindowFocus()}, " +
                    "touchMode=${view.isInTouchMode}, focusedView=${view.rootView.findFocus()}"
            }
        val windows =
            shell("dumpsys window")
                .lineSequence()
                .filter { "mCurrentFocus=" in it || "mFocusedApp=" in it }
                .joinToString("\n")
        return "interactive=$interactive, keyguardLocked=$locked, $native\n$windows" +
            systemUiDiagnostics.capture(windows)
    }

    /** Waits for the production focus effect, never requests the expected control's focus. */
    fun awaitFocus(target: SemanticsNodeInteraction) {
        awaitWindowFocus(target)
        try {
            compose.waitUntil(timeoutMillis = 5_000) {
                val semantics = target.fetchSemanticsNode().config
                semantics.contains(SemanticsProperties.Focused) && semantics[SemanticsProperties.Focused]
            }
        } catch (failure: ComposeTimeoutException) {
            val view = (target.fetchSemanticsNode().root as ViewRootForTest).view
            val focused = compose.onAllNodes(isFocused()).fetchSemanticsNodes()
            val diagnostics =
                nativeFailureReport(
                    "${windowDiagnostics(view)}\nTarget: ${target.printToString()}\n" +
                        "Focused: ${focused.joinToString { it.config.toString() }}",
                )
            throw AssertionError("Production focus unavailable. $diagnostics", failure)
        }
        target.assertIsFocused()
    }

    /** Hides the IME in this control's window, including when a dialog owns native focus. */
    fun closeKeyboard(target: SemanticsNodeInteraction) {
        val attached = attachedView(target)
        // A semantic edit can focus a TextField without showing the native IME. There
        // is nothing to dismiss when insets explicitly report it hidden; unknown state
        // still uses native admission, just like a visible keyboard.
        val hidden =
            compose.runOnIdle {
                ViewCompat.getRootWindowInsets(attached)?.isVisible(WindowInsetsCompat.Type.ime()) == false
            }
        if (hidden) return
        val view = keyboardView(target)
        onView(isRoot()).inRoot(withDecorView(sameInstance(view.rootView))).perform(closeSoftKeyboard())
    }

    /** Move focus off the editor and let IME dismissal finish before sending Back to the dialog. */
    fun dismissDialogWithBack(target: SemanticsNodeInteraction) {
        val view = keyboardView(target)
        target.performSemanticsAction(SemanticsActions.RequestFocus)
        awaitFocus(target)
        closeKeyboard(target)
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.runOnIdle {
                ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == false
            }
        }
        sendKey(target, KeyEvent.KEYCODE_BACK)
    }

    /** Routes a native key through the target's attached window, rather than global input focus. */
    fun sendKey(
        target: SemanticsNodeInteraction,
        keyCode: Int,
    ) {
        val view = keyboardView(target)
        onView(isRoot()).inRoot(withDecorView(sameInstance(view.rootView))).perform(pressKey(keyCode))
    }

    @Suppress("DEPRECATION") // Restore the platform mode even if the Activity rule has already closed.
    override fun after() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            activityScreenFlags.forEach { (decor, previous) -> decor.keepScreenOn = previous }
            activityScreenFlags.clear()
        }
        previousTouchMode?.let { InstrumentationRegistry.getInstrumentation().setInTouchMode(it) }
        previousTouchMode = null
    }
}

private val nativeDiagnosticReportLock = Any()

internal fun nativeDiagnosticArtifactDirectory(): File {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val supplied = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
    val root = supplied?.let(::File) ?: instrumentation.targetContext.filesDir
    return File(root, "native-window-diagnostics")
}

internal fun nativeFailureReport(diagnostics: String): String =
    synchronized(nativeDiagnosticReportLock) {
        val directory = nativeDiagnosticArtifactDirectory()
        val file = File(directory, "capture-${UUID.randomUUID()}.txt")
        val transport =
            AcknowledgedDiagnosticLog(
                write = { Log.e("NativeWindowDiagnostics", it) },
                read = {
                    nativeDiagnosticShell().read(
                        "sh -c 'logcat -d -v tag -b main -s NativeWindowDiagnostics:E | tail -n 32'",
                    )
                },
            )
        NativeWindowFailureReport(
            log = transport::append,
            complete = {
                val receipt = transport.complete()
                File(directory, "${file.name}.receipt").writeText(receipt, Charsets.UTF_8)
                Log.i("NativeWindowDiagnostics", receipt)
                receipt
            },
            retainArtifact = { bytes ->
                check(directory.isDirectory || directory.mkdirs())
                FileOutputStream(file).use { stream ->
                    stream.write(bytes)
                    stream.fd.sync()
                }
                val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                "Full diagnostic artifact: ${file.absolutePath}, bytes=${bytes.size}, sha256=$sha"
            },
        ).retain(diagnostics)
    }

internal fun nativeDiagnosticShell(): BoundedDiagnosticShell =
    BoundedDiagnosticShell(
        open = { command ->
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val script = "$command 2>&1; printf '\\ncommand_exit=%s\\n' \"${'$'}?\""
            // Runtime.exec tokenizes the command. Shell printf decodes one whitespace-free program.
            val encoded =
                script.toByteArray(Charsets.UTF_8).joinToString("") {
                    "\\" + (it.toInt() and 0xff).toString(8).padStart(3, '0')
                }
            val transport = "sh -c printf${'$'}{IFS}'$encoded'|sh"
            ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(transport))
        },
    )
