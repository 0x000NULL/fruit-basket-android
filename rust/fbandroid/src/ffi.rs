//! One Rust trait over the thirteen `fb_<x>_*` function sets (plus [`FfiV12`] for the v1.2 core,
//! [`FfiAxes`] for the v1.3 cores with sticks or paddles, [`FfiPads`] for those with v1.3's pads,
//! rumble and memory cards, and [`FfiV13`] for the disc one), so the JNI glue (`bridge.rs`) is
//! written once. Each impl maps the trait 1:1 onto its crate's CORE-ABI functions; nothing is
//! added or reinterpreted here. The crates' own `FbStatus` / `FbInfo` / `FbDisplay` types are
//! flattened to `u32`s, which `lib.rs` const-asserts are identical across the crates.

use std::ffi::{CStr, c_void};

use crate::disc::{DiscSet, read_trampoline};
use std::ptr;

/// An `FbStatus` as its `u32` value (`FB_OK` = 0).
pub type Status = u32;
pub const OK: Status = 0;
pub const ERR_ARG: Status = 1;
pub const ERR_ROM: Status = 2;
pub const ERR_STATE: Status = 4;
pub const ERR_SAVE: Status = 5;

/// An opaque core handle (`FbCore*`), as the app holds it.
pub type Handle = *mut c_void;

/// `ptr` for a non-empty slice, NULL for an empty one: the cores reject NULL with
/// `FB_ERR_ARG` rather than reading a dangling pointer (the same as Swift's `withBytes`).
fn ptr_or_null<T>(s: &[T]) -> *const T {
    if s.is_empty() { ptr::null() } else { s.as_ptr() }
}

/// CORE-ABI v1.0, plus the v1.1 calls every core can answer (`display` and `frame_size` fall
/// back to the fixed `info` size on v1.0 cores, as `FruitCore`'s defaults do on iOS).
///
/// # Safety
/// Every `unsafe fn` takes a handle from `create` that has not been destroyed (or NULL, which
/// every CORE-ABI function tolerates), used from one thread at a time.
pub trait Ffi {
    fn abi_version() -> u32;
    /// 0 for a v1.0 core (no `fb_<x>_abi_minor`).
    fn abi_minor() -> u32;
    unsafe fn create(rom: &[u8], bios: &[u8]) -> Result<Handle, Status>;
    unsafe fn destroy(core: Handle);
    /// `FbInfo`: width, height, fps_num, fps_den, sample_rate, ports.
    unsafe fn info(core: Handle) -> [u32; 6];
    /// `FbDisplay`: base_width, base_height, max_width, max_height, tv_par_num, tv_par_den,
    /// flags.
    unsafe fn display(core: Handle) -> [u32; 7] {
        let i = unsafe { Self::info(core) };
        [i[0], i[1], i[0], i[1], 1, 1, 0]
    }
    unsafe fn frame_size(core: Handle) -> (u32, u32) {
        let i = unsafe { Self::info(core) };
        (i[0], i[1])
    }
    unsafe fn reset(core: Handle) -> Status;
    unsafe fn run_frame(core: Handle) -> Status;
    unsafe fn framebuffer(core: Handle) -> *const u8;
    /// Interleaved stereo into `out`; returns frames written (at most `out.len() / 2`).
    unsafe fn audio_read(core: Handle, out: &mut [i16]) -> usize;
    unsafe fn set_input(core: Handle, port: u32, mask: u32);
    unsafe fn sram_size(core: Handle) -> usize;
    unsafe fn sram_read(core: Handle, out: &mut [u8]) -> usize;
    unsafe fn sram_write(core: Handle, data: &[u8]) -> Status;
    unsafe fn sram_dirty(core: Handle) -> bool;
    /// The core's state buffer, copied out and freed with `buffer_free`.
    unsafe fn state_save(core: Handle) -> Result<Vec<u8>, Status>;
    unsafe fn state_load(core: Handle, data: &[u8]) -> Status;

    /// The current frame: `frame_size` pixels, RGBA8888, packed. Empty for a NULL core.
    unsafe fn frame(core: Handle) -> &'static [u8] {
        let (w, h) = unsafe { Self::frame_size(core) };
        let p = unsafe { Self::framebuffer(core) };
        if p.is_null() || w == 0 || h == 0 {
            return &[];
        }
        // Valid until the next run_frame / load_state / reset / destroy (CORE-ABI); callers copy
        // it out before any of those.
        unsafe { std::slice::from_raw_parts(p, (w * h * 4) as usize) }
    }
}

