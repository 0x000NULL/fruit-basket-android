package net.ethanaldrich.fruitbasket.core

/**
 * Pear (Nintendo DS) over `fb_pear_*`, CORE-ABI v1.2.
 *
 * One 256x384 frame at 16756991/280095 Hz (~59.83), one port with all twelve buttons: the top
 * screen in rows 0-191 and the bottom (touch) screen in rows 192-383, as [screens] says. The app
 * draws each screen where its layout wants and sends stylus touches through [setTouch]. No BIOS
 * (HLE).
 *
 * Saves: a DS header doesn't give the save chip's size, so `sramSize` is 0 until the game first
 * uses the chip, or until a restored `.sav` sizes it (v1.2 rules a and b). States carry the chip
 * (about 5.5 MB each). Touch and lid are host inputs: they survive `reset` and `loadState`
 * (rule d).
 *
 * `runFrame` is synchronous, but inside it the 3D engine renders on worker threads; the
 * emulation thread runs at display priority (`EmulationLoop`) so a frame isn't held up behind
 * background work.
 */
class PearCore(rom: ByteArray) : FruitCore(Fruit.PEAR, rom) {
    override val screens: List<CoreScreen> =
        IntArray(1 + CoreScreen.MAX_SCREENS * 5).also { PearNative.screens(handle, it) }.let(CoreScreen::list)

    /** Bottom-screen pixels (0..255, 0..191); null lifts the pen. A point off the screen lifts it too. */
    override fun setTouch(point: Pair<Int, Int>?) {
        if (point != null) PearNative.setTouch(handle, true, point.first, point.second)
        else PearNative.setTouch(handle, false, 0, 0)
    }

    /**
     * The hinge: closed sends a game that supports it to sleep (black frames, the audio pace
     * kept). A player action from Pause, never automatic.
     */
    fun setLid(closed: Boolean) = PearNative.setLid(handle, closed)
}
