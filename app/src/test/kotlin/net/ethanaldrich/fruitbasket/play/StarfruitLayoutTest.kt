package net.ethanaldrich.fruitbasket.play

import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.layout.Box
import net.ethanaldrich.fruitbasket.layout.Insets
import net.ethanaldrich.fruitbasket.launcher.GrowingFruit
import net.ethanaldrich.fruitbasket.render.PictureLayout
import net.ethanaldrich.fruitbasket.render.ScaleMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Starfruit (UI-SPEC 21): both overlays, the C buttons, and the controller mapping. */
class StarfruitLayoutTest {
    private val sizes = listOf(
        Triple(393f, 852f, Insets(59f, 0f, 34f, 0f)),
        Triple(360f, 780f, Insets(24f, 0f, 16f, 0f)),
        Triple(852f, 393f, Insets(0f, 59f, 21f, 0f)),
        Triple(852f, 393f, Insets(0f, 0f, 21f, 59f)),
    )

    private fun layout(w: Float, h: Float, safe: Insets) = OverlayLayout.make(Fruit.STARFRUIT, w, h, safe)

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

    /** A is bit B (south) and B is bit Y (west), by position; Z is L2; the C buttons are bits 17-20; no Select. */
    @Test
    fun theButtonsAreTheirBits() {
        for ((w, h, safe) in sizes) {
            val layout = layout(w, h, safe)
            val buttons = layout.items.mapNotNull { (it.control as? OverlayControl.Button)?.let { b -> it.label to b.bit } }.toMap()
            assertEquals(
                mapOf(
                    "A" to InputMask.B, "B" to InputMask.Y, "Z" to InputMask.L2, "L" to InputMask.L, "R" to InputMask.R,
                    "Start" to InputMask.START,
                    "▲" to InputMask.C_UP, "▼" to InputMask.C_DOWN, "◀" to InputMask.C_LEFT, "▶" to InputMask.C_RIGHT,
                ),
                buttons,
            )
            assertEquals(1 shl 17, InputMask.C_UP.raw)
            assertEquals(1 shl 20, InputMask.C_RIGHT.raw)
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
        fun frame(label: String) = layout.items.first { it.label == label }.frame
        assertEquals(Box(safe.leading + 20, sb - 440, 88f, 44f), frame("L"))
        assertEquals(sb - 440, frame("R").minY)
        assertEquals(88f, frame("Z").width)
        assertTrue("Z under L", frame("Z").minY > frame("L").maxY)
        val pad = layout.dpad!!.frame
        assertEquals(120f, pad.width)
        assertEquals(safe.leading + 20, pad.minX)
        val stick = layout.stick!!.frame
        assertEquals(128f, stick.width)
        assertEquals(pad.midX, stick.midX)
        assertTrue("the stick is under the d-pad", stick.minY > pad.maxY)
        val c = layout.items.filter { (it.control as? OverlayControl.Button)?.bit?.raw?.let { b -> b >= 1 shl 17 } == true }
        assertTrue(c.all { it.frame.width == 44f })
        assertEquals("level with the d-pad", pad.midY, (c.minOf { it.frame.minY } + c.maxOf { it.frame.maxY }) / 2)
        assertEquals(w - 16, c.maxOf { it.frame.maxX })
        assertEquals(64f, frame("A").width)
        assertEquals(52f, frame("B").width)
        assertTrue("B up and left of A", frame("B").midX < frame("A").midX && frame("B").midY < frame("A").midY)
        assertEquals(w / 2, frame("Start").midX)
        assertTrue(layout.items.all { it.frame.minY >= sb - 440 && it.frame.maxY <= sb })
    }

    /** The 4:3 picture: at least 3x above the portrait controls and between the landscape ones (UI-SPEC 21). */
    @Test
    fun theIntegerPictureFits() {
        val (pw, ph, psafe) = sizes[0]
        val portrait = layout(pw, ph, psafe)
        val regionH = ph - psafe.bottom - portrait.reservedBottom - (psafe.top + 44)
        assertTrue(PictureLayout.fit(320, 240, width = pw * 3.0, height = regionH * 3.0, mode = ScaleMode.INTEGER).scale >= 3)

        val (lw, lh, lsafe) = sizes[2]
        val land = layout(lw, lh, lsafe)
        val clear = land.clearRegion(Box(lsafe.leading, lsafe.top, lw - lsafe.leading - lsafe.trailing, lh - lsafe.top - lsafe.bottom), lw)
        assertTrue(PictureLayout.fit(320, 240, width = clear.width * 3.0, height = lh * 3.0, mode = ScaleMode.INTEGER).scale >= 3)
        // Everything at most 150 dp in from the symmetric inset.
        for (item in land.items) {
            assertTrue(item.control.identifier, item.frame.maxX <= 59 + 150 || item.frame.minX >= lw - 59 - 150)
        }
    }

    @Test
    fun theCButtonsPressFromTouches() {
        val layout = layout(393f, 852f, Insets(59f, 0f, 34f, 0f))
        val up = layout.items.first { it.label == "▲" }.frame.center
        val left = layout.items.first { it.label == "◀" }.frame.center
        val mask = layout.mask(listOf(OverlayTouch(up, startedOnDpad = false), OverlayTouch(left, startedOnDpad = false)))
        assertEquals(InputMask.C_UP + InputMask.C_LEFT, mask)
        assertEquals("cUp", OverlayControl.Button(InputMask.C_UP).identifier)
    }

    /** By position; north C-Left, east C-Down; both triggers Z; Start by the Home rule; the sticks never the d-pad. */
    @Test
    fun controllerMapping() {
        val faces = PadSnapshot(south = true, west = true, north = true, east = true, stickX = 1f)
        assertEquals(
            InputMask.B + InputMask.Y + InputMask.C_LEFT + InputMask.C_DOWN,
            ControllerMapping.mask(faces, sticksAsDpad = false, n64 = true),
        )
        assertEquals(InputMask.L2, ControllerMapping.mask(PadSnapshot(leftTrigger = 1f), sticksAsDpad = false, n64 = true))
        assertEquals(InputMask.L2, ControllerMapping.mask(PadSnapshot(rightTrigger = 1f), sticksAsDpad = false, n64 = true))
        assertEquals(InputMask.L + InputMask.R, ControllerMapping.mask(PadSnapshot(leftShoulder = true, rightShoulder = true), n64 = true))
        // With Home: Menu is Start and Home pauses; Options does nothing (no Select).
        assertEquals(InputMask.START, ControllerMapping.mask(PadSnapshot(options = true, menu = true), homePad = true, n64 = true))
        assertEquals(android.view.KeyEvent.KEYCODE_BUTTON_MODE, ControllerMapping.pauseKey(true, homePad = true))
        // Without: Options is Start.
        assertEquals(InputMask.START, ControllerMapping.mask(PadSnapshot(options = true), n64 = true))
        assertEquals(InputMask.NONE, ControllerMapping.mask(PadSnapshot(leftStickClick = true), n64 = true))
        // The right stick is the C buttons through set_axes.
        val axes = ControllerMapping.axes(PadSnapshot(stickX = 1f, rightStickY = 1f))
        assertEquals(32767.toShort(), axes[0])
        assertEquals((-32767).toShort(), axes[3])
    }

    @Test
    fun starfruitIsInTheAppNotStillGrowing() {
        assertFalse(GrowingFruit.entries.any { it.title == "Starfruit" })
        assertEquals(Fruit.STARFRUIT, Fruit.forExtension("V64"))
        assertEquals(5, Fruit.STARFRUIT.number)
        assertEquals(2, Fruit.STARFRUIT.queueDepth)
    }
}
