package net.ethanaldrich.fruitbasket.play

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import net.ethanaldrich.fruitbasket.core.ConsoleSwitch
import net.ethanaldrich.fruitbasket.core.DmgPalette
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.core.PixelAspect
import net.ethanaldrich.fruitbasket.emulation.PlaySession
import net.ethanaldrich.fruitbasket.launcher.slotTime
import net.ethanaldrich.fruitbasket.render.ScaleMode
import net.ethanaldrich.fruitbasket.render.ScreenArrangement
import net.ethanaldrich.fruitbasket.storage.Prefs
import net.ethanaldrich.fruitbasket.storage.StateStore.Companion.SLOT_COUNT
import net.ethanaldrich.fruitbasket.theme.Border
import net.ethanaldrich.fruitbasket.theme.Control
import net.ethanaldrich.fruitbasket.theme.Ink
import net.ethanaldrich.fruitbasket.theme.Spacing
import net.ethanaldrich.fruitbasket.theme.TypeScale
import net.ethanaldrich.fruitbasket.theme.TypeScaleExtra
import net.ethanaldrich.fruitbasket.ui.LinkButton
import net.ethanaldrich.fruitbasket.ui.PaletteSwatch
import net.ethanaldrich.fruitbasket.ui.PrimaryButton
import net.ethanaldrich.fruitbasket.ui.SecondaryButton
import net.ethanaldrich.fruitbasket.ui.SegmentedControl
import net.ethanaldrich.fruitbasket.ui.StateSlotTile
import net.ethanaldrich.fruitbasket.ui.ToggleRow
import net.ethanaldrich.fruitbasket.ui.TokenText
import net.ethanaldrich.fruitbasket.ui.rememberPng
import net.ethanaldrich.fruitbasket.ui.slotAspect
import net.ethanaldrich.fruitbasket.ui.tag

/**
 * The portrait sheet's height: 600 dp with the palette, Aspect/Cartridge, (Pear) Screens or
 * (Coconut) Console rows, else 520.
 */
fun pauseSheetHeight(session: PlaySession): Float =
    if (session.paletteApplies || session.fruit == Fruit.MULBERRY || session.fruit == Fruit.PEAR || session.fruit == Fruit.COCONUT || session.fruit == Fruit.KIWI || session.fruit == Fruit.CHERRY || session.discs.size > 1) 600f else 520f

/**
 * Pause (UI-SPEC 4.3 portrait sheet content, 4.4 landscape side panel), always on the dark
 * shelf. iOS `PauseView`.
 */
@Composable
fun PauseView(
    session: PlaySession,
    landscape: Boolean,
    resume: () -> Unit,
    quit: () -> Unit,
    showControls: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // "Load state…" puts the slots into pick-to-load mode.
    var picking by remember { mutableStateOf(false) }
    // Olive: whether a palette pick applies to every Game Boy game (default) or this one.
    var paletteEveryGame by remember { mutableStateOf(true) }

    fun tap(slot: Int) {
        session.selectedSlot = slot
        if (picking && session.slotInfo(slot) != null) {
            picking = false
            session.loadState(slot)
            resume()
        }
    }

    @Composable
    fun Actions(height: Float) = ActionButtons(session, height, picking, { picking = !picking }, resume, showControls)

    if (landscape) {
        Row(
            modifier.verticalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s18.dp),
        ) {
            Column(Modifier.width(176.dp), verticalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
                Title(session.fruit)
                PrimaryButton("Resume", resume, Modifier.tag("pause.resume"), height = 48f, onShelf = true)
                Actions(Control.c44)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.s12.dp)) {
                SlotGrid(session, columns = 2, picking = picking, tap = ::tap)
                if (session.fruit == Fruit.CHERRY) StatesRestoreSaveLine()
                if (session.paletteApplies) PaletteRow(session, 16f, paletteEveryGame) { paletteEveryGame = it }
                ScreenControl(session, Control.c36)
                if (session.aspectApplies) AspectControl(session, Control.c36)
                if (session.screens.size > 1) ScreensControl(session, Control.c36)
                if (session.discs.size > 1) DiscControl(session, Control.c36, resume)
                if (session.fruit == Fruit.COCONUT) ConsoleRow(session, Control.c36)
                if (session.fruit == Fruit.MULBERRY) CartridgeRow(session)
                Footer(session, quit)
            }
        }
    } else {
        Column(
            modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.s16.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.s14.dp),
        ) {
            Title(session.fruit)
            PrimaryButton("Resume", resume, Modifier.tag("pause.resume"), onShelf = true)
            Actions(48f)
            SlotGrid(session, columns = 4, picking = picking, tap = ::tap)
            if (session.fruit == Fruit.CHERRY) StatesRestoreSaveLine()
            if (session.paletteApplies) PaletteRow(session, 22f, paletteEveryGame) { paletteEveryGame = it }
            ScreenControl(session, Control.c40)
            if (session.aspectApplies) AspectControl(session, Control.c40)
            if (session.screens.size > 1) ScreensControl(session, Control.c40)
            if (session.discs.size > 1) DiscControl(session, Control.c40, resume)
            if (session.fruit == Fruit.COCONUT) ConsoleRow(session, Control.c40)
            if (session.fruit == Fruit.MULBERRY) CartridgeRow(session)
            Footer(session, quit)
        }
    }
}

