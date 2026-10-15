package net.ethanaldrich.fruitbasket.emulation

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.ethanaldrich.fruitbasket.core.CoreDisplay
import net.ethanaldrich.fruitbasket.core.CoreError
import net.ethanaldrich.fruitbasket.core.CoreException
import net.ethanaldrich.fruitbasket.core.CoreInfo
import net.ethanaldrich.fruitbasket.core.FigCore
import net.ethanaldrich.fruitbasket.core.FigNative
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.core.fnv1a64
import net.ethanaldrich.fruitbasket.storage.Prefs
import net.ethanaldrich.fruitbasket.storage.StateStore
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Fig (PlayStation, CORE-ABI v1.3) on the device, through JNI: the EXE golden, the test disc
 * booted from detached fds through fbandroid's read trampoline (the app's own path), disc swaps,
 * memory cards, and a session's disc keys, .mcd and Swap disc.
 */
@RunWith(AndroidJUnit4::class)
class FigTest {
    companion object {
        const val PS1_HELLO_FRAMES = 60
        const val PS1_HELLO_HASH = 0xbe9a_f558_b854_715bUL
    }

    private val games = TestGames("fig")
    private val prefs = Prefs(
        InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("FigTest", 0).apply { edit().clear().commit() },
    )

    @After
    fun cleanUp() = games.cleanUp()

    private fun hash(core: FigCore): ULong = fnv1a64(core.framebuffer())

    private fun run(core: FigCore, frames: Int) = repeat(frames) { core.runFrame() }

    @Test
    fun exeGolden() = FigCore(games.rom("ps1/fig-hello.exe")).use { core ->
        assertEquals(1, FigNative.abiVersion())
        assertEquals("Fig is a CORE-ABI v1.3 core", 3, FigNative.abiMinor())
        assertEquals(CoreInfo(320, 240, 645_120, 10_783, 48_000, 2), core.info)
        assertEquals(CoreDisplay(320, 240, 640, 512, 1, 1, variableSize = true, aspect43 = true), core.display)
        assertEquals("", core.discId)
        assertEquals("card 1 is in by default", 131_072, core.sramSize)
        run(core, PS1_HELLO_FRAMES)
        assertEquals(320 to 240, core.frameSize)
        assertEquals("got %016x".format(hash(core).toLong()), PS1_HELLO_HASH, hash(core))
    }

    /** The app's path: detached fds of the app's own files, read by the trampoline. */
    @Test
    fun discBootsThroughTheFdTrampolineToTheSamePicture() = FigCore.boot(games.discFiles()).use { core ->
        assertEquals("HELLO.EXE", core.discId)
        run(core, PS1_HELLO_FRAMES)
        assertEquals("got %016x".format(hash(core).toLong()), PS1_HELLO_HASH, hash(core))
    }

    @Test
    fun aDiscMissingATrackIsRefused() {
        val files = games.discFiles().filterNot { it.name.endsWith("track2.bin") }
        try {
            FigCore.boot(files).close()
            fail("booted without a track")
        } catch (e: CoreException) {
            assertEquals(CoreError.ROM, e.error)
        }
    }

    /** Swaps: an EXE core's empty drive, the lid hold, eject; old discs are freed only after. */
    @Test
    fun discSwaps() = FigCore(games.rom("ps1/fig-hello.exe")).use { core ->
        run(core, 10)
        val files = games.discFiles()
        core.setDisc(files)
        assertEquals("HELLO.EXE", core.discId)
        run(core, 30)
        core.setDisc(files) // during the hold: replaces the waiting disc
        run(core, 90)
        core.setDisc(null)
        assertEquals("", core.discId)
        core.setDisc(files)
        run(core, 10)
        assertEquals("HELLO.EXE", core.discId)
    }

    @Test
    fun memoryCards() = FigCore(games.rom("ps1/fig-hello.exe")).use { core ->
        val card = ByteArray(131_072) { (it * 13).toByte() }
        try {
            core.writeSram(card.copyOf(1000))
            fail("a short card was taken")
        } catch (e: CoreException) {
            assertEquals(CoreError.SAVE, e.error)
        }
        core.writeSram(card)
        assertArrayEquals(card, core.readSram())
        assertEquals(0, core.cardSize(1))
        core.cardInsert(1, true)
        core.cardWrite(1, card)
        assertArrayEquals(card, core.cardRead(1))
        assertFalse(core.padAnalog())
        assertEquals(0 to 0, core.rumble())
        core.setAxes(0, shortArrayOf(0, 0, 0, 0))
    }

