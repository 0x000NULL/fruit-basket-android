package net.ethanaldrich.fruitbasket.core

/**
 * Olive (Game Boy / Game Boy Color) over `fb_gb_*`, CORE-ABI v1.1.
 *
 * 160x144 at 262144/4389 Hz (~59.73), one port, fixed picture size.
 */
class OliveCore(rom: ByteArray) : FruitCore(Fruit.OLIVE, rom) {
    /**
     * CGB mode (v1.1 `fb_gb_is_color`): Color games keep their own colours, and the DMG palette
     * doesn't apply.
     */
    val isColor: Boolean = GbNative.isColor(handle)

    init {
        setClock()
    }

    override fun loadState(data: ByteArray) {
        super.loadState(data)
        // A state carries the clock it was saved with; the cartridge clock follows the device.
        setClock()
    }

    /** MBC3 cartridge clock follows local time. Called after init and after every [loadState]. */
    fun setClock(millis: Long = System.currentTimeMillis()) =
        GbNative.setRtc(handle, localUnixSeconds(millis))

    /** The four shades for monochrome games, from the next frame. Ignored for Color games. */
    fun setPalette(palette: DmgPalette) = CoreError.check(GbNative.setDmgPalette(handle, palette.rgb))
}

/** The DMG palettes from the Olive mocks (Olive-Pause / Olive-Desk-Palette), lightest first. */
enum class DmgPalette(
    val id: String,
    val title: String,
    /** From Olive-Desk-Palette. */
    val blurb: String,
    /** The four shades as 0xRRGGBB, lightest first. */
    val shades: List<Int>,
) {
    PEA_SOUP("peaSoup", "Pea soup", "the first screen", listOf(0x9BBC0F, 0x8BAC0F, 0x306230, 0x0F380F)),
    POCKET("pocket", "Pocket", "the smaller, greyer one", listOf(0xC4CFA1, 0x8B956D, 0x4D533C, 0x1F1F1F)),
    BACKLIGHT("backlight", "Backlight", "lit from behind", listOf(0x6FD1B0, 0x3FA588, 0x1E6A5A, 0x0B3B33)),
    PAPER("paper", "Paper", "the basket's own", listOf(0xF0E8D8, 0xB8B0A0, 0x6E685C, 0x181818));

    /** `fb_gb_set_dmg_palette`'s 12 bytes: 4 x RGB. */
    val rgb: ByteArray
        get() = shades.flatMap { listOf(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF) }
            .map { it.toByte() }.toByteArray()

    companion object {
        val DEFAULT = PEA_SOUP

        fun of(id: String?): DmgPalette? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Reads a Game Boy ROM header without a core: byte 0x143 is the CGB flag (0x80 works on both,
 * 0xC0 is Color only). Used for library labels and the All / Game Boy / Color chips.
 */
object GameBoyHeader {
    fun isColor(rom: ByteArray): Boolean {
        if (rom.size <= 0x143) return false
        val flag = rom[0x143].toInt() and 0xFF
        return flag == 0x80 || flag == 0xC0
    }
}
