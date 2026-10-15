package net.ethanaldrich.fruitbasket.core

import java.nio.ByteBuffer

/**
 * CORE-ABI v1.0-v1.6 over JNI: one `object` per fruit, each mapping 1:1 onto `fb_<x>_*`
 * (rust/fbandroid/src/bridge.rs). The `FruitCore` classes wrap these; nothing else should call
 * them.
 *
 * - A core is a `Long` handle (`FbCore*`); 0 is NULL, which every call tolerates.
 * - Statuses are `FbStatus` values as `Int` (0 = OK; see [CoreError]).
 * - Out-structs fill a caller's `IntArray`; the framebuffer is copied into a direct
 *   `ByteBuffer`; audio into a `ShortArray`.
 * - Not thread-safe (CORE-ABI): call one core from one thread at a time.
 */
interface NativeCore {
    fun abiVersion(): Int

    /** 0 for a v1.0 core, 1 for v1.1, 2 for v1.2, 3 for v1.3. */
    fun abiMinor(): Int

    /** The handle, or 0 with the status in `status[0]`. `bios` null or empty selects HLE (GBA). */
    fun create(rom: ByteArray, bios: ByteArray?, status: IntArray): Long
    fun destroy(handle: Long)

    /** `FbInfo` into `out[0..6]`: width, height, fps_num, fps_den, sample_rate, ports. */
    fun info(handle: Long, out: IntArray)

    /** `FbDisplay` into `out[0..7]` (from `info` on v1.0 cores). */
    fun display(handle: Long, out: IntArray)

    /** The current frame's width and height into `out[0..2]`. */
    fun frameSize(handle: Long, out: IntArray)
    fun reset(handle: Long): Int
    fun runFrame(handle: Long): Int

    /** Copies the frame into the start of the direct buffer `dst`; bytes copied, or -1. */
    fun copyFramebuffer(handle: Long, dst: ByteBuffer): Int

    /** Up to `maxFrames` interleaved stereo frames into `out`; returns frames written. */
    fun audioRead(handle: Long, out: ShortArray, maxFrames: Int): Int
    fun setInput(handle: Long, port: Int, mask: Int)
    fun sramSize(handle: Long): Int

    /** The whole battery save; a complete read clears `sramDirty`. */
    fun sramRead(handle: Long): ByteArray
    fun sramWrite(handle: Long, data: ByteArray): Int
    fun sramDirty(handle: Long): Boolean

    /** The state bytes, or null with the status in `status[0]`. */
    fun stateSave(handle: Long, status: IntArray): ByteArray?
    fun stateLoad(handle: Long, data: ByteArray): Int
}

/** Loads `libfbandroid.so` once, before any native call. */
internal object NativeLib {
    init {
        System.loadLibrary("fbandroid")
    }

    fun ensureLoaded() = Unit
}

/** Strawberry (GBA), `fb_gba_*`, CORE-ABI v1.0. */
object GbaNative : NativeCore {
    init { NativeLib.ensureLoaded() }

    external override fun abiVersion(): Int
    external override fun abiMinor(): Int
    external override fun create(rom: ByteArray, bios: ByteArray?, status: IntArray): Long
    external override fun destroy(handle: Long)
    external override fun info(handle: Long, out: IntArray)
    external override fun display(handle: Long, out: IntArray)
    external override fun frameSize(handle: Long, out: IntArray)
    external override fun reset(handle: Long): Int
    external override fun runFrame(handle: Long): Int
    external override fun copyFramebuffer(handle: Long, dst: ByteBuffer): Int
    external override fun audioRead(handle: Long, out: ShortArray, maxFrames: Int): Int
    external override fun setInput(handle: Long, port: Int, mask: Int)
    external override fun sramSize(handle: Long): Int
    external override fun sramRead(handle: Long): ByteArray
    external override fun sramWrite(handle: Long, data: ByteArray): Int
    external override fun sramDirty(handle: Long): Boolean
    external override fun stateSave(handle: Long, status: IntArray): ByteArray?
    external override fun stateLoad(handle: Long, data: ByteArray): Int