/// The trait impl for one crate. Every CORE-ABI function is named explicitly, so a grep for
/// `fb_gba_run_frame` lands here.
macro_rules! impl_ffi {
    (
        $ty:ident, $krate:ident, minor: $minor:expr,
        abi_version: $abi_version:ident,
        create: $create:ident, destroy: $destroy:ident, info: $info:ident,
        reset: $reset:ident, run_frame: $run_frame:ident, framebuffer: $framebuffer:ident,
        audio_read: $audio_read:ident, set_input: $set_input:ident,
        sram_size: $sram_size:ident, sram_read: $sram_read:ident, sram_write: $sram_write:ident,
        sram_dirty: $sram_dirty:ident,
        state_save: $state_save:ident, state_load: $state_load:ident,
        buffer_free: $buffer_free:ident
        $(, v1_1 { display: $display:ident, frame_size: $frame_size:ident })?
        $(, v1_2 { screens: $screens:ident, set_touch: $set_touch:ident, set_lid: $set_lid:ident })?
        $(, axes { set_axes: $set_axes:ident })?
        $(, pads {
            set_pad: $set_pad:ident, pad_analog: $pad_analog:ident,
            rumble: $rumble:ident,
            card_size: $card_size:ident, card_read: $card_read:ident, card_write: $card_write:ident,
            card_dirty: $card_dirty:ident, card_insert: $card_insert:ident
        })?
        $(, v1_3 { create_disc: $create_disc:ident, set_disc: $set_disc:ident, disc_id: $disc_id:ident })?
    ) => {
        $(
            impl_pads!(
                $ty, $krate,
                set_pad: $set_pad, pad_analog: $pad_analog, rumble: $rumble,
                card_size: $card_size, card_read: $card_read, card_write: $card_write,
                card_dirty: $card_dirty, card_insert: $card_insert
            );
        )?

        pub struct $ty;

        #[allow(unused_unsafe)] // some crates declare these `unsafe extern`, some not
        impl Ffi for $ty {
            fn abi_version() -> u32 {
                $krate::$abi_version()
            }
            fn abi_minor() -> u32 {
                $minor
            }
            unsafe fn create(rom: &[u8], bios: &[u8]) -> Result<Handle, Status> {
                let mut st = $krate::FbStatus::ErrPanic;
                let core = unsafe {
                    $krate::$create(ptr_or_null(rom), rom.len(), ptr_or_null(bios), bios.len(), &mut st)
                };
                if core.is_null() {
                    // A NULL core with FB_OK would be a core bug; report it as a bad ROM, as
                    // Swift does.
                    Err(match st as Status { OK => ERR_ROM, s => s })
                } else {
                    Ok(core.cast())
                }
            }
            unsafe fn destroy(core: Handle) {
                unsafe { $krate::$destroy(core.cast()) }
            }
            unsafe fn info(core: Handle) -> [u32; 6] {
                let i = unsafe { $krate::$info(core.cast()) };
                [i.width, i.height, i.fps_num, i.fps_den, i.sample_rate, i.ports]
            }
            $(
                unsafe fn display(core: Handle) -> [u32; 7] {
                    let d = unsafe { $krate::$display(core.cast()) };
                    [
                        d.base_width, d.base_height, d.max_width, d.max_height,
                        d.tv_par_num, d.tv_par_den, d.flags,
                    ]
                }
                unsafe fn frame_size(core: Handle) -> (u32, u32) {
                    let (mut w, mut h) = (0, 0);
                    unsafe { $krate::$frame_size(core.cast(), &mut w, &mut h) };
                    (w, h)
                }
            )?
            unsafe fn reset(core: Handle) -> Status {
                unsafe { $krate::$reset(core.cast()) as Status }
            }
            unsafe fn run_frame(core: Handle) -> Status {
                unsafe { $krate::$run_frame(core.cast()) as Status }
            }
            unsafe fn framebuffer(core: Handle) -> *const u8 {
                unsafe { $krate::$framebuffer(core.cast()) }
            }
            unsafe fn audio_read(core: Handle, out: &mut [i16]) -> usize {
                unsafe { $krate::$audio_read(core.cast(), out.as_mut_ptr(), out.len() / 2) }
            }
            unsafe fn set_input(core: Handle, port: u32, mask: u32) {
                unsafe { $krate::$set_input(core.cast(), port, mask) }
            }
            unsafe fn sram_size(core: Handle) -> usize {
                unsafe { $krate::$sram_size(core.cast()) }
            }
            unsafe fn sram_read(core: Handle, out: &mut [u8]) -> usize {
                unsafe { $krate::$sram_read(core.cast(), out.as_mut_ptr(), out.len()) }
            }
            unsafe fn sram_write(core: Handle, data: &[u8]) -> Status {
                unsafe { $krate::$sram_write(core.cast(), ptr_or_null(data), data.len()) as Status }
            }
            unsafe fn sram_dirty(core: Handle) -> bool {
                unsafe { $krate::$sram_dirty(core.cast()) }
            }
            unsafe fn state_save(core: Handle) -> Result<Vec<u8>, Status> {
                let (mut p, mut len) = (ptr::null_mut(), 0usize);
                let st = unsafe { $krate::$state_save(core.cast(), &mut p, &mut len) } as Status;
                if st != OK {
                    return Err(st);
                }
                if p.is_null() {
                    return Err(ERR_STATE);
                }
                let v = unsafe { std::slice::from_raw_parts(p, len) }.to_vec();
                unsafe { $krate::$buffer_free(p, len) };
                Ok(v)
            }
            unsafe fn state_load(core: Handle, data: &[u8]) -> Status {
                unsafe { $krate::$state_load(core.cast(), ptr_or_null(data), data.len()) as Status }
            }
        }

        $(
            #[allow(unused_unsafe)]
            impl FfiV12 for $ty {
                unsafe fn screens(core: Handle) -> [u32; 21] {
                    let s = unsafe { $krate::$screens(core.cast()) };
                    let mut out = [0u32; 21];
                    out[0] = s.count;
                    for (i, r) in s.screen.iter().enumerate() {
                        out[1 + i * 5..6 + i * 5].copy_from_slice(&[r.x, r.y, r.w, r.h, r.touch]);
                    }
                    out
                }
                unsafe fn set_touch(core: Handle, down: bool, x: i32, y: i32) {
                    unsafe { $krate::$set_touch(core.cast(), down, x, y) }
                }
                unsafe fn set_lid(core: Handle, closed: bool) {
                    unsafe { $krate::$set_lid(core.cast(), closed) }
                }
            }
        )?

        $(
            #[allow(unused_unsafe)]
            impl FfiAxes for $ty {
                unsafe fn set_axes(core: Handle, port: u32, axes: &[i16]) {
                    unsafe { $krate::$set_axes(core.cast(), port, ptr_or_null(axes), axes.len() as u32) }
                }
            }
        )?

        $(
            #[allow(unused_unsafe)]
            impl FfiV13 for $ty {
                unsafe fn create_disc(disc: &DiscSet) -> Result<Handle, Status> {
                    let files: Vec<$krate::FbFile> = disc
                        .entries()
                        .map(|(name, size, ctx)| $krate::FbFile { name, size, ctx, read: Some(read_trampoline) })
                        .collect();
                    let mut st = $krate::FbStatus::ErrPanic;
                    let core = unsafe { $krate::$create_disc(ptr_or_null(&files), files.len(), &mut st) };
                    if core.is_null() {
                        Err(match st as Status { OK => ERR_ROM, s => s })
                    } else {
                        Ok(core.cast())
                    }
                }
                unsafe fn set_disc(core: Handle, disc: Option<&DiscSet>) -> Status {
                    let files: Vec<$krate::FbFile> = disc
                        .into_iter()
                        .flat_map(|d| d.entries())
                        .map(|(name, size, ctx)| $krate::FbFile { name, size, ctx, read: Some(read_trampoline) })
                        .collect();
                    unsafe { $krate::$set_disc(core.cast(), ptr_or_null(&files), files.len()) as Status }
                }
                unsafe fn disc_id(core: Handle) -> String {
                    let n = unsafe { $krate::$disc_id(core.cast(), ptr::null_mut(), 0) };
                    if n == 0 {
                        return String::new();
                    }
                    let mut buf = vec![0u8; n + 1];
                    let n = unsafe { $krate::$disc_id(core.cast(), buf.as_mut_ptr().cast(), buf.len()) };
                    buf.truncate(n.min(buf.len() - 1));
                    String::from_utf8_lossy(&buf).into_owned()
                }
            }
        )?
    };
}

