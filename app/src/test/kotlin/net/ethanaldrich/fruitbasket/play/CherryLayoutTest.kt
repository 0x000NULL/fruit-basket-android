package net.ethanaldrich.fruitbasket.play

import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.layout.Box
import net.ethanaldrich.fruitbasket.layout.Insets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cherry (UI-SPEC 17): 1 and 2, and the console key that is Pause on a Master System and Start on a Game Gear. */
class CherryLayoutTest {
    private val sizes = listOf(
        Triple(393f, 852f, Insets(59f, 0f, 34f, 0f)),
        Triple(360f, 780f, Insets(24f, 0f, 16f, 0f)),
        Triple(852f, 393f, Insets(0f, 59f, 21f, 0f)),
        Triple(852f, 393f, Insets(0f, 0f, 21f, 59f)),
    )

    @Test
    fun bothSystemsStayOnScreenWithoutOverlaps() {
        for (gg in listOf(false, true)) for ((w, h, safe) in sizes) {
            val layout = OverlayLayout.make(Fruit.CHERRY, w, h, safe, gameGear = gg)
            val screen = Box(0f, 0f, w, h)
            layout.items.forEachIndexed { i, a ->
                assertTrue("gg=$gg ${w}x$h ${a.label} off screen: ${a.frame}", a.frame in screen)
                for (b in layout.items.drop(i + 1)) {
                    assertFalse("gg=$gg ${w}x$h ${a.label} overlaps ${b.label}", a.frame.intersects(b.frame))
                }
            }
        }
    }

    @Test
    fun theButtonsAreTheirBits() {
        for ((gg, key) in listOf(false to "Pause", true to "Start")) {
            val buttons = OverlayLayout.make(Fruit.CHERRY, 393f, 852f, Insets(59f, 0f, 34f, 0f), gameGear = gg)
                .items.mapNotNull { (it.control as? OverlayControl.Button)?.let { b -> it.label to b.bit } }.toMap()
            assertEquals(mapOf("1" to InputMask.B, "2" to InputMask.A, key to InputMask.START), buttons)
        }
    }
}
