package net.ethanaldrich.fruitbasket.launcher

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import net.ethanaldrich.fruitbasket.BuildConfig
import net.ethanaldrich.fruitbasket.theme.Control
import net.ethanaldrich.fruitbasket.theme.Ink
import net.ethanaldrich.fruitbasket.theme.Spacing
import net.ethanaldrich.fruitbasket.theme.TypeScale
import net.ethanaldrich.fruitbasket.ui.Eyebrow
import net.ethanaldrich.fruitbasket.ui.Rule
import net.ethanaldrich.fruitbasket.ui.TokenText
import net.ethanaldrich.fruitbasket.ui.tag

/** The test ROMs' credits, in debug builds only (the ROMs are only ever in the test APK). */
private const val TEST_ROMS =
    "jsmolka/gba-tests (MIT, Julian Smolka) · 100thCoin/AccuracyCoin (MIT, Chris Siebert) · dmg-acid2, cgb-acid2 (MIT, Matt Currie) · undisbeliever INIDISP tests (MIT, Marcus Rowe) · Pear's hello.nds as pear-hello.nds (MIT, Ethan Aldrich; built with BlocksDS, notices in test-roms/nds/NOTICE) · Fig's hello.exe as fig-hello.exe and its test disc (MIT, Ethan Aldrich; built with PSn00bSDK, whose libpsn00b is MPL-2.0, notices in test-roms/ps1/NOTICE) · Coconut's hello.a26 as coconut-hello.a26 (MIT, Ethan Aldrich; no third-party code) · Kiwi's hello.pce as kiwi-hello.pce (MIT, Ethan Aldrich; no third-party code) · Cherry's hello.sms as cherry-hello.sms (MIT, Ethan Aldrich; no third-party code) · Durian's test sets durian-hello.neo, durian-hello.zip and durian-helloc.zip (MIT, Ethan Aldrich; no BIOS) · Plum's plum-hello.md (MIT, Ethan Aldrich; no third-party code) · Kumquat's hello.pbp as kumquat-hello.pbp (MIT, Ethan Aldrich; built with pspsdk (BSD), newlib and libgcc, notices in test-roms/psp/kumquat-hello.NOTICE.txt) · Starfruit's hello.z64 as starfruit-hello.z64 (MIT, Ethan Aldrich; built with libdragon, released under the Unlicense)"

/**
 * Licences (UI-SPEC 3.6, About): every component in the APK with its licence and full text, from
 * assets/licenses/notices.json (Notices), one section per kind; a row opens to its facts and
 * texts. Debug builds add the test ROMs' credits.
 */
@Composable
fun LicencesScreen(ui: LauncherUi) {
    val context = LocalContext.current
    val sections = remember {
        runCatching {
            Notices.parse(context.assets.open("licenses/notices.json").bufferedReader().readText()).sections()
        }.getOrDefault(emptyList())
    }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    LazyColumn(
        Modifier.fillMaxSize().tag("licences"),
        contentPadding = PaddingValues(Spacing.s16.dp),
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s12.dp)) {
                Box(
                    Modifier.heightIn(min = Control.c44.dp).clickable(role = Role.Button) { ui.showingLicences = false }
                        .tag("licences.back"),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    TokenText("‹ Settings", TypeScale.buttonS, Ink.ink)
                }
                TokenText("Licences", TypeScale.titleL, Ink.ink)
                TokenText(
                    "Everything inside Fruit Basket, with its licence. Tap one to read it in full.",
                    TypeScale.dataS,
                    Ink.muted,
                )
            }
        }
        for (section in sections) {
            item(key = "section.${section.title}") {
                Eyebrow(section.title, Modifier.padding(top = Spacing.s24.dp, bottom = Spacing.s8.dp))
            }
            items(section.rows, key = { "${section.title}/${it.key}" }) { row ->
                val id = "${section.title}/${row.key}"
                LicenceRow(row, open == id) { open = if (open == id) null else id }
            }
        }
        if (BuildConfig.DEBUG) item(key = "testRoms") {
            Column(
                Modifier.padding(top = Spacing.s24.dp),
                verticalArrangement = Arrangement.spacedBy(Spacing.s8.dp),
            ) {
                Eyebrow("Test ROMs (Debug builds only)")
                TokenText(TEST_ROMS, TypeScale.dataS, Ink.muted)
            }
        }
    }
}

@Composable
private fun LicenceRow(row: Notices.Row, isOpen: Boolean, toggle: () -> Unit) {
    Column {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Control.c46.dp)
                .clickable(role = Role.Button, onClick = toggle)
                .padding(vertical = Spacing.s8.dp)
                .tag("licences.entry.${row.key}"),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            TokenText(row.title, TypeScale.ui, Ink.ink)
            TokenText(row.licence, TypeScale.dataS, Ink.muted)
        }
        if (isOpen) {
            Column(
                Modifier.padding(bottom = Spacing.s12.dp).tag("licences.open.${row.key}"),
                verticalArrangement = Arrangement.spacedBy(Spacing.s8.dp),
            ) {
                TokenText(row.facts.joinToString("\n"), TypeScale.dataS, Ink.muted)
                if (row.copyright.isNotEmpty()) TokenText(row.copyright.joinToString("\n"), TypeScale.dataS, Ink.ink)
                row.credit?.let { TokenText(it, TypeScale.dataS, Ink.ink) }
                for (text in row.texts) TokenText(Notices.reflow(text), TypeScale.dataS, Ink.ink)
                for (notice in row.notices) {
                    Eyebrow("Notice")
                    TokenText(Notices.reflow(notice), TypeScale.dataS, Ink.ink)
                }
            }
        }
        Rule()
    }
}
