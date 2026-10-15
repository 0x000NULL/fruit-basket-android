package net.ethanaldrich.fruitbasket.storage

import net.ethanaldrich.fruitbasket.core.N64Pak
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import net.ethanaldrich.fruitbasket.core.DmgPalette
import net.ethanaldrich.fruitbasket.core.DurianMachine
import net.ethanaldrich.fruitbasket.core.DurianRegion
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.core.PixelAspect
import net.ethanaldrich.fruitbasket.library.LibraryLayout
import net.ethanaldrich.fruitbasket.library.LibrarySort
import net.ethanaldrich.fruitbasket.render.ScaleMode
import net.ethanaldrich.fruitbasket.render.ScreenArrangement
import net.ethanaldrich.fruitbasket.theme.AppearancePreference

/**
 * App settings, under the iOS UserDefaults key names (GameSession.DefaultsKey, LauncherPrefs,
 * DMGPalette, PixelAspect), so the two apps describe the same choices the same way. A game is
 * named by its relative path, "Olive/games/Tetris.gb".
 *
 * Every write bumps [version], which Compose reads, so screens follow changes made elsewhere.
 */
class Prefs(private val sp: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("settings", Context.MODE_PRIVATE))

    companion object {
        const val SCALE_MODE = "defaultScaleMode"
        const val TURBO_A = "turboDefaultA"
        const val TURBO_B = "turboDefaultB"
        const val DMG_PALETTE = "dmgPalette"
        const val SNES_ASPECT = "snesPixelAspect"

        /** Kiwi's own aspect (UI-SPEC 16), set in Pause only. */
        const val PCE_ASPECT = "pceAspect"

        /** Cherry's Master System aspect (UI-SPEC 17), set in Pause only. */
        const val SMS_ASPECT = "smsAspect"
        const val PEAR_LANDSCAPE_SCREENS = "pearLandscapeScreens"
        const val HIDE_CONTROLS_WITH_CONTROLLER = "hideControlsWithController"
        const val CONTROL_OPACITY = "controlOpacity"
        const val CONTROL_HAPTICS = "controlHaptics"

        /** Settings › Play › Frame queue: 2 (on, the default) or Off (UI-SPEC 7). */
        const val FRAME_QUEUE = "frameQueue"
        const val SORT = "librarySort"
        const val LAYOUT = "libraryLayout"
        const val FILTER = "libraryFilter"

        /** Comma-separated fruit ids hidden from the Library (Basket › Show in Library). */
        const val HIDDEN_FRUITS = "hiddenFruits"

        const val CHECK_FOR_UPDATES = "checkForUpdates"
        const val LAST_UPDATE_CHECK = "lastUpdateCheck"

        /** The newest `generated` of a signed manifest; an older one is a replay. */
        const val NEWEST_MANIFEST = "newestManifestGenerated"

        /** Debug builds only (`--es fb.updateUrl` / `fb.updateKey`); release builds ignore them. */
        const val DEBUG_UPDATE_URL = "debugUpdateManifestUrl"
        const val DEBUG_UPDATE_KEY = "debugUpdatePublicKey"

        fun scaleModeKey(relativePath: String) = "scaleMode.$relativePath"
        fun cheatsKey(relativePath: String) = "cheats.$relativePath"
        fun sixButtonKey(relativePath: String) = "kiwiSixButton.$relativePath"
        fun n64PakKey(relativePath: String) = "starfruitPak.$relativePath"
        fun durianMachineKey(relativePath: String) = "durianMachine.$relativePath"
        fun durianGameIdKey(relativePath: String) = "durianGameId.$relativePath"
        fun paletteKey(relativePath: String) = "dmgPalette.$relativePath"
        fun figDiscKey(relativePath: String) = "figDisc.$relativePath"
        fun figDiscIdKey(relativePath: String, disc: Int) = "figDiscId.$disc.$relativePath"

        fun parseHidden(raw: String): Set<Fruit> =
            raw.split(',').mapNotNull { id -> Fruit.entries.firstOrNull { it.id == id } }.toSet()

        fun serializeHidden(fruits: Set<Fruit>): String = fruits.map { it.id }.sorted().joinToString(",")
    }

    /** Bumped on every write. */
    var version by mutableIntStateOf(0)
        private set

    private fun write(block: SharedPreferences.Editor.() -> Unit) {
        sp.edit(action = block)
        version++
    }

    // ---- Play ----

    /** This game's Integer/Fill override, else the Settings default, else Integer. */
    fun scaleMode(relativePath: String): ScaleMode = scaleModeOverride(relativePath) ?: defaultScaleMode

    /** Game sheet › Settings…: this game's own Integer/Fill, null for the Settings default. */
    fun scaleModeOverride(relativePath: String): ScaleMode? =
        ScaleMode.entries.firstOrNull { it.id == sp.getString(scaleModeKey(relativePath), null) }

    fun setScaleModeOverride(relativePath: String, mode: ScaleMode?) = write {
        if (mode == null) remove(scaleModeKey(relativePath)) else putString(scaleModeKey(relativePath), mode.id)
    }

    var defaultScaleMode: ScaleMode
        get() = ScaleMode.entries.firstOrNull { it.id == sp.getString(SCALE_MODE, null) } ?: ScaleMode.INTEGER
        set(value) = write { putString(SCALE_MODE, value.id) }

    /** NES Turbo toggles at the start of play: A on by default, as in the mockup. */
    fun turboDefaults(): InputMask {
        var t = InputMask.NONE
        if (turboA) t += InputMask.A
        if (turboB) t += InputMask.B
        return t
    }

    var turboA: Boolean
        get() = sp.getBoolean(TURBO_A, true)
        set(value) = write { putBoolean(TURBO_A, value) }

    var turboB: Boolean
        get() = sp.getBoolean(TURBO_B, false)
        set(value) = write { putBoolean(TURBO_B, value) }

    /** This game's palette if it has one, else every game's, else Pea soup. */
    fun palette(relativePath: String): DmgPalette =
        DmgPalette.of(sp.getString(paletteKey(relativePath), null)) ?: everyGamePalette

    /** Settings › Game Boy palette: every game's palette. */
    var everyGamePalette: DmgPalette
        get() = DmgPalette.of(sp.getString(DMG_PALETTE, null)) ?: DmgPalette.DEFAULT
        set(value) = write { putString(DMG_PALETTE, value.id) }

    /**
     * Applies to this game only (`everyGame == false`), or becomes every game's palette and
     * clears this game's own choice.
     */
    fun choosePalette(palette: DmgPalette, relativePath: String, everyGame: Boolean) = write {
        if (everyGame) {
            putString(DMG_PALETTE, palette.id)
            remove(paletteKey(relativePath))
        } else {
            putString(paletteKey(relativePath), palette.id)
        }
    }

    var aspect: PixelAspect
        get() = PixelAspect.of(sp.getString(SNES_ASPECT, null)) ?: PixelAspect.DEFAULT
        set(value) = write { putString(SNES_ASPECT, value.id) }

    /** Kiwi: Square or TV, for every PC Engine game. */
    var pceAspect: PixelAspect
        get() = PixelAspect.of(sp.getString(PCE_ASPECT, null)) ?: PixelAspect.DEFAULT
        set(value) = write { putString(PCE_ASPECT, value.id) }

    /** Cherry: 8:7 or 4:3 · TV for every Master System game. */
    var smsAspect: PixelAspect
        get() = PixelAspect.of(sp.getString(SMS_ASPECT, null)) ?: PixelAspect.DEFAULT
        set(value) = write { putString(SMS_ASPECT, value.id) }

    /** Durian: this game's machine, "mvs|usa|0" (Game sheet › Settings… › Machine; power-on). */
    fun durianMachine(relativePath: String): DurianMachine {
        val parts = (sp.getString(durianMachineKey(relativePath), null) ?: "").split('|')
        return DurianMachine(
            aes = parts.getOrNull(0) == "aes",
            region = DurianRegion.of(parts.getOrNull(1)),
            freePlay = parts.getOrNull(2) == "1",
        )
    }

    fun setDurianMachine(relativePath: String, m: DurianMachine) = write {
        putString(durianMachineKey(relativePath), "${if (m.aes) "aes" else "mvs"}|${m.region.id}|${if (m.freePlay) 1 else 0}")
    }

    /** Durian: the game_id a game's save and states key on, remembered at its first boot. */
    fun durianGameId(relativePath: String): String? = sp.getString(durianGameIdKey(relativePath), null)

    fun setDurianGameId(relativePath: String, id: String) = write { putString(durianGameIdKey(relativePath), id) }

    /** Kiwi: this game plays with the Avenue Pad 6 (Game sheet › Settings…; applied at the next start). */
    fun sixButton(relativePath: String): Boolean = sp.getBoolean(sixButtonKey(relativePath), false)

    fun setSixButton(relativePath: String, on: Boolean) = write { putBoolean(sixButtonKey(relativePath), on) }

    /** Starfruit: the pak in controller 1 (Game sheet › Settings… › Controller pak; applied at the next start). */
    fun n64Pak(relativePath: String): N64Pak = N64Pak.of(sp.getString(n64PakKey(relativePath), null))

    fun setN64Pak(relativePath: String, pak: N64Pak) = write { putString(n64PakKey(relativePath), pak.key) }

    /** Pear: how landscape shows the two DS screens (Pause › Screens in landscape), for every DS game. */
    var landscapeScreens: ScreenArrangement
        get() = ScreenArrangement.landscape(sp.getString(PEAR_LANDSCAPE_SCREENS, null))
        set(value) = write { putString(PEAR_LANDSCAPE_SCREENS, value.id) }

    /** Fig: the disc a multi-disc game is on (0-based); a cold boot or Continue starts there. */
    fun figDisc(relativePath: String): Int = sp.getInt(figDiscKey(relativePath), 0)

    fun setFigDisc(relativePath: String, disc: Int) = write { putInt(figDiscKey(relativePath), disc) }

    /** Fig: a disc's disc_id once it has been booted (keys its states; disc 0's keys the game). */
    fun figDiscId(relativePath: String, disc: Int): String? = sp.getString(figDiscIdKey(relativePath, disc), null)

    fun setFigDiscId(relativePath: String, disc: Int, id: String) = write { putString(figDiscIdKey(relativePath, disc), id) }

    /** NES cheat codes for a game, one per line (Game sheet › Settings…). */
    fun cheats(relativePath: String): List<String> = cheatsText(relativePath).lines().filter { it.isNotBlank() }

    fun cheatsText(relativePath: String): String = sp.getString(cheatsKey(relativePath), "") ?: ""

    fun setCheatsText(relativePath: String, text: String) = write { putString(cheatsKey(relativePath), text) }

    var hideControlsWithController: Boolean
        get() = sp.getBoolean(HIDE_CONTROLS_WITH_CONTROLLER, true)
        set(value) = write { putBoolean(HIDE_CONTROLS_WITH_CONTROLLER, value) }

    var controlOpacity: Float
        get() = sp.getFloat(CONTROL_OPACITY, 1f)
        set(value) = write { putFloat(CONTROL_OPACITY, value) }

    var controlHaptics: Boolean
        get() = sp.getBoolean(CONTROL_HAPTICS, true)
        set(value) = write { putBoolean(CONTROL_HAPTICS, value) }

    /**
     * The frame queue for the fruits that opt in (Kumquat, Starfruit): on, they run two frames ahead of the
     * screen; off, lockstep for the lowest input lag. Applies from the next game started.
     */
    var frameQueue: Boolean
        get() = sp.getBoolean(FRAME_QUEUE, true)
        set(value) = write { putBoolean(FRAME_QUEUE, value) }

    // ---- Launcher ----

    var appearance: AppearancePreference
        get() = AppearancePreference.of(sp.getString(AppearancePreference.STORAGE_KEY, null))
        set(value) = write { putString(AppearancePreference.STORAGE_KEY, value.id) }

    var sort: LibrarySort
        get() = LibrarySort.entries.firstOrNull { it.id == sp.getString(SORT, null) } ?: LibrarySort.RECENT
        set(value) = write { putString(SORT, value.id) }

    var layout: LibraryLayout
        get() = LibraryLayout.entries.firstOrNull { it.id == sp.getString(LAYOUT, null) } ?: LibraryLayout.COVERS
        set(value) = write { putString(LAYOUT, value.id) }

    /** The Library's chip: a fruit, or null for All. */
    var filter: Fruit?
        get() = Fruit.entries.firstOrNull { it.id == sp.getString(FILTER, "") }
        set(value) = write { putString(FILTER, value?.id ?: "") }

    var hiddenFruits: Set<Fruit>
        get() = parseHidden(sp.getString(HIDDEN_FRUITS, "") ?: "")
        set(value) = write { putString(HIDDEN_FRUITS, serializeHidden(value)) }

    // ---- Updates ----

    /** Settings › About › Check for updates: once a day, on launch. On by default. */
    var checkForUpdates: Boolean
        get() = sp.getBoolean(CHECK_FOR_UPDATES, true)
        set(value) = write { putBoolean(CHECK_FOR_UPDATES, value) }

    /** When the last check finished (epoch ms), whatever it found; 0 for never. */
    var lastUpdateCheck: Long
        get() = sp.getLong(LAST_UPDATE_CHECK, 0)
        set(value) = write { putLong(LAST_UPDATE_CHECK, value) }

    var newestManifestGenerated: String?
        get() = sp.getString(NEWEST_MANIFEST, null)
        set(value) = write { if (value == null) remove(NEWEST_MANIFEST) else putString(NEWEST_MANIFEST, value) }

    var debugUpdateUrl: String?
        get() = sp.getString(DEBUG_UPDATE_URL, null)
        set(value) = write { if (value == null) remove(DEBUG_UPDATE_URL) else putString(DEBUG_UPDATE_URL, value) }

    var debugUpdateKey: String?
        get() = sp.getString(DEBUG_UPDATE_KEY, null)
        set(value) = write { if (value == null) remove(DEBUG_UPDATE_KEY) else putString(DEBUG_UPDATE_KEY, value) }
}