/// The `pads { .. }` half of [`impl_ffi!`]'s v1.3 (a separate macro arm would need the type's
/// whole call list again).
macro_rules! impl_pads {
    (
        $ty:ident, $krate:ident,
        set_pad: $set_pad:ident, pad_analog: $pad_analog:ident,
        rumble: $rumble:ident,
        card_size: $card_size:ident, card_read: $card_read:ident, card_write: $card_write:ident,
        card_dirty: $card_dirty:ident, card_insert: $card_insert:ident
    ) => {
            #[allow(unused_unsafe)]
            impl FfiPads for $ty {
                unsafe fn set_pad(core: Handle, port: u32, kind: u32) {
                    unsafe { $krate::$set_pad(core.cast(), port, kind) }
                }
                unsafe fn pad_analog(core: Handle, port: u32) -> bool {
                    unsafe { $krate::$pad_analog(core.cast(), port) }
                }
                unsafe fn rumble(core: Handle, port: u32) -> [u8; 2] {
                    let mut out = [0u8; 2];
                    unsafe { $krate::$rumble(core.cast(), port, out.as_mut_ptr()) };
                    out
                }
                unsafe fn card_size(core: Handle, slot: u32) -> usize {
                    unsafe { $krate::$card_size(core.cast(), slot) }
                }
                unsafe fn card_read(core: Handle, slot: u32) -> Vec<u8> {
                    let size = unsafe { $krate::$card_size(core.cast(), slot) };
                    let mut v = vec![0u8; size];
                    let n = unsafe { $krate::$card_read(core.cast(), slot, v.as_mut_ptr(), v.len()) };
                    v.truncate(n.min(size));
                    v
                }
                unsafe fn card_write(core: Handle, slot: u32, data: &[u8]) -> Status {
                    unsafe { $krate::$card_write(core.cast(), slot, ptr_or_null(data), data.len()) as Status }
                }
                unsafe fn card_dirty(core: Handle, slot: u32) -> bool {
                    unsafe { $krate::$card_dirty(core.cast(), slot) }
                }
                unsafe fn card_insert(core: Handle, slot: u32, inserted: bool) {
                    unsafe { $krate::$card_insert(core.cast(), slot, inserted) }
                }
            }
    };
}

