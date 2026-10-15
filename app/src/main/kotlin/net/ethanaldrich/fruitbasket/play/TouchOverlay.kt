package net.ethanaldrich.fruitbasket.play

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.layout.Box as LBox
import net.ethanaldrich.fruitbasket.layout.Pt
import net.ethanaldrich.fruitbasket.theme.Border
import net.ethanaldrich.fruitbasket.theme.Ink
import net.ethanaldrich.fruitbasket.theme.TypeScale
import net.ethanaldrich.fruitbasket.theme.TypeScaleExtra
import net.ethanaldrich.fruitbasket.theme.TypeToken
import net.ethanaldrich.fruitbasket.theme.cased
import net.ethanaldrich.fruitbasket.theme.style

/**
 * The touch controls (iOS `TouchOverlay` + `TouchCaptureUIView`): one Canvas draws the controls
 * from the [OverlayLayout] in shelf ink on the dark Play ground, and one pointer handler tracks
 * every finger. Buttons and the d-pad feed the input mask on every change; Pause, FF and Turbo
 * fire on touch-down; Rewind is active while held. The overlay must fill the full screen, the
 * space the layout's dp coordinates use. With a [stylus] (Pear), a finger that lands on no control
 * goes to the touch screen if it's there. Kumquat's nub ([OverlayControl.Stick]) reports its
 * position through `onStick` (-1..1, y down; null when released) and draws a knob at the finger.
 */
