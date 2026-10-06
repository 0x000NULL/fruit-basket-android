package net.ethanaldrich.fruitbasket.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import net.ethanaldrich.fruitbasket.storage.Prefs
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Where an update is. Compose reads it through [Updater.state]. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val manifest: UpdateManifest) : UpdateState

    /** The check itself failed (offline, or a manifest that broke a rule). */
    data class CheckFailed(val message: String) : UpdateState

    data class Available(val manifest: UpdateManifest) : UpdateState
    data class Downloading(val manifest: UpdateManifest, val bytes: Long) : UpdateState
    data class Verifying(val manifest: UpdateManifest) : UpdateState

    /** Downloaded and verified: size, sha256, package name and signing certificate. */
    data class Ready(val manifest: UpdateManifest, val apk: File) : UpdateState

    /** Android won't let Fruit Basket install apps yet; Settings › Install unknown apps. */
    data class NeedsPermission(val manifest: UpdateManifest, val apk: File) : UpdateState
    data class Installing(val manifest: UpdateManifest, val apk: File) : UpdateState

    /** Nothing was installed. [atBytes] is how far a download got, when one stopped. */
    data class Failed(val manifest: UpdateManifest, val title: String, val message: String, val atBytes: Long? = null) : UpdateState

    /** The update the Basket card shows, if any. */
    val update: UpdateManifest?
        get() = when (this) {
            is Available -> manifest
            is Downloading -> manifest
            is Verifying -> manifest
            is Ready -> manifest
            is NeedsPermission -> manifest
            is Installing -> manifest
            is Failed -> manifest
            else -> null
        }
}

/**
 * In-app updates from the site's signed manifest (docs/PLAN.md, v0.2.0): check, download into
 * the cache, verify, and hand the APK to [Installer]. Nothing downloads or installs without a
 * tap; the only automatic step is the check, at most once a day, on launch, never during play.
 *
 * Main thread, apart from the worker that does the network and file work.
 */
