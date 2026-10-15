package net.ethanaldrich.fruitbasket.emulation

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.ethanaldrich.fruitbasket.core.CoreDisplay
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.N64Header
import net.ethanaldrich.fruitbasket.core.N64Pak
import net.ethanaldrich.fruitbasket.core.StarfruitCore
import net.ethanaldrich.fruitbasket.core.fnv1a64
import net.ethanaldrich.fruitbasket.storage.Prefs
import net.ethanaldrich.fruitbasket.storage.StateStore
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Starfruit (N64, CORE-ABI v1.5) on the device (UI-SPEC 21): the golden and its game_id (the app's
 * header reading agrees with the core), the Controller Pak, the paks, and a session on the frame
 * queue that keys everything on the game_id.
 */
@RunWith(AndroidJUnit4::class)
class StarfruitTest {
    companion object {
        const val N64_HELLO = "n64/starfruit-hello.z64"
        const val N64_HELLO_HASH = 0xd48b_2152_7211_f159UL
        const val N64_HELLO_ID = "n64-2db94bd5470db650"
    }

    private val games = TestGames("starfruit")

    @After
    fun cleanUp() = games.cleanUp()

    @Test
    fun helloGoldenAndGameId() = StarfruitCore(games.rom(N64_HELLO)).use { core ->
        assertEquals(CoreDisplay(320, 240, 640, 576, 1, 1, variableSize = true, aspect43 = true), core.display)
        assertEquals(4, core.info.ports)
        assertEquals("the chip settles when the game uses it", 0, core.sramSize)
        assertEquals(N64_HELLO_ID, core.gameId)
        assertEquals("the app's header reading agrees", core.gameId, N64Header.gameId(games.rom(N64_HELLO)))
        repeat(60) { core.runFrame() }
        assertEquals(320 to 237, core.frameSize)
        val h = fnv1a64(core.framebuffer())
        assertEquals("got %016x".format(h.toLong()), N64_HELLO_HASH, h)
    }

    /** The Controller Pak is slot 0, 32 KiB, written and read without plugging it in; a Rumble Pak keeps its bytes. */
    @Test
    fun controllerPakAndPaks() = StarfruitCore(games.rom(N64_HELLO)).use { core ->
        val pak = ByteArray(StarfruitCore.CONTROLLER_PAK_BYTES) { (it * 7).toByte() }
        core.setPak(0, N64Pak.NONE)
        core.cardWrite(0, pak)
        assertFalse(core.cardDirty(0))
        core.setPak(0, N64Pak.RUMBLE)
        repeat(10) { core.runFrame() }
        assertFalse("hello never runs the motor", core.rumble(0))
        assertArrayEquals(pak, core.cardRead(0))
        core.setExpansion(true)
        core.setAxes(0, shortArrayOf(0, 0, 32767, 0))
        core.runFrame()
    }

    /**
     * A session runs on the frame queue (depth 2) with the Rumble Pak's signal attached, keys its
     * states and saves on the game_id, writes auto.state on stop, and the next session continues.
     */
    @Test
    fun sessionOnTheFrameQueue() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val sp = ctx.getSharedPreferences("starfruit-test", Context.MODE_PRIVATE).apply { edit().clear().commit() }
        val prefs = Prefs(sp)
        val game = games.game(N64_HELLO)
        prefs.setN64Pak(game.relativePath, N64Pak.RUMBLE)
        val s = PlaySession(game, games.store, prefs)
        assertEquals(Fruit.STARFRUIT, s.fruit)
        assertEquals(N64Pak.RUMBLE, s.n64Pak)
        assertEquals(2, s.loop.queueDepth)
        assertNotNull(s.loop.queue)
        assertNotNull("the motor rides with each frame", s.loop.frameSignal)
        assertFalse("no Aspect row", s.aspectApplies)
        assertEquals("<game_id>.sav", "$N64_HELLO_ID.sav", s.saveGame.saveFile.name)
        s.start()
        try {
            Thread.sleep(2500)
            var size = 0 to 0
            val gen = s.loop.frames.read(0) { _, w, h -> size = w to h }
            assertTrue("published frames ($gen)", gen > 30)
            assertEquals(320 to 237, size)
            s.setStick(net.ethanaldrich.fruitbasket.layout.Pt(1f, 0f))
            assertTrue("jobs run on the emulation thread", s.loop.performSync { })
        } finally {
            s.stop()
            sp.edit().clear().commit()
        }
        assertEquals(N64_HELLO_ID, s.romSha1)
        assertTrue("auto.state under the game_id", StateStore(games.store.root, Fruit.STARFRUIT, N64_HELLO_ID).autoFile.isFile)
        assertEquals("the launcher's key is the same", N64_HELLO_ID, games.store.starfruitId(game))

        val again = PlaySession(game, games.store)
        try {
            assertTrue("continues from auto.state", again.resumed)
            assertEquals(N64Pak.CONTROLLER, again.n64Pak)
        } finally {
            again.core.close()
        }
    }
}
