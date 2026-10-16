package net.ethanaldrich.fruitbasket.launcher

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import net.ethanaldrich.fruitbasket.core.N64Pak
import net.ethanaldrich.fruitbasket.core.DurianRegion
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.library.LibraryLayout
import net.ethanaldrich.fruitbasket.library.LibraryQuery
import net.ethanaldrich.fruitbasket.library.LibrarySort
import net.ethanaldrich.fruitbasket.library.RelativeDay
import net.ethanaldrich.fruitbasket.library.counted
import net.ethanaldrich.fruitbasket.render.ScaleMode
import net.ethanaldrich.fruitbasket.storage.Game
import net.ethanaldrich.fruitbasket.storage.StateStore.Companion.SLOT_COUNT
import net.ethanaldrich.fruitbasket.theme.Border
import net.ethanaldrich.fruitbasket.theme.Control
import net.ethanaldrich.fruitbasket.theme.Ink
import net.ethanaldrich.fruitbasket.theme.Spacing
import net.ethanaldrich.fruitbasket.theme.TypeScale
import net.ethanaldrich.fruitbasket.theme.style
import net.ethanaldrich.fruitbasket.ui.breakableTitle
import net.ethanaldrich.fruitbasket.ui.CoverView
import net.ethanaldrich.fruitbasket.ui.Eyebrow
import net.ethanaldrich.fruitbasket.ui.FactGrid
import net.ethanaldrich.fruitbasket.ui.FactRow
import net.ethanaldrich.fruitbasket.ui.LinkButton
import net.ethanaldrich.fruitbasket.ui.PaletteSwatch
import net.ethanaldrich.fruitbasket.ui.PrimaryButton
import net.ethanaldrich.fruitbasket.ui.RadioRow
import net.ethanaldrich.fruitbasket.ui.Rule
import net.ethanaldrich.fruitbasket.ui.SecondaryButton
import net.ethanaldrich.fruitbasket.ui.SegmentedControl
import net.ethanaldrich.fruitbasket.ui.StateSlotTile
import net.ethanaldrich.fruitbasket.ui.ToggleRow
import net.ethanaldrich.fruitbasket.ui.TokenText
import net.ethanaldrich.fruitbasket.ui.breakablePath
import net.ethanaldrich.fruitbasket.ui.rememberPng
import net.ethanaldrich.fruitbasket.ui.slotAspect
import net.ethanaldrich.fruitbasket.ui.tag
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** A slot's time: "14:02" today, otherwise "Oct 2" (iOS `PauseView.slotTime`). */
fun slotTime(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val t = Instant.ofEpochMilli(millis).atZone(zone)
    return if (t.toLocalDate() == LocalDate.now(zone)) {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(t)
    } else {
        DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()).format(t)
    }
}

/**
 * Game sheet (UI-SPEC 3.2): cover, eyebrow, title, Continue (or Play) → Play, Saves · N,
 * Settings…, Remove, and facts with a "Library ›" link to the fruit's library.
 */
