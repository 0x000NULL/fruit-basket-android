package net.ethanaldrich.fruitbasket.update

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.ethanaldrich.fruitbasket.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * A real PackageInstaller session, committed, on the :installstub app (its own package): an
 * update of the app under test would end this test's process. Android's confirmation is
 * clicked through accessibility, as a user would.
 */
@RunWith(AndroidJUnit4::class)
class InstallerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation
    private lateinit var apk: File

    @Before
    fun setUp() {
        // What Settings › Install unknown apps › Allow from this source does.
        shell("appops set ${context.packageName} REQUEST_INSTALL_PACKAGES allow")
        shell("pm uninstall $STUB_PACKAGE")
        apk = File(context.cacheDir, "installstub.apk").apply { writeBytes(stubApk()) }
    }

    @After
    fun tearDown() {
        shell("pm uninstall $STUB_PACKAGE")
        // REQUEST_INSTALL_PACKAGES stays allowed: taking it away kills the app's process, which
        // is this test's own (CI run 37499674208). connectedDebugAndroidTest uninstalls the app
        // afterwards, which resets it.
        apk.delete()
    }

    @Test
    fun aSessionInstallsAndThenUpdatesWithoutAsking() {
        assertTrue(context.packageManager.canRequestPackageInstalls())
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            // A first install always asks; tap Install.
            val first = install(scenario, confirm = true)
            assertEquals(Installer.Status.Success, first.last())
            assertTrue("Android asked first", first.any { it is Installer.Status.NeedsUser })
            assertTrue(isInstalled())
            assertEquals("Fruit Basket is the stub's installer of record", context.packageName, installerOfRecord())

            // Installing over it: Fruit Basket installed the current version, so on Android 12+
            // USER_ACTION_NOT_REQUIRED skips the confirmation (the app's own updates, after the first).
            val second = install(scenario, confirm = false)
            assertEquals(Installer.Status.Success, second.last())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                assertFalse("no confirmation the second time", second.any { it is Installer.Status.NeedsUser })
            }
        }
    }

    @Test
    fun sayingNoIsReportedAsAborted() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val statuses = install(scenario, confirm = false, cancel = true)
            val last = statuses.last()
            assertTrue("expected an aborted failure, got $last", last is Installer.Status.Failure && last.aborted)
            assertFalse(isInstalled())
        }
    }

    /** Commits a session for the stub and returns every status up to the final one. */
    private fun install(scenario: ActivityScenario<MainActivity>, confirm: Boolean, cancel: Boolean = false): List<Installer.Status> {
        val statuses = LinkedBlockingQueue<Installer.Status>()
        Installer(context).install(apk, STUB_PACKAGE) { statuses.put(it) }
        val seen = mutableListOf<Installer.Status>()
        while (true) {
            val status = statuses.poll(60, TimeUnit.SECONDS) ?: error("no install status after 60 s; seen $seen")
            seen += status
            when (status) {
                is Installer.Status.NeedsUser -> {
                    scenario.onActivity { it.startActivity(status.intent) }
                    when {
                        confirm -> clickButton("Install", "Update")
                        cancel -> clickButton("Cancel")
                        else -> error("Android asked for confirmation unexpectedly")
                    }
                }
                else -> return seen
            }
        }
    }

    /** Clicks the package installer's button labelled one of [labels] (whole label, any case). */
    private fun clickButton(vararg labels: String) {
        val info = automation.serviceInfo
        if (info.flags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS == 0) {
            info.flags = info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = info
        }
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            val button = automation.windows.mapNotNull { it.root }.firstNotNullOfOrNull { root ->
                labels.firstNotNullOfOrNull { label ->
                    root.findAccessibilityNodeInfosByText(label).firstOrNull { node ->
                        node.isClickable && node.isEnabled && labels.any { node.text?.toString().equals(it, ignoreCase = true) }
                    }
                }
            }
            if (button != null && button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            Thread.sleep(250)
        }
        error("no ${labels.joinToString("/")} button appeared; on screen: ${screenText()}")
    }

    /** Each window's title and the text of its clickable nodes, for a failure message. */
    private fun screenText(): String = automation.windows.joinToString(" | ") { w ->
        val texts = mutableListOf<String>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 30) return
            if (n.isClickable) n.text?.let { texts += it.toString() }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(w.root, 0)
        "${w.title ?: w.type}: ${texts.joinToString(", ")}"
    }

    // Through the shell: package visibility (targetSdk 30+) hides the stub from the app's own
    // PackageManager, and the app has no <queries> for it.
    private fun isInstalled(): Boolean = shell("pm list packages $STUB_PACKAGE").lines().any { it.trim() == "package:$STUB_PACKAGE" }

    /** `pm list packages -i`: "package:<name>  installer=<installer>". */
    private fun installerOfRecord(): String? =
        shell("pm list packages -i $STUB_PACKAGE").lines()
            .firstOrNull { it.startsWith("package:$STUB_PACKAGE ") }
            ?.substringAfter("installer=")?.trim()

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { it.readBytes().decodeToString() }
}
