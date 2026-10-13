//! Cherry (Master System / Game Gear, CORE-ABI v1.1 + create_named) through fbandroid's re-export
//! and the `Ffi` trait: the golden, both systems' pictures, the 32 KB cart RAM, create_named and
//! the garbage-ROM case (cherry `docs/ffi-v1.3.md`).

use fbandroid::ffi::{self, Ffi};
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

/// Cherry's own MIT hello.sms (as cherry-hello.sms, from the cherry v1.0.0 release in CI), 60
/// frames with no input: the 192-line picture between two 16-line bands of the border colour.
pub const SMS_HELLO_FRAMES: usize = 60;
pub const SMS_HELLO_HASH: u64 = 0x8617_a352_0516_c09d;

fn hello() -> Vec<u8> {
    std::fs::read(test_rom("sms/cherry-hello.sms")).unwrap()
}

#[test]
fn hello_framebuffer_hash() {
    unsafe {
        let core = ffi::Cherry::create(&hello(), &[]).unwrap();
        for _ in 0..SMS_HELLO_FRAMES {
            assert_eq!(ffi::Cherry::run_frame(core), ffi::OK);
        }
        assert_eq!(ffi::Cherry::frame_size(core), (256, 224));
        let px = ffi::Cherry::frame(core);
        assert!(px.chunks(4).all(|p| p[3] == 255), "opaque");
        let hash = fnv1a64(px);
        ffi::Cherry::destroy(core);
        eprintln!("cherry-hello.sms after {SMS_HELLO_FRAMES} frames: {hash:#018x}");
        assert_eq!(hash, SMS_HELLO_HASH, "got {hash:#018x}");
    }
}

/// create_named with the app's file name reaches the same golden; a `.gg` name makes the same
/// bytes a Game Gear (160 x 144, one port, square pixels).
#[test]
fn create_named_picks_the_system() {
    unsafe {
        let sms = ffi::cherry_create_named(&hello(), "cherry-hello.sms").unwrap();
        assert_eq!(ffi::Cherry::info(sms), [256, 224, 3_579_545, 59_736, 48_000, 2]);
        assert_eq!(ffi::Cherry::display(sms), [256, 224, 256, 224, 8, 7, 0]);
        for _ in 0..SMS_HELLO_FRAMES {
            ffi::Cherry::run_frame(sms);
        }
        assert_eq!(fnv1a64(ffi::Cherry::frame(sms)), SMS_HELLO_HASH);
        ffi::Cherry::destroy(sms);

        let gg = ffi::cherry_create_named(&hello(), "Hello (World).GG").unwrap();
        assert_eq!(ffi::Cherry::info(gg)[0..2], [160, 144]);
        assert_eq!(ffi::Cherry::info(gg)[5], 1, "one port");
        assert_eq!(ffi::Cherry::display(gg), [160, 144, 160, 144, 1, 1, 0]);
        ffi::Cherry::run_frame(gg);
        assert_eq!(ffi::Cherry::frame_size(gg), (160, 144));
        ffi::Cherry::destroy(gg);

        // No name is plain create.
        let plain = ffi::cherry_create_named(&hello(), "").unwrap();
        assert_eq!(ffi::Cherry::info(plain)[0], 256);
        ffi::Cherry::destroy(plain);
    }
}

/// Every cart reports 32 KB of cart RAM, clean until the game writes it; other sizes are refused.
#[test]
fn cart_ram_is_32k_and_clean_at_boot() {
    unsafe {
        let core = ffi::Cherry::create(&hello(), &[]).unwrap();
        assert_eq!(ffi::Cherry::sram_size(core), 32_768);
        assert!(!ffi::Cherry::sram_dirty(core));
        assert_eq!(ffi::Cherry::sram_write(core, &[0u8; 8192]), ffi::ERR_SAVE);
        assert_eq!(ffi::Cherry::sram_write(core, &vec![0x5A; 32_768]), ffi::OK);
        let mut back = vec![0u8; 32_768];
        assert_eq!(ffi::Cherry::sram_read(core, &mut back), 32_768);
        assert!(back.iter().all(|&b| b == 0x5A));
        ffi::Cherry::destroy(core);
    }
}

#[test]
fn garbage_is_refused() {
    unsafe {
        assert_eq!(ffi::Cherry::create(&[0; 4096], &[]), Err(ffi::ERR_ROM), "under 8 KB");
        assert!(ffi::Cherry::create(&[], &[]).is_err());
        assert_eq!(ffi::cherry_create_named(&[0; 4096], "x.gg"), Err(ffi::ERR_ROM));
        let core = ffi::Cherry::create(&hello(), &[]).unwrap();
        assert_eq!(ffi::Cherry::state_load(core, &[0xA5; 64]), ffi::ERR_STATE);
        ffi::Cherry::destroy(core);
    }
}