    /** A disc session: keys on disc_id, restores and writes Fig/games/<Title>.mcd. */
    @Test
    fun discSessionKeysAndCard() {
        val game = games.discGame()
        val card = ByteArray(131_072) { (it * 7).toByte() }
        game.saveFile.writeBytes(card)
        assertEquals("fig-test-disc.mcd", game.saveFile.name)
        val s = PlaySession(game, games.store, prefs)
        s.start()
        try {
            assertEquals(1, s.discs.size)
            assertEquals("states key on the inserted disc's disc_id", "HELLO.EXE", s.states.key)
            assertEquals("the game key is disc 1's", "HELLO.EXE", s.romSha1)
            assertTrue(s.hasBatterySave)
            Thread.sleep(1500)
        } finally {
            s.stop()
        }
        assertArrayEquals("the card went back to the .mcd as it came", card, game.saveFile.readBytes())
    }

    /**
     * A state from an older Fig (v0.6.0 shipped fig v1.0.0, STATE_VERSION 2; v1.0.1's MDEC timing
     * made it 3) is refused after an update: the session starts fresh, drops the stale auto.state
     * quietly, and keeps memory card 1.
     */
    @Test
    fun anOlderFigStateStartsFreshAndKeepsTheCard() {
        val game = games.discGame()
        val card = ByteArray(131_072) { (it * 11).toByte() }
        game.saveFile.writeBytes(card)
        // This core's own state, rewritten as STATE_VERSION 2:"FIG\0", then the version (LE u32).
        val old = FigCore.boot(games.discFiles()).use { core ->
            run(core, 30)
            core.saveState()
        }
        assertArrayEquals("FIG\u0000".toByteArray(), old.copyOf(4))
        assertEquals("this core writes STATE_VERSION 3", 3, old[4].toInt())
        old[4] = 2
        val states = StateStore(games.store.root, Fruit.FIG, "HELLO.EXE")
        states.writeAuto(old)
        val s = PlaySession(game, games.store, prefs)
        s.start()
        try {
            assertFalse("an old state doesn't resume", s.resumed)
            assertEquals("HELLO.EXE", s.states.key)
            assertNull("the stale auto.state is dropped", states.readAuto())
            assertTrue(s.hasBatterySave)
            Thread.sleep(1000)
        } finally {
            s.stop()
        }
        assertArrayEquals("card 1 is kept as it was", card, game.saveFile.readBytes())
    }

    /** Multi-disc: Swap disc moves to disc 2 and the next session starts there. */
    @Test
    fun swapDiscIsRemembered() {
        val game = games.discGame("Twin", discs = 2)
        val s = PlaySession(game, games.store, prefs)
        s.start()
        try {
            assertEquals(listOf("Disc 1", "Disc 2"), s.discs.map { it.label })
            assertEquals(0, s.discIndex)
            s.swapDisc(1)
            val deadline = System.currentTimeMillis() + 5000
            while (s.discIndex != 1 && System.currentTimeMillis() < deadline) {
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                Thread.sleep(50)
            }
            assertEquals(1, s.discIndex)
            Thread.sleep(1500) // past the 60-frame lid hold
        } finally {
            s.stop()
        }
        assertEquals(1, prefs.figDisc(game.relativePath))
        val again = PlaySession(game, games.store, prefs)
        again.start()
        try {
            assertEquals("a cold boot or Continue starts on the remembered disc", 1, again.discIndex)
        } finally {
            again.stop()
        }
    }

    /** The Analog button (bit 16) toggles the DualShock's mode, which the session reports. */
    @Test
    fun analogButtonLightsTheKey() = FigCore(games.rom("ps1/fig-hello.exe")).use { core ->
        run(core, 5)
        core.setInput(0, InputMask.ANALOG)
        run(core, 3)
        core.setInput(0, InputMask.NONE)
        run(core, 3)
        assertTrue("one press puts the pad in analog mode", core.padAnalog())
    }
}
