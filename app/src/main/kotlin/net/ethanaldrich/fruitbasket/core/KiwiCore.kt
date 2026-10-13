package net.ethanaldrich.fruitbasket.core

/**
 * Kiwi (PC Engine / TurboGrafx-16) over `fb_kiwi_*`, CORE-ABI v1.1 plus two extras.
 *
 * 256x240 base, 256 / 341 / 512 wide by the dot clock (all the same TV width, so every frame is
 * drawn into the base rectangle), 8/7 on a TV and deliberately not 4:3; one port; the 2 KB backup
 * RAM is always there. The region and the pad are host inputs set right after create, before the
 * save is restored and the first frame runs (UI-SPEC 16).
 */
class KiwiCore(rom: ByteArray, us: Boolean = true, sixButton: Boolean = false) : FruitCore(Fruit.KIWI, rom) {
    init {
        KiwiNative.setRegion(handle, us)
        KiwiNative.setSixButton(handle, sixButton)
    }
}

/** The PC Engine's region from a file name's tags (UI-SPEC 16). */
object KiwiRegion {
    private val japan = setOf("japan", "j")
    private val us = setOf("usa", "u", "world", "w")

    /**
     * False (a PC Engine) when one of the name's (...) groups lists Japan or J and none of its
     * items is USA, U, World or W; otherwise true (a TurboGrafx-16, the default). Items are split
     * on commas, case-insensitively: "(Japan)" and "(J)" are Japan, "(Japan, USA)" and no tag US.
     */
    fun isUs(fileName: String): Boolean {
        val groups = Regex("""\(([^)]*)\)""").findAll(fileName).map { m ->
            m.groupValues[1].split(',').map { it.trim().lowercase() }.toSet()
        }
        return groups.none { items -> items.any { it in japan } && items.none { it in us } }
    }
}
