package net.ethanaldrich.fruitbasket.tour

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.ethanaldrich.fruitbasket.BuildConfig
import net.ethanaldrich.fruitbasket.MainActivity
import net.ethanaldrich.fruitbasket.storage.Prefs
import net.ethanaldrich.fruitbasket.update.TestServer
import net.ethanaldrich.fruitbasket.update.ThrowawayKey
import net.ethanaldrich.fruitbasket.update.UpdateConfig
import net.ethanaldrich.fruitbasket.update.UpdateState
import net.ethanaldrich.fruitbasket.update.Updater
import net.ethanaldrich.fruitbasket.update.appApk
import net.ethanaldrich.fruitbasket.update.manifestJson
import net.ethanaldrich.fruitbasket.update.sha256
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Marks the screenshot tour, which `connectedDebugAndroidTest` skips (run it with scripts/screenshot-tour.sh). */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.CLASS)
annotation class Tour

/**
 * Walks the launcher and play flows and saves a screenshot at each step, named like the iOS
 * `ScreenshotTour` so the two sets sort side by side. The PNGs land in the app's external files
 * (`Android/data/net.ethanaldrich.fruitbasket/files/tour/`); scripts/screenshot-tour.sh pulls them.
 *
 * Each test starts from a clean app: no games, saves or settings, then (except First run) the
 * six free test ROMs copied into `files/<Fruit>/games/`, like iOS `-fb-reset -fb-seed-test-roms`.
 * The app's own update check never reaches the live site: every launch points it at [site], a
 * local list signed with a throwaway key that names this build (up to date), so a site deploy
 * can't change a shot or fail the tour.
 */
@Tour
@RunWith(AndroidJUnit4::class)
class ScreenshotTour {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target: Context = instrumentation.targetContext
    private val automation: UiAutomation = instrumentation.uiAutomation
    private val outDir = File(target.getExternalFilesDir(null), "tour").apply { mkdirs() }
    private var scenario: ActivityScenario<MainActivity>? = null

    /** The stand-in for projects.ethanaldrich.net during every tour. */
    private val site = TestServer()
    private val siteKey = ThrowawayKey()

    @Before
    fun serveSite() {
        // An hour old, so updateTour's own lists (dated now) are newer than it.
        val json = manifestJson(
            BuildConfig.VERSION_CODE.toLong(), site.url("app.apk"), 1, "a".repeat(64),
            generated = generatedAt(Instant.now().minus(1, ChronoUnit.HOURS)),
            versionName = BuildConfig.VERSION_NAME,
        )
        site.serve("update.json", json)
        site.serve("update.json.minisig", siteKey.sign(json).toByteArray())
    }


    @After
    fun tearDown() {
        scenario?.close()
        site.close()
        shell("settings put system font_scale 1.0")
    }

    // ---- Tours ----

    /** First run: no games yet. */
    @Test
    fun firstRun() {
        launch(seed = false)
        waitFor("firstRun.add")
        shot("00-first-run")
        tap("firstRun.fruit.crabapple", expecting = "fruitLibrary.back")
        shot("00b-crabapple-library-empty")
    }

    @Test
    fun tour() {
        launch(seed = true)

        // Library (Paper, then Night through Settings › Appearance)
        waitFor("library.sortLink")
        setAppearance("Paper")
        shot("01a-library-paper")
        setAppearance("Night")
        shot("01b-library-night")
        setAppearance("Paper")

        tap("library.sortLink", expecting = "sort.show")
        shot("01c-sort-sheet")
        tap("sort.show", expecting = "library.sortLink")

        tapCover("hello")
        shot("01d-game-sheet")

        // Strawberry playing, portrait
        tap("game.continue", expecting = "play.pause")
        waitFor("overlay.a")
        settle(2000)
        shot("02-strawberry-portrait")

        tap("play.pause", expecting = "pause.resume")
        shot("03-pause-portrait")

        tap("pause.save", expecting = "toast.saved")
        shot("04-saved-toast")

        // Load: Pause › Load state… › slot 1
        settle(500)
        tap("play.pause", expecting = "pause.load")
        tap("pause.load", expecting = "pause.slot.1")
        shot("05a-pause-pick-state")
        node("pause.slot.1").performClick()
        waitGone("pause.resume")
        settle(1000)
        shot("05b-state-loaded")

        // Landscape both ways round (the cutout on each side)
        rotate(LANDSCAPE)
        shot("06a-strawberry-landscape-left")
        rotate(REVERSE_LANDSCAPE)
        shot("06b-strawberry-landscape-right")

        tap("overlay.pause", expecting = "pause.quit")
        shot("06c-strawberry-pause-landscape")
        quitToLibrary()
        shot("06d-library-with-continue")

        // Crabapple playing; the time also fills the rewind ring
        tapCover("AccuracyCoin")
        tap("game.continue", expecting = "play.rewind")
        settle(3000)
        shot("07-crabapple-portrait")

        // Rewind held: the shot is taken while it's held, with the "last N seconds kept" notice.
        node("play.rewind").performTouchInput { down(center) }
        settle(1500)
        shot("08-crabapple-rewind")
        node("play.rewind").performTouchInput { up() }

        rotate(LANDSCAPE)
        shot("09a-crabapple-landscape")
        tap("overlay.pause", expecting = "pause.resume")
        shot("09b-pause-landscape")
        quitToLibrary()

        // Basket, a fruit library, Settings
        tap("tab.basket", expecting = "basket.fruit.strawberry")
        shot("10a-basket")
        tap("basket.fruit.strawberry", expecting = "fruitLibrary.back")
        shot("10b-strawberry-library")
        tap("fruitLibrary.back", expecting = "basket.fruit.strawberry")

        tap("tab.settings", expecting = "settings.appearance")
        shot("11-settings")

        // Licences: the top, a scrolled middle (the scroll puts the row at the top), one opened.
        tap("settings.licences", expecting = "licences.back")
        shot("11a-licences-top")
        node("licences").performScrollToNode(hasTestTag("licences.entry.rusty_h264-decoder"))
        shot("11b-licences-middle")
        tap("licences.entry.rusty_h264-decoder", expecting = "licences.open.rusty_h264-decoder")
        shot("11c-licences-open")
    }

