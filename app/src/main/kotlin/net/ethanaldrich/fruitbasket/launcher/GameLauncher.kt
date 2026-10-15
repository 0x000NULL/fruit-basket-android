package net.ethanaldrich.fruitbasket.launcher

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.ethanaldrich.fruitbasket.core.CoreError
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.CoreException
import net.ethanaldrich.fruitbasket.core.DurianCore
import net.ethanaldrich.fruitbasket.core.DurianSetInfo
import net.ethanaldrich.fruitbasket.core.KumquatProbe
import net.ethanaldrich.fruitbasket.emulation.PlaySession
import net.ethanaldrich.fruitbasket.library.LibraryIndex
import net.ethanaldrich.fruitbasket.library.LibraryRecord
import net.ethanaldrich.fruitbasket.storage.Game
import net.ethanaldrich.fruitbasket.storage.GameStore
import net.ethanaldrich.fruitbasket.storage.PickedFile
import net.ethanaldrich.fruitbasket.storage.Prefs
import net.ethanaldrich.fruitbasket.storage.StateStore
import net.ethanaldrich.fruitbasket.update.Updater
import java.io.File

/**
 * The launcher's model (iOS `GameLauncher` plus the environment objects): the games, their
 * history, the settings, and the game being played. Main thread; Compose reads its state.
 */
