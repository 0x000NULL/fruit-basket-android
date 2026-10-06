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
import net.ethanaldrich.fruitbasket.core.DmgPalette
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.FruitCore
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.core.MulberryCore
import net.ethanaldrich.fruitbasket.core.NesCore
import net.ethanaldrich.fruitbasket.core.OliveCore
import net.ethanaldrich.fruitbasket.core.PixelAspect
import net.ethanaldrich.fruitbasket.render.ScaleMode
import net.ethanaldrich.fruitbasket.storage.Prefs
import java.io.File
import kotlin.math.roundToInt

/**
 * One game being played: the core, its emulation loop and the audio output (iOS
 * `GameSession`, without the library, save-state slots and resume, which come in A4).
 *
 * Battery saves follow iOS: the `.sav` is read at boot, written within a second of the game
 * changing it, on pause, and unconditionally on suspend and stop. Per fruit: NES gets its Turbo
 * defaults, cheats and the rewind ring; Olive its DMG palette; Mulberry its pixel aspect.
 *
 * Main thread, except where noted. Compose reads the `mutableStateOf` fields.
 */
class PlaySession(
    val fruit: Fruit,
    val title: String,
    rom: ByteArray,
    /** The battery save's file (`<game>.sav`, or `.srm` for SNES), beside the ROM. */
    private val saveFile: File,
    private val prefs: Prefs? = null,
    /** "Olive/games/Tetris.gb": the key for per-game settings. */
    val relativePath: String = "${fruit.title}/games/$title",
) {
    companion object {
        private const val TAG = "FruitBasket.session"

        /** NES rewind: ~32 MB of snapshots every 2 frames (about 50 s). */
        const val REWIND_BUDGET_BYTES = 32 * 1024 * 1024

        /** Pause's `[CHIP] · battery save` line (Mulberry-Desk-Pause). */
        fun cartridgeLine(chip: String, batterySave: Boolean): String {
            val parts = listOfNotNull(chip.ifEmpty { null }, if (batterySave) "battery save" else null)
            return if (parts.isEmpty()) "no battery save" else parts.joinToString(" · ")
        }
    }

    val core: FruitCore = fruit.makeCore(rom)
    val info: CoreInfo = core.info
    val display: CoreDisplay = core.display
    val hasBatterySave = core.sramSize > 0

    /** Olive: the cartridge runs in Game Boy Color mode. */
    val isColor = (core as? OliveCore)?.isColor ?: false

    /** Mulberry: the enhancement chip ("SuperFX", "SA-1", ...), "" for none. */
    val cartChip = (core as? MulberryCore)?.cartChip ?: ""
    val cartridgeLine get() = cartridgeLine(cartChip, hasBatterySave)

    /** The palette row shows for monochrome Game Boy games only. */
    val paletteApplies get() = fruit == Fruit.OLIVE && !isColor

    /** The Aspect control shows for cores whose pixels aren't square on a TV. */
    val aspectApplies get() = display.tvParNum != display.tvParDen

    private val audio = AudioOutput()
    val loop = EmulationLoop(core, audio.ring)
    private val main = Handler(Looper.getMainLooper())
    private val saveTick = object : Runnable {
        override fun run() {
            flushSave(onlyIfDirty = true)
            main.postDelayed(this, 1000)
        }
    }

    var mode by mutableStateOf(prefs?.scaleMode(relativePath) ?: ScaleMode.INTEGER)
    var scale by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<CoreError?>(null)
        private set

    var fastForward by mutableStateOf(false)
        private set

    /** NES Turbo toggles (UI-SPEC 4.1); A is on by default, as in the mockup. */
    var turbo by mutableStateOf(if (fruit == Fruit.CRABAPPLE) prefs?.turboDefaults() ?: InputMask.A else InputMask.NONE)
        private set

    /** Olive: the DMG palette in use (meaningful when [paletteApplies]). */
    var palette by mutableStateOf(prefs?.palette(relativePath) ?: DmgPalette.DEFAULT)
        private set

    /** Mulberry: 8:7 square pixels or 4:3 TV (Settings default, changeable in Pause). */
    var aspect by mutableStateOf(prefs?.aspect ?: PixelAspect.DEFAULT)
        private set

    /** Horizontal stretch for the renderer: 1, or the core's tv_par in the TV aspect. */
    val par: Double get() = aspect.par(display)

    /** NES: keep the rewind ring (Pause › Rewind). */
    var rewindEnabled by mutableStateOf(true)
        private set

    /** Rewind held (UI-SPEC 4.1): play steps back through the ring. */
    var rewinding by mutableStateOf(false)
        private set

    /** Pause is showing (PlayScreen); the activity sets it when the app goes to the background. */
    var pauseShown by mutableStateOf(false)

    /** Touch-overlay buttons down (drawn as pressed). The core gets touch ∪ controller. */
    var touchMask by mutableStateOf(InputMask.NONE)
        private set
    private var padMask = InputMask.NONE

    /** UI-SPEC 4.6: a connected controller hides the touch controls until the screen is tapped. */
    var controlsHidden by mutableStateOf(false)

    /** A short notice over the picture (UI-SPEC 4.5), cleared after 3 s by PlayScreen. */
    var notice by mutableStateOf<String?>(null)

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
        loop.setTurbo(turbo)
    }

    fun start() {
        audio.start()
        loop.start()
        main.postDelayed(saveTick, 1000)
        applyRewindRecording()
        applyPalette()
        applyCheats()
    }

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

    fun toggleFastForward() {
        fastForward = !fastForward
        loop.fastForward = fastForward
    }

    fun toggleTurbo(bit: InputMask) {
        turbo = if (bit in turbo) turbo - bit else turbo + bit
        loop.setTurbo(turbo)
    }

    /** Hold to rewind (NES). Shows how much is kept, as iOS does. */
    fun holdRewind(on: Boolean) {
        val active = on && rewindEnabled && fruit == Fruit.CRABAPPLE
        rewinding = on
        loop.rewinding = active
        if (active) {
            val seconds = loop.rewindSecondsKept.roundToInt()
            notice = if (seconds > 0) "rewind · last $seconds seconds kept" else "rewind · nothing kept yet"
        }
    }

    fun enableRewind(on: Boolean) {
        rewindEnabled = on
        applyRewindRecording()
    }

    private fun applyRewindRecording() {
        val on = rewindEnabled && fruit == Fruit.CRABAPPLE
        loop.setRewindRecording(if (on) REWIND_BUDGET_BYTES else null)
    }

    /** Olive: picks a DMG palette for this game or for every Game Boy game, and repaints now. */
    fun choosePalette(p: DmgPalette, everyGame: Boolean) {
        prefs?.choosePalette(p, relativePath, everyGame)
        palette = p
        applyPalette()
    }

    /** Hands the palette to the core, which repaints at once, so a paused screen shows it. */
    private fun applyPalette() {
        if (!paletteApplies) return
        val p = palette
        loop.perform { c ->
            (c as? OliveCore)?.setPalette(p)
            loop.republish()
        }
    }

    /** Mulberry: 8:7 or 4:3 TV, saved as the Settings default too (as on iOS). */
    fun chooseAspect(a: PixelAspect) {
        aspect = a
        prefs?.aspect = a
    }

    /** NES cheat codes from the Game sheet's Settings… (one per line; empty clears). */
    fun applyCheats() {
        if (fruit != Fruit.CRABAPPLE) return
        val lines = prefs?.cheats(relativePath) ?: return
        loop.perform { c -> (c as? NesCore)?.setCheats(lines) }
    }

    var paused: Boolean
        get() = loop.paused
        set(value) {
            loop.paused = value
            if (value) {
                audio.pause()
                flushSave(onlyIfDirty = true)
            } else {
                audio.resume()
            }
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
