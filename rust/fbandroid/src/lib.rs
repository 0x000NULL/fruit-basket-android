//! fbandroid: the one Rust cdylib the Android app loads (`libfbandroid.so`).
//!
//! The Android twin of `fruit-basket-ios/rust/fbcore`. It links `gba-ffi`, `nes-ffi` (CORE-ABI
//! v1.0), `olive-ffi`, `snes-ffi` (v1.1), `pear-ffi` (v1.2), `fig-ffi` and `coconut-ffi` (v1.3) `kiwi-ffi` and `cherry-ffi` (v1.1 + extras) `durian-ffi` (v1.4), `plum-ffi` (v1.3, the 4:3 flag), `kumquat-ffi` (v1.6) and `starfruit-ffi` (v1.5) as rlibs and exposes them to Kotlin through JNI
//! (`jni` 0.22). Kotlin never sees the C ABI; each `Java_*` function here maps onto one
//! `fb_<x>_*` call.

use jni::EnvUnowned;
use jni::errors::ThrowRuntimeExAndDefault;
use jni::objects::{JClass, JString};
use jni::sys::jint;

pub mod bridge;
pub mod disc;
pub mod ffi;
pub mod update;

pub use coconut_ffi;
pub use fig_ffi;
pub use cherry_ffi;
pub use durian_ffi;
pub use kiwi_ffi;
pub use kumquat_ffi;
pub use gba_ffi;
pub use nes_ffi;
pub use olive_ffi;
pub use pear_ffi;
pub use plum_ffi;
pub use snes_ffi;
pub use starfruit_ffi;

#[allow(dead_code)] // build.rs writes a version string for every known core, linked or not
mod versions {
    include!(concat!(env!("OUT_DIR"), "/versions.rs"));
}

// Every crate defines the shared CORE-ABI types separately. The JNI glue treats them as one
// set, so these checks (copied from fbcore) make sure all definitions agree.
macro_rules! assert_v1_types {
    ($($krate:ident),+) => {
        const _: () = {
            use std::mem::{align_of, size_of};
            $(
                assert!(size_of::<$krate::FbInfo>() == 6 * 4);
                assert!(align_of::<$krate::FbInfo>() == align_of::<u32>());
                assert!(size_of::<$krate::FbStatus>() == size_of::<gba_ffi::FbStatus>());
                assert!($krate::FbStatus::Ok as u32 == 0);
                assert!($krate::FbStatus::ErrArg as u32 == 1);
                assert!($krate::FbStatus::ErrRom as u32 == 2);
                assert!($krate::FbStatus::ErrBios as u32 == 3);
                assert!($krate::FbStatus::ErrState as u32 == 4);
                assert!($krate::FbStatus::ErrSave as u32 == 5);
                assert!($krate::FbStatus::ErrPanic as u32 == 6);
            )+
        };
    };
}

/// v1.1 shared types: `FbDisplay` (seven u32) and `FbDisplayFlags`.
macro_rules! assert_v1_1_types {
    ($($krate:ident),+) => {
        const _: () = {
            use std::mem::{align_of, size_of};
            $(
                assert!(size_of::<$krate::FbDisplay>() == 7 * 4);
                assert!(align_of::<$krate::FbDisplay>() == align_of::<u32>());
                assert!($krate::FbDisplayFlags::DisplayVariableSize as u32 == 1);
            )+
        };
    };
}

/// v1.2 shared types: `FbScreenRect` (five u32) and `FbScreens` (a count and four rects, 84
/// bytes), which `ffi::FfiV12::screens` flattens to `[u32; 21]` in this field order.
macro_rules! assert_v1_2_types {
    ($($krate:ident),+) => {
        const _: () = {
            use std::mem::{align_of, offset_of, size_of};
            $(
                assert!($krate::FB_MAX_SCREENS == 4);
                assert!(size_of::<$krate::FbScreenRect>() == 5 * 4);
                assert!(align_of::<$krate::FbScreenRect>() == align_of::<u32>());
                assert!(offset_of!($krate::FbScreenRect, x) == 0);
                assert!(offset_of!($krate::FbScreenRect, y) == 4);
                assert!(offset_of!($krate::FbScreenRect, w) == 8);
                assert!(offset_of!($krate::FbScreenRect, h) == 12);
                assert!(offset_of!($krate::FbScreenRect, touch) == 16);
                assert!(size_of::<$krate::FbScreens>() == 21 * 4);
                assert!(align_of::<$krate::FbScreens>() == align_of::<u32>());
                assert!(offset_of!($krate::FbScreens, count) == 0);
                assert!(offset_of!($krate::FbScreens, screen) == 4);
            )+
        };
    };
}

