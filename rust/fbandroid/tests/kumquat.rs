//! Kumquat (PlayStation Portable, CORE-ABI v1.6) through fbandroid: the golden and its game_id,
//! the fixed 480 x 272 picture, probe, the memory-stick folder, states and the garbage cases
//! (kumquat `docs/ffi-v1.6.md`).

use fbandroid::disc::DiscSet;
use fbandroid::ffi::{self, Ffi, KumquatProbe};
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

/// Kumquat's own MIT hello.pbp (as kumquat-hello.pbp, from the kumquat v1.0.0 release in CI),
/// 60 frames, through `create`: the cream screen with "HELLO, KUMQUAT".
pub const PSP_HELLO_HASH: u64 = 0x4ffb_41d1_7f97_02b5;
/// Its PARAM.SFO carries pspsdk's default DISC_ID, so the key is the executable's hash.
pub const PSP_HELLO_ID: &str = "psp-06494e2a2f2d5d8a";

fn hello_path() -> PathBuf {
    test_rom("psp/kumquat-hello.pbp")
}

fn hello() -> Vec<u8> {
    std::fs::read(hello_path()).unwrap()
}

/// A fresh, empty folder under the target dir.
fn scratch(name: &str) -> PathBuf {
    let d = PathBuf::from(env!("CARGO_TARGET_TMPDIR")).join(name);
    let _ = std::fs::remove_dir_all(&d);
    std::fs::create_dir_all(&d).unwrap();
    d
}

#[test]
fn hello_framebuffer_hash_and_game_id() {
    unsafe {
        let core = ffi::Kumquat::create(&hello(), &[]).unwrap();
        for _ in 0..60 {
            assert_eq!(ffi::Kumquat::run_frame(core), ffi::OK);
        }
        assert_eq!(ffi::Kumquat::frame_size(core), (480, 272));
        let px = ffi::Kumquat::frame(core);
        assert!(px.chunks(4).all(|p| p[3] == 255), "opaque");
        let hash = fnv1a64(px);
        assert_eq!(ffi::kumquat_game_id(core), PSP_HELLO_ID);
        ffi::Kumquat::destroy(core);
        eprintln!("kumquat-hello.pbp after 60 frames: {hash:#018x}");
        assert_eq!(hash, PSP_HELLO_HASH, "got {hash:#018x}");
    }
}

/// 480 x 272 at 2997/50 fps, 48 kHz, one port; fixed size, square pixels, no flags; no battery
/// save (the stick holds the saves).
#[test]
fn display_info_and_no_sram() {
    unsafe {
        let core = ffi::Kumquat::create(&hello(), &[]).unwrap();
        assert_eq!(ffi::Kumquat::abi_minor(), 6);
        assert_eq!(ffi::Kumquat::info(core), [480, 272, 2997, 50, 48_000, 1]);
        assert_eq!(ffi::Kumquat::display(core), [480, 272, 480, 272, 1, 1, 0]);
        assert_eq!(ffi::Kumquat::sram_size(core), 0);
        assert!(!ffi::Kumquat::sram_dirty(core));
        assert_eq!(ffi::Kumquat::sram_write(core, &[1, 2, 3]), ffi::ERR_SAVE);
        ffi::Kumquat::destroy(core);
    }
}

/// probe reads the PBP's PARAM.SFO without booting it, through the same fd trampoline the app
/// uses, and agrees with the running core.
#[test]
fn probe_matches_the_core() {
    let set = DiscSet::open_paths(&[hello_path()]).unwrap();
    let p = ffi::kumquat_probe(&set).unwrap();
    drop(set);
    assert_eq!(p.game_id, PSP_HELLO_ID);
    assert!(!p.encrypted);
    unsafe {
        let core = ffi::Kumquat::create(&hello(), &[]).unwrap();
        assert_eq!(p, KumquatProbe { game_id: ffi::kumquat_game_id(core), title: ffi::kumquat_title(core), encrypted: false });
        ffi::Kumquat::destroy(core);
    }
}