/// CORE-ABI v1.3's `set_axes`, which a core can export without the rest of v1.3 (Coconut's
/// paddles; Fig's sticks).
///
/// # Safety
/// As for [`Ffi`].
pub trait FfiAxes: Ffi {
    /// left X, left Y, right X, right Y; -32768..32767, Y positive down.
    unsafe fn set_axes(core: Handle, port: u32, axes: &[i16]);
}

/// CORE-ABI v1.3 (Fig): discs read through callbacks, on top of [`FfiPads`].
///
/// # Safety
/// As for [`Ffi`]. A [`DiscSet`] handed to `create_disc` / `set_disc` must outlive its use by the
/// core (v1.3 §4): until `destroy`, until a later `set_disc` that replaces it returns `OK`, and
/// not at all after the call that was given it fails.
pub trait FfiV13: FfiPads {
    /// `fb_<x>_create_disc`: boots the disc. On `Err` the core kept nothing of `disc`.
    unsafe fn create_disc(disc: &DiscSet) -> Result<Handle, Status>;
    /// `fb_<x>_set_disc`; `None` opens the lid and leaves the drive empty.
    unsafe fn set_disc(core: Handle, disc: Option<&DiscSet>) -> Status;
    /// The boot file's name ("SCUS_941.63"), "" for none.
    unsafe fn disc_id(core: Handle) -> String;
}

/// CORE-ABI v1.3's pads, rumble and memory-card slots, which a cartridge core can carry without
/// discs (Fig's memory cards; Starfruit's Controller Paks, slot = port).
///
/// # Safety
/// As for [`Ffi`].
pub trait FfiPads: FfiAxes {
    /// `FbPadKind` as u32: 0 none, 1 digital, 2 DualShock.
    unsafe fn set_pad(core: Handle, port: u32, kind: u32);
    unsafe fn pad_analog(core: Handle, port: u32) -> bool;
    /// The small motor (0 or 255) and the large one (0-255) after the last frame.
    unsafe fn rumble(core: Handle, port: u32) -> [u8; 2];
    unsafe fn card_size(core: Handle, slot: u32) -> usize;
    /// The whole card (empty when none is inserted, on Fig; Starfruit's Controller Paks read
    /// whether or not they are plugged in); clears its dirty flag.
    unsafe fn card_read(core: Handle, slot: u32) -> Vec<u8>;
    unsafe fn card_write(core: Handle, slot: u32, data: &[u8]) -> Status;
    unsafe fn card_dirty(core: Handle, slot: u32) -> bool;
    unsafe fn card_insert(core: Handle, slot: u32, inserted: bool);
}

/// CORE-ABI v1.2: multi-screen frames, a touch screen and a lid (Pear).
///
/// # Safety
/// As for [`Ffi`].
pub trait FfiV12: Ffi {
    /// `FbScreens` flattened: `count`, then four `FbScreenRect`s of x, y, w, h, touch. Unused
    /// entries are zero.
    unsafe fn screens(core: Handle) -> [u32; 21];
    /// The stylus, in the touch screen's own pixels; `down = false` lifts it.
    unsafe fn set_touch(core: Handle, down: bool, x: i32, y: i32);
    unsafe fn set_lid(core: Handle, closed: bool);
}

impl_ffi!(
    Gba, gba_ffi, minor: 0,
    abi_version: fb_gba_abi_version,
    create: fb_gba_create, destroy: fb_gba_destroy, info: fb_gba_info,
    reset: fb_gba_reset, run_frame: fb_gba_run_frame, framebuffer: fb_gba_framebuffer,
    audio_read: fb_gba_audio_read, set_input: fb_gba_set_input,
    sram_size: fb_gba_sram_size, sram_read: fb_gba_sram_read, sram_write: fb_gba_sram_write,
    sram_dirty: fb_gba_sram_dirty,
    state_save: fb_gba_state_save, state_load: fb_gba_state_load,
    buffer_free: fb_gba_buffer_free
);

impl_ffi!(
    Nes, nes_ffi, minor: 0,
    abi_version: fb_nes_abi_version,
    create: fb_nes_create, destroy: fb_nes_destroy, info: fb_nes_info,
    reset: fb_nes_reset, run_frame: fb_nes_run_frame, framebuffer: fb_nes_framebuffer,
    audio_read: fb_nes_audio_read, set_input: fb_nes_set_input,
    sram_size: fb_nes_sram_size, sram_read: fb_nes_sram_read, sram_write: fb_nes_sram_write,
    sram_dirty: fb_nes_sram_dirty,
    state_save: fb_nes_state_save, state_load: fb_nes_state_load,
    buffer_free: fb_nes_buffer_free
);

impl_ffi!(
    Gb, olive_ffi, minor: olive_ffi::fb_gb_abi_minor(),
    abi_version: fb_gb_abi_version,
    create: fb_gb_create, destroy: fb_gb_destroy, info: fb_gb_info,
    reset: fb_gb_reset, run_frame: fb_gb_run_frame, framebuffer: fb_gb_framebuffer,
    audio_read: fb_gb_audio_read, set_input: fb_gb_set_input,
    sram_size: fb_gb_sram_size, sram_read: fb_gb_sram_read, sram_write: fb_gb_sram_write,
    sram_dirty: fb_gb_sram_dirty,
    state_save: fb_gb_state_save, state_load: fb_gb_state_load,
    buffer_free: fb_gb_buffer_free,
    v1_1 { display: fb_gb_display, frame_size: fb_gb_frame_size }
);

