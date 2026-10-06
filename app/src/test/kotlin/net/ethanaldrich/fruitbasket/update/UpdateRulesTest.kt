package net.ethanaldrich.fruitbasket.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The manifest rules, with a stand-in for the signature check (fbandroid's real minisign check
 * has its own Rust tests and runs end to end in the instrumented UpdateFlowTest).
 */
class UpdateRulesTest {
    private val good = "GOOD"
    private val verify: (ByteArray, String) -> Boolean = { _, sig -> sig == good }

    private fun manifest(
        schema: Int = 1,
        generated: String = "2026-10-07T12:00:00Z",
        versionCode: Long = 2,
        minSdk: Int = 29,
        url: String = "https://projects.ethanaldrich.net/fruit-basket/android/releases/v0.2.0/fruit-basket-android-v0.2.0.apk",
        size: Long = 28_000_000,
        sha256: String = "a".repeat(64),
    ) = """
        {
         "schema": $schema,
         "generated": "$generated",
         "versionName": "0.2.0",
         "versionCode": $versionCode,
         "minSdk": $minSdk,
         "url": "$url",
         "size": $size,
         "sha256": "$sha256",
         "notes": "In-app updates"
        }
    """.trimIndent().toByteArray()

    private fun evaluate(
        bytes: ByteArray = manifest(),
        sig: String? = good,
        newest: String? = null,
        installed: Long = 1,
        sdk: Int = 35,
    ) = UpdateRules.evaluate(bytes, sig, verify, newest, installed, sdk)

    private fun rejected(result: CheckResult, containing: String) {
        assertTrue("expected a rejection, got $result", result is CheckResult.Rejected)
        val reason = (result as CheckResult.Rejected).reason
        assertTrue("\"$reason\" should mention \"$containing\"", reason.contains(containing))
        assertNull(result.accepted)
    }

    @Test
    fun aNewerSignedManifestIsOffered() {
        val result = evaluate()
        assertTrue(result is CheckResult.Available)
        assertEquals(2L, result.accepted!!.versionCode)
        assertEquals("In-app updates", result.accepted!!.notes)
        assertNull(result.accepted!!.notesUrl)
    }

    @Test
    fun unsignedAndBadlySignedAreRefused() {
        rejected(evaluate(sig = null), "isn't signed")
        rejected(evaluate(sig = " "), "isn't signed")
        rejected(evaluate(sig = "BAD"), "signature")
    }

    @Test
    fun theSignatureIsCheckedBeforeAnythingIsParsed() {
        rejected(evaluate(bytes = "not json".toByteArray(), sig = "BAD"), "signature")
        rejected(evaluate(bytes = "not json".toByteArray()), "can't be read")
        rejected(evaluate(bytes = ByteArray(UpdateRules.MANIFEST_LIMIT + 1)), "too large")
    }

    @Test
    fun anotherSchemaIsNoUpdate() {
        rejected(evaluate(manifest(schema = 2)), "schema 2")
        rejected(evaluate(manifest(schema = 0)), "schema 0")
    }

    @Test
    fun anOlderManifestIsAReplay() {
        rejected(evaluate(newest = "2026-10-08T00:00:00Z"), "older")
        // The same one again is fine (the daily check sees it every day).
        assertTrue(evaluate(newest = "2026-10-07T12:00:00Z") is CheckResult.Available)
        assertTrue(evaluate(newest = "2026-10-01T00:00:00Z") is CheckResult.Available)
        rejected(evaluate(manifest(generated = "2026-10-07 12:00:00")), "date")
        rejected(evaluate(manifest(generated = "2026-10-07T12:00:00+00:00")), "date")
    }

    @Test
    fun noDowngradeOrSameVersionIsOffered() {
        assertTrue(evaluate(installed = 2) is CheckResult.UpToDate)
        assertTrue(evaluate(installed = 3) is CheckResult.UpToDate)
        assertTrue(evaluate(manifest(versionCode = 1), installed = 2) is CheckResult.UpToDate)
        // Up to date still counts as accepted, so its date guards against replays.
        assertEquals("2026-10-07T12:00:00Z", evaluate(installed = 2).accepted!!.generated)
    }

    @Test
    fun aNewerAndroidRequirementIsNotOffered() {
        assertTrue(evaluate(manifest(minSdk = 36), sdk = 35) is CheckResult.UpToDate)
        assertTrue(evaluate(manifest(minSdk = 35), sdk = 35) is CheckResult.Available)
    }

    @Test
    fun theApkMustComeFromTheSiteOverHttps() {
        rejected(evaluate(manifest(url = "http://projects.ethanaldrich.net/x.apk")), "projects.ethanaldrich.net")
        rejected(evaluate(manifest(url = "https://projects.ethanaldrich.net.example.com/x.apk")), "projects.ethanaldrich.net")
        rejected(evaluate(manifest(url = "https://example.com/projects.ethanaldrich.net/x.apk")), "projects.ethanaldrich.net")
        rejected(evaluate(manifest(url = "https://projects.ethanaldrich.net")), "projects.ethanaldrich.net")
    }

    @Test
    fun sizeAndChecksumMustBeSane() {
        rejected(evaluate(manifest(size = 0)), "size")
        rejected(evaluate(manifest(size = UpdateRules.APK_LIMIT + 1)), "size")
        rejected(evaluate(manifest(sha256 = "A".repeat(64))), "checksum")
        rejected(evaluate(manifest(sha256 = "a".repeat(63))), "checksum")
    }

    @Test
    fun theLiveManifestParses() {
        // Fetched from the site on 2026-10-06; fbandroid's tests check its signature.
        val bytes = File("../rust/fbandroid/tests/data/update.json").readBytes()
        val result = evaluate(bytes = bytes, installed = 1)
        assertTrue(result is CheckResult.UpToDate)
        val m = result.accepted!!
        assertEquals("0.1.0", m.versionName)
        assertEquals(27_845_235L, m.size)
        assertEquals("https://projects.ethanaldrich.net/fruit-basket/android/releases/v0.1.0/README", m.notesUrl)
        assertTrue(evaluate(bytes = bytes, installed = 0) is CheckResult.Available)
    }

    @Test
    fun releaseBuildsIgnoreTheOverrides() {
        val release = UpdateConfig.forBuild(debug = false, manifestUrl = "http://127.0.0.1:8080/update.json", publicKey = "RWQ...")
        assertEquals(UpdateRules.MANIFEST_URL, release.manifestUrl)
        assertNull(release.publicKey)
        assertFalse(release.isOverridden)
        assertEquals("https://projects.ethanaldrich.net", release.origin)

        val debug = UpdateConfig.forBuild(debug = true, manifestUrl = "http://127.0.0.1:8080/update.json", publicKey = "RWQ...")
        assertEquals("http://127.0.0.1:8080", debug.origin)
        assertEquals("http://127.0.0.1:8080/update.json.minisig", debug.signatureUrl)
        assertTrue(debug.isOverridden)
        assertEquals(UpdateConfig(), UpdateConfig.forBuild(debug = true, manifestUrl = null, publicKey = null))
    }

    @Test
    fun aDebugOriginIsHonoured() {
        val bytes = manifest(url = "http://127.0.0.1:8080/app.apk")
        assertTrue(UpdateRules.evaluate(bytes, good, verify, null, 1, 35, origin = "http://127.0.0.1:8080") is CheckResult.Available)
        rejected(UpdateRules.evaluate(bytes, good, verify, null, 1, 35), "projects.ethanaldrich.net")
    }
}
