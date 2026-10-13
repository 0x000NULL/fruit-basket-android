package net.ethanaldrich.fruitbasket.emulation

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.ethanaldrich.fruitbasket.core.CherryCore
import net.ethanaldrich.fruitbasket.core.CherryNative
import net.ethanaldrich.fruitbasket.core.CoreDisplay
import net.ethanaldrich.fruitbasket.core.CoreError
import net.ethanaldrich.fruitbasket.core.CoreException
import net.ethanaldrich.fruitbasket.core.CoreInfo
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.PixelAspect
import net.ethanaldrich.fruitbasket.core.fnv1a64
import net.ethanaldrich.fruitbasket.storage.Prefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Cherry (Master System / Game Gear, CORE-ABI v1.1 + create_named) on the device, through JNI:
 * the golden, the system from the name, and a session's saves: no `.sav` until the game writes
 * cart RAM, and `.sav.bak` before the first write after a state load (UI-SPEC 17).
 */
@RunWith(AndroidJUnit4::class)
class CherryTest {
    companion object {
        const val SMS_HELLO = "sms/cherry-hello.sms"
        const val SMS_HELLO_FRAMES = 60
        const val SMS_HELLO_HASH = 0x8617_a352_0516_c09dUL
    }

    private val games = TestGames("cherry")
    private val prefs = Prefs(
        InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("CherryTest", 0).apply { edit().clear().commit() },
    )

    @After
    fun cleanUp() = games.cleanUp()

    @Test
    fun helloGoldenThroughCreateNamed() = CherryCore(games.rom(SMS_HELLO), "cherry-hello.sms").use { core ->
        assertEquals(1, CherryNative.abiVersion())
        assertEquals(3, CherryNative.abiMinor())
        assertFalse(core.isGameGear)
        assertEquals(CoreInfo(256, 224, 3_579_545, 59_736, 48_000, 2), core.info)
        assertEquals(CoreDisplay(256, 224, 256, 224, 8, 7, variableSize = false), core.display)
        assertEquals("32 KB for every cart", 32_768, core.sramSize)
        assertFalse(core.sramDirty)
        repeat(SMS_HELLO_FRAMES) { core.runFrame() }
        assertEquals(256 to 224, core.frameSize)
        val hash = fnv1a64(core.framebuffer())
        assertEquals("got %016x".format(hash.toLong()), SMS_HELLO_HASH, hash)
    }

    /** A `.gg` name makes the same bytes a Game Gear. */
    @Test
    fun aGgNameIsAGameGear() = CherryCore(games.rom(SMS_HELLO), "Hello (World).gg").use { core ->
        assertTrue(core.isGameGear)
        assertEquals(CoreDisplay(160, 144, 160, 144, 1, 1, variableSize = false), core.display)
    }

    @Test
    fun garbageIsRefused() {
        try {
            CherryCore(ByteArray(4096), "x.sms").close()
            fail("4 KB made a cart")
        } catch (e: CoreException) {
            assertEquals(CoreError.ROM, e.error)
        }
    }

    /**
     * hello never writes cart RAM: a session (and its suspend, which writes the battery file for
     * other fruits) leaves no `.sav`, Pause says no battery save, and there is no Aspect clash
     * with Mulberry's key.
     */
    @Test
    fun noSavUntilTheGameWritesCartRam() {
        val game = games.game(SMS_HELLO)
        val s = PlaySession(game, games.store, prefs)
        assertEquals(Fruit.CHERRY, s.fruit)
        s.start()
        try {
            assertFalse(s.isGameGear)
            assertFalse(s.hasBatterySave)
            assertTrue("8/7 Master System", s.aspectApplies)
            s.chooseAspect(PixelAspect.TV)
            assertEquals(PixelAspect.TV, prefs.smsAspect)
            assertEquals(PixelAspect.SQUARE, prefs.aspect)
            Thread.sleep(1500)
        } finally {
            s.stop()
        }
        assertFalse("no .sav for a cart that never wrote its RAM", game.saveFile.exists())
        assertFalse(game.saveBackup.exists())
    }

    /**
     * An existing `.sav` is kept and restored; after a state load the next battery write first
     * copies it to `.sav.bak` (one generation).
     */
    @Test
    fun aStateLoadKeepsTheOldSaveAsBak() {
        val game = games.game(SMS_HELLO)
        val original = ByteArray(32_768) { 0x11 }
        game.saveFile.writeBytes(original)
        val s = PlaySession(game, games.store, prefs)
        s.start()
        try {
            assertTrue(s.hasBatterySave)
            s.saveState(1)
            Thread.sleep(800)
            s.dismissSavedToast()
            s.loadState(1)
            Thread.sleep(800)
        } finally {
            s.stop() // writes the .sav unconditionally: the first write after the load
        }
        assertTrue(".sav.bak kept", game.saveBackup.isFile)
        assertTrue("the backup is the .sav from before", original.contentEquals(game.saveBackup.readBytes()))
        assertEquals(32_768L, game.saveFile.length())
    }
}
