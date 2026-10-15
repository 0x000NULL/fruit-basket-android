package net.ethanaldrich.fruitbasket.launcher

import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import net.ethanaldrich.fruitbasket.BuildConfig
import net.ethanaldrich.fruitbasket.core.DmgPalette
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.PixelAspect
import net.ethanaldrich.fruitbasket.library.counted
import net.ethanaldrich.fruitbasket.render.ScaleMode
import net.ethanaldrich.fruitbasket.storage.Memstick
import net.ethanaldrich.fruitbasket.theme.AppearancePreference
import net.ethanaldrich.fruitbasket.theme.Border
import net.ethanaldrich.fruitbasket.theme.Control
import net.ethanaldrich.fruitbasket.theme.Ink
import net.ethanaldrich.fruitbasket.theme.Spacing
import net.ethanaldrich.fruitbasket.theme.TypeScale
import net.ethanaldrich.fruitbasket.ui.Eyebrow
import net.ethanaldrich.fruitbasket.ui.Glyph
import net.ethanaldrich.fruitbasket.ui.GlyphIcon
import net.ethanaldrich.fruitbasket.ui.LinkButton
import net.ethanaldrich.fruitbasket.ui.PaletteSwatch
import net.ethanaldrich.fruitbasket.ui.RadioRow
import net.ethanaldrich.fruitbasket.ui.Rule
import net.ethanaldrich.fruitbasket.ui.SegmentedControl
import net.ethanaldrich.fruitbasket.ui.ToggleRow
import net.ethanaldrich.fruitbasket.ui.TokenText
import net.ethanaldrich.fruitbasket.ui.bottomRule
import net.ethanaldrich.fruitbasket.ui.tag
import net.ethanaldrich.fruitbasket.update.UpdateRules
import net.ethanaldrich.fruitbasket.update.UpdateState
import net.ethanaldrich.fruitbasket.update.Updater

