package net.ethanaldrich.fruitbasket.core

import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Fig (PlayStation) over `fb_fig_*`, CORE-ABI v1.3.
 *
 * Booted from a PS-X EXE ([FigCore] with the bytes) or from a disc ([boot] with its files: a
 * cue and the files it names, or a lone .iso / .bin). Disc files are never read into memory:
 * each is opened read-only, its descriptor detached and handed to fbandroid, whose read
 * callback `pread`s it on the emulation thread (no JNI call per sector). This object owns the
 * inserted disc's files and frees them exactly when v1.3 §4 says the core is done with them:
 * after [close], after a [setDisc] that replaced them succeeds, or at once when the call that
 * was given them fails.
 *
 * 320x240 base (288 PAL), drawn as a 4:3 picture whatever the frame size ([CoreDisplay.aspect43]).
 * Two ports; port 0 is a DualShock in digital mode. Memory card 1 is the battery save
 * (`sram_*`, 131072 bytes); card 2 stays empty. States hold the machine only, never the disc or
 * the cards (v1.3 §6).
 */
class FigCore private constructor(handle: Long, private var disc: Long) : FruitCore(Fruit.FIG, handle) {
    /** A PS-X EXE (homebrew, test programs), with the drive empty. */
    constructor(exe: ByteArray) : this(create(FigNative, exe, null), 0L)

    companion object {
        /** Boots a disc from its files. On failure the files are already closed. */
        fun boot(files: List<File>): FigCore {
            val disc = openDisc(files)
            val status = IntArray(1)
            val h = FigNative.createDisc(disc, status)
            if (h == 0L) FigNative.freeDisc(disc) // the core kept nothing of it
            return FigCore(checkCreated(h, status[0]), disc)
        }

        /** The files as a native disc set, or a ROM error if one can't be opened. */
        private fun openDisc(files: List<File>): Long {
            require(files.none { '\n' in it.name }) { "a disc file name has a newline" }
            val fds = IntArray(files.size)
            var opened = 0
            try {
                for (f in files) {
                    fds[opened] = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).detachFd()
                    opened++
                }
            } catch (e: Exception) {
                // Close what was detached so far; openDisc never saw them.
                for (i in 0 until opened) ParcelFileDescriptor.adoptFd(fds[i]).close()
                throw CoreException(CoreError.ROM)
            }
            val disc = FigNative.openDisc(files.joinToString("\n") { it.name }, fds)
            if (disc == 0L) throw CoreException(CoreError.ROM)
            return disc
        }

        const val PAD_NONE = 0
        const val PAD_DIGITAL = 1
        const val PAD_DUALSHOCK = 2
    }

    /** The inserted disc's boot file ("SCUS_941.63"); "" with no disc or an EXE. */
    val discId: String get() = FigNative.discId(handle)

    /**
     * Swaps the disc (null ejects). The core holds the lid open for 60 emulated frames before it
     * closes on the new disc, so the swap finishes after Resume. Throws on a disc the core
     * refuses; the old disc stays in then.
     */
    fun setDisc(files: List<File>?) {
        val next = files?.let(::openDisc) ?: 0L
        val status = FigNative.setDisc(handle, next)
        if (status != CoreError.OK) {
            FigNative.freeDisc(next)
            throw CoreException(CoreError.of(status), status)
        }
        FigNative.freeDisc(disc) // the call that replaced it has returned
        disc = next
    }

    /** True while port's pad is in analog mode (its LED lit); read after a frame. */
    fun padAnalog(port: Int = 0): Boolean = FigNative.padAnalog(handle, port)

    fun setPad(port: Int, kind: Int) = FigNative.setPad(handle, port, kind)

    /** Left X, left Y, right X, right Y; -32768..32767, Y positive down. */
    fun setAxes(port: Int, axes: ShortArray) = FigNative.setAxes(handle, port, axes)

    /** The small motor (0 or 255) and the large one (0-255) after the last frame. */
    fun rumble(port: Int = 0): Pair<Int, Int> = IntArray(2).also { FigNative.rumble(handle, port, it) }.let { it[0] to it[1] }

    fun cardSize(slot: Int) = FigNative.cardSize(handle, slot)
    fun cardRead(slot: Int): ByteArray = FigNative.cardRead(handle, slot)
    fun cardWrite(slot: Int, data: ByteArray) = CoreError.check(FigNative.cardWrite(handle, slot, data))
    fun cardDirty(slot: Int) = FigNative.cardDirty(handle, slot)
    fun cardInsert(slot: Int, inserted: Boolean) = FigNative.cardInsert(handle, slot, inserted)

    override fun close() {
        super.close()
        // After destroy has returned: no read happens after that (v1.3 §4).
        FigNative.freeDisc(disc)
        disc = 0L
    }
}
