package net.ethanaldrich.fruitbasket.launcher

import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.ethanaldrich.fruitbasket.BuildConfig
import net.ethanaldrich.fruitbasket.R
import net.ethanaldrich.fruitbasket.theme.Border
import net.ethanaldrich.fruitbasket.theme.Ink
import net.ethanaldrich.fruitbasket.theme.Spacing
import net.ethanaldrich.fruitbasket.theme.TypeScale
import net.ethanaldrich.fruitbasket.ui.Glyph
import net.ethanaldrich.fruitbasket.ui.GlyphIcon
import net.ethanaldrich.fruitbasket.ui.LinkButton
import net.ethanaldrich.fruitbasket.ui.PrimaryButton
import net.ethanaldrich.fruitbasket.ui.SecondaryButton
import net.ethanaldrich.fruitbasket.ui.TokenText
import net.ethanaldrich.fruitbasket.ui.tag
import net.ethanaldrich.fruitbasket.update.UpdateManifest
import net.ethanaldrich.fruitbasket.update.UpdateRules
import net.ethanaldrich.fruitbasket.update.UpdateState
import net.ethanaldrich.fruitbasket.update.Updater

/**
 * The app's own update, at the top of the Basket: the mockups' Basket update card
 * (Launcher-Basket "update ready"), Updating (progress and the Download · Verify signature ·
 * Install steps) and Failed ("Download stopped"), for Fruit Basket itself rather than a fruit.
 */
@Composable
fun UpdateCard(updater: Updater, modifier: Modifier = Modifier) {
    val state = updater.state
    val manifest = state.update ?: return
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)

    Column(
        modifier
            .fillMaxWidth()
            .background(Ink.panel)
            .border(Border.strong.dp, Ink.ink)
            .padding(Spacing.s12.dp)
            .tag("update.card"),
        verticalArrangement = Arrangement.spacedBy(Spacing.s12.dp),
    ) {
        Box(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s14.dp)) {
                Image(
                    painterResource(R.drawable.ic_launcher_foreground),
                    null,
                    Modifier.size(56.dp).background(Color(0xFFF4EFE3)),
                )
                Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TokenText("The app  ${BuildConfig.VERSION_NAME} → ${manifest.versionName}", TypeScale.cardNumber, Ink.seed)
                    if (state is UpdateState.Failed) {
                        TokenText(state.title, TypeScale.nameM, Ink.seed, Modifier.tag("update.title"))
                    } else {
                        TokenText("Fruit Basket", TypeScale.nameM, Ink.ink, Modifier.tag("update.title"))
                    }
                    TokenText(statusLine(state, manifest, ::size), TypeScale.dataS, Ink.muted, Modifier.tag("update.status"))
                }
            }
            if (state is UpdateState.Available || state is UpdateState.Failed) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(Ink.seed)
                        .semantics { contentDescription = "Needs attention" },
                )
            }
        }

        when (state) {
            is UpdateState.Available -> {
                if (manifest.notes.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s6.dp)) {
                        for (line in manifest.notes.lines().filter { it.isNotBlank() }) {
                            TokenText("· $line", TypeScale.bodyS, Ink.ink)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s16.dp)) {
                    PrimaryButton("Update", updater::download, Modifier.tag("update.start"), fullWidth = false, height = 48f)
                    val uri = LocalUriHandler.current
                    manifest.notesUrl?.let { url ->
                        LinkButton("What's new", { runCatching { uri.openUri(url) } }, Modifier.tag("update.notes"))
                    }
                }
                TokenText("Your games and saves are not touched.", TypeScale.bodyS, Ink.muted)
            }

            is UpdateState.Failed -> {
                TokenText(state.message, TypeScale.body, Ink.ink, Modifier.tag("update.message"))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
                    PrimaryButton("Try again", updater::download, Modifier.tag("update.retry"), fullWidth = false, height = 48f)
                    SecondaryButton("Not now", updater::dismiss, Modifier.tag("update.dismiss"), height = 48f)
                }
            }

            else -> {
                val downloaded = (state as? UpdateState.Downloading)?.bytes ?: manifest.size
                val fraction = (downloaded.toFloat() / manifest.size).coerceIn(0f, 1f)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .background(Ink.rule)
                        .semantics {
                            contentDescription = "Download"
                            progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                        }
                        .tag("update.progress"),
                ) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Ink.ink))
                }
                val downloading = state is UpdateState.Downloading
                val verified = state is UpdateState.Ready || state is UpdateState.NeedsPermission || state is UpdateState.Installing
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s8.dp)) {
                    Step("Download", if (downloading) Step.ACTIVE else Step.DONE, "${size(downloaded)} of ${size(manifest.size)} · ${(fraction * 100).toInt()}%")
                    Step(
                        "Verify signature",
                        if (verified) Step.DONE else if (state is UpdateState.Verifying) Step.ACTIVE else Step.WAITING,
                        if (updater.config.publicKey == null) "key ${UpdateRules.KEY_ID}" else "test key",
                    )
                    Step("Install", if (state is UpdateState.Installing) Step.ACTIVE else Step.WAITING, "keeps your games and saves")
                }
                when (state) {
                    is UpdateState.Ready -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s16.dp)) {
                        PrimaryButton("Install", updater::install, Modifier.tag("update.install"), fullWidth = false, height = 48f)
                        LinkButton("Cancel", updater::cancel, Modifier.tag("update.cancel"))
                    }
                    is UpdateState.NeedsPermission -> PermissionSteps(updater)
                    is UpdateState.Installing -> TokenText(
                        "Android is installing it. Fruit Basket closes when it's done; open it again and your games are where you left them.",
                        TypeScale.bodyS,
                        Ink.muted,
                    )
                    else -> Row(verticalAlignment = Alignment.CenterVertically) {
                        TokenText("Your games and saves are not touched.", TypeScale.bodyS, Ink.muted, Modifier.weight(1f))
                        LinkButton("Cancel", updater::cancel, Modifier.tag("update.cancel"))
                    }
                }
            }
        }
    }
}