impl_ffi!(
    Snes, snes_ffi, minor: snes_ffi::fb_snes_abi_minor(),
    abi_version: fb_snes_abi_version,
    create: fb_snes_create, destroy: fb_snes_destroy, info: fb_snes_info,
    reset: fb_snes_reset, run_frame: fb_snes_run_frame, framebuffer: fb_snes_framebuffer,
    audio_read: fb_snes_audio_read, set_input: fb_snes_set_input,
    sram_size: fb_snes_sram_size, sram_read: fb_snes_sram_read, sram_write: fb_snes_sram_write,
    sram_dirty: fb_snes_sram_dirty,
    state_save: fb_snes_state_save, state_load: fb_snes_state_load,
    buffer_free: fb_snes_buffer_free,
    v1_1 { display: fb_snes_display, frame_size: fb_snes_frame_size }
);

impl_ffi!(
    Pear, pear_ffi, minor: pear_ffi::fb_pear_abi_minor(),
    abi_version: fb_pear_abi_version,
    create: fb_pear_create, destroy: fb_pear_destroy, info: fb_pear_info,
    reset: fb_pear_reset, run_frame: fb_pear_run_frame, framebuffer: fb_pear_framebuffer,
    audio_read: fb_pear_audio_read, set_input: fb_pear_set_input,
    sram_size: fb_pear_sram_size, sram_read: fb_pear_sram_read, sram_write: fb_pear_sram_write,
    sram_dirty: fb_pear_sram_dirty,
    state_save: fb_pear_state_save, state_load: fb_pear_state_load,
    buffer_free: fb_pear_buffer_free,
    v1_1 { display: fb_pear_display, frame_size: fb_pear_frame_size },
    v1_2 { screens: fb_pear_screens, set_touch: fb_pear_set_touch, set_lid: fb_pear_set_lid }
);

impl_ffi!(
    Fig, fig_ffi, minor: fig_ffi::fb_fig_abi_minor(),
    abi_version: fb_fig_abi_version,
    create: fb_fig_create, destroy: fb_fig_destroy, info: fb_fig_info,
    reset: fb_fig_reset, run_frame: fb_fig_run_frame, framebuffer: fb_fig_framebuffer,
    audio_read: fb_fig_audio_read, set_input: fb_fig_set_input,
    sram_size: fb_fig_sram_size, sram_read: fb_fig_sram_read, sram_write: fb_fig_sram_write,
    sram_dirty: fb_fig_sram_dirty,
    state_save: fb_fig_state_save, state_load: fb_fig_state_load,
    buffer_free: fb_fig_buffer_free,
    v1_1 { display: fb_fig_display, frame_size: fb_fig_frame_size },
    axes { set_axes: fb_fig_set_axes },
    pads {
        set_pad: fb_fig_set_pad, pad_analog: fb_fig_pad_analog,
        rumble: fb_fig_rumble,
        card_size: fb_fig_card_size, card_read: fb_fig_card_read, card_write: fb_fig_card_write,
        card_dirty: fb_fig_card_dirty, card_insert: fb_fig_card_insert
    },
    v1_3 { create_disc: fb_fig_create_disc, set_disc: fb_fig_set_disc, disc_id: fb_fig_disc_id }
);

impl_ffi!(
    Coconut, coconut_ffi, minor: coconut_ffi::fb_coconut_abi_minor(),
    abi_version: fb_coconut_abi_version,
    create: fb_coconut_create, destroy: fb_coconut_destroy, info: fb_coconut_info,
    reset: fb_coconut_reset, run_frame: fb_coconut_run_frame, framebuffer: fb_coconut_framebuffer,
    audio_read: fb_coconut_audio_read, set_input: fb_coconut_set_input,
    sram_size: fb_coconut_sram_size, sram_read: fb_coconut_sram_read, sram_write: fb_coconut_sram_write,
    sram_dirty: fb_coconut_sram_dirty,
    state_save: fb_coconut_state_save, state_load: fb_coconut_state_load,
    buffer_free: fb_coconut_buffer_free,
    v1_1 { display: fb_coconut_display, frame_size: fb_coconut_frame_size },
    axes { set_axes: fb_coconut_set_axes }
);

impl_ffi!(
    Kiwi, kiwi_ffi, minor: kiwi_ffi::fb_kiwi_abi_minor(),
    abi_version: fb_kiwi_abi_version,
    create: fb_kiwi_create, destroy: fb_kiwi_destroy, info: fb_kiwi_info,
    reset: fb_kiwi_reset, run_frame: fb_kiwi_run_frame, framebuffer: fb_kiwi_framebuffer,
    audio_read: fb_kiwi_audio_read, set_input: fb_kiwi_set_input,
    sram_size: fb_kiwi_sram_size, sram_read: fb_kiwi_sram_read, sram_write: fb_kiwi_sram_write,
    sram_dirty: fb_kiwi_sram_dirty,
    state_save: fb_kiwi_state_save, state_load: fb_kiwi_state_load,
    buffer_free: fb_kiwi_buffer_free,
    v1_1 { display: fb_kiwi_display, frame_size: fb_kiwi_frame_size }
);