#[test]
fn probe_and_create_disc_refuse_garbage() {
    let dir = scratch("kumquat-garbage");
    let zeros = dir.join("zeros.iso");
    std::fs::write(&zeros, vec![0u8; 64 * 1024]).unwrap();
    let set = DiscSet::open_paths(&[zeros]).unwrap();
    assert_eq!(ffi::kumquat_probe(&set), Err(ffi::ERR_ROM));
    assert_eq!(unsafe { ffi::kumquat_create_disc(&set) }, Err(ffi::ERR_ROM));
    assert_eq!(ffi::kumquat_probe(&DiscSet::new(Vec::new())), Err(ffi::ERR_ARG));
}

/// The stick is a power-on setting: a folder that doesn't exist is refused and changes nothing;
/// "" takes the stick out; the write counter starts at 0 and hello writes nothing.
#[test]
fn memstick_folder() {
    let stick = scratch("kumquat-ms0");
    unsafe {
        let core = ffi::Kumquat::create(&hello(), &[]).unwrap();
        assert_eq!(ffi::kumquat_set_memstick(core, stick.to_str().unwrap()), ffi::OK);
        assert_eq!(ffi::kumquat_set_memstick(core, stick.join("missing").to_str().unwrap()), ffi::ERR_ARG);
        for _ in 0..30 {
            assert_eq!(ffi::Kumquat::run_frame(core), ffi::OK);
        }
        assert_eq!(ffi::kumquat_memstick_writes(core), 0);
        assert_eq!(ffi::kumquat_set_memstick(core, ""), ffi::OK);
        assert_eq!(ffi::Kumquat::reset(core), ffi::OK);
        assert_eq!(ffi::kumquat_memstick_writes(core), 0, "monotonic, never reset");
        ffi::Kumquat::destroy(core);
        assert_eq!(ffi::kumquat_memstick_writes(std::ptr::null_mut()), 0);
    }
}

/// kumquat-stick.pbp (kumquat's own stick test program) saves through sceUtilitySavedata: the
/// save lands under PSP/SAVEDATA in the folder, and memstick_writes counts it.
#[test]
fn stick_save_lands_in_the_folder() {
    let stick = scratch("kumquat-stick");
    unsafe {
        let core = ffi::Kumquat::create(&std::fs::read(test_rom("psp/kumquat-stick.pbp")).unwrap(), &[]).unwrap();
        assert_eq!(ffi::kumquat_set_memstick(core, stick.to_str().unwrap()), ffi::OK);
        for _ in 0..120 {
            assert_eq!(ffi::Kumquat::run_frame(core), ffi::OK);
        }
        let writes = ffi::kumquat_memstick_writes(core);
        ffi::Kumquat::destroy(core);
        assert!(writes > 0, "the game wrote to the stick");
        let saves: Vec<_> = std::fs::read_dir(stick.join("PSP/SAVEDATA")).unwrap().flatten().collect();
        assert!(!saves.is_empty(), "a save folder under PSP/SAVEDATA");
        assert!(saves.iter().any(|d| d.path().join("PARAM.SFO").is_file()), "with its PARAM.SFO");
        eprintln!("kumquat-stick.pbp: {writes} writes, {:?}", saves.iter().map(|d| d.file_name()).collect::<Vec<_>>());
    }
}

/// A state round trip lands on the same frame; garbage is refused and changes nothing.
#[test]
fn state_round_trip() {
    unsafe {
        let core = ffi::Kumquat::create(&hello(), &[]).unwrap();
        for _ in 0..30 {
            ffi::Kumquat::run_frame(core);
        }
        let state = ffi::Kumquat::state_save(core).unwrap();
        assert_eq!(&state[..4], b"KMQF");
        for _ in 0..30 {
            ffi::Kumquat::run_frame(core);
        }
        let at60 = fnv1a64(ffi::Kumquat::frame(core));
        assert_eq!(ffi::Kumquat::state_load(core, &[0xA5; 64]), ffi::ERR_STATE);
        assert_eq!(ffi::Kumquat::state_load(core, &state), ffi::OK);
        for _ in 0..30 {
            ffi::Kumquat::run_frame(core);
        }
        assert_eq!(fnv1a64(ffi::Kumquat::frame(core)), at60);
        assert_eq!(at60, PSP_HELLO_HASH);
        ffi::Kumquat::destroy(core);
    }
}

#[test]
fn garbage_is_refused() {
    unsafe {
        assert_eq!(ffi::Kumquat::create(&[0; 4096], &[]), Err(ffi::ERR_ROM), "neither a PBP nor an ELF");
        assert!(ffi::Kumquat::create(&[], &[]).is_err());
    }
}