    /** The largest font scale: Library, Game sheet and Pause stay usable (the sheets scroll). */
    @Test
    fun largeText() {
        shell("settings put system font_scale 2.0")
        launch(seed = true)
        waitFor("library.sortLink")
        settle(800)
        shot("12a-xxxl-library")

        tapCover("hello")
        shot("12b-xxxl-game-sheet")
        node("game.openLibrary").performScrollTo()
        settle(300)
        shot("12b2-xxxl-game-sheet-scrolled")
        node("game.continue").performScrollTo()

        tap("game.continue", expecting = "play.pause")
        settle(1000)
        tap("play.pause", expecting = "pause.resume")
        shot("12c-xxxl-pause")
        node("pause.quit").performScrollTo()
        settle(300)
        shot("12d-xxxl-pause-scrolled")
    }

    /** Olive: play, the palette row, landscape, the Color game, and the fruit library's chips. */
    @Test
    fun oliveTour() {
        launch(seed = true)
        waitFor("library.sortLink")

        tapCover("dmg-acid2")
        shot("20a-olive-game-sheet")
        tap("game.continue", expecting = "play.pause")
        waitFor("overlay.a")
        settle(2000)
        shot("20b-olive-portrait")

        tap("play.pause", expecting = "pause.palette.pocket")
        shot("20c-olive-pause-palette")
        node("pause.palette.pocket").performScrollTo().performClick()
        settle(700)
        shot("20d-olive-pause-pocket")
        tap("pause.resume", expecting = "play.pause")

        rotate(LANDSCAPE)
        shot("20e-olive-landscape")
        tap("overlay.pause", expecting = "pause.quit")
        shot("20f-olive-pause-landscape")
        quitToLibrary()

        // cgb-acid2 keeps its own colours: no palette row.
        tapCover("cgb-acid2")
        tap("game.continue", expecting = "play.pause")
        settle(2000)
        shot("20g-olive-color-portrait")
        tap("play.pause", expecting = "pause.resume")
        assertTrue("no palette row for a Color game", compose.onAllNodesWithTag("pause.palette.pocket").fetchSemanticsNodes().isEmpty())
        shot("20h-olive-color-pause")
        tap("pause.quit", expecting = "tab.library")

        tap("tab.basket", expecting = "basket.fruit.olive")
        node("basket.fruit.olive").performScrollTo()
        tap("basket.fruit.olive", expecting = "fruitLibrary.back")
        shot("20i-olive-library")
    }

    /** Mulberry: Pause with Aspect and the cartridge line, 4:3 TV, landscape, the library, Settings. */
    @Test
    fun mulberryTour() {
        launch(seed = true)
        waitFor("library.sortLink")

        tapCover("hdma-2100-glitch-2ch-0a")
        shot("30a-mulberry-game-sheet")
        tap("game.continue", expecting = "play.pause")
        waitFor("overlay.x")
        waitFor("overlay.y")
        settle(2000)
        shot("30b-mulberry-portrait")

        tap("play.pause", expecting = "pause.cartridge")
        shot("30c-mulberry-pause")
        node("segment.4:3 · TV").performScrollTo().performClick()
        settle(500)
        tap("pause.resume", expecting = "play.pause")
        settle(1500)
        shot("30d-mulberry-portrait-tv")

        tap("play.pause", expecting = "pause.resume")
        node("segment.8:7").performScrollTo().performClick()
        tap("pause.resume", expecting = "play.pause")

        rotate(LANDSCAPE)
        shot("30e-mulberry-landscape")
        tap("overlay.pause", expecting = "pause.quit")
        shot("30f-mulberry-pause-landscape")
        quitToLibrary()

        tap("tab.basket", expecting = "basket.fruit.mulberry")
        node("basket.fruit.mulberry").performScrollTo()
        tap("basket.fruit.mulberry", expecting = "fruitLibrary.back")
        shot("30g-mulberry-library")
        tap("fruitLibrary.back", expecting = "tab.settings")

        tap("tab.settings", expecting = "settings.appearance")
        node("settings.aspect.tv").performScrollTo()
        settle(500)
        shot("30h-mulberry-settings-aspect")
    }

