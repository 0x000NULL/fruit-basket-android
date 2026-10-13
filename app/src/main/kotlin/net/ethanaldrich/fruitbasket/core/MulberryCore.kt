package net.ethanaldrich.fruitbasket.core

/**
 * Mulberry (Super Nintendo) over `fb_snes_*`, CORE-ABI v1.1.
 *
 * 256x224 base at 39375000/655171 Hz (~60.1), two ports. The frame size follows the game: 512
 * wide in hi-res modes, 448 (or 478 with overscan) lines when interlaced. Each frame is packed
 * at its own width, so `frameSize` must be read after every `runFrame`. `.smc` copier headers
 * are stripped by the core.
 */
class MulberryCore(rom: ByteArray) : FruitCore(Fruit.MULBERRY, rom) {
    /** The cartridge's enhancement chip ("SuperFX", "SA-1", "DSP-1", ...), or "" for none. */
    val cartChip: String = SnesNative.cartChip(handle)
}

/**
 * Pixel aspect for SNES pictures (Mulberry mocks: Aspect "8:7 · square" / "4:3 · TV"). Square
 * shows each base pixel square (256x224 is 8:7). TV stretches the width by the core's `tv_par`
 * (8/7), the shape a CRT gave it, about 4:3.
 */
enum class PixelAspect(
    val id: String,
    /** Pause's segment titles. */
    val title: String,
    /** Settings' longer titles. */
    val settingsTitle: String,
) {
    SQUARE("square", "8:7", "8:7 · square pixels"),
    TV("tv", "4:3 · TV", "4:3 · TV");

    /** Pause's segment title for a fruit: Kiwi's own "Square" / "TV" (8:7 and 4:3 are SNES numbers). */
    fun title(fruit: Fruit): String = if (fruit == Fruit.KIWI) (if (this == SQUARE) "Square" else "TV") else title

    /** Horizontal stretch for a display: 1, or its `tv_par`. */
    fun par(display: CoreDisplay): Double = if (this == TV) display.tvPar else 1.0

    companion object {
        val DEFAULT = SQUARE

        fun of(id: String?): PixelAspect? = entries.firstOrNull { it.id == id }
    }
}