impl_ffi!(
    Cherry, cherry_ffi, minor: cherry_ffi::fb_cherry_abi_minor(),
    abi_version: fb_cherry_abi_version,
    create: fb_cherry_create, destroy: fb_cherry_destroy, info: fb_cherry_info,
    reset: fb_cherry_reset, run_frame: fb_cherry_run_frame, framebuffer: fb_cherry_framebuffer,
    audio_read: fb_cherry_audio_read, set_input: fb_cherry_set_input,
    sram_size: fb_cherry_sram_size, sram_read: fb_cherry_sram_read, sram_write: fb_cherry_sram_write,
    sram_dirty: fb_cherry_sram_dirty,
    state_save: fb_cherry_state_save, state_load: fb_cherry_state_load,
    buffer_free: fb_cherry_buffer_free,
    v1_1 { display: fb_cherry_display, frame_size: fb_cherry_frame_size }
);

/// `fb_cherry_create_named`: the cart with its file name, whose extension picks the system
/// (`.gg` / `.sms`) and whose tags the region. An empty name is plain `create`.
///
/// # Safety
/// As for [`Ffi`].
pub unsafe fn cherry_create_named(rom: &[u8], file_name: &str) -> Result<Handle, Status> {
    if file_name.is_empty() {
        return unsafe { Cherry::create(rom, &[]) };
    }
    // An interior NUL can't be in a file name; cut there.
    let name = std::ffi::CString::new(file_name.split('\0').next().unwrap_or("")).unwrap_or_default();
    let mut st = cherry_ffi::FbStatus::ErrPanic;
    #[allow(unused_unsafe)]
    let core = unsafe { cherry_ffi::fb_cherry_create_named(ptr_or_null(rom), rom.len(), name.as_ptr(), &mut st) };
    if core.is_null() {
        Err(match st as Status { OK => ERR_ROM, s => s })
    } else {
        Ok(core.cast())
    }
}

impl_ffi!(
    Durian, durian_ffi, minor: durian_ffi::fb_durian_abi_minor(),
    abi_version: fb_durian_abi_version,
    create: fb_durian_create, destroy: fb_durian_destroy, info: fb_durian_info,
    reset: fb_durian_reset, run_frame: fb_durian_run_frame, framebuffer: fb_durian_framebuffer,
    audio_read: fb_durian_audio_read, set_input: fb_durian_set_input,
    sram_size: fb_durian_sram_size, sram_read: fb_durian_sram_read, sram_write: fb_durian_sram_write,
    sram_dirty: fb_durian_sram_dirty,
    state_save: fb_durian_state_save, state_load: fb_durian_state_load,
    buffer_free: fb_durian_buffer_free,
    v1_1 { display: fb_durian_display, frame_size: fb_durian_frame_size }
);

impl_ffi!(
    Plum, plum_ffi, minor: plum_ffi::fb_plum_abi_minor(),
    abi_version: fb_plum_abi_version,
    create: fb_plum_create, destroy: fb_plum_destroy, info: fb_plum_info,
    reset: fb_plum_reset, run_frame: fb_plum_run_frame, framebuffer: fb_plum_framebuffer,
    audio_read: fb_plum_audio_read, set_input: fb_plum_set_input,
    sram_size: fb_plum_sram_size, sram_read: fb_plum_sram_read, sram_write: fb_plum_sram_write,
    sram_dirty: fb_plum_sram_dirty,
    state_save: fb_plum_state_save, state_load: fb_plum_state_load,
    buffer_free: fb_plum_buffer_free,
    v1_1 { display: fb_plum_display, frame_size: fb_plum_frame_size }
);

/// Durian's `FbFile`s for a set, read through the same trampoline as Fig's discs.
fn durian_files(set: &DiscSet) -> Vec<durian_ffi::FbFile> {
    set.entries()
        .map(|(name, size, ctx)| durian_ffi::FbFile { name, size, ctx, read: Some(read_trampoline) })
        .collect()
}

/// A snprintf-style string call, as a Rust string (Durian's and Kumquat's).
fn durian_string(f: impl Fn(*mut std::ffi::c_char, usize) -> usize) -> String {
    let n = f(ptr::null_mut(), 0);
    if n == 0 {
        return String::new();
    }
    let mut buf = vec![0u8; n + 1];
    let n = f(buf.as_mut_ptr().cast(), buf.len());
    buf.truncate(n.min(buf.len() - 1));
    String::from_utf8_lossy(&buf).into_owned()
}

/// v1.4 `fb_durian_create_files`: files[0] is the game, the rest only parent candidates. Every
/// read happens inside the call and nothing is kept, so the set can be dropped as soon as it
/// returns, whatever the result.
///
/// # Safety
/// As for [`Ffi`].
pub unsafe fn durian_create_files(set: &DiscSet) -> Result<Handle, Status> {
    let files = durian_files(set);
    let mut st = durian_ffi::FbStatus::ErrPanic;
    #[allow(unused_unsafe)]
    let core = unsafe { durian_ffi::fb_durian_create_files(ptr_or_null(&files), files.len(), &mut st) };
    if core.is_null() {
        Err(match st as Status { OK => ERR_ROM, s => s })
    } else {
        Ok(core.cast())
    }
}

