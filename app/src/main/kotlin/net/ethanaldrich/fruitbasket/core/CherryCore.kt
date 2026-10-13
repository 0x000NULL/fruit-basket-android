package net.ethanaldrich.fruitbasket.core

/**
 * Cherry (Master System / Game Gear) over `fb_cherry_*`, CORE-ABI v1.1 plus `create_named`.
 *
 * Always created with the file name (UI-SPEC 17): `.gg` / `.sms` pick the system and the tags the
 * region. After that the core says what it is: a Master System is 256x224 (8/7, two ports), a
 * Game Gear 160x144 (1:1, one port). Every cart reports 32 KB of cart RAM; the game decides by
 * writing it whether it has a battery, and a state load rolls it back.
 */
class CherryCore private constructor(handle: Long) : FruitCore(Fruit.CHERRY, handle) {
    /** `fileName` "" is plain `create` (the header decides). */
    constructor(rom: ByteArray, fileName: String = "") : this(createNamed(rom, fileName))

    companion object {
        private fun createNamed(rom: ByteArray, fileName: String): Long {
            val status = IntArray(1)
            return checkCreated(CherryNative.createNamed(rom, fileName, status), status[0])
        }
    }

    /** A Game Gear (160x144, one port), from the core, never from the extension. */
    val isGameGear: Boolean get() = info.ports == 1
}
