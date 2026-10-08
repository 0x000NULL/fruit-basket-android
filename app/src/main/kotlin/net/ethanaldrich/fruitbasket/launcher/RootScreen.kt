package net.ethanaldrich.fruitbasket.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.storage.Game
import net.ethanaldrich.fruitbasket.theme.Border
import net.ethanaldrich.fruitbasket.theme.Control
import net.ethanaldrich.fruitbasket.theme.Ink
import net.ethanaldrich.fruitbasket.theme.Spacing
import net.ethanaldrich.fruitbasket.theme.TypeScale
import net.ethanaldrich.fruitbasket.ui.BottomMessage
import net.ethanaldrich.fruitbasket.ui.FbSheet
import net.ethanaldrich.fruitbasket.ui.PrimaryButton
import net.ethanaldrich.fruitbasket.ui.TokenText
import net.ethanaldrich.fruitbasket.ui.tag
import net.ethanaldrich.fruitbasket.ui.topRule

enum class LauncherTab(val title: String) { LIBRARY("Library"), BASKET("Basket"), SETTINGS("Settings") }

/** The sheets the launcher shows, stacked (the Game sheet opens Saves over itself). */
sealed interface LauncherSheet {
    data class GameDetails(val game: Game) : LauncherSheet
    data object Sort : LauncherSheet
    data class Remove(val game: Game) : LauncherSheet
    data class Saves(val game: Game) : LauncherSheet
    data class GameSettings(val game: Game) : LauncherSheet
}

/**
 * Where the launcher is (UI-SPEC 2): the tab, each tab's pushed fruit libraries, and the open
 * sheets. Main thread.
 */
class LauncherUi {
    var tab by mutableStateOf(LauncherTab.LIBRARY)
    val libraryStack = mutableStateListOf<Fruit>()
    val basketStack = mutableStateListOf<Fruit>()
    var showingLicences by mutableStateOf(false)
    val sheets = mutableStateListOf<LauncherSheet>()

    /** Opens the system file picker (set by the activity). */
    var requestImport: () -> Unit = {}

    /** Opens the system folder picker, for a disc game's folder (Fig; set by the activity). */
    var requestFolderImport: () -> Unit = {}

    fun present(sheet: LauncherSheet) {
        sheets += sheet
    }

    fun dismiss(sheet: LauncherSheet) {
        sheets.remove(sheet)
    }

    fun dismissAll() = sheets.clear()

    /** Pushes a fruit library on the current tab's stack (Library or Basket). */
    fun pushFruit(fruit: Fruit) {
        if (tab == LauncherTab.BASKET) basketStack += fruit else libraryStack += fruit
    }

    /** The Game sheet's "Library ›": closes the sheets and pushes on the Library tab. */
    fun openFruitLibrary(fruit: Fruit) {
        dismissAll()
        tab = LauncherTab.LIBRARY
        libraryStack += fruit
    }

    /** Back: the top sheet, then the current tab's stack. False when there's nothing to close. */
    fun back(): Boolean {
        if (sheets.isNotEmpty()) {
            sheets.removeAt(sheets.lastIndex)
            return true
        }
        val stack = when (tab) {
            LauncherTab.LIBRARY -> libraryStack
            LauncherTab.BASKET -> basketStack
            LauncherTab.SETTINGS -> return if (showingLicences) {
                showingLicences = false
                true
            } else {
                false
            }
        }
        if (stack.isEmpty()) return false
        stack.removeAt(stack.lastIndex)
        return true
    }
}

/**
 * The launcher (UI-SPEC 2): Library · Basket · Settings with the mockup's tab bar (nav labels,
 * 3 dp active underline, no badge), the sheets over it, and the import and failure messages.
 */