/// v1.3 shared types: `FbFile` (name, size, ctx, read: 32 bytes on the 64-bit targets the app
/// ships), `FbPadKind` (u32-sized) and the 4:3 display flag.
macro_rules! assert_v1_3_types {
    ($($krate:ident),+) => {
        const _: () = {
            use std::mem::{offset_of, size_of};
            $(
                assert!(size_of::<$krate::FbFile>() == 32);
                assert!(offset_of!($krate::FbFile, name) == 0);
                assert!(offset_of!($krate::FbFile, size) == 8);
                assert!(offset_of!($krate::FbFile, ctx) == 16);
                assert!(offset_of!($krate::FbFile, read) == 24);
                assert!(size_of::<$krate::FbPadKind>() == size_of::<u32>());
                assert!($krate::FbPadKind::PadNone as u32 == 0);
                assert!($krate::FbPadKind::PadDigital as u32 == 1);
                assert!($krate::FbPadKind::PadDualshock as u32 == 2);
                assert!($krate::FB_DISPLAY_ASPECT_4_3 == 2);
            )+
        };
    };
}

assert_v1_types!(gba_ffi, nes_ffi, olive_ffi, snes_ffi, pear_ffi, fig_ffi, coconut_ffi, kiwi_ffi, cherry_ffi, durian_ffi, plum_ffi, kumquat_ffi, starfruit_ffi);
assert_v1_1_types!(olive_ffi, snes_ffi, pear_ffi, fig_ffi, coconut_ffi, kiwi_ffi, cherry_ffi, durian_ffi, plum_ffi, kumquat_ffi, starfruit_ffi);
assert_v1_2_types!(pear_ffi);
assert_v1_3_types!(fig_ffi);
// Coconut takes only the 4:3 flag and set_axes from v1.3 (no FbFile, no pad kinds).
const _: () = assert!(coconut_ffi::FB_DISPLAY_ASPECT_4_3 == 2);
// Plum, the same: only the 4:3 flag from v1.3.
const _: () = assert!(plum_ffi::FB_DISPLAY_ASPECT_4_3 == 2);
// Durian (v1.4) takes FbFile and the 4:3 flag from v1.3, and adds FbDurianCab (six u32).
const _: () = {
    use std::mem::{offset_of, size_of};
    assert!(size_of::<durian_ffi::FbFile>() == 32);
    assert!(offset_of!(durian_ffi::FbFile, name) == 0);
    assert!(offset_of!(durian_ffi::FbFile, size) == 8);
    assert!(offset_of!(durian_ffi::FbFile, ctx) == 16);
    assert!(offset_of!(durian_ffi::FbFile, read) == 24);
    assert!(durian_ffi::FB_DISPLAY_ASPECT_4_3 == 2);
    assert!(size_of::<durian_ffi::FbDurianCab>() == 24);
    assert!(offset_of!(durian_ffi::FbDurianCab, free_play) == 0);
    assert!(offset_of!(durian_ffi::FbDurianCab, coins) == 4);
    assert!(offset_of!(durian_ffi::FbDurianCab, credits) == 12);
    assert!(offset_of!(durian_ffi::FbDurianCab, demo_sound) == 20);
};

// Kumquat (v1.6) takes FbFile from v1.3 (with v1.3's disc lifetime) and set_axes; no 4:3 flag,
// no pad kinds, no cards.
const _: () = {
    use std::mem::{offset_of, size_of};
    assert!(size_of::<kumquat_ffi::FbFile>() == 32);
    assert!(offset_of!(kumquat_ffi::FbFile, name) == 0);
    assert!(offset_of!(kumquat_ffi::FbFile, size) == 8);
    assert!(offset_of!(kumquat_ffi::FbFile, ctx) == 16);
    assert!(offset_of!(kumquat_ffi::FbFile, read) == 24);
};

