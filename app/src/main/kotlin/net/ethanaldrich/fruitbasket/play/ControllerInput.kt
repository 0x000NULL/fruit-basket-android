package net.ethanaldrich.fruitbasket.play

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import net.ethanaldrich.fruitbasket.core.InputMask

/**
 * A plain snapshot of a gamepad (iOS `PadSnapshot`), so the mapping can be tested without
 * hardware. Face buttons by position, as Android's standard gamepad keycodes are:
 * BUTTON_A is south, BUTTON_B east, BUTTON_X west, BUTTON_Y north.
 */
data class PadSnapshot(
    val dpadX: Float = 0f,
    /** Up is positive, as on iOS (Android's axes point down; [ControllerInput] flips them). */
    val dpadY: Float = 0f,
    val stickX: Float = 0f,
    val stickY: Float = 0f,
    val south: Boolean = false,
    val east: Boolean = false,
    val north: Boolean = false,
    val west: Boolean = false,
    val leftShoulder: Boolean = false,
    val rightShoulder: Boolean = false,
    /** Xbox View / PlayStation Share-Create (KEYCODE_BUTTON_SELECT): iOS's Options. */
    val options: Boolean = false,
    val leftStickClick: Boolean = false,
)

/**
 * UI-SPEC 4.6 default mapping, Nintendo layout by position (iOS `ControllerMapping`): d-pad and
 * left stick → d-pad; east → A, south → B, north → X, west → Y (X/Y reach SNES only); shoulders
 * → L/R; Options → Start; left-stick click (L3) → Select. Menu (KEYCODE_BUTTON_START, Xbox
 * Menu / PlayStation Options) is Pause and is handled separately.
 */
object ControllerMapping {
    const val STICK_THRESHOLD = 0.5f

    fun mask(p: PadSnapshot): InputMask {
        var m = InputMask.NONE
        if (p.dpadX > 0.5f || p.stickX > STICK_THRESHOLD) m += InputMask.RIGHT
        if (p.dpadX < -0.5f || p.stickX < -STICK_THRESHOLD) m += InputMask.LEFT
        if (p.dpadY > 0.5f || p.stickY > STICK_THRESHOLD) m += InputMask.UP
        if (p.dpadY < -0.5f || p.stickY < -STICK_THRESHOLD) m += InputMask.DOWN
        if (p.east) m += InputMask.A
        if (p.south) m += InputMask.B
        if (p.north) m += InputMask.X
        if (p.west) m += InputMask.Y
        if (p.leftShoulder) m += InputMask.L
        if (p.rightShoulder) m += InputMask.R
        if (p.options) m += InputMask.START
        if (p.leftStickClick) m += InputMask.SELECT
        return m
    }
}

/**
 * What counts as "a controller is connected" (UI-SPEC 4.6): a real gamepad. Keyboards, mice
 * and virtual devices never count, so a Bluetooth keyboard doesn't hide the overlay.
 */
object ConnectionPolicy {
    fun counts(sources: Int, isVirtual: Boolean, name: String?): Boolean {
        if (isVirtual) return false
        val gamepad = sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
        if (!gamepad) return false
        val n = (name ?: "").lowercase()
        return !(n.contains("keyboard") || n.contains("mouse"))
    }

    fun counts(device: InputDevice): Boolean = counts(device.sources, device.isVirtual, device.name)
}

/**
 * Watches for game controllers (iOS `ControllerInput`). The first connected gamepad drives
 * port 1; its Menu button asks for Pause. The activity forwards key and motion events here
 * ([onKey], [onMotion]); state changes come back on the main thread. Like iOS, nothing rumbles
 * the pad: the only haptic is the phone's, on touch-control presses (IOS session, 2026-10-05).
 */
class ControllerInput(context: Context) : InputManager.InputDeviceListener {
    private val input = context.getSystemService(InputManager::class.java)
    private val main = Handler(Looper.getMainLooper())

    /** The active pad's name, or null when none is connected. */
    var connectedName: String? = null
        private set