@Composable
private fun Title(fruit: Fruit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s8.dp)) {
        TokenText(fruit.title.uppercase(), TypeScaleExtra.pause, Ink.shelfInk)
        TokenText("No.${fruit.number}", TypeScaleExtra.pause, Ink.shelfSeed)
    }
}

/** Save state, Load state…, Fast forward 2× / Rewind / Close lid, Controls… in a 2×2 grid (or a column). */
@Composable
private fun ActionButtons(
    session: PlaySession,
    height: Float,
    picking: Boolean,
    togglePicking: () -> Unit,
    resume: () -> Unit,
    showControls: () -> Unit,
) {
    val save: @Composable (Modifier) -> Unit = { m ->
        SecondaryButton(
            "Save state",
            {
                session.saveState(session.selectedSlot)
                resume() // the Saved toast shows over the running game (UI-SPEC 4.5)
            },
            m.tag("pause.save"),
            height = height, fullWidth = true, onShelf = true,
        )
    }
    val load: @Composable (Modifier) -> Unit = { m ->
        SecondaryButton(
            if (picking) "Pick a state" else "Load state…",
            togglePicking,
            m.tag("pause.load"),
            height = height, fullWidth = true, onShelf = true, isOn = picking,
            enabled = session.slots.any { it != null },
        )
    }
    val speed: @Composable (Modifier) -> Unit = { m ->
        if (session.fruit == Fruit.CRABAPPLE) {
            SecondaryButton(
                "Rewind", { session.enableRewind(!session.rewindEnabled) }, m.tag("pause.rewind"),
                height = height, fullWidth = true, onShelf = true, isOn = session.rewindEnabled,
            )
        } else if (session.fruit == Fruit.PEAR) {
            // The DS hinge, as a player action (CORE-ABI v1.2 set_lid). Games that support it
            // sleep while it's shut. No fast-forward or rewind for DS (UI-SPEC 13).
            SecondaryButton(
                if (session.lidClosed) "Open lid" else "Close lid", { session.setLid(!session.lidClosed) },
                m.tag("pause.lid"),
                height = height, fullWidth = true, onShelf = true, isOn = session.lidClosed,
            )
        } else {
            SecondaryButton(
                "Fast forward 2×", session::toggleFastForward, m.tag("pause.fastForward"),
                height = height, fullWidth = true, onShelf = true, isOn = session.fastForward,
            )
        }
    }
    val controls: @Composable (Modifier) -> Unit = { m ->
        SecondaryButton("Controls…", showControls, m.tag("pause.controls"), height = height, fullWidth = true, onShelf = true)
    }
    if (height >= 48f) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
                save(Modifier.weight(1f))
                load(Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
                speed(Modifier.weight(1f))
                controls(Modifier.weight(1f))
            }
        }
    } else {
        for (b in listOf(save, load, speed, controls)) b(Modifier)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SlotGrid(session: PlaySession, columns: Int, picking: Boolean, tap: (Int) -> Unit) {
    var menuSlot by remember { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
        for (row in (1..SLOT_COUNT).chunked(columns)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
                for (slot in row) {
                    val info = session.slotInfo(slot)
                    Box(Modifier.weight(1f)) {
                        StateSlotTile(
                            slot,
                            session.game.slotAspect,
                            rememberPng(info?.thumbnail, info?.savedAt),
                            info?.let { slotTime(it.savedAt) },
                            selected = slot == session.selectedSlot,
                            modifier = Modifier
                                .combinedClickable(
                                    role = Role.Button,
                                    onClick = { tap(slot) },
                                    onLongClick = { if (info != null) menuSlot = slot },
                                    onClickLabel = if (picking && info != null) "Load this state" else "Use this slot",
                                )
                                .tag("pause.slot.$slot"),
                        )
                        DropdownMenu(menuSlot == slot, { menuSlot = null }, containerColor = Ink.shelf) {
                            DropdownMenuItem(
                                text = { TokenText("Delete state $slot", TypeScale.ui, Ink.shelfSeed) },
                                onClick = {
                                    menuSlot = null
                                    session.deleteState(slot)
                                },
                                modifier = Modifier.tag("pause.delete.$slot"),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Cherry: a state carries the cartridge's RAM, so loading one rolls the battery save back (UI-SPEC 17). */
@Composable
private fun StatesRestoreSaveLine() {
    TokenText(
        "Loading a state also restores the game's save from that moment.",
        TypeScale.dataS,
        Ink.shelfMuted,
        Modifier.tag("pause.statesRestoreSave"),
    )
}

/** Olive-Pause: the four palettes as swatch radios, and the scope. */
@Composable
private fun PaletteRow(session: PlaySession, swatchHeight: Float, everyGame: Boolean, setEveryGame: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s8.dp)) {
            TokenText("Palette", TypeScale.eyebrow, Ink.shelfMuted)
            TokenText("game boy games only", TypeScale.dataS, Ink.shelfMuted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s8.dp)) {
            for (palette in DmgPalette.entries) {
                val selected = session.palette == palette
                Column(
                    Modifier
                        .weight(1f)
                        .border(if (selected) Border.strong.dp else Border.hairline.dp, if (selected) Ink.shelfInk else Ink.shelfRule)
                        .clickable(role = Role.RadioButton) { session.choosePalette(palette, everyGame) }
                        .padding(Spacing.s6.dp)
                        .tag("pause.palette.${palette.id}"),
                    verticalArrangement = Arrangement.spacedBy(Spacing.s6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PaletteSwatch(palette, Modifier.fillMaxWidth().height(swatchHeight.dp))
                    TokenText(palette.title, TypeScale.buttonS, if (selected) Ink.shelfInk else Ink.shelfMuted, maxLines = 1)
                }
            }
        }
        ToggleRow("Use for every Game Boy game", everyGame, setEveryGame, Modifier.tag("pause.palette.everyGame"), onShelf = true)
    }
}

@Composable
private fun ScreenControl(session: PlaySession, height: Float) {
    SegmentedControl(
        listOf(
            ScaleMode.INTEGER to (if (session.scale > 0) "Integer · ${session.scale}×" else "Integer"),
            ScaleMode.FILL to "Fill",
        ),
        session.mode,
        { session.mode = it },
        Modifier.tag("pause.screen"),
        height = height,
        onShelf = true,
    )
}

/** Mulberry-Pause: 8:7 or 4:3 · TV (the Settings default too); Kiwi's Square or TV (its own, Pause only). */
@Composable
private fun AspectControl(session: PlaySession, height: Float) {
    SegmentedControl(
        PixelAspect.entries.map { it to it.title(session.fruit) },
        session.aspect,
        session::chooseAspect,
        Modifier.tag("pause.aspect"),
        height = height,
        onShelf = true,
    )
}

/**
 * Pear: how landscape shows the two DS screens, Top large or Side by side. Portrait always stacks
 * them, so the row says it's for landscape.
 */
@Composable
private fun ScreensControl(session: PlaySession, height: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s6.dp)) {
        TokenText("Screens in landscape", TypeScale.eyebrow, Ink.shelfMuted)
        SegmentedControl(
            ScreenArrangement.LANDSCAPE_CHOICES.map { it to it.title },
            session.landscapeScreens,
            session::chooseLandscapeScreens,
            Modifier.tag("pause.screens"),
            height = height,
            onShelf = true,
        )
    }
}

/**
 * Fig, multi-disc games only: "Swap disc…" opens the list of discs with the inserted one marked.
 * Picking one swaps it and resumes; the core holds the lid open for 60 frames first, so the new
 * disc is read once the game runs again (UI-SPEC §14).
 */
@Composable
private fun DiscControl(session: PlaySession, height: Float, resume: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s6.dp)) {
        SecondaryButton(
            "Swap disc…", { open = !open }, Modifier.tag("pause.swapDisc"),
            height = height, fullWidth = true, onShelf = true, isOn = open,
        )
        if (open) {
            session.discs.forEachIndexed { i, disc ->
                val current = i == session.discIndex
                SecondaryButton(
                    if (current) "${disc.label} · in" else disc.label,
                    {
                        open = false
                        session.swapDisc(i)
                        resume()
                    },
                    Modifier.tag("pause.disc.$i"),
                    // The inserted disc is marked and disabled (UI-SPEC 14).
                    height = height, fullWidth = true, onShelf = true, isOn = current, enabled = !current,
                )
            }
        }
    }
}

/**
 * Coconut: the 2600's difficulty and TV TYPE switches as three toggles (UI-SPEC 15). Each tap
 * flips its switch in the core; the label shows the position (B / A, Colour / B&W).
 */
@Composable
private fun ConsoleRow(session: PlaySession, height: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s6.dp)) {
        TokenText("Console", TypeScale.eyebrow, Ink.shelfMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s8.dp)) {
            for (switch in ConsoleSwitch.entries) {
                val on = switch in session.consoleSwitches
                SecondaryButton(
                    if (on) switch.on else switch.off,
                    { session.flipSwitch(switch) },
                    Modifier.weight(1f).tag("pause.console.${switch.id}"),
                    height = height, fullWidth = true, onShelf = true, isOn = on,
                )
            }
        }
    }
}

