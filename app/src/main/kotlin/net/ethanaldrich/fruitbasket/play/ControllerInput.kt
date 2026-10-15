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
    /**
     * Xbox Menu / PlayStation Options (KEYCODE_BUTTON_START): iOS's Menu. Only held as a button
     * on a PS1 pad with Home ([ControllerMapping.pauseKey]); otherwise it's Pause.
     */
    val menu: Boolean = false,
    val leftStickClick: Boolean = false,
    /** The right stick, up positive like the left. */
    val rightStickX: Float = 0f,
    val rightStickY: Float = 0f,
    val rightStickClick: Boolean = false,
    /** Analog triggers, 0..1 (or 0 / 1 from pads that send them as keys). */
    val leftTrigger: Float = 0f,
    val rightTrigger: Float = 0f,
)

/**
 * UI-SPEC 4.6 default mapping, Nintendo layout by position (iOS `ControllerMapping`): d-pad and
 * left stick → d-pad; east → A, south → B, north → X, west → Y (X/Y reach SNES only); shoulders
 * → L/R; Options → Start; left-stick click (L3) → Select. Menu (KEYCODE_BUTTON_START, Xbox
 * Menu / PlayStation Options) is Pause and is handled separately.
 */
object ControllerMapping {
    const val STICK_THRESHOLD = 0.5f
    const val TRIGGER_THRESHOLD = 0.5f

    /**
     * The mask for a pad. `ps1` (Fig, CORE-ABI v1.3 bits 12-15): the stick clicks are L3 and R3
     * and the triggers L2 and R2, rather than the left click being Select. `sticksAsDpad`: the
     * left stick also drives the d-pad; Fig turns it off while the pad is in analog mode, where
     * the sticks go to `set_axes` ([axes]) instead. `homePad`: the pad has a Home button
     * (KEYCODE_BUTTON_MODE); on PS1 its Options is then Select and Menu is Start (UI-SPEC 14).
     */
    fun mask(
        p: PadSnapshot,
        ps1: Boolean = false,
        sticksAsDpad: Boolean = true,
        homePad: Boolean = false,
        /** Durian: the left-stick click is SERVICE (L3), not Select (UI-SPEC 18). */
        service: Boolean = false,
        /**
         * Kumquat (UI-SPEC 20): the triggers are L/R too, and Select/Start follow Fig's Home rule;
         * the left stick is the nub (`set_axes`), so callers pass `sticksAsDpad = false`.
         */
        psp: Boolean = false,
        /**
         * Starfruit (UI-SPEC 21), by position: south A, west B, north C-Left, east C-Down; L1 L,
         * R1 R, either trigger Z; Start by Fig's Home rule without Select. The left stick is the
         * stick and the right stick the C buttons (both `set_axes`), so callers pass
         * `sticksAsDpad = false`.
         */
        n64: Boolean = false,
    ): InputMask {
        if (n64) return n64Mask(p, homePad)
        var m = InputMask.NONE
        val sx = if (sticksAsDpad) p.stickX else 0f
        val sy = if (sticksAsDpad) p.stickY else 0f
        if (p.dpadX > 0.5f || sx > STICK_THRESHOLD) m += InputMask.RIGHT
        if (p.dpadX < -0.5f || sx < -STICK_THRESHOLD) m += InputMask.LEFT
        if (p.dpadY > 0.5f || sy > STICK_THRESHOLD) m += InputMask.UP
        if (p.dpadY < -0.5f || sy < -STICK_THRESHOLD) m += InputMask.DOWN
        if (p.east) m += InputMask.A
        if (p.south) m += InputMask.B
        if (p.north) m += InputMask.X
        if (p.west) m += InputMask.Y
        if (p.leftShoulder) m += InputMask.L
        if (p.rightShoulder) m += InputMask.R
        if ((ps1 || psp) && homePad) {
            if (p.options) m += InputMask.SELECT
            if (p.menu) m += InputMask.START
        } else if (p.options) {
            m += InputMask.START
        }
        if (ps1) {
            if (p.leftStickClick) m += InputMask.L3
            if (p.rightStickClick) m += InputMask.R3
            if (p.leftTrigger > TRIGGER_THRESHOLD) m += InputMask.L2
            if (p.rightTrigger > TRIGGER_THRESHOLD) m += InputMask.R2
        } else if (psp) {
            if (p.leftTrigger > TRIGGER_THRESHOLD) m += InputMask.L
            if (p.rightTrigger > TRIGGER_THRESHOLD) m += InputMask.R
        } else if (p.leftStickClick) {
            m += if (service) InputMask.L3 else InputMask.SELECT
        }
        return m
    }

