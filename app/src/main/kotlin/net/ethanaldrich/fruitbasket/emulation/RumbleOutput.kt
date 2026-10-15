package net.ethanaldrich.fruitbasket.emulation

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.InputDevice

/**
 * Starfruit's Rumble Pak (UI-SPEC 21): the N64's motor is on or off. It runs the connected
 * controller's vibrator when it has one; otherwise the phone's, only while "Haptics on touch
 * controls" is on. Main thread.
 */
class RumbleOutput(private val context: Context, private val phoneAllowed: () -> Boolean) {
    private companion object {
        /** A long one-shot, cancelled when the motor stops; renewed if a game holds it this long. */
        const val HOLD_MS = 10_000L
    }

    private var running: Vibrator? = null

    fun set(on: Boolean) {
        val target = if (on) vibrator() else null
        if (target === running) return
        running?.cancel()
        running = target
        target?.vibrate(VibrationEffect.createOneShot(HOLD_MS, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun vibrator(): Vibrator? {
        controllerVibrator()?.let { return it }
        if (!phoneAllowed()) return null
        val v = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
        return v?.takeIf { it.hasVibrator() }
    }

    /** The first connected game controller with a motor. */
    private fun controllerVibrator(): Vibrator? = InputDevice.getDeviceIds().asSequence()
        .mapNotNull { InputDevice.getDevice(it) }
        .filter { it.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD }
        .map {
            if (Build.VERSION.SDK_INT >= 31) it.vibratorManager.defaultVibrator else @Suppress("DEPRECATION") it.vibrator
        }
        .firstOrNull { it.hasVibrator() }
}
