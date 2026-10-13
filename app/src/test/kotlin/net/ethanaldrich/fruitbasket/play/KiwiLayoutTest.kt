package net.ethanaldrich.fruitbasket.play

import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.core.KiwiRegion
import net.ethanaldrich.fruitbasket.layout.Box
import net.ethanaldrich.fruitbasket.layout.Insets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kiwi (UI-SPEC 16): the region from the file name, and both overlays with and without III-VI. */
class KiwiLayoutTest {
    @Test
    fun regionComesFromTheFileName() {
        for (name in listOf("Bonk (USA).pce", "Game (Japan, USA).pce", "Game.pce", "Game (World).pce", "R-Type (U).pce", "Game (J, U).pce")) {
            assertTrue(name, KiwiRegion.isUs(name))
        }
        for (name in listOf("Street Fighter II (Japan).pce", "Game (J).pce", "game (JAPAN) (Rev 1).pce", "Game (En) (Japan).pce")) {
            assertFalse(name, KiwiRegion.isUs(name))
        }
    }

    private val sizes = listOf(
        Triple(393f, 852f, Insets(59f, 0f, 34f, 0f)),
        Triple(360f, 780f, Insets(24f, 0f, 16f, 0f)),
        Triple(852f, 393f, Insets(0f, 59f, 21f, 0f)),
        Triple(852f, 393f, Insets(0f, 0f, 21f, 59f)),
    )

    @Test
    fun bothPadsStayOnScreenWithoutOverlaps() {
        for (six in listOf(false, true)) for ((w, h, safe) in sizes) {
            val layout = OverlayLayout.make(Fruit.KIWI, w, h, safe, sixButton = six)
            val screen = Box(0f, 0f, w, h)
            layout.items.forEachIndexed { i, a ->
                assertTrue("six=$six ${w}x$h ${a.label} off screen: ${a.frame}", a.frame in screen)
                for (b in layout.items.drop(i + 1)) {
                    assertFalse("six=$six ${w}x$h ${a.label} overlaps ${b.label}", a.frame.intersects(b.frame))
                }
            }
        }
    }

    @Test
    fun theButtonsAreTheirBits() {
        fun labels(six: Boolean) = OverlayLayout.make(Fruit.KIWI, 393f, 852f, Insets(59f, 0f, 34f, 0f), sixButton = six)
            .items.mapNotNull { (it.control as? OverlayControl.Button)?.let { b -> it.label to b.bit } }.toMap()
        assertEquals(
            mapOf("II" to InputMask.B, "I" to InputMask.A, "Select" to InputMask.SELECT, "Run" to InputMask.START),
            labels(false),
        )
        assertEquals(
            mapOf(
                "III" to InputMask.X, "II" to InputMask.B, "I" to InputMask.A,
                "IV" to InputMask.Y, "V" to InputMask.L, "VI" to InputMask.R,
                "Select" to InputMask.SELECT, "Run" to InputMask.START,
            ),
            labels(true),
        )
    }
}