// Starfruit (v1.5) takes the 4:3 flag, set_axes, the pad kinds, rumble and the card calls from
// v1.3 (no FbFile: a cartridge is one buffer).
const _: () = {
    use std::mem::size_of;
    assert!(starfruit_ffi::FB_DISPLAY_ASPECT_4_3 == 2);
    assert!(size_of::<starfruit_ffi::FbPadKind>() == size_of::<u32>());
    assert!(starfruit_ffi::FbPadKind::PadNone as u32 == 0);
    assert!(starfruit_ffi::FbPadKind::PadDigital as u32 == 1);
    assert!(starfruit_ffi::FbPadKind::PadDualshock as u32 == 2);
};

/// fbandroid's own ABI version, the same number as fbcore's. Bumped together with CORE-ABI.
pub const ABI_VERSION: u32 = 1;

/// The linked crate versions, "1.7.1+d79e86a" (crate version + short git rev), without the
/// trailing NUL build.rs adds for the C side.
pub fn gba_version() -> &'static str {
    versions::GBA_FFI.trim_end_matches('\0')
}
pub fn nes_version() -> &'static str {
    versions::NES_FFI.trim_end_matches('\0')
}
pub fn gb_version() -> &'static str {
    versions::OLIVE_FFI.trim_end_matches('\0')
}
pub fn snes_version() -> &'static str {
    versions::SNES_FFI.trim_end_matches('\0')
}
pub fn pear_version() -> &'static str {
    versions::PEAR_FFI.trim_end_matches('\0')
}
pub fn fig_version() -> &'static str {
    versions::FIG_FFI.trim_end_matches('\0')
}
pub fn coconut_version() -> &'static str {
    versions::COCONUT_FFI.trim_end_matches('\0')
}
pub fn kiwi_version() -> &'static str {
    versions::KIWI_FFI.trim_end_matches('\0')
}
pub fn cherry_version() -> &'static str {
    versions::CHERRY_FFI.trim_end_matches('\0')
}
pub fn durian_version() -> &'static str {
    versions::DURIAN_FFI.trim_end_matches('\0')
}
pub fn plum_version() -> &'static str {
    versions::PLUM_FFI.trim_end_matches('\0')
}
pub fn kumquat_version() -> &'static str {
    versions::KUMQUAT_FFI.trim_end_matches('\0')
}
pub fn starfruit_version() -> &'static str {
    versions::STARFRUIT_FFI.trim_end_matches('\0')
}

// ---- JNI: net.ethanaldrich.fruitbasket.core.NativeBuild ----------------------------------
//
// Kotlin: `object NativeBuild { @JvmStatic external fun gbaVersion(): String ... }`.
// @JvmStatic makes these static natives, so the second argument is the class.

