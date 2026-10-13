//! Durian (Neo Geo, CORE-ABI v1.4) through fbandroid: the .neo golden through `create`, the zip
//! sets through `create_files` over the same fd read trampoline as Fig's discs (the app's own
//! path), the clone and its parent, `parent_set` / `set_name`, game ids, and the power-on settings
//! (durian `docs/ffi-v1.4.md`).

use fbandroid::disc::DiscSet;
use fbandroid::durian_ffi;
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

/// Durian's own MIT hello, 60 frames, the defaults (MVS, USA). The set boots the same picture;
/// the clone's greeting reads differently.
pub const NEO_HELLO_HASH: u64 = 0xfef1_1178_55f6_38ce;
pub const NEO_HELLOC_HASH: u64 = 0xb280_1006_ca10_cdde;

/// Files opened as the app passes them, each under the given name (renames included).
fn set(files: &[(&str, &str)]) -> DiscSet {
    let mut v = Vec::new();
    for (path, name) in files {
        v.push(fbandroid::disc::DiscFile::new(name, std::fs::File::open(test_rom(path)).unwrap()).unwrap());
    }
    DiscSet::new(v)
}

unsafe fn run60(core: ffi::Handle) -> u64 {
    unsafe {
        for _ in 0..60 {
            assert_eq!(ffi::Durian::run_frame(core), ffi::OK);
        }
        assert_eq!(ffi::Durian::frame_size(core), (304, 224));
        fnv1a64(ffi::Durian::frame(core))
    }
}

#[test]
fn neo_golden_and_display() {
    unsafe {
        let rom = std::fs::read(test_rom("neo/durian-hello.neo")).unwrap();
        let core = ffi::Durian::create(&rom, &[]).unwrap();
        assert_eq!(ffi::Durian::info(core), [304, 224, 15_625, 264, 48_000, 2]);
        assert_eq!(ffi::Durian::display(core), [304, 224, 304, 224, 56, 57, durian_ffi::FB_DISPLAY_ASPECT_4_3]);
        assert_eq!(ffi::Durian::sram_size(core), 67_584);
        assert!(ffi::durian_game_id(core).starts_with("neo-"), "{}", ffi::durian_game_id(core));
        let hash = run60(core);
        ffi::Durian::destroy(core);
        assert_eq!(hash, NEO_HELLO_HASH, "got {hash:#018x}");
    }
}

#[test]
fn the_set_boots_the_same_picture() {
    let s = set(&[("neo/durian-hello.zip", "durian-hello.zip")]);
    unsafe {
        let core = ffi::durian_create_files(&s).unwrap();
        drop(s); // Durian keeps nothing of the files
        assert_eq!(ffi::durian_game_id(core), "durianhello");
        assert_eq!(ffi::durian_title(core), "Durian Hello");
        let hash = run60(core);
        ffi::Durian::destroy(core);
        assert_eq!(hash, NEO_HELLO_HASH, "got {hash:#018x}");
    }
}

/// files[0] is the game: the clone with a renamed parent among the candidates boots the clone;
/// the clone alone is refused.
#[test]
fn the_clone_needs_its_parent_whatever_its_name() {
    let s = set(&[
        ("neo/durian-helloc.zip", "durian-helloc.zip"),
        ("neo/durian-hello.zip", "Durian Hello (2).ZIP"),
    ]);
    unsafe {
        let core = ffi::durian_create_files(&s).unwrap();
        assert_eq!(ffi::durian_game_id(core), "durianhelloc");
        let hash = run60(core);
        ffi::Durian::destroy(core);
        assert_eq!(hash, NEO_HELLOC_HASH, "got {hash:#018x}");

        let alone = set(&[("neo/durian-helloc.zip", "durian-helloc.zip")]);
        assert_eq!(ffi::durian_create_files(&alone), Err(ffi::ERR_ROM));

        // The parent first boots the parent, the clone ignored.
        let swapped = set(&[("neo/durian-hello.zip", "durian-hello.zip"), ("neo/durian-helloc.zip", "durian-helloc.zip")]);
        let core = ffi::durian_create_files(&swapped).unwrap();
        assert_eq!(ffi::durian_game_id(core), "durianhello");
        ffi::Durian::destroy(core);
    }
}

/// What the library indexes per zip: the set it holds and the parent it needs, by contents.
#[test]
fn parent_set_and_set_name() {
    assert_eq!(ffi::durian_parent_set(&set(&[("neo/durian-helloc.zip", "x.zip")])), "durianhello");
    assert_eq!(ffi::durian_parent_set(&set(&[("neo/durian-hello.zip", "x.zip")])), "");
    assert_eq!(ffi::durian_set_name(&set(&[("neo/durian-hello.zip", "Renamed 2.zip")])), "durianhello");
    assert_eq!(ffi::durian_set_name(&set(&[("neo/durian-helloc.zip", "c.zip")])), "durianhelloc");
    assert_eq!(ffi::durian_set_name(&set(&[("neo/durian-hello.neo", "durian-hello.neo")])), "");
}

/// The power-on settings and the calendar take their values; bad ones are FB_ERR_ARG.
#[test]
fn machine_cab_and_rtc() {
    let s = set(&[("neo/durian-hello.zip", "durian-hello.zip")]);
    unsafe {
        let core = ffi::durian_create_files(&s).unwrap();
        let c = core.cast();
        assert_eq!(durian_ffi::fb_durian_set_machine(c, 1, 0), durian_ffi::FbStatus::Ok);
        assert_eq!(durian_ffi::fb_durian_set_machine(c, 2, 0), durian_ffi::FbStatus::ErrArg);
        let cab = durian_ffi::FbDurianCab { free_play: 1, coins: [1, 1], credits: [1, 2], demo_sound: 1 };
        assert_eq!(durian_ffi::fb_durian_set_cab(c, &cab), durian_ffi::FbStatus::Ok);
        let bad = durian_ffi::FbDurianCab { coins: [0, 1], ..cab };
        assert_eq!(durian_ffi::fb_durian_set_cab(c, &bad), durian_ffi::FbStatus::ErrArg);
        durian_ffi::fb_durian_set_rtc(c, 1_760_000_000);
        assert_eq!(ffi::Durian::run_frame(core), ffi::OK);
        ffi::Durian::destroy(core);
    }
}

#[test]
fn garbage_is_refused() {
    unsafe {
        assert_eq!(ffi::Durian::create(&[0; 4096], &[]), Err(ffi::ERR_ROM));
        let zeros = std::env::temp_dir().join(format!("fbandroid-durian-{}.zip", std::process::id()));
        std::fs::write(&zeros, [0u8; 4096]).unwrap();
        let s = DiscSet::open_paths(&[zeros.clone()]).unwrap();
        assert_eq!(ffi::durian_create_files(&s), Err(ffi::ERR_ROM));
        drop(s);
        let _ = std::fs::remove_file(zeros);
    }
}