class Updater(
    context: Context,
    private val prefs: Prefs,
    val config: UpdateConfig,
    /** The installed app's versionCode; tests pass lower ones. */
    private val installedVersionCode: Long,
    private val verify: (ByteArray, String) -> Boolean = { bytes, sig -> NativeUpdate.verify(bytes, sig, config.publicKey) },
    private val now: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
        private const val TAG = "FruitBasket.update"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val SIGNATURE_LIMIT = 4096
    }

    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "FruitBasket.update") }

    /** Bumped by every new download and by Cancel; a stale worker's results are dropped. */
    private val generation = AtomicInteger()

    val dir = File(context.cacheDir, "updates")

    var state by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set

    /** Starts Android's own screens (install confirmation, Install unknown apps); set by the activity. */
    var startActivity: (Intent) -> Unit = { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    var installer = Installer(context)

    /**
     * Whether Android lets Fruit Basket install apps (Install unknown apps). The screenshot tour
     * swaps it to show the walkthrough: revoking the real permission kills the app's process,
     * and with it the test.
     */
    var canInstall: () -> Boolean = { this.context.packageManager.canRequestPackageInstalls() }

    private val busy: Boolean
        get() = state is UpdateState.Checking || state is UpdateState.Downloading ||
            state is UpdateState.Verifying || state is UpdateState.Installing

    /** The launch check: switched on, a day since the last, and no game playing. */
    fun checkOnLaunch(playing: Boolean) {
        if (playing || !prefs.checkForUpdates || state != UpdateState.Idle) return
        if (now() - prefs.lastUpdateCheck < DAY_MS) return
        check()
    }

    /** Settings › Check now (and the launch check). */
    fun check() {
        if (busy) return
        state = UpdateState.Checking
        val newest = prefs.newestManifestGenerated
        worker.execute {
            val outcome: Result<CheckResult> = runCatching {
                val bytes = get(config.manifestUrl, UpdateRules.MANIFEST_LIMIT + 1L)
                    ?: return@runCatching CheckResult.Rejected("There's no update list.")
                val sig = get(config.signatureUrl, SIGNATURE_LIMIT.toLong())?.decodeToString()
                UpdateRules.evaluate(bytes, sig, verify, newest, installedVersionCode, Build.VERSION.SDK_INT, config.origin)
            }
            main.post { finishCheck(outcome) }
        }
    }

    private fun finishCheck(outcome: Result<CheckResult>) {
        prefs.lastUpdateCheck = now()
        val result = outcome.getOrElse {
            Log.i(TAG, "check failed", it)
            state = UpdateState.CheckFailed("Couldn't reach ${config.origin.substringAfter("://")}.")
            return
        }
        result.accepted?.let { m ->
            val newest = prefs.newestManifestGenerated
            if (newest == null || m.generated > newest) prefs.newestManifestGenerated = m.generated
        }
        state = when (result) {
            is CheckResult.Available -> UpdateState.Available(result.accepted)
            is CheckResult.UpToDate -> {
                worker.execute { dir.deleteRecursively() }
                UpdateState.UpToDate(result.accepted)
            }
            is CheckResult.Rejected -> {
                Log.w(TAG, "manifest rejected: ${result.reason}")
                UpdateState.CheckFailed(result.reason)
            }
        }
    }

    /** The Basket card's Update (and Try again): download, then verify. */
    fun download() {
        val manifest = when (val s = state) {
            is UpdateState.Available -> s.manifest
            is UpdateState.Failed -> s.manifest
            else -> return
        }
        val token = generation.incrementAndGet()
        state = UpdateState.Downloading(manifest, 0)
        worker.execute {
            val outcome = runCatching { fetchAndVerify(manifest, token) }
            main.post {
                if (generation.get() != token) return@post
                state = outcome.fold(
                    { UpdateState.Ready(manifest, it) },
                    { failure(manifest, it) },
                )
            }
        }
    }

    /** Stops a download and goes back to the offer. */
    fun cancel() {
        val manifest = state.update ?: return
        if (state is UpdateState.Installing) return
        generation.incrementAndGet()
        state = UpdateState.Available(manifest)
        worker.execute { dir.deleteRecursively() }
    }

    /** Back to nothing on screen (the card's Not now after a failure). */
    fun dismiss() {
        if (busy) return
        generation.incrementAndGet()
        state = UpdateState.Idle
        worker.execute { dir.deleteRecursively() }
    }

    /** The Basket card's Install, once verified. */
    fun install() {
        val (manifest, apk) = when (val s = state) {
            is UpdateState.Ready -> s.manifest to s.apk
            is UpdateState.NeedsPermission -> s.manifest to s.apk
            else -> return
        }
        if (!canInstall()) {
            state = UpdateState.NeedsPermission(manifest, apk)
            return
        }
        state = UpdateState.Installing(manifest, apk)
        worker.execute {
            try {
                installer.install(apk, context.packageName) { status -> installStatus(manifest, apk, status) }
            } catch (e: Exception) {
                Log.w(TAG, "install session failed", e)
                main.post { state = UpdateState.Failed(manifest, "Not installed", "Android couldn't start the install. Fruit Basket hasn't changed.") }
            }
        }
    }

    private fun installStatus(manifest: UpdateManifest, apk: File, status: Installer.Status) {
        when (status) {
            is Installer.Status.NeedsUser -> startActivity(status.intent)
            // Android replaces the app and ends this process; this shows only for a moment.
            Installer.Status.Success -> state = UpdateState.Idle
            is Installer.Status.Failure -> state = if (status.aborted) {
                UpdateState.Ready(manifest, apk)
            } else {
                Log.w(TAG, "install failed: ${status.code} ${status.message}")
                UpdateState.Failed(manifest, "Not installed", "Android didn't install it (${status.message ?: "code ${status.code}"}). Fruit Basket hasn't changed.")
            }
        }
    }

    /** Settings › Install unknown apps, on Fruit Basket's own page. */
    fun openInstallPermission() {
        startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
    }

    /** Back from Settings with the permission granted: carry on with the install. */
    fun resumed() {
        if (state is UpdateState.NeedsPermission && canInstall()) install()
    }

    // ---- Worker ----

    /** GET [url]: the body (cut off just past [limit] bytes), or null for a 404. */
    private fun get(url: String, limit: Long): ByteArray? {
        val connection = open(url)
        try {
            if (connection.responseCode == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${connection.responseCode} for $url")
            return connection.inputStream.use { it.readLimited(limit) }
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            instanceFollowRedirects = true
            setRequestProperty("Cache-Control", "no-cache")
        }

    private fun InputStream.readLimited(limit: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            total += n
            // Past the limit is enough to tell; the caller refuses it.
            if (total > limit) break
        }
        return out.toByteArray()
    }

    /** Downloads [manifest]'s APK into [dir] and checks it in the manifest's order. */
    private fun fetchAndVerify(manifest: UpdateManifest, token: Int): File {
        dir.deleteRecursively()
        dir.mkdirs()
        val part = File(dir, "fruit-basket-${manifest.versionCode}.apk.part")
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        val connection = open(manifest.url)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${connection.responseCode}")
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    var lastPost = 0L
                    while (true) {
                        if (generation.get() != token) throw Cancelled()
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > manifest.size) throw Refused("The download is bigger than the update list says.")
                        output.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        val t = System.nanoTime()
                        if (t - lastPost > 100_000_000L) {
                            lastPost = t
                            val bytes = total
                            main.post { if (generation.get() == token) state = UpdateState.Downloading(manifest, bytes) }
                        }
                    }
                }
            }
        } catch (e: IOException) {
            throw Stopped(total, e)
        } finally {
            connection.disconnect()
        }
        main.post { if (generation.get() == token) state = UpdateState.Verifying(manifest) }
        try {
            if (total != manifest.size) {
                throw if (total < manifest.size) Stopped(total, IOException("short")) else Refused("The download's size is wrong.")
            }
            if (digest.digest().toHex() != manifest.sha256) throw Refused("The download doesn't match the checksum the site signed.")
            val apk = File(dir, "fruit-basket-${manifest.versionCode}.apk")
            if (!part.renameTo(apk)) throw IOException("rename")
            checkPackage(apk, manifest)
            return apk
        } catch (e: Exception) {
            part.delete()
            File(dir, "fruit-basket-${manifest.versionCode}.apk").delete()
            throw e
        }
    }

    /** The APK must be this app, at the manifest's version, signed with the installed app's key. */
    private fun checkPackage(apk: File, manifest: UpdateManifest) {
        val pm = context.packageManager
        val archive = archiveInfo(pm, apk) ?: throw Refused("The download isn't an Android app.")
        if (archive.packageName != context.packageName) throw Refused("The download is a different app.")
        if (archive.longVersionCode != manifest.versionCode) throw Refused("The download isn't the version the update list names.")
        val installed = installedInfo(pm)
        val theirs = archive.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        val mine = installed.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        if (theirs.isEmpty() || theirs != mine) throw Refused("The download isn't signed by Fruit Basket's key.")
    }

    @Suppress("DEPRECATION")
    private fun archiveInfo(pm: PackageManager, apk: File): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else {
            pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
        }

    @Suppress("DEPRECATION")
    private fun installedInfo(pm: PackageManager): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }

    private fun failure(manifest: UpdateManifest, e: Throwable): UpdateState = when (e) {
        is Stopped -> UpdateState.Failed(
            manifest,
            "Download stopped",
            "The connection dropped. Nothing was installed, and Fruit Basket still works. Trying again starts the download over.",
            atBytes = e.bytes,
        )
        is Refused -> UpdateState.Failed(manifest, "Update refused", "${e.message} Nothing was installed.")
        else -> {
            Log.w(TAG, "download failed", e)
            UpdateState.Failed(manifest, "Download stopped", "Something went wrong saving the update. Nothing was installed.")
        }
    }

    private class Cancelled : Exception()
    private class Stopped(val bytes: Long, cause: Throwable) : Exception(cause)
    private class Refused(message: String) : Exception(message)
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
