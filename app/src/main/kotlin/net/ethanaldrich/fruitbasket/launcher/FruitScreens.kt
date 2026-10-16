package net.ethanaldrich.fruitbasket.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.ethanaldrich.fruitbasket.R
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.library.RelativeDay
import net.ethanaldrich.fruitbasket.library.counted
import net.ethanaldrich.fruitbasket.storage.Game
import net.ethanaldrich.fruitbasket.theme.Border
import net.ethanaldrich.fruitbasket.theme.Control
import net.ethanaldrich.fruitbasket.theme.Ink
import net.ethanaldrich.fruitbasket.theme.Spacing
import net.ethanaldrich.fruitbasket.theme.TypeScale
import net.ethanaldrich.fruitbasket.theme.TypeScaleExtra
import net.ethanaldrich.fruitbasket.ui.breakableTitle
import net.ethanaldrich.fruitbasket.ui.CartridgeShape
import net.ethanaldrich.fruitbasket.ui.ChipOption
import net.ethanaldrich.fruitbasket.ui.ChipRow
import net.ethanaldrich.fruitbasket.ui.FactRow
import net.ethanaldrich.fruitbasket.ui.Glyph
import net.ethanaldrich.fruitbasket.ui.GlyphIcon
import net.ethanaldrich.fruitbasket.ui.PixelImage
import net.ethanaldrich.fruitbasket.ui.PrimaryButton
import net.ethanaldrich.fruitbasket.ui.Rule
import net.ethanaldrich.fruitbasket.ui.SecondaryButton
import net.ethanaldrich.fruitbasket.ui.ToggleRow
import net.ethanaldrich.fruitbasket.ui.TokenText
import net.ethanaldrich.fruitbasket.ui.bottomRule
import net.ethanaldrich.fruitbasket.ui.dashedBorder
import net.ethanaldrich.fruitbasket.ui.iconRes
import net.ethanaldrich.fruitbasket.ui.shelfSpriteRes
import net.ethanaldrich.fruitbasket.ui.spriteRes
import net.ethanaldrich.fruitbasket.ui.tag
import androidx.compose.foundation.border
import java.text.Normalizer

/** First run (UI-SPEC 3.4): shown in the Library when there are no games. */
@Composable
fun FirstRunScreen(launcher: GameLauncher, ui: LauncherUi) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.s16.dp)
            .tag("firstRun"),
        verticalArrangement = Arrangement.spacedBy(Spacing.s24.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
            repeat(3) { Box(Modifier.weight(1f).height(120.dp).dashedBorder(Ink.rule, Border.strong, 6f, 4f)) }
        }
        TokenText("Add your games", TypeScaleExtra.heroL, Ink.ink)
        TokenText(
            "Pick Game Boy Advance, NES, Game Boy or Super Nintendo games. They're copied into Fruit Basket and show up here on their own.",
            TypeScale.body,
            Ink.muted,
            Modifier.widthIn(max = 420.dp),
        )
        PrimaryButton("Add your games", ui.requestImport, Modifier.tag("firstRun.add"))
        Column {
            TokenText("Built in · ${Fruit.entries.size}", TypeScale.section, Ink.ink, Modifier.padding(bottom = Spacing.s8.dp))
            for (fruit in Fruit.entries) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable(role = Role.Button) { ui.pushFruit(fruit) }
                        .tag("firstRun.fruit.${fruit.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s12.dp),
                ) {
                    PixelImage(fruit.spriteRes, Modifier.size(32.dp))
                    TokenText(fruit.title, TypeScale.nameS, Ink.ink)
                    TokenText("${fruit.consoles} · .${fruit.romExtensions.joinToString(", .")}", TypeScale.dataS, Ink.muted, Modifier.weight(1f))
                    GlyphIcon(Glyph.CHEVRON, Ink.muted, size = 14.dp)
                }
                Rule()
            }
        }
    }
}

/** Fruits not in the app yet, shown as "Still growing" in the Basket (UI-SPEC 3.5). No Pomegranate. */
enum class GrowingFruit(val title: String, val console: String, val icon: Int) {
    MANGOSTEEN("Mangosteen", "GameCube", R.drawable.icon_mangosteen),
}

private fun fold(s: String) =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

/**
 * Basket (UI-SPEC 3.5): a catalogue of the fruits built into the app and the ones still
 * growing. Nothing installs or updates here; new fruits arrive with app updates.
 */
