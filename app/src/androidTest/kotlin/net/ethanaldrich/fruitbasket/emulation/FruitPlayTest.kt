package net.ethanaldrich.fruitbasket.emulation

import androidx.test.ext.junit.runners.AndroidJUnit4
import net.ethanaldrich.fruitbasket.core.DmgPalette
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.core.PixelAspect
import net.ethanaldrich.fruitbasket.core.fnv1a64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A3: every fruit through a running [PlaySession] on the device, with its per-fruit behaviour:
 * NES Turbo and rewind, Olive's palette, Mulberry's frame size and aspect.
 */
@RunWith(AndroidJUnit4::class)
class FruitPlayTest {
    /** A fresh store each time, so no session resumes another's auto.state. */
    private fun session(path: String): PlaySession = TestGames("fruitplay").session(path)

    /** The newest published frame: (generation, width, height, hash). */
    private fun PlaySession.latest(): List<Long> {
        var out = listOf(0L, 0L, 0L, 0L)
        val gen = loop.frames.read(0) { px, w, h -> out = listOf(0L, w.toLong(), h.toLong(), fnv1a64(px).toLong()) }
        return listOf(gen) + out.drop(1)
    }

    private fun PlaySession.use(block: (PlaySession) -> Unit) {
        start()
        try {
            block(this)
        } finally {
            stop()
        }
    }

    @Test
    fun everyFruitRunsAndPublishesItsPicture() {
        val cases = listOf(
            Triple(Fruit.STRAWBERRY, "gba/hello.gba", 240 to 160),
            Triple(Fruit.CRABAPPLE, "nes/AccuracyCoin.nes", 256 to 240),
            Triple(Fruit.OLIVE, "gb/cgb-acid2.gbc", 160 to 144),
            Triple(Fruit.MULBERRY, "snes/hdma-2100-glitch-2ch-0a.sfc", 256 to 224),
            Triple(Fruit.PEAR, "nds/pear-hello.nds", 256 to 384),
            Triple(Fruit.FIG, "ps1/fig-hello.exe", 320 to 240),
            Triple(Fruit.COCONUT, "a26/coconut-hello.a26", 160 to 206),
            Triple(Fruit.KIWI, "pce/kiwi-hello.pce", 256 to 240),
            Triple(Fruit.CHERRY, "sms/cherry-hello.sms", 256 to 224),
            Triple(Fruit.DURIAN, "neo/durian-hello.neo", 304 to 224),
            Triple(Fruit.PLUM, "md/plum-hello.md", 320 to 224),
            // On the frame queue: the presenter publishes what the emulation thread made.
            Triple(Fruit.KUMQUAT, "psp/kumquat-hello.pbp", 480 to 272),
            Triple(Fruit.STARFRUIT, "n64/starfruit-hello.z64", 320 to 237),
        )
        for ((fruit, path, size) in cases) session(path).use { s ->
            Thread.sleep(1500)
            val (gen, w, h) = s.latest()
            assertTrue("$fruit published frames ($gen)", gen > 30)
            assertEquals("$fruit frame size", size, w.toInt() to h.toInt())
        }
    }

    @Test
    fun nesStartsWithTurboAAndRewindsWhileHeld() = session("nes/AccuracyCoin.nes").use { s ->
        assertEquals("Turbo A on by default (mockup)", InputMask.A, s.turbo)
        s.toggleTurbo(InputMask.B)
        assertEquals(InputMask.A + InputMask.B, s.turbo)
        Thread.sleep(2500)
        val kept = s.loop.rewindSecondsKept
        assertTrue("rewind ring is recording ($kept s)", kept > 1.0)
        s.holdRewind(true)
        assertTrue(s.notice!!.startsWith("rewind · last "))
        Thread.sleep(800)
        s.holdRewind(false)
        val after = s.loop.rewindSecondsKept
        assertTrue("stepping back consumed snapshots ($kept → $after)", after < kept - 0.3)
    }

    @Test
    fun rewindIsNesOnly() = session("gba/hello.gba").use { s ->
        assertEquals(InputMask.NONE, s.turbo)
        Thread.sleep(800)
        assertEquals(0.0, s.loop.rewindSecondsKept, 0.0)
        s.holdRewind(true)
        assertEquals(null, s.notice)
        s.holdRewind(false)
    }

    @Test
    fun olivePaletteRepaintsEvenWhilePaused() = session("gb/dmg-acid2.gb").use { s ->
        assertTrue(s.paletteApplies)
        assertEquals(DmgPalette.PEA_SOUP, s.palette)
        Thread.sleep(2500) // past the golden's 120 frames; acid2's picture is static
        s.paused = true
        Thread.sleep(200)
        val before = s.latest()
        s.choosePalette(DmgPalette.PAPER, everyGame = false)
        Thread.sleep(300)
        val after = s.latest()
        assertTrue("a new frame was published while paused", after[0] > before[0])
        assertNotEquals("Paper changed the picture", before[3], after[3])
        // Every pixel is one of Paper's four shades.
        val shades = DmgPalette.PAPER.shades.toSet()
        s.loop.frames.read(0) { px, _, _ ->
            var i = 0
            while (i < px.limit()) {
                val rgb = (px.get(i).toInt() and 0xFF shl 16) or (px.get(i + 1).toInt() and 0xFF shl 8) or
                    (px.get(i + 2).toInt() and 0xFF)
                assertTrue("pixel %06x".format(rgb), rgb in shades)
                i += 4
            }
        }
    }

    @Test
    fun colorGamesKeepTheirColours() = session("gb/cgb-acid2.gbc").use { s ->
        assertTrue(s.isColor)
        assertFalse("no palette row for Color games", s.paletteApplies)
    }

    @Test
    fun mulberryAspectAndCartridge() = session("snes/hdma-2100-glitch-2ch-0a.sfc").use { s ->
        assertTrue(s.aspectApplies)
        assertEquals(1.0, s.par, 0.0)
        s.chooseAspect(PixelAspect.TV)
        assertEquals(8.0 / 7.0, s.par, 1e-12)
        assertEquals("no battery save", s.cartridgeLine)
        assertEquals("SuperFX · battery save", PlaySession.cartridgeLine("SuperFX", true))
    }
}
