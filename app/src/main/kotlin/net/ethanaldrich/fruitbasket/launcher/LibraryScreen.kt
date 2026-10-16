package net.ethanaldrich.fruitbasket.launcher

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import net.ethanaldrich.fruitbasket.R
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.library.LibraryLayout
import net.ethanaldrich.fruitbasket.library.LibraryQuery
import net.ethanaldrich.fruitbasket.library.RelativeDay
import net.ethanaldrich.fruitbasket.storage.Game
import net.ethanaldrich.fruitbasket.theme.Border
import net.ethanaldrich.fruitbasket.theme.Control
import net.ethanaldrich.fruitbasket.theme.Ink
import net.ethanaldrich.fruitbasket.theme.LocalNight
import net.ethanaldrich.fruitbasket.theme.Spacing
import net.ethanaldrich.fruitbasket.theme.TypeScale
import net.ethanaldrich.fruitbasket.theme.style
import net.ethanaldrich.fruitbasket.ui.breakableTitle
import net.ethanaldrich.fruitbasket.ui.ChipOption
import net.ethanaldrich.fruitbasket.ui.ChipRow
import net.ethanaldrich.fruitbasket.ui.CoverView
import net.ethanaldrich.fruitbasket.ui.Glyph
import net.ethanaldrich.fruitbasket.ui.GlyphIcon
import net.ethanaldrich.fruitbasket.ui.LinkButton
import net.ethanaldrich.fruitbasket.ui.Rule
import net.ethanaldrich.fruitbasket.ui.TokenText
import net.ethanaldrich.fruitbasket.ui.bottomRule
import net.ethanaldrich.fruitbasket.ui.rememberPng
import net.ethanaldrich.fruitbasket.ui.tag

/**
 * Library (UI-SPEC 3.1): header with the lockup and Find, filter chips (filter in place),
 * Continue card, "All games · N" with the Sort and view link, and the cover grid or list. With no
 * games at all it shows First run (3.4).
 */
@Composable
fun LibraryScreen(launcher: GameLauncher, ui: LauncherUi) {
    if (launcher.games.isEmpty()) {
        FirstRunScreen(launcher, ui)
        return
    }
    val prefs = launcher.prefs
    prefs.version // follow Sort and view, chips and Show in Library
    var searching by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    val query = LibraryQuery(prefs.filter, search, prefs.sort, prefs.hiddenFruits)
    val all = launcher.games
    val games = query.apply(all, launcher::record)
    val (count, byFruit) = query.counts(all)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = maxOf(2, ((maxWidth.value - 2 * Spacing.s16 + Spacing.s16) / (150 + Spacing.s16)).toInt())
        LazyColumn(
            Modifier.fillMaxSize().tag("library.list"),
            verticalArrangement = Arrangement.spacedBy(Spacing.s26.dp),
        ) {
            item {
                Column(Modifier.padding(horizontal = Spacing.s16.dp), verticalArrangement = Arrangement.spacedBy(Spacing.s26.dp)) {
                    Header(searching, search, onSearch = { search = it }, onToggle = {
                        searching = !searching
                        if (!searching) search = ""
                    })
                    val options = listOf(ChipOption<Fruit?>(null, "All", count)) +
                        Fruit.entries.filter { it !in prefs.hiddenFruits }.map { ChipOption<Fruit?>(it, it.title, byFruit[it] ?: 0) }
                    ChipRow(options, prefs.filter, { prefs.filter = it }, Modifier.tag("library.chips"), tagPrefix = "library.chip")
                    if (search.isEmpty()) {
                        query.continueGame(all, launcher::record)?.let { game ->
                            ContinueCard(game, launcher) { launcher.play(game) }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TokenText("All games · ${games.size}", TypeScale.section, Ink.ink, Modifier.weight(1f))
                        LinkButton("${prefs.sort.label} · ${prefs.layout.label}", { ui.present(LauncherSheet.Sort) }, Modifier.tag("library.sortLink"))
                    }
                    if (games.isEmpty()) {
                        TokenText(if (search.isEmpty()) "No games here yet." else "Nothing matches “$search”.", TypeScale.body, Ink.muted)
                    }
                }
            }
            if (prefs.layout == LibraryLayout.COVERS) {
                items(games.chunked(columns), key = { row -> row.first().file.path }) { row ->
                    Row(
                        Modifier.padding(horizontal = Spacing.s16.dp),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.s16.dp),
                    ) {
                        for (game in row) CoverTile(game, launcher, ui, Modifier.weight(1f))
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            } else {
                item {
                    Column(Modifier.padding(horizontal = Spacing.s16.dp)) {
                        for (game in games) {
                            ListRow(game, launcher, ui)
                            Rule()
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(Spacing.s2.dp)) }
        }
    }
}

@Composable
private fun Header(searching: Boolean, search: String, onSearch: (String) -> Unit, onToggle: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .bottomRule(Ink.ink, Border.heavy)
            .padding(top = Spacing.s8.dp, bottom = (Spacing.s12 + Border.heavy).dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.s12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painterResource(if (LocalNight.current) R.drawable.lockup_night else R.drawable.lockup),
                contentDescription = "Fruit Basket",
                modifier = Modifier.height(30.dp),
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .size(Control.c44.dp)
                    .border(Border.strong.dp, Ink.ink)
                    .clickable(role = Role.Button, onClick = onToggle)
                    .semantics { contentDescription = if (searching) "Close Find" else "Find" }
                    .tag("library.find"),
                contentAlignment = Alignment.Center,
            ) {
                GlyphIcon(if (searching) Glyph.CLOSE else Glyph.FIND, Ink.ink, size = 17.dp)
            }
        }
        if (searching) FindField(search, onSearch, "Title, fruit, console or .ext", Modifier.tag("library.search"))
    }
}

/** A find field: find-style text over a 2 dp ink rule. */
@Composable
fun FindField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val ink = Ink.ink
    BasicTextField(
        value,
        onChange,
        modifier
            .fillMaxWidth()
            .bottomRule(ink, Border.strong)
            .padding(vertical = Spacing.s8.dp),
        textStyle = TypeScale.find.style().copy(color = ink),
        singleLine = true,
        cursorBrush = SolidColor(ink),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) TokenText(placeholder, TypeScale.find, Ink.muted)
                inner()
            }
        },
    )
}

