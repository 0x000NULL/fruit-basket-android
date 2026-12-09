package net.ethanaldrich.fruitbasket.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The fruits built into the app (iOS `Fruit`). */
enum class Fruit(
    val id: String,
    val title: String,
    /** Console label. Olive games are labelled GB or GBC per game. */
    val system: String,
    /** "No. N" in the mockups. */
    val number: Int,
    val romExtensions: List<String>,
) {
    STRAWBERRY("strawberry", "Strawberry", "GBA", 2, listOf("gba")),
    CRABAPPLE("crabapple", "Crabapple", "NES", 7, listOf("nes")),

    /** Game Boy and Game Boy Color (CORE-ABI v1.1, `fb_gb_*`). */
    OLIVE("olive", "Olive", "GB", 9, listOf("gb", "gbc")),

    /** Super Nintendo (CORE-ABI v1.1, `fb_snes_*`): variable frame size, 8:7 pixels. */
    MULBERRY("mulberry", "Mulberry", "SNES", 8, listOf("sfc", "smc")),

    /**
     * Nintendo DS (CORE-ABI v1.2, `fb_pear_*`): two screens stacked in one 256x384 frame, the
     * bottom one a touch screen.
     */
    PEAR("pear", "Pear", "DS", 10, listOf("nds")),

    /**
     * PlayStation (CORE-ABI v1.3, `fb_fig_*`): a 4:3 picture whatever the frame size. A game is
     * a folder of disc images (cue + bins, or a lone .iso / .bin) or a loose PS-X .exe; see
     * `FigLayout`.
     */
    FIG("fig", "Fig", "PS1", 4, listOf("cue", "iso", "bin", "exe")),

    /**
     * Atari 2600 (CORE-ABI v1.3, `fb_coconut_*`): a fixed window drawn 4:3, the console's
     * switches on port 0, paddles through `set_axes`, no saves (UI-SPEC 15). `.a26` only, so a
     * `.bin` stays Fig's.
     */
    COCONUT("coconut", "Coconut", "2600", 22, listOf("a26")),

    /**
     * PC Engine / TurboGrafx-16 (CORE-ABI v1.1 + extras, `fb_kiwi_*`): 256 / 341 / 512 wide in a
     * 256x240 picture, 8/7 on a TV, the region from the file name and an optional 6-button pad
     * (UI-SPEC 16).
     */
    KIWI("kiwi", "Kiwi", "PCE", 18, listOf("pce")),

    /**
     * Master System and Game Gear (CORE-ABI v1.1 + `create_named`, `fb_cherry_*`): created with the
     * file name; the core then says which system it is (UI-SPEC 17). Labelled SMS or GG per game.
     */
    CHERRY("cherry", "Cherry", "SMS", 17, listOf("sms", "gg")),

    /**
     * Neo Geo MVS / AES (CORE-ABI v1.4, `fb_durian_*`): a `.neo`, or a MAME-style zip set that the
     * importer recognises by its P ROM (never by the `.zip` extension alone), booted through
     * `create_files` with its parent's zip among the candidates (UI-SPEC 18).
     */
    DURIAN("durian", "Durian", "Neo Geo", 21, listOf("neo")),

    /**
     * Genesis / Mega Drive (CORE-ABI v1.3, `fb_plum_*`: v1.1 plus the 4:3 flag): the 3- or
     * 6-button pad the header lists (UI-SPEC 19). `.bin` stays Fig's.
     */
    PLUM("plum", "Plum", "Genesis", 11, listOf("md", "gen", "smd")),

    /**
     * PlayStation Portable (CORE-ABI v1.6, `fb_kumquat_*`): UMD images (`.iso` `.cso` `.chd`, read
     * through FbFile callbacks) and homebrew (`.pbp` `.elf`), the memory stick a folder shared by
     * every PSP game, keyed by the probe's game_id, on the frame queue (UI-SPEC 20). A `.iso` is
     * Kumquat's only when the probe accepts it; otherwise it stays Fig's.
     */
    KUMQUAT("kumquat", "Kumquat", "PSP", 14, listOf("iso", "cso", "chd", "pbp", "elf")),

    /**
     * Nintendo 64 (CORE-ABI v1.5, `fb_starfruit_*`): a cartridge in any byte order, variable size
     * drawn 4:3, the stick and the C buttons, the save chip as `<game_id>.sav` and the Controller
     * Pak as `<game_id>.mpk`, keyed by the header's game_id, on the frame queue (UI-SPEC 21).
     */
    STARFRUIT("starfruit", "Starfruit", "N64", 5, listOf("z64", "n64", "v64"));

    /** Every console the fruit plays, for the Basket and First run ("GB · GBC"). */
    val consoles: String get() = when (this) {
        OLIVE -> "GB · GBC"
        KIWI -> "PCE · TG16"
        CHERRY -> "SMS · GG"
        PLUM -> "Genesis · Mega Drive"
        else -> system
    }

    /**
     * The battery save's extension beside the ROM: `.srm` for SNES, `.mcd` (memory card 1, the
     * raw image other PS1 emulators use) for Fig, `.sav` otherwise.
     */
    val saveExtension: String get() = when (this) {
        MULBERRY -> "srm"
        FIG -> "mcd"
        else -> "sav"
    }

    /** The linked FFI crate's version, e.g. "1.7.1+d79e86a". */
    val coreVersion: String
        get() = when (this) {
            STRAWBERRY -> NativeBuild.gbaVersion()
            CRABAPPLE -> NativeBuild.nesVersion()
            OLIVE -> NativeBuild.gbVersion()
            MULBERRY -> NativeBuild.snesVersion()
            PEAR -> NativeBuild.pearVersion()
            FIG -> NativeBuild.figVersion()
            COCONUT -> NativeBuild.coconutVersion()
            KIWI -> NativeBuild.kiwiVersion()
            CHERRY -> NativeBuild.cherryVersion()
            DURIAN -> NativeBuild.durianVersion()
            PLUM -> NativeBuild.plumVersion()
            KUMQUAT -> NativeBuild.kumquatVersion()
            STARFRUIT -> NativeBuild.starfruitVersion()
        }

    internal val native: NativeCore
        get() = when (this) {
            STRAWBERRY -> GbaNative
            CRABAPPLE -> NesNative
            OLIVE -> GbNative
            MULBERRY -> SnesNative
            PEAR -> PearNative
            FIG -> FigNative
            COCONUT -> CoconutNative
            KIWI -> KiwiNative
            CHERRY -> CherryNative
            DURIAN -> DurianNative
            PLUM -> PlumNative
            KUMQUAT -> KumquatNative
            STARFRUIT -> StarfruitNative
        }

    fun makeCore(rom: ByteArray): FruitCore = when (this) {
        STRAWBERRY -> GbaCore(rom)
        CRABAPPLE -> NesCore(rom)
        OLIVE -> OliveCore(rom)
        MULBERRY -> MulberryCore(rom)
        PEAR -> PearCore(rom)
        FIG -> FigCore(rom)
        COCONUT -> CoconutCore(rom)
        KIWI -> KiwiCore(rom)
        CHERRY -> CherryCore(rom)
        DURIAN -> DurianCore(rom)
        PLUM -> PlumCore(rom)
        KUMQUAT -> KumquatCore(rom)
        STARFRUIT -> StarfruitCore(rom)
    }

    /**
     * Frames run ahead of the display on the frame queue (UI-SPEC 7) at this depth when Settings ›
     * Play › Frame queue is on; 0 keeps the lockstep loop. Kumquat's and Starfruit's frames vary a
     * lot in cost (an N64 game does a whole frame's work in one field, then idles).
     */
    val queueDepth: Int get() = if (this == KUMQUAT || this == STARFRUIT) 2 else 0

    companion object {
        fun forExtension(ext: String): Fruit? = entries.firstOrNull { ext.lowercase() in it.romExtensions }
    }
}

