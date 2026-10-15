//! The JNI surface: one Kotlin `object` per fruit (`core/NativeCore.kt`), each implementing the
//! `NativeCore` interface, so these are instance natives (the second argument is the object).
//! `jni_core!` writes the common CORE-ABI set once per core over the [`Ffi`] trait; the
//! core-specific extras follow by hand.
//!
//! Conventions, mirrored in NativeCore.kt:
//! - A core is a `Long` handle (`FbCore*`); 0 is NULL, which every call tolerates.
//! - Statuses are `Int` (`FbStatus`, 0 = OK).
//! - Out-structs are filled into a caller's `IntArray` (no object allocation per call).
//! - The framebuffer is copied into the caller's direct `ByteBuffer`; audio into a `ShortArray`.
//! - JNI errors and glue panics become a Java `RuntimeException` (`ThrowRuntimeExAndDefault`).

use std::cell::RefCell;

use jni::EnvUnowned;
use jni::errors::ThrowRuntimeExAndDefault;
use jni::jni_mangle;
use jni::objects::{JByteArray, JByteBuffer, JIntArray, JObject, JShortArray, JString};
use jni::refs::Reference;
use jni::sys::{jboolean, jint, jlong};

use crate::ffi::{self, Ffi, Handle};

pub(crate) fn handle(h: jlong) -> Handle {
    h as usize as Handle
}

thread_local! {
    /// Scratch for `audio_read`, reused on the emulation thread.
    static AUDIO: RefCell<Vec<i16>> = const { RefCell::new(Vec::new()) };
}

/// A `ByteArray?` argument as bytes; null is empty.
fn bytes(env: &jni::Env, a: &JByteArray) -> jni::errors::Result<Vec<u8>> {
    if a.is_null() { Ok(Vec::new()) } else { env.convert_byte_array(a) }
}

