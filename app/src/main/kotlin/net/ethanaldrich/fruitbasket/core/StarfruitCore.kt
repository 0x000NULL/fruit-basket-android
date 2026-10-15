package net.ethanaldrich.fruitbasket.core

import java.io.File

/**
 * Starfruit (Nintendo 64) over `fb_starfruit_*`, CORE-ABI v1.5 (UI-SPEC 21).
 *
 * A cartridge in memory in any byte order (`.z64`, `.v64`, `.n64`). 320x240 base, variable size
 * up to 640x576, every frame 4:3; four ports, of which the app plugs in port 0 only (the core's
 * default). The stick is `set_axes`' left stick; the C buttons are mask bits 17-20 or the right
 * stick past half deflection. The cartridge's save chip is `sram_*` (0 until the game settles it);
 * the Controller Pak is card slot 0, 32 KiB, readable and writable whether or not it's plugged
 * in. The Expansion Pak is in by default and the app never changes it.
 */
class StarfruitCore(rom: ByteArray) : FruitCore(Fruit.STARFRUIT, rom) {
    /** Saves, states, covers and play time key on it: the desktop's save stem (CORE-ABI v1.5 rule (c)). */
    val gameId: String = StarfruitNative.gameId(handle)

    /** v1.5 `set_pak`: the pak in controller `port`. A host input; it reads to the game as a swap. */
    fun setPak(port: Int, pak: N64Pak) = StarfruitNative.setPak(handle, port, pak.kind)

    /** v1.5 `set_expansion`: a power-on setting (at once before the first frame, else at the next reset). */
    fun setExpansion(on: Boolean) = CoreError.check(StarfruitNative.setExpansion(handle, on))

    /** Left X, left Y (the stick), right X, right Y (the C buttons); -32768..32767, Y positive down. */
    fun setAxes(port: Int, axes: ShortArray) = StarfruitNative.setAxes(handle, port, axes)

    private val motor = IntArray(2)

    /** The Rumble Pak's motor in `port` after the last frame (the N64's motor is on or off). */
    fun rumble(port: Int = 0): Boolean {
        StarfruitNative.rumble(handle, port, motor)
        return motor[0] != 0 || motor[1] != 0
    }

    /** Controller `slot`'s Controller Pak, 32768 bytes; clears its dirty flag. */
    fun cardRead(slot: Int = 0): ByteArray = StarfruitNative.cardRead(handle, slot)
    fun cardWrite(slot: Int, data: ByteArray) = CoreError.check(StarfruitNative.cardWrite(handle, slot, data))
    fun cardDirty(slot: Int = 0): Boolean = StarfruitNative.cardDirty(handle, slot)

    companion object {
        /** A Controller Pak's size (n64brew: one bank). */
        const val CONTROLLER_PAK_BYTES = 32768
    }
}

/** What sits in the controller's slot (v1.5 `set_pak`'s kinds). Game sheet › Settings… › Controller pak. */
enum class N64Pak(val kind: Int, val label: String, val key: String) {
    NONE(0, "None", "none"),
    CONTROLLER(1, "Controller Pak", "controller"),
    RUMBLE(2, "Rumble Pak", "rumble");

    companion object {
        val DEFAULT = CONTROLLER

        fun of(key: String?): N64Pak = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/**
 * The N64 cartridge header, read by the app so the Library never makes a core (UI-SPEC 21): the
 * game_id of CORE-ABI v1.5 rule (c), computed exactly as starfruit's `Cart::game_id`.
 */
object N64Header {
    /** The byte order from the first word: big-endian (.z64), 16-bit swapped (.v64), 32-bit little-endian (.n64). */
    private enum class Order { BIG, SWAPPED, LITTLE }

    private fun order(b: ByteArray): Order? = when {
        b.size < 4 -> null
        b[0] == 0x80.toByte() -> Order.BIG
        b[0] == 0x37.toByte() && b[1] == 0x80.toByte() -> Order.SWAPPED
        b[0] == 0x40.toByte() && b[3] == 0x80.toByte() -> Order.LITTLE
        else -> null
    }

    /** `b` rewritten to big-endian in place (a trailing partial word left as it is). */
    private fun normalize(b: ByteArray, order: Order) {
        when (order) {
            Order.BIG -> Unit
            Order.SWAPPED -> for (i in 0 until b.size / 2 * 2 step 2) {
                val t = b[i]; b[i] = b[i + 1]; b[i + 1] = t
            }
            Order.LITTLE -> for (i in 0 until b.size / 4 * 4 step 4) {
                var t = b[i]; b[i] = b[i + 3]; b[i + 3] = t
                t = b[i + 1]; b[i + 1] = b[i + 2]; b[i + 2] = t
            }
        }
    }

    private fun be32(b: ByteArray, at: Int): Long =
        ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or
            ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)

    private fun isAlnum(b: Byte): Boolean = b in '0'.code.toByte()..'9'.code.toByte() ||
        b in 'A'.code.toByte()..'Z'.code.toByte() || b in 'a'.code.toByte()..'z'.code.toByte()

    /** The header's size; the core refuses anything smaller than its 4 KiB boot area. */
    private const val BOOT_SIZE = 0x1000

    /**
     * The game_id of a whole image in any byte order, or null when it isn't an N64 cartridge
     * (no byte-order mark, or under 4 KiB). `rom` is not changed.
     */
    fun gameId(rom: ByteArray): String? {
        if (rom.size < BOOT_SIZE) return null
        val o = order(rom) ?: return null
        val b = rom.copyOf()
        normalize(b, o)
        return idOf(b)
    }

    /** As [gameId], reading the header first and the whole file only when the CRC words are blank. */
    fun gameId(file: File): String? {
        val head = ByteArray(0x40)
        val n = file.inputStream().use { input ->
            var got = 0
            while (got < head.size) {
                val r = input.read(head, got, head.size - got)
                if (r < 0) break
                got += r
            }
            got
        }
        if (n < head.size || file.length() < BOOT_SIZE) return null
        val o = order(head) ?: return null
        normalize(head, o)
        if (hasCode(head) || be32(head, 0x10) != 0L || be32(head, 0x14) != 0L) return idOf(head)
        return gameId(file.readBytes())
    }

    private fun hasCode(b: ByteArray) = (0x3B..0x3E).all { isAlnum(b[it]) }

    /** Rule (c) on a big-endian image (or its header, when the code or the CRCs decide it). */
    private fun idOf(b: ByteArray): String {
        val crc1 = be32(b, 0x10)
        val crc2 = be32(b, 0x14)
        return if (hasCode(b)) {
            val code = (0x3B..0x3E).map { b[it].toInt().toChar().lowercaseChar() }.joinToString("")
            "$code-%08x".format(crc1)
        } else if (crc1 != 0L || crc2 != 0L) {
            "n64-%08x%08x".format(crc1, crc2)
        } else {
            var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
            for (x in b) h = (h xor (x.toLong() and 0xFF)) * 0x100000001b3L
            "n64-%016x".format(h)
        }
    }
}
