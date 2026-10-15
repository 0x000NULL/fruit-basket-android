package net.ethanaldrich.fruitbasket

import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.annotation.VisibleForTesting
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import net.ethanaldrich.fruitbasket.emulation.RumbleOutput
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.core.KumquatCore
import net.ethanaldrich.fruitbasket.emulation.PlaySession
import net.ethanaldrich.fruitbasket.launcher.GameLauncher
import net.ethanaldrich.fruitbasket.launcher.LauncherUi
import net.ethanaldrich.fruitbasket.launcher.RootScreen
import net.ethanaldrich.fruitbasket.library.LibraryIndex
import net.ethanaldrich.fruitbasket.play.ControllerInput
import net.ethanaldrich.fruitbasket.play.PlayScreen
import net.ethanaldrich.fruitbasket.storage.GameStore
import net.ethanaldrich.fruitbasket.storage.PickedFile
import net.ethanaldrich.fruitbasket.storage.Prefs
import net.ethanaldrich.fruitbasket.theme.FruitBasketTheme
import net.ethanaldrich.fruitbasket.theme.LocalNight
import net.ethanaldrich.fruitbasket.update.UpdateConfig
import net.ethanaldrich.fruitbasket.update.Updater
import java.io.File

/**
 * The one activity: the launcher (Library · Basket · Settings), and Play over it while a game
 * runs. Games live in app storage (`files/<Fruit>/games/`, the iOS Documents layout). Rotation is
 * handled in place (manifest `configChanges`), so a session survives it.
 *
 * Debug builds also take `--es fb.rom <path>` (`adb shell am start ... --es fb.rom
 * /data/local/tmp/x.gba`) to import a game and boot straight into it, like iOS LaunchArguments,
 * and `--es fb.import <dir>` to import every file in a folder. `--es fb.updateUrl <url>` and
 * `--es fb.updateKey <base64>` point the update check at another manifest and key (kept until
 * set to ""); release builds ignore both.
 */
class MainActivity : ComponentActivity() {
    private lateinit var controller: ControllerInput
    private lateinit var launcher: GameLauncher
    private val ui = LauncherUi()

    private val session: PlaySession? get() = launcher.playing

    @VisibleForTesting
    internal val launcherForTest: GameLauncher get() = launcher

    @VisibleForTesting
    internal val playingForTest: PlaySession? get() = launcher.playing

