package net.ethanaldrich.fruitbasket.play

import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.layout.Box
import net.ethanaldrich.fruitbasket.layout.Insets
import net.ethanaldrich.fruitbasket.layout.Pt
import net.ethanaldrich.fruitbasket.render.PictureLayout
import net.ethanaldrich.fruitbasket.render.ScaleMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/** Kumquat (UI-SPEC 20): both overlays, the nub, and the controller mapping. */
class KumquatLayoutTest {
    private val sizes = listOf(
        Triple(393f, 852f, Insets(59f, 0f, 34f, 0f)),
        Triple(360f, 780f, Insets(24f, 0f, 16f, 0f)),
        Triple(852f, 393f, Insets(0f, 59f, 21f, 0f)),
        Triple(852f, 393f, Insets(0f, 0f, 21f, 59f)),
    )

    private fun layout(w: Float, h: Float, safe: Insets) = OverlayLayout.make(Fruit.KUMQUAT, w, h, safe)

    @Test
    fun staysOnScreenWithoutOverlaps() {
        for ((w, h, safe) in sizes) {
            val layout = layout(w, h, safe)
            val screen = Box(0f, 0f, w, h)
            layout.items.forEachIndexed { i, a ->
                assertTrue("${w}x$h ${a.control.identifier} off screen: ${a.frame}", a.frame in screen)
                for (b in layout.items.drop(i + 1)) {
                    assertFalse("${w}x$h ${a.control.identifier} overlaps ${b.control.identifier}", a.frame.intersects(b.frame))
                }
            }
        }
    }

    /** The faces by position, the PSP's symbols; L, R, Select, Start; the nub; FF and Pause in landscape. */
    @Test
    fun theButtonsAreTheirBits() {
        for ((w, h, safe) in sizes) {
            val layout = layout(w, h, safe)
            val buttons = layout.items.mapNotNull { (it.control as? OverlayControl.Button)?.let { b -> it.label to b.bit } }.toMap()
            assertEquals(
                mapOf(
                    "△" to InputMask.X, "○" to InputMask.A, "✕" to InputMask.B, "□" to InputMask.Y,
                    "L" to InputMask.L, "R" to InputMask.R, "Select" to InputMask.SELECT, "Start" to InputMask.START,
                ),
                buttons,
            )
            assertNotNull(layout.stick)
            assertNotNull(layout.dpad)
            val landscape = w > h
            assertEquals(landscape, layout.items.any { it.control == OverlayControl.FastForward })
            assertEquals(landscape, layout.items.any { it.control == OverlayControl.Pause })
        }
    }

    @Test
    fun portraitSizesAndPlaces() {
        val (w, h, safe) = sizes[0]
        val layout = layout(w, h, safe)
        val sb = h - safe.bottom
        val l = layout.items.first { it.label == "L" }.frame
        assertEquals(112f, l.width)
        assertEquals(44f, l.height)
        assertEquals(sb - 440, l.minY)
        val pad = layout.dpad!!.frame
        assertEquals(140f, pad.width)
        assertEquals(safe.leading + 20, pad.minX)
        val stick = layout.stick!!.frame
        assertEquals(104f, stick.width)
        assertEquals(pad.midX, stick.midX)
        assertTrue("the nub is under the d-pad", stick.minY > pad.maxY)
        val face = layout.items.filter { it.shape == OverlayShape.CIRCLE }
        assertTrue(face.all { it.frame.width == 56f })
        assertEquals("level with the d-pad", pad.midY, (face.minOf { it.frame.minY } + face.maxOf { it.frame.maxY }) / 2)
        assertEquals(w - 16, face.maxOf { it.frame.maxX })
    }