/** Settings (UI-SPEC 3.6): eyebrow group labels over `ui` rows. */
@Composable
fun SettingsScreen(launcher: GameLauncher, ui: LauncherUi) {
    val prefs = launcher.prefs
    prefs.version
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.s16.dp)
            .tag("settings"),
        verticalArrangement = Arrangement.spacedBy(Spacing.s28.dp),
    ) {
        TokenText(
            "Settings",
            TypeScale.titleL,
            Ink.ink,
            Modifier.fillMaxWidth().bottomRule(Ink.ink, Border.heavy).padding(bottom = (Spacing.s12 + Border.heavy).dp),
        )

        Group("Appearance") {
            SegmentedControl(
                AppearancePreference.entries.map { it to it.title },
                prefs.appearance,
                { prefs.appearance = it },
                Modifier.tag("settings.appearance"),
            )
        }

        Group("Play") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TokenText("Screen", TypeScale.ui, Ink.ink, Modifier.weight(1f))
                SegmentedControl(
                    listOf(ScaleMode.INTEGER to "Integer", ScaleMode.FILL to "Fill"),
                    prefs.defaultScaleMode,
                    { prefs.defaultScaleMode = it },
                    Modifier.widthIn(max = 200.dp).tag("settings.screen"),
                    height = Control.c36,
                )
            }
            Rule()
            ToggleRow("Haptics on touch controls", prefs.controlHaptics, { prefs.controlHaptics = it }, Modifier.tag("settings.haptics"))
            Rule()
            Row(Modifier.heightIn(min = Control.c46.dp), verticalAlignment = Alignment.CenterVertically) {
                TokenText("Touch-control opacity", TypeScale.ui, Ink.ink, Modifier.weight(1f))
                Slider(
                    prefs.controlOpacity,
                    { prefs.controlOpacity = it },
                    Modifier.widthIn(max = 160.dp).tag("settings.opacity"),
                    valueRange = 0.3f..1f,
                    colors = SliderDefaults.colors(thumbColor = Ink.ink, activeTrackColor = Ink.ink, inactiveTrackColor = Ink.rule),
                )
            }
            Rule()
            ToggleRow("Turbo A on (Crabapple)", prefs.turboA, { prefs.turboA = it }, Modifier.tag("settings.turboA"))
            Rule()
            ToggleRow("Turbo B on (Crabapple)", prefs.turboB, { prefs.turboB = it }, Modifier.tag("settings.turboB"))
            Rule()
            // UI-SPEC 7: 2 / Off, default 2, from the next game started.
            Row(verticalAlignment = Alignment.CenterVertically) {
                TokenText("Frame queue", TypeScale.ui, Ink.ink, Modifier.weight(1f))
                SegmentedControl(
                    listOf(true to "2", false to "Off"),
                    prefs.frameQueue,
                    { prefs.frameQueue = it },
                    Modifier.widthIn(max = 160.dp).tag("settings.frameQueue"),
                    height = Control.c36,
                )
            }
            TokenText(
                "Kumquat and Starfruit run two frames ahead of the screen so heavy scenes don't stutter. Off lowers input lag.",
                TypeScale.dataS,
                Ink.muted,
                Modifier.padding(top = Spacing.s8.dp).tag("settings.frameQueue.footer"),
            )
        }

        Group(
            "Game Boy palette (Olive)",
            footer = "Four shades for every Game Boy game. Game Boy Color games keep their own colours. A game can have its own palette from Pause.",
        ) {
            for (palette in DmgPalette.entries) {
                RadioRow(
                    palette.title,
                    prefs.everyGamePalette == palette,
                    { prefs.everyGamePalette = palette },
                    Modifier.tag("settings.palette.${palette.id}"),
                    detail = palette.blurb,
                    leading = { PaletteSwatch(palette, Modifier.size(64.dp, 20.dp)) },
                )
                Rule()
            }
        }

        Group(
            "Super Nintendo aspect (Mulberry)",
            footer = "8:7 shows every pixel square. 4:3 · TV stretches the picture by 8/7, the shape it had on a television. Pause changes it too.",
        ) {
            for (aspect in PixelAspect.entries) {
                RadioRow(aspect.settingsTitle, prefs.aspect == aspect, { prefs.aspect = aspect }, Modifier.tag("settings.aspect.${aspect.id}"))
                Rule()
            }
        }

        Group("Controllers") {
            ToggleRow(
                "Hide touch controls when a controller connects",
                prefs.hideControlsWithController,
                { prefs.hideControlsWithController = it },
                Modifier.tag("settings.hideWithController"),
            )
        }

        Group(
            "Storage",
            footer = "Games, saves and states live inside Fruit Basket's own storage. Add games with Add your games or Add games…; they're copied in. " +
                "PSP games save to one memory stick shared by every PSP game: Export saves it as a zip (ms0/PSP/SAVEDATA, as on a PSP); " +
                "Import adds a stick zip, or a zip of save folders, replacing saves with the same name.",
        ) {
            val context = LocalContext.current
            val bytes = remember(launcher.games, launcher.indexVersion) { launcher.store.root.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
            Value("Games", "${launcher.games.size}")
            Rule()
            Value("Space used", Formatter.formatShortFileSize(context, bytes))
            Rule()
            MemstickRows(launcher)
        }

        Group("About") {
            Value("Fruit Basket", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            launcher.updater?.let { updater ->
                Rule()
                ToggleRow("Check for updates", prefs.checkForUpdates, { prefs.checkForUpdates = it }, Modifier.tag("settings.updates.auto"))
                Rule()
                CheckNowRow(updater, prefs.lastUpdateCheck, openBasket = { ui.tab = LauncherTab.BASKET })
                if (BuildConfig.DEBUG && updater.config.isOverridden) {
                    Rule()
                    Value("Update list (debug)", updater.config.manifestUrl)
                }
                // Beside the rows it explains, not at the end of About.
                TokenText(
                    "With Check for updates on, Fruit Basket asks ${UpdateRules.ORIGIN.substringAfter("://")} once a day, when it " +
                        "opens and never during a game, whether a newer version is out. That check, and downloading an update " +
                        "you choose, are why it has Android's Internet permission, the one permission it asks for. Nothing " +
                        "about you or your games is sent. Updates are signed and checked before Android installs them, and " +
                        "the first one needs your OK to install apps.",
                    TypeScale.dataS,
                    Ink.muted,
                    Modifier.padding(top = Spacing.s8.dp, bottom = Spacing.s12.dp).tag("settings.updates.footer"),
                )
            }
            for (fruit in Fruit.entries) {
                Rule()
                Value("${fruit.title} core", fruit.coreVersion)
            }
            Rule()
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Control.c46.dp)
                    .clickable(role = Role.Button) { ui.showingLicences = true }
                    .tag("settings.licences"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TokenText("Licences", TypeScale.ui, Ink.ink, Modifier.weight(1f))
                GlyphIcon(Glyph.CHEVRON, Ink.muted, size = 14.dp)
            }
        }
    }
}

