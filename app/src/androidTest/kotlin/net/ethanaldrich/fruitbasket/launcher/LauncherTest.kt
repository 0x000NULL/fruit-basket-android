package net.ethanaldrich.fruitbasket.launcher

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.KumquatCore
import net.ethanaldrich.fruitbasket.library.LibraryIndex
import net.ethanaldrich.fruitbasket.library.LibraryLayout
import net.ethanaldrich.fruitbasket.storage.GameStore
import net.ethanaldrich.fruitbasket.storage.PickedFile
import net.ethanaldrich.fruitbasket.storage.Prefs
import net.ethanaldrich.fruitbasket.theme.FruitBasketTheme
import net.ethanaldrich.fruitbasket.ui.breakablePath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** A4: the launcher screens (UI-SPEC 3) over a scratch store, driven through their test tags. */
@RunWith(AndroidJUnit4::class)
class LauncherTest {
    @get:Rule
    val compose = createComposeRule()

    private val ctx = InstrumentationRegistry.getInstrumentation()
    private val root = File(ctx.targetContext.cacheDir, "launcher-test")
    private lateinit var launcher: GameLauncher
    private val ui = LauncherUi()

    @Before
    fun setUp() {
        root.deleteRecursively()
        val sp = ctx.targetContext.getSharedPreferences("launcher-test", Context.MODE_PRIVATE)
        sp.edit().clear().commit()
        launcher = GameLauncher(GameStore(File(root, "files"), KumquatCore::probe), LibraryIndex(File(root, "Library")), Prefs(sp))
        compose.setContent { FruitBasketTheme { RootScreen(launcher, ui) } }
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun import(vararg paths: String) = compose.runOnIdle {
        launcher.import(paths.map { p -> PickedFile(File(p).name) { ctx.context.assets.open("test-roms/$p") } })
    }

    @Test
    fun firstRunUntilThereAreGames() {
        compose.onNodeWithTag("firstRun").assertIsDisplayed()
        compose.onNodeWithText("Add your games".uppercase()).assertIsDisplayed()
        import("gba/hello.gba", "nes/AccuracyCoin.nes")
        compose.onNodeWithTag("library.cover.hello").assertIsDisplayed()
        compose.onNodeWithTag("toast.import").assertIsDisplayed()
        compose.onNodeWithText("Added 2 games.").assertIsDisplayed()
    }

    @Test
    fun gameSheetAndItsFacts() {
        import("nes/AccuracyCoin.nes")
        compose.onNodeWithTag("library.cover.AccuracyCoin").performClick()
        compose.onNodeWithTag("sheet.game").assertIsDisplayed()
        compose.onNodeWithTag("game.continue").assertIsDisplayed()
        compose.onNodeWithText("Play").assertIsDisplayed() // never played
        compose.onNodeWithText(breakablePath("Crabapple/games/AccuracyCoin.nes")).performScrollTo().assertIsDisplayed()
        // "Library ›" closes the sheet and pushes the fruit library on the Library tab.
        compose.onNodeWithTag("game.openLibrary").performScrollTo().performClick()
        compose.onNodeWithTag("fruitLibrary.crabapple").assertIsDisplayed()
        compose.runOnIdle { assertTrue(ui.sheets.isEmpty()) }
        compose.onNodeWithTag("fruitLibrary.back").performClick()
        compose.onNodeWithTag("library.list").assertIsDisplayed()
    }

    @Test
    fun sortAndViewPersist() {
        import("gba/hello.gba")
        compose.onNodeWithTag("library.sortLink").performClick()
        compose.onNodeWithTag("sort.title").performClick()
        compose.onNodeWithTag("segment.List").performClick()
        compose.onNodeWithTag("sort.show").performClick()
        compose.runOnIdle {
            assertEquals(LibraryLayout.LIST, launcher.prefs.layout)
            assertTrue(ui.sheets.isEmpty())
        }
        compose.onNodeWithTag("library.row.hello").assertIsDisplayed()
        compose.onNodeWithText("A–Z · List").assertIsDisplayed()
    }

    @Test
    fun removeDeletesTheGame() {
        import("gba/hello.gba", "nes/AccuracyCoin.nes")
        compose.onNodeWithTag("library.cover.hello").performClick()
        compose.onNodeWithTag("game.remove").performClick()
        compose.onNodeWithTag("remove.confirm").performClick()
        compose.runOnIdle {
            assertEquals(listOf("AccuracyCoin"), launcher.games.map { it.title })
            assertTrue("the Game sheet closes with its game", ui.sheets.isEmpty())
        }
    }

    @Test
    fun basketHidesAFruitFromTheLibrary() {
        import("gba/hello.gba", "gb/dmg-acid2.gb", "gb/cgb-acid2.gbc")
        compose.onNodeWithTag("tab.basket").performClick()
        compose.onNodeWithTag("basket.show.olive").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(setOf(Fruit.OLIVE), launcher.prefs.hiddenFruits) }
        compose.onNodeWithTag("tab.library").performClick()
        compose.onNodeWithText("All games · 1".uppercase()).assertIsDisplayed()
        compose.onNodeWithTag("library.chip.Olive").assertDoesNotExist()
    }

    @Test
    fun oliveLibraryFiltersGameBoyAndColor() {
        import("gb/dmg-acid2.gb", "gb/cgb-acid2.gbc")
        compose.runOnIdle { ui.pushFruit(Fruit.OLIVE) }
        compose.onNodeWithText("2 cartridges · Olive/games").assertIsDisplayed()
        compose.onNodeWithTag("fruitLibrary.chip.Color").performClick()
        compose.onNodeWithTag("fruitLibrary.cart.cgb-acid2").assertIsDisplayed()
        compose.onNodeWithTag("fruitLibrary.cart.dmg-acid2").assertDoesNotExist()
    }

    @Test
    fun settingsAppearanceAndLicences() {
        compose.onNodeWithTag("tab.settings").performClick()
        compose.onNodeWithTag("segment.Night").performClick()
        compose.runOnIdle { assertEquals("night", launcher.prefs.appearance.id) }
        compose.onNodeWithTag("settings.licences").performScrollTo().performClick()
        compose.onNodeWithTag("licences").assertIsDisplayed()
        compose.runOnIdle { assertTrue(ui.back()) }
        compose.onNodeWithTag("settings").assertIsDisplayed()
        compose.runOnIdle { assertFalse(ui.back()) }
    }
}