@Composable
fun GameSheet(game: Game, launcher: GameLauncher, ui: LauncherUi, close: () -> Unit) {
    val record = launcher.record(game)
    val store = launcher.store
    val states = launcher.states(game)
    val saveGame = launcher.saveGame(game)
    val savesCount = (if (saveGame.saveFile.isFile) 1 else 0) + (states?.allInfo()?.count { it != null } ?: 0)
    launcher.prefs.version
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.s16.dp)
            .padding(bottom = Spacing.s20.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.s18.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s16.dp)) {
            CoverView(
                game,
                rememberPng(launcher.cover(game), launcher.indexVersion),
                Modifier.size(112.dp, 150.dp),
                system = store.systemLabel(game),
            )
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s8.dp)) {
                TokenText("${store.systemLabel(game)} · ${game.fruit.title}", TypeScale.eyebrow, Ink.muted)
                TokenText(breakableTitle(game.title), TypeScale.titleXl, Ink.ink, maxLines = 4, autoShrink = true)
            }
        }
        launcher.durianMissingParent(game)?.let { parent ->
            TokenText("Needs $parent in Durian/games", TypeScale.bodyS, Ink.muted, Modifier.tag("game.needsParent"))
        }
        val encrypted = launcher.kumquatInfo(game)?.encrypted == true

        PrimaryButton(
            if (record.lastPlayed == null) "Play" else "Continue",
            {
                close()
                launcher.play(game)
            },
            Modifier.tag("game.continue"),
            height = 56f,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
            SecondaryButton(
                "Saves · $savesCount",
                { ui.present(LauncherSheet.Saves(game)) },
                Modifier.weight(1f).tag("game.saves"),
                fullWidth = true,
                enabled = states != null,
            )
            SecondaryButton(
                "Settings…",
                { ui.present(LauncherSheet.GameSettings(game)) },
                Modifier.weight(1f).tag("game.settings"),
                fullWidth = true,
            )
        }
        LinkButton("Remove", { ui.present(LauncherSheet.Remove(game)) }, Modifier.tag("game.remove"))

        val facts = buildList<@Composable () -> Unit> {
            add { FactRow("Last played", RelativeDay.string(record.lastPlayedInstant)) }
            add { FactRow("Play time", RelativeDay.playTime(record.playSeconds)) }
            add { FactRow("File", breakablePath(game.relativePath), data = true) }
            add { FactRow("Controls", "Touch · or a controller when connected") }
            // Kumquat: listed so it doesn't vanish, but it can't run (UI-SPEC 20).
            if (encrypted) add { FactRow("Status", "Encrypted. Kumquat plays decrypted games only.") }
            if (game.fruit == Fruit.STARFRUIT) add { FactRow("Pak", launcher.prefs.n64Pak(game.relativePath).label) }
            if (game.fruit == Fruit.OLIVE) {
                if (store.isColor(game)) {
                    add { FactRow("Colours", "Game Boy Color · its own colours") }
                } else {
                    add {
                        val palette = launcher.prefs.palette(game.relativePath)
                        FactRow("Palette") {
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s8.dp), verticalAlignment = Alignment.CenterVertically) {
                                PaletteSwatch(palette, Modifier.size(48.dp, 14.dp))
                                TokenText(palette.title, TypeScale.bodyS, Ink.ink)
                            }
                        }
                    }
                }
            }
            add {
                FactRow("Fruit") {
                    Box(
                        Modifier
                            .heightIn(min = Control.c44.dp)
                            .clickable(role = Role.Button) { ui.openFruitLibrary(game.fruit) }
                            .tag("game.openLibrary"),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        TokenText("${game.fruit.title} · Library ›", TypeScale.ui, Ink.ink, underline = true)
                    }
                }
            }
        }
        FactGrid(facts)
    }
}