fn version_string<'c>(mut env: EnvUnowned<'c>, s: &'static str) -> JString<'c> {
    env.with_env(|env| JString::from_str(env, s))
        .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_core_NativeBuild_abiVersion<'c>(
    _env: EnvUnowned<'c>,
    _class: JClass<'c>,
) -> jint {
    ABI_VERSION as jint
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_core_NativeBuild_gbaVersion<'c>(
    env: EnvUnowned<'c>,
    _class: JClass<'c>,
) -> JString<'c> {
    version_string(env, gba_version())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_core_NativeBuild_nesVersion<'c>(
    env: EnvUnowned<'c>,
    _class: JClass<'c>,
) -> JString<'c> {
    version_string(env, nes_version())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_core_NativeBuild_gbVersion<'c>(
    env: EnvUnowned<'c>,
    _class: JClass<'c>,
) -> JString<'c> {
    version_string(env, gb_version())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_core_NativeBuild_snesVersion<'c>(
    env: EnvUnowned<'c>,
    _class: JClass<'c>,
) -> JString<'c> {
    version_string(env, snes_version())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_core_NativeBuild_pearVersion<'c>(
    env: EnvUnowned<'c>,
    _class: JClass<'c>,
) -> JString<'c> {
    version_string(env, pear_version())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_core_NativeBuild_figVersion<'c>(
    env: EnvUnowned<'c>,
    _class: JClass<'c>,
) -> JString<'c> {
    version_string(env, fig_version())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_core_NativeBuild_coconutVersion<'c>(
    env: EnvUnowned<'c>,
    _class: JClass<'c>,
) -> JString<'c> {
    version_string(env, coconut_version())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_core_NativeBuild_kiwiVersion<'c>(
    env: EnvUnowned<'c>,
    _class: JClass<'c>,
) -> JString<'c> {
    version_string(env, kiwi_version())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_core_NativeBuild_cherryVersion<'c>(
    env: EnvUnowned<'c>,
    _class: JClass<'c>,
) -> JString<'c> {
    version_string(env, cherry_version())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_core_NativeBuild_durianVersion<'c>(
    env: EnvUnowned<'c>,
    _class: JClass<'c>,
) -> JString<'c> {
    version_string(env, durian_version())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_core_NativeBuild_plumVersion<'c>(
    env: EnvUnowned<'c>,
    _class: JClass<'c>,
) -> JString<'c> {
    version_string(env, plum_version())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_core_NativeBuild_kumquatVersion<'c>(
    env: EnvUnowned<'c>,
    _class: JClass<'c>,
) -> JString<'c> {
    version_string(env, kumquat_version())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_net_ethanaldrich_fruitbasket_core_NativeBuild_starfruitVersion<'c>(
    env: EnvUnowned<'c>,
    _class: JClass<'c>,
) -> JString<'c> {
    version_string(env, starfruit_version())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::ffi::CStr;
    use std::ptr;

    #[test]
    fn versions_name_the_pinned_revs() {
        for v in [gba_version(), nes_version(), gb_version(), snes_version(), pear_version(), fig_version(), coconut_version(), kiwi_version(), cherry_version(), durian_version(), plum_version(), kumquat_version(), starfruit_version()] {
            // All are pinned by git rev, so all carry "+<short sha>".
            assert!(v.contains('+'), "{v}");
            assert!(!v.contains('\0'), "{v:?}");
        }
        assert_eq!(gba_version(), "1.7.1+d79e86a");
        assert!(nes_version().ends_with("+7891421"), "{}", nes_version());
        assert!(gb_version().ends_with("+100f8e3"), "{}", gb_version());
        assert!(snes_version().ends_with("+53fe9bc"), "{}", snes_version());
        assert_eq!(pear_version(), "1.0.0+da3b603");
        assert_eq!(fig_version(), "1.0.1+cef65e1");
        assert_eq!(coconut_version(), "1.0.0+d6f8820");
        assert_eq!(kiwi_version(), "1.0.0+120ded9");
        assert_eq!(cherry_version(), "1.0.0+41aa1d1");
        assert_eq!(durian_version(), "1.0.0+3f748f2");
        assert_eq!(plum_version(), "1.0.0+c3cdba1");
        assert_eq!(kumquat_version(), "1.0.0+37d56d2");
        assert_eq!(starfruit_version(), "1.0.0+8ab3a1b");
    }

    #[test]
    fn abi_versions() {
        assert_eq!(gba_ffi::fb_gba_abi_version(), ABI_VERSION);
        assert_eq!(nes_ffi::fb_nes_abi_version(), ABI_VERSION);
        assert_eq!(olive_ffi::fb_gb_abi_version(), ABI_VERSION);
        assert_eq!(olive_ffi::fb_gb_abi_minor(), 1);
        assert_eq!(snes_ffi::fb_snes_abi_version(), ABI_VERSION);
        assert_eq!(snes_ffi::fb_snes_abi_minor(), 1);
        assert_eq!(pear_ffi::fb_pear_abi_version(), ABI_VERSION);
        assert_eq!(pear_ffi::fb_pear_abi_minor(), 2);
        assert_eq!(fig_ffi::fb_fig_abi_version(), ABI_VERSION);
        assert_eq!(fig_ffi::fb_fig_abi_minor(), 3);
        assert_eq!(coconut_ffi::fb_coconut_abi_version(), ABI_VERSION);
        assert_eq!(coconut_ffi::fb_coconut_abi_minor(), 3);
        assert_eq!(kiwi_ffi::fb_kiwi_abi_version(), ABI_VERSION);
        // Mapped against v1.3, but v1.1 calls only (docs/ffi-v1.3.md).
        assert_eq!(kiwi_ffi::fb_kiwi_abi_minor(), 3);
        assert_eq!(cherry_ffi::fb_cherry_abi_version(), ABI_VERSION);
        assert_eq!(cherry_ffi::fb_cherry_abi_minor(), 3);
        assert_eq!(durian_ffi::fb_durian_abi_version(), ABI_VERSION);
        assert_eq!(durian_ffi::fb_durian_abi_minor(), 4);
        assert_eq!(plum_ffi::fb_plum_abi_version(), ABI_VERSION);
        assert_eq!(plum_ffi::fb_plum_abi_minor(), 3);
        assert_eq!(kumquat_ffi::fb_kumquat_abi_version(), ABI_VERSION);
        assert_eq!(kumquat_ffi::fb_kumquat_abi_minor(), 6);
        assert_eq!(starfruit_ffi::fb_starfruit_abi_version(), ABI_VERSION);
        assert_eq!(starfruit_ffi::fb_starfruit_abi_minor(), 5);
    }

    #[test]
    fn garbage_roms_are_refused_through_the_reexports() {
        let rom = vec![0u8; 1024];
        unsafe {
            let mut st = gba_ffi::FbStatus::Ok;
            let g = gba_ffi::fb_gba_create(rom.as_ptr(), rom.len(), ptr::null(), 0, &mut st);
            assert!(g.is_null());
            assert_eq!(st, gba_ffi::FbStatus::ErrRom);

            let mut st = nes_ffi::FbStatus::Ok;
            let n = nes_ffi::fb_nes_create(rom.as_ptr(), rom.len(), ptr::null(), 0, &mut st);
            assert!(n.is_null());
            assert_eq!(st, nes_ffi::FbStatus::ErrRom);

            // CoreTests.swift uses 4096 zero bytes.
            let rom = vec![0u8; 4096];
            let mut st = snes_ffi::FbStatus::Ok;
            let s = snes_ffi::fb_snes_create(rom.as_ptr(), rom.len(), ptr::null(), 0, &mut st);
            assert!(s.is_null());
            assert_eq!(st, snes_ffi::FbStatus::ErrRom);

            // pear v0.2.0 checks the header, so the same 4096 zero bytes are refused.
            let mut st = pear_ffi::FbStatus::Ok;
            let p = pear_ffi::fb_pear_create(rom.as_ptr(), rom.len(), ptr::null(), 0, &mut st);
            assert!(p.is_null());
            assert_eq!(st, pear_ffi::FbStatus::ErrRom);

            // Coconut refuses them too: the reset vector $0000 points outside the cartridge
            // (coconut docs/ffi-v1.3.md, "The garbage-ROM case").
            let mut st = coconut_ffi::FbStatus::Ok;
            let c = coconut_ffi::fb_coconut_create(rom.as_ptr(), rom.len(), ptr::null(), 0, &mut st);
            assert!(c.is_null());
            assert_eq!(st, coconut_ffi::FbStatus::ErrRom);

            // Kiwi: 4096 bytes aren't a whole 8 KB bank (docs/ffi-v1.3.md).
            let mut st = kiwi_ffi::FbStatus::Ok;
            let k = kiwi_ffi::fb_kiwi_create(rom.as_ptr(), rom.len(), ptr::null(), 0, &mut st);
            assert!(k.is_null());
            assert_eq!(st, kiwi_ffi::FbStatus::ErrRom);

            // Cherry: under 8 KB.
            let mut st = cherry_ffi::FbStatus::Ok;
            let c = cherry_ffi::fb_cherry_create(rom.as_ptr(), rom.len(), ptr::null(), 0, &mut st);
            assert!(c.is_null());
            assert_eq!(st, cherry_ffi::FbStatus::ErrRom);

            // Durian: not a .neo.
            let mut st = durian_ffi::FbStatus::Ok;
            let d = durian_ffi::fb_durian_create(rom.as_ptr(), rom.len(), ptr::null(), 0, &mut st);
            assert!(d.is_null());
            assert_eq!(st, durian_ffi::FbStatus::ErrRom);

            // Plum: no SEGA header.
            let mut st = plum_ffi::FbStatus::Ok;
            let p = plum_ffi::fb_plum_create(rom.as_ptr(), rom.len(), ptr::null(), 0, &mut st);
            assert!(p.is_null());
            assert_eq!(st, plum_ffi::FbStatus::ErrRom);

            // Kumquat: neither a PBP nor an ELF.
            let mut st = kumquat_ffi::FbStatus::Ok;
            let k = kumquat_ffi::fb_kumquat_create(rom.as_ptr(), rom.len(), ptr::null(), 0, &mut st);
            assert!(k.is_null());
            assert_eq!(st, kumquat_ffi::FbStatus::ErrRom);

            // Starfruit: no byte-order mark in the first word (CoreTests.swift's 4096 zeros).
            let mut st = starfruit_ffi::FbStatus::Ok;
            let s = starfruit_ffi::fb_starfruit_create(rom.as_ptr(), rom.len(), ptr::null(), 0, &mut st);
            assert!(s.is_null());
            assert_eq!(st, starfruit_ffi::FbStatus::ErrRom);
        }
    }

    #[test]
    fn null_core_is_harmless() {
        unsafe {
            assert_eq!(
                gba_ffi::fb_gba_run_frame(ptr::null_mut()),
                gba_ffi::FbStatus::ErrArg
            );
            assert!(gba_ffi::fb_gba_framebuffer(ptr::null()).is_null());
            assert_eq!(nes_ffi::fb_nes_sram_size(ptr::null()), 0);
            nes_ffi::fb_nes_destroy(ptr::null_mut());
            assert!(!olive_ffi::fb_gb_is_color(ptr::null()));
            olive_ffi::fb_gb_destroy(ptr::null_mut());
            assert!(
                CStr::from_ptr(snes_ffi::fb_snes_cart_chip(ptr::null()))
                    .to_bytes()
                    .is_empty()
            );
            let (mut w, mut h) = (1, 1);
            snes_ffi::fb_snes_frame_size(ptr::null(), &mut w, &mut h);
            assert_eq!((w, h), (0, 0));
            snes_ffi::fb_snes_destroy(ptr::null_mut());
            assert_eq!(pear_ffi::fb_pear_screens(ptr::null()).count, 0);
            pear_ffi::fb_pear_set_touch(ptr::null_mut(), true, 0, 0);
            pear_ffi::fb_pear_set_lid(ptr::null_mut(), true);
            pear_ffi::fb_pear_destroy(ptr::null_mut());
            assert_eq!(fig_ffi::fb_fig_disc_id(ptr::null(), ptr::null_mut(), 0), 0);
            assert!(!fig_ffi::fb_fig_pad_analog(ptr::null(), 0));
            fig_ffi::fb_fig_card_insert(ptr::null_mut(), 1, true);
            fig_ffi::fb_fig_destroy(ptr::null_mut());
            coconut_ffi::fb_coconut_set_axes(ptr::null_mut(), 0, ptr::null(), 0);
            assert_eq!(coconut_ffi::fb_coconut_sram_size(ptr::null()), 0);
            coconut_ffi::fb_coconut_destroy(ptr::null_mut());
            kiwi_ffi::fb_kiwi_set_region(ptr::null_mut(), false);
            kiwi_ffi::fb_kiwi_set_six_button(ptr::null_mut(), true);
            kiwi_ffi::fb_kiwi_destroy(ptr::null_mut());
            assert!(cherry_ffi::fb_cherry_create_named(ptr::null(), 0, ptr::null(), ptr::null_mut()).is_null());
            cherry_ffi::fb_cherry_destroy(ptr::null_mut());
            assert_eq!(durian_ffi::fb_durian_parent_set(ptr::null(), ptr::null_mut(), 0), 0);
            assert_eq!(durian_ffi::fb_durian_set_machine(ptr::null_mut(), 0, 1), durian_ffi::FbStatus::ErrArg);
            durian_ffi::fb_durian_set_rtc(ptr::null_mut(), 0);
            durian_ffi::fb_durian_destroy(ptr::null_mut());
            assert_eq!(plum_ffi::fb_plum_sram_size(ptr::null()), 0);
            plum_ffi::fb_plum_destroy(ptr::null_mut());
            assert_eq!(kumquat_ffi::fb_kumquat_memstick_writes(ptr::null()), 0);
            assert_eq!(kumquat_ffi::fb_kumquat_set_memstick(ptr::null_mut(), ptr::null()), kumquat_ffi::FbStatus::ErrArg);
            assert_eq!(kumquat_ffi::fb_kumquat_game_id(ptr::null(), ptr::null_mut(), 0), 0);
            kumquat_ffi::fb_kumquat_destroy(ptr::null_mut());
            assert_eq!(starfruit_ffi::fb_starfruit_game_id(ptr::null(), ptr::null_mut(), 0), 0);
            assert_eq!(starfruit_ffi::fb_starfruit_set_expansion(ptr::null_mut(), false), starfruit_ffi::FbStatus::ErrArg);
            starfruit_ffi::fb_starfruit_set_pak(ptr::null_mut(), 0, 2);
            assert_eq!(starfruit_ffi::fb_starfruit_card_size(ptr::null(), 0), 0);
            starfruit_ffi::fb_starfruit_destroy(ptr::null_mut());
        }
    }
}
