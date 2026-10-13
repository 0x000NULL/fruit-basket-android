package net.ethanaldrich.fruitbasket.emulation

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.ethanaldrich.fruitbasket.core.CoreDisplay
import net.ethanaldrich.fruitbasket.core.CoreError
import net.ethanaldrich.fruitbasket.core.CoreException
import net.ethanaldrich.fruitbasket.core.CoreInfo
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.KiwiCore
import net.ethanaldrich.fruitbasket.core.KiwiNative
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
 * Kiwi (PC Engine, CORE-ABI v1.1 + extras) on the device, through JNI: the golden, the picture,
 * the backup RAM, the extras, and a session's region, pad and aspect (UI-SPEC 16).
 */
@RunWith(AndroidJUnit4::class)
class KiwiTest {
    companion object {
        const val PCE_HELLO = "pce/kiwi-hello.pce"
        const val PCE_HELLO_FRAMES = 60
        const val PCE_HELLO_HASH = 0xd43d_374f_f677_d59dUL
    }

    private val games = TestGames("kiwi")
    private val prefs = Prefs(
        InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("KiwiTest", 0).apply { edit().clear().commit() },
    )

    @After
    fun cleanUp() = games.cleanUp()

    @Test
    fun helloGolden() = KiwiCore(games.rom(PCE_HELLO)).use { core ->
        assertEquals(1, KiwiNative.abiVersion())
        assertEquals(3, KiwiNative.abiMinor())
        assertEquals(CoreInfo(256, 240, 715_909, 11_921, 48_000, 1), core.info)
        assertEquals(CoreDisplay(256, 240, 512, 263, 8, 7, variableSize = true, aspect43 = false), core.display)
        assertEquals("the backup RAM is always there", 2048, core.sramSize)
        repeat(PCE_HELLO_FRAMES) { core.runFrame() }
        assertEquals(256 to 240, core.frameSize)
        val hash = fnv1a64(core.framebuffer())
        assertEquals("got %016x".format(hash.toLong()), PCE_HELLO_HASH, hash)
    }

    /** Every dot clock spans the same picture: 341 and 512 wide count as the base 256. */
    @Test
    fun widerFramesDrawIntoTheBasePicture() = KiwiCore(games.rom(PCE_HELLO)).use { core ->
        for (w in listOf(256, 341, 512)) assertEquals(256 to 224, core.display.logicalSize(w, 224))
    }

    /** A PC Engine and the 6-button pad from the start, then the same picture runs. */
    @Test
    fun extrasBeforeTheFirstFrame() = KiwiCore(games.rom(PCE_HELLO), us = false, sixButton = true).use { core ->
        repeat(PCE_HELLO_FRAMES) { core.runFrame() }
        assertEquals(256 to 240, core.frameSize)
    }

    @Test
    fun garbageIsRefused() {
        try {
            KiwiCore(ByteArray(4096)).close()
            fail("half a bank made a core")
        } catch (e: CoreException) {
            assertEquals(CoreError.ROM, e.error)
        }
    }

    /** A session: the 6-button pad from the Game sheet's setting, and Kiwi's own aspect key. */
    @Test
    fun sessionPadAndAspect() {
        val game = games.game(PCE_HELLO)
        prefs.setSixButton(game.relativePath, true)
        val s = PlaySession(game, games.store, prefs)
        assertEquals(Fruit.KIWI, s.fruit)
        s.start()
        try {
            assertTrue(s.sixButton)
            assertTrue("the Aspect row applies (8/7, no 4:3 flag)", s.aspectApplies)
            assertTrue(s.hasBatterySave)
            assertEquals(PixelAspect.SQUARE, s.aspect)
            s.chooseAspect(PixelAspect.TV)
            assertEquals(PixelAspect.TV, prefs.pceAspect)
            assertEquals("Mulberry's key is untouched", PixelAspect.SQUARE, prefs.aspect)
            assertEquals(8.0 / 7, s.par, 1e-9)
            assertEquals("Square", PixelAspect.SQUARE.title(Fruit.KIWI))
            assertFalse(s.paletteApplies)
        } finally {
            s.stop()
        }
    }
}
