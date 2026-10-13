package net.ethanaldrich.fruitbasket.core

/**
 * Coconut (Atari 2600) over `fb_coconut_*`, CORE-ABI v1.3 (the 4:3 flag and `set_axes` only).
 *
 * A fixed 160x206 window (PAL 160x250) drawn as a 4:3 picture ([CoreDisplay.aspect43]), 2 ports,
 * no saves (`sram_size` 0). The console's switches ride port 0's mask: Select is GAME SELECT and
 * Start GAME RESET while held; each press of L / R flips the left / right difficulty and of X
 * flips TV TYPE (coconut docs/ffi-v1.3.md). The core turns paddle mode on by itself when a game
 * reads the paddles; then [setAxes]' left X sets the knob.
 */
class CoconutCore(rom: ByteArray) : FruitCore(Fruit.COCONUT, rom) {
    /** Left X, left Y, right X, right Y; only left X is read (the port's paddle knob). */
    fun setAxes(port: Int, axes: ShortArray) = CoconutNative.setAxes(handle, port, axes)

    /**
     * Flips one console switch: presses its bit on port 0 and lets go at once, which the core
     * counts as one press. `held` is what port 0 holds now, so nothing else changes.
     */
    fun pressSwitch(switch: ConsoleSwitch, held: InputMask = InputMask.NONE) {
        setInput(0, held - switch.bit + switch.bit)
        setInput(0, held - switch.bit)
    }
}

/**
 * The 2600's switches the Pause sheet flips (UI-SPEC 15 "Console"). Their positions are host
 * inputs the core keeps across reset and state load; a new core starts at B, B and Colour.
 */
enum class ConsoleSwitch(val id: String, val bit: InputMask, val off: String, val on: String) {
    LEFT_DIFFICULTY("leftDifficulty", InputMask.L, "Left B", "Left A"),
    RIGHT_DIFFICULTY("rightDifficulty", InputMask.R, "Right B", "Right A"),
    TV_TYPE("tvType", InputMask.X, "Colour", "B&W"),
}
