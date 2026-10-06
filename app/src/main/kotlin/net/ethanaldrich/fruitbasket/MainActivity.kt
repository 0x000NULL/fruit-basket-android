package net.ethanaldrich.fruitbasket

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import net.ethanaldrich.fruitbasket.core.CoreException
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.core.NativeBuild
import net.ethanaldrich.fruitbasket.emulation.PlaySession
import net.ethanaldrich.fruitbasket.play.ControllerInput
import net.ethanaldrich.fruitbasket.play.PlayScreen
import net.ethanaldrich.fruitbasket.storage.Prefs
import net.ethanaldrich.fruitbasket.theme.Border
import net.ethanaldrich.fruitbasket.theme.Control
import net.ethanaldrich.fruitbasket.theme.FruitBasketTheme
import net.ethanaldrich.fruitbasket.theme.Ink
import net.ethanaldrich.fruitbasket.theme.Spacing
import net.ethanaldrich.fruitbasket.theme.TypeScale
import net.ethanaldrich.fruitbasket.theme.cased
import net.ethanaldrich.fruitbasket.theme.style
import java.io.File

/**
 * The one activity. Until A4's Basket and Library, it shows the built-in cores and an "Open a
 * game" picker; a picked ROM is copied into app storage (`files/<Fruit>/games/`, the iOS layout)
 * and played. Rotation is handled in place (manifest `configChanges`), so a session survives it.
 *
 * Debug builds also take `--es fb.rom <path>` (`adb shell am start ... --es fb.rom
 * /data/local/tmp/x.gba`) to boot straight into a game, like iOS LaunchArguments.
 */
class MainActivity : ComponentActivity() {
    private var session by mutableStateOf<PlaySession?>(null)
    private var message by mutableStateOf<String?>(null)
    private lateinit var controller: ControllerInput
    private val prefs by lazy { Prefs(this) }

    /** Settings › "Hide touch controls when a controller connects" (iOS default: on). */
    private val hideControlsWithController: Boolean
        get() = prefs.hideControlsWithController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        controller = ControllerInput(this).apply {
            // Pad input is OR'd with touch; while Pause is open the session doesn't forward it.
            onMask = { mask -> session?.setPad(mask) }
            // Menu toggles Pause, on press only, and doesn't count as activity.
            onMenu = { session?.let { it.pauseShown = !it.pauseShown } }
            // After a tap brought the overlay back, the next pad input hides it again.
            onActivity = {
                session?.let { if (hideControlsWithController && !it.controlsHidden) it.controlsHidden = true }
            }
            onConnection = { name -> session?.let { applyController(it, name) } }
            start()
        }
        interceptPadEvents()
        // Copied in like an import, so the save lands in app storage, never beside the source.
        if (BuildConfig.DEBUG) intent.getStringExtra("fb.rom")?.let { import(Uri.fromFile(File(it))) }
        setContent {
            FruitBasketTheme {
                val s = session
                if (s != null) {
                    BackHandler { s.pauseShown = !s.pauseShown }
                    PlayScreen(s, quit = ::quit, controlOpacity = prefs.controlOpacity, controlHaptics = prefs.controlHaptics)
                } else {
                    Basket(message, onPicked = ::import)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The system shows the bars again after Home or the app switcher.
        if (session != null) immersive(true)
    }

    override fun onPause() {
        super.onPause()
        // UI-SPEC 6: show Pause and write the save when the app leaves the foreground.
        session?.let {
            it.pauseShown = true
            it.paused = true
            it.suspend()
        }
    }

    override fun onDestroy() {
        controller.stop()
        if (isFinishing) quit()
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
            if (hideControlsWithController) {
                s.controlsHidden = true
                s.notice = "$name connected · touch controls hidden"
            }
        } else {
            s.controlsHidden = false
            s.setPad(InputMask.NONE)
        }
    }

    private fun import(uri: Uri) {
        val name = displayName(uri) ?: "game"
        val fruit = Fruit.forExtension(name.substringAfterLast('.', ""))
        if (fruit == null) {
            message = "$name isn't a game Fruit Basket plays"
            return
        }
        val dir = File(filesDir, "${fruit.title}/games").apply { mkdirs() }
        val dest = File(dir, name)
        try {
            contentResolver.openInputStream(uri)!!.use { input -> dest.outputStream().use { input.copyTo(it) } }
        } catch (e: Exception) {
            message = "Couldn't read $name: ${e.message}"
            return
        }
        play(dest)
    }

    private fun play(rom: File) {
        val fruit = Fruit.forExtension(rom.extension)
        if (fruit == null) {
            message = "${rom.name} isn't a game Fruit Basket plays"
            return
        }
        val save = File(rom.parentFile, "${rom.nameWithoutExtension}.${fruit.saveExtension}")
        val s = try {
            PlaySession(fruit, rom.nameWithoutExtension, rom.readBytes(), save, prefs, "${fruit.title}/games/${rom.name}")
        } catch (e: CoreException) {
            message = "${fruit.title} couldn't start ${rom.name} (${e.error.name.lowercase()})"
            return
        } catch (e: Exception) {
            Log.e("FruitBasket", "play ${rom.path}", e)
            message = "Couldn't open ${rom.name}: ${e.message}"
            return
        }
        message = null
        controller.connectedName?.let { applyController(s, it) }
        s.start()
        session = s
        immersive(true)
    }

    private fun quit() {
        session?.stop()
        session = null
        immersive(false)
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

    private fun displayName(uri: Uri): String? =
        if (uri.scheme == "file") uri.lastPathSegment else contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
}

/** A0/A2 stand-in for the Basket: the four built-in cores and an "Open a game" button. */
@Composable
private fun Basket(message: String?, onPicked: (Uri) -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPicked(uri)
    }
    Box(Modifier.fillMaxSize().background(Ink.bg)) {
        Column(
            Modifier.safeDrawingPadding().padding(Spacing.s24.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.s16.dp),
        ) {
            Text(TypeScale.titleXl.cased("Fruit Basket"), style = TypeScale.titleXl.style(), color = Ink.ink)
            Text("CORE-ABI v${NativeBuild.abiVersion()}", style = TypeScale.dataS.style(), color = Ink.muted)
            for (fruit in Fruit.entries) {
                Column {
                    Text(
                        TypeScale.nameM.cased("${fruit.title} · ${fruit.consoles}"),
                        style = TypeScale.nameM.style(),
                        color = Ink.ink,
                    )
                    Text("built in · core ${fruit.coreVersion}", style = TypeScale.dataS.style(), color = Ink.muted)
                }
            }
            Box(
                Modifier
                    .height(Control.c44.dp)
                    .background(Ink.ink)
                    .border(Border.control.dp, Ink.ink)
                    .clickable { picker.launch(arrayOf("*/*")) }
                    .padding(horizontal = Spacing.s16.dp)
                    .testTag("basket.open"),
                contentAlignment = Alignment.Center,
            ) {
                Text(TypeScale.buttonM.cased("Open a game"), style = TypeScale.buttonM.style(), color = Ink.bg)
            }
            message?.let { Text(it, style = TypeScale.body.style(), color = Ink.seed) }
        }
    }
}