    /** `fb_gba_set_rtc`: clock carts read local wall time, in seconds. */
    external fun setRtc(handle: Long, localUnixSecs: Long)

    /** `fb_gba_set_sun_level`: Boktai solar sensor, 0 = dark. */
    external fun setSunLevel(handle: Long, level: Int)
}

/** Crabapple (NES), `fb_nes_*`, CORE-ABI v1.0. */
object NesNative : NativeCore {
    init { NativeLib.ensureLoaded() }

    external override fun abiVersion(): Int
    external override fun abiMinor(): Int
    external override fun create(rom: ByteArray, bios: ByteArray?, status: IntArray): Long
    external override fun destroy(handle: Long)
    external override fun info(handle: Long, out: IntArray)
    external override fun display(handle: Long, out: IntArray)
    external override fun frameSize(handle: Long, out: IntArray)
    external override fun reset(handle: Long): Int
    external override fun runFrame(handle: Long): Int
    external override fun copyFramebuffer(handle: Long, dst: ByteBuffer): Int
    external override fun audioRead(handle: Long, out: ShortArray, maxFrames: Int): Int
    external override fun setInput(handle: Long, port: Int, mask: Int)
    external override fun sramSize(handle: Long): Int
    external override fun sramRead(handle: Long): ByteArray
    external override fun sramWrite(handle: Long, data: ByteArray): Int
    external override fun sramDirty(handle: Long): Boolean
    external override fun stateSave(handle: Long, status: IntArray): ByteArray?
    external override fun stateLoad(handle: Long, data: ByteArray): Int

    /** `fb_nes_set_zapper` on port 2: x, y in native pixels, -1, -1 off-screen. */
    external fun setZapper(handle: Long, present: Boolean, x: Int, y: Int, trigger: Boolean)

    /** `fb_nes_set_cheats`: newline-separated codes, "" clears. Applied count; skipped in `rejected[0]`. */
    external fun setCheats(handle: Long, codes: String, rejected: IntArray): Int
}

/** Olive (Game Boy / Color), `fb_gb_*`, CORE-ABI v1.1. */
object GbNative : NativeCore {
    init { NativeLib.ensureLoaded() }

    external override fun abiVersion(): Int
    external override fun abiMinor(): Int
    external override fun create(rom: ByteArray, bios: ByteArray?, status: IntArray): Long
    external override fun destroy(handle: Long)
    external override fun info(handle: Long, out: IntArray)
    external override fun display(handle: Long, out: IntArray)
    external override fun frameSize(handle: Long, out: IntArray)
    external override fun reset(handle: Long): Int
    external override fun runFrame(handle: Long): Int
    external override fun copyFramebuffer(handle: Long, dst: ByteBuffer): Int
    external override fun audioRead(handle: Long, out: ShortArray, maxFrames: Int): Int
    external override fun setInput(handle: Long, port: Int, mask: Int)
    external override fun sramSize(handle: Long): Int
    external override fun sramRead(handle: Long): ByteArray
    external override fun sramWrite(handle: Long, data: ByteArray): Int
    external override fun sramDirty(handle: Long): Boolean
    external override fun stateSave(handle: Long, status: IntArray): ByteArray?
    external override fun stateLoad(handle: Long, data: ByteArray): Int

    /** `fb_gb_set_rtc`: MBC3 clock, local wall time in seconds. */
    external fun setRtc(handle: Long, localUnixSecs: Long)

    /** `fb_gb_set_dmg_palette`: four shades, lightest first, as 12 RGB bytes. */
    external fun setDmgPalette(handle: Long, rgb: ByteArray): Int

    /** `fb_gb_is_color`: the cartridge runs in CGB mode. */
    external fun isColor(handle: Long): Boolean
}

