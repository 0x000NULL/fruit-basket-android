package net.ethanaldrich.fruitbasket.core

/**
 * What went into `libfbandroid.so`: its ABI version and the linked core FFI crates, each as
 * "<crate version>+<short git rev>" (read from rust/Cargo.lock at build time). The iOS app's
 * `fbcore_*_version` functions, through JNI (rust/fbandroid/src/lib.rs).
 */
object NativeBuild {
    init { NativeLib.ensureLoaded() }

    @JvmStatic external fun abiVersion(): Int
    @JvmStatic external fun gbaVersion(): String
    @JvmStatic external fun nesVersion(): String
    @JvmStatic external fun gbVersion(): String
    @JvmStatic external fun snesVersion(): String
    @JvmStatic external fun pearVersion(): String
    @JvmStatic external fun figVersion(): String
    @JvmStatic external fun coconutVersion(): String
    @JvmStatic external fun kiwiVersion(): String
    @JvmStatic external fun cherryVersion(): String
    @JvmStatic external fun durianVersion(): String
    @JvmStatic external fun plumVersion(): String
    @JvmStatic external fun kumquatVersion(): String
    @JvmStatic external fun starfruitVersion(): String
}
