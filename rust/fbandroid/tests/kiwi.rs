//! Kiwi (PC Engine / TurboGrafx-16, CORE-ABI v1.1 + two extras) through fbandroid's re-export and
//! the `Ffi` trait: the golden, the variable-width picture at 8/7, the 2 KB backup RAM, the
//! extras and the garbage-ROM case (kiwi `docs/ffi-v1.3.md`).

use fbandroid::ffi::{self, Ffi};
use fbandroid::kiwi_ffi;
use std::path::PathBuf;

fn test_rom(rel: &str) -> PathBuf {
    std::env::var_os("FB_TEST_ROMS")
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../../ios/test-roms"))
        .join(rel)
}

fn fnv1a64(bytes: &[u8]) -> u64 {
    bytes.iter().fold(0xcbf2_9ce4_8422_2325, |h, &b| {
        (h ^ b as u64).wrapping_mul(0x0000_0100_0000_01b3)
    })
}

/// Kiwi's own MIT hello.pce (as kiwi-hello.pce, from the kiwi v1.0.0 release in CI), 60 frames
/// with no input: "HELLO, KIWI!" and a frame counter, so the frame count is part of it.
pub const PCE_HELLO_FRAMES: usize = 60;
pub const PCE_HELLO_HASH: u64 = 0xd43d_374f_f677_d59d;

fn hello() -> Vec<u8> {
    std::fs::read(test_rom("pce/kiwi-hello.pce")).unwrap()
}

#[test]
fn hello_framebuffer_hash() {
    let rom = hello();
    unsafe {
        let core = ffi::Kiwi::create(&rom, &[]).unwrap();
        for _ in 0..PCE_HELLO_FRAMES {
            assert_eq!(ffi::Kiwi::run_frame(core), ffi::OK);
        }
        assert_eq!(ffi::Kiwi::frame_size(core), (256, 240));
        let px = ffi::Kiwi::frame(core);
        let hash = fnv1a64(px);
        assert!(px.chunks(4).all(|p| p[3] == 255), "opaque");
        ffi::Kiwi::destroy(core);
        eprintln!("kiwi-hello.pce after {PCE_HELLO_FRAMES} frames: {hash:#018x}");
        assert_eq!(hash, PCE_HELLO_HASH, "got {hash:#018x}");
    }
}

/// 256 x 240 base, up to 512 x 263, 8/7, VARIABLE_SIZE and deliberately not 4:3; one port.
#[test]
fn display_and_info() {
    unsafe {
        let core = ffi::Kiwi::create(&hello(), &[]).unwrap();
        assert_eq!(ffi::Kiwi::info(core), [256, 240, 715_909, 11_921, 48_000, 1]);
        assert_eq!(ffi::Kiwi::display(core), [256, 240, 512, 263, 8, 7, 1]);
        ffi::Kiwi::destroy(core);
    }
}

/// The backup RAM is always 2048 bytes; other sizes are FB_ERR_SAVE.
#[test]
fn backup_ram_is_2048_bytes() {
    unsafe {
        let core = ffi::Kiwi::create(&hello(), &[]).unwrap();
        assert_eq!(ffi::Kiwi::sram_size(core), 2048);
        assert_eq!(ffi::Kiwi::sram_write(core, &[0u8; 16]), ffi::ERR_SAVE);
        let save: Vec<u8> = (0..2048u32).map(|i| i as u8).collect();
        assert_eq!(ffi::Kiwi::sram_write(core, &save), ffi::OK);
        let mut back = vec![0u8; 2048];
        assert_eq!(ffi::Kiwi::sram_read(core, &mut back), 2048);
        assert_eq!(back, save);
        ffi::Kiwi::destroy(core);
    }
}

/// The extras are host inputs: set before the first frame, kept across reset and a state load.
/// hello runs the same either way.
#[test]
fn region_and_six_button_extras() {
    let rom = hello();
    unsafe {
        let core = ffi::Kiwi::create(&rom, &[]).unwrap();
        kiwi_ffi::fb_kiwi_set_region(core.cast(), false);
        kiwi_ffi::fb_kiwi_set_six_button(core.cast(), true);
        for _ in 0..30 {
            assert_eq!(ffi::Kiwi::run_frame(core), ffi::OK);
        }
        let state = ffi::Kiwi::state_save(core).unwrap();
        assert_eq!(ffi::Kiwi::reset(core), ffi::OK);
        assert_eq!(ffi::Kiwi::state_load(core, &state), ffi::OK);
        assert_eq!(ffi::Kiwi::run_frame(core), ffi::OK);
        ffi::Kiwi::destroy(core);
    }
}

#[test]
fn garbage_is_refused() {
    unsafe {
        assert_eq!(ffi::Kiwi::create(&[0; 4096], &[]), Err(ffi::ERR_ROM), "not a whole 8 KB bank");
        assert!(ffi::Kiwi::create(&[], &[]).is_err());
        let core = ffi::Kiwi::create(&hello(), &[]).unwrap();
        assert_eq!(ffi::Kiwi::state_load(core, &[0xA5; 64]), ffi::ERR_STATE);
        ffi::Kiwi::destroy(core);
    }
}
