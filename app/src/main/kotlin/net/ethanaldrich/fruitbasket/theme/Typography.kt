package net.ethanaldrich.fruitbasket.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import net.ethanaldrich.fruitbasket.R

/**
 * The four bundled families (UI-SPEC 1.2). All are OFL 1.1; the licence texts are in
 * assets/licenses.
 */
enum class FontFamilyToken {
    /** Archivo, variable: wght 100-900, wdth 62-125. */
    DISPLAY,

    /** Source Serif 4, variable: wght 200-900, opsz 8-60. */
    SERIF,

    /** IBM Plex Mono, Regular + Medium. */
    MONO,

    /** Silkscreen, Regular + Bold; multiples of 8 only. */
    PIXEL,
}

/** One type style from the token file (iOS `TypeToken`). */
data class TypeToken(
    val family: FontFamilyToken,
    /** dp at the default font scale. */
    val size: Float,
    /** Line height as a multiple of the size. */
    val lineHeight: Float,
    val weight: Int,
    /** Letter spacing in em. */
    val tracking: Float,
    val uppercase: Boolean,
    /** Archivo width axis (72 for display titles, 100 otherwise). */
    val width: Float,
) {
    /** Same style at another size: the comps use off-scale sizes (UI-SPEC 1.1). */
    fun sized(size: Float) = copy(size = size)
}

/** Off-scale sizes the comps use, named instead of written as literals (UI-SPEC 1.1). */
object TypeScaleExtra {
    val heroL = TypeScale.titleXl.sized(44f)
    val heroXL = TypeScale.titleXl.sized(52f)
    val turbo = TypeScale.fieldLabel.sized(9f)
    val pause = TypeScale.ingame.sized(16f)
}

object Typography {
    /** Display and label styles stop growing at 1.3x (UI-SPEC 1.3); pixel type never scales. */
    const val DISPLAY_SCALE_CAP = 1.3f

    /** The token's font family: a variable instance for Archivo and Source Serif. */
    fun fontFamily(token: TypeToken): FontFamily = when (token.family) {
        FontFamilyToken.DISPLAY -> FontFamily(
            Font(
                R.font.archivo_variable,
                FontWeight(token.weight),
                variationSettings = FontVariation.Settings(
                    FontVariation.weight(token.weight),
                    FontVariation.width(token.width),
                ),
            ),
        )
        FontFamilyToken.SERIF -> FontFamily(
            Font(
                R.font.source_serif4_variable,
                FontWeight(token.weight),
                variationSettings = FontVariation.Settings(
                    FontVariation.weight(token.weight),
                    FontVariation.Setting("opsz", token.size.coerceIn(8f, 60f)),
                ),
            ),
        )
        FontFamilyToken.MONO -> FontFamily(
            Font(if (token.weight >= 500) R.font.ibm_plex_mono_medium else R.font.ibm_plex_mono_regular),
        )
        FontFamilyToken.PIXEL -> FontFamily(
            Font(if (token.weight >= 700) R.font.silkscreen_bold else R.font.silkscreen_regular),
        )
    }

    /** The size multiplier the user's font scale gives this family (iOS Dynamic Type rules). */
    fun scale(family: FontFamilyToken, fontScale: Float): Float = when (family) {
        FontFamilyToken.PIXEL -> 1f
        FontFamilyToken.DISPLAY -> fontScale.coerceAtMost(DISPLAY_SCALE_CAP)
        FontFamilyToken.SERIF, FontFamilyToken.MONO -> fontScale
    }
}

/**
 * A Compose text style for the token: font, size (with the family's font-scale rule), tracking
 * and line height. Uppercase is applied by the caller (`Text(token.cased(text))`), since
 * TextStyle has no text-case property.
 */
@Composable
@ReadOnlyComposable
fun TypeToken.style(): TextStyle {
    val fontScale = LocalDensity.current.fontScale
    // Sizes are given in sp divided back by the font scale, then multiplied by the family's own
    // rule, so a capped or fixed family ignores the system scale beyond its limit.
    val size = (size * Typography.scale(family, fontScale) / fontScale).sp
    return TextStyle(
        fontFamily = Typography.fontFamily(this),
        fontWeight = FontWeight(weight),
        fontSize = size,
        letterSpacing = tracking.em,
        lineHeight = (lineHeight).em,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
}

/** The text as this token sets it (uppercase for Display and Labels). */
fun TypeToken.cased(text: String): String = if (uppercase) text.uppercase() else text
