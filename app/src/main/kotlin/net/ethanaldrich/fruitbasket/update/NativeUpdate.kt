package net.ethanaldrich.fruitbasket.update

import net.ethanaldrich.fruitbasket.core.NativeLib

/** fbandroid's `update.rs`: minisign over the manifest's exact bytes. */
object NativeUpdate {
    init { NativeLib.ensureLoaded() }

    /**
     * True if [minisig] is a good, prehashed signature over [json] by [publicKey] (base64, the
     * second line of a minisign `.pub`), or by the site's compiled-in key when it's null.
     */
    @JvmStatic external fun verify(json: ByteArray, minisig: String, publicKey: String?): Boolean
}