/** "not played yet", or the last-played day. */
fun caption(launcher: GameLauncher, game: Game): String {
    val instant = launcher.record(game).lastPlayedInstant
    return if (instant == null) "not played yet" else RelativeDay.string(instant)
}

/** A tile: tap opens the Game sheet; long press offers Play and Remove… */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CoverTile(game: Game, launcher: GameLauncher, ui: LauncherUi, modifier: Modifier) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 226.dp)
                .combinedClickable(onClick = { ui.present(LauncherSheet.GameDetails(game)) }, onLongClick = { menu = true })
                .semantics { contentDescription = "${game.title}, ${game.fruit.title}, ${caption(launcher, game)}" }
                .tag("library.cover.${game.title}"),
            verticalArrangement = Arrangement.spacedBy(Spacing.s8.dp),
        ) {
            CoverView(
                game,
                rememberPng(launcher.cover(game), launcher.indexVersion),
                Modifier.fillMaxWidth().height(190.dp),
                system = launcher.store.systemLabel(game),
            )
            TokenText(game.title, TypeScale.nameXs, Ink.ink, maxLines = 1)
            TokenText(caption(launcher, game), TypeScale.dataS, Ink.muted, maxLines = 2)
        }
        GameMenu(menu, { menu = false }, game, launcher, ui)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListRow(game: Game, launcher: GameLauncher, ui: LauncherUi) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .combinedClickable(onClick = { ui.present(LauncherSheet.GameDetails(game)) }, onLongClick = { menu = true })
                .tag("library.row.${game.title}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s14.dp),
        ) {
            CoverView(game, rememberPng(launcher.cover(game), launcher.indexVersion), Modifier.size(40.dp, 52.dp), compact = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TokenText(game.title, TypeScale.nameS, Ink.ink, maxLines = 1)
                TokenText("${game.fruit.title} · ${caption(launcher, game)}", TypeScale.dataS, Ink.muted, maxLines = 1)
            }
        }
        GameMenu(menu, { menu = false }, game, launcher, ui)
    }
}

/** The long-press menu: Play, Remove… */
@Composable
private fun GameMenu(expanded: Boolean, close: () -> Unit, game: Game, launcher: GameLauncher, ui: LauncherUi) {
    DropdownMenu(expanded, close, containerColor = Ink.panel) {
        DropdownMenuItem(
            text = { TokenText("Play", TypeScale.ui, Ink.ink) },
            onClick = {
                close()
                launcher.play(game)
            },
            modifier = Modifier.tag("menu.play"),
        )
        DropdownMenuItem(
            text = { TokenText("Remove…", TypeScale.ui, Ink.seed) },
            onClick = {
                close()
                ui.present(LauncherSheet.Remove(game))
            },
            modifier = Modifier.tag("menu.remove"),
        )
    }
}

/**
 * "Continue" card (UI-SPEC 3.1): panel fill, 2 dp border, 52x64 cover, title, fruit · when,
 * and a 48 dp play button. The card and the button both resume the game.
 */
@Composable
private fun ContinueCard(game: Game, launcher: GameLauncher, play: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
        TokenText("Continue", TypeScale.section, Ink.ink)
        Row(
            Modifier
                .fillMaxWidth()
                .background(Ink.panel)
                .border(Border.strong.dp, Ink.ink)
                .clickable(role = Role.Button, onClick = play)
                .semantics { contentDescription = "Continue ${game.title}" }
                .tag("library.continue")
                .padding(Spacing.s12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s14.dp),
        ) {
            CoverView(game, rememberPng(launcher.cover(game), launcher.indexVersion), Modifier.size(52.dp, 64.dp), compact = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TokenText("Last played", TypeScale.fieldLabel, Ink.muted)
                TokenText(breakableTitle(game.title), TypeScale.nameS, Ink.ink, maxLines = 2)
                TokenText("${game.fruit.title} · ${RelativeDay.string(launcher.record(game).lastPlayedInstant)}", TypeScale.dataS, Ink.muted)
            }
            Box(Modifier.size(48.dp).background(Ink.ink), contentAlignment = Alignment.Center) {
                GlyphIcon(Glyph.PLAY, Ink.bg, size = 18.dp)
            }
        }
    }
}
