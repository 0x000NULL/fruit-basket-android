package net.ethanaldrich.fruitbasket.play

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.ethanaldrich.fruitbasket.emulation.PlaySession
import net.ethanaldrich.fruitbasket.emulation.TestGames
import net.ethanaldrich.fruitbasket.theme.FruitBasketTheme
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The whole PlayScreen over a live session: the portrait top bar sits above the touch overlay
 * (whose Canvas covers the screen), Pause opens and resumes, and Save state shows the toast.
 */
@RunWith(AndroidJUnit4::class)
class PlayScreenTest {
    @get:Rule val rule = createComposeRule()

    private val games = TestGames("playscreen")
    private lateinit var session: PlaySession
    private var quit = false

    private var landscape by mutableStateOf(false)

    private fun start(path: String = "gba/hello.gba") {
        session = games.session(path)
        session.start()
        rule.setContent {
            FruitBasketTheme {
                // A landscape-shaped box stands in for turning the phone.
                Box(if (landscape) Modifier.size(852.dp, 393.dp) else Modifier.fillMaxSize()) {
                    PlayScreen(session, quit = { quit = true })
                }
            }
        }
    }

    @Test
    fun holdingRewindRewindsAndSaysSo() {
        start("nes/AccuracyCoin.nes")
        Thread.sleep(1500) // something in the ring
        rule.onNodeWithTag("play.rewind").performTouchInput { down(center) }
        rule.waitForIdle()
        rule.runOnIdle {
            assertTrue("rewinding while held", session.rewinding)
            assertTrue(session.notice.orEmpty().startsWith("rewind · "))
        }
        assertTrue("the notice is on screen", exists("toast.notice"))
        rule.onNodeWithTag("play.rewind").performTouchInput { up() }
        rule.runOnIdle { assertFalse(session.rewinding) }
    }

    @After
    fun tearDown() {
        rule.runOnIdle { session.stop() }
        games.cleanUp()
    }

    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun topBarButtonsWorkOverTheOverlay() {
        start()
        rule.onNodeWithTag("play.fastForward").performClick()
        rule.runOnIdle { assertTrue(session.fastForward) }
        rule.onNodeWithTag("play.pause").performClick()
        rule.runOnIdle { assertTrue(session.pauseShown) }
        rule.onNodeWithTag("pause.resume", useUnmergedTree = true).performClick()
        rule.runOnIdle { assertFalse(session.pauseShown) }
    }

    @Test
    fun landscapeOverlayPauseOpensThePanel() {
        landscape = true
        start()
        rule.onNodeWithTag("overlay.pause", useUnmergedTree = true).performClick()
        rule.runOnIdle { assertTrue(session.pauseShown) }
        rule.waitUntil(3000) { exists("pause.quit") }
    }

    @Test
    fun saveStateShowsTheToastAndQuitQuits() {
        start()
        rule.onNodeWithTag("play.pause").performClick()
        rule.onNodeWithTag("pause.save", useUnmergedTree = true).performClick()
        rule.waitUntil(5000) { exists("toast.saved") }
        rule.runOnIdle { assertFalse(session.pauseShown) }
        rule.onNodeWithTag("play.pause").performClick()
        rule.onNodeWithTag("pause.quit", useUnmergedTree = true).performClick()
        rule.runOnIdle { assertTrue(quit) }
    }
}
