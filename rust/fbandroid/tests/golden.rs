//! Golden framebuffer hashes through fbandroid's re-exports, for the free ROMs in `test-roms/`.
//! The hashes are the iOS values (fruit-basket-ios `rust/fbcore/tests/golden.rs` and
//! `CoreTests.swift`); the instrumented test checks them again on the emulator, so a mismatch
//! between host and device points at the platform, not the core.

use fbandroid::{gba_ffi, nes_ffi, olive_ffi, snes_ffi};
use std::path::PathBuf;
use std::ptr::null;

/// A golden ROM. They live in `fruit-basket-ios/test-roms` and are never copied into this repo:
/// `FB_TEST_ROMS` points at that folder, and it defaults to the sibling checkout.
fn test_rom(rel: &str) -> PathBuf {
    std::env::var_os("FB_TEST_ROMS")
        .map(PathBuf::from)
        .unwrap_or_else(|| {
            PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../../fruit-basket-ios/test-roms")
        })
        .join(rel)
}

/// FNV-1a 64, the same as `fnv1a64` in CoreTests.swift.
fn fnv1a64(bytes: &[u8]) -> u64 {
    bytes.iter().fold(0xcbf2_9ce4_8422_2325, |h, &b| {
        (h ^ b as u64).wrapping_mul(0x0000_0100_0000_01b3)
    })
}

pub const GBA_HELLO_FRAMES: usize = 120;
pub const GBA_HELLO_HASH: u64 = 0x62b7_6c0e_0223_a81c;

#[test]
fn gba_hello_framebuffer_hash() {
    let rom = std::fs::read(test_rom("gba/hello.gba"))
    .unwrap();
    unsafe {
        let mut st = gba_ffi::FbStatus::ErrPanic;
        let core = gba_ffi::fb_gba_create(rom.as_ptr(), rom.len(), null(), 0, &mut st);
        assert!(!core.is_null(), "{st:?}");
        for _ in 0..GBA_HELLO_FRAMES {
            assert_eq!(gba_ffi::fb_gba_run_frame(core), gba_ffi::FbStatus::Ok);
        }
        let info = gba_ffi::fb_gba_info(core);
        let len = (info.width * info.height * 4) as usize;
        let px = std::slice::from_raw_parts(gba_ffi::fb_gba_framebuffer(core), len);
        let hash = fnv1a64(px);
        let distinct = px
            .chunks(4)
            .map(|p| u32::from_le_bytes(p.try_into().unwrap()))
            .collect::<std::collections::HashSet<_>>()
            .len();
        gba_ffi::fb_gba_destroy(core);
        eprintln!("hello.gba after {GBA_HELLO_FRAMES} frames: {hash:#018x} ({distinct} colours)");
        assert!(distinct > 1, "the ROM drew something");
        assert_eq!(hash, GBA_HELLO_HASH, "got {hash:#018x}");
    }
}

pub const NES_ACCURACYCOIN_FRAMES: usize = 120;
pub const NES_ACCURACYCOIN_HASH: u64 = 0x16b5_b204_31f5_1a16;

#[test]
fn nes_accuracycoin_framebuffer_hash() {
    let rom = std::fs::read(test_rom("nes/AccuracyCoin.nes"))
    .unwrap();
    unsafe {
        let mut st = nes_ffi::FbStatus::ErrPanic;
        let core = nes_ffi::fb_nes_create(rom.as_ptr(), rom.len(), null(), 0, &mut st);
        assert!(!core.is_null(), "{st:?}");
        for _ in 0..NES_ACCURACYCOIN_FRAMES {
            assert_eq!(nes_ffi::fb_nes_run_frame(core), nes_ffi::FbStatus::Ok);
        }
        let info = nes_ffi::fb_nes_info(core);
        let len = (info.width * info.height * 4) as usize;
        let px = std::slice::from_raw_parts(nes_ffi::fb_nes_framebuffer(core), len);
        let hash = fnv1a64(px);
        let distinct = px
            .chunks(4)
            .map(|p| u32::from_le_bytes(p.try_into().unwrap()))
            .collect::<std::collections::HashSet<_>>()
            .len();
        nes_ffi::fb_nes_destroy(core);
        eprintln!(
            "AccuracyCoin.nes after {NES_ACCURACYCOIN_FRAMES} frames: {hash:#018x} ({distinct} colours)"
        );
        assert!(distinct > 1, "the ROM drew something");
        assert_eq!(hash, NES_ACCURACYCOIN_HASH, "got {hash:#018x}");
    }
}

// Olive (Game Boy / Color, CORE-ABI v1.1): Matt Currie's MIT acid2 PPU tests.
pub const GB_ACID2_FRAMES: usize = 120;
pub const GB_DMG_ACID2_HASH: u64 = 0x1dac_1c5c_9f6a_5e95;
pub const GB_CGB_ACID2_HASH: u64 = 0x71a4_a863_fe5b_cde0;