/** Mulberry (SNES), `fb_snes_*`, CORE-ABI v1.1. */
object SnesNative : NativeCore {
    init { NativeLib.ensureLoaded() }

    external override fun abiVersion(): Int
    external override fun abiMinor(): Int
    external override fun create(rom: ByteArray, bios: ByteArray?, status: IntArray): Long
    external override fun destroy(handle: Long)
    external override fun info(handle: Long, out: IntArray)
    external override fun display(handle: Long, out: IntArray)
    external override fun frameSize(handle: Long, out: IntArray)
    external override fun reset(handle: Long): Int
    external override fun runFrame(handle: Long): Int
    external override fun copyFramebuffer(handle: Long, dst: ByteBuffer): Int
    external override fun audioRead(handle: Long, out: ShortArray, maxFrames: Int): Int
    external override fun setInput(handle: Long, port: Int, mask: Int)
    external override fun sramSize(handle: Long): Int
    external override fun sramRead(handle: Long): ByteArray
    external override fun sramWrite(handle: Long, data: ByteArray): Int
    external override fun sramDirty(handle: Long): Boolean
    external override fun stateSave(handle: Long, status: IntArray): ByteArray?
    external override fun stateLoad(handle: Long, data: ByteArray): Int

    /** `fb_snes_cart_chip`: "SuperFX", "SA-1", "DSP-1", ... or "" for none. */
    external fun cartChip(handle: Long): String
}

/** Pear (Nintendo DS), `fb_pear_*`, CORE-ABI v1.2. */
object PearNative : NativeCore {
    init { NativeLib.ensureLoaded() }

    external override fun abiVersion(): Int
    external override fun abiMinor(): Int
    external override fun create(rom: ByteArray, bios: ByteArray?, status: IntArray): Long
    external override fun destroy(handle: Long)
    external override fun info(handle: Long, out: IntArray)
    external override fun display(handle: Long, out: IntArray)
    external override fun frameSize(handle: Long, out: IntArray)
    external override fun reset(handle: Long): Int
    external override fun runFrame(handle: Long): Int
    external override fun copyFramebuffer(handle: Long, dst: ByteBuffer): Int
    external override fun audioRead(handle: Long, out: ShortArray, maxFrames: Int): Int
    external override fun setInput(handle: Long, port: Int, mask: Int)
    external override fun sramSize(handle: Long): Int
    external override fun sramRead(handle: Long): ByteArray
    external override fun sramWrite(handle: Long, data: ByteArray): Int
    external override fun sramDirty(handle: Long): Boolean
    external override fun stateSave(handle: Long, status: IntArray): ByteArray?
    external override fun stateLoad(handle: Long, data: ByteArray): Int

    /** `fb_pear_screens` into `out[0..21]`: count, then four rects of x, y, w, h, touch. */
    external fun screens(handle: Long, out: IntArray)

    /** `fb_pear_set_touch`: the stylus in touch-screen pixels; `down = false` lifts it. */
    external fun setTouch(handle: Long, down: Boolean, x: Int, y: Int)

    /** `fb_pear_set_lid`: true shuts the lid. */
    external fun setLid(handle: Long, closed: Boolean)
}

/** Fig (PlayStation), `fb_fig_*`, CORE-ABI v1.3. `create` boots a PS-X EXE; discs go through [createDisc]. */
object FigNative : NativeCore {
    init { NativeLib.ensureLoaded() }

    external override fun abiVersion(): Int
    external override fun abiMinor(): Int
    external override fun create(rom: ByteArray, bios: ByteArray?, status: IntArray): Long
    external override fun destroy(handle: Long)
    external override fun info(handle: Long, out: IntArray)
    external override fun display(handle: Long, out: IntArray)
    external override fun frameSize(handle: Long, out: IntArray)
    external override fun reset(handle: Long): Int
    external override fun runFrame(handle: Long): Int
    external override fun copyFramebuffer(handle: Long, dst: ByteBuffer): Int
    external override fun audioRead(handle: Long, out: ShortArray, maxFrames: Int): Int
    external override fun setInput(handle: Long, port: Int, mask: Int)
    external override fun sramSize(handle: Long): Int
    external override fun sramRead(handle: Long): ByteArray
    external override fun sramWrite(handle: Long, data: ByteArray): Int
    external override fun sramDirty(handle: Long): Boolean
    external override fun stateSave(handle: Long, status: IntArray): ByteArray?
    external override fun stateLoad(handle: Long, data: ByteArray): Int

