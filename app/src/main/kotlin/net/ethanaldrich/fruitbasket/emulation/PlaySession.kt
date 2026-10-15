package net.ethanaldrich.fruitbasket.emulation

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.ethanaldrich.fruitbasket.core.CherryCore
import net.ethanaldrich.fruitbasket.core.CoconutCore
import net.ethanaldrich.fruitbasket.core.ConsoleSwitch
import net.ethanaldrich.fruitbasket.core.CoreDisplay
import net.ethanaldrich.fruitbasket.core.DurianCore
import net.ethanaldrich.fruitbasket.core.DurianMachine
import net.ethanaldrich.fruitbasket.core.CoreError
import net.ethanaldrich.fruitbasket.core.CoreInfo
import net.ethanaldrich.fruitbasket.core.CoreScreen
import net.ethanaldrich.fruitbasket.core.DmgPalette
import net.ethanaldrich.fruitbasket.core.FigCore
import net.ethanaldrich.fruitbasket.core.CoreException
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.FruitCore
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.core.KiwiCore
import net.ethanaldrich.fruitbasket.core.KiwiRegion
import net.ethanaldrich.fruitbasket.core.KumquatCore
import net.ethanaldrich.fruitbasket.core.N64Pak
import net.ethanaldrich.fruitbasket.core.StarfruitCore
import net.ethanaldrich.fruitbasket.core.MulberryCore
import net.ethanaldrich.fruitbasket.core.NesCore
import net.ethanaldrich.fruitbasket.core.OliveCore
import net.ethanaldrich.fruitbasket.core.PearCore
import net.ethanaldrich.fruitbasket.core.PixelAspect
import net.ethanaldrich.fruitbasket.core.PlumHeader
import net.ethanaldrich.fruitbasket.library.LibraryIndex
import net.ethanaldrich.fruitbasket.library.PlayClock
import net.ethanaldrich.fruitbasket.render.ScaleMode
import net.ethanaldrich.fruitbasket.render.ScreenArrangement
import net.ethanaldrich.fruitbasket.render.ScreenMap
import net.ethanaldrich.fruitbasket.render.Thumbnail
import net.ethanaldrich.fruitbasket.storage.Disc
import net.ethanaldrich.fruitbasket.storage.FigLayout
import net.ethanaldrich.fruitbasket.storage.Game
import net.ethanaldrich.fruitbasket.storage.GameStore
import net.ethanaldrich.fruitbasket.storage.Memstick
import net.ethanaldrich.fruitbasket.storage.Prefs
import net.ethanaldrich.fruitbasket.storage.SlotInfo
import net.ethanaldrich.fruitbasket.storage.StateStore
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** The Saved toast (UI-SPEC 4.5). */
data class SavedToast(
    val slot: Int,
    val thumbnail: Bitmap?,
    val savedAt: Long,
    /** When the slot's previous contents were saved; null if the slot was empty. */
    val replaced: Long?,
    val id: Long = System.nanoTime(),
)

/**
 * One game being played: the core, its emulation loop, audio, battery saves, save states,
 * resume and play time (iOS `GameSession`).
 *
 * Battery saves follow iOS: the `.sav` is read at boot, written within a second of the game
 * changing it, on pause, and unconditionally on suspend and stop, together with `auto.state`,
 * which the next boot continues from. Per fruit: NES gets its Turbo defaults, cheats and the
 * rewind ring; Olive its DMG palette; Mulberry its pixel aspect; Pear its screens, stylus and lid;
 * Coconut its console switches and paddles; Kumquat its memory stick, its nub and the frame queue;
 * Starfruit its pak, its Controller Pak (`.mpk`), the Rumble Pak's motor, the stick and the queue.
 *
 * Main thread, except where noted. Compose reads the `mutableStateOf` fields.
 */