/** Saves · N: the four state slots (tap to load, long press to delete) and the battery save. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SavesSheet(game: Game, launcher: GameLauncher, load: (Int) -> Unit) {
    val states = launcher.states(game) ?: return
    val saveGame = launcher.saveGame(game)
    var version by remember { mutableIntStateOf(0) }
    val slots = remember(version) { states.allInfo() }
    var menuSlot by remember { mutableStateOf<Int?>(null) }
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.s20.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.s16.dp),
    ) {
        TokenText("Saves", TypeScale.titleM, Ink.shelfInk)
        for (row in (1..SLOT_COUNT).chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
                for (slot in row) {
                    val info = slots[slot - 1]
                    Box(Modifier.weight(1f)) {
                        StateSlotTile(
                            slot,
                            game.slotAspect,
                            rememberPng(info?.thumbnail, info?.savedAt),
                            info?.let { slotTime(it.savedAt) },
                            selected = false,
                            modifier = Modifier
                                .combinedClickable(
                                    onClick = { if (info != null) load(slot) },
                                    onLongClick = { if (info != null) menuSlot = slot },
                                )
                                .tag("saves.slot.$slot"),
                        )
                        DropdownMenu(menuSlot == slot, { menuSlot = null }, containerColor = Ink.shelf) {
                            DropdownMenuItem(
                                text = { TokenText("Load state $slot", TypeScale.ui, Ink.shelfInk) },
                                onClick = {
                                    menuSlot = null
                                    load(slot)
                                },
                            )
                            DropdownMenuItem(
                                text = { TokenText("Delete state $slot", TypeScale.ui, Ink.shelfSeed) },
                                onClick = {
                                    menuSlot = null
                                    states.delete(slot)
                                    version++
                                },
                                modifier = Modifier.tag("saves.delete.$slot"),
                            )
                        }
                    }
                }
            }
        }
        FactRow(
            "Battery save",
            if (saveGame.saveFile.isFile) "${saveGame.saveFile.name}, beside the game" else "none yet",
            onShelf = true,
        )
        if (game.fruit == Fruit.STARFRUIT) {
            FactRow(
                "Controller Pak",
                if (saveGame.controllerPakFile.isFile) "${saveGame.controllerPakFile.name}, beside the game" else "none yet",
                onShelf = true,
            )
        }
    }
}

/** Per-game settings: Integer/Fill override and, for NES, cheat codes; for Kiwi, the 6-button pad. */
@Composable
fun GameSettingsSheet(game: Game, launcher: GameLauncher) {
    val prefs = launcher.prefs
    prefs.version
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.s16.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.s16.dp),
    ) {
        TokenText("Settings", TypeScale.titleM, Ink.ink)
        TokenText(game.title, TypeScale.dataS, Ink.muted)
        Column {
            Eyebrow("Screen", Modifier.padding(bottom = Spacing.s8.dp))
            val current = prefs.scaleModeOverride(game.relativePath)
            for ((mode, label) in listOf(null to "Use the default", ScaleMode.INTEGER to "Integer", ScaleMode.FILL to "Fill")) {
                RadioRow(label, current == mode, { prefs.setScaleModeOverride(game.relativePath, mode) }, Modifier.tag("gameSettings.scale.${mode?.id ?: "default"}"))
                Rule()
            }
        }
        if (game.fruit == Fruit.DURIAN) {
            val machine = prefs.durianMachine(game.relativePath)
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s8.dp)) {
                Eyebrow("Machine")
                SegmentedControl(
                    listOf(false to "MVS", true to "AES"),
                    machine.aes,
                    { prefs.setDurianMachine(game.relativePath, machine.copy(aes = it)) },
                    Modifier.tag("gameSettings.system"),
                )
                SegmentedControl(
                    DurianRegion.entries.map { it to it.title },
                    machine.region,
                    { prefs.setDurianMachine(game.relativePath, machine.copy(region = it)) },
                    Modifier.tag("gameSettings.region"),
                )
                ToggleRow(
                    "Free play",
                    machine.freePlay,
                    { prefs.setDurianMachine(game.relativePath, machine.copy(freePlay = it)) },
                    Modifier.tag("gameSettings.freePlay"),
                )
                TokenText(
                    "An MVS is the arcade board (coins, attract mode); an AES the home console. The " +
                        "region picks the game's language. Applied the next time the game starts.",
                    TypeScale.bodyS,
                    Ink.muted,
                )
            }
        }
        if (game.fruit == Fruit.KIWI) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s8.dp)) {
                Eyebrow("Controller")
                ToggleRow(
                    "6-button pad",
                    prefs.sixButton(game.relativePath),
                    { prefs.setSixButton(game.relativePath, it) },
                    Modifier.tag("gameSettings.sixButton"),
                )
                TokenText(
                    "The Avenue Pad 6 adds III to VI. Only for games made for it; others can misread it. " +
                        "Applied the next time the game starts.",
                    TypeScale.bodyS,
                    Ink.muted,
                )
            }
        }
        if (game.fruit == Fruit.STARFRUIT) {
            Column {
                Eyebrow("Controller pak", Modifier.padding(bottom = Spacing.s8.dp))
                val current = prefs.n64Pak(game.relativePath)
                for (pak in listOf(N64Pak.CONTROLLER, N64Pak.RUMBLE, N64Pak.NONE)) {
                    RadioRow(pak.label, current == pak, { prefs.setN64Pak(game.relativePath, pak) }, Modifier.tag("gameSettings.pak.${pak.key}"))
                    Rule()
                }
                TokenText(
                    "The Controller Pak keeps saves for games that use one; the Rumble Pak shakes the " +
                        "controller, or the phone. Applied the next time the game starts.",
                    TypeScale.bodyS,
                    Ink.muted,
                    Modifier.padding(top = Spacing.s8.dp),
                )
            }
        }
        if (game.fruit == Fruit.CRABAPPLE) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s8.dp)) {
                Eyebrow("Cheats")
                var text by remember { mutableStateOf(prefs.cheatsText(game.relativePath)) }
                BasicTextField(
                    text,
                    {
                        text = it.uppercase()
                        prefs.setCheatsText(game.relativePath, text)
                    },
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp)
                        .border(Border.control.dp, Ink.ink)
                        .padding(Spacing.s10.dp)
                        .tag("gameSettings.cheats"),
                    textStyle = TypeScale.data.style().copy(color = Ink.ink),
                    cursorBrush = SolidColor(Ink.ink),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                )
                TokenText(
                    "One Game Genie code (6 or 8 letters), AAAA:VV or AAAA?CC:VV per line. Applied the next time the game starts.",
                    TypeScale.bodyS,
                    Ink.muted,
                )
            }
        }
        Spacer(Modifier.height(Spacing.s8.dp))
    }
}

