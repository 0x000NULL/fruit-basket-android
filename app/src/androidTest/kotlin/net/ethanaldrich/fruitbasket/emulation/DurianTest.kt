package net.ethanaldrich.fruitbasket.emulation

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.ethanaldrich.fruitbasket.core.CoreDisplay
import net.ethanaldrich.fruitbasket.core.CoreError
import net.ethanaldrich.fruitbasket.core.CoreException
import net.ethanaldrich.fruitbasket.core.DurianCore
import net.ethanaldrich.fruitbasket.core.DurianMachine
import net.ethanaldrich.fruitbasket.core.DurianNative
import net.ethanaldrich.fruitbasket.core.DurianRegion
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.fnv1a64
import net.ethanaldrich.fruitbasket.storage.Game
import net.ethanaldrich.fruitbasket.storage.Prefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Durian (Neo Geo, CORE-ABI v1.4) on the device, through JNI: the set and its clone booted from
 * detached fds through `create_files` (the app's own path), the index, and a session's game_id
 * save, states key and machine (UI-SPEC 18).
 */
@RunWith(AndroidJUnit4::class)
class DurianTest {
    companion object {
        const val NEO_HELLO_HASH = 0xfef1_1178_55f6_38ceUL
        const val NEO_HELLOC_HASH = 0xb280_1006_ca10_cddeUL
    }

    private val games = TestGames("durian")
    private val prefs = Prefs(
        InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("DurianTest", 0).apply { edit().clear().commit() },
    )

    @After
    fun cleanUp() = games.cleanUp()

    /** A test set copied into Durian/games under `name`. */
    private fun zip(asset: String, name: String = File(asset).name): File =
        File(games.store.gamesFolder(Fruit.DURIAN), name).apply { writeBytes(games.rom(asset)) }

    private fun hash(core: DurianCore): ULong {
        repeat(60) { core.runFrame() }
        return fnv1a64(core.framebuffer())
    }

    @Test
    fun neoGolden() = DurianCore(games.rom("neo/durian-hello.neo")).use { core ->
        assertEquals(1, DurianNative.abiVersion())
        assertEquals("Durian is a CORE-ABI v1.4 core", 4, DurianNative.abiMinor())
        assertEquals(CoreDisplay(304, 224, 304, 224, 56, 57, variableSize = false, aspect43 = true), core.display)
        assertEquals(67_584, core.sramSize)
        val h = hash(core)
        assertEquals("got %016x".format(h.toLong()), NEO_HELLO_HASH, h)
    }

    @Test
    fun theSetBootsThroughFds() = DurianCore.boot(listOf(zip("neo/durian-hello.zip"))).use { core ->
        assertEquals("durianhello", core.gameId)
        assertEquals("Durian Hello", core.title)
        val h = hash(core)
        assertEquals("got %016x".format(h.toLong()), NEO_HELLO_HASH, h)
    }

    /** The clone with its parent renamed among the candidates; alone it's refused. */
    @Test
    fun theCloneFindsItsRenamedParent() {
        val clone = zip("neo/durian-helloc.zip")
        val parent = zip("neo/durian-hello.zip", "Durian Hello 2.zip")
        DurianCore.boot(listOf(clone, parent)).use { core ->
            assertEquals("durianhelloc", core.gameId)
            val h = hash(core)
            assertEquals("got %016x".format(h.toLong()), NEO_HELLOC_HASH, h)
        }
        try {
            DurianCore.boot(listOf(clone)).close()
            fail("the clone booted without its parent")
        } catch (e: CoreException) {
            assertEquals(CoreError.ROM, e.error)
        }
    }

    @Test
    fun theIndexReadsContentsNotNames() {
        assertEquals("durianhelloc" to "durianhello", DurianCore.index(zip("neo/durian-helloc.zip", "c.zip")).let { it.setName to it.parentSet })
        assertEquals("durianhello" to "", DurianCore.index(zip("neo/durian-hello.zip", "Renamed.zip")).let { it.setName to it.parentSet })
    }

    /**
     * A session: the clone boots with every other zip as a candidate, its save is
     * `<game_id>.sav` beside the zips, its states key on game_id, and the machine applies.
     */
    @Test
    fun sessionKeysOnGameId() {
        zip("neo/durian-hello.zip", "Parent Renamed.zip")
        val clone = zip("neo/durian-helloc.zip")
        games.store.rescan()
        val game = Game(Fruit.DURIAN, clone)
        prefs.setDurianMachine(game.relativePath, DurianMachine(aes = true, region = DurianRegion.JAPAN, freePlay = true))
        val s = PlaySession(game, games.store, prefs)
        s.start()
        try {
            assertEquals("durianhelloc", s.romSha1)
            assertEquals("durianhelloc", s.states.key)
            assertEquals("durianhelloc", prefs.durianGameId(game.relativePath))
            assertTrue(s.durianMachine.aes)
            assertFalse("no Aspect row on a 4:3 core", s.aspectApplies)
            assertTrue(s.hasBatterySave)
            Thread.sleep(800)
        } finally {
            s.stop()
        }
        assertTrue("durianhelloc.sav", File(clone.parentFile, "durianhelloc.sav").isFile)
        assertEquals(67_584L, File(clone.parentFile, "durianhelloc.sav").length())
    }
}