    private fun n64Mask(p: PadSnapshot, homePad: Boolean): InputMask {
        var m = InputMask.NONE
        if (p.dpadX > 0.5f) m += InputMask.RIGHT
        if (p.dpadX < -0.5f) m += InputMask.LEFT
        if (p.dpadY > 0.5f) m += InputMask.UP
        if (p.dpadY < -0.5f) m += InputMask.DOWN
        // CORE-ABI v1.5 maps by position: bit B (south) is the N64's A, bit Y (west) its B.
        if (p.south) m += InputMask.B
        if (p.west) m += InputMask.Y
        if (p.north) m += InputMask.C_LEFT
        if (p.east) m += InputMask.C_DOWN
        if (p.leftShoulder) m += InputMask.L
        if (p.rightShoulder) m += InputMask.R
        if (p.leftTrigger > TRIGGER_THRESHOLD || p.rightTrigger > TRIGGER_THRESHOLD) m += InputMask.L2
        if (if (homePad) p.menu else p.options) m += InputMask.START
        return m
    }

    /**
     * CORE-ABI v1.3 `set_axes`: left X, left Y, right X, right Y in -32768..32767, Y positive
     * down (the snapshot's Y is up positive).
     */
    /**
     * The key that asks for Pause: Home (KEYCODE_BUTTON_MODE) on a PS1 pad that has one, where
     * Menu is Start (Metal Gear Solid's codec needs Select, UI-SPEC 14); otherwise Menu
     * (KEYCODE_BUTTON_START), as for every fruit.
     */
    fun pauseKey(ps1: Boolean, homePad: Boolean): Int =
        if (ps1 && homePad) KeyEvent.KEYCODE_BUTTON_MODE else KeyEvent.KEYCODE_BUTTON_START

    fun axes(p: PadSnapshot): ShortArray =
        shortArrayOf(axis(p.stickX), axis(-p.stickY), axis(p.rightStickX), axis(-p.rightStickY))

    private fun axis(v: Float): Short = (v.coerceIn(-1f, 1f) * 32767f).toInt().coerceIn(-32768, 32767).toShort()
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

    /** Fig and Coconut: both sticks, as [ControllerMapping.axes], when they change ([axes]). */
    var onAxes: ((ShortArray) -> Unit)? = null

    /** Durian: the left-stick click is SERVICE (L3). */
    var service = false
        set(value) {
            field = value
            republish()
        }

    /** The sticks go to [onAxes] too: Fig's analog pad, Coconut's paddles. */
    var axes = false
        set(value) {
            field = value
            republish()
        }

    /** Kumquat's mapping (triggers as L/R, Fig's Home rule); set while a PSP game is playing. */
    var psp = false
        set(value) {
            field = value
            republish()
        }

    /** Starfruit's mapping (C buttons, Z on the triggers, the Home rule); set while an N64 game is playing. */
    var n64 = false
        set(value) {
            field = value
            republish()
        }

    /** Fig's mapping (L2/R2/L3/R3); set while a PS1 game is playing. */
    var ps1 = false
        set(value) {
            field = value
            republish()
        }

    /** The active pad has a Home button (KEYCODE_BUTTON_MODE), which pauses a PS1 game. */
    var homePad = false
        private set

    /** The left stick drives the d-pad too (off while a PS1 pad is in analog mode). */
    var sticksAsDpad = true
        set(value) {
            field = value
            republish()
        }
    var onMenu: (() -> Unit)? = null

    /** Called on every input from the controller (the overlay hides again after a tap). */
    var onActivity: (() -> Unit)? = null

    /** Called when the active pad changes (connected, disconnected, swapped). */
    var onConnection: ((String?) -> Unit)? = null

