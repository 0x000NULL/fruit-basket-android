//! Fig (PlayStation, CORE-ABI v1.3) through fbandroid: the EXE golden, the test disc booted
//! through `DiscSet` and the fd-backed read trampoline (the path the app takes), disc swaps under
//! v1.3 §4's lifetime rules, memory cards, pads and the 4:3 display. The ROMs are fig's v0.1.0
//! release assets (`scripts/fetch-test-roms.sh`, under `ps1/`), never committed here.

use fbandroid::disc::DiscSet;
use fbandroid::ffi::{self, Ffi, FfiAxes, FfiPads, FfiV13};
use fbandroid::fig_ffi;
use std::path::PathBuf;

fn test_rom(rel: &str) -> PathBuf {
    std::env::var_os("FB_TEST_ROMS")
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../../ios/test-roms"))
        .join(rel)
}

fn fnv1a64(bytes: &[u8]) -> u64 {
    bytes.iter().fold(0xcbf2_9ce4_8422_2325, |h, &b| (h ^ b as u64).wrapping_mul(0x0000_0100_0000_01b3))
}

/// fig's ABI golden (docs/ffi-v1.3.md): hello.exe through create, 60 frames, 320x240.
pub const PS1_HELLO_FRAMES: usize = 60;
pub const PS1_HELLO_HASH: u64 = 0xbe9a_f558_b854_715b;

fn test_disc() -> DiscSet {
    let dir = test_rom("ps1/fig-test-disc");
    DiscSet::open_paths(&[
        dir.join("fig-test-disc.cue"),
        dir.join("fig-test-disc.track1.bin"),
        dir.join("fig-test-disc.track2.bin"),
    ])
    .unwrap()
}

fn run(core: ffi::Handle, frames: usize) {
    for _ in 0..frames {
        assert_eq!(unsafe { ffi::Fig::run_frame(core) }, ffi::OK);
    }
}

#[test]
fn ps1_hello_exe_golden() {
    let rom = std::fs::read(test_rom("ps1/fig-hello.exe")).unwrap();
    unsafe {
        let core = ffi::Fig::create(&rom, &[]).unwrap();
        assert_eq!(ffi::Fig::info(core), [320, 240, 645_120, 10_783, 48_000, 2]);
        // Variable size, and the v1.3 4:3 bit.
        assert_eq!(ffi::Fig::display(core), [320, 240, 640, 512, 1, 1, 1 | fig_ffi::FB_DISPLAY_ASPECT_4_3]);
        assert_eq!(ffi::Fig::disc_id(core), "", "an EXE has no disc");
        assert_eq!(ffi::Fig::sram_size(core), 131_072, "card 1 is in by default");
        assert_eq!(ffi::Fig::card_size(core, 1), 0, "card 2 is empty by default");
        run(core, PS1_HELLO_FRAMES);
        assert_eq!(ffi::Fig::frame_size(core), (320, 240));
        let hash = fnv1a64(ffi::Fig::frame(core));
        ffi::Fig::destroy(core);
        eprintln!("hello.exe after {PS1_HELLO_FRAMES} frames: {hash:#018x}");
        assert_eq!(hash, PS1_HELLO_HASH, "got {hash:#018x}");
    }
}

/// The app's path: the test disc's three files opened as `File`s, served by the trampoline.
#[test]
fn ps1_test_disc_boots_through_the_trampoline() {
    let disc = test_disc();
    unsafe {
        let core = ffi::Fig::create_disc(&disc).unwrap();
        assert_eq!(ffi::Fig::disc_id(core), "HELLO.EXE");
        // The HLE boot loads HELLO.EXE from the disc at once, so after the same 60 frames the
        // picture is the EXE golden's (docs/ffi-v1.3.md: "the test disc boots the same EXE to
        // the same picture").
        run(core, PS1_HELLO_FRAMES);
        assert_eq!(ffi::Fig::frame_size(core), (320, 240));
        let hash = fnv1a64(ffi::Fig::frame(core));
        ffi::Fig::destroy(core);
        drop(disc); // after destroy, as v1.3 §4 says
        assert_eq!(hash, PS1_HELLO_HASH, "got {hash:#018x}");
    }
}

