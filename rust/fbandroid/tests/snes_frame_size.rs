//! CORE-ABI v1.1 variable frame size, through fbandroid's re-export of snes-ffi.
//!
//! A tiny LoROM built here (no ROM file to licence) turns the display on, then switches to BG
//! mode 5 (hi-res), then interlace, then back to mode 0. The app relies on what this checks:
//! `fb_snes_frame_size` follows the picture, the pixels are packed at that width, and the
//! framebuffer pointer never moves (the buffer is allocated once at 512x478).

use fbandroid::snes_ffi as s;
use std::ptr::null;

/// Frames between register writes; well past the one frame the PPU needs to show a change.
const STAGE: u8 = 10;

/// `LDX #n`, then n times: wait for vblank to start, then to end (HVBJOY $4212 bit 7).
fn wait_frames(code: &mut Vec<u8>, n: u8) {
    code.extend_from_slice(&[
        0xA2, n, //          LDX #n
        0xAD, 0x12, 0x42, // loop: LDA $4212
        0x10, 0xFB, //       BPL loop      (not in vblank yet)
        0xAD, 0x12, 0x42, // LDA $4212
        0x30, 0xFB, //       BMI -5        (still in vblank)
        0xCA, //             DEX
        0xD0, 0xF3, //       BNE loop
    ]);
}

/// `LDA #value; STA $21xx` (8-bit accumulator, as after reset).
fn write_ppu(code: &mut Vec<u8>, reg: u8, value: u8) {
    code.extend_from_slice(&[0xA9, value, 0x8D, reg, 0x21]);
}

/// A 32 KB LoROM whose header Mulberry's detection accepts (map mode $20, a valid checksum
/// pair, reset at $8000 starting with SEI).
fn frame_size_rom() -> Vec<u8> {
    let mut code = vec![0x78]; // SEI
    write_ppu(&mut code, 0x00, 0x0F); // INIDISP: display on, full brightness
    wait_frames(&mut code, STAGE);
    write_ppu(&mut code, 0x05, 0x05); // BGMODE 5: hi-res, 512 wide
    wait_frames(&mut code, STAGE);
    write_ppu(&mut code, 0x33, 0x01); // SETINI: interlace, 448 lines
    wait_frames(&mut code, STAGE);
    write_ppu(&mut code, 0x05, 0x00); // BGMODE 0: back to 256 wide, still interlaced
    code.extend_from_slice(&[0x80, 0xFE]); // BRA * (forever)

    let mut rom = vec![0u8; 0x8000];
    rom[..code.len()].copy_from_slice(&code);
    rom[0x7FC0..0x7FD5].copy_from_slice(b"FBCORE FRAME SIZE    ");
    rom[0x7FD5] = 0x20; // LoROM, SlowROM
    rom[0x7FD6] = 0x00; // ROM only
    rom[0x7FD7] = 0x05; // 32 KB
    rom[0x7FD9] = 0x01; // North America (NTSC)
    rom[0x7FFC..0x7FFE].copy_from_slice(&0x8000u16.to_le_bytes()); // emulation-mode RESET
    // Checksum over the whole ROM with complement/checksum = FFFF/0000, then fill both in
    // (their four bytes sum to 0x1FE either way, so the sum is unchanged).
    rom[0x7FDC..0x7FE0].copy_from_slice(&[0xFF, 0xFF, 0x00, 0x00]);
    let sum = rom.iter().fold(0u16, |a, &b| a.wrapping_add(b as u16));
    rom[0x7FDC..0x7FDE].copy_from_slice(&(!sum).to_le_bytes());
    rom[0x7FDE..0x7FE0].copy_from_slice(&sum.to_le_bytes());
    rom
}

#[test]
fn frame_size_follows_hires_and_interlace() {
    let rom = frame_size_rom();
    unsafe {
        let mut st = s::FbStatus::ErrPanic;
        let core = s::fb_snes_create(rom.as_ptr(), rom.len(), null(), 0, &mut st);
        assert!(!core.is_null(), "{st:?}");

        let d = s::fb_snes_display(core);
        assert_eq!((d.base_width, d.base_height), (256, 224));
        assert_eq!((d.max_width, d.max_height), (512, 478));
        assert_eq!((d.tv_par_num, d.tv_par_den), (8, 7));
        assert_eq!(d.flags, s::FbDisplayFlags::DisplayVariableSize as u32);
        let info = s::fb_snes_info(core);
        assert_eq!((info.width, info.height), (256, 224));

        let buffer = s::fb_snes_framebuffer(core);
        let mut sizes: Vec<(u32, u32)> = vec![];
        for _ in 0..5 * STAGE as usize {
            assert_eq!(s::fb_snes_run_frame(core), s::FbStatus::Ok);
            assert_eq!(
                s::fb_snes_framebuffer(core),
                buffer,
                "the framebuffer pointer is stable"
            );
            let (mut w, mut h) = (0, 0);
            s::fb_snes_frame_size(core, &mut w, &mut h);
            assert!(w <= d.max_width && h <= d.max_height, "{w}x{h}");
            // Packed at the frame width: every pixel of the w x h frame is opaque.
            let px = std::slice::from_raw_parts(buffer, (w * h * 4) as usize);
            assert!(px.chunks(4).all(|p| p[3] == 255), "{w}x{h} is packed RGBA");
            if sizes.last() != Some(&(w, h)) {
                sizes.push((w, h));
            }
        }
        s::fb_snes_destroy(core);
        assert_eq!(sizes, [(256, 224), (512, 224), (512, 448), (256, 448)]);
    }
}