/// v1.4 `fb_durian_parent_set` on the set's first file: the parent set a zip needs, "" for none
/// (or not a zip).
pub fn durian_parent_set(set: &DiscSet) -> String {
    let files = durian_files(set);
    let Some(f) = files.first() else { return String::new() };
    #[allow(unused_unsafe)]
    durian_string(|out, cap| unsafe { durian_ffi::fb_durian_parent_set(f, out, cap) })
}

/// Durian's `fb_durian_set_name` on the set's first file: the canonical set the zip holds, ""
/// for an unknown, BIOS or refused one.
pub fn durian_set_name(set: &DiscSet) -> String {
    let files = durian_files(set);
    let Some(f) = files.first() else { return String::new() };
    #[allow(unused_unsafe)]
    durian_string(|out, cap| unsafe { durian_ffi::fb_durian_set_name(f, out, cap) })
}

/// v1.4 `fb_durian_title` ("" for a NULL core).
///
/// # Safety
/// As for [`Ffi`].
pub unsafe fn durian_title(core: Handle) -> String {
    #[allow(unused_unsafe)]
    durian_string(|out, cap| unsafe { durian_ffi::fb_durian_title(core.cast(), out, cap) })
}

/// v1.4 `fb_durian_game_id`: the canonical set name or `neo-<ngh>-<P hash>`.
///
/// # Safety
/// As for [`Ffi`].
pub unsafe fn durian_game_id(core: Handle) -> String {
    #[allow(unused_unsafe)]
    durian_string(|out, cap| unsafe { durian_ffi::fb_durian_game_id(core.cast(), out, cap) })
}

impl_ffi!(
    Kumquat, kumquat_ffi, minor: kumquat_ffi::fb_kumquat_abi_minor(),
    abi_version: fb_kumquat_abi_version,
    create: fb_kumquat_create, destroy: fb_kumquat_destroy, info: fb_kumquat_info,
    reset: fb_kumquat_reset, run_frame: fb_kumquat_run_frame, framebuffer: fb_kumquat_framebuffer,
    audio_read: fb_kumquat_audio_read, set_input: fb_kumquat_set_input,
    sram_size: fb_kumquat_sram_size, sram_read: fb_kumquat_sram_read, sram_write: fb_kumquat_sram_write,
    sram_dirty: fb_kumquat_sram_dirty,
    state_save: fb_kumquat_state_save, state_load: fb_kumquat_state_load,
    buffer_free: fb_kumquat_buffer_free,
    v1_1 { display: fb_kumquat_display, frame_size: fb_kumquat_frame_size },
    axes { set_axes: fb_kumquat_set_axes }
);

/// Kumquat's `FbFile`s for an image, read through the same trampoline as Fig's discs.
fn kumquat_files(set: &DiscSet) -> Vec<kumquat_ffi::FbFile> {
    set.entries()
        .map(|(name, size, ctx)| kumquat_ffi::FbFile { name, size, ctx, read: Some(read_trampoline) })
        .collect()
}

/// v1.6 `fb_kumquat_create_disc`: a UMD image (ISO, CSO or CHD) as `files[0]`. v1.3's rule: the
/// set must outlive the core (until `destroy`); on `Err` the core kept nothing of it.
///
/// # Safety
/// As for [`Ffi`].
pub unsafe fn kumquat_create_disc(set: &DiscSet) -> Result<Handle, Status> {
    let files = kumquat_files(set);
    let mut st = kumquat_ffi::FbStatus::ErrPanic;
    #[allow(unused_unsafe)]
    let core = unsafe { kumquat_ffi::fb_kumquat_create_disc(ptr_or_null(&files), files.len(), &mut st) };
    if core.is_null() {
        Err(match st as Status { OK => ERR_ROM, s => s })
    } else {
        Ok(core.cast())
    }
}

/// What v1.6 `fb_kumquat_probe` says of an image or executable, without booting it.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct KumquatProbe {
    pub game_id: String,
    pub title: String,
    pub encrypted: bool,
}

/// v1.6 `fb_kumquat_probe` on the set's first file: every read happens inside the call, so the
/// set can be dropped as soon as it returns. `Err(ERR_ROM)` for anything the core can't run
/// (an encrypted game is `Ok` with `encrypted`).
pub fn kumquat_probe(set: &DiscSet) -> Result<KumquatProbe, Status> {
    let files = kumquat_files(set);
    let Some(f) = files.first() else { return Err(ERR_ARG) };
    // game_id is at most 32 bytes; a TITLE is at most 128 bytes in PARAM.SFO.
    let mut id = [0u8; 64];
    let mut title = [0u8; 512];
    let mut encrypted = false;
    #[allow(unused_unsafe)]
    let st = unsafe {
        kumquat_ffi::fb_kumquat_probe(
            f,
            id.as_mut_ptr().cast(),
            id.len(),
            title.as_mut_ptr().cast(),
            title.len(),
            &mut encrypted,
        )
    } as Status;
    if st != OK {
        return Err(st);
    }
    let cut = |b: &[u8]| String::from_utf8_lossy(&b[..b.iter().position(|&c| c == 0).unwrap_or(b.len())]).into_owned();
    Ok(KumquatProbe { game_id: cut(&id), title: cut(&title), encrypted })
}

