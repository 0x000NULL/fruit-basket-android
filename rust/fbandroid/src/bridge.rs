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
