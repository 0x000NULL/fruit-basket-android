//! fbtools: throwaway minisign keys and signatures, for fbandroid's update tests and for
//! trying a debug build against a local manifest. Host-only; nothing here ships.
//!
//! Keys are unencrypted and made fresh for each use. The real release key never comes near
//! this crate: the site signs update.json with it.

use std::io::Cursor;

use minisign::{KeyPair, SecretKeyBox};

/// A fresh key pair: the public key as base64 (the second line of a `.pub`, what fbandroid's
/// `verify` and the debug key override take) and the secret key as an unencrypted `.key` box.
pub fn keypair() -> (String, String) {
    let KeyPair { pk, sk } = KeyPair::generate_unencrypted_keypair().expect("keygen");
    let sk_box = sk.to_box(Some("fbtools throwaway key")).expect("secret key box");
    (pk.to_base64(), sk_box.into_string())
}

/// A prehashed minisign signature (`.minisig` text) over `data`, by the `.key` box `sk`.
pub fn sign(sk: &str, data: &[u8]) -> String {
    let sk = SecretKeyBox::from_string(sk)
        .and_then(|b| b.into_unencrypted_secret_key())
        .expect("unencrypted secret key");
    minisign::sign(None, &sk, Cursor::new(data), Some("fbtools"), Some("signature from fbtools throwaway key"))
        .expect("sign")
        .into_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn signs_and_verifies_with_minisign() {
        let (pk, sk) = keypair();
        let sig = sign(&sk, b"hello");
        let pk = minisign::PublicKey::from_base64(&pk).unwrap();
        let sig = minisign::SignatureBox::from_string(&sig).unwrap();
        minisign::verify(&pk, &sig, Cursor::new(b"hello"), true, false, false).unwrap();
        assert!(minisign::verify(&pk, &sig, Cursor::new(b"hellO"), true, false, false).is_err());
    }
}