    /**
     * A disc's files for [createDisc] / [setDisc]: takes ownership of `fds` (detached
     * descriptors, one per newline-separated name) and returns a handle, or 0 if one isn't
     * usable (all are closed then). Freed with [freeDisc] when CORE-ABI v1.3 §4 allows.
     */
    external fun openDisc(names: String, fds: IntArray): Long
    external fun freeDisc(disc: Long)

    /** `fb_fig_create_disc`: the handle, or 0 with the status in `status[0]`. */
    external fun createDisc(disc: Long, status: IntArray): Long

    /** `fb_fig_set_disc`; `disc` 0 opens the lid and leaves the drive empty. */
    external fun setDisc(handle: Long, disc: Long): Int
    external fun discId(handle: Long): String
    external fun setPad(handle: Long, port: Int, kind: Int)

    /** Left X, left Y, right X, right Y; -32768..32767, Y positive down. */
    external fun setAxes(handle: Long, port: Int, axes: ShortArray)
    external fun padAnalog(handle: Long, port: Int): Boolean

    /** The small motor (0 or 255) and the large one (0-255) into `out[0..2]`. */
    external fun rumble(handle: Long, port: Int, out: IntArray)
    external fun cardSize(handle: Long, slot: Int): Int
    external fun cardRead(handle: Long, slot: Int): ByteArray
    external fun cardWrite(handle: Long, slot: Int, data: ByteArray): Int
    external fun cardDirty(handle: Long, slot: Int): Boolean
    external fun cardInsert(handle: Long, slot: Int, inserted: Boolean)
}

/** Coconut (Atari 2600), `fb_coconut_*`, CORE-ABI v1.3: of v1.3 only the 4:3 flag and `set_axes`. */
object CoconutNative : NativeCore {
    init { NativeLib.ensureLoaded() }

    external override fun abiVersion(): Int
    external override fun abiMinor(): Int
    external override fun create(rom: ByteArray, bios: ByteArray?, status: IntArray): Long
    external override fun destroy(handle: Long)
    external override fun info(handle: Long, out: IntArray)
    external override fun display(handle: Long, out: IntArray)
    external override fun frameSize(handle: Long, out: IntArray)
    external override fun reset(handle: Long): Int
    external override fun runFrame(handle: Long): Int
    external override fun copyFramebuffer(handle: Long, dst: ByteBuffer): Int
    external override fun audioRead(handle: Long, out: ShortArray, maxFrames: Int): Int
    external override fun setInput(handle: Long, port: Int, mask: Int)
    external override fun sramSize(handle: Long): Int
    external override fun sramRead(handle: Long): ByteArray
    external override fun sramWrite(handle: Long, data: ByteArray): Int
    external override fun sramDirty(handle: Long): Boolean
    external override fun stateSave(handle: Long, status: IntArray): ByteArray?
    external override fun stateLoad(handle: Long, data: ByteArray): Int

    /** Left X, left Y, right X, right Y; left X is the port's paddle knob in paddle mode. */
    external fun setAxes(handle: Long, port: Int, axes: ShortArray)
}

/** Kiwi (PC Engine / TurboGrafx-16), `fb_kiwi_*`, CORE-ABI v1.1 plus the region and pad extras. */
object KiwiNative : NativeCore {
    init { NativeLib.ensureLoaded() }