    /**
     * Pear (DS): both screens stacked in portrait with the DS overlay, a stylus tap, Pause with
     * the lid and Screens rows, the lid shut, landscape Top large and Side by side, and the fruit
     * library. The iOS testPearTour's shots.
     */
    @Test
    fun pearTour() {
        launch(seed = true)
        waitFor("library.sortLink")

        tapCover("pear-hello")
        shot("40a-pear-game-sheet")
        tap("game.continue", expecting = "play.pause")
        waitFor("overlay.x")
        waitFor("overlay.l")
        settle(2000)
        shot("40b-pear-portrait")
        // Portrait stacks the screens centred in the game region, so just below its middle is
        // the bottom (touch) screen. hello.nds doesn't draw touches; this checks the stylus path
        // doesn't upset the game.
        val region = node("play.screen").fetchSemanticsNode().boundsInRoot
        node("play.root").performTouchInput { click(Offset(region.center.x, region.center.y + 40f)) }
        settle(500)
        assertTrue("the stylus tap didn't open anything", exists("play.pause") && !exists("pause.resume"))

        tap("play.pause", expecting = "pause.screens")
        shot("40c-pear-pause")
        assertFalse("no fast-forward for DS", exists("pause.fastForward"))
        tap("pause.lid", expecting = "pause.lid")
        compose.waitUntil(5000) { lidLabel().equals("Open lid", ignoreCase = true) }
        tap("pause.resume", expecting = "play.pause")
        settle(1000)
        shot("40d-pear-lid-shut")
        tap("play.pause", expecting = "pause.lid")
        tap("pause.lid", expecting = "pause.lid")
        compose.waitUntil(5000) { lidLabel().equals("Close lid", ignoreCase = true) }
        tap("pause.resume", expecting = "play.pause")

        rotate(LANDSCAPE)
        shot("40e-pear-landscape-top-large")
        tap("overlay.pause", expecting = "pause.screens")
        node("segment.Side by side").performScrollTo().performClick()
        settle(500)
        shot("40f-pear-pause-landscape")
        tap("pause.resume", expecting = "overlay.pause")
        settle(1500)
        shot("40g-pear-landscape-side-by-side")
        tap("overlay.pause", expecting = "pause.quit")
        quitToLibrary()

        tap("tab.basket", expecting = "basket.fruit.pear")
        node("basket.fruit.pear").performScrollTo()
        tap("basket.fruit.pear", expecting = "fruitLibrary.back")
        shot("40h-pear-library")
    }

    /** A manifest's `generated`: UTC, whole seconds (`YYYY-MM-DDTHH:MM:SSZ`). */
    private fun generatedAt(t: Instant): String = t.truncatedTo(ChronoUnit.SECONDS).toString()

    /**
     * Fig (PS1): the test disc booted from its folder (cue + two tracks, through the fd
     * trampoline) in portrait with L2/R2 and the Analog key, Analog lit, Pause, landscape, the
     * fruit library with its disc game and the loose .exe. No commercial discs.
     */
    @Test
    fun figTour() {
        launch(seed = true)
        waitFor("library.sortLink")

        tapCover("fig-test-disc")
        shot("50a-fig-game-sheet")
        tap("game.continue", expecting = "play.pause")
        waitFor("overlay.l2")
        waitFor("overlay.analog")
        settle(2000)
        shot("50b-fig-portrait")
        node("overlay.analog").performClick()
        settle(800)
        shot("50c-fig-analog-on")

        tap("play.pause", expecting = "pause.resume")
        shot("50d-fig-pause")
        assertFalse("no rewind for PS1", exists("pause.rewind"))
        assertFalse("one disc: no Swap disc", exists("pause.swapDisc"))
        tap("pause.resume", expecting = "play.pause")

        rotate(LANDSCAPE)
        shot("50e-fig-landscape")
        tap("overlay.pause", expecting = "pause.quit")
        shot("50f-fig-pause-landscape")
        quitToLibrary()

        tap("tab.basket", expecting = "basket.fruit.fig")
        node("basket.fruit.fig").performScrollTo()
        tap("basket.fruit.fig", expecting = "fruitLibrary.back")
        shot("50g-fig-library")
    }