@Composable
fun BasketScreen(launcher: GameLauncher, ui: LauncherUi) {
    val prefs = launcher.prefs
    prefs.version
    var search by rememberSaveable { mutableStateOf("") }
    var growingInfo by rememberSaveable { mutableStateOf<String?>(null) }
    fun matches(vararg fields: String): Boolean {
        val n = fold(search.trim().trim('.'))
        return n.isEmpty() || fields.any { fold(it).contains(n) }
    }
    val builtIn = Fruit.entries.filter { matches(it.title, it.consoles, it.romExtensions.joinToString(" ")) }
    val growing = GrowingFruit.entries.filter { matches(it.title, it.console) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.s16.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.s28.dp),
    ) {
        Column(
            Modifier.bottomRule(Ink.ink, Border.heavy).padding(bottom = (Spacing.s12 + Border.heavy).dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.s12.dp),
        ) {
            TokenText("Basket", TypeScale.titleL, Ink.ink)
            FindField(search, { search = it }, "Fruit, console or .ext", Modifier.tag("basket.search"))
        }
        launcher.updater?.let { updater ->
            if (updater.state.update != null) UpdateCard(updater)
        }
        if (builtIn.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
                TokenText("Built in · ${builtIn.size}", TypeScale.section, Ink.ink)
                for (fruit in builtIn) {
                    BuiltInCard(
                        fruit,
                        launcher.games.count { it.fruit == fruit },
                        shown = fruit !in prefs.hiddenFruits,
                        onShown = { shown -> prefs.hiddenFruits = if (shown) prefs.hiddenFruits - fruit else prefs.hiddenFruits + fruit },
                        open = { ui.pushFruit(fruit) },
                    )
                }
            }
        }
        if (growing.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
                TokenText("Still growing · ${growing.size}", TypeScale.section, Ink.ink)
                for (row in growing.chunked(3)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s6.dp)) {
                        for (fruit in row) {
                            Column(
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 112.dp)
                                    .dashedBorder(Ink.rule, Border.control, 5f, 4f)
                                    .clickable(role = Role.Button) { growingInfo = fruit.title }
                                    .padding(vertical = Spacing.s10.dp)
                                    .tag("basket.growing.${fruit.title}"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(Spacing.s6.dp, Alignment.CenterVertically),
                            ) {
                                PixelImage(fruit.icon, Modifier.size(44.dp), alpha = 0.7f)
                                TokenText(fruit.title, TypeScale.nameXs, Ink.ink)
                                TokenText(fruit.console, TypeScale.dataS, Ink.faded)
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                growingInfo?.let { name ->
                    TokenText(
                        "$name is still growing — it'll arrive in an app update.",
                        TypeScale.ui,
                        Ink.ink,
                        Modifier
                            .fillMaxWidth()
                            .background(Ink.panel)
                            .border(Border.strong.dp, Ink.ink)
                            .clickable { growingInfo = null }
                            .padding(Spacing.s16.dp)
                            .tag("basket.growingInfo"),
                    )
                }
            }
        }
    }
}

/**
 * A built-in fruit: icon, No. N + console, name, "built in · core <version>", game count, the
 * Show in Library toggle, and a push to that fruit's library.
 */
@Composable
private fun BuiltInCard(fruit: Fruit, games: Int, shown: Boolean, onShown: (Boolean) -> Unit, open: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Ink.card)
            .border(Border.hairline.dp, Ink.rule)
            .padding(horizontal = Spacing.s14.dp, vertical = Spacing.s12.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.s12.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = open)
                .tag("basket.fruit.${fruit.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s14.dp),
        ) {
            PixelImage(fruit.iconRes, Modifier.size(56.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TokenText("No. ${fruit.number}  ${fruit.consoles}", TypeScale.cardNumber, Ink.seed)
                TokenText(fruit.title, TypeScale.nameM, Ink.ink)
                TokenText("built in · core ${fruit.coreVersion}", TypeScale.dataS, Ink.muted)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TokenText("$games", TypeScale.nameM, Ink.ink)
                TokenText(if (games == 1) "game" else "games", TypeScale.fieldLabel, Ink.muted)
            }
            GlyphIcon(Glyph.CHEVRON, Ink.muted, size = 14.dp)
        }
        ToggleRow("Show in Library", shown, onShown, Modifier.tag("basket.show.${fruit.id}"))
    }
}

/**
 * A fruit's own library (UI-SPEC 5), pushed from the Basket or the Game sheet, on the dark
 * shelf, with a back button.
 */