    private var activeId: Int? = null
    private var pad = PadSnapshot()
    private var lastMask = InputMask.NONE
    private var lastAxes = ShortArray(4)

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
        homePad = device?.hasKeys(KeyEvent.KEYCODE_BUTTON_MODE)?.firstOrNull() == true
        pad = PadSnapshot()
        publish(InputMask.NONE)
        onConnection?.invoke(connectedName)
    }

    /** True if the event was the active pad's and was consumed. */
    fun onKey(event: KeyEvent): Boolean {
        if (event.deviceId != activeId) return false
        val down = event.action == KeyEvent.ACTION_DOWN
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return false
        if (event.keyCode == ControllerMapping.pauseKey(ps1 || psp || n64, homePad)) {
            if (down && event.repeatCount == 0) onMenu?.invoke()
            return true
        }
        pad = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_START -> pad.copy(menu = down)
            KeyEvent.KEYCODE_BUTTON_A -> pad.copy(south = down)
            KeyEvent.KEYCODE_BUTTON_B -> pad.copy(east = down)
            KeyEvent.KEYCODE_BUTTON_X -> pad.copy(west = down)
            KeyEvent.KEYCODE_BUTTON_Y -> pad.copy(north = down)
            KeyEvent.KEYCODE_BUTTON_L1 -> pad.copy(leftShoulder = down)
            KeyEvent.KEYCODE_BUTTON_R1 -> pad.copy(rightShoulder = down)
            KeyEvent.KEYCODE_BUTTON_SELECT -> pad.copy(options = down)
            KeyEvent.KEYCODE_BUTTON_THUMBL -> pad.copy(leftStickClick = down)
            KeyEvent.KEYCODE_BUTTON_THUMBR -> pad.copy(rightStickClick = down)
            KeyEvent.KEYCODE_BUTTON_L2 -> pad.copy(leftTrigger = if (down) 1f else 0f)
            KeyEvent.KEYCODE_BUTTON_R2 -> pad.copy(rightTrigger = if (down) 1f else 0f)
            // Pads without a hat axis send the d-pad as keys.
            KeyEvent.KEYCODE_DPAD_LEFT -> pad.copy(dpadX = if (down) -1f else 0f)
            KeyEvent.KEYCODE_DPAD_RIGHT -> pad.copy(dpadX = if (down) 1f else 0f)
            KeyEvent.KEYCODE_DPAD_UP -> pad.copy(dpadY = if (down) 1f else 0f)
            KeyEvent.KEYCODE_DPAD_DOWN -> pad.copy(dpadY = if (down) -1f else 0f)
            else -> return false
        }
        onActivity?.invoke()
        publish(currentMask())
        return true
    }

    /** The hat (d-pad), both sticks and the triggers. True if consumed. */
    fun onMotion(event: MotionEvent): Boolean {
        if (event.deviceId != activeId || event.action != MotionEvent.ACTION_MOVE) return false
        pad = pad.copy(
            dpadX = event.getAxisValue(MotionEvent.AXIS_HAT_X),
            dpadY = -event.getAxisValue(MotionEvent.AXIS_HAT_Y),
            stickX = event.getAxisValue(MotionEvent.AXIS_X),
            stickY = -event.getAxisValue(MotionEvent.AXIS_Y),
            // The standard gamepad's right stick is Z / RZ.
            rightStickX = event.getAxisValue(MotionEvent.AXIS_Z),
            rightStickY = -event.getAxisValue(MotionEvent.AXIS_RZ),
            leftTrigger = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)),
            rightTrigger = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)),
        )
        val mask = currentMask()
        if (mask != lastMask) onActivity?.invoke()
        publish(mask)
        return true
    }

    private fun currentMask() = ControllerMapping.mask(pad, ps1, sticksAsDpad, homePad, service, psp, n64)

    private fun republish() = publish(currentMask())

    private fun publish(mask: InputMask) {
        if (ps1 || axes) {
            val axes = ControllerMapping.axes(pad)
            if (!axes.contentEquals(lastAxes)) {
                lastAxes = axes
                onAxes?.invoke(axes)
            }
        }
        if (mask == lastMask) return
        lastMask = mask
        onMask?.invoke(mask)
    }
}