    /**
     * Coconut (2600): the joystick overlay (d-pad, Fire, Select, Reset) in portrait, Pause with
     * the Console row, B&W flipped, landscape, and the fruit library (UI-SPEC 15).
     */
    @Test
    fun coconutTour() {
        launch(seed = true)
        waitFor("library.sortLink")

        tapCover("coconut-hello")
        shot("60a-coconut-game-sheet")
        tap("game.continue", expecting = "play.pause")
        waitFor("overlay.a")
        waitFor("overlay.start")
        assertFalse("no shoulders on a 2600", exists("overlay.l"))
        settle(2000)
        shot("60b-coconut-portrait")

        tap("play.pause", expecting = "pause.console.tvType")
        assertFalse("no rewind for a 2600", exists("pause.rewind"))
        assertFalse("no Aspect row on a 4:3 core", exists("pause.aspect"))
        shot("60c-coconut-pause")
        node("pause.console.tvType").performScrollTo().performClick()
        settle(500)
        shot("60d-coconut-pause-bw")
        tap("pause.resume", expecting = "play.pause")
        settle(1500)
        shot("60e-coconut-portrait-bw")

        rotate(LANDSCAPE)
        shot("60f-coconut-landscape")
        tap("overlay.pause", expecting = "pause.quit")
        shot("60g-coconut-pause-landscape")
        quitToLibrary()

        tap("tab.basket", expecting = "basket.fruit.coconut")
        node("basket.fruit.coconut").performScrollTo()
        tap("basket.fruit.coconut", expecting = "fruitLibrary.back")
        shot("60h-coconut-library")
    }

    /**
     * Kiwi (PC Engine): the 2-button overlay (II, I, Select, Run), Pause with Kiwi's Square / TV
     * aspect, TV, landscape, the Game sheet's 6-button pad and the Avenue Pad 6 overlay in both
     * orientations, and the fruit library (UI-SPEC 16).
     */
    @Test
    fun kiwiTour() {
        launch(seed = true)
        waitFor("library.sortLink")

        tapCover("kiwi-hello")
        shot("70a-kiwi-game-sheet")
        tap("game.continue", expecting = "play.pause")
        waitFor("overlay.a")
        waitFor("overlay.b")
        assertFalse("no III-VI on the 2-button pad", exists("overlay.x"))
        settle(2000)
        shot("70b-kiwi-portrait")

        tap("play.pause", expecting = "pause.aspect")
        assertFalse("no rewind for PCE", exists("pause.rewind"))
        shot("70c-kiwi-pause")
        node("segment.TV").performScrollTo().performClick()
        settle(500)
        tap("pause.resume", expecting = "play.pause")
        settle(1500)
        shot("70d-kiwi-portrait-tv")

        rotate(LANDSCAPE)
        shot("70e-kiwi-landscape")
        tap("overlay.pause", expecting = "pause.quit")
        shot("70f-kiwi-pause-landscape")
        quitToLibrary()

        tapCover("kiwi-hello")
        tap("game.settings", expecting = "gameSettings.sixButton")
        node("gameSettings.sixButton").performScrollTo().performClick()
        settle(500)
        shot("70g-kiwi-game-settings")
        // Settings sits on the Game sheet: close the top one, and the Game sheet is back.
        compose.onAllNodesWithTag("sheet.close", useUnmergedTree = true).onLast().performClick()
        waitGone("gameSettings.sixButton")
        tap("game.continue", expecting = "play.pause")
        waitFor("overlay.x")
        waitFor("overlay.r")
        settle(2000)
        shot("70h-kiwi-portrait-six")
        rotate(LANDSCAPE)
        shot("70i-kiwi-landscape-six")
        tap("overlay.pause", expecting = "pause.quit")
        quitToLibrary()

        tap("tab.basket", expecting = "basket.fruit.kiwi")
        node("basket.fruit.kiwi").performScrollTo()
        tap("basket.fruit.kiwi", expecting = "fruitLibrary.back")
        shot("70j-kiwi-library")
    }

    /**
     * Cherry (Master System): 1, 2 and the console's Pause in portrait, Pause with the 8:7 / TV
     * row and the states-restore-the-save line, landscape, and the fruit library (UI-SPEC 17).
     */
    @Test
    fun cherryTour() {
        launch(seed = true)
        waitFor("library.sortLink")

        tapCover("cherry-hello")
        shot("80a-cherry-game-sheet")
        tap("game.continue", expecting = "play.pause")
        waitFor("overlay.a")
        waitFor("overlay.start")
        assertFalse("no Select on a Master System", exists("overlay.select"))
        settle(2000)
        shot("80b-cherry-portrait")

        tap("play.pause", expecting = "pause.statesRestoreSave")
        assertFalse("no rewind for SMS", exists("pause.rewind"))
        shot("80c-cherry-pause")
        node("segment.4:3 · TV").performScrollTo().performClick()
        settle(500)
        tap("pause.resume", expecting = "play.pause")
        settle(1500)
        shot("80d-cherry-portrait-tv")

        rotate(LANDSCAPE)
        shot("80e-cherry-landscape")
        tap("overlay.pause", expecting = "pause.quit")
        shot("80f-cherry-pause-landscape")
        quitToLibrary()

        tap("tab.basket", expecting = "basket.fruit.cherry")
        node("basket.fruit.cherry").performScrollTo()
        tap("basket.fruit.cherry", expecting = "fruitLibrary.back")
        shot("80g-cherry-library")
    }

