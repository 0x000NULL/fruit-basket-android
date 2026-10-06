package net.ethanaldrich.fruitbasket.update

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.ethanaldrich.fruitbasket.BuildConfig
import net.ethanaldrich.fruitbasket.storage.Prefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Check → download → verify, in process, against a local server and a throwaway key, up to
 * "verified, ready to install" (Ready). The install itself is InstallerTest (a stub app) and
 * scripts/update-survival.sh (this app, over adb).
 */
@RunWith(AndroidJUnit4::class)
class UpdateFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val key = ThrowawayKey()
    private lateinit var server: TestServer
    private lateinit var prefs: Prefs
    private val updaters = mutableListOf<Updater>()

    private val apkBytes by lazy { appApk().readBytes() }

    @Before
    fun setUp() {
        server = TestServer()
        context.getSharedPreferences("update-test", Context.MODE_PRIVATE).edit().clear().commit()
        prefs = Prefs(context.getSharedPreferences("update-test", Context.MODE_PRIVATE))
    }

    @After
    fun tearDown() {
        main { updaters.forEach { it.dismiss() } }
        server.close()
    }

    private fun <T> main(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    /** The installed version is one below this build, so this build's own APK is "newer". */
    private fun updater(installed: Long = BuildConfig.VERSION_CODE - 1L, publicKey: String? = key.publicKey, now: () -> Long = System::currentTimeMillis) =
        main { Updater(context, prefs, UpdateConfig(server.url("update.json"), publicKey), installed, now = now) }
            .also { updaters += it }

    private fun publish(json: ByteArray, signature: String? = key.sign(json)) {
        server.serve("update.json", json)
        server.serve("update.json.minisig", signature?.toByteArray())
    }

    /** This app's APK, offered as versionCode [versionCode]. */
    private fun publishApp(versionCode: Long = BuildConfig.VERSION_CODE.toLong(), sha256: String = sha256(apkBytes), generated: String = "2026-10-07T12:00:00Z") {
        server.serve("app.apk", TestServer.Route({ apkBytes }))
        publish(manifestJson(versionCode, server.url("app.apk"), apkBytes.size.toLong(), sha256, generated))
    }

    private fun await(updater: Updater, timeoutMs: Long = 60_000, done: (UpdateState) -> Boolean): UpdateState {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val state = main { updater.state }
            if (done(state)) return state
            Thread.sleep(50)
        }
        fail("timed out; state is ${main { updater.state }}")
        error("unreachable")
    }

    private fun settled(state: UpdateState) =
        state !is UpdateState.Checking && state !is UpdateState.Downloading && state !is UpdateState.Verifying

    private fun checkNow(updater: Updater): UpdateState {
        main { updater.check() }
        return await(updater, done = ::settled)
    }

    private fun downloadNow(updater: Updater): UpdateState {
        main { updater.download() }
        return await(updater, done = ::settled)
    }

    private fun assertCheckFailed(state: UpdateState, containing: String) {
        assertTrue("expected CheckFailed, got $state", state is UpdateState.CheckFailed)
        val message = (state as UpdateState.CheckFailed).message
        assertTrue("\"$message\" should mention \"$containing\"", message.contains(containing))
    }

    @Test
    fun checkDownloadAndVerifyReachReadyToInstall() {
        publishApp()
        val updater = updater()
        val offered = checkNow(updater)
        assertTrue("expected Available, got $offered", offered is UpdateState.Available)
        assertEquals("2026-10-07T12:00:00Z", prefs.newestManifestGenerated)
        assertTrue(prefs.lastUpdateCheck > 0)

        val ready = downloadNow(updater)
        assertTrue("expected Ready, got $ready", ready is UpdateState.Ready)
        val apk = (ready as UpdateState.Ready).apk
        assertEquals(apk.parentFile, updater.dir)
        assertEquals(sha256(apkBytes), sha256(apk.readBytes()))
    }

    @Test
    fun aBadSignatureIsRefused() {
        val json = manifestJson(BuildConfig.VERSION_CODE.toLong(), server.url("app.apk"), 1, "a".repeat(64))
        val tampered = json.decodeToString().replace("\"minSdk\": 29", "\"minSdk\": 28").toByteArray()
        publish(tampered, key.sign(json))
        assertCheckFailed(checkNow(updater()), "signature")
        assertEquals(null, prefs.newestManifestGenerated)
    }

    @Test
    fun anotherKeysSignatureIsRefused() {
        publishApp()
        assertCheckFailed(checkNow(updater(publicKey = ThrowawayKey().publicKey)), "signature")
        // The compiled-in key (what a release build uses) refuses the throwaway one.
        assertCheckFailed(checkNow(updater(publicKey = null)), "signature")
    }

    @Test
    fun anUnsignedManifestIsRefused() {
        publish(manifestJson(BuildConfig.VERSION_CODE.toLong(), server.url("app.apk"), 1, "a".repeat(64)), signature = null)
        assertCheckFailed(checkNow(updater()), "isn't signed")
    }

    @Test
    fun aBadSha256IsRefusedAfterDownload() {
        publishApp(sha256 = "0".repeat(64))
        val updater = updater()
        assertTrue(checkNow(updater) is UpdateState.Available)
        val failed = downloadNow(updater)
        assertTrue("expected Failed, got $failed", failed is UpdateState.Failed)
        failed as UpdateState.Failed
        assertEquals("Update refused", failed.title)
        assertTrue(failed.message, failed.message.contains("checksum"))
        assertTrue("nothing verified is left behind", updater.dir.listFiles().orEmpty().none { it.name.endsWith(".apk") })
    }

    @Test
    fun aDowngradeIsRefused() {
        // A replay of an older manifest than one already accepted.
        prefs.newestManifestGenerated = "2026-10-08T00:00:00Z"
        publishApp(generated = "2026-10-07T12:00:00Z")
        assertCheckFailed(checkNow(updater()), "older")
        assertEquals("2026-10-08T00:00:00Z", prefs.newestManifestGenerated)

        // A signed, current manifest naming an older or the same version offers nothing.
        prefs.newestManifestGenerated = null
        val updater = updater(installed = BuildConfig.VERSION_CODE.toLong())
        val state = checkNow(updater)
        assertTrue("expected UpToDate, got $state", state is UpdateState.UpToDate)
        main { updater.download() }
        assertTrue(main { updater.state } is UpdateState.UpToDate)
    }

    @Test
    fun anotherAppIsRefused() {
        val stub = stubApk()
        server.serve("app.apk", stub)
        publish(manifestJson(BuildConfig.VERSION_CODE.toLong(), server.url("app.apk"), stub.size.toLong(), sha256(stub)))
        val updater = updater()
        assertTrue(checkNow(updater) is UpdateState.Available)
        val failed = downloadNow(updater)
        assertTrue("expected Failed, got $failed", failed is UpdateState.Failed)
        assertTrue((failed as UpdateState.Failed).message, failed.message.contains("different app"))
    }

    @Test
    fun theApkMustBeTheVersionTheManifestNames() {
        publishApp(versionCode = BuildConfig.VERSION_CODE + 1L)
        val updater = updater()
        assertTrue(checkNow(updater) is UpdateState.Available)
        val failed = downloadNow(updater)
        assertTrue((failed as UpdateState.Failed).message, failed.message.contains("isn't the version"))
    }

    @Test
    fun aDroppedDownloadCanBeTriedAgain() {
        publishApp()
        server.serve("app.apk", TestServer.Route({ apkBytes }, cutAfter = apkBytes.size / 3))
        val updater = updater()
        assertTrue(checkNow(updater) is UpdateState.Available)
        val stopped = downloadNow(updater)
        assertTrue("expected Failed, got $stopped", stopped is UpdateState.Failed)
        assertEquals("Download stopped", (stopped as UpdateState.Failed).title)
        assertTrue((stopped.atBytes ?: 0) > 0)

        server.serve("app.apk", TestServer.Route({ apkBytes }))
        assertTrue(downloadNow(updater) is UpdateState.Ready)
    }

    @Test
    fun cancelStopsADownload() {
        publishApp()
        server.serve("app.apk", TestServer.Route({ apkBytes }, slow = true))
        val updater = updater()
        assertTrue(checkNow(updater) is UpdateState.Available)
        main { updater.download() }
        await(updater) { it is UpdateState.Downloading && it.bytes > 0 }
        main { updater.cancel() }
        assertTrue(main { updater.state } is UpdateState.Available)
        Thread.sleep(500)
        assertTrue("a cancelled download stays cancelled", main { updater.state } is UpdateState.Available)
    }

    @Test
    fun theLaunchCheckIsDailyAndNeverDuringPlay() {
        publishApp()
        var now = 10 * Updater.DAY_MS
        val updater = updater(now = { now })

        prefs.lastUpdateCheck = now - Updater.DAY_MS + 60_000
        main { updater.checkOnLaunch(playing = false) }
        assertEquals(UpdateState.Idle, main { updater.state })

        prefs.lastUpdateCheck = now - Updater.DAY_MS
        main { updater.checkOnLaunch(playing = true) }
        assertEquals(UpdateState.Idle, main { updater.state })

        prefs.checkForUpdates = false
        main { updater.checkOnLaunch(playing = false) }
        assertEquals(UpdateState.Idle, main { updater.state })

        prefs.checkForUpdates = true
        main { updater.checkOnLaunch(playing = false) }
        assertTrue(await(updater, done = ::settled) is UpdateState.Available)
        assertEquals(now, prefs.lastUpdateCheck)

        // Settings › Check now ignores the day.
        now += 1000
        main { updater.dismiss() }
        assertTrue(checkNow(updater) is UpdateState.Available)
        assertEquals(now, prefs.lastUpdateCheck)
    }
}