/** `FbInfo`. */
data class CoreInfo(
    val width: Int,
    val height: Int,
    val fpsNum: Int,
    val fpsDen: Int,
    val sampleRate: Int,
    val ports: Int,
) {
    /** fps_num can exceed Int.MAX_VALUE in principle (it is a u32); read both as unsigned. */
    val fps: Double get() = fpsNum.toUInt().toDouble() / fpsDen.toUInt().toDouble()

    internal constructor(a: IntArray) : this(a[0], a[1], a[2], a[3], a[4], a[5])
}

/**
 * `FbDisplay` (CORE-ABI v1.1). v1.0 cores report one built from `FbInfo`: a fixed size and square
 * pixels.
 */
data class CoreDisplay(
    /** The picture's size in lo-res pixels: what integer scale is measured against. */
    val baseWidth: Int,
    val baseHeight: Int,
    /** The largest frame the core can produce (the framebuffer's capacity). */
    val maxWidth: Int,
    val maxHeight: Int,
    /** Pixel aspect of a base pixel on a TV (SNES: 8/7). */
    val tvParNum: Int,
    val tvParDen: Int,
    /** The frame size can change between frames (`fb_<x>_frame_size`). */
    val variableSize: Boolean,
    /**
     * v1.3 `FB_DISPLAY_ASPECT_4_3`: every frame fills a 4:3 picture, whatever its size (Fig).
     * It wins over [logicalSize]'s hi-res and interlace rules.
     */
    val aspect43: Boolean = false,
) {
    val tvPar: Double get() = tvParNum.toDouble() / tvParDen

    /**
     * A frame's size in base pixels: frames wider than the base (SNES hi-res, Kiwi's 341 / 512
     * dot clocks) count as the base width, and interlaced frames (over 1.5x the base height) as
     * half their height.
     */
    fun logicalSize(frameWidth: Int, frameHeight: Int): Pair<Int, Int> {
        // The 4:3 picture on the base height: integer scale means N times the base height
        // (CORE-ABI v1.3 §1), and every frame is drawn into it as it is.
        if (aspect43) return maxOf(Math.round(baseHeight * 4.0 / 3).toInt(), 1) to maxOf(baseHeight, 1)
        if (!variableSize) return maxOf(frameWidth, 1) to maxOf(frameHeight, 1)
        val width = if (frameWidth > baseWidth) baseWidth else frameWidth
        // Interlaced frames are about twice the base height (SNES 448 / 478 over 224). Kiwi's
        // max (263) is only overscan, so its 224-242 line frames stay as they are.
        val height = if (frameHeight * 2 > baseHeight * 3) frameHeight / 2 else frameHeight
        return maxOf(width, 1) to maxOf(height, 1)
    }

    companion object {
        const val FLAG_VARIABLE_SIZE = 1

        /** v1.3, a constant rather than an `FbDisplayFlags` variant. */
        const val FLAG_ASPECT_4_3 = 2

        internal fun from(a: IntArray) = CoreDisplay(
            a[0], a[1], a[2], a[3], maxOf(a[4], 1), maxOf(a[5], 1), a[6] and FLAG_VARIABLE_SIZE != 0,
            a[6] and FLAG_ASPECT_4_3 != 0,
        )
    }
}

