package net.ethanaldrich.fruitbasket.emulation

import androidx.test.ext.junit.runners.AndroidJUnit4
import net.ethanaldrich.fruitbasket.core.CoreDisplay
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.PlumCore
import net.ethanaldrich.fruitbasket.core.fnv1a64
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** Plum (Genesis, CORE-ABI v1.3: v1.1 plus the 4:3 flag) on the device: the golden and a session (UI-SPEC 19). */
@RunWith(AndroidJUnit4::class)
class PlumTest {
    companion object {
        const val MD_HELLO = "md/plum-hello.md"
        const val MD_HELLO_HASH = 0x01aa_248b_2266_abddUL
    }

    private val games = TestGames("plum")

    @After
    fun cleanUp() = games.cleanUp()

    @Test
    fun helloGolden() = PlumCore(games.rom(MD_HELLO)).use { core ->
        assertEquals(CoreDisplay(320, 224, 320, 480, 1, 1, variableSize = true, aspect43 = true), core.display)
        assertEquals("hello has no backup memory", 0, core.sramSize)
        repeat(60) { core.runFrame() }
        assertEquals(320 to 224, core.frameSize)
        val h = fnv1a64(core.framebuffer())
        assertEquals("got %016x".format(h.toLong()), MD_HELLO_HASH, h)
    }

    /** hello's header lists a 3-button pad; no Aspect row on a 4:3 core; no battery save. */
    @Test
    fun session() {
        val s = games.session(MD_HELLO)
        assertEquals(Fruit.PLUM, s.fruit)
        s.start()
        try {
            assertFalse(s.sixButton)
            assertFalse(s.aspectApplies)
            assertFalse(s.hasBatterySave)
        } finally {
            s.stop()
        }
    }
}