/**
 * Kumquat's memory stick (UI-SPEC 20, the Android difference): it lives in private storage, which
 * no file manager shows, so it's exported and imported as a zip. Both run off the main thread;
 * Import only while no game is running.
 */
@Composable
private fun MemstickRows(launcher: GameLauncher) {
    val context = LocalContext.current
    val stick = remember(launcher.store) { Memstick(launcher.store.memstickFolder) }
    var status by remember { mutableStateOf<String?>(null) }
    var saves by remember { mutableStateOf(stick.saveCount()) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        status = "exporting…"
        Thread {
            val result = try {
                val n = context.contentResolver.openOutputStream(uri)?.use { stick.export(it) } ?: -1
                if (n < 0) "couldn't export" else "exported ${counted(n, "file")}"
            } catch (e: Exception) {
                Log.e("FruitBasket", "exporting the memory stick: $e")
                "couldn't export"
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post { status = result }
        }.start()
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (launcher.playing != null) {
            status = "quit the game first"
            return@rememberLauncherForActivityResult
        }
        status = "importing…"
        Thread {
            val result = try {
                val n = stick.import { context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("can't open") }
                if (n == 0) "no saves in that zip" else "imported ${counted(n, "file")}"
            } catch (e: Exception) {
                Log.e("FruitBasket", "importing a memory stick: $e")
                "couldn't import"
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                status = result
                saves = stick.saveCount()
            }
        }.start()
    }
    Value("PSP memory stick", status ?: counted(saves, "save"))
    Rule()
    Row(Modifier.fillMaxWidth().heightIn(min = Control.c46.dp), verticalAlignment = Alignment.CenterVertically) {
        LinkButton("Export memory stick…", { export.launch("PSP memory stick.zip") }, Modifier.tag("settings.memstick.export"))
        Box(Modifier.weight(1f))
        LinkButton("Import…", { import.launch(arrayOf("application/zip", "application/octet-stream")) }, Modifier.tag("settings.memstick.import"))
    }
}

/** Check now, with what the last check found; with an update offered, it opens the Basket. */
@Composable
private fun CheckNowRow(updater: Updater, lastCheck: Long, openBasket: () -> Unit) {
    val state = updater.state
    val update = state.update
    val status = when {
        update != null -> "${update.versionName} ready · Basket"
        state is UpdateState.Checking -> "checking…"
        state is UpdateState.UpToDate -> "up to date"
        state is UpdateState.CheckFailed -> "couldn't check"
        lastCheck == 0L -> "never checked"
        else -> "checked ${DateUtils.getRelativeTimeSpanString(lastCheck, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)}".lowercase()
    }
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Control.c46.dp)
            .clickable(role = Role.Button, enabled = state !is UpdateState.Checking) { if (update != null) openBasket() else updater.check() }
            .tag("settings.updates.check"),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(Modifier.heightIn(min = Control.c46.dp), verticalAlignment = Alignment.CenterVertically) {
            TokenText("Check now", TypeScale.ui, Ink.ink, Modifier.weight(1f))
            TokenText(status, TypeScale.data, if (update != null) Ink.seed else Ink.muted, Modifier.tag("settings.updates.status"))
        }
        if (state is UpdateState.CheckFailed) {
            TokenText(state.message, TypeScale.dataS, Ink.muted, Modifier.padding(bottom = Spacing.s8.dp).tag("settings.updates.error"))
        }
    }
}

@Composable
private fun Group(title: String, footer: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s8.dp)) {
        Eyebrow(title)
        Column { content() }
        if (footer != null) TokenText(footer, TypeScale.dataS, Ink.muted)
    }
}

@Composable
private fun Value(label: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = Control.c46.dp), verticalAlignment = Alignment.CenterVertically) {
        TokenText(label, TypeScale.ui, Ink.ink, Modifier.weight(1f))
        TokenText(value, TypeScale.data, Ink.muted)
    }
}

