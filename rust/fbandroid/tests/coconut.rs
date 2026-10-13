//! Coconut (Atari 2600, CORE-ABI v1.3: the 4:3 flag and `set_axes` only) through fbandroid's
//! re-export and the `Ffi` / `FfiAxes` traits: the golden, the fixed 4:3 window, no saves, and
//! the garbage-ROM case (coconut `docs/ffi-v1.3.md`).

use fbandroid::coconut_ffi;
use fbandroid::ffi::{self, Ffi, FfiAxes};
use std::path::PathBuf;
use std::ptr::null;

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

/// Coconut's own MIT hello.a26 (as coconut-hello.a26, from the coconut v1.0.0 release in CI),
/// 60 frames with no input: twelve background bands, HELLO twice, the ball at its start.
pub const A26_HELLO_FRAMES: usize = 60;
pub const A26_HELLO_HASH: u64 = 0xcabe_7fa3_0721_95f8;

fn hello() -> Vec<u8> {
    std::fs::read(test_rom("a26/coconut-hello.a26")).unwrap()
}

#[test]
fn hello_framebuffer_hash() {
    let rom = hello();
    unsafe {
        let mut st = coconut_ffi::FbStatus::ErrPanic;
        let core = coconut_ffi::fb_coconut_create(rom.as_ptr(), rom.len(), null(), 0, &mut st);
        assert!(!core.is_null(), "{st:?}");
        for _ in 0..A26_HELLO_FRAMES {
            assert_eq!(coconut_ffi::fb_coconut_run_frame(core), coconut_ffi::FbStatus::Ok);
        }
        let (mut w, mut h) = (0, 0);
        coconut_ffi::fb_coconut_frame_size(core, &mut w, &mut h);
        assert_eq!((w, h), (160, 206));
        let px = std::slice::from_raw_parts(coconut_ffi::fb_coconut_framebuffer(core), (w * h * 4) as usize);
        let hash = fnv1a64(px);
        let distinct = px
            .chunks(4)
            .map(|p| u32::from_le_bytes(p.try_into().unwrap()))
            .collect::<std::collections::HashSet<_>>()
            .len();
        assert!(px.chunks(4).all(|p| p[3] == 255), "opaque");
        coconut_ffi::fb_coconut_destroy(core);
        eprintln!("coconut-hello.a26 after {A26_HELLO_FRAMES} frames: {hash:#018x} ({distinct} colours)");
        assert!(distinct > 1, "the ROM drew something");
        assert_eq!(hash, A26_HELLO_HASH, "got {hash:#018x}");
    }
}

/// NTSC: a fixed 160 x 206 window at 103/60, flagged 4:3 (not VARIABLE_SIZE); no saves.
#[test]
fn display_info_and_no_saves() {
    let rom = hello();
    unsafe {
        let core = ffi::Coconut::create(&rom, &[]).unwrap();
        let [w, h, fps_num, fps_den, rate, ports] = ffi::Coconut::info(core);
        assert_eq!((w, h, fps_num, fps_den, rate, ports), (160, 206, 3_579_545, 59_736, 48_000, 2));
        let d = ffi::Coconut::display(core);
        assert_eq!(d, [160, 206, 160, 206, 103, 60, coconut_ffi::FB_DISPLAY_ASPECT_4_3]);
        assert_eq!(ffi::Coconut::sram_size(core), 0);
        assert_eq!(ffi::Coconut::sram_read(core, &mut [0u8; 16]), 0);
        assert_eq!(ffi::Coconut::sram_write(core, &[0u8; 16]), ffi::ERR_SAVE);
        assert!(!ffi::Coconut::sram_dirty(core));
        ffi::Coconut::destroy(core);
    }
}

/// hello is a joystick game, so it never turns paddle mode on: an axis changes nothing.
#[test]
fn axes_leave_a_joystick_game_alone() {
    let rom = hello();
    unsafe fn run(rom: &[u8], f: impl Fn(ffi::Handle)) -> u64 {
        unsafe {
            let core = ffi::Coconut::create(rom, &[]).unwrap();
            for _ in 0..120 {
                f(core);
                ffi::Coconut::run_frame(core);
            }
            let hash = fnv1a64(ffi::Coconut::frame(core));
            ffi::Coconut::destroy(core);
            hash
        }
    }
    unsafe {
        let idle = run(&rom, |_| {});
        let knob = run(&rom, |c| ffi::Coconut::set_axes(c, 0, &[32767, 0, 0, 0]));
        assert_eq!(knob, idle, "no paddle mode in hello");
        // Short or empty axis lists are tolerated.
        let core = ffi::Coconut::create(&rom, &[]).unwrap();
        ffi::Coconut::set_axes(core, 0, &[]);
        ffi::Coconut::set_axes(core, 1, &[-32768]);
        ffi::Coconut::destroy(core);
    }
}

/// The app's garbage-ROM test: 4096 zero bytes are FB_ERR_ROM (the reset vector $0000 points
/// outside the cartridge), and so is nothing at all.
#[test]
fn garbage_is_refused() {
    unsafe {
        assert_eq!(ffi::Coconut::create(&[0; 4096], &[]), Err(ffi::ERR_ROM));
        assert!(ffi::Coconut::create(&[], &[]).is_err());
        let core = ffi::Coconut::create(&hello(), &[]).unwrap();
        assert_eq!(ffi::Coconut::state_load(core, &[0xA5; 64]), ffi::ERR_STATE);
        ffi::Coconut::destroy(core);
    }
}
