package net.ethanaldrich.fruitbasket.emulation

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.ethanaldrich.fruitbasket.core.CoreDisplay
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.KumquatCore
import net.ethanaldrich.fruitbasket.core.KumquatProbe
import net.ethanaldrich.fruitbasket.core.fnv1a64
import net.ethanaldrich.fruitbasket.storage.Prefs
import net.ethanaldrich.fruitbasket.storage.StateStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Kumquat (PSP, CORE-ABI v1.6) on the device (UI-SPEC 20): the golden and its game_id, the probe
 * through a detached descriptor, a save on the memory stick, and a session on the frame queue.
 */
@RunWith(AndroidJUnit4::class)
class KumquatTest {
    companion object {
        const val PSP_HELLO = "psp/kumquat-hello.pbp"
        const val PSP_STICK = "psp/kumquat-stick.pbp"
        const val PSP_HELLO_HASH = 0x4ffb_41d1_7f97_02b5UL
        const val PSP_HELLO_ID = "psp-06494e2a2f2d5d8a"
    }

    private val games = TestGames("kumquat")

    @After
    fun cleanUp() = games.cleanUp()

    @Test
    fun helloGoldenAndGameId() = KumquatCore(games.rom(PSP_HELLO)).use { core ->
        assertEquals(CoreDisplay(480, 272, 480, 272, 1, 1, variableSize = false), core.display)
        assertEquals("saves live on the stick", 0, core.sramSize)
        assertEquals(PSP_HELLO_ID, core.gameId)
        repeat(60) { core.runFrame() }
        assertEquals(480 to 272, core.frameSize)
        val h = fnv1a64(core.framebuffer())
        assertEquals("got %016x".format(h.toLong()), PSP_HELLO_HASH, h)
    }

    /** The probe reads the file through fbandroid's descriptor trampoline and agrees with the core. */
    @Test
    fun probeAgreesWithTheCore() {
        val game = games.game(PSP_HELLO)
        val probe = KumquatCore.probe(game.file)
        KumquatCore(games.rom(PSP_HELLO)).use { core ->
            assertEquals(KumquatProbe(core.gameId, core.title, encrypted = false), probe)
        }
        val junk = File(games.root, "junk.cso").apply { writeBytes(ByteArray(4096)) }
        assertNull(KumquatCore.probe(junk))
        assertNull(KumquatCore.probe(File(games.root, "missing.iso")))
        // The store remembers it.
        assertEquals(probe, games.store.kumquatInfo(game))
    }

    /** kumquat-stick.pbp saves through sceUtilitySavedata into the app's stick folder. */
    @Test
    fun aSaveLandsOnTheStick() = KumquatCore(games.rom(PSP_STICK)).use { core ->
        val stick = games.store.memstickFolder
        core.setMemstick(stick)
        repeat(120) { core.runFrame() }
        assertTrue("writes counted", core.memstickWrites > 0)
        val saves = File(stick, "PSP/SAVEDATA").listFiles()!!.filter { it.isDirectory }
        assertTrue("a save folder", saves.isNotEmpty())
        assertTrue(saves.any { File(it, "PARAM.SFO").isFile })
    }

    /**
     * A session runs on the frame queue (depth 2) with the stick set, keys its states on the
     * game_id, writes auto.state on stop, and the next session continues from it.
     */
    @Test
    fun sessionOnTheFrameQueue() {
        val game = games.game(PSP_STICK)
        val s = PlaySession(game, games.store)
        assertEquals(Fruit.KUMQUAT, s.fruit)
        assertEquals(2, s.loop.queueDepth)
        assertNotNull(s.loop.queue)
        assertFalse("no Aspect row", s.aspectApplies)
        assertFalse(s.hasBatterySave)
        s.start()
        try {
            Thread.sleep(2500)
            var gen = 0L
            var size = 0 to 0
            gen = s.loop.frames.read(0) { _, w, h -> size = w to h }
            assertTrue("published frames ($gen)", gen > 30)
            assertEquals(480 to 272, size)
            assertTrue("jobs run on the emulation thread", s.loop.performSync { })
        } finally {
            s.stop()
        }
        assertEquals(s.romSha1, KumquatCore(games.rom(PSP_STICK)).use { it.gameId })
        assertTrue("auto.state under the game_id", StateStore(games.store.root, Fruit.KUMQUAT, s.romSha1).autoFile.isFile)
        // The save is on the stick, and its backup was taken on the way out.
        val backup = File(games.store.memstickFolder.parentFile, "ms0-backup/PSP/SAVEDATA")
        assertTrue("backed up", backup.listFiles()?.isNotEmpty() == true)

        val again = PlaySession(game, games.store)
        try {
            assertTrue("continues from auto.state", again.resumed)
        } finally {
            again.core.close()
        }
    }

    /** Settings › Play › Frame queue: Off puts Kumquat back in lockstep. */
    @Test
    fun frameQueueOffIsLockstep() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val sp = ctx.getSharedPreferences("kumquat-test", Context.MODE_PRIVATE).apply { edit().clear().commit() }
        val prefs = Prefs(sp)
        assertTrue("on by default", prefs.frameQueue)
        prefs.frameQueue = false
        val s = PlaySession(games.game(PSP_HELLO), games.store, prefs)
        assertEquals(0, s.loop.queueDepth)
        assertNull(s.loop.queue)
        s.start()
        try {
            Thread.sleep(1500)
            assertTrue(s.loop.frames.read(0) { _, _, _ -> } > 30)
        } finally {
            s.stop()
            sp.edit().clear().commit()
        }
    }
}
