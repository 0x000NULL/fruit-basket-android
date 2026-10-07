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
    PEAR("pear", "Pear", "DS", 10, listOf("nds"));

    /** Every console the fruit plays, for the Basket and First run ("GB · GBC"). */
    val consoles: String get() = if (this == OLIVE) "GB · GBC" else system

    /** The battery save's extension beside the ROM: `.srm` for SNES, `.sav` otherwise. */
    val saveExtension: String get() = if (this == MULBERRY) "srm" else "sav"

    /** The linked FFI crate's version, e.g. "1.7.1+064d643". */
    val coreVersion: String
        get() = when (this) {
            STRAWBERRY -> NativeBuild.gbaVersion()
            CRABAPPLE -> NativeBuild.nesVersion()
            OLIVE -> NativeBuild.gbVersion()
            MULBERRY -> NativeBuild.snesVersion()
            PEAR -> NativeBuild.pearVersion()
        }

    internal val native: NativeCore
        get() = when (this) {
            STRAWBERRY -> GbaNative
            CRABAPPLE -> NesNative
            OLIVE -> GbNative
            MULBERRY -> SnesNative
            PEAR -> PearNative
        }

    fun makeCore(rom: ByteArray): FruitCore = when (this) {
        STRAWBERRY -> GbaCore(rom)
        CRABAPPLE -> NesCore(rom)
        OLIVE -> OliveCore(rom)
        MULBERRY -> MulberryCore(rom)
        PEAR -> PearCore(rom)
    }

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
) {
    val tvPar: Double get() = tvParNum.toDouble() / tvParDen

    /**
     * A frame's size in base pixels: 512-wide hi-res frames count as the base width, and
     * interlaced frames (taller than any progressive one) as half their height.
     */
    fun logicalSize(frameWidth: Int, frameHeight: Int): Pair<Int, Int> {
        if (!variableSize) return maxOf(frameWidth, 1) to maxOf(frameHeight, 1)
        val width = if (frameWidth > baseWidth) baseWidth else frameWidth
        val height = if (frameHeight > maxHeight / 2 + 1) frameHeight / 2 else frameHeight
        return maxOf(width, 1) to maxOf(height, 1)
    }

    companion object {
        const val FLAG_VARIABLE_SIZE = 1

        internal fun from(a: IntArray) = CoreDisplay(
            a[0], a[1], a[2], a[3], maxOf(a[4], 1), maxOf(a[5], 1), a[6] and FLAG_VARIABLE_SIZE != 0,
        )
    }
}

/**
 * CORE-ABI's input mask: GBA hardware bit order, one layout for every core. NES ignores L/R;
 * X and Y (v1.1, bits 10/11) are SNES and DS only and the v1.0 cores ignore them.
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
    rom: ByteArray,
    bios: ByteArray? = null,
) : AutoCloseable {
    protected val native: NativeCore = fruit.native
    private val ints = IntArray(7)

    protected var handle: Long = run {
        val status = IntArray(1)
        val h = native.create(rom, bios, status)
        if (h == 0L) {
            // A NULL core with FB_OK would be a core bug; report it as a bad ROM, as Swift does.
            val s = if (status[0] == CoreError.OK) CoreError.ROM.status else status[0]
            throw CoreException(CoreError.of(s), s)
        }
        h
    }
        private set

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
