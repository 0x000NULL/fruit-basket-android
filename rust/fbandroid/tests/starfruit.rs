//! Starfruit (Nintendo 64, CORE-ABI v1.5) through fbandroid: the golden and its game_id, the
//! variable 4:3 picture, the save chip's rules, the Controller Pak as card slot = port, the
//! paks, the Expansion Pak, states and the garbage cases (starfruit `docs/ffi-v1.5.md`).

use fbandroid::ffi::{self, Ffi, FfiAxes, FfiPads};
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

/// Starfruit's own MIT hello.z64 (as starfruit-hello.z64, from the starfruit v1.0.0 release in
/// CI), 60 frames with no input and the default Expansion Pak.
pub const N64_HELLO_HASH: u64 = 0xd48b_2152_7211_f159;
/// libdragon leaves the CRC words blank, so the key is the image's FNV-1a 64.
pub const N64_HELLO_ID: &str = "n64-2db94bd5470db650";

fn hello() -> Vec<u8> {
    std::fs::read(test_rom("n64/starfruit-hello.z64")).unwrap()
}

/// The same image in the other two byte orders: .v64 (16-bit swapped) and .n64 (32-bit
/// little-endian).
fn v64(z: &[u8]) -> Vec<u8> {
    z.chunks(2).flat_map(|c| [c[1], c[0]]).collect()
}
fn n64(z: &[u8]) -> Vec<u8> {
    z.chunks(4).flat_map(|c| [c[3], c[2], c[1], c[0]]).collect()
}

#[test]
fn hello_framebuffer_hash_and_game_id() {
    unsafe {
        let core = ffi::Starfruit::create(&hello(), &[]).unwrap();
        for _ in 0..60 {
            assert_eq!(ffi::Starfruit::run_frame(core), ffi::OK);
        }
        assert_eq!(ffi::Starfruit::frame_size(core), (320, 237));
        let px = ffi::Starfruit::frame(core);
        assert!(px.chunks(4).all(|p| p[3] == 255), "opaque");
        let hash = fnv1a64(px);
        assert_eq!(ffi::starfruit_game_id(core), N64_HELLO_ID);
        ffi::Starfruit::destroy(core);
        eprintln!("starfruit-hello.z64 after 60 frames: {hash:#018x}");
        assert_eq!(hash, N64_HELLO_HASH, "got {hash:#018x}");
    }
}

/// Every byte order boots to the same picture and the same key.
#[test]
fn every_byte_order() {
    let z = hello();
    for (name, rom) in [("v64", v64(&z)), ("n64", n64(&z))] {
        unsafe {
            let core = ffi::Starfruit::create(&rom, &[]).unwrap();
            assert_eq!(ffi::starfruit_game_id(core), N64_HELLO_ID, "{name}");
            for _ in 0..60 {
                ffi::Starfruit::run_frame(core);
            }
            assert_eq!(fnv1a64(ffi::Starfruit::frame(core)), N64_HELLO_HASH, "{name}");
            ffi::Starfruit::destroy(core);
        }
    }
}

/// 320 x 240 NTSC at 2863636/47775, 48 kHz, four ports; variable size with the 4:3 flag, max
/// 640 x 576.
#[test]
fn display_and_info() {
    unsafe {
        let core = ffi::Starfruit::create(&hello(), &[]).unwrap();
        assert_eq!(ffi::Starfruit::abi_minor(), 5);
        assert_eq!(ffi::Starfruit::info(core), [320, 240, 2_863_636, 47_775, 48_000, 4]);
        assert_eq!(ffi::Starfruit::display(core), [320, 240, 640, 576, 1, 1, 1 | 2]);
        assert!(ffi::Starfruit::pad_analog(core, 0), "port 0 is plugged in");
        assert!(!ffi::Starfruit::pad_analog(core, 1));
        ffi::Starfruit::destroy(core);
    }
}

/// The save chip: 0 until it settles; before the first frame one of the four sizes fixes it,
/// any other is FB_ERR_ARG; once fixed only that size.
#[test]
fn save_chip_rules() {
    unsafe {
        let core = ffi::Starfruit::create(&hello(), &[]).unwrap();
        assert_eq!(ffi::Starfruit::sram_size(core), 0);
        assert_eq!(ffi::Starfruit::sram_write(core, &[0; 1000]), ffi::ERR_ARG);
        let save: Vec<u8> = (0..512).map(|i| i as u8).collect();
        assert_eq!(ffi::Starfruit::sram_write(core, &save), ffi::OK);
        assert_eq!(ffi::Starfruit::sram_size(core), 512);
        assert_eq!(ffi::Starfruit::sram_write(core, &[0; 32768]), ffi::ERR_SAVE);
        let mut back = vec![0u8; 512];
        assert_eq!(ffi::Starfruit::sram_read(core, &mut back), 512);
        assert_eq!(back, save);
        ffi::Starfruit::destroy(core);
    }
}