    var onMask: ((InputMask) -> Unit)? = null
    var onMenu: (() -> Unit)? = null

    /** Called on every input from the controller (the overlay hides again after a tap). */
    var onActivity: (() -> Unit)? = null

    /** Called when the active pad changes (connected, disconnected, swapped). */
    var onConnection: ((String?) -> Unit)? = null

    private var activeId: Int? = null
    private var pad = PadSnapshot()
    private var lastMask = InputMask.NONE

    fun start() {
        input.registerInputDeviceListener(this, main)
        pickController()
    }

    fun stop() {
        input.unregisterInputDeviceListener(this)
        activeId = null
        connectedName = null
    }

    override fun onInputDeviceAdded(deviceId: Int) = pickController()
    override fun onInputDeviceRemoved(deviceId: Int) = pickController()
    override fun onInputDeviceChanged(deviceId: Int) = pickController()

    private fun pickController() {
        val device = input.inputDeviceIds.asSequence()
            .mapNotNull { input.getInputDevice(it) }
            .firstOrNull { ConnectionPolicy.counts(it) }
        if (device?.id == activeId) return
        activeId = device?.id
        connectedName = device?.name
        pad = PadSnapshot()
        publish(InputMask.NONE)
        onConnection?.invoke(connectedName)
    }

    /** True if the event was the active pad's and was consumed. */
    fun onKey(event: KeyEvent): Boolean {
        if (event.deviceId != activeId) return false
        val down = event.action == KeyEvent.ACTION_DOWN
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return false
        pad = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_START -> {
                if (down && event.repeatCount == 0) onMenu?.invoke()
                return true
            }
            KeyEvent.KEYCODE_BUTTON_A -> pad.copy(south = down)
            KeyEvent.KEYCODE_BUTTON_B -> pad.copy(east = down)
            KeyEvent.KEYCODE_BUTTON_X -> pad.copy(west = down)
            KeyEvent.KEYCODE_BUTTON_Y -> pad.copy(north = down)
            KeyEvent.KEYCODE_BUTTON_L1 -> pad.copy(leftShoulder = down)
            KeyEvent.KEYCODE_BUTTON_R1 -> pad.copy(rightShoulder = down)
            KeyEvent.KEYCODE_BUTTON_SELECT -> pad.copy(options = down)
            KeyEvent.KEYCODE_BUTTON_THUMBL -> pad.copy(leftStickClick = down)
            // Pads without a hat axis send the d-pad as keys.
            KeyEvent.KEYCODE_DPAD_LEFT -> pad.copy(dpadX = if (down) -1f else 0f)
            KeyEvent.KEYCODE_DPAD_RIGHT -> pad.copy(dpadX = if (down) 1f else 0f)
            KeyEvent.KEYCODE_DPAD_UP -> pad.copy(dpadY = if (down) 1f else 0f)
            KeyEvent.KEYCODE_DPAD_DOWN -> pad.copy(dpadY = if (down) -1f else 0f)
            else -> return false
        }
        onActivity?.invoke()
        publish(ControllerMapping.mask(pad))
        return true
    }

    /** The hat (d-pad) and left stick. True if consumed. */
    fun onMotion(event: MotionEvent): Boolean {
        if (event.deviceId != activeId || event.action != MotionEvent.ACTION_MOVE) return false
        pad = pad.copy(
            dpadX = event.getAxisValue(MotionEvent.AXIS_HAT_X),
            dpadY = -event.getAxisValue(MotionEvent.AXIS_HAT_Y),
            stickX = event.getAxisValue(MotionEvent.AXIS_X),
            stickY = -event.getAxisValue(MotionEvent.AXIS_Y),
        )
        val mask = ControllerMapping.mask(pad)
        if (mask != lastMask) onActivity?.invoke()
        publish(mask)
        return true
    }

    private fun publish(mask: InputMask) {
        if (mask == lastMask) return
        lastMask = mask
        onMask?.invoke(mask)
    }
}