@Composable
fun FruitLibraryScreen(fruit: Fruit, backTitle: String, launcher: GameLauncher, ui: LauncherUi) {
    val store = launcher.store
    val allGames = launcher.games.filter { it.fruit == fruit }
    // Olive-Library: All / Game Boy / Color (from header byte 0x143).
    var colorFilter by rememberSaveable(fruit) { mutableStateOf<Boolean?>(null) }
    val games = if (fruit == Fruit.OLIVE && colorFilter != null) allGames.filter { store.isColor(it) == colorFilter } else allGames
    var selectedPath by rememberSaveable(fruit) { mutableStateOf<String?>(null) }
    val current = games.firstOrNull { it.file.path == selectedPath } ?: games.firstOrNull()
    launcher.prefs.version

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink.shelf)
            .verticalScroll(rememberScrollState())
            .padding(Spacing.s16.dp)
            .tag("fruitLibrary.${fruit.id}"),
        verticalArrangement = Arrangement.spacedBy(Spacing.s20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
            Box(
                Modifier
                    .heightIn(min = Control.c44.dp)
                    .clickable(role = Role.Button) { ui.back() }
                    .semantics { contentDescription = "Back to $backTitle" }
                    .tag("fruitLibrary.back"),
                contentAlignment = Alignment.CenterStart,
            ) {
                TokenText("‹ $backTitle", TypeScale.buttonS, Ink.shelfInk)
            }
            TokenText("01", TypeScale.section, Ink.shelfSeed)
            // The heading keeps its own width and never wraps; the subtitle takes the rest, on up
            // to two lines ("LIBRAR / Y" otherwise, with a long "N cartridges · Starfruit/games").
            TokenText("Library", TypeScale.nameM, Ink.shelfInk, maxLines = 1)
            TokenText(
                "${counted(allGames.size, if (fruit == Fruit.FIG || fruit == Fruit.KUMQUAT) "game" else "cartridge")} · ${fruit.title}/games",
                TypeScale.dataS,
                Ink.shelfMuted,
                Modifier.weight(1f).tag("fruitLibrary.subtitle"),
                maxLines = 2,
                textAlign = TextAlign.End,
            )
        }
        if (fruit == Fruit.OLIVE && allGames.isNotEmpty()) {
            val color = allGames.count { store.isColor(it) }
            ChipRow(
                listOf(
                    ChipOption<Boolean?>(null, "All", allGames.size),
                    ChipOption<Boolean?>(false, "Game Boy", allGames.size - color),
                    ChipOption<Boolean?>(true, "Color", color),
                ),
                colorFilter,
                { colorFilter = it },
                Modifier.tag("fruitLibrary.gbChips"),
                onShelf = true,
                tagPrefix = "fruitLibrary.chip",
            )
        }
        Shelf(fruit, games, current, launcher) { selectedPath = it.file.path }
        if (current != null) Console(current, fruit, launcher) else EmptyFacts(fruit)
        Row(verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton("Add games…", ui.requestImport, Modifier.tag("fruitLibrary.add"), onShelf = true, isOn = games.isEmpty())
            if (fruit == Fruit.FIG) {
                // A disc game's folder, whole: multi-disc games keep their "Disc N" folders.
                Spacer(Modifier.width(Spacing.s8.dp))
                SecondaryButton("Add a folder…", ui.requestFolderImport, Modifier.tag("fruitLibrary.addFolder"), onShelf = true)
            }
            Spacer(Modifier.weight(1f))
            TokenText("${fruit.id} ${fruit.coreVersion}", TypeScale.dataS, Ink.shelfMuted)
        }
    }
}