@Composable
fun TouchOverlay(
    layout: OverlayLayout,
    pressed: InputMask,
    turbo: InputMask,
    fastForward: Boolean,
    rewinding: Boolean,
    modifier: Modifier = Modifier,
    opacity: Float = 1f,
    haptics: Boolean = true,
    stylus: Stylus? = null,
    /** Fig: the pad is in analog mode, so the Analog key is lit. */
    analogOn: Boolean = false,
    /** The nub moved: -1..1 on each axis (y down), or null when the finger left it. */
    onStick: (Pt?) -> Unit = {},
    onInput: (InputMask) -> Unit,
    onAction: (OverlayControl, began: Boolean) -> Unit,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val currentLayout by rememberUpdatedState(layout)
    val currentOnInput by rememberUpdatedState(onInput)
    val currentOnAction by rememberUpdatedState(onAction)
    val currentOnStick by rememberUpdatedState(onStick)
    var knob by remember { mutableStateOf<Pt?>(null) }
    val currentHaptics by rememberUpdatedState(haptics)
    val currentStylus by rememberUpdatedState(stylus)
    val measurer = rememberTextMeasurer()
    val nameM = TypeScale.nameM.style()
    val nameS = TypeScale.nameS.style()
    val buttonS = TypeScale.buttonS.style()
    val turboStyle = TypeScaleExtra.turbo.style()

    Box(
        modifier
            .fillMaxSize()
            .semantics { contentDescription = "Touch controls" }
            .pointerInput(Unit) {
                // The tracked state of each finger: where it started and whether it's an action.
                class Tracked(val startedOnDpad: Boolean, val action: OverlayControl?, val startedOnStick: Boolean = false)

                val tracked = HashMap<PointerId, Tracked>()
                var lastMask = InputMask.NONE
                var lastStick: Pt? = null
                fun buzz() {
                    if (currentHaptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val lay = currentLayout
                        val pen = currentStylus
                        for (change in event.changes) {
                            val p = Pt(change.position.x / density.density, change.position.y / density.density)
                            if (pen != null && pen.owns(change.id)) {
                                // The stylus finger: it follows the finger until it lifts.
                                if (change.pressed) pen.move(change.id, p.x, p.y) else pen.up(change.id)
                                change.consume()
                                continue
                            }
                            if (change.pressed && !change.previousPressed) {
                                val control = lay.control(p)
                                // A touch no control claims may be the stylus (UI-SPEC 13).
                                if (control == null && pen != null && pen.down(change.id, p.x, p.y)) {
                                    change.consume()
                                    continue
                                }
                                val action = when (control) {
                                    OverlayControl.Pause, OverlayControl.FastForward, OverlayControl.Rewind,
                                    is OverlayControl.Turbo -> control
                                    else -> null
                                }
                                tracked[change.id] = Tracked(control == OverlayControl.Dpad, action, control == OverlayControl.Stick)
                                if (action != null) {
                                    currentOnAction(action, true)
                                    buzz()
                                }
                                if (control != null) change.consume()
                            } else if (!change.pressed && change.previousPressed) {
                                tracked.remove(change.id)?.action?.let { currentOnAction(it, false) }
                            }
                        }
                        val live = event.changes.mapNotNull { change ->
                            val t = tracked[change.id] ?: return@mapNotNull null
                            if (!change.pressed || t.action != null) return@mapNotNull null
                            OverlayTouch(
                                Pt(change.position.x / density.density, change.position.y / density.density),
                                t.startedOnDpad,
                                t.startedOnStick,
                            )
                        }
                        val stick = lay.stickPosition(live)
                        if (stick != lastStick) {
                            lastStick = stick
                            knob = stick
                            currentOnStick(stick)
                        }
                        val mask = lay.mask(live)
                        if (mask != lastMask) {
                            if ((mask - lastMask) != InputMask.NONE) buzz()
                            lastMask = mask
                            currentOnInput(mask)
                        }
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize().alpha(opacity)) {
            for (item in layout.items) {
                val active = when (val c = item.control) {
                    OverlayControl.Dpad -> (pressed.raw and DIRECTIONS) != 0
                    is OverlayControl.Button -> c.bit in pressed || (c.bit == InputMask.ANALOG && analogOn)
                    is OverlayControl.Turbo -> c.bit in turbo
                    OverlayControl.FastForward -> fastForward
                    OverlayControl.Rewind -> rewinding
                    OverlayControl.Pause -> false
                    OverlayControl.Stick -> knob != null
                }
                val (token, style) = when (item.shape) {
                    OverlayShape.CIRCLE -> TypeScale.nameM to nameM
                    OverlayShape.SHOULDER_LEFT, OverlayShape.SHOULDER_RIGHT -> TypeScale.nameS to nameS
                    OverlayShape.RECT ->
                        if (item.label == "Turbo") TypeScaleExtra.turbo to turboStyle else TypeScale.buttonS to buttonS
                    OverlayShape.CROSS, OverlayShape.STICK -> TypeScale.buttonS to buttonS
                }
                drawControl(item, active, knob)
                if (item.label.isNotEmpty()) {
                    val text = measurer.measure(token.cased(item.label), style.copy(color = Ink.shelfInk))
                    val f = item.frame.px(this)
                    drawText(
                        text,
                        topLeft = Offset(
                            f.x + (f.width - text.size.width) / 2,
                            f.y + (f.height - text.size.height) / 2,
                        ),
                    )
                }
            }
        }
        // Test tags per control (the iOS accessibility identifiers), for the screenshot tour.
        for (item in layout.items) {
            Box(
                // Placed first: semantics before the offset would put every node at the origin.
                Modifier
                    .placeAt(item.frame)
                    .testTag("overlay.${item.control.identifier}")
                    .semantics { contentDescription = item.control.accessibilityName },
            )
        }
    }
}

private const val DIRECTIONS = (1 shl 4) or (1 shl 5) or (1 shl 6) or (1 shl 7)

private fun LBox.px(scope: DrawScope) = with(scope) {
    LBox(x.dp.toPx(), y.dp.toPx(), width.dp.toPx(), height.dp.toPx())
}

private fun Modifier.placeAt(frame: LBox): Modifier =
    offset(frame.x.dp, frame.y.dp).size(frame.width.dp, frame.height.dp)

/**
 * Draws one control in shelf ink: a key, a round face button, a shoulder, the d-pad cross, or the
 * nub's well with its knob at `knob` (-1..1, null: centred).
 */
private fun DrawScope.drawControl(item: OverlayItem, active: Boolean, knob: Pt?) {
    val f = item.frame.px(this)
    val fill = Ink.shelfInk.copy(alpha = if (active) 0.45f else 0.10f)
    val ink: Color = Ink.shelfInk
    val strong = Border.strong.dp.toPx()
    val control = Border.control.dp.toPx()
    when (item.shape) {
        OverlayShape.CIRCLE -> {
            val r = minOf(f.width, f.height) / 2
            val c = Offset(f.midX, f.midY)
            drawCircle(fill, r, c)
            drawCircle(ink, r - strong / 2, c, style = Stroke(strong))
        }
        OverlayShape.RECT -> {
            drawRect(fill, Offset(f.x, f.y), Size(f.width, f.height))
            drawRect(
                ink, Offset(f.x + control / 2, f.y + control / 2), Size(f.width - control, f.height - control),
                style = Stroke(control),
            )
        }
        OverlayShape.SHOULDER_LEFT, OverlayShape.SHOULDER_RIGHT -> {
            // Radius 4 on the inner corners, 18 on the outer top corner (UI-SPEC 1.1).
            val left = item.shape == OverlayShape.SHOULDER_LEFT
            val outer = CornerRadius(18.dp.toPx())
            val inner = CornerRadius(4.dp.toPx())
            val path = Path().apply {
                addRoundRect(
                    RoundRect(
                        f.x, f.y, f.maxX, f.maxY,
                        topLeftCornerRadius = if (left) outer else inner,
                        topRightCornerRadius = if (left) inner else outer,
                        bottomRightCornerRadius = inner,
                        bottomLeftCornerRadius = inner,
                    ),
                )
            }
            drawPath(path, fill)
            drawPath(path, ink, style = Stroke(strong))
        }
        OverlayShape.STICK -> {
            val r = minOf(f.width, f.height) / 2
            val c = Offset(f.midX, f.midY)
            drawCircle(Ink.shelfInk.copy(alpha = 0.06f), r, c)
            drawCircle(ink, r - control / 2, c, style = Stroke(control))
            // The knob follows the finger, kept inside the well.
            val k = knob ?: Pt(0f, 0f)
            val kr = r * 0.42f
            val kc = Offset(c.x + k.x * (r - kr), c.y + k.y * (r - kr))
            drawCircle(fill, kr, kc)
            drawCircle(ink, kr - strong / 2, kc, style = Stroke(strong))
        }
        OverlayShape.CROSS -> {
            // Arms are 31% of the size (48 of 156 in the mockup).
            val arm = f.width * 48 / 156
            val x0 = f.midX - arm / 2
            val y0 = f.midY - arm / 2
            val v = Path().apply { addRect(androidx.compose.ui.geometry.Rect(x0, f.y, x0 + arm, f.maxY)) }
            val h = Path().apply { addRect(androidx.compose.ui.geometry.Rect(f.x, y0, f.maxX, y0 + arm)) }
            val cross = Path().apply { op(v, h, PathOperation.Union) }
            drawPath(cross, fill)
            drawPath(cross, ink, style = Stroke(strong))
        }
    }
}
