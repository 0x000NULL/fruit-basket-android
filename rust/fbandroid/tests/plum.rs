//! Plum (Genesis / Mega Drive, CORE-ABI v1.3: v1.1 plus the 4:3 flag) through fbandroid: the
//! golden, the 4:3 variable-size picture, the backup memory and the garbage-ROM case (plum
//! `docs/ffi-v1.3.md`).

use fbandroid::ffi::{self, Ffi};
use fbandroid::plum_ffi;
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

/// Plum's own MIT hello.md (as plum-hello.md, from the plum v1.0.0 release in CI), 60 frames.
pub const MD_HELLO_HASH: u64 = 0x01aa_248b_2266_abdd;

fn hello() -> Vec<u8> {
    std::fs::read(test_rom("md/plum-hello.md")).unwrap()
}

#[test]
fn hello_framebuffer_hash() {
    unsafe {
        let core = ffi::Plum::create(&hello(), &[]).unwrap();
        for _ in 0..60 {
            assert_eq!(ffi::Plum::run_frame(core), ffi::OK);
        }
        assert_eq!(ffi::Plum::frame_size(core), (320, 224));
        let px = ffi::Plum::frame(core);
        assert!(px.chunks(4).all(|p| p[3] == 255), "opaque");
        let hash = fnv1a64(px);
        ffi::Plum::destroy(core);
        eprintln!("plum-hello.md after 60 frames: {hash:#018x}");
        assert_eq!(hash, MD_HELLO_HASH, "got {hash:#018x}");
    }
}

/// 320 x 224 NTSC base, up to 320 x 480, square, VARIABLE_SIZE | ASPECT_4_3; two ports; hello
/// has no backup memory.
#[test]
fn display_info_and_no_backup() {
    unsafe {
        let core = ffi::Plum::create(&hello(), &[]).unwrap();
        assert_eq!(ffi::Plum::info(core), [320, 224, 3_579_545, 59_736, 48_000, 2]);
        assert_eq!(ffi::Plum::display(core), [320, 224, 320, 480, 1, 1, 1 | plum_ffi::FB_DISPLAY_ASPECT_4_3]);
        assert_eq!(ffi::Plum::sram_size(core), 0);
        ffi::Plum::destroy(core);
    }
}

#[test]
fn garbage_is_refused() {
    unsafe {
        assert_eq!(ffi::Plum::create(&[0; 4096], &[]), Err(ffi::ERR_ROM), "no SEGA header");
        assert!(ffi::Plum::create(&[], &[]).is_err());
        let core = ffi::Plum::create(&hello(), &[]).unwrap();
        assert_eq!(ffi::Plum::state_load(core, &[0xA5; 64]), ffi::ERR_STATE);
        ffi::Plum::destroy(core);
    }
}
