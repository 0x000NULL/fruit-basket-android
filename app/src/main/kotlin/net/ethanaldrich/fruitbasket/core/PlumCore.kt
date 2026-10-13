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

/** Reads a Genesis header without a core (UI-SPEC 19), as Olive reads 0x143. */
object PlumHeader {
    /**
     * The cart lists a 6-button pad: '6' in the I/O field ($190-$19F). A `.smd` is interleaved
     * (the core de-interleaves it), so it counts as 6-button.
     */
    fun sixButton(rom: ByteArray, extension: String): Boolean {
        if (extension.equals("smd", ignoreCase = true)) return true
        if (rom.size < 0x1A0) return false
        return (0x190 until 0x1A0).any { rom[it] == '6'.code.toByte() }
    }

    /** [sixButton] from the file's first bytes. */
    fun sixButton(file: File): Boolean = try {
        val head = ByteArray(0x1A0)
        val n = file.inputStream().use { input ->
            var got = 0
            while (got < head.size) {
                val r = input.read(head, got, head.size - got)
                if (r < 0) break
                got += r
            }
            got
        }
        sixButton(if (n == head.size) head else head.copyOf(n), file.extension)
    } catch (_: Exception) {
        false
    }
}
