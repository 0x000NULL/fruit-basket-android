//! Golden framebuffer hashes through fbandroid's re-exports, for the free ROMs in `test-roms/`.
//! The hashes are the iOS values (fruit-basket-ios `rust/fbcore/tests/golden.rs` and
//! `CoreTests.swift`); the instrumented test checks them again on the emulator, so a mismatch
//! between host and device points at the platform, not the core.

use fbandroid::{gba_ffi, nes_ffi, olive_ffi, pear_ffi, snes_ffi};
use std::path::PathBuf;
use std::ptr::null;

/// A golden ROM. They live in `fruit-basket-ios/test-roms` and are never copied into this repo:
/// `FB_TEST_ROMS` points at that folder, and it defaults to the sibling checkout.
fn test_rom(rel: &str) -> PathBuf {
    std::env::var_os("FB_TEST_ROMS")
        .map(PathBuf::from)
        .unwrap_or_else(|| {
            PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../../ios/test-roms")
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
        check::<ffi::Pear>("nds/pear-hello.nds", NDS_HELLO_FRAMES, NDS_HELLO_HASH);
        // Coconut's golden (tests/coconut.rs has the rest).
        check::<ffi::Coconut>("a26/coconut-hello.a26", 60, 0xcabe_7fa3_0721_95f8);
        // Kiwi's golden (tests/kiwi.rs has the rest).
        check::<ffi::Kiwi>("pce/kiwi-hello.pce", 60, 0xd43d_374f_f677_d59d);
        // Cherry's golden (tests/cherry.rs has the rest).
        check::<ffi::Cherry>("sms/cherry-hello.sms", 60, 0x8617_a352_0516_c09d);
        // Durian's .neo golden (tests/durian.rs has the sets).
        check::<ffi::Durian>("neo/durian-hello.neo", 60, 0xfef1_1178_55f6_38ce);
        // Plum's golden (tests/plum.rs has the rest).
        check::<ffi::Plum>("md/plum-hello.md", 60, 0x01aa_248b_2266_abdd);
        // Kumquat's golden (tests/kumquat.rs has its game_id, the stick and the images).
        check::<ffi::Kumquat>("psp/kumquat-hello.pbp", 60, 0x4ffb_41d1_7f97_02b5);
        // Starfruit's golden, 320 x 237 (tests/starfruit.rs has its game_id, paks and saves).
        check::<ffi::Starfruit>("n64/starfruit-hello.z64", 60, 0xd48b_2152_7211_f159);
        assert_eq!(ffi::Gba::create(&[0; 4096], &[]), Err(ffi::ERR_ROM));
        assert!(ffi::Gba::create(&[], &[]).is_err());
        // pear v0.2.0 checks the header: an all-zero image is not a DS game.
        assert_eq!(ffi::Pear::create(&[0; 4096], &[]), Err(ffi::ERR_ROM));
        // So does Coconut: the reset vector $0000 points outside the cartridge.
        assert_eq!(ffi::Coconut::create(&[0; 4096], &[]), Err(ffi::ERR_ROM));
    }
}

// Pear (Nintendo DS, CORE-ABI v1.2): Pear's own MIT hello.nds, as pear-hello.nds (fetched from
// the pear v0.2.0 release in CI). The hash is pear's golden over the whole stacked 256x384 frame;
// the ROM counts frames on the top screen, so the frame count is part of the golden.
pub const NDS_HELLO_FRAMES: usize = 60;
pub const NDS_HELLO_HASH: u64 = 0xc3f6_e200_6a48_abcd;

#[test]
fn nds_hello_framebuffer_hash() {
    let rom = std::fs::read(test_rom("nds/pear-hello.nds")).unwrap();
    unsafe {
        let mut st = pear_ffi::FbStatus::ErrPanic;
        let core = pear_ffi::fb_pear_create(rom.as_ptr(), rom.len(), null(), 0, &mut st);
        assert!(!core.is_null(), "{st:?}");

        // CORE-ABI facts for the DS: one stacked frame, fixed size, square pixels.
        let i = pear_ffi::fb_pear_info(core);
        assert_eq!(
            (
                i.width,
                i.height,
                i.fps_num,
                i.fps_den,
                i.sample_rate,
                i.ports
            ),
            (256, 384, 16_756_991, 280_095, 48_000, 1)
        );
        let d = pear_ffi::fb_pear_display(core);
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
            (256, 384, 256, 384, 1, 1, 0)
        );
        // v1.2: two screens, top then bottom; the bottom one takes touches.
        let s = pear_ffi::fb_pear_screens(core);
        assert_eq!(s.count, 2);
        let rect = |r: pear_ffi::FbScreenRect| (r.x, r.y, r.w, r.h, r.touch);
        assert_eq!(rect(s.screen[0]), (0, 0, 256, 192, 0));
        assert_eq!(rect(s.screen[1]), (0, 192, 256, 192, 1));
        assert_eq!(rect(s.screen[2]), (0, 0, 0, 0, 0));
        // A DS header doesn't give the save size: 0 until the game touches the chip.
        assert_eq!(pear_ffi::fb_pear_sram_size(core), 0);

        for _ in 0..NDS_HELLO_FRAMES {
            assert_eq!(pear_ffi::fb_pear_run_frame(core), pear_ffi::FbStatus::Ok);
        }
        let (mut w, mut h) = (0u32, 0u32);
        pear_ffi::fb_pear_frame_size(core, &mut w, &mut h);
        assert_eq!((w, h), (256, 384));
        let px =
            std::slice::from_raw_parts(pear_ffi::fb_pear_framebuffer(core), (w * h * 4) as usize);
        let hash = fnv1a64(px);
        let top = fnv1a64(&px[..px.len() / 2]);
        let bottom = fnv1a64(&px[px.len() / 2..]);
        pear_ffi::fb_pear_destroy(core);
        eprintln!(
            "pear-hello.nds after {NDS_HELLO_FRAMES} frames: {hash:#018x} (top {top:#018x}, bottom {bottom:#018x})"
        );
        assert_ne!(top, bottom, "each screen has its own console");
        assert_eq!(hash, NDS_HELLO_HASH, "got {hash:#018x}");
    }
}