    external override fun abiVersion(): Int
    external override fun abiMinor(): Int
    external override fun create(rom: ByteArray, bios: ByteArray?, status: IntArray): Long
    external override fun destroy(handle: Long)
    external override fun info(handle: Long, out: IntArray)
    external override fun display(handle: Long, out: IntArray)
    external override fun frameSize(handle: Long, out: IntArray)
    external override fun reset(handle: Long): Int
    external override fun runFrame(handle: Long): Int
    external override fun copyFramebuffer(handle: Long, dst: ByteBuffer): Int
    external override fun audioRead(handle: Long, out: ShortArray, maxFrames: Int): Int
    external override fun setInput(handle: Long, port: Int, mask: Int)
    external override fun sramSize(handle: Long): Int
    external override fun sramRead(handle: Long): ByteArray
    external override fun sramWrite(handle: Long, data: ByteArray): Int
    external override fun sramDirty(handle: Long): Boolean
    external override fun stateSave(handle: Long, status: IntArray): ByteArray?
    external override fun stateLoad(handle: Long, data: ByteArray): Int

    /** `fb_kiwi_set_region`: true is a TurboGrafx-16 (US, the default), false a PC Engine. */
    external fun setRegion(handle: Long, us: Boolean)

    /** `fb_kiwi_set_six_button`: the Avenue Pad 6 (III-VI on X, Y, L, R) or the 2-button pad. */
    external fun setSixButton(handle: Long, on: Boolean)
}

/** Cherry (Master System / Game Gear), `fb_cherry_*`, CORE-ABI v1.1 plus `create_named`. */
object CherryNative : NativeCore {
    init { NativeLib.ensureLoaded() }

    external override fun abiVersion(): Int
    external override fun abiMinor(): Int
    external override fun create(rom: ByteArray, bios: ByteArray?, status: IntArray): Long
    external override fun destroy(handle: Long)
    external override fun info(handle: Long, out: IntArray)
    external override fun display(handle: Long, out: IntArray)
    external override fun frameSize(handle: Long, out: IntArray)
    external override fun reset(handle: Long): Int
    external override fun runFrame(handle: Long): Int
    external override fun copyFramebuffer(handle: Long, dst: ByteBuffer): Int
    external override fun audioRead(handle: Long, out: ShortArray, maxFrames: Int): Int
    external override fun setInput(handle: Long, port: Int, mask: Int)
    external override fun sramSize(handle: Long): Int
    external override fun sramRead(handle: Long): ByteArray
    external override fun sramWrite(handle: Long, data: ByteArray): Int
    external override fun sramDirty(handle: Long): Boolean
    external override fun stateSave(handle: Long, status: IntArray): ByteArray?
    external override fun stateLoad(handle: Long, data: ByteArray): Int

    /** `fb_cherry_create_named`: the handle, or 0 with the status in `status[0]`; "" is `create`. */
    external fun createNamed(rom: ByteArray, fileName: String, status: IntArray): Long
}

/** Durian (Neo Geo), `fb_durian_*`, CORE-ABI v1.4: zip sets through `FbFile`, the machine, the calendar, the cabinet. */
object DurianNative : NativeCore {
    init { NativeLib.ensureLoaded() }

    external override fun abiVersion(): Int
    external override fun abiMinor(): Int
    external override fun create(rom: ByteArray, bios: ByteArray?, status: IntArray): Long
    external override fun destroy(handle: Long)
    external override fun info(handle: Long, out: IntArray)
    external override fun display(handle: Long, out: IntArray)
    external override fun frameSize(handle: Long, out: IntArray)
    external override fun reset(handle: Long): Int
    external override fun runFrame(handle: Long): Int
    external override fun copyFramebuffer(handle: Long, dst: ByteBuffer): Int
    external override fun audioRead(handle: Long, out: ShortArray, maxFrames: Int): Int
    external override fun setInput(handle: Long, port: Int, mask: Int)
    external override fun sramSize(handle: Long): Int
    external override fun sramRead(handle: Long): ByteArray
    external override fun sramWrite(handle: Long, data: ByteArray): Int
    external override fun sramDirty(handle: Long): Boolean
    external override fun stateSave(handle: Long, status: IntArray): ByteArray?
    external override fun stateLoad(handle: Long, data: ByteArray): Int

