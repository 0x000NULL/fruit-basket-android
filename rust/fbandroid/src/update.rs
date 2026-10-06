//! In-app updates: the signature on the site's `fruit-basket/android/update.json`.
//!
//! The same check as the desktop launcher's `feed.rs`: minisign, the key compiled in, prehashed
//! signatures only (`allow_legacy == false`). Kotlin parses the manifest and applies the rest
//! of the rules (schema, `generated`, versionCode, minSdk, size and sha256), but only after this
//! has accepted the exact bytes it is about to parse.

use jni::EnvUnowned;
use jni::errors::ThrowRuntimeExAndDefault;
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{JNI_FALSE, JNI_TRUE, jboolean};
use minisign_verify::{PublicKey, Signature};

/// The site's release key (ID 9A7C56F99E6460E9), the one that signs the launcher's feed.
pub const PUBLIC_KEY: &str = "RWTpYGSe+VZ8mgRF92/WTidtLIaI0SvSGJ4U08ji9ePPkUgqV2llWyfQ";

/// The manifest is a few hundred bytes; anything this large is not one.
pub const MANIFEST_LIMIT: usize = 64 << 10;

/// True if `minisig` is a good signature over exactly `bytes` by `key` (base64, the second
/// line of a minisign `.pub`), or by [PUBLIC_KEY] when `key` is None.
pub fn verify(bytes: &[u8], minisig: &str, key: Option<&str>) -> bool {
    if bytes.len() > MANIFEST_LIMIT {
        return false;
    }
    let Ok(pk) = PublicKey::from_base64(key.unwrap_or(PUBLIC_KEY)) else { return false };
    let Ok(sig) = Signature::decode(minisig) else { return false };
    pk.verify(bytes, &sig, false).is_ok()
}

// ---- JNI: net.ethanaldrich.fruitbasket.update.NativeUpdate --------------------------------
//
// Kotlin: `object NativeUpdate { @JvmStatic external fun verify(json: ByteArray,
// minisig: String, publicKey: String?): Boolean }`. A null key means the compiled-in one;
// only debug builds ever pass another.

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_update_NativeUpdate_verify<'c>(
    mut env: EnvUnowned<'c>,
    _class: JClass<'c>,
    json: JByteArray<'c>,
    minisig: JString<'c>,
    key: JString<'c>,
) -> jboolean {
    let ok = env
        .with_env(|env| -> jni::errors::Result<bool> {
            if json.is_null() || minisig.is_null() {
                return Ok(false);
            }
            let bytes = env.convert_byte_array(&json)?;
            let sig = minisig.try_to_string(env)?;
            let key = if key.is_null() { None } else { Some(key.try_to_string(env)?) };
            Ok(verify(&bytes, &sig, key.as_deref()))
        })
        .resolve::<ThrowRuntimeExAndDefault>();
    if ok { JNI_TRUE } else { JNI_FALSE }
}

#[cfg(test)]
mod tests {
    use super::*;

    // The live v0.1.0 manifest, as the site served it on 2026-10-06.
    const LIVE: &[u8] = include_bytes!("../tests/data/update.json");
    const LIVE_SIG: &str = include_str!("../tests/data/update.json.minisig");

    #[test]
    fn the_live_manifest_verifies_with_the_compiled_in_key() {
        assert!(verify(LIVE, LIVE_SIG, None));
        assert!(verify(LIVE, LIVE_SIG, Some(PUBLIC_KEY)));
    }

    #[test]
    fn one_changed_byte_fails() {
        let mut bytes = LIVE.to_vec();
        let at = bytes.windows(2).position(|w| w == b": ").unwrap() + 2;
        bytes[at] ^= 1;
        assert!(!verify(&bytes, LIVE_SIG, None));
    }

    #[test]
    fn no_signature_or_garbage_fails() {
        assert!(!verify(LIVE, "", None));
        assert!(!verify(LIVE, "untrusted comment: x\nnot base64\n", None));
    }

    #[test]
    fn another_key_fails() {
        let (pk, _) = fbtools::keypair();
        assert!(!verify(LIVE, LIVE_SIG, Some(&pk)));
        assert!(!verify(LIVE, LIVE_SIG, Some("not a key")));
    }

    #[test]
    fn a_throwaway_key_signs_and_verifies() {
        let (pk, sk) = fbtools::keypair();
        let sig = fbtools::sign(&sk, b"{\"schema\":1}");
        assert!(verify(b"{\"schema\":1}", &sig, Some(&pk)));
        // The compiled-in key doesn't accept it.
        assert!(!verify(b"{\"schema\":1}", &sig, None));
    }

    #[test]
    fn oversized_input_is_refused() {
        let (pk, sk) = fbtools::keypair();
        let big = vec![b' '; MANIFEST_LIMIT + 1];
        let sig = fbtools::sign(&sk, &big);
        assert!(!verify(&big, &sig, Some(&pk)));
    }
}