/// v1.2 save restore (rule b): before the first frame a standard size fixes the chip, so the
/// app restores without waiting for `sram_size`; any other length is refused and leaves the chip
/// unsized.
#[test]
fn nds_save_restores_before_the_size_is_known() {
    let rom = std::fs::read(test_rom("nds/pear-hello.nds")).unwrap();
    unsafe {
        let mut st = pear_ffi::FbStatus::ErrPanic;
        let core = pear_ffi::fb_pear_create(rom.as_ptr(), rom.len(), null(), 0, &mut st);
        assert!(!core.is_null(), "{st:?}");
        let odd = vec![0x5au8; 8192 + 122];
        assert_eq!(
            pear_ffi::fb_pear_sram_write(core, odd.as_ptr(), odd.len()),
            pear_ffi::FbStatus::ErrArg
        );
        assert_eq!(pear_ffi::fb_pear_sram_size(core), 0);
        let save: Vec<u8> = (0..8192u32).map(|i| (i * 7) as u8).collect();
        assert_eq!(
            pear_ffi::fb_pear_sram_write(core, save.as_ptr(), save.len()),
            pear_ffi::FbStatus::Ok
        );
        assert_eq!(pear_ffi::fb_pear_sram_size(core), save.len());
        let mut back = vec![0u8; save.len()];
        assert_eq!(
            pear_ffi::fb_pear_sram_read(core, back.as_mut_ptr(), back.len()),
            save.len()
        );
        assert_eq!(back, save);
        pear_ffi::fb_pear_destroy(core);
    }
}

/// The v1.2 calls through `fbandroid::ffi::FfiV12`, the trait the JNI glue calls: the flattened
/// screens, and the lid (rule e: a black frame while shut, the picture back once open).
#[test]
fn nds_v1_2_through_the_ffi_trait() {
    use fbandroid::ffi::{self, Ffi, FfiV12};

    let rom = std::fs::read(test_rom("nds/pear-hello.nds")).unwrap();
    unsafe {
        let core = ffi::Pear::create(&rom, &[]).unwrap();
        let s = ffi::Pear::screens(core);
        assert_eq!(s[0], 2);
        assert_eq!(&s[1..6], &[0, 0, 256, 192, 0]);
        assert_eq!(&s[6..11], &[0, 192, 256, 192, 1]);
        assert!(s[11..].iter().all(|&v| v == 0));
        assert_eq!(ffi::Pear::screens(std::ptr::null_mut())[0], 0);

        for _ in 0..NDS_HELLO_FRAMES {
            ffi::Pear::run_frame(core);
        }
        ffi::Pear::set_touch(core, true, 100, 50);
        ffi::Pear::set_touch(core, false, 0, 0);
        ffi::Pear::set_lid(core, true);
        for _ in 0..10 {
            assert_eq!(ffi::Pear::run_frame(core), ffi::OK);
        }
        assert!(
            ffi::Pear::frame(core)
                .chunks(4)
                .all(|p| p == [0, 0, 0, 255]),
            "lid shut: black frame"
        );
        ffi::Pear::set_lid(core, false);
        for _ in 0..30 {
            ffi::Pear::run_frame(core);
        }
        assert!(
            ffi::Pear::frame(core)
                .chunks(4)
                .any(|p| p != [0, 0, 0, 255]),
            "lid open: the picture is back"
        );
        ffi::Pear::destroy(core);
    }
}