/// Runs a Game Boy ROM through olive-ffi; returns (hash, distinct colours, is_color).
fn run_gb(file: &str, frames: usize) -> (u64, usize, bool) {
    let path = test_rom(&format!("gb/{file}"));
    let rom = std::fs::read(&path).unwrap();
    unsafe {
        let mut st = olive_ffi::FbStatus::ErrPanic;
        let core = olive_ffi::fb_gb_create(rom.as_ptr(), rom.len(), null(), 0, &mut st);
        assert!(!core.is_null(), "{file}: {st:?}");

        // CORE-ABI v1.1 facts for Game Boy.
        let info = olive_ffi::fb_gb_info(core);
        assert_eq!(
            (
                info.width,
                info.height,
                info.fps_num,
                info.fps_den,
                info.sample_rate,
                info.ports
            ),
            (160, 144, 262_144, 4389, 48_000, 1)
        );
        let d = olive_ffi::fb_gb_display(core);
        assert_eq!(
            (
                d.base_width,
                d.base_height,
                d.max_width,
                d.max_height,
                d.tv_par_num,
                d.tv_par_den,
                d.flags
            ),
            (160, 144, 160, 144, 1, 1, 0)
        );

        for _ in 0..frames {
            assert_eq!(olive_ffi::fb_gb_run_frame(core), olive_ffi::FbStatus::Ok);
        }
        let (mut w, mut h) = (0u32, 0u32);
        olive_ffi::fb_gb_frame_size(core, &mut w, &mut h);
        assert_eq!((w, h), (160, 144));
        let px =
            std::slice::from_raw_parts(olive_ffi::fb_gb_framebuffer(core), (w * h * 4) as usize);
        let hash = fnv1a64(px);
        let distinct = px
            .chunks(4)
            .map(|p| u32::from_le_bytes(p.try_into().unwrap()))
            .collect::<std::collections::HashSet<_>>()
            .len();
        let color = olive_ffi::fb_gb_is_color(core);
        olive_ffi::fb_gb_destroy(core);
        (hash, distinct, color)
    }
}

#[test]
fn gb_dmg_acid2_framebuffer_hash() {
    let (hash, distinct, color) = run_gb("dmg-acid2.gb", GB_ACID2_FRAMES);
    eprintln!(
        "dmg-acid2.gb after {GB_ACID2_FRAMES} frames: {hash:#018x} ({distinct} colours, color={color})"
    );
    assert!(!color, "dmg-acid2 is a monochrome game");
    assert!(
        distinct > 1 && distinct <= 4,
        "four DMG shades at most, got {distinct}"
    );
    assert_eq!(hash, GB_DMG_ACID2_HASH, "got {hash:#018x}");
}

#[test]
fn gb_cgb_acid2_framebuffer_hash() {
    let (hash, distinct, color) = run_gb("cgb-acid2.gbc", GB_ACID2_FRAMES);
    eprintln!(
        "cgb-acid2.gbc after {GB_ACID2_FRAMES} frames: {hash:#018x} ({distinct} colours, color={color})"
    );
    assert!(color, "cgb-acid2 runs in CGB mode");
    assert!(distinct > 1);
    assert_eq!(hash, GB_CGB_ACID2_HASH, "got {hash:#018x}");
}

/// The DMG palette is applied (v1.1): another four shades change a monochrome picture, and the
/// result has only those shades.
#[test]
fn gb_dmg_palette_changes_the_picture() {
    let rom = std::fs::read(test_rom("gb/dmg-acid2.gb"))
    .unwrap();
    let paper: [u8; 12] = [
        0xF4, 0xEF, 0xE3, 0xB8, 0xB0, 0xA0, 0x5A, 0x54, 0x48, 0x1A, 0x1A, 0x1A,
    ];
    unsafe {
        let mut st = olive_ffi::FbStatus::ErrPanic;
        let core = olive_ffi::fb_gb_create(rom.as_ptr(), rom.len(), null(), 0, &mut st);
        for _ in 0..GB_ACID2_FRAMES {
            olive_ffi::fb_gb_run_frame(core);
        }
        let before = fnv1a64(std::slice::from_raw_parts(
            olive_ffi::fb_gb_framebuffer(core),
            160 * 144 * 4,
        ));
        assert_eq!(
            olive_ffi::fb_gb_set_dmg_palette(core, paper.as_ptr()),
            olive_ffi::FbStatus::Ok
        );
        olive_ffi::fb_gb_run_frame(core);
        let px = std::slice::from_raw_parts(olive_ffi::fb_gb_framebuffer(core), 160 * 144 * 4);
        assert_ne!(fnv1a64(px), before, "the palette changed the picture");
        for p in px.chunks(4) {
            assert!(
                paper.chunks(3).any(|s| s == &p[..3]),
                "pixel {p:?} isn't one of the four shades"
            );
        }
        olive_ffi::fb_gb_destroy(core);
    }
}

