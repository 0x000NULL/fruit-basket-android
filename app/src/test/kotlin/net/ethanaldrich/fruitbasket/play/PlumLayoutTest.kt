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

    /** An image interleaved as a copier writes an .smd: the 512-byte header, then each 16 KB block's odd bytes, then its even ones. */
    private fun smd(raw: ByteArray): ByteArray {
        val out = ByteArray(512 + raw.size)
        out[8] = 0xAA.toByte()
        out[9] = 0xBB.toByte()
        var o = 512
        for (b in raw.indices step 0x4000) {
            for (i in b + 1 until b + 0x4000 step 2) out[o++] = raw[i]
            for (i in b until b + 0x4000 step 2) out[o++] = raw[i]
        }
        return out
    }

    @Test
    fun theHeaderListsTheSixButtonPad() {
        assertTrue(PlumHeader.sixButton(header("J6")))
        assertFalse(PlumHeader.sixButton(header("J")))
        assertFalse(PlumHeader.sixButton(header("JD")))
        assertFalse("too short for a header", PlumHeader.sixButton(ByteArray(16)))
        // An .smd is read through its de-interleaved first block, as plum reads it.
        val six = header("J6").copyOf(0x8000)
        val three = header("J").copyOf(0x8000)
        assertTrue(PlumHeader.looksInterleaved(smd(six), smd(six).size.toLong()))
        assertFalse(PlumHeader.looksInterleaved(six, six.size.toLong()))
        assertTrue(PlumHeader.sixButton(smd(six)))
        assertFalse("an .smd isn't assumed 6-button", PlumHeader.sixButton(smd(three)))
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