    /**
     * Files for [createFiles] / [parentSet] / [setName]: takes ownership of `fds` (detached
     * descriptors, one per newline-separated name) and returns a handle, or 0 (all closed).
     * Freed with [freeFiles] right after the call: Durian keeps nothing.
     */
    external fun openFiles(names: String, fds: IntArray): Long
    external fun freeFiles(files: Long)

    /** `fb_durian_create_files` (files[0] the game): the handle, or 0 with the status in `status[0]`. */
    external fun createFiles(files: Long, status: IntArray): Long

    /** `fb_durian_parent_set` on the first file: the parent set a zip needs, "" for none. */
    external fun parentSet(files: Long): String

    /** `fb_durian_set_name` on the first file: the set a zip holds, "" for an unknown one. */
    external fun setName(files: Long): String
    external fun title(handle: Long): String
    external fun gameId(handle: Long): String

    /** `fb_durian_set_machine`: system 0 MVS, 1 AES; region 0 Japan, 1 USA, 2 Europe. */
    external fun setMachine(handle: Long, system: Int, region: Int): Int

    /** `fb_durian_set_cab` from free play, coins 1 and 2, credits 1 and 2, demo sound. */
    external fun setCab(handle: Long, cab: IntArray): Int

    /** `fb_durian_set_rtc`: the MVS calendar, local wall time in seconds. */
    external fun setRtc(handle: Long, localUnixSecs: Long)
}

/** Plum (Genesis / Mega Drive), `fb_plum_*`, CORE-ABI v1.3: v1.1 plus the 4:3 flag, no extras. */
object PlumNative : NativeCore {
    init { NativeLib.ensureLoaded() }

    external override fun abiVersion(): Int
    external override fun abiMinor(): Int
    external override fun create(rom: ByteArray, bios: ByteArray?, status: IntArray): Long
    external override fun destroy(handle: Long)
    external override fun info(handle: Long, out: IntArray)
    external override fun display(handle: Long, out: IntArray)
    external override fun frameSize(handle: Long, out: IntArray)
    external override fun reset(handle: Long): Int
    external override fun runFrame(handle: Long): Int
    external override fun copyFramebuffer(handle: Long, dst: ByteBuffer): Int
    external override fun audioRead(handle: Long, out: ShortArray, maxFrames: Int): Int
    external override fun setInput(handle: Long, port: Int, mask: Int)
    external override fun sramSize(handle: Long): Int
    external override fun sramRead(handle: Long): ByteArray
    external override fun sramWrite(handle: Long, data: ByteArray): Int
    external override fun sramDirty(handle: Long): Boolean
    external override fun stateSave(handle: Long, status: IntArray): ByteArray?
    external override fun stateLoad(handle: Long, data: ByteArray): Int
}

/**
 * Kumquat (PlayStation Portable), `fb_kumquat_*`, CORE-ABI v1.6: UMD images through `FbFile`,
 * the memory-stick folder, the game's id and title, a core-less probe, and the nub (`set_axes`).
 */
object KumquatNative : NativeCore {
    init { NativeLib.ensureLoaded() }

    external override fun abiVersion(): Int
    external override fun abiMinor(): Int
    external override fun create(rom: ByteArray, bios: ByteArray?, status: IntArray): Long
    external override fun destroy(handle: Long)
    external override fun info(handle: Long, out: IntArray)
    external override fun display(handle: Long, out: IntArray)
    external override fun frameSize(handle: Long, out: IntArray)
    external override fun reset(handle: Long): Int
    external override fun runFrame(handle: Long): Int
    external override fun copyFramebuffer(handle: Long, dst: ByteBuffer): Int
    external override fun audioRead(handle: Long, out: ShortArray, maxFrames: Int): Int
    external override fun setInput(handle: Long, port: Int, mask: Int)
    external override fun sramSize(handle: Long): Int
    external override fun sramRead(handle: Long): ByteArray
    external override fun sramWrite(handle: Long, data: ByteArray): Int
    external override fun sramDirty(handle: Long): Boolean
    external override fun stateSave(handle: Long, status: IntArray): ByteArray?
    external override fun stateLoad(handle: Long, data: ByteArray): Int

