package net.ethanaldrich.fruitbasket.core

import java.io.File

/**
 * Plum (Genesis / Mega Drive) over `fb_plum_*`, CORE-ABI v1.3 (v1.1 plus the 4:3 flag).
 *
 * 320x224 base (PAL 240), 256 or 320 wide, 448 in interlace, every frame drawn into the base 4:3
 * picture; two ports; battery RAM or EEPROM when the cart has one. The core plugs in a 6-button
 * pad when the header lists one, so the app mirrors that from the header ([PlumHeader]).
 */
class PlumCore(rom: ByteArray) : FruitCore(Fruit.PLUM, rom)

/** Reads a Genesis header without a core, the way plum reads it (UI-SPEC 19), as Olive reads 0x143. */
object PlumHeader {
    private const val COPIER = 512
    private const val BLOCK = 0x4000

    /**
     * The cart lists a 6-button pad: '6' in the device support field ($190-$19F), as plum's
     * `Plum::new` decides. An interleaved `.smd` is read through its first block de-interleaved.
     * `head` is the image's start (at least 512 + 16 KB of it for an `.smd`); `size` its whole
     * length.
     */
    fun sixButton(head: ByteArray, size: Long = head.size.toLong()): Boolean {
        val image = if (looksInterleaved(head, size)) firstBlock(head) ?: return false else head
        if (image.size < 0x1A0) return false
        return (0x190 until 0x1A0).any { image[it] == '6'.code.toByte() }
    }

    /** plum's `looks_interleaved`: a 512-byte copier header with $AA $BB at bytes 8 and 9, then whole 16 KB blocks. */
    fun looksInterleaved(head: ByteArray, size: Long): Boolean =
        size > COPIER && (size - COPIER) % BLOCK == 0L && head.size > 9 &&
            head[8] == 0xAA.toByte() && head[9] == 0xBB.toByte()

    /** plum's `deinterleave` of the first block only: its first half holds the odd bytes. */
    private fun firstBlock(head: ByteArray): ByteArray? {
        if (head.size < COPIER + BLOCK) return null
        val half = BLOCK / 2
        val out = ByteArray(BLOCK)
        for (i in 0 until half) {
            out[2 * i + 1] = head[COPIER + i]
            out[2 * i] = head[COPIER + half + i]
        }
        return out
    }

    /** [sixButton] from the file's first 16.5 KB and its length. */
    fun sixButton(file: File): Boolean = try {
        val head = ByteArray(COPIER + BLOCK)
        val n = file.inputStream().use { input ->
            var got = 0
            while (got < head.size) {
                val r = input.read(head, got, head.size - got)
                if (r < 0) break
                got += r
            }
            got
        }
        sixButton(if (n == head.size) head else head.copyOf(n), file.length())
    } catch (_: Exception) {
        false
    }
}
