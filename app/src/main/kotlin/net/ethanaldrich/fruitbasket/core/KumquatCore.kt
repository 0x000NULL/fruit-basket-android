package net.ethanaldrich.fruitbasket.core

import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Kumquat (PlayStation Portable) over `fb_kumquat_*`, CORE-ABI v1.6 (UI-SPEC 20).
 *
 * A UMD image (`.iso`, `.cso`, `.chd`) boots through [boot]: it's never read into memory, but
 * opened read-only, its descriptor detached and handed to fbandroid, whose read callback `pread`s
 * it on the emulation thread, as Fig's discs. The image stays open until [close] (v1.3's rule: a
 * UMD is read while the game runs). Homebrew (`.pbp`, `.elf`) is created from its bytes.
 *
 * 480x272 at 59.94 Hz, square pixels, fixed size, one port; the nub is `set_axes`' left stick. No
 * battery save: games save to the memory stick, a folder the app owns ([setMemstick]), shared by
 * every PSP game. States are about 36 MB and never hold the UMD or the stick.
 */
class KumquatCore private constructor(handle: Long, private var files: Long) : FruitCore(Fruit.KUMQUAT, handle) {
    /** A PBP or ELF in memory. */
    constructor(exe: ByteArray) : this(create(KumquatNative, exe, null), 0L)

    companion object {
        /** UMD images: booted with [boot], never loaded into memory. */
        val IMAGE_EXTENSIONS = listOf("iso", "cso", "chd")

        /** Boots `file` by its kind: an image through [bootImage], a PBP / ELF from its bytes. */
        fun boot(file: File): KumquatCore =
            if (file.extension.lowercase() in IMAGE_EXTENSIONS) bootImage(file) else KumquatCore(file.readBytes())

        /** Boots a UMD image. On failure the file is already closed. */
        fun bootImage(file: File): KumquatCore {
            val set = openFiles(file)
            val status = IntArray(1)
            val h = KumquatNative.createDisc(set, status)
            if (h == 0L) KumquatNative.freeFiles(set) // the core kept nothing of it
            return KumquatCore(checkCreated(h, status[0]), set)
        }

        /**
         * What `file` is without booting it (v1.6 `probe`): its game_id, title and whether it's
         * encrypted. Null for anything Kumquat can't run that isn't an encrypted game, or a file
         * that can't be opened.
         */
        fun probe(file: File): KumquatProbe? {
            val set = try {
                openFiles(file)
            } catch (_: CoreException) {
                return null
            }
            try {
                val flags = IntArray(2)
                val s = KumquatNative.probe(set, flags) ?: return null
                if (flags[0] != CoreError.OK) return null
                val (id, title) = s.split('\n', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                return KumquatProbe(id, title, flags[1] != 0)
            } finally {
                KumquatNative.freeFiles(set) // probe keeps nothing (v1.6)
            }
        }

        private fun openFiles(file: File): Long {
            require('\n' !in file.name) { "a file name has a newline" }
            val fd = try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).detachFd()
            } catch (e: Exception) {
                throw CoreException(CoreError.ROM)
            }
            val set = KumquatNative.openFiles(file.name, intArrayOf(fd))
            if (set == 0L) throw CoreException(CoreError.ROM)
            return set
        }
    }

    /** States, covers and play time key on it: the DISC_ID in lower case, or `psp-<hash>` for homebrew. */
    val gameId: String = KumquatNative.gameId(handle)

    /** PARAM.SFO's TITLE (a bare ELF's module name), "" if none. */
    val title: String = KumquatNative.title(handle)

    /**
     * The folder that is `ms0:/` (null: no stick). A power-on setting: at once before the first
     * frame, else at the next reset. Throws for a folder that doesn't exist.
     */
    fun setMemstick(dir: File?) = CoreError.check(KumquatNative.setMemstick(handle, dir?.absolutePath ?: ""))

    /** The game's successful writes to the stick since create: monotonic, never reset. */
    val memstickWrites: Long get() = KumquatNative.memstickWrites(handle)

    /** The nub: left X, left Y; -32768..32767, Y positive down. */
    fun setAxes(port: Int, axes: ShortArray) = KumquatNative.setAxes(handle, port, axes)

    override fun close() {
        super.close()
        // After destroy has returned: no read happens after that (v1.3 §4).
        KumquatNative.freeFiles(files)
        files = 0L
    }
}

/** What `fb_kumquat_probe` says of a file: the game key, the title, and whether it's encrypted. */
data class KumquatProbe(val gameId: String, val title: String, val encrypted: Boolean)