class GameLauncher(
    val store: GameStore,
    val index: LibraryIndex,
    val prefs: Prefs,
    updater: Updater? = null,
) {
    /**
     * In-app updates (Basket card, Settings › About); null in tests that don't need them. The
     * screenshot tour swaps in one pointed at its local server.
     */
    var updater by mutableStateOf(updater)

    /** The games, refreshed after every scan, import and remove. */
    var games by mutableStateOf(store.games)
        private set

    /** Bumped when the library index changes (play time, last played, covers). */
    var indexVersion by mutableIntStateOf(0)
        private set

    var playing by mutableStateOf<PlaySession?>(null)
        private set

    /** "Can't open this game" message. */
    var failure by mutableStateOf<String?>(null)

    /** The import result toast ("Added 2 games."). */
    var importMessage by mutableStateOf<String?>(null)

    init {
        index.onChange = { indexVersion++ }
    }

    /** Picks up files changed outside the app (UI-SPEC 6: a rescan when the app becomes active). */
    fun rescan() {
        store.rescan()
        games = store.games
        indexDurianSets()
    }

    /** Durian zips by file: the set each holds and the parent it needs (central directories only). */
    private val durianSets = mutableMapOf<String, Pair<Long, DurianSetInfo>>()

    /** Indexes each Durian zip once (again only when it changes), UI-SPEC 18. */
    private fun indexDurianSets() {
        val zips = games.filter { it.fruit == Fruit.DURIAN && it.extension.equals("zip", true) }
        durianSets.keys.retainAll(zips.map { it.file.path }.toSet())
        for (z in zips) {
            val stamp = z.file.lastModified() xor z.file.length()
            if (durianSets[z.file.path]?.first == stamp) continue
            val info = try {
                DurianCore.index(z.file)
            } catch (e: Throwable) {
                Log.e("FruitBasket", "indexing ${z.file.name}: $e")
                DurianSetInfo("", "")
            }
            durianSets[z.file.path] = stamp to info
        }
    }

    /** A Durian clone whose parent set isn't in Durian/games: the parent's zip name, else null. */
    fun durianMissingParent(game: Game): String? {
        if (game.fruit != Fruit.DURIAN) return null
        val parent = durianSets[game.file.path]?.second?.parentSet?.takeIf { it.isNotEmpty() } ?: return null
        return if (durianSets.values.any { it.second.setName == parent }) null else "$parent.zip"
    }

    /** Kumquat: the game's id, title and whether it's encrypted (probed once, remembered). */
    fun kumquatInfo(game: Game): KumquatProbe? =
        if (game.fruit != Fruit.KUMQUAT) null else runCatching { store.kumquatInfo(game) }.getOrNull()

    /** The game as its save file is named: Durian's by the game_id from its first boot. */
    fun saveGame(game: Game): Game =
        when (game.fruit) {
            Fruit.DURIAN -> game.copy(saveKey = prefs.durianGameId(game.relativePath))
            Fruit.STARFRUIT -> store.starfruitSaveGame(game)
            else -> game
        }

    /** The game's history; reading it makes a composable follow index changes. */
    fun record(game: Game): LibraryRecord {
        indexVersion
        return index.record(game)
    }

    fun cover(game: Game): File? {
        indexVersion
        return index.cover(game)
    }

    /**
     * The game's save states, once it has been played (its key is known): for a Fig disc game,
     * the states of the disc it's on.
     */
    fun states(game: Game): StateStore? = stateKey(game)?.let { StateStore(store.root, game.fruit, it) }

    private fun stateKey(game: Game): String? =
        if (game.fruit == Fruit.KUMQUAT) {
            // The probe's game_id, known before the first play (UI-SPEC 20).
            kumquatInfo(game)?.gameId ?: record(game).sha1
        } else if (game.fruit == Fruit.STARFRUIT) {
            // The header's game_id, known before the first play (UI-SPEC 21).
            runCatching { store.starfruitId(game) }.getOrNull() ?: record(game).sha1
        } else if (game.fruit == Fruit.FIG && game.isFolder) {
            prefs.figDiscId(game.relativePath, prefs.figDisc(game.relativePath)) ?: record(game).sha1
        } else {
            record(game).sha1
        }

    /**
     * Continue/Play: resumes from auto.state when there is one (PlaySession.boot), optionally
     * then loading a state slot (Game sheet › Saves). Returns the started session, or null with
     * [failure] set.
     */
    fun play(game: Game, loadSlot: Int? = null): PlaySession? {
        playing?.let { return it }
        durianMissingParent(game)?.let {
            failure = "Needs $it in Durian/games"
            return null
        }
        if (kumquatInfo(game)?.encrypted == true) {
            failure = "${game.title} is encrypted. Kumquat plays decrypted games only."
            return null
        }
        val session = try {
            PlaySession(game, store, prefs, index)
        } catch (e: CoreException) {
            failure = if (e.error == CoreError.ROM) {
                "${game.title} isn't a ${game.fruit.system} game ${game.fruit.title} can run."
            } else {
                "${game.fruit.title} stopped: ${e.error.name.lowercase()}."
            }
            return null
        } catch (e: Exception) {
            Log.e("FruitBasket", "play ${game.file.path}", e)
            failure = e.message ?: e.toString()
            return null
        }
        session.start()
        loadSlot?.let(session::loadState)
        playing = session
        return session
    }

    fun quit() {
        playing?.stop()
        playing = null
        rescan()
    }

    /** Remove… (UI-SPEC 3.2): the ROM, and optionally its battery save and save states. */
    fun remove(game: Game, alsoSaves: Boolean) {
        // Every disc of a Fig game has its own states.
        val keys = listOfNotNull(index.record(game).sha1) +
            if (game.fruit == Fruit.FIG && game.isFolder) (0 until 16).mapNotNull { prefs.figDiscId(game.relativePath, it) } else emptyList()
        store.remove(saveGame(game), alsoSaves, keys.distinct().map { StateStore.folder(store.root, game.fruit, it) })
        index.remove(game)
        rescan()
    }

    /** Copies picked files in by extension (UI-SPEC 6) and sets the result toast. */
    fun import(files: List<PickedFile>) {
        val outcome = store.importFiles(files)
        rescan()
        val n = outcome.imported.size
        val s = outcome.skipped.size
        val added = when {
            n == 0 -> "No games in what you picked."
            s == 0 -> if (n == 1) "Added ${outcome.imported[0]}." else "Added $n games."
            else -> "Added $n, skipped $s that weren't games."
        }
        // Kumquat: an encrypted game is kept but can't be played (UI-SPEC 20).
        importMessage = (listOf(added) + outcome.notes.map { "$it." }).joinToString(" ")
    }
}
