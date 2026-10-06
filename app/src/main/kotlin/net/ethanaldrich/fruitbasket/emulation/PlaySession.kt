package net.ethanaldrich.fruitbasket.emulation

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.ethanaldrich.fruitbasket.core.CoreDisplay
import net.ethanaldrich.fruitbasket.core.CoreError
import net.ethanaldrich.fruitbasket.core.CoreInfo
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.FruitCore
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.render.ScaleMode
import java.io.File

/**
 * One game being played: the core, its emulation loop and the audio output (the A2 subset of
 * iOS `GameSession`). Battery saves follow iOS: the `.sav` is read at boot, written within a
 * second of the game changing it, and written unconditionally on suspend and stop. Save-state
 * slots, resume (`auto.state`), rewind settings and the library come in A4.
 *
 * Main thread, except where noted. Compose reads the `mutableStateOf` fields.
 */
class PlaySession(
    val fruit: Fruit,
    val title: String,
    rom: ByteArray,
    /** The battery save's file (`<game>.sav`, or `.srm` for SNES), beside the ROM. */
    private val saveFile: File,
) {
    companion object {
        private const val TAG = "FruitBasket.session"
    }

    val core: FruitCore = fruit.makeCore(rom)
    val info: CoreInfo = core.info
    val display: CoreDisplay = core.display
    val hasBatterySave = core.sramSize > 0
    private val audio = AudioOutput()
    val loop = EmulationLoop(core, audio.ring)
    private val main = Handler(Looper.getMainLooper())
    private val saveTick = object : Runnable {
        override fun run() {
            flushSave(onlyIfDirty = true)
            main.postDelayed(this, 1000)
        }
    }

    var mode by mutableStateOf(ScaleMode.INTEGER)
    var scale by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<CoreError?>(null)
        private set

    var fastForward by mutableStateOf(false)
        private set
    var turbo by mutableStateOf(InputMask.NONE)
        private set

    /** Pause is showing (PlayScreen); the activity sets it when the app goes to the background. */
    var pauseShown by mutableStateOf(false)

    /** Touch-overlay buttons down (drawn as pressed). The core gets touch ∪ controller. */
    var touchMask by mutableStateOf(InputMask.NONE)
        private set
    private var padMask = InputMask.NONE

    /** UI-SPEC 4.6: a connected controller hides the touch controls until the screen is tapped. */
    var controlsHidden by mutableStateOf(false)

    /** A short notice over the picture (UI-SPEC 4.5), cleared after a few seconds by PlayScreen. */
    var notice by mutableStateOf<String?>(null)

    fun setTouch(mask: InputMask) {
        touchMask = mask
        pushInput()
    }

    fun setPad(mask: InputMask) {
        padMask = mask
        pushInput()
    }

    /** Lets go of every button (on pause, so nothing stays held across it). */
    fun releaseAll() {
        touchMask = InputMask.NONE
        padMask = InputMask.NONE
        loop.setInput(InputMask.NONE)
    }

    private fun pushInput() {
        if (!pauseShown) loop.setInput(touchMask + padMask)
    }

    init {
        if (hasBatterySave && saveFile.isFile) {
            try {
                core.writeSram(saveFile.readBytes())
            } catch (e: Exception) {
                // Wrong size or a foreign file: boot without it rather than refuse the game.
                Log.e(TAG, "ignoring ${saveFile.name}: $e")
            }
        }
        loop.onError = { e -> main.post { error = e } }
    }

    fun start() {
        audio.start()
        loop.start()
        main.postDelayed(saveTick, 1000)
    }

    fun toggleFastForward() {
        fastForward = !fastForward
        loop.fastForward = fastForward
    }

    fun toggleTurbo(bit: InputMask) {
        turbo = if (bit in turbo) turbo - bit else turbo + bit
        loop.setTurbo(turbo)
    }

    var paused: Boolean
        get() = loop.paused
        set(value) {
            loop.paused = value
            if (value) audio.pause() else audio.resume()
        }

    fun reportScale(s: Int) {
        scale = s
    }

    /**
     * Backgrounding: write the `.sav` unconditionally, synchronously on the loop thread (even if
     * the frame callbacks have stopped). Writing it when it isn't dirty means nothing is lost if
     * the process is killed in the background.
     */
    fun suspend() {
        val ok = loop.performSync { writeSave(it) }
        if (!ok) Log.e(TAG, "suspend: the loop thread didn't answer in time")
    }

    /** Writes the `.sav`, then stops the loop and audio and releases the core. */
    fun stop() {
        main.removeCallbacks(saveTick)
        suspend()
        loop.stop()
        audio.stop()
        core.close()
    }

    /** Reads SRAM on the loop thread and writes the `.sav` from there. */
    private fun flushSave(onlyIfDirty: Boolean) = loop.perform { c ->
        if (!onlyIfDirty || c.sramDirty) writeSave(c)
    }

    /** Loop thread. Exact bytes, atomically (write a temp file, then rename over). */
    private fun writeSave(c: FruitCore) {
        if (c.sramSize <= 0) return
        try {
            val bytes = c.readSram()
            saveFile.parentFile?.mkdirs()
            val tmp = File(saveFile.parentFile, saveFile.name + ".tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(saveFile)) {
                saveFile.delete()
                tmp.renameTo(saveFile)
            }
        } catch (e: Exception) {
            Log.e(TAG, "writing ${saveFile.name}: $e")
        }
    }
}
