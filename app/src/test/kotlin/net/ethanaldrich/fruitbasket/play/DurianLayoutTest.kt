package net.ethanaldrich.fruitbasket.play

import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.layout.Box
import net.ethanaldrich.fruitbasket.layout.Insets
import net.ethanaldrich.fruitbasket.storage.NeoGeoSets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Durian (UI-SPEC 18): which zips are Neo Geo sets, and the A-D pad with Coin or Select. */
class DurianLayoutTest {
    @Test
    fun aSetIsAZipWithAPRom() {
        assertTrue(NeoGeoSets.isSet(listOf("201-p1.p1", "201-s1.s1")))
        assertTrue(NeoGeoSets.isSet(listOf("sub/abc-p1.bin")))
        assertTrue(NeoGeoSets.isSet(listOf("SP-S2.SP2")))
        assertTrue(NeoGeoSets.isSet(listOf("x.EP1")))
        assertFalse(NeoGeoSets.isSet(listOf("game.sfc")))
        assertFalse(NeoGeoSets.isSet(listOf("Quest.cue", "Quest.bin")))
        assertFalse(NeoGeoSets.isSet(listOf("p1.txt", "readme.p10")))
    }

    private val sizes = listOf(
        Triple(393f, 852f, Insets(59f, 0f, 34f, 0f)),
        Triple(360f, 780f, Insets(24f, 0f, 16f, 0f)),
        Triple(852f, 393f, Insets(0f, 59f, 21f, 0f)),
        Triple(852f, 393f, Insets(0f, 0f, 21f, 59f)),
    )

    @Test
    fun bothMachinesStayOnScreenWithoutOverlaps() {
        for (aes in listOf(false, true)) for ((w, h, safe) in sizes) {
            val layout = OverlayLayout.make(Fruit.DURIAN, w, h, safe, aes = aes)
            val screen = Box(0f, 0f, w, h)
            layout.items.forEachIndexed { i, a ->
                assertTrue("aes=$aes ${w}x$h ${a.label} off screen: ${a.frame}", a.frame in screen)
                for (b in layout.items.drop(i + 1)) {
                    assertFalse("aes=$aes ${w}x$h ${a.label} overlaps ${b.label}", a.frame.intersects(b.frame))
                }
            }
        }
    }

    @Test
    fun theButtonsAreTheirBits() {
        fun buttons(aes: Boolean) = OverlayLayout.make(Fruit.DURIAN, 393f, 852f, Insets(59f, 0f, 34f, 0f), aes = aes)
            .items.mapNotNull { (it.control as? OverlayControl.Button)?.let { b -> it.label to b.bit } }.toMap()
        val pad = mapOf("A" to InputMask.B, "B" to InputMask.A, "C" to InputMask.Y, "D" to InputMask.X, "Start" to InputMask.START)
        assertEquals(pad + ("Coin" to InputMask.L), buttons(aes = false))
        assertEquals(pad + ("Select" to InputMask.SELECT), buttons(aes = true))
    }
}