/** Licences: the bundled fonts (OFL 1.1), the cores, and the test-ROM credits. */
@Composable
fun LicencesScreen(ui: LauncherUi) {
    data class Item(val title: String, val detail: String, val file: String?)

    val items = listOf(
        Item("Archivo", "SIL Open Font License 1.1", "OFL-Archivo"),
        Item("Source Serif 4", "SIL Open Font License 1.1", "OFL-SourceSerif4"),
        Item("IBM Plex Mono", "SIL Open Font License 1.1", "OFL-IBMPlexMono"),
        Item("Silkscreen", "SIL Open Font License 1.1", "OFL-Silkscreen"),
        Item("Strawberry (GBA core)", "MIT · Ethan Aldrich", null),
        Item("Crabapple (NES core)", "MIT · Ethan Aldrich", null),
        Item("Olive (Game Boy core)", "MIT · Ethan Aldrich", null),
        Item("Mulberry (SNES core)", "MIT · Ethan Aldrich", null),
        Item("Pear (DS core)", "MIT · Ethan Aldrich", null),
        Item("Fig (PlayStation core)", "MIT · Ethan Aldrich", null),
        Item("Coconut (Atari 2600 core)", "MIT · Ethan Aldrich", null),
        Item("Kiwi (PC Engine core)", "MIT · Ethan Aldrich", null),
        Item("Cherry (Master System core)", "MIT · Ethan Aldrich", null),
        Item("Durian (Neo Geo core)", "MIT · Ethan Aldrich", null),
        Item("Plum (Genesis core)", "MIT · Ethan Aldrich", null),
        Item("Kumquat (PSP core)", "MIT · Ethan Aldrich · with rusty_h264 (BSD-2), chd-rs (BSD-3) and others", "kumquat-third-party"),
        Item("Starfruit (N64 core)", "MIT · Ethan Aldrich · with serde and bincode (MIT), as Kumquat's notices list", null),
        Item(
            "Test ROMs (tests only, not in the app)",
            "jsmolka/gba-tests (MIT, Julian Smolka) · 100thCoin/AccuracyCoin (MIT, Chris Siebert) · dmg-acid2, cgb-acid2 (MIT, Matt Currie) · undisbeliever INIDISP tests (MIT, Marcus Rowe) · Pear's hello.nds as pear-hello.nds (MIT, Ethan Aldrich; built with BlocksDS, notices in test-roms/nds/NOTICE) · Fig's hello.exe and fig-test-disc (MIT, Ethan Aldrich; with libpsn00b, MPL 2.0, notices in test-roms/ps1/NOTICE) · Kumquat's hello.pbp as kumquat-hello.pbp (MIT, Ethan Aldrich; with pspsdk, notices in test-roms/psp/kumquat-hello.NOTICE.txt) · Starfruit's hello.z64 as starfruit-hello.z64 (MIT, Ethan Aldrich; libdragon's open IPL3)",
            null,
        ),
    )
    val context = LocalContext.current
    var open by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.s16.dp)
            .tag("licences"),
        verticalArrangement = Arrangement.spacedBy(Spacing.s12.dp),
    ) {
        Box(
            Modifier.heightIn(min = Control.c44.dp).clickable(role = Role.Button) { ui.showingLicences = false }.tag("licences.back"),
            contentAlignment = Alignment.CenterStart,
        ) {
            TokenText("‹ Settings", TypeScale.buttonS, Ink.ink)
        }
        TokenText("Licences", TypeScale.titleL, Ink.ink)
        for (item in items) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Control.c46.dp)
                    .then(if (item.file != null) Modifier.clickable { open = if (open == item.file) null else item.file } else Modifier)
                    .padding(vertical = Spacing.s8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                TokenText(item.title, TypeScale.ui, Ink.ink)
                TokenText(item.detail, TypeScale.dataS, Ink.muted)
                if (item.file != null && open == item.file) {
                    val text = remember(item.file) {
                        runCatching { context.assets.open("licenses/${item.file}.txt").bufferedReader().readText() }.getOrDefault("")
                    }
                    TokenText(text, TypeScale.dataS, Ink.ink, Modifier.padding(top = Spacing.s8.dp))
                }
            }
            Rule()
        }
    }
}