/**
 * CORE-ABI's input mask: GBA hardware bit order, one layout for every core. NES ignores L/R;
 * X and Y (v1.1, bits 10/11) are SNES, DS and PS1 only (Coconut's X flips TV TYPE) and the v1.0 cores ignore them; bits
 * 12-16 (v1.3) are the PS1's L2, R2, L3, R3 and the DualShock's Analog button (the N64's Z is
 * L2); bits 17-20 (v1.5) are the N64's C buttons.
 */
@JvmInline
value class InputMask(val raw: Int) {
    operator fun plus(other: InputMask) = InputMask(raw or other.raw)
    operator fun minus(other: InputMask) = InputMask(raw and other.raw.inv())
    operator fun contains(other: InputMask) = raw and other.raw == other.raw

    companion object {
        val NONE = InputMask(0)
        val A = InputMask(1 shl 0)
        val B = InputMask(1 shl 1)
        val SELECT = InputMask(1 shl 2)
        val START = InputMask(1 shl 3)
        val RIGHT = InputMask(1 shl 4)
        val LEFT = InputMask(1 shl 5)
        val UP = InputMask(1 shl 6)
        val DOWN = InputMask(1 shl 7)
        val R = InputMask(1 shl 8)
        val L = InputMask(1 shl 9)
        val X = InputMask(1 shl 10)
        val Y = InputMask(1 shl 11)
        val L2 = InputMask(1 shl 12)
        val R2 = InputMask(1 shl 13)
        val L3 = InputMask(1 shl 14)
        val R3 = InputMask(1 shl 15)

        /** The DualShock's mode button: a press toggles analog mode unless the game locked it. */
        val ANALOG = InputMask(1 shl 16)

        /** v1.5: the N64's C buttons. */
        val C_UP = InputMask(1 shl 17)
        val C_DOWN = InputMask(1 shl 18)
        val C_LEFT = InputMask(1 shl 19)
        val C_RIGHT = InputMask(1 shl 20)
    }
}