/** Mulberry-Desk-Pause: "Cartridge  [CHIP] · battery save". */
@Composable
private fun CartridgeRow(session: PlaySession) {
    Row(Modifier.fillMaxWidth().tag("pause.cartridge"), verticalAlignment = Alignment.CenterVertically) {
        TokenText("Cartridge", TypeScale.eyebrow, Ink.shelfMuted, Modifier.weight(1f))
        TokenText(session.cartridgeLine, TypeScale.dataS, Ink.shelfInk)
    }
}

@Composable
private fun Footer(session: PlaySession, quit: () -> Unit) {
    // A gap between the link and the save line, which takes the rest of the row, right-aligned,
    // and wraps there in the narrow landscape panel ("saves on the memory stick").
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s12.dp)) {
        LinkButton("Quit to library", quit, Modifier.tag("pause.quit"), onShelf = true)
        Box(Modifier.weight(1f).tag("pause.saveLine"), contentAlignment = Alignment.CenterEnd) {
            // Mulberry's Cartridge row already says "no battery save"; don't repeat it here.
            if (session.hasBatterySave || session.fruit != Fruit.MULBERRY) SaveLine(session)
        }
    }
}

@Composable
private fun SaveLine(session: PlaySession) {
    TokenText(
        when {
            // A PSP game saves to the memory stick, never to a .sav (UI-SPEC 20).
            session.fruit == Fruit.KUMQUAT -> "saves on the memory stick"
            // Whichever the game wrote last, the cartridge's chip or the Controller Pak (UI-SPEC 21).
            session.fruit == Fruit.STARFRUIT -> session.lastWritten?.let { ".$it written" }
                ?: if (session.hasBatterySave) ".sav written" else "no battery save"
            session.hasBatterySave -> ".${session.fruit.saveExtension} written"
            else -> "no battery save"
        },
        TypeScale.dataS,
        Ink.shelfMuted,
    )
}

