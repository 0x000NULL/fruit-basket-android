package net.ethanaldrich.fruitbasket

import android.content.Context
import android.content.Intent
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.emulation.PlaySession
import net.ethanaldrich.fruitbasket.storage.StateStore
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * UI-SPEC 6 through the real activity: leaving the foreground pauses the game and writes
 * auto.state (and the .sav), and a fresh launcher continues from it.
 */
@RunWith(AndroidJUnit4::class)
class LifecycleTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target: Context = instrumentation.targetContext
    private lateinit var rom: File
    private lateinit var autoState: File

    @Before
    fun setUp() {
        target.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        target.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        val bytes = instrumentation.context.assets.open("test-roms/gba/hello.gba").use { it.readBytes() }
        rom = File(target.cacheDir, "hello.gba").apply { writeBytes(bytes) }
        val sha1 = StateStore.sha1Hex(bytes)
        autoState = File(StateStore.folder(target.filesDir, Fruit.STRAWBERRY, sha1), "auto.state")
    }

    @After
    fun tearDown() {
        rom.delete()
        target.filesDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun launchInto(path: String?): ActivityScenario<MainActivity> {
        val intent = Intent(target, MainActivity::class.java)
        if (path != null) intent.putExtra("fb.rom", path)
        return ActivityScenario.launch(intent)
    }

    /** A destroyed activity takes its session with it, even when the process lives on. */
    @Test
    fun destroyingTheActivityStopsTheSession() {
        val scenario = launchInto(rom.path)
        Thread.sleep(1000)
        var session: PlaySession? = null
        scenario.onActivity { session = it.playingForTest }
        assertTrue(session != null && !session!!.core.isClosed)
        scenario.moveToState(Lifecycle.State.DESTROYED)
        assertTrue("the core is released", session!!.core.isClosed)
        assertTrue("auto.state was written first", autoState.isFile)
    }

    @Test
    fun backgroundingSuspendsAndAColdStartContinues() {
        launchInto(rom.path).use { scenario ->
            Thread.sleep(1500)
            assertFalse("nothing written while playing", autoState.isFile)
            scenario.moveToState(Lifecycle.State.CREATED) // Home: onPause + onStop
            assertTrue("auto.state written on backgrounding", autoState.isFile)
            scenario.onActivity { activity ->
                val session = activity.playingForTest
                assertTrue("Pause shows when the app comes back", session?.pauseShown == true)
                assertTrue(session?.paused == true)
            }
        }
        // A fresh activity, whose launcher reads everything back from disk (as after the process
        // was killed in the background): Continue boots the game from auto.state.
        launchInto(null).use { scenario ->
            scenario.onActivity { activity ->
                val launcher = activity.launcherForTest
                val game = launcher.games.single()
                val session = launcher.play(game)!!
                assertTrue("continued from auto.state", session.resumed)
                launcher.quit()
            }
        }
    }
}