    /**
     * Files for [createDisc] / [probe]: takes ownership of `fds` (detached descriptors, one per
     * newline-separated name) and returns a handle, or 0 (all closed). A set given to
     * [createDisc] lives until the core is destroyed; one given to [probe] is freed right after.
     */
    external fun openFiles(names: String, fds: IntArray): Long
    external fun freeFiles(files: Long)

    /** `fb_kumquat_create_disc` (files[0] the image): the handle, or 0 with the status in `status[0]`. */
    external fun createDisc(files: Long, status: IntArray): Long

    /**
     * `fb_kumquat_probe` on the first file: "<game_id>\n<title>", with `flags[0]` the status and
     * `flags[1]` 1 for an encrypted game; null when the status isn't OK.
     */
    external fun probe(files: Long, flags: IntArray): String?

    /** `fb_kumquat_set_memstick`: the folder that is `ms0:/`, "" for no stick. */
    external fun setMemstick(handle: Long, dir: String): Int
    external fun memstickWrites(handle: Long): Long
    external fun gameId(handle: Long): String
    external fun title(handle: Long): String

    /** The nub: left X, left Y (-32768..32767, Y positive down); the right stick is ignored. */
    external fun setAxes(handle: Long, port: Int, axes: ShortArray)
}

/** Starfruit (Nintendo 64), `fb_starfruit_*`, CORE-ABI v1.5. */
object StarfruitNative : NativeCore {
    init { NativeLib.ensureLoaded() }

    external override fun abiVersion(): Int
    external override fun abiMinor(): Int
    external override fun create(rom: ByteArray, bios: ByteArray?, status: IntArray): Long
    external override fun destroy(handle: Long)
    external override fun info(handle: Long, out: IntArray)
    external override fun display(handle: Long, out: IntArray)
    external override fun frameSize(handle: Long, out: IntArray)
    external override fun reset(handle: Long): Int
    external override fun runFrame(handle: Long): Int
    external override fun copyFramebuffer(handle: Long, dst: ByteBuffer): Int
    external override fun audioRead(handle: Long, out: ShortArray, maxFrames: Int): Int
    external override fun setInput(handle: Long, port: Int, mask: Int)
    external override fun sramSize(handle: Long): Int
    external override fun sramRead(handle: Long): ByteArray
    external override fun sramWrite(handle: Long, data: ByteArray): Int
    external override fun sramDirty(handle: Long): Boolean
    external override fun stateSave(handle: Long, status: IntArray): ByteArray?
    external override fun stateLoad(handle: Long, data: ByteArray): Int

    /** The stick (left X, left Y) and the C buttons past half deflection (right X, right Y). */
    external fun setAxes(handle: Long, port: Int, axes: ShortArray)

    /** v1.5 `set_pak`: 0 none, 1 Controller Pak, 2 Rumble Pak. */
    external fun setPak(handle: Long, port: Int, kind: Int)
    external fun setExpansion(handle: Long, on: Boolean): Int
    external fun gameId(handle: Long): String

    /** The Rumble Pak's motor (0 or 255) into `out[0]`; `out[1]` is always 0. */
    external fun rumble(handle: Long, port: Int, out: IntArray)

    /** Controller `slot`'s Controller Pak (32768 bytes, plugged in or not); clears its dirty flag. */
    external fun cardRead(handle: Long, slot: Int): ByteArray
    external fun cardWrite(handle: Long, slot: Int, data: ByteArray): Int
    external fun cardDirty(handle: Long, slot: Int): Boolean
}
