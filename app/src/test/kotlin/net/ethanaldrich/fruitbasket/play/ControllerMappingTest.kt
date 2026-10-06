package net.ethanaldrich.fruitbasket.play

import android.view.InputDevice
import net.ethanaldrich.fruitbasket.core.InputMask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** UI-SPEC 4.6 default mapping (iOS ControllerMappingTests). */
class ControllerMappingTest {
    @Test
    fun faceButtonsByPosition() {
        assertEquals("east (Xbox B / PS circle) is A, Nintendo layout", InputMask.A, ControllerMapping.mask(PadSnapshot(east = true)))
        assertEquals("south (Xbox A / PS cross) is B", InputMask.B, ControllerMapping.mask(PadSnapshot(south = true)))
        assertEquals(InputMask.X, ControllerMapping.mask(PadSnapshot(north = true)))
        assertEquals(InputMask.Y, ControllerMapping.mask(PadSnapshot(west = true)))
    }

    @Test
    fun menuKeysAndShoulders() {
        val p = PadSnapshot(options = true, leftStickClick = true, leftShoulder = true, rightShoulder = true)
        assertEquals(InputMask.START + InputMask.SELECT + InputMask.L + InputMask.R, ControllerMapping.mask(p))
    }

    @Test
    fun dpadAndStickWithThreshold() {
        assertEquals(InputMask.RIGHT + InputMask.UP, ControllerMapping.mask(PadSnapshot(dpadX = 1f, dpadY = 1f)))
        assertEquals(InputMask.LEFT, ControllerMapping.mask(PadSnapshot(stickX = -0.8f, stickY = -0.3f)))
        assertEquals(InputMask.NONE, ControllerMapping.mask(PadSnapshot()))
    }

    /** A keyboard, mouse or virtual device never counts as a connected controller. */
    @Test
    fun onlyRealGamepadsCountAsConnected() {
        val pad = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK
        assertTrue(ConnectionPolicy.counts(pad, false, "Xbox Wireless Controller"))
        assertTrue(ConnectionPolicy.counts(pad, false, "DualSense Wireless Controller"))
        assertFalse(ConnectionPolicy.counts(pad, true, "Virtual"))
        assertFalse(ConnectionPolicy.counts(InputDevice.SOURCE_KEYBOARD, false, "Keyboard"))
        assertFalse(ConnectionPolicy.counts(pad, false, "Magic Keyboard"))
        assertFalse(ConnectionPolicy.counts(InputDevice.SOURCE_MOUSE, false, null))
    }
}