    /** Portrait: 2x on @3x above the controls; landscape: 3x between them (UI-SPEC 20, an iPhone 15). */
    @Test
    fun theIntegerPictureFits() {
        val (pw, ph, psafe) = sizes[0]
        val portrait = layout(pw, ph, psafe)
        val regionH = ph - psafe.bottom - portrait.reservedBottom - (psafe.top + 44)
        val p = PictureLayout.fit(480, 272, width = pw * 3.0, height = regionH * 3.0, mode = ScaleMode.INTEGER)
        assertEquals(2, p.scale)

        val (lw, lh, lsafe) = sizes[2]
        val land = layout(lw, lh, lsafe)
        val clear = land.clearRegion(Box(lsafe.leading, lsafe.top, lw - lsafe.leading - lsafe.trailing, lh - lsafe.top - lsafe.bottom), lw)
        val l = PictureLayout.fit(480, 272, width = clear.width * 3.0, height = lh * 3.0, mode = ScaleMode.INTEGER)
        assertEquals(3, l.scale)
        // Everything at most 120 dp in from the symmetric inset.
        for (item in land.items) {
            assertTrue(item.control.identifier, item.frame.maxX <= 59 + 120 || item.frame.minX >= lw - 59 - 120)
        }
    }

    @Test
    fun theNubReadsItsOffsetClampedWithADeadZone() {
        val stick = Box(0f, 0f, 100f, 100f)
        fun at(x: Float, y: Float) = OverlayLayout.stickOffset(stick, Pt(x, y))
        assertEquals(Pt(0f, 0f), at(50f, 50f))
        assertEquals("inside the 10% dead zone", Pt(0f, 0f), at(54f, 50f))
        assertEquals(Pt(1f, 0f), at(100f, 50f))
        assertEquals("y is down", Pt(0f, 0.5f), at(50f, 75f))
        val far = at(200f, 200f)
        assertEquals("clamped to the circle", 1f, sqrt(far.x * far.x + far.y * far.y), 1e-5f)
        assertEquals(32767.toShort(), OverlayLayout.axisValue(1f))
        assertEquals((-32768).toShort(), OverlayLayout.axisValue(-1f))
        assertEquals(0.toShort(), OverlayLayout.axisValue(0f))
    }

    /** A touch that starts on the nub stays bound to it and never presses a button. */
    @Test
    fun aNubTouchStaysTheNubs() {
        val layout = layout(393f, 852f, Insets(59f, 0f, 34f, 0f))
        val stick = layout.stick!!.frame
        assertEquals(OverlayControl.Stick, layout.control(stick.center))
        // Dragged over the d-pad: still the nub, no direction.
        val over = layout.dpad!!.frame.center
        val touches = listOf(OverlayTouch(over, startedOnDpad = false, startedOnStick = true))
        assertEquals(InputMask.NONE, layout.mask(touches))
        val pos = layout.stickPosition(touches)!!
        assertTrue("up from the nub", pos.y < 0)
        assertNull(layout.stickPosition(listOf(OverlayTouch(over, startedOnDpad = true))))
    }

    @Test
    fun controllerTriggersAreShouldersAndSelectStartFollowHome() {
        val pad = PadSnapshot(leftTrigger = 1f, rightTrigger = 1f, stickX = 1f)
        // The left stick is the nub, never the d-pad.
        assertEquals(InputMask.L + InputMask.R, ControllerMapping.mask(pad, sticksAsDpad = false, psp = true))
        // With Home: Options is Select, Menu is Start, and Home pauses.
        val home = PadSnapshot(options = true, menu = true)
        assertEquals(InputMask.SELECT + InputMask.START, ControllerMapping.mask(home, sticksAsDpad = false, homePad = true, psp = true))
        assertEquals(android.view.KeyEvent.KEYCODE_BUTTON_MODE, ControllerMapping.pauseKey(true, homePad = true))
        // Without: Options is Start (Menu pauses).
        assertEquals(InputMask.START, ControllerMapping.mask(PadSnapshot(options = true), sticksAsDpad = false, psp = true))
        // Not a PS1 pad: no L2 / R2 / L3.
        val clicks = PadSnapshot(leftStickClick = true, leftTrigger = 1f)
        assertEquals(InputMask.L, ControllerMapping.mask(clicks, sticksAsDpad = false, psp = true))
    }
}
