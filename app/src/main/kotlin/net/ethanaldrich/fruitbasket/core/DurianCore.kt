package net.ethanaldrich.fruitbasket.core

import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Durian (Neo Geo MVS / AES) over `fb_durian_*`, CORE-ABI v1.4.
 *
 * A game is a MAME-style zip set (a clone also needs its parent's zip) or a `.neo`, always booted
 * through `create_files`: files[0] is the game, the rest only parent candidates, read through the
 * same fd trampoline as Fig's discs. Durian reads everything during the call and keeps nothing, so
 * the files are closed as soon as it returns. 304x224 drawn 4:3, two ports, a fixed 67,584-byte
 * save (the memory card, then the MVS backup RAM). The machine, region and free play are power-on
 * settings applied right after create; the MVS calendar follows local time (UI-SPEC 18).
 */
class DurianCore private constructor(handle: Long) : FruitCore(Fruit.DURIAN, handle) {
    /** A `.neo` in memory (tests); the app boots every game with [boot]. */
    constructor(rom: ByteArray) : this(create(DurianNative, rom, null))

    companion object {
        /** Boots `files` (files[0] the game). The files are closed again before this returns. */
        fun boot(files: List<File>): DurianCore {
            val set = openFiles(files)
            val status = IntArray(1)
            val h = try {
                DurianNative.createFiles(set, status)
            } finally {
                DurianNative.freeFiles(set) // Durian keeps nothing (v1.4)
            }
            return DurianCore(checkCreated(h, status[0]))
        }

        /**
         * What a zip is, from its central directory only: the canonical set it holds and the
         * parent set it needs ("" for none or unknown). Both "" for a file that can't be read.
         */
        fun index(file: File): DurianSetInfo = try {
            val set = openFiles(listOf(file))
            try {
                DurianSetInfo(DurianNative.setName(set), DurianNative.parentSet(set))
            } finally {
                DurianNative.freeFiles(set)
            }
        } catch (_: CoreException) {
            DurianSetInfo("", "")
        }

        private fun openFiles(files: List<File>): Long {
            require(files.none { '\n' in it.name }) { "a file name has a newline" }
            val fds = IntArray(files.size)
            var opened = 0
            try {
                for (f in files) {
                    fds[opened] = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).detachFd()
                    opened++
                }
            } catch (e: Exception) {
                for (i in 0 until opened) ParcelFileDescriptor.adoptFd(fds[i]).close()
                throw CoreException(CoreError.ROM)
            }
            val set = DurianNative.openFiles(files.joinToString("\n") { it.name }, fds)
            if (set == 0L) throw CoreException(CoreError.ROM)
            return set
        }

        /** The default cabinet, the backup RAM's own: 1 coin 1 credit, 1 coin 2 credits, demo sound. */
        private val DEFAULT_COINS = intArrayOf(1, 1, 1, 2, 1)
    }

    /** The set database's title ("Durian Hello"), or the `.neo` header's name. */
    val title: String = DurianNative.title(handle)

    /** Saves and states key on it: the canonical set name, or `neo-<ngh>-<P hash>`. */
    val gameId: String = DurianNative.gameId(handle)

    init {
        setClock()
    }

    override fun loadState(data: ByteArray) {
        super.loadState(data)
        // A state carries the calendar as it was; it follows the device.
        setClock()
    }

    /** The MVS calendar follows local time. Called after create and after every [loadState]. */
    fun setClock(millis: Long = System.currentTimeMillis()) = DurianNative.setRtc(handle, localUnixSeconds(millis))

    /** The power-on settings: applied at once before the first frame, else at the next reset. */
    fun setMachine(machine: DurianMachine) {
        CoreError.check(DurianNative.setMachine(handle, if (machine.aes) 1 else 0, machine.region.code))
        CoreError.check(DurianNative.setCab(handle, intArrayOf(if (machine.freePlay) 1 else 0, *DEFAULT_COINS)))
    }
}

/** A zip's set and the parent set it needs (`set_name`, `parent_set`). */
data class DurianSetInfo(val setName: String, val parentSet: String)

/** The Neo Geo's region (`set_machine`). */
enum class DurianRegion(val id: String, val code: Int, val title: String) {
    JAPAN("japan", 0, "Japan"),
    USA("usa", 1, "USA"),
    EUROPE("europe", 2, "Europe");

    companion object {
        fun of(id: String?): DurianRegion = entries.firstOrNull { it.id == id } ?: USA
    }
}

/** One game's machine (Game sheet › Settings… › Machine): MVS (default) or AES, the region, free play. */
data class DurianMachine(val aes: Boolean = false, val region: DurianRegion = DurianRegion.USA, val freePlay: Boolean = false)