/** Two columns of 96 dp cartridges; empty, six dashed 112 dp slots. */
@Composable
private fun Shelf(fruit: Fruit, games: List<Game>, current: Game?, launcher: GameLauncher, select: (Game) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
        if (games.isEmpty()) {
            for (row in 0 until 3) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
                    for (col in 0 until 2) {
                        Box(
                            Modifier.weight(1f).height(112.dp).dashedBorder(Ink.shelfRule, Border.control, 5f, 4f),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (row == 0 && col == 0) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TokenText("Empty", TypeScale.fieldLabel, Ink.shelfInk)
                                    TokenText("add .${fruit.romExtensions[0]} files", TypeScale.dataS, Ink.shelfMuted)
                                }
                            }
                        }
                    }
                }
            }
            return
        }
        for (row in games.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
                for (game in row) {
                    val selected = game == current
                    Box(
                        Modifier
                            .weight(1f)
                            .height(96.dp)
                            .clip(CartridgeShape)
                            .background(Ink.coverToken(game.title).color)
                            .then(if (selected) Modifier.border(Border.heavy.dp, Ink.shelfInk, CartridgeShape) else Modifier)
                            .clickable(role = Role.Button) { select(game) }
                            .semantics { contentDescription = "${game.title} cartridge" }
                            .tag("fruitLibrary.cart.${game.title}"),
                    ) {
                        if (fruit == Fruit.OLIVE) {
                            TokenText(
                                launcher.store.systemLabel(game),
                                TypeScale.coverSystem,
                                Ink.onCover.copy(alpha = 0.85f),
                                Modifier.align(Alignment.TopStart).padding(Spacing.s8.dp),
                            )
                        }
                        TokenText(
                            game.title,
                            TypeScale.nameXs,
                            Ink.onCover,
                            Modifier.align(Alignment.BottomStart).padding(Spacing.s10.dp),
                            maxLines = 2,
                        )
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** "In the console": the selected cartridge's title and facts, and Continue. */
@Composable
private fun Console(game: Game, fruit: Fruit, launcher: GameLauncher) {
    val record = launcher.record(game)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s14.dp)) {
        TokenText("In the console", TypeScale.fieldLabel, Ink.shelfMuted)
        TokenText(breakableTitle(game.title), TypeScaleExtra.heroL, Ink.shelfInk, maxLines = 3, autoShrink = true)
        FactRow("Last played", RelativeDay.string(record.lastPlayedInstant), onShelf = true)
        FactRow("Play time", RelativeDay.playTime(record.playSeconds), onShelf = true)
        if (fruit == Fruit.OLIVE) {
            FactRow(
                "Palette",
                if (launcher.store.isColor(game)) "Color game · its own colours" else launcher.prefs.palette(game.relativePath).title,
                onShelf = true,
            )
        }
        FactRow("Saves", savesFact(fruit), onShelf = true)
        PrimaryButton(
            if (record.lastPlayed == null) "Play" else "Continue",
            { launcher.play(game) },
            Modifier.tag("fruitLibrary.continue"),
            onShelf = true,
        )
    }
}

/** The Saves fact: PS1 games keep memory card 1, a 2600 nothing, the others a battery save. */
private fun savesFact(fruit: Fruit): String = when (fruit) {
    Fruit.FIG -> "Memory card 1 sits beside the game as .mcd."
    Fruit.COCONUT -> "A 2600 cartridge keeps no saves; save states still work."
    Fruit.KUMQUAT -> "Games save to the memory stick, one folder for every PSP game; Settings › Storage exports it."
    Fruit.STARFRUIT -> "The cartridge's save sits beside the game as .sav, the Controller Pak as .mpk."
    else -> "Battery saves sit beside the game as .${fruit.saveExtension}."
}

@Composable
private fun EmptyFacts(fruit: Fruit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s16.dp)) {
            PixelImage(fruit.shelfSpriteRes, Modifier.size(96.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TokenText(fruit.title, TypeScaleExtra.heroXL, Ink.shelfInk, maxLines = 1, autoShrink = true)
                TokenText("Fruit Basket · No. ${fruit.number}", TypeScale.eyebrow, Ink.shelfSeed)
            }
        }
        FactRow("Games", "${fruit.title}/games · empty", onShelf = true)
        FactRow("System program", if (fruit == Fruit.STRAWBERRY) "Not needed — built-in BIOS" else "Not needed", onShelf = true)
        FactRow("Saves", savesFact(fruit), onShelf = true)
        TokenText(
            if (fruit == Fruit.FIG) {
                "Add a disc's .cue with its .bin files, an .iso, a zip, or a game's folder (with a folder per disc); they're copied into Fruit Basket."
            } else if (fruit == Fruit.KUMQUAT) {
                "Add .iso, .cso or .chd images, .pbp or .elf homebrew, or a zip holding one; they're copied into Fruit Basket. Kumquat plays decrypted games only."
            } else if (fruit == Fruit.STARFRUIT) {
                "Add .z64, .n64 or .v64 files, in any byte order, or a zip holding one; they're copied into Fruit Basket."
            } else if (fruit == Fruit.DURIAN) {
                "Add MAME-style .zip sets (with a clone's parent zip too) or .neo files; zips are kept whole. No BIOS needed."
            } else {
                "Add .${fruit.romExtensions.joinToString(" or .")} files with Add games…; they're copied into Fruit Basket."
            },
            TypeScale.bodyS,
            Ink.shelfMuted,
        )
    }
}