class PlaySession(
    val game: Game,
    private val store: GameStore,
    private val prefs: Prefs? = null,
    /** Play time, last played and covers (null in tests that don't care). */
    private val index: LibraryIndex? = null,
) {
    companion object {
        private const val TAG = "FruitBasket.session"

        /** NES rewind: ~32 MB of snapshots every 2 frames (about 50 s). */
        const val REWIND_BUDGET_BYTES = 32 * 1024 * 1024

        /** The first play's cover is the frame this long in (UI-SPEC 3.1). */
        private const val COVER_DELAY_MS = 6000L

        /** Pause's `[CHIP] · battery save` line (Mulberry-Desk-Pause). */
        fun cartridgeLine(chip: String, batterySave: Boolean): String {
            val parts = listOfNotNull(chip.ifEmpty { null }, if (batterySave) "battery save" else null)
            return if (parts.isEmpty()) "no battery save" else parts.joinToString(" · ")
        }

        /**
         * Cold boot from the ROM plus the `.sav`, then Continue from `auto.state` if there is
         * one (UI-SPEC 6). An `auto.state` that won't load (FB_ERR_STATE after an update changed
         * a core's state format) is discarded and the game cold-boots from the `.sav`, silently.
         */
        fun boot(game: Game, rom: ByteArray, store: GameStore, states: StateStore): Pair<FruitCore, Boolean> =
            boot(game, store, { game.fruit.makeCore(rom) }) { states }.let { (core, resumed) -> core to resumed }

        /**
         * [boot] with the core made by `make` and the state store chosen once the core is up:
         * a Fig disc's states are keyed by its disc_id, which only the core knows.
         */
        fun boot(
            game: Game,
            store: GameStore,
            make: () -> FruitCore,
            /** The game whose save file the core gets: Durian's is named by its game_id. */
            saveFor: (FruitCore) -> Game = { game },
            statesFor: (FruitCore) -> StateStore,
        ): Triple<FruitCore, Boolean, StateStore> {
            fun coldBoot(): FruitCore {
                val core = make()
                // No `sramSize > 0` gate: a DS core reports 0 until its save chip is sized, and a
                // restored save is what sizes it (CORE-ABI v1.2 rules a and b). A core without
                // battery memory refuses the write, which is logged and ignored like any other.
                store.loadSave(saveFor(core))?.let { sav ->
                    try {
                        core.writeSram(sav)
                    } catch (e: Exception) {
                        // Wrong size or a foreign file (e.g. a DeSmuME .dsv, which Pear refuses):
                        // boot without it rather than refuse the game.
                        Log.e(TAG, "ignoring ${game.saveFile.name}: $e")
                    }
                }
                return core
            }

            val core = coldBoot()
            val states = try {
                statesFor(core)
            } catch (e: Exception) {
                core.close()
                throw e
            }
            val auto = states.readAuto() ?: return Triple(core, false, states)
            return try {
                core.loadState(auto)
                Triple(core, true, states)
            } catch (e: Exception) {
                Log.i(TAG, "auto.state didn't load ($e); cold boot from .sav")
                states.deleteAuto()
                // A failed load may have touched the core; start over from a fresh one.
                core.close()
                Triple(coldBoot(), false, states)
            }
        }

        /** A Fig state key: the disc's disc_id, or "<Title>.disc<N>" for a disc without SYSTEM.CNF (UI-SPEC 14). */
        private fun figStateKey(core: FruitCore, game: Game, disc: Int): String =
            (core as FigCore).discId.ifEmpty { "${game.title}.disc${disc + 1}" }
    }

    val fruit: Fruit get() = game.fruit
    val title: String get() = game.title
    val relativePath: String get() = game.relativePath

    /**
     * The game's key for covers, play time and the library: the ROM's SHA-1, or for a Fig disc
     * game its first disc's disc_id (UI-SPEC §14).
     */
    val romSha1: String

    /** This game's save states: for Fig, the inserted disc's (each disc has its own slots). */
    var states: StateStore
        private set
    val core: FruitCore

    /** Continued from `auto.state` rather than cold-booted. */
    val resumed: Boolean

    /** Fig: the game's discs (one for most games); empty for other fruits and .exe games. */
    val discs: List<Disc> = if (game.fruit == Fruit.FIG && game.isFolder) FigLayout.discs(game.file) else emptyList()

    /** Fig: the inserted disc, an index into [discs]. */
    var discIndex by mutableIntStateOf(0)
        private set

    /** The game as its save file is named: Durian's by game_id (`mslug.sav`), every other fruit's by title. */
    val saveGame: Game

    /** Starfruit: this game's pak, applied right after create (Game sheet › Settings… › Controller pak). */
    val n64Pak: N64Pak = if (game.fruit == Fruit.STARFRUIT) prefs?.n64Pak(game.relativePath) ?: N64Pak.DEFAULT else N64Pak.NONE

    /** Durian: this game's machine, applied at power-on (Game sheet › Settings… › Machine). */
    val durianMachine: DurianMachine = if (game.fruit == Fruit.DURIAN) prefs?.durianMachine(game.relativePath) ?: DurianMachine() else DurianMachine()

    init {
        if (game.fruit == Fruit.DURIAN) {
            // files[0] is the game; every other zip in Durian/games is a parent candidate (the
            // core finds the parent by its contents). Nothing is read into memory here.
            val candidates = store.games.filter { it.fruit == Fruit.DURIAN && it.file != game.file && it.extension.equals("zip", true) }
            val files = listOf(game.file) + candidates.map { it.file }
            val machine = durianMachine
            val (c, r, s) = boot(
                game,
                store,
                { DurianCore.boot(files).also { it.setMachine(machine) } },
                saveFor = { game.copy(saveKey = (it as DurianCore).gameId) },
            ) { StateStore(store.root, game.fruit, (it as DurianCore).gameId) }
            core = c
            resumed = r
            states = s
            romSha1 = (c as DurianCore).gameId
            prefs?.setDurianGameId(game.relativePath, romSha1)
            saveGame = game.copy(saveKey = romSha1)
        } else if (game.fruit == Fruit.KUMQUAT) {
            // UI-SPEC 20: the stick is set right after create, before the first frame; states,
            // covers and play time key on the core's game_id. A UMD image stays open until close.
            val stick = store.memstickFolder
            val (c, r, s) = boot(
                game,
                store,
                { KumquatCore.boot(game.file).also { it.setMemstick(stick) } },
            ) { StateStore(store.root, game.fruit, (it as KumquatCore).gameId) }
            core = c
            resumed = r
            states = s
            romSha1 = (c as KumquatCore).gameId
            saveGame = game
        } else if (game.fruit == Fruit.STARFRUIT) {
            // UI-SPEC 21: the pak right after create, the .sav (sram_write) and the .mpk (card_write
            // on slot 0, plugged in or not) before the first frame; everything keys on game_id.
            val rom = game.file.readBytes()
            val pak = n64Pak
            val (c, r, s) = boot(
                game,
                store,
                {
                    StarfruitCore(rom).also { core ->
                        core.setPak(0, pak)
                        store.loadControllerPak(game.copy(saveKey = core.gameId))?.let { mpk ->
                            try {
                                core.cardWrite(0, mpk)
                            } catch (e: Exception) {
                                Log.e(TAG, "ignoring ${core.gameId}.mpk: $e")
                            }
                        }
                    }
                },
                saveFor = { game.copy(saveKey = (it as StarfruitCore).gameId) },
            ) { StateStore(store.root, game.fruit, (it as StarfruitCore).gameId) }
            core = c
            resumed = r
            states = s
            romSha1 = (c as StarfruitCore).gameId
            saveGame = game.copy(saveKey = romSha1)
        } else if (discs.isNotEmpty()) {
            val disc = (prefs?.figDisc(game.relativePath) ?: 0).coerceIn(discs.indices)
            discIndex = disc
            val (c, r, s) = boot(game, store, { FigCore.boot(discs[disc].files) }) { figStates(it, disc) }
            core = c
            resumed = r
            states = s
            romSha1 = prefs?.figDiscId(game.relativePath, 0)
                ?: if (disc == 0) s.key else firstDiscId()
            saveGame = game
        } else {
            if (game.fruit == Fruit.FIG && game.isFolder) throw CoreException(CoreError.ROM) // no complete disc
            val rom = game.file.readBytes()
            romSha1 = StateStore.sha1Hex(rom)
            val s = StateStore(store.root, game.fruit, romSha1)
            // Kiwi's region and pad are set right after create, before the save and the first frame.
            // Cherry is always created with its file name (UI-SPEC 17).
            val make = when (game.fruit) {
                Fruit.KIWI -> { { KiwiCore(rom, KiwiRegion.isUs(game.file.name), prefs?.sixButton(game.relativePath) ?: false) } }
                Fruit.CHERRY -> { { CherryCore(rom, game.file.name) } }
                else -> { { game.fruit.makeCore(rom) } }
            }
            val (c, r) = boot(game, store, make) { s }
            core = c
            resumed = r
            states = s
            saveGame = game
        }
    }

    /** Fig: the states of `disc`, now inserted in `core`; remembers its disc_id. */
    private fun figStates(core: FruitCore, disc: Int): StateStore {
        val key = figStateKey(core, game, disc)
        prefs?.setFigDiscId(game.relativePath, disc, key)
        return StateStore(store.root, game.fruit, key)
    }

    /** Fig: disc 1's disc_id when play starts on a later disc, read once from a throwaway core. */
    private fun firstDiscId(): String = try {
        FigCore.boot(discs[0].files).use { figStateKey(it, game, 0) }.also { prefs?.setFigDiscId(game.relativePath, 0, it) }
    } catch (e: Exception) {
        Log.e(TAG, "reading disc 1's id: $e")
        states.key
    }

    val info: CoreInfo = core.info
    val display: CoreDisplay = core.display

    /**
     * The cartridge has battery-backed save memory (a `.sav` / `.srm` is kept). A DS cartridge
     * only reports its save chip once the game first uses it (CORE-ABI v1.2 rule a), so this can
     * turn true while playing; the save flushes update it.
     */
    var hasBatterySave by mutableStateOf(if (game.fruit == Fruit.CHERRY) saveGame.saveFile.isFile else core.sramSize > 0)
        private set

    /**
     * Cherry: every cart reports 32 KB of cart RAM, so the `.sav` is kept only once the game has
     * written it (or one exists). Read and set on the loop thread.
     */
    @Volatile
    private var saveKept = game.fruit != Fruit.CHERRY || saveGame.saveFile.isFile

    /**
     * Cherry: a state load (a slot, or Continue from auto.state) rolls cart RAM back, so the first
     * battery write after one keeps the old `.sav` as `.sav.bak` (one generation, UI-SPEC 17).
     */
    @Volatile
    private var backupArmed = game.fruit == Fruit.CHERRY && resumed

    /** Cherry: a Game Gear, from the core (160x144, one port). */
    val isGameGear: Boolean = (core as? CherryCore)?.isGameGear ?: false

    /** Pear: the two DS screens in the frame (CORE-ABI v1.2); empty for one-screen fruits. */
    val screens: List<CoreScreen> = core.screens

    /** The frame has a touch screen (Pear's bottom screen). */
    val hasTouchScreen: Boolean get() = screens.any { it.touch }

    /** The renderer's latest screen layout, for mapping stylus touches to the touch screen. */
    val screenMap = ScreenMap()

    /** Olive: the cartridge runs in Game Boy Color mode. */
    val isColor = (core as? OliveCore)?.isColor ?: false

    /** Mulberry: the enhancement chip ("SuperFX", "SA-1", ...), "" for none. */
    val cartChip = (core as? MulberryCore)?.cartChip ?: ""
    val cartridgeLine get() = cartridgeLine(cartChip, hasBatterySave)

    /** The palette row shows for monochrome Game Boy games only. */
    val paletteApplies get() = fruit == Fruit.OLIVE && !isColor

    /**
     * The Aspect control shows for cores whose pixels aren't square on a TV, unless the core
     * draws a 4:3 picture anyway (Coconut's 103/60 is already in its 4:3 window).
     */
    val aspectApplies get() = !display.aspect43 && display.tvParNum != display.tvParDen

    private val audio = AudioOutput()

    /**
     * The fruits that opt in (Kumquat) run ahead of the display on the frame queue, unless
     * Settings › Play › Frame queue is Off (UI-SPEC 7).
     */
    val loop = EmulationLoop(core, audio.ring, if (prefs?.frameQueue == false) 0 else game.fruit.queueDepth)
    private val main = Handler(Looper.getMainLooper())

    /** PNG encoding off the loop and main threads. */
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "FruitBasket.thumbs") }
    private val saveTick = object : Runnable {
        override fun run() {
            flushSave(onlyIfDirty = true)
            main.postDelayed(this, 1000)
        }
    }
    private val analogTick = object : Runnable {
        override fun run() {
            loop.perform { c ->
                val on = (c as? FigCore)?.padAnalog() ?: false
                main.post { if (padAnalog != on) padAnalog = on }
            }
            main.postDelayed(this, 200)
        }
    }
    /** Starfruit: which file the game wrote last, for Pause's footer (".sav written" / ".mpk written"). */
    var lastWritten by mutableStateOf<String?>(null)
        private set

    /** Starfruit: the Rumble Pak's motor, on the controller or the phone (UI-SPEC 21). Main thread. */
    var rumbleOutput: RumbleOutput? = null
        set(value) {
            field?.set(false)
            field = value
        }
    private var motorOn = false

    /** Kumquat: the memory stick, and the stick writes last seen and last backed up (UI-SPEC 20). */
    private val memstick = if (game.fruit == Fruit.KUMQUAT) Memstick(store.memstickFolder) else null
    private var stickWritesSeen = 0L
    private var stickWritesBackedUp = 0L

    private val clock = PlayClock()
    private var recordedMs = 0L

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

    /**
     * Kiwi: this game plays with the Avenue Pad 6 (III-VI on the overlay). Plum: the header lists a
     * 6-button pad, which the core plugs in (X Y Z and Mode on the overlay). Fixed for the session.
     */
    val sixButton: Boolean = when (fruit) {
        Fruit.KIWI -> prefs?.sixButton(relativePath) == true
        Fruit.PLUM -> PlumHeader.sixButton(game.file)
        else -> false
    }

    /**
     * Mulberry: 8:7 square pixels or 4:3 TV (Settings default, changeable in Pause). Kiwi keeps
     * its own Square / TV choice.
     */
    var aspect by mutableStateOf(
        when (fruit) {
            Fruit.KIWI -> prefs?.pceAspect
            Fruit.CHERRY -> prefs?.smsAspect
            else -> prefs?.aspect
        } ?: PixelAspect.DEFAULT,
    )
        private set

    /** Horizontal stretch for the renderer: 1, or the core's tv_par in the TV aspect (never on a 4:3 core). */
    val par: Double get() = if (display.aspect43) 1.0 else aspect.par(display)

    /** Pear: how landscape shows the two screens (Pause › Screens). Portrait always stacks them. */
    var landscapeScreens by mutableStateOf(prefs?.landscapeScreens ?: ScreenArrangement.TOP_LARGE)
        private set

    /**
     * Pear: the lid is shut (Pause › Close lid). Games that support it sleep; opening wakes them.
     * A player action only, never automatic; a new session starts with it open.
     */
    var lidClosed by mutableStateOf(false)
        private set

    /** NES: keep the rewind ring (Pause › Rewind). */
    var rewindEnabled by mutableStateOf(true)
        private set

    /** Rewind held (UI-SPEC 4.1): play steps back through the ring. */
    var rewinding by mutableStateOf(false)
        private set

    /**
     * Coconut: the switches in their "on" position (Left A, Right A, B&W). A new core starts with
     * none; the core keeps them across reset and state load, and so does this mirror.
     */
    var consoleSwitches by mutableStateOf(emptySet<ConsoleSwitch>())
        private set

    /** Fig: the pad on port 0 is in analog mode (its LED); polled while playing. */
    var padAnalog by mutableStateOf(false)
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

    /** Slots 1...4 (index 0...3); null = empty. */
    var slots by mutableStateOf(states.allInfo())
        private set

    /** The Save/Load target in Pause, 1...4. */
    var selectedSlot by mutableIntStateOf(1)

    /** Shown after Save state; its slot's old files are kept until it goes away (for Undo). */
    var savedToast by mutableStateOf<SavedToast?>(null)
        private set

    init {
        loop.onError = { e -> main.post { error = e } }
        loop.setTurbo(turbo)
        if (n64Pak == N64Pak.RUMBLE) {
            // Read after each run_frame on the core's thread and carried with its frame (UI-SPEC 21).
            loop.frameSignal = { c -> (c as? StarfruitCore)?.rumble(0) ?: false }
            loop.onSignal = { on -> main.post { setMotor(on) } }
        }
    }

    /** The Rumble Pak's motor as the presented frame has it; always off while paused. */
    private fun setMotor(on: Boolean) {
        motorOn = on
        rumbleOutput?.set(on && !paused)
    }

    fun start() {
        audio.start()
        loop.start()
        main.postDelayed(saveTick, 1000)
        if (fruit == Fruit.FIG) main.post(analogTick)
        index?.markStarted(game, romSha1)
        clock.resume()
        scheduleCoverCapture()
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
        if (!pauseShown) loop.setInput(playMask(touchMask + padMask))
    }

    /**
     * What play input reaches the core. Coconut's L, R and X flip console switches, so play
     * never sends them (nor Y): the switches are Pause only (UI-SPEC 15).
     */
    private fun playMask(m: InputMask): InputMask =
        if (fruit == Fruit.COCONUT) m - InputMask.L - InputMask.R - InputMask.X - InputMask.Y else m

    /** Coconut: flips a console switch (Pause › Console) with one press of its bit on port 0. */
    fun flipSwitch(switch: ConsoleSwitch) {
        if (fruit != Fruit.COCONUT) return
        consoleSwitches = if (switch in consoleSwitches) consoleSwitches - switch else consoleSwitches + switch
        // Pause released every button, so port 0 holds nothing else.
        loop.perform { c -> (c as? CoconutCore)?.pressSwitch(switch) }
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

    /** Pear: Top large or Side by side in landscape, remembered for every DS game. */
    fun chooseLandscapeScreens(a: ScreenArrangement) {
        landscapeScreens = a
        prefs?.landscapeScreens = a
    }

    /** Pear: shuts or opens the lid (CORE-ABI v1.2 `set_lid`). */
    fun setLid(closed: Boolean) {
        lidClosed = closed
        loop.perform { c -> (c as? PearCore)?.setLid(closed) }
    }

    /**
     * The stylus on the touch screen, in its own pixels; null lifts it. Call per change: the core
     * holds the last position (CORE-ABI v1.2 `set_touch`).
     */
    fun setStylus(point: Pair<Int, Int>?) {
        loop.perform { c -> c.setTouch(point) }
    }

    /**
     * The controller's sticks (left X, left Y, right X, right Y; Y positive down) on port 0: Fig's
     * analog pad, Coconut's paddle knob (left X, paddle mode only), Kumquat's nub (left X, Y).
     */
    fun setAxes(axes: ShortArray) {
        loop.perform { c ->
            when (c) {
                is FigCore -> c.setAxes(0, axes)
                is CoconutCore -> c.setAxes(0, axes)
                is KumquatCore -> c.setAxes(0, axes)
                is StarfruitCore -> c.setAxes(0, axes)
                else -> Unit
            }
        }
    }

    /**
     * Kumquat's on-screen nub (UI-SPEC 20), Starfruit's stick (21): -1..1 on each axis (y down),
     * null for released (back to the centre). The left stick of `set_axes`; the right one stays
     * at rest.
     */
    fun setStick(position: net.ethanaldrich.fruitbasket.layout.Pt?) {
        val x = net.ethanaldrich.fruitbasket.play.OverlayLayout.axisValue(position?.x ?: 0f)
        val y = net.ethanaldrich.fruitbasket.play.OverlayLayout.axisValue(position?.y ?: 0f)
        setAxes(shortArrayOf(x, y, 0, 0))
    }

    /**
     * Fig: swaps to disc `index` (Pause › Swap disc…). The core holds the lid open for 60
     * emulated frames, so the new disc is read after Resume. The disc's own state slots follow.
     */
    fun swapDisc(index: Int) {
        if (index !in discs.indices || index == discIndex) return
        val disc = discs[index]
        loop.perform { c ->
            try {
                (c as FigCore).setDisc(disc.files)
                val s = figStates(c, index)
                main.post {
                    discIndex = index
                    prefs?.setFigDisc(game.relativePath, index)
                    states = s
                    slots = s.allInfo()
                    notice = "${disc.label} inserted"
                }
            } catch (e: Exception) {
                Log.e(TAG, "swapping to ${disc.label}: $e")
                main.post { notice = "${disc.label} couldn't be read" }
            }
        }
    }

    /** Mulberry: 8:7 or 4:3 TV, saved as the Settings default too (as on iOS). Kiwi: its own key. */
    fun chooseAspect(a: PixelAspect) {
        aspect = a
        when (fruit) {
            Fruit.KIWI -> prefs?.pceAspect = a
            Fruit.CHERRY -> prefs?.smsAspect = a
            else -> prefs?.aspect = a
        }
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
                rumbleOutput?.set(false)
                audio.pause()
                flushSave(onlyIfDirty = true)
                clock.pause()
                flushPlayTime()
            } else {
                audio.resume()
                clock.resume()
                rumbleOutput?.set(motorOn)
            }
        }

    fun reportScale(s: Int) {
        scale = s
    }

    /** Adds the play time since the last flush to the library index. */
    private fun flushPlayTime() {
        val elapsed = clock.elapsedMs()
        index?.addPlayTime((elapsed - recordedMs) / 1000.0, game)
        recordedMs = elapsed
    }

    /**
     * The first time a game is played, a title frame ~6 s in becomes its cover (UI-SPEC 3.1).
     * Skipped if it's paused at that moment.
     */
    private fun scheduleCoverCapture() {
        val index = index ?: return
        if (index.hasCover(romSha1)) return
        val sha1 = romSha1
        main.postDelayed({
            if (paused) return@postDelayed
            loop.perform { c ->
                val (w, h) = c.frameSize
                // Hi-res / interlaced SNES frames are stored at their base shape.
                val logical = c.display.logicalSize(w, h)
                val pixels = copyFrame(c)
                worker.execute {
                    val bmp = Thumbnail.bitmap(pixels, w, h, logical) ?: return@execute
                    val png = Thumbnail.png(bmp)
                    main.post { index.saveCover(png, sha1) }
                }
            }
        }, COVER_DELAY_MS)
    }

    /** Loop thread: the current frame, copied (the core's buffer is reused every frame). */
    private fun copyFrame(c: FruitCore): ByteBuffer {
        val src = c.framebuffer()
        return ByteBuffer.allocate(src.remaining()).put(src).flip() as ByteBuffer
    }

    // ---- Save states ----

    /**
     * Saves the current frame's state to `slot` and shows the Saved toast. The slot's previous
     * files are kept until the toast goes away, so Undo can put them back.
     */
    fun saveState(slot: Int) {
        loop.perform { c ->
            try {
                val state = c.saveState()
                val (w, h) = c.frameSize
                val pixels = copyFrame(c)
                worker.execute {
                    val bmp = Thumbnail.bitmap(pixels, w, h)
                    try {
                        val replaced = states.write(state, bmp?.let(Thumbnail::png), slot)
                        main.post {
                            slots = states.allInfo()
                            showToast(SavedToast(slot, bmp, System.currentTimeMillis(), replaced?.savedAt))
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "writing state $slot: $e")
                        main.post { notice = "State $slot couldn't be saved" }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "saving state $slot: $e")
                main.post { notice = "State $slot couldn't be saved" }
            }
        }
    }

    /** Replaces the toast; the one it replaces keeps its new state (drops the Undo copy). */
    private fun showToast(toast: SavedToast?) {
        savedToast?.let { old -> if (old.id != toast?.id) states.commit(old.slot) }
        savedToast = toast
    }

    /** The toast went away on its own: keep the new state. */
    fun dismissSavedToast() = showToast(null)

    /** The Saved toast's Undo: restore what the slot held before. */
    fun undoLastSave() {
        val toast = savedToast ?: return
        states.undo(toast.slot)
        savedToast = null
        slots = states.allInfo()
    }

    /**
     * Loads `slot`, then runs one frame so the picture (and a paused screen) shows the loaded
     * state rather than the frame before it (CORE-ABI: the framebuffer updates on run_frame).
     */
    fun loadState(slot: Int) {
        val data = try {
            states.read(slot)
        } catch (e: Exception) {
            notice = "State $slot couldn't be read"
            return
        }
        loop.perform { c ->
            try {
                c.loadState(data)
                if (fruit == Fruit.CHERRY) backupArmed = true
                loop.clearRewindOnLoopThread() // the ring's past belongs to the old timeline
                c.setInput(0, InputMask.NONE)
                c.runFrame()
                loop.republish()
            } catch (e: Exception) {
                Log.e(TAG, "loading state $slot: $e")
                main.post { notice = "State $slot couldn't be loaded" }
            }
        }
    }

    fun deleteState(slot: Int) {
        if (savedToast?.slot == slot) showToast(null)
        states.delete(slot)
        slots = states.allInfo()
    }

    fun slotInfo(slot: Int): SlotInfo? = slots.getOrNull(slot - 1)

    // ---- Suspend and stop ----

    /**
     * Quit and backgrounding (UI-SPEC 6): write the `.sav` unconditionally and `auto.state`
     * together, synchronously on the loop thread (even if the frame callbacks have stopped).
     * Writing the `.sav` even when it isn't dirty means a state that later fails to load never
     * costs the battery save.
     */
    fun suspend() {
        val ok = loop.performSync { c ->
            backUpMemstick(c, now = true)
            writeSave(c)
            writeControllerPak(c)
            try {
                states.writeAuto(c.saveState())
            } catch (e: Exception) {
                Log.e(TAG, "writing auto.state: $e")
            }
        }
        if (!ok) Log.e(TAG, "suspend: the loop thread didn't answer in time")
        flushPlayTime()
    }

    /** Writes the `.sav` and `auto.state`, then stops the loop and audio and releases the core. */
    fun stop() {
        rumbleOutput = null // stops the motor
        main.removeCallbacks(saveTick)
        main.removeCallbacksAndMessages(null)
        showToast(null) // keeps the new state; drops the Undo copy
        clock.pause()
        suspend()
        loop.stop()
        audio.stop()
        worker.shutdown()
        core.close()
    }

    /** Reads SRAM on the loop thread and writes the `.sav` from there. */
    private fun flushSave(onlyIfDirty: Boolean) = loop.perform { c ->
        backUpMemstick(c)
        if (!onlyIfDirty || (c as? StarfruitCore)?.cardDirty(0) == true) writeControllerPak(c)
        if (c.sramSize <= 0) return@perform
        if (saveKept) noteBatterySave()
        if (!onlyIfDirty || c.sramDirty) writeSave(c)
    }

    /**
     * Loop thread, Kumquat: once the game's stick writes have changed and then stayed put for a
     * tick (a second: the game finished saving), each save folder that changed is copied to
     * `ms0-backup` (UI-SPEC 20). Between frames, when the core leaves the stick alone.
     */
    private fun backUpMemstick(c: FruitCore, now: Boolean = false) {
        val stick = memstick ?: return
        val writes = (c as? KumquatCore)?.memstickWrites ?: return
        if (writes != stickWritesSeen && !now) {
            stickWritesSeen = writes
            return
        }
        if (writes == stickWritesBackedUp) return
        stickWritesBackedUp = writes
        try {
            stick.backUpChangedSaves()
        } catch (e: Exception) {
            Log.e(TAG, "backing up the memory stick: $e")
        }
    }

    /** Loop thread: a DS save chip is sized when the game first uses it; the Pause line follows. */
    private fun noteBatterySave() {
        if (!hasBatterySave) main.post { hasBatterySave = true }
    }

    /** Loop thread. Exact bytes, atomically. Re-reads `sram_size` every time (v1.2 rule a). */
    private fun writeSave(c: FruitCore) {
        if (c.sramSize <= 0) return
        // Cherry: no .sav until the game first writes its cart RAM.
        if (!saveKept && !c.sramDirty) return
        saveKept = true
        noteBatterySave()
        if (backupArmed) {
            backupArmed = false
            try {
                if (saveGame.saveFile.isFile) saveGame.saveFile.copyTo(saveGame.saveBackup, overwrite = true)
            } catch (e: Exception) {
                Log.e(TAG, "keeping ${saveGame.saveBackup.name}: $e")
            }
        }
        try {
            val dirty = c.sramDirty
            store.writeSave(c.readSram(), saveGame)
            if (dirty && fruit == Fruit.STARFRUIT) main.post { lastWritten = "sav" }
        } catch (e: Exception) {
            Log.e(TAG, "writing ${saveGame.saveFile.name}: $e")
        }
    }

    /**
     * Loop thread, Starfruit: the Controller Pak's 32 KiB to `<game_id>.mpk`, plugged in or not
     * (UI-SPEC 21). Written once the game has written it or a file already exists.
     */
    private fun writeControllerPak(c: FruitCore) {
        val sf = c as? StarfruitCore ?: return
        val dirty = sf.cardDirty(0)
        if (!dirty && !saveGame.controllerPakFile.isFile) return
        try {
            store.writeControllerPak(sf.cardRead(0), saveGame)
            if (dirty) main.post { lastWritten = "mpk" }
        } catch (e: Exception) {
            Log.e(TAG, "writing ${saveGame.controllerPakFile.name}: $e")
        }
    }
}
