package net.ethanaldrich.fruitbasket.core

/** Crabapple (NES) over `fb_nes_*`. The region is detected from the header. */
class NesCore(rom: ByteArray) : FruitCore(Fruit.CRABAPPLE, rom) {
    /**
     * Zapper on port 2. `present == false` plugs the pad back in. `aim` is in native pixels
     * (256x240); null aims off-screen.
     */
    fun setZapper(present: Boolean, aim: Pair<Int, Int>?, trigger: Boolean) =
        NesNative.setZapper(handle, present, aim?.first ?: -1, aim?.second ?: -1, trigger)

    /**
     * One Game Genie / raw code or `+` chain per entry; an empty list clears them all. Returns
     * how many applied and how many were rejected.
     */
    fun setCheats(codes: List<String>): Pair<Int, Int> {
        val rejected = IntArray(1)
        val applied = NesNative.setCheats(handle, codes.joinToString("\n"), rejected)
        return applied to rejected[0]
    }
}
