package net.ethanaldrich.fruitbasket.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import net.ethanaldrich.fruitbasket.core.DmgPalette
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.core.PixelAspect
import net.ethanaldrich.fruitbasket.render.ScaleMode

/**
 * App settings, under the iOS UserDefaults key names (GameSession.DefaultsKey, LauncherPrefs,
 * DMGPalette, PixelAspect), so the two apps describe the same choices the same way. A game is
 * named by its relative path, "Olive/games/Tetris.gb".
 */
class Prefs(private val sp: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("settings", Context.MODE_PRIVATE))

    companion object {
        const val SCALE_MODE = "defaultScaleMode"
        const val TURBO_A = "turboDefaultA"
        const val TURBO_B = "turboDefaultB"
        const val DMG_PALETTE = "dmgPalette"
        const val SNES_ASPECT = "snesPixelAspect"
        const val HIDE_CONTROLS_WITH_CONTROLLER = "hideControlsWithController"
        const val CONTROL_OPACITY = "controlOpacity"
        const val CONTROL_HAPTICS = "controlHaptics"

        fun scaleModeKey(relativePath: String) = "scaleMode.$relativePath"
        fun cheatsKey(relativePath: String) = "cheats.$relativePath"
        fun paletteKey(relativePath: String) = "dmgPalette.$relativePath"
    }

    /** This game's Integer/Fill override, else the Settings default, else Integer. */
    fun scaleMode(relativePath: String): ScaleMode =
        ScaleMode.entries.firstOrNull { it.id == sp.getString(scaleModeKey(relativePath), null) }
            ?: ScaleMode.entries.firstOrNull { it.id == sp.getString(SCALE_MODE, null) }
            ?: ScaleMode.INTEGER

    /** NES Turbo toggles at the start of play: A on by default, as in the mockup. */
    fun turboDefaults(): InputMask {
        var t = InputMask.NONE
        if (sp.getBoolean(TURBO_A, true)) t += InputMask.A
        if (sp.getBoolean(TURBO_B, false)) t += InputMask.B
        return t
    }

    /** This game's palette if it has one, else every game's, else Pea soup. */
    fun palette(relativePath: String): DmgPalette =
        DmgPalette.of(sp.getString(paletteKey(relativePath), null))
            ?: DmgPalette.of(sp.getString(DMG_PALETTE, null))
            ?: DmgPalette.DEFAULT

    /**
     * Applies to this game only (`everyGame == false`), or becomes every game's palette and
     * clears this game's own choice.
     */
    fun choosePalette(palette: DmgPalette, relativePath: String, everyGame: Boolean) = sp.edit {
        if (everyGame) {
            putString(DMG_PALETTE, palette.id)
            remove(paletteKey(relativePath))
        } else {
            putString(paletteKey(relativePath), palette.id)
        }
    }

    var aspect: PixelAspect
        get() = PixelAspect.of(sp.getString(SNES_ASPECT, null)) ?: PixelAspect.DEFAULT
        set(value) = sp.edit { putString(SNES_ASPECT, value.id) }

    /** NES cheat codes for a game, one per line (Game sheet › Settings…). */
    fun cheats(relativePath: String): List<String> =
        (sp.getString(cheatsKey(relativePath), "") ?: "").lines().filter { it.isNotBlank() }

    val hideControlsWithController: Boolean get() = sp.getBoolean(HIDE_CONTROLS_WITH_CONTROLLER, true)
    val controlOpacity: Float get() = sp.getFloat(CONTROL_OPACITY, 1f)
    val controlHaptics: Boolean get() = sp.getBoolean(CONTROL_HAPTICS, true)
}
