//! Records which core FFI crates (gba, nes, olive, snes, pear, fig, coconut, kiwi, cherry, durian, plum, kumquat, starfruit) went into this build, read from the workspace Cargo.lock, so
//! the app can show "built in · core <version>" in the Basket and in Settings › About.

use std::{env, fs, path::PathBuf};

fn describe(lock: &str, name: &str) -> String {
    let Some(start) = lock.find(&format!("name = \"{name}\"\n")) else {
        return "unknown".into();
    };
    let block = &lock[start..lock[start..].find("\n\n").map_or(lock.len(), |e| start + e)];
    let field = |key: &str| {
        block
            .lines()
            .find_map(|l| l.strip_prefix(&format!("{key} = \"")))
            .map(|v| v.trim_end_matches('"').to_string())
    };
    let version = field("version").unwrap_or_else(|| "?".into());
    match field("source") {
        // git+https://...?rev=abc#<full sha>
        Some(src) if src.starts_with("git+") => {
            let sha = src.rsplit('#').next().unwrap_or("");
            format!("{version}+{}", &sha[..sha.len().min(7)])
        }
        Some(_) => version,
        None => format!("{version}-local"),
    }
}

fn main() {
    let lock_path = PathBuf::from(env::var("CARGO_MANIFEST_DIR").unwrap()).join("../Cargo.lock");
    println!("cargo:rerun-if-changed={}", lock_path.display());
    let lock = fs::read_to_string(&lock_path)
        .unwrap_or_default()
        .replace("\r\n", "\n");
    let out = PathBuf::from(env::var("OUT_DIR").unwrap()).join("versions.rs");
    fs::write(
        out,
        format!(
            "pub const GBA_FFI: &str = \"{}\\0\";\npub const NES_FFI: &str = \"{}\\0\";\npub const OLIVE_FFI: &str = \"{}\\0\";\npub const SNES_FFI: &str = \"{}\\0\";\npub const PEAR_FFI: &str = \"{}\\0\";\npub const FIG_FFI: &str = \"{}\\0\";\npub const COCONUT_FFI: &str = \"{}\\0\";\npub const KIWI_FFI: &str = \"{}\\0\";\npub const CHERRY_FFI: &str = \"{}\\0\";\npub const DURIAN_FFI: &str = \"{}\\0\";\npub const PLUM_FFI: &str = \"{}\\0\";\npub const KUMQUAT_FFI: &str = \"{}\\0\";\npub const STARFRUIT_FFI: &str = \"{}\\0\";\n",
            describe(&lock, "gba-ffi"),
            describe(&lock, "nes-ffi"),
            describe(&lock, "olive-ffi"),
            describe(&lock, "snes-ffi"),
            describe(&lock, "pear-ffi"),
            describe(&lock, "fig-ffi"),
            describe(&lock, "coconut-ffi"),
            describe(&lock, "kiwi-ffi"),
            describe(&lock, "cherry-ffi"),
            describe(&lock, "durian-ffi"),
            describe(&lock, "plum-ffi"),
            describe(&lock, "kumquat-ffi"),
            describe(&lock, "starfruit-ffi"),
        ),
    )
    .unwrap();
}