/// The Controller Pak is card slot = port, 32 KiB, readable and writable without inserting it;
/// the Rumble Pak's motor stays off on hello; card_insert(false) over a Rumble Pak is a no-op.
#[test]
fn controller_pak_and_paks() {
    unsafe {
        let core = ffi::Starfruit::create(&hello(), &[]).unwrap();
        assert_eq!(ffi::Starfruit::card_size(core, 0), 32768);
        assert_eq!(ffi::Starfruit::card_size(core, 4), 0);
        let pak: Vec<u8> = (0..32768u32).map(|i| (i * 7) as u8).collect();
        assert_eq!(ffi::Starfruit::card_write(core, 0, &pak[..100]), ffi::ERR_SAVE);
        assert_eq!(ffi::Starfruit::card_write(core, 0, &pak), ffi::OK);
        assert!(!ffi::Starfruit::card_dirty(core, 0));
        assert_eq!(ffi::Starfruit::card_read(core, 0), pak);
        ffi::starfruit_set_pak(core, 0, 2);
        ffi::Starfruit::card_insert(core, 0, false);
        for _ in 0..10 {
            ffi::Starfruit::run_frame(core);
        }
        assert_eq!(ffi::Starfruit::rumble(core, 0), [0, 0]);
        // The pak's bytes survive the switch to the Rumble Pak (v1.5 (b)).
        assert_eq!(ffi::Starfruit::card_read(core, 0), pak);
        ffi::starfruit_set_pak(core, 0, 1);
        ffi::starfruit_set_pak(core, 9, 1);
        ffi::starfruit_set_pak(core, 0, 7);
        ffi::Starfruit::destroy(core);
    }
}

/// The Expansion Pak off before the first frame still boots hello; set_expansion is OK either
/// side of the first frame; a state saved at one RDRAM size loads at the other.
#[test]
fn expansion_pak() {
    unsafe {
        let core = ffi::Starfruit::create(&hello(), &[]).unwrap();
        assert_eq!(ffi::starfruit_set_expansion(core, false), ffi::OK);
        for _ in 0..30 {
            assert_eq!(ffi::Starfruit::run_frame(core), ffi::OK);
        }
        let small = ffi::Starfruit::state_save(core).unwrap();
        ffi::Starfruit::destroy(core);

        let core = ffi::Starfruit::create(&hello(), &[]).unwrap();
        for _ in 0..5 {
            ffi::Starfruit::run_frame(core);
        }
        assert_eq!(ffi::starfruit_set_expansion(core, true), ffi::OK);
        assert_eq!(ffi::Starfruit::state_load(core, &small), ffi::OK);
        assert_eq!(ffi::Starfruit::run_frame(core), ffi::OK);
        ffi::Starfruit::destroy(core);
    }
}

/// The stick and the C buttons are host inputs: hello ignores them, and they never break a frame.
#[test]
fn axes_and_c_buttons() {
    unsafe {
        let core = ffi::Starfruit::create(&hello(), &[]).unwrap();
        ffi::Starfruit::set_axes(core, 0, &[i16::MIN, i16::MAX, 32767, -32768]);
        ffi::Starfruit::set_input(core, 0, 1 << 12 | 0xF << 17);
        for _ in 0..60 {
            assert_eq!(ffi::Starfruit::run_frame(core), ffi::OK);
        }
        ffi::Starfruit::set_axes(core, 9, &[0; 4]);
        ffi::Starfruit::destroy(core);
    }
}

/// A state round trip lands on the same frame; garbage is refused and changes nothing.
#[test]
fn state_round_trip() {
    unsafe {
        let core = ffi::Starfruit::create(&hello(), &[]).unwrap();
        for _ in 0..30 {
            ffi::Starfruit::run_frame(core);
        }
        let state = ffi::Starfruit::state_save(core).unwrap();
        assert_eq!(&state[..4], b"STFR");
        for _ in 0..30 {
            ffi::Starfruit::run_frame(core);
        }
        let at60 = fnv1a64(ffi::Starfruit::frame(core));
        assert_eq!(ffi::Starfruit::state_load(core, &[0xA5; 64]), ffi::ERR_STATE);
        assert_eq!(ffi::Starfruit::state_load(core, &state), ffi::OK);
        for _ in 0..30 {
            ffi::Starfruit::run_frame(core);
        }
        assert_eq!(fnv1a64(ffi::Starfruit::frame(core)), at60);
        assert_eq!(at60, N64_HELLO_HASH);
        ffi::Starfruit::destroy(core);
    }
}

#[test]
fn garbage_is_refused() {
    unsafe {
        assert_eq!(ffi::Starfruit::create(&[0; 4096], &[]), Err(ffi::ERR_ROM), "no byte-order mark");
        assert!(ffi::Starfruit::create(&[], &[]).is_err());
        assert_eq!(ffi::starfruit_game_id(std::ptr::null_mut()), "");
    }
}