/** One screen inside the frame (CORE-ABI v1.2 `FbScreenRect`), in framebuffer pixels. */
data class CoreScreen(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    /** Touches on this screen go to [FruitCore.setTouch], in this screen's own pixels. */
    val touch: Boolean,
) {
    companion object {
        const val MAX_SCREENS = 4

        /** `FbScreens` flattened as `count`, then four rects of x, y, w, h, touch: the first `count`. */
        internal fun list(a: IntArray): List<CoreScreen> =
            (0 until a[0].coerceIn(0, MAX_SCREENS)).map { i ->
                val o = 1 + i * 5
                CoreScreen(a[o], a[o + 1], a[o + 2], a[o + 3], a[o + 4] != 0)
            }
    }
}

/** A non-OK `FbStatus`. */
enum class CoreError(val status: Int) {
    ARGUMENT(1), ROM(2), BIOS(3), STATE(4), SAVE(5), PANIC(6), UNKNOWN(-1);

    companion object {
        const val OK = 0

        fun of(status: Int): CoreError = entries.firstOrNull { it.status == status } ?: UNKNOWN

        fun check(status: Int) {
            if (status != OK) throw CoreException(of(status), status)
        }
    }
}

class CoreException(val error: CoreError, val status: Int = error.status) :
    Exception("core error ${error.name.lowercase()} (FbStatus $status)")

/**
 * One emulator core behind CORE-ABI v1 (iOS `FruitCore`), over its [NativeCore].
 *
 * Not thread-safe (CORE-ABI): call a core from one thread at a time. In the app that is the
 * emulation thread. [close] destroys the native core; the object is dead afterwards.
 */