/** Controls… (UI-SPEC 4.3): Turbo for NES, touch-control opacity and haptics. */
@Composable
fun ControlsSettings(session: PlaySession, prefs: Prefs?, modifier: Modifier = Modifier) {
    prefs?.version
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.s16.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.s8.dp),
    ) {
        TokenText("Controls", TypeScale.titleM, Ink.shelfInk)
        if (session.fruit == Fruit.CRABAPPLE) {
            TokenText("Turbo", TypeScale.eyebrow, Ink.shelfMuted)
            for ((bit, name) in listOf(InputMask.A to "Turbo A", InputMask.B to "Turbo B")) {
                ToggleRow(name, bit in session.turbo, { session.toggleTurbo(bit) }, Modifier.tag("controls.turbo.$name"), onShelf = true)
            }
        }
        if (prefs != null) {
            TokenText("Touch controls", TypeScale.eyebrow, Ink.shelfMuted)
            Row(Modifier.heightIn(min = Control.c46.dp), verticalAlignment = Alignment.CenterVertically) {
                TokenText("Opacity", TypeScale.ui, Ink.shelfInk, Modifier.weight(1f))
                Slider(
                    prefs.controlOpacity,
                    { prefs.controlOpacity = it },
                    Modifier.weight(1f).tag("controls.opacity"),
                    valueRange = 0.3f..1f,
                    colors = SliderDefaults.colors(thumbColor = Ink.shelfInk, activeTrackColor = Ink.shelfInk, inactiveTrackColor = Ink.shelfRule),
                )
            }
            ToggleRow("Haptics", prefs.controlHaptics, { prefs.controlHaptics = it }, Modifier.tag("controls.haptics"), onShelf = true)
        }
        Spacer(Modifier.height(Spacing.s8.dp))
    }
}

/** The landscape panel's frame: 460 dp plus the trailing inset, a 2 dp leading rule (UI-SPEC 4.4). */
fun Modifier.landscapePausePanel(trailingInset: Float): Modifier {
    val trailing = maxOf(trailingInset, Spacing.s20) + Spacing.s24
    return this
        .width((460f + trailing - 44f).dp)
        .fillMaxHeight()
        .background(Ink.shelf)
        .drawBehind { drawRect(Ink.shelfInk, size = Size(Border.strong.dp.toPx(), size.height)) }
        .padding(start = Spacing.s20.dp, top = Spacing.s16.dp, bottom = Spacing.s16.dp, end = trailing.dp)
}