    /** The Files importer (UI-SPEC 6): any number of files; non-games are skipped by extension. */
    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) launcher.import(uris.map(::picked))
    }

    /** Fig: a disc game's folder, copied whole with its subfolders (UI-SPEC §14). */
    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) launcher.import(pickedTree(tree))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Prefs(this)
        if (BuildConfig.DEBUG && savedInstanceState == null) {
            intent.getStringExtra("fb.updateUrl")?.let { prefs.debugUpdateUrl = it.ifEmpty { null } }
            intent.getStringExtra("fb.updateKey")?.let { prefs.debugUpdateKey = it.ifEmpty { null } }
        }
        val updater = Updater(
            this,
            prefs,
            UpdateConfig.forBuild(BuildConfig.DEBUG, prefs.debugUpdateUrl, prefs.debugUpdateKey),
            installedVersionCode = BuildConfig.VERSION_CODE.toLong(),
        )
        // Android's install confirmation and Install unknown apps open over this activity.
        updater.startActivity = { startActivity(it) }
        launcher = GameLauncher(GameStore(filesDir, KumquatCore::probe), LibraryIndex(File(filesDir, "Library")), prefs, updater)
        ui.requestImport = { picker.launch(arrayOf("*/*")) }
        ui.requestFolderImport = { folderPicker.launch(null) }
        controller = ControllerInput(this).apply {
            // Pad input is OR'd with touch; while Pause is open the session doesn't forward it.
            onMask = { mask -> session?.setPad(mask) }
            onAxes = { axes -> session?.setAxes(axes) }
            // Menu toggles Pause, on press only, and doesn't count as activity.
            onMenu = { session?.let { it.pauseShown = !it.pauseShown } }
            // After a tap brought the overlay back, the next pad input hides it again.
            onActivity = {
                session?.let { if (launcher.prefs.hideControlsWithController && !it.controlsHidden) it.controlsHidden = true }
            }
            onConnection = { name -> session?.let { applyController(it, name) } }
            start()
        }
        interceptPadEvents()
        if (BuildConfig.DEBUG && savedInstanceState == null) {
            intent.getStringExtra("fb.import")?.let { dir ->
                val files = File(dir).listFiles()?.filter { it.isFile }.orEmpty()
                launcher.import(files.map { f -> PickedFile(f.name, size = f.length()) { f.inputStream() } })
            }
            intent.getStringExtra("fb.rom")?.let { path ->
                val file = File(path)
                launcher.import(listOf(PickedFile(file.name, size = file.length()) { file.inputStream() }))
                launcher.games.firstOrNull { it.title == file.nameWithoutExtension }?.let(launcher::play)
            }
        }
        // At most once a day, on launch, and never into a game (a debug fb.rom boots straight in).
        if (savedInstanceState == null) updater.checkOnLaunch(playing = launcher.playing != null)
        setContent {
            FruitBasketTheme(launcher.prefs.appearance.also { launcher.prefs.version }) {
                val s = launcher.playing
                // Status and navigation bar icons follow the theme in effect, not the system's.
                val night = LocalNight.current
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !night
                        isAppearanceLightNavigationBars = !night
                    }
                }
                // Fig: the PS1 mapping, and the left stick off the d-pad while the pad is analog.
                // Fig and Coconut (paddles) take the sticks through set_axes. Kumquat: the left stick
                // is the nub, never the d-pad, and the triggers are L/R (UI-SPEC 20). Starfruit: the left
                // stick is the stick and the right one the C buttons, both set_axes (UI-SPEC 21).
                LaunchedEffect(s, s?.padAnalog) {
                    controller.ps1 = s?.fruit == Fruit.FIG
                    controller.psp = s?.fruit == Fruit.KUMQUAT
                    controller.n64 = s?.fruit == Fruit.STARFRUIT
                    controller.axes = s?.fruit in setOf(Fruit.FIG, Fruit.COCONUT, Fruit.KUMQUAT, Fruit.STARFRUIT)
                    controller.service = s?.fruit == Fruit.DURIAN
                    controller.sticksAsDpad = s?.padAnalog != true && s?.fruit != Fruit.KUMQUAT && s?.fruit != Fruit.STARFRUIT
                }
                // Starfruit's Rumble Pak: the controller's motor, else the phone's (UI-SPEC 21).
                DisposableEffect(s) {
                    s?.rumbleOutput = RumbleOutput(this@MainActivity) { launcher.prefs.controlHaptics }
                    onDispose { s?.rumbleOutput = null }
                }
                LaunchedEffect(s) {
                    immersive(s != null)
                    s?.let { controller.connectedName?.let { name -> applyController(it, name) } }
                }
                if (s != null) {
                    BackHandler { s.pauseShown = !s.pauseShown }
                    PlayScreen(s, quit = launcher::quit, prefs = launcher.prefs)
                } else {
                    RootScreen(launcher, ui)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The system shows the bars again after Home or the app switcher.
        if (session != null) immersive(true) else launcher.rescan()
        // Back from Install unknown apps: carry on with the install.
        launcher.updater?.resumed()
    }

    override fun onPause() {
        super.onPause()
        // UI-SPEC 6: show Pause, and write the .sav and auto.state when the app leaves the foreground.
        session?.let {
            it.pauseShown = true
            it.paused = true
            it.suspend()
        }
    }

    override fun onDestroy() {
        controller.stop()
        // Always, not only when finishing: if the system destroys a backgrounded activity but
        // keeps the process, the session would outlive it. onPause already wrote the .sav and
        // auto.state, so the next activity's Continue picks up where this left off.
        launcher.quit()
        super.onDestroy()
    }

    /**
     * Pad events reach the controller before any view (Compose would otherwise use the d-pad
     * keys for focus). Done by wrapping the window callback, which is public API.
     */
    private fun interceptPadEvents() {
        val original = window.callback
        window.callback = object : Window.Callback by original {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean =
                (session != null && controller.onKey(event)) || original.dispatchKeyEvent(event)

            override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
                (session != null && controller.onMotion(event)) || original.dispatchGenericMotionEvent(event)
        }
    }

    /**
     * UI-SPEC 4.6: a connected pad hides the touch controls (with a notice); on disconnect they
     * come back and nothing stays held. Nothing is shown on disconnect.
     */
    private fun applyController(s: PlaySession, name: String?) {
        if (name != null) {
            if (launcher.prefs.hideControlsWithController) {
                s.controlsHidden = true
                s.notice = "$name connected · touch controls hidden"
            }
        } else {
            s.controlsHidden = false
            s.setPad(InputMask.NONE)
        }
    }

    private fun immersive(on: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun picked(uri: Uri) =
        PickedFile(displayName(uri) ?: "game", size = size(uri)) { contentResolver.openInputStream(uri)!! }

    /** The picked document's size in bytes, or -1 if the provider doesn't say. */
    private fun size(uri: Uri): Long =
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1
        } ?: -1

    /** Every file under a picked folder, each with its path inside the pick ("Quest/Disc 1/Quest.cue"). */
    private fun pickedTree(tree: Uri): List<PickedFile> {
        val out = mutableListOf<PickedFile>()
        fun walk(docId: String, path: String, depth: Int) {
            if (depth > 4) return
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val cols = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            contentResolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val name = c.getString(1) ?: continue
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        walk(id, "$path/$name", depth + 1)
                    } else {
                        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                        out += PickedFile(name, "$path/$name") { contentResolver.openInputStream(uri)!! }
                    }
                }
            }
        }
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val rootName = displayName(DocumentsContract.buildDocumentUriUsingTree(tree, rootId)) ?: "Game"
        walk(rootId, rootName, 0)
        return out
    }

    private fun displayName(uri: Uri): String? =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
}
