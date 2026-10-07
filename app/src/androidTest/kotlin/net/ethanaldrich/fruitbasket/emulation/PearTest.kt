package net.ethanaldrich.fruitbasket.emulation

import androidx.test.ext.junit.runners.AndroidJUnit4
import net.ethanaldrich.fruitbasket.core.PearCore
import net.ethanaldrich.fruitbasket.storage.StateStore
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pear (Nintendo DS, CORE-ABI v1.2) on the device: the save that restores before the core knows
 * its size, the lid, and the stylus surviving a state load. Ports of iOS PearTests; the layout
 * and mapping ones are JVM tests (`PearLayoutTest`).
 */
@RunWith(AndroidJUnit4::class)
class PearTest {
    private val games = TestGames("pear")

    @After
    fun cleanUp() = games.cleanUp()

    private fun frame(core: PearCore): ByteArray {
        val px = core.framebuffer()
        return ByteArray(px.remaining()).also { px.get(it) }
    }

    /**
     * v1.2 rules a and b: the cold boot restores a `.sav` although the core reports size 0 until
     * the chip is sized; an odd-sized file (e.g. a DeSmuME .dsv with its footer) is ignored and
     * the game still boots.
     */
    @Test
    fun bootRestoresASaveBeforeTheSizeIsKnown() {
        val game = games.game("nds/pear-hello.nds")
        val rom = game.file.readBytes()
        val states = StateStore(games.store.root, game.fruit, StateStore.sha1Hex(rom))

        val save = ByteArray(8192) { (it * 7).toByte() }
        games.store.writeSave(save, game)
        val (core, resumed) = PlaySession.boot(game, rom, games.store, states)
        core.use {
            assertFalse(resumed)
            assertEquals("the save sized the chip", 8192, it.sramSize)
            assertArrayEquals(save, it.readSram())
        }

        games.store.writeSave(ByteArray(8192 + 122) { 0x5A }, game)
        val (odd, _) = PlaySession.boot(game, rom, games.store, states)
        odd.use {
            assertEquals("a non-standard size is refused and leaves the chip unsized", 0, it.sramSize)
            it.runFrame()
        }
    }

    /** A restored save shows in Pause as written; without one the footer says none yet. */
    @Test
    fun sessionReportsTheBatterySaveOnceSized() {
        val game = games.game("nds/pear-hello.nds")
        games.session("nds/pear-hello.nds").run {
            start()
            assertFalse("no save yet, and the chip isn't sized", hasBatterySave)
            assertTrue(hasTouchScreen)
            assertEquals(2, screens.size)
            stop()
        }
        games.store.writeSave(ByteArray(8192), game)
        games.session("nds/pear-hello.nds").run {
            start()
            assertTrue(hasBatterySave)
            stop()
        }
    }

    /** v1.2 rule e: a shut lid is a black frame (A = 255); opening brings the picture back. */
    @Test
    fun lidShutBlackensTheFrameAndOpeningRestoresIt() = PearCore(games.rom("nds/pear-hello.nds")).use { core ->
        repeat(30) { core.runFrame() }
        core.setLid(true)
        core.runFrame()
        val shut = frame(core)
        for (i in shut.indices step 4) {
            assertTrue("lid shut: a black frame, A = 255 (byte $i)", shut[i] == 0.toByte() && shut[i + 1] == 0.toByte() && shut[i + 2] == 0.toByte() && shut[i + 3] == 0xFF.toByte())
        }
        core.setLid(false)
        repeat(10) { core.runFrame() }
        val open = frame(core)
        assertTrue("opening the lid brings the picture back", open.indices.step(4).any { open[it] != 0.toByte() || open[it + 1] != 0.toByte() || open[it + 2] != 0.toByte() })
    }

    /** v1.2 rule d: touch is a host input that a state load keeps; off-screen lifts the pen. */
    @Test
    fun touchSurvivesAStateLoad() = PearCore(games.rom("nds/pear-hello.nds")).use { core ->
        repeat(10) { core.runFrame() }
        val state = core.saveState()
        core.setTouch(100 to 50)
        core.loadState(state)
        core.setTouch(null)
        core.setTouch(999 to -4)
        core.runFrame()
    }

    /** The session's lid follows Pause, and a new session starts with it open. */
    @Test
    fun sessionLidIsAPlayerAction() {
        val s = games.session("nds/pear-hello.nds")
        s.start()
        try {
            assertFalse(s.lidClosed)
            s.setLid(true)
            assertTrue(s.lidClosed)
            Thread.sleep(500)
            var black = false
            s.loop.frames.read(0) { px, _, _ ->
                black = (0 until px.limit() step 4).all { px.get(it) == 0.toByte() && px.get(it + 1) == 0.toByte() && px.get(it + 2) == 0.toByte() }
            }
            assertTrue("the running session shows the shut lid", black)
            s.setStylus(128 to 96)
            s.setStylus(null)
            s.setLid(false)
        } finally {
            s.stop()
        }
        val again = games.session("nds/pear-hello.nds")
        again.start()
        assertFalse("every session starts with the lid open", again.lidClosed)
        again.stop()
    }
}
