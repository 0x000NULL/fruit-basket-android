package net.ethanaldrich.fruitbasket.emulation

import androidx.test.ext.junit.runners.AndroidJUnit4
import net.ethanaldrich.fruitbasket.core.NesCore
import net.ethanaldrich.fruitbasket.core.fnv1a64
import net.ethanaldrich.fruitbasket.storage.Game
import net.ethanaldrich.fruitbasket.storage.StateStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** UI-SPEC 6: Continue from auto.state; fall back silently to a cold boot from the .sav (iOS ResumeTests). */
@RunWith(AndroidJUnit4::class)
class ResumeTest {
    private val games = TestGames("resume")
    private lateinit var game: Game
    private lateinit var rom: ByteArray
    private lateinit var states: StateStore

    @Before
    fun setUp() {
        game = games.game("nes/AccuracyCoin.nes")
        rom = game.file.readBytes()
        states = StateStore(games.store.root, game.fruit, StateStore.sha1Hex(rom))
    }

    @After
    fun tearDown() = games.cleanUp()

    @Test
    fun coldBootWithoutAutoState() {
        val (core, resumed) = PlaySession.boot(game, rom, games.store, states)
        core.close()
        assertFalse(resumed)
    }

    @Test
    fun continuesFromAutoState() {
        // Play 90 frames, keep that state as auto.state, and note the next frame's picture.
        val expected = NesCore(rom).use { first ->
            repeat(90) { first.runFrame() }
            states.writeAuto(first.saveState())
            first.runFrame()
            fnv1a64(first.framebuffer())
        }
        val (core, resumed) = PlaySession.boot(game, rom, games.store, states)
        core.use {
            assertTrue(resumed)
            it.runFrame()
            assertEquals(expected, fnv1a64(it.framebuffer()))
        }
    }

    @Test
    fun brokenAutoStateFallsBackAndIsDiscarded() {
        states.writeAuto(ByteArray(512) { 0x5A }) // a valid file, not a core state
        val (core, resumed) = PlaySession.boot(game, rom, games.store, states)
        core.use {
            assertFalse(resumed)
            assertNull("the stale auto.state is removed", states.readAuto())
            it.runFrame()
        }
    }

    /** The whole path: a session's stop writes auto.state and the next session continues from it. */
    @Test
    fun stopThenPlayAgainResumes() {
        val first = PlaySession(game, games.store)
        assertFalse(first.resumed)
        first.start()
        Thread.sleep(500)
        first.stop()
        val second = PlaySession(game, games.store)
        try {
            assertTrue(second.resumed)
        } finally {
            second.core.close()
        }
    }

    /** Save to a slot, undo it, save again and load it back (UI-SPEC 4.5). */
    @Test
    fun slotSaveUndoAndLoad() {
        val s = PlaySession(game, games.store)
        s.start()
        try {
            Thread.sleep(300)
            s.saveState(2)
            waitFor { s.savedToast != null }
            assertEquals(2, s.savedToast!!.slot)
            assertNull("slot 2 was empty", s.savedToast!!.replaced)
            assertTrue(s.slotInfo(2) != null)
            onMain { s.undoLastSave() }
            assertNull(s.slotInfo(2))

            s.saveState(2)
            waitFor { s.savedToast != null }
            onMain { s.dismissSavedToast() }
            assertTrue(s.slotInfo(2)!!.thumbnail!!.isFile)
            s.loadState(2)
            assertTrue(s.loop.performSync { })
            assertNull(s.notice)
        } finally {
            onMain { s.stop() }
        }
    }

    private fun onMain(block: () -> Unit) =
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    private fun waitFor(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            Thread.sleep(20)
        }
    }
}