@Composable
fun RootScreen(launcher: GameLauncher, ui: LauncherUi) {
    val canGoBack = ui.sheets.isNotEmpty() || when (ui.tab) {
        LauncherTab.LIBRARY -> ui.libraryStack.isNotEmpty()
        LauncherTab.BASKET -> ui.basketStack.isNotEmpty()
        LauncherTab.SETTINGS -> ui.showingLicences
    }
    BackHandler(enabled = canGoBack) { ui.back() }

    Box(Modifier.fillMaxSize().background(Ink.bg)) {
        Column(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
            ) {
                when (ui.tab) {
                    LauncherTab.LIBRARY -> ui.libraryStack.lastOrNull()?.let { FruitLibraryScreen(it, "Library", launcher, ui) }
                        ?: LibraryScreen(launcher, ui)
                    LauncherTab.BASKET -> ui.basketStack.lastOrNull()?.let { FruitLibraryScreen(it, "Basket", launcher, ui) }
                        ?: BasketScreen(launcher, ui)
                    LauncherTab.SETTINGS -> if (ui.showingLicences) LicencesScreen(ui) else SettingsScreen(launcher, ui)
                }
            }
            TabBar(ui, attention = if (launcher.updater?.state?.update != null) setOf(LauncherTab.BASKET) else emptySet())
        }

        val bottomInset = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
        for (sheet in ui.sheets.toList()) {
            when (sheet) {
                is LauncherSheet.GameDetails -> FbSheet({ ui.dismiss(sheet) }, 690f, Modifier.tag("sheet.game"), bottomInset = bottomInset) {
                    GameSheet(sheet.game, launcher, ui, close = { ui.dismiss(sheet) })
                }
                LauncherSheet.Sort -> FbSheet({ ui.dismiss(sheet) }, 520f, Modifier.tag("sheet.sort"), bottomInset = bottomInset) {
                    SortSheet(launcher, close = { ui.dismiss(sheet) })
                }
                is LauncherSheet.Remove -> FbSheet({ ui.dismiss(sheet) }, 320f, Modifier.tag("sheet.remove"), showsClose = false, bottomInset = bottomInset) {
                    RemoveSheet(sheet.game, launcher, close = { ui.dismiss(sheet) }, removed = {
                        // The Game sheet for a removed game closes too.
                        ui.sheets.removeAll { it is LauncherSheet.GameDetails && it.game == sheet.game }
                    })
                }
                is LauncherSheet.Saves -> FbSheet({ ui.dismiss(sheet) }, 560f, Modifier.tag("sheet.saves"), onShelf = true, bottomInset = bottomInset) {
                    SavesSheet(sheet.game, launcher, load = { slot ->
                        ui.dismissAll()
                        launcher.play(sheet.game, loadSlot = slot)
                    })
                }
                is LauncherSheet.GameSettings -> FbSheet({ ui.dismiss(sheet) }, 560f, Modifier.tag("sheet.gameSettings"), bottomInset = bottomInset) {
                    GameSettingsSheet(sheet.game, launcher)
                }
            }
        }

        launcher.importMessage?.let { message ->
            LaunchedEffect(message) {
                delay(3000)
                if (launcher.importMessage == message) launcher.importMessage = null
            }
            BottomMessage(message, Modifier.padding(bottom = 84.dp).tag("toast.import"))
        }

        launcher.failure?.let { failure ->
            FbSheet({ launcher.failure = null }, null, Modifier.tag("sheet.failure"), showsClose = false, bottomInset = bottomInset) {
                Column(Modifier.padding(horizontal = Spacing.s20.dp), verticalArrangement = Arrangement.spacedBy(Spacing.s16.dp)) {
                    TokenText("Can't open this game", TypeScale.titleM, Ink.ink)
                    TokenText(failure, TypeScale.body, Ink.muted)
                    PrimaryButton("OK", { launcher.failure = null }, Modifier.tag("failure.ok"))
                }
            }
        }
    }
}

/**
 * Library · Basket · Settings: 44 dp targets, a 3 dp active underline, a hairline on top, and
 * the mockups' seed dot on a tab in [attention] (the Basket, while an app update is offered).
 */
@Composable
private fun TabBar(ui: LauncherUi, attention: Set<LauncherTab>) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Ink.bg)
            .topRule(Ink.rule, Border.hairline)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(horizontal = Spacing.s16.dp)
            .padding(top = Spacing.s10.dp, bottom = Spacing.s8.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s2.dp),
    ) {
        for (item in LauncherTab.entries) {
            val selected = ui.tab == item
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = Control.c44.dp)
                    .selectable(selected, role = Role.Tab) {
                        // Tapping the current tab goes back to its root, as on iOS.
                        if (selected) {
                            when (item) {
                                LauncherTab.LIBRARY -> ui.libraryStack.clear()
                                LauncherTab.BASKET -> ui.basketStack.clear()
                                LauncherTab.SETTINGS -> ui.showingLicences = false
                            }
                        }
                        ui.tab = item
                    }
                    .tag("tab.${item.name.lowercase()}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.s8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s6.dp)) {
                    TokenText(item.title, TypeScale.nav, if (selected) Ink.ink else Ink.muted)
                    if (item in attention) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Ink.seed)
                                .semantics { contentDescription = "Update ready" }
                                .tag("tab.${item.name.lowercase()}.dot"),
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().height(Border.heavy.dp).background(if (selected) Ink.ink else Color.Transparent))
            }
        }
    }
}