    /**
     * Durian (Neo Geo): the set booted through create_files, the A-D pad with Coin and Start,
     * Pause, landscape, the Game sheet's Machine (AES) and the AES pad with Select, and the fruit
     * library (UI-SPEC 18).
     */
    @Test
    fun durianTour() {
        launch(seed = true)
        waitFor("library.sortLink")

        tapCover("durian-hello")
        shot("90a-durian-game-sheet")
        tap("game.continue", expecting = "play.pause")
        waitFor("overlay.x")
        waitFor("overlay.l")
        settle(2500)
        shot("90b-durian-portrait-mvs")

        tap("play.pause", expecting = "pause.resume")
        assertFalse("no rewind for Neo Geo", exists("pause.rewind"))
        assertFalse("no Aspect row on a 4:3 core", exists("pause.aspect"))
        shot("90c-durian-pause")
        tap("pause.resume", expecting = "play.pause")

        rotate(LANDSCAPE)
        shot("90d-durian-landscape")
        tap("overlay.pause", expecting = "pause.quit")
        quitToLibrary()

        tapCover("durian-hello")
        tap("game.settings", expecting = "gameSettings.system")
        node("segment.AES").performScrollTo().performClick()
        settle(500)
        shot("90e-durian-game-settings")
        compose.onAllNodesWithTag("sheet.close", useUnmergedTree = true).onLast().performClick()
        waitGone("gameSettings.system")
        tap("game.continue", expecting = "play.pause")
        waitFor("overlay.select")
        settle(2500)
        shot("90f-durian-portrait-aes")
        tap("play.pause", expecting = "pause.quit")
        quitToLibrary()

        tap("tab.basket", expecting = "basket.fruit.durian")
        node("basket.fruit.durian").performScrollTo()
        tap("basket.fruit.durian", expecting = "fruitLibrary.back")
        shot("90g-durian-library")
    }

    /**
     * Plum (Genesis): the pad the header lists (hello: 3 buttons, A B C and Start), Pause with no
     * Aspect row, landscape, and the fruit library (UI-SPEC 19).
     */
    @Test
    fun plumTour() {
        launch(seed = true)
        waitFor("library.sortLink")

        tapCover("plum-hello")
        shot("95a-plum-game-sheet")
        tap("game.continue", expecting = "play.pause")
        waitFor("overlay.y")
        waitFor("overlay.start")
        settle(2000)
        shot("95b-plum-portrait")

        tap("play.pause", expecting = "pause.resume")
        assertFalse("no Aspect row on a 4:3 core", exists("pause.aspect"))
        assertFalse("no rewind for Genesis", exists("pause.rewind"))
        shot("95c-plum-pause")
        tap("pause.resume", expecting = "play.pause")

        rotate(LANDSCAPE)
        shot("95d-plum-landscape")
        tap("overlay.pause", expecting = "pause.quit")
        shot("95e-plum-pause-landscape")
        quitToLibrary()

        tap("tab.basket", expecting = "basket.fruit.plum")
        node("basket.fruit.plum").performScrollTo()
        tap("basket.fruit.plum", expecting = "fruitLibrary.back")
        shot("95f-plum-library")
    }

