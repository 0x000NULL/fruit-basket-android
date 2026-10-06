package net.ethanaldrich.fruitbasket.update

import androidx.test.platform.app.InstrumentationRegistry
import org.bouncycastle.crypto.digests.Blake2bDigest
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * A throwaway minisign key, made fresh per test: the `.minisig` format (prehashed "ED":
 * Ed25519 over BLAKE2b-512, then the global signature over the signature and the trusted
 * comment), so fbandroid's minisign-verify checks it exactly as it checks the site's.
 */
class ThrowawayKey {
    private val random = SecureRandom()
    private val secret = Ed25519PrivateKeyParameters(random)
    private val keyId = ByteArray(8).also(random::nextBytes)

    /** Base64, the second line of a minisign `.pub`: the debug key override. */
    val publicKey: String = b64("Ed".toByteArray() + keyId + secret.generatePublicKey().encoded)

    fun sign(data: ByteArray): String {
        val hash = Blake2bDigest(512).run {
            update(data, 0, data.size)
            ByteArray(64).also { doFinal(it, 0) }
        }
        val signature = ed25519(hash)
        val trusted = "timestamp:0\tfile:update.json\thashed"
        val global = ed25519(signature + trusted.toByteArray())
        return "untrusted comment: throwaway test key\n" +
            "${b64("ED".toByteArray() + keyId + signature)}\n" +
            "trusted comment: $trusted\n" +
            "${b64(global)}\n"
    }

    private fun ed25519(message: ByteArray): ByteArray = Ed25519Signer().run {
        init(true, secret)
        update(message, 0, message.size)
        generateSignature()
    }

    private fun b64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
}

/**
 * A plain-http server on 127.0.0.1 (debug builds allow cleartext there): `GET /<path>` answers
 * with what [serve] put there, else 404. [Route.cutAfter] closes the connection early, as a
 * dropped download does; [Route.slow] trickles the body so a download can be caught midway.
 */
class TestServer : AutoCloseable {
    class Route(val body: () -> ByteArray, val cutAfter: Int? = null, val slow: Boolean = false)

    // 127.0.0.1 itself: on Android getLoopbackAddress() is ::1, which the http://127.0.0.1 URLs miss.
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val routes = ConcurrentHashMap<String, Route>()
    val base = "http://127.0.0.1:${socket.localPort}"

    init {
        thread(isDaemon = true, name = "TestServer") {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { client.use(::answer) }
            }
        }
    }

    fun serve(path: String, bytes: ByteArray?) = serve(path, bytes?.let { b -> Route({ b }) })

    fun serve(path: String, route: Route?) {
        if (route == null) routes.remove(path) else routes[path] = route
    }

    fun url(path: String) = "$base/$path"

    private fun answer(client: Socket) {
        val request = client.getInputStream().bufferedReader().readLine() ?: return
        val path = request.split(' ').getOrNull(1)?.trimStart('/') ?: return
        val out = client.getOutputStream()
        val route = routes[path]
        if (route == null) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
            return
        }
        val body = route.body()
        out.write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
        val end = route.cutAfter ?: body.size
        runCatching { writeBody(out, body, end, route.slow) }
        out.flush()
    }

    private fun writeBody(out: OutputStream, body: ByteArray, end: Int, slow: Boolean) {
        val chunk = if (slow) 64 * 1024 else body.size.coerceAtLeast(1)
        var at = 0
        while (at < end) {
            val n = minOf(chunk, end - at)
            out.write(body, at, n)
            out.flush()
            at += n
            if (slow) Thread.sleep(150)
        }
    }

    override fun close() = socket.close()
}

/** A schema 1 manifest, as the site writes it. */
fun manifestJson(
    versionCode: Long,
    url: String,
    size: Long,
    sha256: String,
    generated: String = "2026-10-07T12:00:00Z",
    versionName: String = "0.3.0",
    notes: String = "Faster rewind\\nA new fruit is still growing",
) = """
    {
     "schema": 1,
     "generated": "$generated",
     "versionName": "$versionName",
     "versionCode": $versionCode,
     "minSdk": 29,
     "url": "$url",
     "size": $size,
     "sha256": "$sha256",
     "notes": "$notes",
     "notes_url": "https://projects.ethanaldrich.net/fruit-basket/android/"
    }
""".trimIndent().toByteArray()

fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

/** The installed app's own APK: this app, this version, this signing key. */
fun appApk(): File = File(InstrumentationRegistry.getInstrumentation().targetContext.applicationInfo.sourceDir)

/** The :installstub APK from the androidTest assets: another app, the same debug key. */
fun stubApk(): ByteArray =
    InstrumentationRegistry.getInstrumentation().context.assets.open("stub/installstub.apk").use { it.readBytes() }

const val STUB_PACKAGE = "net.ethanaldrich.fruitbasket.installstub"