abstract class FruitCore protected constructor(
    val fruit: Fruit,
    /** A live core from `create` (or v1.3's `create_disc`); this object owns it. */
    handle: Long,
) : AutoCloseable {
    protected constructor(fruit: Fruit, rom: ByteArray, bios: ByteArray? = null) :
        this(fruit, create(fruit.native, rom, bios))

    protected val native: NativeCore = fruit.native
    private val ints = IntArray(7)

    protected var handle: Long = handle
        private set

    companion object {
        /** `create`'s handle, or the status as a [CoreException]. */
        internal fun create(native: NativeCore, rom: ByteArray, bios: ByteArray?): Long {
            val status = IntArray(1)
            val h = native.create(rom, bios, status)
            return checkCreated(h, status[0])
        }

        /** A NULL core with FB_OK would be a core bug; report it as a bad ROM, as Swift does. */
        internal fun checkCreated(h: Long, status: Int): Long {
            if (h == 0L) {
                val s = if (status == CoreError.OK) CoreError.ROM.status else status
                throw CoreException(CoreError.of(s), s)
            }
            return h
        }
    }

    val info: CoreInfo = native.info(handle, ints).let { CoreInfo(ints) }

    /** v1.1 `FbDisplay`; v1.0 cores report their fixed `info` size. */
    val display: CoreDisplay = native.display(handle, ints).let { CoreDisplay.from(ints) }

    /** The current frame's pixels (RGBA8888, packed at its width), filled by [framebuffer]. */
    private val pixels: ByteBuffer =
        ByteBuffer.allocateDirect(display.maxWidth * display.maxHeight * 4).order(ByteOrder.nativeOrder())

    fun reset() = CoreError.check(native.reset(handle))

    /** Runs to the next V-Blank. */
    fun runFrame() = CoreError.check(native.runFrame(handle))

    /** The size of the current frame (v1.1 `frame_size`; the fixed `info` size on v1.0). */
    val frameSize: Pair<Int, Int>
        get() {
            native.frameSize(handle, ints)
            return ints[0] to ints[1]
        }

    /**
     * The current frame, copied out: `frameSize` pixels, RGBA8888 (R,G,B,A in memory, A = 255),
     * row stride `width * 4`. The buffer is reused by the next call; position 0, limit = the
     * frame's byte count. After `reset`/`loadState` it shows the old picture until `runFrame`.
     */
    fun framebuffer(): ByteBuffer {
        val n = native.copyFramebuffer(handle, pixels)
        check(n >= 0) { "framebuffer larger than the display's max size" }
        pixels.clear()
        pixels.limit(n)
        return pixels
    }

    /**
     * Up to `maxFrames` stereo frames (interleaved L,R) at 48 kHz; returns frames written. Call
     * it every frame and loop while it returns `maxFrames`.
     */
    fun readAudio(out: ShortArray, maxFrames: Int = out.size / 2): Int =
        native.audioRead(handle, out, maxFrames)

    fun setInput(port: Int, mask: InputMask) = native.setInput(handle, port, mask.raw)

    /**
     * v1.2 `screens`: the screens a multi-screen frame holds, constant for the core's lifetime.
     * Empty (the default) means the whole frame is one picture.
     */
    open val screens: List<CoreScreen> get() = emptyList()

    /**
     * v1.2 `set_touch`: the stylus on the touch screen, in its own pixels; null lifts it. Holds
     * until the next call, so call it per change. A no-op for cores without a touch screen.
     */
    open fun setTouch(point: Pair<Int, Int>?) = Unit

    /**
     * Battery save size, 0 if none. A DS core reports 0 until the game first touches its save
     * chip (CORE-ABI v1.2 rule a), so re-read it rather than caching it.
     */
    val sramSize: Int get() = native.sramSize(handle)

    /** Exactly the bytes to persist as the save file. A complete read clears [sramDirty]. */
    fun readSram(): ByteArray = native.sramRead(handle)

    /**
     * Call after init, before the first frame, with exactly what [readSram] returned. A DS core
     * takes it while [sramSize] is still 0 and sizes its chip from it (v1.2 rule b).
     */
    fun writeSram(data: ByteArray) = CoreError.check(native.sramWrite(handle, data))

    val sramDirty: Boolean get() = native.sramDirty(handle)

    fun saveState(): ByteArray {
        val status = IntArray(1)
        val bytes = native.stateSave(handle, status)
        CoreError.check(status[0])
        return bytes ?: throw CoreException(CoreError.STATE)
    }

    open fun loadState(data: ByteArray) = CoreError.check(native.stateLoad(handle, data))

    /** The native core has been released. */
    val isClosed: Boolean get() = handle == 0L

    override fun close() {
        if (handle != 0L) {
            native.destroy(handle)
            handle = 0L
        }
    }
}

/** Seconds since the epoch in local wall time, the clock carts' contract (`set_rtc`). */
internal fun localUnixSeconds(millis: Long = System.currentTimeMillis()): Long =
    millis / 1000 + java.util.TimeZone.getDefault().getOffset(millis) / 1000
