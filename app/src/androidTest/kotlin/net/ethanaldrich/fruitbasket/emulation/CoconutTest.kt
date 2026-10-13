package net.ethanaldrich.fruitbasket.emulation

import androidx.test.ext.junit.runners.AndroidJUnit4
import net.ethanaldrich.fruitbasket.core.CoconutCore
import net.ethanaldrich.fruitbasket.core.CoconutNative
import net.ethanaldrich.fruitbasket.core.ConsoleSwitch
import net.ethanaldrich.fruitbasket.core.CoreDisplay
import net.ethanaldrich.fruitbasket.core.CoreError
import net.ethanaldrich.fruitbasket.core.CoreException
import net.ethanaldrich.fruitbasket.core.CoreInfo
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.PixelAspect
import net.ethanaldrich.fruitbasket.core.fnv1a64
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Coconut (Atari 2600, CORE-ABI v1.3: the 4:3 flag and set_axes) on the device, through JNI: the
 * golden, the fixed 4:3 window, no saves, the garbage-ROM case, and a session's console
 * switches and picture (UI-SPEC 15).
 */
@RunWith(AndroidJUnit4::class)
class CoconutTest {
    companion object {
        const val A26_HELLO = "a26/coconut-hello.a26"
        const val A26_HELLO_FRAMES = 60
        const val A26_HELLO_HASH = 0xcabe_7fa3_0721_95f8UL
    }

    private val games = TestGames("coconut")

    @After
    fun cleanUp() = games.cleanUp()

    private fun hash(core: CoconutCore): ULong = fnv1a64(core.framebuffer())

    @Test
    fun helloGolden() = CoconutCore(games.rom(A26_HELLO)).use { core ->
        assertEquals(1, CoconutNative.abiVersion())
        assertEquals("Coconut is a CORE-ABI v1.3 core", 3, CoconutNative.abiMinor())
        assertEquals(CoreInfo(160, 206, 3_579_545, 59_736, 48_000, 2), core.info)
        assertEquals(CoreDisplay(160, 206, 160, 206, 103, 60, variableSize = false, aspect43 = true), core.display)
        assertEquals("a 2600 keeps no saves", 0, core.sramSize)
        repeat(A26_HELLO_FRAMES) { core.runFrame() }
        assertEquals(160 to 206, core.frameSize)
        assertEquals("got %016x".format(hash(core).toLong()), A26_HELLO_HASH, hash(core))
    }

    /** The 4:3 window on the base height, whatever tv_par says. */
    @Test
    fun logicalSizeIsTheFourThreeWindow() = CoconutCore(games.rom(A26_HELLO)).use { core ->
        assertEquals(275 to 206, core.display.logicalSize(160, 206))
    }

    @Test
    fun savesAndGarbageAreRefused() {
        CoconutCore(games.rom(A26_HELLO)).use { core ->
            try {
                core.writeSram(ByteArray(16))
                fail("a 2600 took a save")
            } catch (e: CoreException) {
                assertEquals(CoreError.SAVE, e.error)
            }
        }
        // coconut docs/ffi-v1.3.md: the reset vector $0000 points outside the cartridge.
        try {
            CoconutCore(ByteArray(4096)).close()
            fail("4096 zero bytes made a core")
        } catch (e: CoreException) {
            assertEquals(CoreError.ROM, e.error)
        }
    }

    /** hello is a joystick game, so the paddle axes change nothing. */
    @Test
    fun axesLeaveAJoystickGameAlone() {
        fun run(axes: ShortArray?): ULong = CoconutCore(games.rom(A26_HELLO)).use { core ->
            repeat(120) {
                axes?.let { core.setAxes(0, it) }
                core.runFrame()
            }
            hash(core)
        }
        assertEquals(run(null), run(shortArrayOf(32767, 0, 0, 0)))
    }

    /** A session: the 4:3 picture with no Aspect row or stretch, and the Pause switches. */
    @Test
    fun sessionSwitchesAndPicture() {
        val s = games.session(A26_HELLO)
        assertEquals(Fruit.COCONUT, s.fruit)
        s.start()
        try {
            assertFalse("no Aspect row on a 4:3 core", s.aspectApplies)
            s.chooseAspect(PixelAspect.TV)
            assertEquals("tv_par is already in the 4:3 window", 1.0, s.par, 0.0)
            assertFalse(s.hasBatterySave)
            assertEquals(emptySet<ConsoleSwitch>(), s.consoleSwitches)
            s.flipSwitch(ConsoleSwitch.TV_TYPE)
            s.flipSwitch(ConsoleSwitch.LEFT_DIFFICULTY)
            assertEquals(setOf(ConsoleSwitch.TV_TYPE, ConsoleSwitch.LEFT_DIFFICULTY), s.consoleSwitches)
            s.flipSwitch(ConsoleSwitch.TV_TYPE)
            assertEquals(setOf(ConsoleSwitch.LEFT_DIFFICULTY), s.consoleSwitches)
            Thread.sleep(1000)
            var size = 0 to 0
            val gen = s.loop.frames.read(0) { _, w, h -> size = w to h }
            assertTrue("published frames ($gen)", gen > 30)
            assertEquals(160 to 206, size)
        } finally {
            s.stop()
        }
    }
}