pub const SNES_INIDISP_FRAMES: usize = 120;
pub const SNES_INIDISP_HASH: u64 = 0xdea0_5beb_39c0_2aa9;

/// SNES frames are packed at `fb_snes_frame_size` (here the base 256x224), not the 512x478
/// buffer, so the hash covers exactly the frame the app draws.
#[test]
fn snes_inidisp_framebuffer_hash() {
    let rom = std::fs::read(test_rom("snes/hdma-2100-glitch-2ch-0a.sfc"))
    .unwrap();
    unsafe {
        let mut st = snes_ffi::FbStatus::ErrPanic;
        let core = snes_ffi::fb_snes_create(rom.as_ptr(), rom.len(), null(), 0, &mut st);
        assert!(!core.is_null(), "{st:?}");
        for _ in 0..SNES_INIDISP_FRAMES {
            assert_eq!(snes_ffi::fb_snes_run_frame(core), snes_ffi::FbStatus::Ok);
        }
        let (mut w, mut h) = (0, 0);
        snes_ffi::fb_snes_frame_size(core, &mut w, &mut h);
        assert_eq!((w, h), (256, 224));
        let len = (w * h * 4) as usize;
        let px = std::slice::from_raw_parts(snes_ffi::fb_snes_framebuffer(core), len);
        let hash = fnv1a64(px);
        let distinct = px
            .chunks(4)
            .map(|p| u32::from_le_bytes(p.try_into().unwrap()))
            .collect::<std::collections::HashSet<_>>()
            .len();
        let chip = std::ffi::CStr::from_ptr(snes_ffi::fb_snes_cart_chip(core)).to_owned();
        snes_ffi::fb_snes_destroy(core);
        eprintln!(
            "hdma-2100-glitch-2ch-0a.sfc after {SNES_INIDISP_FRAMES} frames: {hash:#018x} ({distinct} colours)"
        );
        assert!(distinct > 1, "the ROM drew something");
        assert!(chip.is_empty(), "no coprocessor: {chip:?}");
        assert_eq!(hash, SNES_INIDISP_HASH, "got {hash:#018x}");
    }
}

/// The same goldens through `fbandroid::ffi::Ffi`, the trait the JNI glue calls, with a state
/// round trip (CORE-ABI test 4) on each core while we're here.
#[test]
fn goldens_through_the_ffi_trait() {
    use fbandroid::ffi::{self, Ffi};

    unsafe fn check<C: Ffi>(file: &str, frames: usize, want: u64) {
        let rom = std::fs::read(test_rom(file)).unwrap();
        unsafe {
            let core = C::create(&rom, &[]).unwrap_or_else(|s| panic!("{file}: status {s}"));
            for _ in 0..frames {
                assert_eq!(C::run_frame(core), ffi::OK);
            }
            let hash = fnv1a64(C::frame(core));
            assert_eq!(hash, want, "{file}: got {hash:#018x}");

            let state = C::state_save(core).unwrap();
            for _ in 0..60 {
                C::run_frame(core);
            }
            let first = fnv1a64(C::frame(core));
            assert_eq!(C::state_load(core, &state), ffi::OK);
            for _ in 0..60 {
                C::run_frame(core);
            }
            assert_eq!(fnv1a64(C::frame(core)), first, "{file}: state round trip");
            assert_eq!(C::state_load(core, &[0xA5; 64]), ffi::ERR_STATE, "{file}");
            C::destroy(core);
        }
    }

    unsafe {
        check::<ffi::Gba>("gba/hello.gba", GBA_HELLO_FRAMES, GBA_HELLO_HASH);
        check::<ffi::Nes>("nes/AccuracyCoin.nes", NES_ACCURACYCOIN_FRAMES, NES_ACCURACYCOIN_HASH);
        check::<ffi::Gb>("gb/dmg-acid2.gb", GB_ACID2_FRAMES, GB_DMG_ACID2_HASH);
        check::<ffi::Gb>("gb/cgb-acid2.gbc", GB_ACID2_FRAMES, GB_CGB_ACID2_HASH);
        check::<ffi::Snes>(
            "snes/hdma-2100-glitch-2ch-0a.sfc",
            SNES_INIDISP_FRAMES,
            SNES_INIDISP_HASH,
        );
        assert_eq!(ffi::Gba::create(&[0; 4096], &[]), Err(ffi::ERR_ROM));
        assert!(ffi::Gba::create(&[], &[]).is_err());
    }
}
