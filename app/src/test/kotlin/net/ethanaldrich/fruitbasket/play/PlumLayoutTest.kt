package net.ethanaldrich.fruitbasket.play

import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.core.PlumHeader
import net.ethanaldrich.fruitbasket.layout.Box
import net.ethanaldrich.fruitbasket.layout.Insets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plum (UI-SPEC 19): the header's 3 / 6-button pad, and both overlays. */
class PlumLayoutTest {
    private fun header(io: String): ByteArray = ByteArray(0x200).also { rom ->
        io.forEachIndexed { i, c -> rom[0x190 + i] = c.code.toByte() }
    }

    @Test
    fun theHeaderListsTheSixButtonPad() {
        assertTrue(PlumHeader.sixButton(header("J6"), "md"))
        assertFalse(PlumHeader.sixButton(header("J"), "md"))
        assertFalse(PlumHeader.sixButton(header("JD"), "gen"))
        assertTrue("an .smd counts as 6-button", PlumHeader.sixButton(header("J"), "SMD"))
        assertFalse("too short for a header", PlumHeader.sixButton(ByteArray(16), "md"))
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
            val layout = OverlayLayout.make(Fruit.PLUM, w, h, safe, sixButton = six)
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
        fun buttons(six: Boolean) = OverlayLayout.make(Fruit.PLUM, 393f, 852f, Insets(59f, 0f, 34f, 0f), sixButton = six)
            .items.mapNotNull { (it.control as? OverlayControl.Button)?.let { b -> it.label to b.bit } }.toMap()
        val three = mapOf("A" to InputMask.Y, "B" to InputMask.B, "C" to InputMask.A, "Start" to InputMask.START)
        assertEquals(three, buttons(false))
        assertEquals(
            three + mapOf("X" to InputMask.L, "Y" to InputMask.X, "Z" to InputMask.R, "Mode" to InputMask.SELECT),
            buttons(true),
        )
    }
}