/// v1.6 `fb_kumquat_set_memstick`: the folder that is `ms0:/`; "" removes the stick. A power-on
/// setting (at once before the first frame, else at the next reset).
///
/// # Safety
/// As for [`Ffi`].
pub unsafe fn kumquat_set_memstick(core: Handle, dir: &str) -> Status {
    let Ok(c) = std::ffi::CString::new(dir) else { return ERR_ARG };
    #[allow(unused_unsafe)]
    unsafe { kumquat_ffi::fb_kumquat_set_memstick(core.cast(), c.as_ptr()) as Status }
}

/// v1.6 `fb_kumquat_memstick_writes`: monotonic from `create`.
///
/// # Safety
/// As for [`Ffi`].
pub unsafe fn kumquat_memstick_writes(core: Handle) -> u64 {
    #[allow(unused_unsafe)]
    unsafe { kumquat_ffi::fb_kumquat_memstick_writes(core.cast()) }
}

/// v1.6 `fb_kumquat_game_id` ("" for a NULL core).
///
/// # Safety
/// As for [`Ffi`].
pub unsafe fn kumquat_game_id(core: Handle) -> String {
    #[allow(unused_unsafe)]
    durian_string(|out, cap| unsafe { kumquat_ffi::fb_kumquat_game_id(core.cast(), out, cap) })
}

/// v1.6 `fb_kumquat_title` ("" for a NULL core).
///
/// # Safety
/// As for [`Ffi`].
pub unsafe fn kumquat_title(core: Handle) -> String {
    #[allow(unused_unsafe)]
    durian_string(|out, cap| unsafe { kumquat_ffi::fb_kumquat_title(core.cast(), out, cap) })
}

/// `fb_snes_cart_chip` as a Rust string ("" for none or a NULL core).
///
/// # Safety
/// As for [`Ffi`].
pub unsafe fn snes_cart_chip(core: Handle) -> String {
    let p = unsafe { snes_ffi::fb_snes_cart_chip(core.cast()) };
    if p.is_null() {
        return String::new();
    }
    unsafe { CStr::from_ptr(p) }.to_string_lossy().into_owned()
}

impl_ffi!(
    Starfruit, starfruit_ffi, minor: starfruit_ffi::fb_starfruit_abi_minor(),
    abi_version: fb_starfruit_abi_version,
    create: fb_starfruit_create, destroy: fb_starfruit_destroy, info: fb_starfruit_info,
    reset: fb_starfruit_reset, run_frame: fb_starfruit_run_frame, framebuffer: fb_starfruit_framebuffer,
    audio_read: fb_starfruit_audio_read, set_input: fb_starfruit_set_input,
    sram_size: fb_starfruit_sram_size, sram_read: fb_starfruit_sram_read, sram_write: fb_starfruit_sram_write,
    sram_dirty: fb_starfruit_sram_dirty,
    state_save: fb_starfruit_state_save, state_load: fb_starfruit_state_load,
    buffer_free: fb_starfruit_buffer_free,
    v1_1 { display: fb_starfruit_display, frame_size: fb_starfruit_frame_size },
    axes { set_axes: fb_starfruit_set_axes },
    pads {
        set_pad: fb_starfruit_set_pad, pad_analog: fb_starfruit_pad_analog,
        rumble: fb_starfruit_rumble,
        card_size: fb_starfruit_card_size, card_read: fb_starfruit_card_read,
        card_write: fb_starfruit_card_write, card_dirty: fb_starfruit_card_dirty,
        card_insert: fb_starfruit_card_insert
    }
);

/// v1.5 `fb_starfruit_set_pak`: 0 none, 1 Controller Pak, 2 Rumble Pak, in controller `port`. A
/// host input; a port above 3 or another kind does nothing.
///
/// # Safety
/// As for [`Ffi`].
pub unsafe fn starfruit_set_pak(core: Handle, port: u32, kind: u32) {
    #[allow(unused_unsafe)]
    unsafe { starfruit_ffi::fb_starfruit_set_pak(core.cast(), port, kind) }
}

/// v1.5 `fb_starfruit_set_expansion`: the Expansion Pak, a power-on setting (at once before the
/// first frame, else at the next reset).
///
/// # Safety
/// As for [`Ffi`].
pub unsafe fn starfruit_set_expansion(core: Handle, on: bool) -> Status {
    #[allow(unused_unsafe)]
    unsafe { starfruit_ffi::fb_starfruit_set_expansion(core.cast(), on) as Status }
}

/// v1.5 `fb_starfruit_game_id` ("" for a NULL core): the desktop's save stem.
///
/// # Safety
/// As for [`Ffi`].
pub unsafe fn starfruit_game_id(core: Handle) -> String {
    #[allow(unused_unsafe)]
    durian_string(|out, cap| unsafe { starfruit_ffi::fb_starfruit_game_id(core.cast(), out, cap) })
}