/// A cue naming a file that isn't in the set is FB_ERR_ROM, and the core keeps nothing.
#[test]
fn ps1_missing_track_is_refused() {
    let dir = test_rom("ps1/fig-test-disc");
    let disc = DiscSet::open_paths(&[dir.join("fig-test-disc.cue"), dir.join("fig-test-disc.track1.bin")]).unwrap();
    assert_eq!(unsafe { ffi::Fig::create_disc(&disc) }.err(), Some(ffi::ERR_ROM));
    drop(disc); // freed at once on failure
}

/// set_disc: an EXE core takes a disc; the lid-open hold; ejecting; and each replaced set is
/// dropped only after the call that replaced it returned OK (the app's rule).
#[test]
fn ps1_disc_swaps_follow_the_lifetime_rules() {
    let rom = std::fs::read(test_rom("ps1/fig-hello.exe")).unwrap();
    unsafe {
        let core = ffi::Fig::create(&rom, &[]).unwrap();
        run(core, 10);
        let first = test_disc();
        assert_eq!(ffi::Fig::set_disc(core, Some(&first)), ffi::OK, "an EXE core's drive takes a disc");
        assert_eq!(ffi::Fig::disc_id(core), "HELLO.EXE");
        run(core, 30); // inside the 60-frame hold
        let second = test_disc();
        assert_eq!(ffi::Fig::set_disc(core, Some(&second)), ffi::OK, "replaces the waiting disc");
        drop(first); // the call that replaced it has returned
        run(core, 90);
        assert_eq!(ffi::Fig::set_disc(core, None), ffi::OK, "eject: lid open, drive empty");
        drop(second);
        assert_eq!(ffi::Fig::disc_id(core), "");
        run(core, 10);
        let third = test_disc();
        assert_eq!(ffi::Fig::set_disc(core, Some(&third)), ffi::OK, "closes at once after an eject");
        run(core, 10);
        ffi::Fig::destroy(core);
        drop(third);
    }
}

/// Cards: 131072 bytes only; a restore before the first frame; card 2 in and out; dirty.
#[test]
fn ps1_memory_cards() {
    let rom = std::fs::read(test_rom("ps1/fig-hello.exe")).unwrap();
    unsafe {
        let core = ffi::Fig::create(&rom, &[]).unwrap();
        let card: Vec<u8> = (0..131_072u32).map(|i| (i * 13) as u8).collect();
        assert_eq!(ffi::Fig::sram_write(core, &card[..1000]), ffi::ERR_SAVE, "131072 bytes or nothing");
        assert_eq!(ffi::Fig::sram_write(core, &card), ffi::OK, "the boot restore");
        assert_eq!(ffi::Fig::card_read(core, 0), card, "card 1 is the battery save");
        assert!(!ffi::Fig::card_dirty(core, 0));
        ffi::Fig::card_insert(core, 1, true);
        assert_eq!(ffi::Fig::card_size(core, 1), 131_072);
        assert_eq!(ffi::Fig::card_write(core, 1, &card), ffi::OK);
        assert_eq!(ffi::Fig::card_read(core, 1), card);
        ffi::Fig::card_insert(core, 1, false);
        assert_eq!(ffi::Fig::card_size(core, 1), 0);
        assert!(ffi::Fig::card_read(core, 1).is_empty());
        ffi::Fig::destroy(core);
    }
}

/// Pads: the default DualShock is digital; axes and kinds are host inputs; rumble is zero.
#[test]
fn ps1_pads() {
    let rom = std::fs::read(test_rom("ps1/fig-hello.exe")).unwrap();
    unsafe {
        let core = ffi::Fig::create(&rom, &[]).unwrap();
        assert!(!ffi::Fig::pad_analog(core, 0), "digital by default");
        ffi::Fig::set_axes(core, 0, &[0, -32768, 32767, 0]);
        ffi::Fig::set_pad(core, 1, fig_ffi::FbPadKind::PadDigital as u32);
        ffi::Fig::set_input(core, 0, 1 << 16); // Analog
        run(core, 2);
        ffi::Fig::set_input(core, 0, 0);
        run(core, 2);
        assert_eq!(ffi::Fig::rumble(core, 0), [0, 0], "hello never turns the motors on");
        let state = ffi::Fig::state_save(core).unwrap();
        assert_eq!(ffi::Fig::state_load(core, &state), ffi::OK);
        assert_eq!(ffi::Fig::state_load(core, &[0xA5; 64]), ffi::ERR_STATE);
        ffi::Fig::destroy(core);
    }
}
