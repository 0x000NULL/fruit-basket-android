package net.ethanaldrich.fruitbasket.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The site's `fruit-basket/android/update.json` (schema 1), agreed with the site:
 * `generated` is UTC `YYYY-MM-DDTHH:MM:SSZ`, so it compares correctly as a string.
 */
@Serializable
data class UpdateManifest(
    val schema: Int,
    val generated: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val url: String,
    val size: Long,
    val sha256: String,
    val notes: String = "",
    @SerialName("notes_url") val notesUrl: String? = null,
)

/** What a check found. Only [Available] offers anything; the rest leave the app alone. */
sealed interface CheckResult {
    /** A signed, current manifest; its `generated` becomes the newest accepted. */
    val accepted: UpdateManifest? get() = null

    data class Available(override val accepted: UpdateManifest) : CheckResult
    data class UpToDate(override val accepted: UpdateManifest) : CheckResult
    data class Rejected(val reason: String) : CheckResult
}

/**
 * The rules for a downloaded manifest. Pure, so they're tested on the JVM; the signature check
 * itself is `verify` (fbandroid's minisign, through [NativeUpdate]).
 */
object UpdateRules {
    const val SCHEMA = 1

    /** The manifest and the APK come from here, over https, in release builds. */
    const val ORIGIN = "https://projects.ethanaldrich.net"
    const val MANIFEST_URL = "$ORIGIN/fruit-basket/android/update.json"

    /** The compiled-in key's minisign ID (fbandroid `update.rs`), shown on the update card. */
    const val KEY_ID = "9A7C56F99E6460E9"

    /** Larger than any manifest the site writes (fbandroid refuses more, too). */
    const val MANIFEST_LIMIT = 64 * 1024

    /** Far larger than the APK (27 MB at 0.1.0); stops a bad size from filling the cache. */
    const val APK_LIMIT = 512L * 1024 * 1024

    private val json = Json { ignoreUnknownKeys = true }
    private val generatedFormat = Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ""")
    private val sha256Format = Regex("[0-9a-f]{64}")

    /**
     * Checks [bytes] in order: the signature over these exact bytes, then the parse, schema,
     * `generated` against the newest accepted ([newestGenerated]), the APK's URL (under
     * [origin]), size and sha256, and only then whether it's newer than [installedVersionCode]
     * and runs on [sdkInt].
     */
    fun evaluate(
        bytes: ByteArray,
        minisig: String?,
        verify: (ByteArray, String) -> Boolean,
        newestGenerated: String?,
        installedVersionCode: Long,
        sdkInt: Int,
        origin: String = ORIGIN,
    ): CheckResult {
        if (minisig.isNullOrBlank()) return CheckResult.Rejected("The update list isn't signed.")
        if (bytes.size > MANIFEST_LIMIT) return CheckResult.Rejected("The update list is too large.")
        if (!verify(bytes, minisig)) return CheckResult.Rejected("The update list's signature doesn't match.")
        val manifest = runCatching { json.decodeFromString(UpdateManifest.serializer(), bytes.decodeToString()) }
            .getOrElse { return CheckResult.Rejected("The update list can't be read.") }
        if (manifest.schema != SCHEMA) return CheckResult.Rejected("The update list is a newer kind (schema ${manifest.schema}).")
        if (!generatedFormat.matches(manifest.generated)) return CheckResult.Rejected("The update list has no valid date.")
        if (newestGenerated != null && manifest.generated < newestGenerated) {
            return CheckResult.Rejected("The update list is older than one already seen.")
        }
        if (!manifest.url.startsWith("$origin/")) return CheckResult.Rejected("The update isn't on ${origin.substringAfter("://")}.")
        if (manifest.size <= 0 || manifest.size > APK_LIMIT) return CheckResult.Rejected("The update's size is wrong.")
        if (!sha256Format.matches(manifest.sha256)) return CheckResult.Rejected("The update's checksum is wrong.")
        return if (manifest.versionCode > installedVersionCode && manifest.minSdk <= sdkInt) {
            CheckResult.Available(manifest)
        } else {
            CheckResult.UpToDate(manifest)
        }
    }

    /** `https://host[:port]` of [url], for a debug override's origin. */
    fun originOf(url: String): String {
        val scheme = url.substringBefore("://", "")
        val host = url.substringAfter("://").substringBefore('/')
        return "$scheme://$host"
    }
}

/**
 * Where to look and which key to trust. Release builds always use the site and the
 * compiled-in key ([publicKey] null); debug builds may point both somewhere else (the
 * instrumented tests' local server and throwaway key, or a manifest made with fbtools).
 */
data class UpdateConfig(
    val manifestUrl: String = UpdateRules.MANIFEST_URL,
    val publicKey: String? = null,
) {
    val origin: String get() = UpdateRules.originOf(manifestUrl)
    val signatureUrl: String get() = "$manifestUrl.minisig"
    val isOverridden: Boolean get() = manifestUrl != UpdateRules.MANIFEST_URL || publicKey != null

    companion object {
        /** The overrides apply only when [debug]; a release build ignores them. */
        fun forBuild(debug: Boolean, manifestUrl: String?, publicKey: String?): UpdateConfig =
            if (!debug) UpdateConfig() else UpdateConfig(manifestUrl ?: UpdateRules.MANIFEST_URL, publicKey)
    }
}