/** Remove… (UI-SPEC 3.2): the ROM, with "Also delete saves and states" off by default. */
@Composable
fun RemoveSheet(game: Game, launcher: GameLauncher, close: () -> Unit, removed: () -> Unit) {
    var alsoSaves by remember { mutableStateOf(false) }
    Column(
        Modifier.padding(horizontal = Spacing.s20.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.s16.dp),
    ) {
        TokenText("Remove ${game.title}?", TypeScale.titleM, Ink.ink)
        TokenText("The game file is deleted from Fruit Basket.", TypeScale.body, Ink.muted)
        ToggleRow("Also delete saves and states", alsoSaves, { alsoSaves = it }, Modifier.tag("remove.alsoSaves"))
        PrimaryButton(
            "Remove",
            {
                launcher.remove(game, alsoSaves)
                close()
                removed()
            },
            Modifier.tag("remove.confirm"),
        )
        LinkButton("Cancel", close, Modifier.tag("remove.cancel"))
    }
}

/**
 * Sort and view (UI-SPEC 3.3): sort radios, Covers/List, then "Show N games". The Show toggles
 * need compatibility and dump lists the app doesn't carry, so they're left out (as on iOS).
 */
@Composable
fun SortSheet(launcher: GameLauncher, close: () -> Unit) {
    val prefs = launcher.prefs
    prefs.version
    val count = LibraryQuery(prefs.filter, "", prefs.sort, prefs.hiddenFruits).apply(launcher.games, launcher::record).size
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.s16.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.s20.dp),
    ) {
        TokenText("Sort and view", TypeScale.titleM, Ink.ink)
        Column {
            Eyebrow("Sort", Modifier.padding(bottom = Spacing.s8.dp))
            for (option in LibrarySort.entries) {
                RadioRow(option.label, prefs.sort == option, { prefs.sort = option }, Modifier.tag("sort.${option.id}"))
                Rule()
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s8.dp)) {
            Eyebrow("View")
            SegmentedControl(
                LibraryLayout.entries.map { it to it.label },
                prefs.layout,
                { prefs.layout = it },
                Modifier.tag("sort.layout"),
            )
        }
        PrimaryButton("Show ${counted(count, "game")}", close, Modifier.tag("sort.show"))
    }
}