private fun statusLine(state: UpdateState, manifest: UpdateManifest, size: (Long) -> String): String = when (state) {
    is UpdateState.Available -> "update ready · ${manifest.versionName} · ${size(manifest.size)}"
    is UpdateState.Failed -> state.atBytes?.let { "${manifest.versionName} · at ${(it * 100 / manifest.size)}%" }
        ?: "${manifest.versionName} · not installed"
    is UpdateState.Ready, is UpdateState.NeedsPermission -> "verified · ready to install ${manifest.versionName}"
    is UpdateState.Installing -> "installing ${manifest.versionName}"
    else -> "updating to ${manifest.versionName}"
}

private object Step {
    const val DONE = 0
    const val ACTIVE = 1
    const val WAITING = 2
}

@Composable
private fun Step(title: String, step: Int, detail: String) {
    val color = if (step == Step.WAITING) Ink.muted else Ink.ink
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
        Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
            when (step) {
                Step.DONE -> GlyphIcon(Glyph.CHECK, Ink.ink, size = 18.dp)
                Step.ACTIVE -> Box(Modifier.size(12.dp).clip(CircleShape).background(Ink.ink))
                else -> Box(Modifier.size(12.dp).border(1.5.dp, Ink.muted, CircleShape))
            }
        }
        TokenText(title, TypeScale.ui, color, Modifier.weight(1f))
        TokenText(detail, TypeScale.dataS, Ink.muted)
    }
}

/** Android's "Install unknown apps", granted once for Fruit Basket. */
@Composable
private fun PermissionSteps(updater: Updater) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Ink.bg)
            .border(Border.hairline.dp, Ink.rule)
            .padding(Spacing.s12.dp)
            .tag("update.permission"),
        verticalArrangement = Arrangement.spacedBy(Spacing.s8.dp),
    ) {
        TokenText("Android needs your OK first", TypeScale.titleM, Ink.ink)
        TokenText(
            "Android only installs apps from places you allow. Fruit Basket installs nothing but its own updates, signed and checked as above.",
            TypeScale.bodyS,
            Ink.muted,
        )
        for ((n, line) in listOf(
            "Tap Open settings.",
            "Turn on Allow from this source.",
            "Come back here. The install carries on by itself.",
        ).withIndex()) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s10.dp)) {
                TokenText("${n + 1}", TypeScale.data, Ink.seed)
                TokenText(line, TypeScale.ui, Ink.ink)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s16.dp)) {
            PrimaryButton("Open settings", updater::openInstallPermission, Modifier.tag("update.openSettings"), fullWidth = false, height = 48f)
            LinkButton("Cancel", updater::cancel, Modifier.tag("update.cancel"))
        }
    }
}