macro_rules! jni_core {
    ($core:ty, $class:literal) => {
        use super::*;

        #[jni_mangle($class)]
        pub fn abi_version<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>) -> jint {
            <$core>::abi_version() as jint
        }

        #[jni_mangle($class)]
        pub fn abi_minor<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>) -> jint {
            <$core>::abi_minor() as jint
        }

        /// Returns the handle, or 0 with the status in `status[0]`.
        #[jni_mangle($class)]
        pub fn create<'c>(
            mut env: EnvUnowned<'c>,
            _this: JObject<'c>,
            rom: JByteArray<'c>,
            bios: JByteArray<'c>,
            status: JIntArray<'c>,
        ) -> jlong {
            env.with_env(|env| -> jni::errors::Result<jlong> {
                let rom = bytes(env, &rom)?;
                let bios = bytes(env, &bios)?;
                let (h, st) = match unsafe { <$core>::create(&rom, &bios) } {
                    Ok(h) => (h as usize as jlong, ffi::OK),
                    Err(st) => (0, st),
                };
                if !status.is_null() {
                    status.set_region(env, 0, &[st as jint])?;
                }
                Ok(h)
            })
            .resolve::<ThrowRuntimeExAndDefault>()
        }

        #[jni_mangle($class)]
        pub fn destroy<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) {
            unsafe { <$core>::destroy(handle(h)) }
        }

        /// `FbInfo` into `out[0..6]`.
        #[jni_mangle($class)]
        pub fn info<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, out: JIntArray<'c>) {
            env.with_env(|env| -> jni::errors::Result<()> {
                let i = unsafe { <$core>::info(handle(h)) };
                out.set_region(env, 0, &i.map(|v| v as jint))
            })
            .resolve::<ThrowRuntimeExAndDefault>()
        }

        /// `FbDisplay` into `out[0..7]` (built from `info` on v1.0 cores).
        #[jni_mangle($class)]
        pub fn display<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, out: JIntArray<'c>) {
            env.with_env(|env| -> jni::errors::Result<()> {
                let d = unsafe { <$core>::display(handle(h)) };
                out.set_region(env, 0, &d.map(|v| v as jint))
            })
            .resolve::<ThrowRuntimeExAndDefault>()
        }

        /// The current frame's width and height into `out[0..2]`.
        #[jni_mangle($class)]
        pub fn frame_size<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, out: JIntArray<'c>) {
            env.with_env(|env| -> jni::errors::Result<()> {
                let (w, hh) = unsafe { <$core>::frame_size(handle(h)) };
                out.set_region(env, 0, &[w as jint, hh as jint])
            })
            .resolve::<ThrowRuntimeExAndDefault>()
        }

        #[jni_mangle($class)]
        pub fn reset<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) -> jint {
            unsafe { <$core>::reset(handle(h)) as jint }
        }

        #[jni_mangle($class)]
        pub fn run_frame<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) -> jint {
            unsafe { <$core>::run_frame(handle(h)) as jint }
        }

        /// Copies the current frame (frame_size, RGBA8888, packed) into the start of `dst`, a
        /// direct ByteBuffer. Returns the bytes copied, or -1 if `dst` is not direct or too
        /// small (nothing is copied).
        #[jni_mangle($class)]
        pub fn copy_framebuffer<'c>(
            mut env: EnvUnowned<'c>,
            _this: JObject<'c>,
            h: jlong,
            dst: JByteBuffer<'c>,
        ) -> jint {
            env.with_env(|env| -> jni::errors::Result<jint> {
                let frame = unsafe { <$core>::frame(handle(h)) };
                let (Ok(p), Ok(cap)) =
                    (env.get_direct_buffer_address(&dst), env.get_direct_buffer_capacity(&dst))
                else {
                    return Ok(-1);
                };
                if p.is_null() || cap < frame.len() {
                    return Ok(-1);
                }
                unsafe { std::ptr::copy_nonoverlapping(frame.as_ptr(), p, frame.len()) };
                Ok(frame.len() as jint)
            })
            .resolve::<ThrowRuntimeExAndDefault>()
        }

        /// Up to `max_frames` stereo frames (interleaved L,R) into `out`; returns frames written.
        #[jni_mangle($class)]
        pub fn audio_read<'c>(
            mut env: EnvUnowned<'c>,
            _this: JObject<'c>,
            h: jlong,
            out: JShortArray<'c>,
            max_frames: jint,
        ) -> jint {
            env.with_env(|env| -> jni::errors::Result<jint> {
                let cap = (out.len(env)? / 2).min(max_frames.max(0) as usize);
                AUDIO.with_borrow_mut(|buf| {
                    buf.resize(cap * 2, 0);
                    let n = unsafe { <$core>::audio_read(handle(h), buf) }.min(cap);
                    out.set_region(env, 0, &buf[..n * 2])?;
                    Ok(n as jint)
                })
            })
            .resolve::<ThrowRuntimeExAndDefault>()
        }

        #[jni_mangle($class)]
        pub fn set_input<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, port: jint, mask: jint) {
            unsafe { <$core>::set_input(handle(h), port as u32, mask as u32) }
        }

        #[jni_mangle($class)]
        pub fn sram_size<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) -> jint {
            unsafe { <$core>::sram_size(handle(h)) as jint }
        }

        /// The whole battery save (exactly the bytes to persist); empty if there is none. A
        /// complete read clears `sram_dirty`.
        #[jni_mangle($class)]
        pub fn sram_read<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) -> JByteArray<'c> {
            env.with_env(|env| -> jni::errors::Result<JByteArray<'c>> {
                let size = unsafe { <$core>::sram_size(handle(h)) };
                let mut v = vec![0u8; size];
                let n = unsafe { <$core>::sram_read(handle(h), &mut v) }.min(size);
                env.byte_array_from_slice(&v[..n])
            })
            .resolve::<ThrowRuntimeExAndDefault>()
        }

        #[jni_mangle($class)]
        pub fn sram_write<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, data: JByteArray<'c>) -> jint {
            env.with_env(|env| -> jni::errors::Result<jint> {
                let data = bytes(env, &data)?;
                Ok(unsafe { <$core>::sram_write(handle(h), &data) } as jint)
            })
            .resolve::<ThrowRuntimeExAndDefault>()
        }

        #[jni_mangle($class)]
        pub fn sram_dirty<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) -> jboolean {
            unsafe { <$core>::sram_dirty(handle(h)) }
        }

        /// The state bytes, or null with the status in `status[0]`.
        #[jni_mangle($class)]
        pub fn state_save<'c>(
            mut env: EnvUnowned<'c>,
            _this: JObject<'c>,
            h: jlong,
            status: JIntArray<'c>,
        ) -> JByteArray<'c> {
            env.with_env(|env| -> jni::errors::Result<JByteArray<'c>> {
                let (arr, st) = match unsafe { <$core>::state_save(handle(h)) } {
                    Ok(v) => (env.byte_array_from_slice(&v)?, ffi::OK),
                    Err(st) => (JByteArray::default(), st),
                };
                if !status.is_null() {
                    status.set_region(env, 0, &[st as jint])?;
                }
                Ok(arr)
            })
            .resolve::<ThrowRuntimeExAndDefault>()
        }

        #[jni_mangle($class)]
        pub fn state_load<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, data: JByteArray<'c>) -> jint {
            env.with_env(|env| -> jni::errors::Result<jint> {
                let data = bytes(env, &data)?;
                Ok(unsafe { <$core>::state_load(handle(h), &data) } as jint)
            })
            .resolve::<ThrowRuntimeExAndDefault>()
        }
    };
}

