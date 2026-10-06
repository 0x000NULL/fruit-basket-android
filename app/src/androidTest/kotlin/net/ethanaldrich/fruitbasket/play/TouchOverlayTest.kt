package net.ethanaldrich.fruitbasket.play

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.layout.Insets
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real pointer events through [TouchOverlay]: multi-touch unions, the d-pad keeps steering past
 * its edge, and toggles fire actions instead of input bits.
 */
@RunWith(AndroidJUnit4::class)
class TouchOverlayTest {
    @get:Rule val rule = createComposeRule()

    private val w = 393f
    private val h = 852f
    private val layout = OverlayLayout.make(Fruit.CRABAPPLE, w, h, Insets(59f, 0f, 34f, 0f))

    private var mask by mutableStateOf(InputMask.NONE)
    private val actions = mutableListOf<Pair<OverlayControl, Boolean>>()

    private fun show() = rule.setContent {
        Box(Modifier.size(w.dp, h.dp)) {
            TouchOverlay(
                layout, mask, InputMask.NONE, fastForward = false, rewinding = false, haptics = false,
                onInput = { mask = it },
                onAction = { c, began -> actions += c to began },
            )
        }
    }

    private fun center(c: OverlayControl): Offset {
        val f = layout.items.first { it.control == c }.frame
        val d = rule.density.density
        return Offset(f.midX * d, f.midY * d)
    }

    @Test
    fun twoFingersPressTwoButtons() {
        show()
        rule.onRoot().performTouchInput {
            down(0, center(OverlayControl.Button(InputMask.A)))
            down(1, center(OverlayControl.Button(InputMask.B)))
        }
        rule.waitForIdle()
        assertEquals(InputMask.A + InputMask.B, mask)
        rule.onRoot().performTouchInput { up(0) }
        rule.waitForIdle()
        assertEquals(InputMask.B, mask)
        rule.onRoot().performTouchInput { up(1) }
        rule.waitForIdle()
        assertEquals(InputMask.NONE, mask)
    }

    @Test
    fun dpadSlidesBetweenDirections() {
        show()
        val pad = layout.items.first { it.control == OverlayControl.Dpad }.frame
        val d = rule.density.density
        rule.onRoot().performTouchInput {
            down(Offset((pad.maxX - 10) * d, pad.midY * d))
        }
        rule.waitForIdle()
        assertEquals(InputMask.RIGHT, mask)
        rule.onRoot().performTouchInput { moveTo(Offset(pad.midX * d, (pad.minY + 5) * d)) }
        rule.waitForIdle()
        assertEquals(InputMask.UP, mask)
        // Past the d-pad's right edge, still steering.
        rule.onRoot().performTouchInput { moveTo(Offset((pad.maxX + 60) * d, pad.midY * d)) }
        rule.waitForIdle()
        assertEquals(InputMask.RIGHT, mask)
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(InputMask.NONE, mask)
    }

    @Test
    fun turboIsAnActionNotABit() {
        show()
        val turbo = OverlayControl.Turbo(InputMask.A)
        rule.onRoot().performTouchInput { down(center(turbo)) }
        rule.waitForIdle()
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(InputMask.NONE, mask)
        assertEquals(listOf(turbo to true, turbo to false), actions)
    }
}
