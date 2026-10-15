package net.ethanaldrich.fruitbasket.storage

import net.ethanaldrich.fruitbasket.core.Fruit
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.Inflater

/** What a filled state slot shows in Pause. */
data class SlotInfo(val slot: Int, val savedAt: Long, val thumbnail: File?)

/**
 * Save states for one game (UI-SPEC 6; iOS `StateStore`):
 *
 *     <root>/States/<Fruit>/<rom-sha1>/slot1...4.state + .png, auto.state
 *
 * Keyed by the ROM's SHA-1 so renaming or re-importing a game keeps its states. State files are
 * raw-DEFLATE-compressed behind the iOS header ("FBZ1" + raw length), the same bytes iOS
 * writes. Saving over a slot keeps the old files as `.prev` until [commit], so the Saved toast's
 * Undo can restore them. Kumquat's states (about 36 MB, the PSP's RAM) are keyed by game_id and
 * deflated at the fastest level, so the synchronous auto.state write on suspend stays short
 * (UI-SPEC 20: the files aren't shared, so each app keeps its own store's codec).
 */
class StateStore(root: File, fruit: Fruit, romSha1: String) {
    /** What the states are keyed by: the ROM's SHA-1, a Fig disc's disc_id, or a Durian / Kumquat game_id. */
    val key: String = romSha1

    companion object {
        const val SLOT_COUNT = 4
        private val MAGIC = "FBZ1".toByteArray()

        fun folder(root: File, fruit: Fruit, romSha1: String) = File(root, "States/${fruit.title}/$romSha1")

        fun sha1Hex(data: ByteArray): String =
            MessageDigest.getInstance("SHA-1").digest(data).joinToString("") { "%02x".format(it) }

        /** "FBZ1" + raw length (u32 LE) + raw DEFLATE (Apple's `.zlib` is RFC 1951, no header). */
        fun compress(raw: ByteArray, level: Int = Deflater.DEFAULT_COMPRESSION): ByteArray {
            val d = Deflater(level, true)
            d.setInput(raw)
            d.finish()
            val out = ByteArrayOutputStream(raw.size / 4 + 64)
            out.write(MAGIC)
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(raw.size).array())
            val buf = ByteArray(64 * 1024)
            while (!d.finished()) out.write(buf, 0, d.deflate(buf))
            d.end()
            return out.toByteArray()
        }

        fun decompress(file: ByteArray): ByteArray {
            if (file.size < 8 || !file.copyOfRange(0, 4).contentEquals(MAGIC)) throw IOException("not a state file")
            val length = ByteBuffer.wrap(file, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (length < 0) throw IOException("not a state file")
            val inf = Inflater(true)
            inf.setInput(file, 8, file.size - 8)
            val raw = ByteArray(length)
            var n = 0
            try {
                while (n < length && !inf.finished()) {
                    val got = inf.inflate(raw, n, length - n)
                    if (got == 0 && (inf.needsInput() || inf.needsDictionary())) break
                    n += got
                }
            } catch (e: java.util.zip.DataFormatException) {
                throw IOException("not a state file", e)
            } finally {
                inf.end()
            }
            if (n != length) throw IOException("not a state file")
            return raw
        }
    }

    val folder: File = folder(root, fruit, romSha1).apply { mkdirs() }

    /** Kumquat's big states favour speed; the rest keep the default (the same bytes as iOS). */
    private val level = if (fruit == Fruit.KUMQUAT) Deflater.BEST_SPEED else Deflater.DEFAULT_COMPRESSION

    fun stateFile(slot: Int) = File(folder, "slot$slot.state")
    fun thumbnailFile(slot: Int) = File(folder, "slot$slot.png")
    val autoFile get() = File(folder, "auto.state")
    private fun previous(f: File) = File(f.parentFile, f.name + ".prev")

    // ---- Slots ----

    fun info(slot: Int): SlotInfo? {
        val f = stateFile(slot)
        if (!f.isFile) return null
        return SlotInfo(slot, f.lastModified(), thumbnailFile(slot).takeIf { it.isFile })
    }

    fun allInfo(): List<SlotInfo?> = (1..SLOT_COUNT).map { info(it) }

    /**
     * Writes a slot. An existing slot is kept aside as `.prev` (for Undo) until [commit].
     * Returns the replaced slot's info, if there was one.
     */
    fun write(state: ByteArray, thumbnailPng: ByteArray?, slot: Int): SlotInfo? {
        val replaced = info(slot)
        for (f in listOf(stateFile(slot), thumbnailFile(slot))) {
            previous(f).delete()
            if (f.exists() && !f.renameTo(previous(f))) throw IOException("keeping ${f.name}")
        }
        writeAtomically(stateFile(slot)) { it.write(compress(state, level)) }
        if (thumbnailPng != null) writeAtomically(thumbnailFile(slot)) { it.write(thumbnailPng) }
        return replaced
    }

    /** Undo the last write to `slot`: put the previous files back (or empty the slot). */
    fun undo(slot: Int) {
        for (f in listOf(stateFile(slot), thumbnailFile(slot))) {
            f.delete()
            if (previous(f).exists()) previous(f).renameTo(f)
        }
    }

    /** The toast went away without Undo: drop the kept copy. */
    fun commit(slot: Int) {
        for (f in listOf(stateFile(slot), thumbnailFile(slot))) previous(f).delete()
    }

    fun read(slot: Int): ByteArray = decompress(stateFile(slot).readBytes())

    fun delete(slot: Int) {
        for (f in listOf(stateFile(slot), thumbnailFile(slot))) {
            f.delete()
            previous(f).delete()
        }
    }

    // ---- auto.state ----

    fun writeAuto(state: ByteArray) = writeAtomically(autoFile) { it.write(compress(state, level)) }

    fun readAuto(): ByteArray? = try {
        autoFile.takeIf { it.isFile }?.readBytes()?.let { decompress(it) }
    } catch (_: IOException) {
        null
    }

    fun deleteAuto() {
        autoFile.delete()
    }
}