pub mod gba {
    jni_core!(ffi::Gba, "net.ethanaldrich.fruitbasket.core.GbaNative");

    /// `fb_gba_set_rtc`: local wall time, seconds.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.GbaNative")]
    pub fn set_rtc<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, local_unix_secs: jlong) {
        gba_ffi::fb_gba_set_rtc(handle(h).cast(), local_unix_secs)
    }

    /// `fb_gba_set_sun_level`: Boktai solar sensor, 0 = dark.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.GbaNative")]
    pub fn set_sun_level<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, level: jint) {
        gba_ffi::fb_gba_set_sun_level(handle(h).cast(), level.clamp(0, 255) as u8)
    }
}

pub mod nes {
    jni_core!(ffi::Nes, "net.ethanaldrich.fruitbasket.core.NesNative");

    /// `fb_nes_set_zapper`: x, y in native pixels; -1, -1 is off-screen.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.NesNative")]
    pub fn set_zapper<'c>(
        _env: EnvUnowned<'c>,
        _this: JObject<'c>,
        h: jlong,
        present: jboolean,
        x: jint,
        y: jint,
        trigger: jboolean,
    ) {
        #[allow(unused_unsafe)]
        unsafe {
            nes_ffi::fb_nes_set_zapper(handle(h).cast(), present, x, y, trigger)
        }
    }

    /// `fb_nes_set_cheats`: newline-separated codes, "" clears. Returns the number applied; the
    /// number skipped goes to `rejected[0]`.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.NesNative")]
    pub fn set_cheats<'c>(
        mut env: EnvUnowned<'c>,
        _this: JObject<'c>,
        h: jlong,
        codes: JString<'c>,
        rejected: JIntArray<'c>,
    ) -> jint {
        env.with_env(|env| -> jni::errors::Result<jint> {
            let codes = if codes.is_null() { String::new() } else { codes.try_to_string(env)? };
            // An interior NUL can't be a code; cut there rather than fail.
            let codes = codes.split('\0').next().unwrap_or("");
            let c = std::ffi::CString::new(codes).unwrap_or_default();
            let mut skipped = 0u32;
            #[allow(unused_unsafe)]
            let applied = unsafe { nes_ffi::fb_nes_set_cheats(handle(h).cast(), c.as_ptr(), &mut skipped) };
            if !rejected.is_null() {
                rejected.set_region(env, 0, &[skipped as jint])?;
            }
            Ok(applied as jint)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }
}

pub mod gb {
    jni_core!(ffi::Gb, "net.ethanaldrich.fruitbasket.core.GbNative");

    /// `fb_gb_set_rtc`: MBC3 clock, local wall time, seconds.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.GbNative")]
    pub fn set_rtc<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, local_unix_secs: jlong) {
        unsafe { olive_ffi::fb_gb_set_rtc(handle(h).cast(), local_unix_secs) }
    }

    /// `fb_gb_set_dmg_palette`: four shades, lightest first, as 12 RGB bytes. Anything but 12
    /// bytes is `FB_ERR_ARG`.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.GbNative")]
    pub fn set_dmg_palette<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, rgb: JByteArray<'c>) -> jint {
        env.with_env(|env| -> jni::errors::Result<jint> {
            let rgb = bytes(env, &rgb)?;
            if rgb.len() != 12 {
                return Ok(ffi::ERR_ARG as jint);
            }
            Ok(unsafe { olive_ffi::fb_gb_set_dmg_palette(handle(h).cast(), rgb.as_ptr()) } as jint)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.GbNative")]
    pub fn is_color<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) -> jboolean {
        unsafe { olive_ffi::fb_gb_is_color(handle(h).cast()) }
    }
}

pub mod pear {
    use crate::ffi::FfiV12;

    jni_core!(ffi::Pear, "net.ethanaldrich.fruitbasket.core.PearNative");

    /// `fb_pear_screens` (CORE-ABI v1.2) into `out[0..21]`: count, then four rects of x, y, w,
    /// h, touch.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.PearNative")]
    pub fn screens<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, out: JIntArray<'c>) {
        env.with_env(|env| -> jni::errors::Result<()> {
            let s = unsafe { ffi::Pear::screens(handle(h)) };
            out.set_region(env, 0, &s.map(|v| v as jint))
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    /// `fb_pear_set_touch`: the stylus in touch-screen pixels; `down = false` lifts it.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.PearNative")]
    pub fn set_touch<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, down: jboolean, x: jint, y: jint) {
        unsafe { ffi::Pear::set_touch(handle(h), down, x, y) }
    }

    /// `fb_pear_set_lid`: true shuts the lid.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.PearNative")]
    pub fn set_lid<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, closed: jboolean) {
        unsafe { ffi::Pear::set_lid(handle(h), closed) }
    }
}

pub mod fig {
    use crate::disc::DiscSet;
    use crate::ffi::{FfiAxes, FfiPads, FfiV13};
    use jni::objects::JShortArray;

    jni_core!(ffi::Fig, "net.ethanaldrich.fruitbasket.core.FigNative");

    fn disc<'a>(d: jlong) -> Option<&'a DiscSet> {
        if d == 0 { None } else { Some(unsafe { &*(d as usize as *const DiscSet) }) }
    }

    /// Takes ownership of `fds` (detached descriptors of the app's own files, one per name;
    /// `names` is newline-separated) and returns a `DiscSet` handle, or 0 if a descriptor isn't
    /// usable (every descriptor is closed then). The app frees it with `free_disc` when CORE-ABI
    /// v1.3 §4 says the core is done with it.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.FigNative")]
    pub fn open_disc<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, names: JString<'c>, fds: JIntArray<'c>) -> jlong {
        env.with_env(|env| -> jni::errors::Result<jlong> {
            let names = names.try_to_string(env)?;
            let mut raw = vec![0; fds.len(env)?];
            fds.get_region(env, 0, &mut raw)?;
            Ok(open_fds(names.split('\n').collect(), &raw))
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[cfg(unix)]
    pub(crate) fn open_fds(names: Vec<&str>, fds: &[i32]) -> jlong {
        use crate::disc::DiscFile;
        use std::os::fd::FromRawFd;
        // Own every descriptor first, so all of them are closed on any failure.
        let files: Vec<std::fs::File> = fds.iter().map(|&fd| unsafe { std::fs::File::from_raw_fd(fd) }).collect();
        if files.len() != names.len() || files.is_empty() {
            return 0;
        }
        let mut set = Vec::with_capacity(files.len());
        for (name, file) in names.into_iter().zip(files) {
            match DiscFile::new(name, file) {
                Ok(f) => set.push(f),
                Err(_) => return 0,
            }
        }
        Box::into_raw(Box::new(DiscSet::new(set))) as usize as jlong
    }

    #[cfg(not(unix))]
    pub(crate) fn open_fds(_names: Vec<&str>, _fds: &[i32]) -> jlong {
        0
    }

    /// Closes a `DiscSet`'s files. 0 is a no-op.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.FigNative")]
    pub fn free_disc<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, d: jlong) {
        if d != 0 {
            drop(unsafe { Box::from_raw(d as usize as *mut DiscSet) });
        }
    }

    /// `fb_fig_create_disc`: the handle, or 0 with the status in `status[0]`. On failure the
    /// core kept nothing of the set; the app frees it.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.FigNative")]
    pub fn create_disc<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, d: jlong, status: JIntArray<'c>) -> jlong {
        env.with_env(|env| -> jni::errors::Result<jlong> {
            let (h, st) = match disc(d).map(|set| unsafe { ffi::Fig::create_disc(set) }) {
                Some(Ok(h)) => (h as usize as jlong, ffi::OK),
                Some(Err(st)) => (0, st),
                None => (0, ffi::ERR_ARG),
            };
            if !status.is_null() {
                status.set_region(env, 0, &[st as jint])?;
            }
            Ok(h)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    /// `fb_fig_set_disc`; `d` 0 opens the lid and leaves the drive empty.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.FigNative")]
    pub fn set_disc<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, d: jlong) -> jint {
        unsafe { ffi::Fig::set_disc(handle(h), disc(d)) as jint }
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.FigNative")]
    pub fn disc_id<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) -> JString<'c> {
        env.with_env(|env| -> jni::errors::Result<JString<'c>> {
            JString::from_str(env, unsafe { ffi::Fig::disc_id(handle(h)) })
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.FigNative")]
    pub fn set_pad<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, port: jint, kind: jint) {
        unsafe { ffi::Fig::set_pad(handle(h), port as u32, kind as u32) }
    }

    /// Left X, left Y, right X, right Y.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.FigNative")]
    pub fn set_axes<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, port: jint, axes: JShortArray<'c>) {
        env.with_env(|env| -> jni::errors::Result<()> {
            let mut v = vec![0i16; axes.len(env)?.min(4)];
            axes.get_region(env, 0, &mut v)?;
            unsafe { ffi::Fig::set_axes(handle(h), port as u32, &v) };
            Ok(())
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.FigNative")]
    pub fn pad_analog<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, port: jint) -> jboolean {
        unsafe { ffi::Fig::pad_analog(handle(h), port as u32) }
    }

    /// The small and large motors into `out[0..2]`.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.FigNative")]
    pub fn rumble<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, port: jint, out: JIntArray<'c>) {
        env.with_env(|env| -> jni::errors::Result<()> {
            let r = unsafe { ffi::Fig::rumble(handle(h), port as u32) };
            out.set_region(env, 0, &[r[0] as jint, r[1] as jint])
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.FigNative")]
    pub fn card_size<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, slot: jint) -> jint {
        unsafe { ffi::Fig::card_size(handle(h), slot as u32) as jint }
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.FigNative")]
    pub fn card_read<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, slot: jint) -> JByteArray<'c> {
        env.with_env(|env| -> jni::errors::Result<JByteArray<'c>> {
            env.byte_array_from_slice(&unsafe { ffi::Fig::card_read(handle(h), slot as u32) })
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.FigNative")]
    pub fn card_write<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, slot: jint, data: JByteArray<'c>) -> jint {
        env.with_env(|env| -> jni::errors::Result<jint> {
            let data = bytes(env, &data)?;
            Ok(unsafe { ffi::Fig::card_write(handle(h), slot as u32, &data) } as jint)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.FigNative")]
    pub fn card_dirty<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, slot: jint) -> jboolean {
        unsafe { ffi::Fig::card_dirty(handle(h), slot as u32) }
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.FigNative")]
    pub fn card_insert<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, slot: jint, inserted: jboolean) {
        unsafe { ffi::Fig::card_insert(handle(h), slot as u32, inserted) }
    }
}

pub mod coconut {
    use crate::ffi::FfiAxes;
    use jni::objects::JShortArray;

    jni_core!(ffi::Coconut, "net.ethanaldrich.fruitbasket.core.CoconutNative");

    /// `fb_coconut_set_axes`: left X turns the port's paddle (paddle mode only; the core turns it
    /// on by itself). Left Y and the right stick are ignored.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.CoconutNative")]
    pub fn set_axes<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, port: jint, axes: JShortArray<'c>) {
        env.with_env(|env| -> jni::errors::Result<()> {
            let mut v = vec![0i16; axes.len(env)?.min(4)];
            axes.get_region(env, 0, &mut v)?;
            unsafe { ffi::Coconut::set_axes(handle(h), port as u32, &v) };
            Ok(())
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }
}

pub mod kiwi {
    jni_core!(ffi::Kiwi, "net.ethanaldrich.fruitbasket.core.KiwiNative");

    /// `fb_kiwi_set_region`: true is a TurboGrafx-16 (US, the default), false a PC Engine.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.KiwiNative")]
    pub fn set_region<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, us: jboolean) {
        #[allow(unused_unsafe)]
        unsafe { kiwi_ffi::fb_kiwi_set_region(handle(h).cast(), us) }
    }

    /// `fb_kiwi_set_six_button`: the Avenue Pad 6 (III-VI on X, Y, L, R) or the 2-button pad.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.KiwiNative")]
    pub fn set_six_button<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, on: jboolean) {
        #[allow(unused_unsafe)]
        unsafe { kiwi_ffi::fb_kiwi_set_six_button(handle(h).cast(), on) }
    }
}

pub mod cherry {
    jni_core!(ffi::Cherry, "net.ethanaldrich.fruitbasket.core.CherryNative");

    /// `fb_cherry_create_named`: the handle, or 0 with the status in `status[0]`. The file name
    /// picks the system (`.gg` / `.sms`) and the region; "" is plain `create`.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.CherryNative")]
    pub fn create_named<'c>(
        mut env: EnvUnowned<'c>,
        _this: JObject<'c>,
        rom: JByteArray<'c>,
        name: JString<'c>,
        status: JIntArray<'c>,
    ) -> jlong {
        env.with_env(|env| -> jni::errors::Result<jlong> {
            let rom = bytes(env, &rom)?;
            let name = if name.is_null() { String::new() } else { name.try_to_string(env)? };
            let (h, st) = match unsafe { ffi::cherry_create_named(&rom, &name) } {
                Ok(h) => (h as usize as jlong, ffi::OK),
                Err(st) => (0, st),
            };
            if !status.is_null() {
                status.set_region(env, 0, &[st as jint])?;
            }
            Ok(h)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }
}

pub mod durian {
    use crate::disc::DiscSet;

    jni_core!(ffi::Durian, "net.ethanaldrich.fruitbasket.core.DurianNative");

    fn set<'a>(d: jlong) -> Option<&'a DiscSet> {
        if d == 0 { None } else { Some(unsafe { &*(d as usize as *const DiscSet) }) }
    }

    /// Takes ownership of `fds` (detached descriptors of the app's own files, one per
    /// newline-separated name) and returns a file-set handle for [`create_files`] /
    /// [`parent_set`] / [`set_name`], or 0 (all closed). Freed with [`free_files`] right after
    /// the call: Durian keeps nothing.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.DurianNative")]
    pub fn open_files<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, names: JString<'c>, fds: JIntArray<'c>) -> jlong {
        env.with_env(|env| -> jni::errors::Result<jlong> {
            let names = names.try_to_string(env)?;
            let mut raw = vec![0; fds.len(env)?];
            fds.get_region(env, 0, &mut raw)?;
            Ok(super::fig::open_fds(names.split('\n').collect(), &raw))
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.DurianNative")]
    pub fn free_files<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, d: jlong) {
        if d != 0 {
            drop(unsafe { Box::from_raw(d as usize as *mut DiscSet) });
        }
    }

    /// `fb_durian_create_files`: the handle, or 0 with the status in `status[0]`.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.DurianNative")]
    pub fn create_files<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, d: jlong, status: JIntArray<'c>) -> jlong {
        env.with_env(|env| -> jni::errors::Result<jlong> {
            let (h, st) = match set(d).map(|s| unsafe { ffi::durian_create_files(s) }) {
                Some(Ok(h)) => (h as usize as jlong, ffi::OK),
                Some(Err(st)) => (0, st),
                None => (0, ffi::ERR_ARG),
            };
            if !status.is_null() {
                status.set_region(env, 0, &[st as jint])?;
            }
            Ok(h)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    /// `fb_durian_parent_set` on the set's first file.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.DurianNative")]
    pub fn parent_set<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, d: jlong) -> JString<'c> {
        env.with_env(|env| -> jni::errors::Result<JString<'c>> {
            JString::from_str(env, set(d).map(ffi::durian_parent_set).unwrap_or_default())
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    /// `fb_durian_set_name` on the set's first file.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.DurianNative")]
    pub fn set_name<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, d: jlong) -> JString<'c> {
        env.with_env(|env| -> jni::errors::Result<JString<'c>> {
            JString::from_str(env, set(d).map(ffi::durian_set_name).unwrap_or_default())
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.DurianNative")]
    pub fn title<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) -> JString<'c> {
        env.with_env(|env| -> jni::errors::Result<JString<'c>> {
            JString::from_str(env, unsafe { ffi::durian_title(handle(h)) })
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.DurianNative")]
    pub fn game_id<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) -> JString<'c> {
        env.with_env(|env| -> jni::errors::Result<JString<'c>> {
            JString::from_str(env, unsafe { ffi::durian_game_id(handle(h)) })
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    /// `fb_durian_set_machine`: system 0 MVS, 1 AES; region 0 Japan, 1 USA, 2 Europe.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.DurianNative")]
    pub fn set_machine<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, system: jint, region: jint) -> jint {
        #[allow(unused_unsafe)]
        unsafe { durian_ffi::fb_durian_set_machine(handle(h).cast(), system as u32, region as u32) as jint }
    }

    /// `fb_durian_set_cab` from `cab[0..6]`: free play, coins 1 and 2, credits 1 and 2, demo sound.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.DurianNative")]
    pub fn set_cab<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, cab: JIntArray<'c>) -> jint {
        env.with_env(|env| -> jni::errors::Result<jint> {
            let mut v = [0i32; 6];
            if cab.is_null() || cab.len(env)? < 6 {
                return Ok(ffi::ERR_ARG as jint);
            }
            cab.get_region(env, 0, &mut v)?;
            let c = durian_ffi::FbDurianCab {
                free_play: v[0] as u32,
                coins: [v[1] as u32, v[2] as u32],
                credits: [v[3] as u32, v[4] as u32],
                demo_sound: v[5] as u32,
            };
            #[allow(unused_unsafe)]
            Ok(unsafe { durian_ffi::fb_durian_set_cab(handle(h).cast(), &c) } as jint)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    /// `fb_durian_set_rtc`: the MVS calendar, local wall time in seconds.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.DurianNative")]
    pub fn set_rtc<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, local_unix_secs: jlong) {
        #[allow(unused_unsafe)]
        unsafe { durian_ffi::fb_durian_set_rtc(handle(h).cast(), local_unix_secs) }
    }
}

pub mod plum {
    jni_core!(ffi::Plum, "net.ethanaldrich.fruitbasket.core.PlumNative");
}

pub mod kumquat {
    use crate::disc::DiscSet;
    use crate::ffi::FfiAxes;
    use jni::objects::JShortArray;

    jni_core!(ffi::Kumquat, "net.ethanaldrich.fruitbasket.core.KumquatNative");

    fn set<'a>(d: jlong) -> Option<&'a DiscSet> {
        if d == 0 { None } else { Some(unsafe { &*(d as usize as *const DiscSet) }) }
    }

    /// Takes ownership of `fds` (detached descriptors of the app's own files, one per
    /// newline-separated name) and returns a file-set handle, or 0 (all closed). A set given to
    /// [`create_disc`] lives until the core is destroyed (v1.3's rule); one given only to
    /// [`probe`] is freed right after it.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.KumquatNative")]
    pub fn open_files<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, names: JString<'c>, fds: JIntArray<'c>) -> jlong {
        env.with_env(|env| -> jni::errors::Result<jlong> {
            let names = names.try_to_string(env)?;
            let mut raw = vec![0; fds.len(env)?];
            fds.get_region(env, 0, &mut raw)?;
            Ok(super::fig::open_fds(names.split('\n').collect(), &raw))
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.KumquatNative")]
    pub fn free_files<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, d: jlong) {
        if d != 0 {
            drop(unsafe { Box::from_raw(d as usize as *mut DiscSet) });
        }
    }

    /// `fb_kumquat_create_disc`: the handle, or 0 with the status in `status[0]`. On failure the
    /// core kept nothing of the set; the app frees it.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.KumquatNative")]
    pub fn create_disc<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, d: jlong, status: JIntArray<'c>) -> jlong {
        env.with_env(|env| -> jni::errors::Result<jlong> {
            let (h, st) = match set(d).map(|s| unsafe { ffi::kumquat_create_disc(s) }) {
                Some(Ok(h)) => (h as usize as jlong, ffi::OK),
                Some(Err(st)) => (0, st),
                None => (0, ffi::ERR_ARG),
            };
            if !status.is_null() {
                status.set_region(env, 0, &[st as jint])?;
            }
            Ok(h)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    /// `fb_kumquat_probe` on the set's first file: "<game_id>\n<title>" with `flags[0]` the
    /// status and `flags[1]` 1 for an encrypted game; null when the status isn't OK.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.KumquatNative")]
    pub fn probe<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, d: jlong, flags: JIntArray<'c>) -> JString<'c> {
        env.with_env(|env| -> jni::errors::Result<JString<'c>> {
            let (s, st, enc) = match set(d).map(ffi::kumquat_probe) {
                Some(Ok(p)) => (Some(format!("{}\n{}", p.game_id, p.title)), ffi::OK, p.encrypted),
                Some(Err(st)) => (None, st, false),
                None => (None, ffi::ERR_ARG, false),
            };
            if !flags.is_null() {
                flags.set_region(env, 0, &[st as jint, enc as jint])?;
            }
            match s {
                Some(s) => JString::from_str(env, s),
                None => Ok(JString::default()),
            }
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    /// `fb_kumquat_set_memstick`: the folder that is `ms0:/`, "" for no stick.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.KumquatNative")]
    pub fn set_memstick<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, dir: JString<'c>) -> jint {
        env.with_env(|env| -> jni::errors::Result<jint> {
            let dir = if dir.is_null() { String::new() } else { dir.try_to_string(env)? };
            Ok(unsafe { ffi::kumquat_set_memstick(handle(h), &dir) } as jint)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.KumquatNative")]
    pub fn memstick_writes<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) -> jlong {
        unsafe { ffi::kumquat_memstick_writes(handle(h)) as jlong }
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.KumquatNative")]
    pub fn game_id<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) -> JString<'c> {
        env.with_env(|env| -> jni::errors::Result<JString<'c>> {
            JString::from_str(env, unsafe { ffi::kumquat_game_id(handle(h)) })
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.KumquatNative")]
    pub fn title<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) -> JString<'c> {
        env.with_env(|env| -> jni::errors::Result<JString<'c>> {
            JString::from_str(env, unsafe { ffi::kumquat_title(handle(h)) })
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    /// The nub: left X, left Y (the right stick is ignored).
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.KumquatNative")]
    pub fn set_axes<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, port: jint, axes: JShortArray<'c>) {
        env.with_env(|env| -> jni::errors::Result<()> {
            let mut v = vec![0i16; axes.len(env)?.min(4)];
            axes.get_region(env, 0, &mut v)?;
            unsafe { ffi::Kumquat::set_axes(handle(h), port as u32, &v) };
            Ok(())
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }
}

pub mod starfruit {
    use crate::ffi::{FfiAxes, FfiPads};
    use jni::objects::JShortArray;

    jni_core!(ffi::Starfruit, "net.ethanaldrich.fruitbasket.core.StarfruitNative");

    /// The stick (left X, left Y) and the C buttons past half deflection (right X, right Y).
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.StarfruitNative")]
    pub fn set_axes<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, port: jint, axes: JShortArray<'c>) {
        env.with_env(|env| -> jni::errors::Result<()> {
            let mut v = vec![0i16; axes.len(env)?.min(4)];
            axes.get_region(env, 0, &mut v)?;
            unsafe { ffi::Starfruit::set_axes(handle(h), port as u32, &v) };
            Ok(())
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    /// v1.5 `set_pak`: 0 none, 1 Controller Pak, 2 Rumble Pak.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.StarfruitNative")]
    pub fn set_pak<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, port: jint, kind: jint) {
        unsafe { ffi::starfruit_set_pak(handle(h), port as u32, kind as u32) }
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.StarfruitNative")]
    pub fn set_expansion<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, on: jboolean) -> jint {
        unsafe { ffi::starfruit_set_expansion(handle(h), on) as jint }
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.StarfruitNative")]
    pub fn game_id<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) -> JString<'c> {
        env.with_env(|env| -> jni::errors::Result<JString<'c>> {
            JString::from_str(env, unsafe { ffi::starfruit_game_id(handle(h)) })
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    /// The Rumble Pak's motor (0 or 255) into `out[0]`; `out[1]` is always 0.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.StarfruitNative")]
    pub fn rumble<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, port: jint, out: JIntArray<'c>) {
        env.with_env(|env| -> jni::errors::Result<()> {
            let r = unsafe { ffi::Starfruit::rumble(handle(h), port as u32) };
            out.set_region(env, 0, &[r[0] as jint, r[1] as jint])
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    /// Controller `slot`'s Controller Pak, 32768 bytes, plugged in or not.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.StarfruitNative")]
    pub fn card_read<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, slot: jint) -> JByteArray<'c> {
        env.with_env(|env| -> jni::errors::Result<JByteArray<'c>> {
            env.byte_array_from_slice(&unsafe { ffi::Starfruit::card_read(handle(h), slot as u32) })
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.StarfruitNative")]
    pub fn card_write<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, slot: jint, data: JByteArray<'c>) -> jint {
        env.with_env(|env| -> jni::errors::Result<jint> {
            let data = bytes(env, &data)?;
            Ok(unsafe { ffi::Starfruit::card_write(handle(h), slot as u32, &data) } as jint)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }

    #[jni_mangle("net.ethanaldrich.fruitbasket.core.StarfruitNative")]
    pub fn card_dirty<'c>(_env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong, slot: jint) -> jboolean {
        unsafe { ffi::Starfruit::card_dirty(handle(h), slot as u32) }
    }
}

pub mod snes {
    jni_core!(ffi::Snes, "net.ethanaldrich.fruitbasket.core.SnesNative");

    /// `fb_snes_cart_chip`: "SuperFX", "SA-1", ... or "" for none.
    #[jni_mangle("net.ethanaldrich.fruitbasket.core.SnesNative")]
    pub fn cart_chip<'c>(mut env: EnvUnowned<'c>, _this: JObject<'c>, h: jlong) -> JString<'c> {
        env.with_env(|env| -> jni::errors::Result<JString<'c>> {
            let chip = unsafe { ffi::snes_cart_chip(handle(h)) };
            JString::from_str(env, chip)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
    }
}