    /**
     * Kumquat (PSP, UI-SPEC 20): the Game sheet, the PSP overlay with the nub (and the nub held
     * off-centre), Pause with "saves on the memory stick" and no Aspect or rewind, landscape, the
     * fruit library, and Settings' Frame queue and memory-stick rows.
     */
    @Test
    fun kumquatTour() {
        launch(seed = true)
        waitFor("library.sortLink")

        tapCover("kumquat-hello")
        shot("96a-kumquat-game-sheet")
        tap("game.continue", expecting = "play.pause")
        waitFor("overlay.nub")
        waitFor("overlay.x")
        settle(2000)
        shot("96b-kumquat-portrait")

        // The nub held up and right: the knob follows the finger.
        node("overlay.nub").performTouchInput {
            down(center)
            moveBy(Offset(width * 0.3f, -height * 0.25f))
        }
        settle(600)
        shot("96c-kumquat-nub")
        node("overlay.nub").performTouchInput { up() }

        tap("play.pause", expecting = "pause.resume")
        assertFalse("no Aspect row: square pixels", exists("pause.aspect"))
        assertFalse("no rewind for PSP", exists("pause.rewind"))
        assertTrue("saves on the stick", compose.onAllNodesWithText("saves on the memory stick", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        shot("96d-kumquat-pause")
        tap("pause.resume", expecting = "play.pause")

        rotate(LANDSCAPE)
        shot("96e-kumquat-landscape")
        tap("overlay.pause", expecting = "pause.quit")
        shot("96f-kumquat-pause-landscape")
        quitToLibrary()

        tap("tab.basket", expecting = "basket.fruit.kumquat")
        node("basket.fruit.kumquat").performScrollTo()
        tap("basket.fruit.kumquat", expecting = "fruitLibrary.back")
        shot("96g-kumquat-library")
        tap("fruitLibrary.back", expecting = "basket.fruit.kumquat")

        tap("tab.settings", expecting = "settings.appearance")
        node("settings.frameQueue").performScrollTo()
        settle(400)
        shot("96h-settings-frame-queue")
        node("settings.memstick.export").performScrollTo()
        settle(400)
        shot("96i-settings-memory-stick")
    }

    /**
     * Starfruit (N64, UI-SPEC 21): the Game sheet with its Pak fact, Settings… › Controller pak,
     * the N64 overlay (the stick, the C buttons, Z), the stick held off-centre, Pause with no
     * Aspect or rewind, landscape, the fruit library, and the frame queue's two-fruit footer.
     */
    @Test
    fun starfruitTour() {
        launch(seed = true)
        waitFor("library.sortLink")

        tapCover("starfruit-hello")
        assertTrue("the Pak fact", compose.onAllNodesWithText("Controller Pak", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        shot("97a-starfruit-game-sheet")
        tap("game.settings", expecting = "gameSettings.pak.controller")
        node("gameSettings.pak.controller").performScrollTo()
        settle(400)
        shot("97b-starfruit-game-settings")
        // Settings sits on the Game sheet: close the top one, and the Game sheet is back.
        compose.onAllNodesWithTag("sheet.close", useUnmergedTree = true).onLast().performClick()
        waitGone("gameSettings.pak.controller")
        tap("game.continue", expecting = "play.pause")
        waitFor("overlay.nub")
        waitFor("overlay.cUp")
        waitFor("overlay.l2")
        settle(2000)
        shot("97c-starfruit-portrait")

        // The stick held up and left: the knob follows the finger.
        node("overlay.nub").performTouchInput {
            down(center)
            moveBy(Offset(-width * 0.3f, -height * 0.25f))
        }
        settle(600)
        shot("97d-starfruit-stick")
        node("overlay.nub").performTouchInput { up() }

        tap("play.pause", expecting = "pause.resume")
        assertFalse("no Aspect row: every frame fills 4:3", exists("pause.aspect"))
        assertFalse("no rewind for N64", exists("pause.rewind"))
        shot("97e-starfruit-pause")
        tap("pause.resume", expecting = "play.pause")

        rotate(LANDSCAPE)
        shot("97f-starfruit-landscape")
        tap("overlay.pause", expecting = "pause.quit")
        shot("97g-starfruit-pause-landscape")
        quitToLibrary()

        tap("tab.basket", expecting = "basket.fruit.starfruit")
        node("basket.fruit.starfruit").performScrollTo()
        tap("basket.fruit.starfruit", expecting = "fruitLibrary.back")
        shot("97h-starfruit-library")
        tap("fruitLibrary.back", expecting = "basket.fruit.starfruit")

        tap("tab.settings", expecting = "settings.appearance")
        node("settings.frameQueue").performScrollTo()
        settle(400)
        shot("97i-settings-frame-queue")
    }

    /** Pause's lid button text ("Close lid" / "Open lid"). */
    private fun lidLabel(): String? =
        compose.onAllNodesWithText("lid", substring = true, ignoreCase = true, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .firstNotNullOfOrNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } }

    /**
     * The app's own update (v0.2.0): the Basket card, Settings › About, downloading, verified,
     * Android's install permission walkthrough, a dropped download, then Settings when up to date
     * and when the list's signature fails. A local server and a throwaway key stand in for the
     * site; this build's APK is offered as "0.3.0".
     */
    @Test
    fun updateTour() {
        launch(seed = true)
        val key = ThrowawayKey()
        TestServer().use { server ->
            val apk = appApk().readBytes()
            server.serve("app.apk", TestServer.Route({ apk }, slow = true))
            // Dated now, newer than the launch check's list ([site]): an older list is refused.
            val json = manifestJson(
                BuildConfig.VERSION_CODE.toLong(), server.url("app.apk"), apk.size.toLong(), sha256(apk),
                generated = generatedAt(Instant.now()),
            )
            server.serve("update.json", json)
            server.serve("update.json.minisig", key.sign(json).toByteArray())
            val prefs = Prefs(target.getSharedPreferences("settings", Context.MODE_PRIVATE))
            var updater: Updater? = null
            scenario!!.onActivity { activity ->
                updater = Updater(activity, prefs, UpdateConfig(server.url("update.json"), key.publicKey), BuildConfig.VERSION_CODE - 1L).apply {
                    startActivity = { activity.startActivity(it) }
                }
                activity.launcherForTest.updater = updater
            }
            instrumentation.runOnMainSync { updater!!.check() }

            tap("tab.basket", expecting = "update.start")
            shot("60-update-basket")
            tap("tab.settings", expecting = "settings.appearance")
            // The update rows and the note naming the Internet permission.
            node("settings.updates.footer").performScrollTo()
            settle(400)
            shot("61-update-settings-about")

            tap("tab.basket", expecting = "update.start")
            tap("update.start", expecting = "update.progress")
            // A plain poll, like waitForOrientation: main-thread calls don't belong in a waitUntil.
            val deadline = System.currentTimeMillis() + 60_000
            while (instrumentation.runOnMainSyncResult { (updater!!.state as? UpdateState.Downloading)?.let { it.bytes > apk.size / 4 } != true }) {
                check(System.currentTimeMillis() < deadline) { "the download never got a quarter of the way" }
                Thread.sleep(100)
            }
            shot("62-update-downloading")
            waitFor("update.install", timeoutMs = 120_000)
            shot("63-update-verified")

            // Without Install unknown apps, Install walks the user through granting it. Faked:
            // revoking the real permission kills the app's process, and the tour with it.
            instrumentation.runOnMainSync { updater!!.canInstall = { false } }
            tap("update.install", expecting = "update.permission")
            node("update.permission").performScrollTo()
            shot("64-update-permission")

            // A dropped connection.
            tap("update.cancel", expecting = "update.start")
            server.serve("app.apk", TestServer.Route({ apk }, cutAfter = apk.size * 46 / 100))
            tap("update.start", expecting = "update.retry")
            shot("65-update-download-stopped")
            setAppearance("Night")
            tap("tab.basket", expecting = "update.retry")
            shot("66-update-download-stopped-night")
            instrumentation.runOnMainSync { updater!!.dismiss() }
            setAppearance("Paper")

            // Settings › About › Check now, when the site names the installed version.
            val tomorrow = generatedAt(Instant.now().plus(1, ChronoUnit.DAYS))
            val current = manifestJson(
                BuildConfig.VERSION_CODE - 1L, server.url("app.apk"), apk.size.toLong(), sha256(apk),
                generated = tomorrow, versionName = "0.2.0",
            )
            server.serve("update.json", current)
            server.serve("update.json.minisig", key.sign(current).toByteArray())
            tap("tab.settings", expecting = "settings.appearance")
            node("settings.updates.footer").performScrollTo()
            node("settings.updates.check").performClick()
            awaitUpdate(updater!!) { it is UpdateState.UpToDate }
            shot("67-update-settings-up-to-date")

            // ...and when the list fails its signature: nothing is offered.
            val forged = current.decodeToString().replace(tomorrow, generatedAt(Instant.now().plus(2, ChronoUnit.DAYS))).toByteArray()
            server.serve("update.json", forged)
            node("settings.updates.check").performClick()
            awaitUpdate(updater!!) { it is UpdateState.CheckFailed }
            waitFor("settings.updates.error")
            node("settings.updates.footer").performScrollTo()
            shot("68-update-settings-check-failed")
        }
    }

    /** A plain poll, like waitForOrientation: main-thread calls don't belong in a waitUntil. */
    private fun awaitUpdate(updater: Updater, done: (UpdateState) -> Boolean) {
        val deadline = System.currentTimeMillis() + 30_000
        while (!instrumentation.runOnMainSyncResult { done(updater.state) }) {
            check(System.currentTimeMillis() < deadline) { "the update state never got there: ${instrumentation.runOnMainSyncResult { updater.state }}" }
            Thread.sleep(100)
        }
        settle(400)
    }

    private fun <T> android.app.Instrumentation.runOnMainSyncResult(block: () -> T): T {
        var result: T? = null
        runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    // ---- Helpers ----

    /** A clean app, optionally seeded with the test ROMs (and Fig's disc), then MainActivity. */
    private fun launch(seed: Boolean) {
        target.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        target.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        // The launch check reads the local list, never the live site (debug builds only).
        Prefs(target.getSharedPreferences("settings", Context.MODE_PRIVATE)).apply {
            debugUpdateUrl = site.url("update.json")
            debugUpdateKey = siteKey.publicKey
        }
        if (seed) {
            for ((rom, fruit) in SEEDS) {
                val folder = File(target.filesDir, "$fruit/games").apply { mkdirs() }
                instrumentation.context.assets.open("test-roms/$rom").use { input ->
                    File(folder, File(rom).name).outputStream().use { input.copyTo(it) }
                }
            }
            // Fig's test disc, as a disc game's folder.
            val disc = File(target.filesDir, "Fig/games/fig-test-disc").apply { mkdirs() }
            for (name in instrumentation.context.assets.list("test-roms/ps1/fig-test-disc")!!) {
                instrumentation.context.assets.open("test-roms/ps1/fig-test-disc/$name").use { input ->
                    File(disc, name).outputStream().use { input.copyTo(it) }
                }
            }
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rotate(PORTRAIT)
    }

    /** Rotation is asynchronous; screenshots must wait for the activity to have turned. */
    private fun waitForOrientation(orientation: Int) {
        // A plain poll: onActivity can't run inside a Compose waitUntil condition.
        val deadline = System.currentTimeMillis() + 10_000
        while (true) {
            var now = Configuration.ORIENTATION_UNDEFINED
            var size = ""
            scenario?.onActivity {
                now = it.resources.configuration.orientation
                size = "${it.window.decorView.width}x${it.window.decorView.height}"
            }
            if (now == orientation) break
            check(System.currentTimeMillis() < deadline) { "the activity never turned to orientation $orientation (it is $now, $size)" }
            Thread.sleep(100)
        }
    }

    private fun node(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag, useUnmergedTree = true)

    private fun exists(tag: String) =
        compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String, timeoutMs: Long = 10_000) = compose.waitUntil(timeoutMs) { exists(tag) }

    private fun waitGone(tag: String) = compose.waitUntil(10_000) { !exists(tag) }

    /** Taps `tag` (scrolled into view if it sits in a scrollable) and waits for `expecting`. */
    private fun tap(tag: String, expecting: String) {
        waitFor(tag)
        runCatching { node(tag).performScrollTo() }
        node(tag).performClick()
        waitFor(expecting)
        settle(600)
    }

    /** Opens a game's sheet from the Library, scrolling the cover grid to it. */
    private fun tapCover(title: String) {
        val tag = "library.cover.$title"
        compose.onNodeWithTag("library.list").performScrollToNode(hasTestTag(tag))
        tap(tag, expecting = "game.continue")
    }

    private fun setAppearance(title: String) {
        tap("tab.settings", expecting = "settings.appearance")
        node("segment.$title").performClick()
        tap("tab.library", expecting = "library.sortLink")
        settle(800)
    }

    /** Quit from (landscape) Pause back to the Library, then portrait. */
    private fun quitToLibrary() {
        node("pause.quit").performScrollTo()
        tap("pause.quit", expecting = "tab.library")
        rotate(PORTRAIT)
        compose.onNodeWithTag("library.list").performScrollToNode(hasTestTag("library.sortLink"))
        waitFor("library.sortLink")
    }

    /**
     * Turns the activity (PORTRAIT, LANDSCAPE, REVERSE_LANDSCAPE) by requesting the orientation.
     * Not display rotation: on the API 35 image UiAutomation.setRotation and `wm user-rotation`
     * fought UiAutomation's own saved rotation and the emulator's sensor, so runs started in
     * landscape at random.
     */
    private fun rotate(orientation: Int) {
        scenario!!.onActivity { it.requestedOrientation = orientation }
        val landscape = orientation != PORTRAIT
        waitForOrientation(if (landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT)
        settle(1500)
    }

    private fun settle(ms: Long) {
        Thread.sleep(ms)
        compose.waitForIdle()
    }

    /** The whole screen, GL picture included (UiAutomation, not a view draw), already upright. */
    private fun shot(name: String) {
        settle(300)
        assertNoSystemDialog(name)
        val bitmap = automation.takeScreenshot() ?: error("no screenshot for $name")
        File(outDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    /**
     * Fails if a system dialog covers the screen, so a covered shot can't pass. The one seen
     * so far is the immersive-mode confirmation ("Viewing full screen" / "Got it"), which
     * screenshot-tour.sh pre-confirms. It is searched across every window through UiAutomation's
     * accessibility view, because the dialog isn't in the app's window.
     */
    private fun assertNoSystemDialog(shotName: String) {
        val info = automation.serviceInfo
        if (info.flags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS == 0) {
            info.flags = info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = info
        }
        val covering = automation.windows.mapNotNull { it.root }.flatMap { root ->
            SYSTEM_DIALOG_TEXT.flatMap { root.findAccessibilityNodeInfosByText(it) }.map { it.text?.toString().orEmpty() }
        }
        assertTrue("a system dialog covers $shotName: $covering", covering.isEmpty())
    }

    private fun shell(command: String) {
        automation.executeShellCommand(command).close()
    }

    private companion object {
        val SYSTEM_DIALOG_TEXT = listOf("Viewing full screen", "Got it")

        const val PORTRAIT = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        const val LANDSCAPE = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        const val REVERSE_LANDSCAPE = ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE

        val SEEDS = listOf(
            "gba/hello.gba" to "Strawberry",
            "nes/AccuracyCoin.nes" to "Crabapple",
            "gb/dmg-acid2.gb" to "Olive",
            "gb/cgb-acid2.gbc" to "Olive",
            "snes/hdma-2100-glitch-2ch-0a.sfc" to "Mulberry",
            "nds/pear-hello.nds" to "Pear",
            "ps1/fig-hello.exe" to "Fig",
            "a26/coconut-hello.a26" to "Coconut",
            "pce/kiwi-hello.pce" to "Kiwi",
            "sms/cherry-hello.sms" to "Cherry",
            "neo/durian-hello.zip" to "Durian",
            "md/plum-hello.md" to "Plum",
            "psp/kumquat-hello.pbp" to "Kumquat",
            "n64/starfruit-hello.z64" to "Starfruit",
        )
    }
}
