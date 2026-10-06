package net.ethanaldrich.fruitbasket.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Hand-written half of the theme (iOS Theme.swift). The values live in Tokens.kt
// (scripts/gen-theme.py, from theme/tokens.json); this file gives them types and turns them into
// Compose colours.

/** An sRGB colour with alpha. */
data class Rgba(val hex: Int, val alpha: Float = 1f) {
    val color: Color
        get() = Color(
            red = (hex shr 16 and 0xFF) / 255f,
            green = (hex shr 8 and 0xFF) / 255f,
            blue = (hex and 0xFF) / 255f,
            alpha = alpha,
        )
}

/** A colour token: one value per theme. */
data class ThemeColor(val paper: Rgba, val night: Rgba) {
    fun value(night: Boolean): Rgba = if (night) this.night else paper

    /** Follows the current theme ([LocalNight]: the system, or the Settings override). */
    val color: Color
        @Composable @ReadOnlyComposable get() = value(LocalNight.current).color
}

/** Paper / Night, plus "follow the system". Stored by Settings › Appearance. */
enum class AppearancePreference(val id: String, val title: String) {
    SYSTEM("system", "System"),
    PAPER("paper", "Paper"),
    NIGHT("night", "Night");

    companion object {
        const val STORAGE_KEY = "appearance"

        fun of(id: String?): AppearancePreference = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

/** True when the Night theme is in effect. */
val LocalNight = staticCompositionLocalOf { false }

/** Applies the Settings › Appearance choice. Put it once at the root of each window. */
@Composable
fun FruitBasketTheme(preference: AppearancePreference = AppearancePreference.SYSTEM, content: @Composable () -> Unit) {
    val night = when (preference) {
        AppearancePreference.SYSTEM -> isSystemInDarkTheme()
        AppearancePreference.PAPER -> false
        AppearancePreference.NIGHT -> true
    }
    CompositionLocalProvider(LocalNight provides night, content = content)
}

/** Compose shorthands for the colour tokens: `Ink.muted` and so on. */
object Ink {
    val bg @Composable @ReadOnlyComposable get() = Palette.bg.color
    val panel @Composable @ReadOnlyComposable get() = Palette.panel.color
    val card @Composable @ReadOnlyComposable get() = Palette.card.color
    val ink @Composable @ReadOnlyComposable get() = Palette.ink.color
    val muted @Composable @ReadOnlyComposable get() = Palette.muted.color
    val rule @Composable @ReadOnlyComposable get() = Palette.rule.color
    val seed @Composable @ReadOnlyComposable get() = Palette.seed.color
    val faded @Composable @ReadOnlyComposable get() = Palette.faded.color
    val scrim @Composable @ReadOnlyComposable get() = Palette.scrim.color
    val onSeed @Composable @ReadOnlyComposable get() = Palette.onSeed.color
    val onCover @Composable @ReadOnlyComposable get() = Palette.onCover.color

    /** The game shelf and the Pause sheet are always panel-night, in both themes (UI-SPEC 1.1). */
    val shelf = Palette.panel.night.color
    val shelfInk = Palette.ink.night.color
    val shelfMuted = Palette.muted.night.color
    val shelfRule = Palette.rule.night.color
    val shelfSeed = Palette.seed.night.color

    /**
     * The placeholder cover token for a title: stable across launches (FNV-1a 32 of the UTF-8
     * title, the same as iOS `Ink.coverToken`).
     */
    fun coverToken(title: String): ThemeColor {
        var h = 0x811C9DC5.toInt()
        for (b in title.encodeToByteArray()) h = (h xor (b.toInt() and 0xFF)) * 0x01000193
        return Palette.covers[(h.toUInt() % Palette.covers.size.toUInt()).toInt()]
    }
}
