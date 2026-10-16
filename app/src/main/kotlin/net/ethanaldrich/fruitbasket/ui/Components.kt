package net.ethanaldrich.fruitbasket.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.ImageBitmap
import net.ethanaldrich.fruitbasket.R
import net.ethanaldrich.fruitbasket.core.DmgPalette
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.storage.Game
import net.ethanaldrich.fruitbasket.theme.Border
import net.ethanaldrich.fruitbasket.theme.Control
import net.ethanaldrich.fruitbasket.theme.Ink
import net.ethanaldrich.fruitbasket.theme.LocalNight
import net.ethanaldrich.fruitbasket.theme.Spacing
import net.ethanaldrich.fruitbasket.theme.TypeScale
import net.ethanaldrich.fruitbasket.theme.TypeToken
import net.ethanaldrich.fruitbasket.theme.cased
import net.ethanaldrich.fruitbasket.theme.style
import java.io.File

// The shared launcher and Pause pieces (iOS Components/ and CoverView). Every corner is square
// (UI-SPEC 1.1); tappable things are at least 44 dp.

/** Text in a type token, cased as the token says. */
@Composable
fun TokenText(
    text: String,
    token: TypeToken,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    underline: Boolean = false,
    /** Shrinks down to 60% to fit, rather than breaking mid-word (iOS minimumScaleFactor 0.6). */
    autoShrink: Boolean = false,
    /** Null: the style's own (start). */
    textAlign: TextAlign? = null,
) {
    if (autoShrink) {
        val style = token.style()
        BasicText(
            token.cased(text),
            modifier,
            style = style.copy(color = color),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * 0.6f, maxFontSize = style.fontSize),
        )
        return
    }
    Text(
        token.cased(text),
        style = token.style().let { if (underline) it.copy(textDecoration = TextDecoration.Underline) else it },
        color = color,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Primary action: ink fill, bg text, 52 dp (56 for the Game sheet's Continue). */
@Composable
fun PrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Float = Control.c52,
    fullWidth: Boolean = true,
    onShelf: Boolean = false,
    enabled: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val fill = if (onShelf) Ink.shelfInk else Ink.ink
    Box(
        modifier
            .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = height.dp)
            .background(fill.copy(alpha = (if (pressed) 0.8f else 1f) * (if (enabled) 1f else 0.4f)))
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.s20.dp),
        contentAlignment = Alignment.Center,
    ) {
        TokenText(label, TypeScale.buttonXl, if (onShelf) Ink.shelf else Ink.bg)
    }
}

/** Secondary: 1.5 dp ink border, 40 dp, filled when `isOn` (toggles that are on). */
@Composable
fun SecondaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Float = Control.c40,
    fullWidth: Boolean = false,
    onShelf: Boolean = false,
    isOn: Boolean = false,
    enabled: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val ink = if (onShelf) Ink.shelfInk else Ink.ink
    val ground = if (onShelf) Ink.shelf else Ink.bg
    Box(
        modifier
            .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
            .defaultMinSize(minWidth = Control.c44.dp)
            .heightIn(min = maxOf(height, Control.c44).dp)
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = height.dp)
                .background(if (isOn) ink else if (pressed) ink.copy(alpha = 0.15f) else Color.Transparent)
                .border(Border.control.dp, ink.copy(alpha = if (enabled) 1f else 0.4f))
                .padding(horizontal = Spacing.s12.dp),
            contentAlignment = Alignment.Center,
        ) {
            TokenText(label, TypeScale.buttonM, (if (isOn) ground else ink).copy(alpha = if (enabled) 1f else 0.4f))
        }
    }
}

/** Quiet underlined link in muted (Remove, Close, Quit to library). */
@Composable
fun LinkButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, onShelf: Boolean = false) {
    Box(
        modifier
            .defaultMinSize(minWidth = Control.c44.dp, minHeight = Control.c44.dp)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        TokenText(label, TypeScale.ui, if (onShelf) Ink.shelfMuted else Ink.muted, underline = true)
    }
}

/** Filter chip: 36 dp visible, 44 dp hit; selected is ink-filled. */
@Composable
fun Chip(title: String, count: Int?, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, onShelf: Boolean = false) {
    val ink = if (onShelf) Ink.shelfInk else Ink.ink
    val ground = if (onShelf) Ink.shelf else Ink.bg
    Box(
        modifier
            .heightIn(min = Control.c44.dp)
            .selectable(selected, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .height(Control.c36.dp)
                .background(if (selected) ink else Color.Transparent)
                .border(Border.control.dp, ink)
                .padding(horizontal = Spacing.s12.dp),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val color = if (selected) ground else ink
            TokenText(title, TypeScale.buttonS, color)
            if (count != null) TokenText("$count", TypeScale.buttonS, color)
        }
    }
}

data class ChipOption<T>(val value: T, val title: String, val count: Int? = null)

/** A row of single-select chips, scrolling sideways when it doesn't fit. */
@Composable
fun <T> ChipRow(options: List<ChipOption<T>>, selection: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, onShelf: Boolean = false, tagPrefix: String = "chip") {
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s6.dp),
    ) {
        for (o in options) {
            Chip(o.title, o.count, o.value == selection, { onSelect(o.value) }, Modifier.tag("$tagPrefix.${o.title}"), onShelf)
        }
    }
}

/** Square segmented control (Sort and view, Pause › Screen). */
@Composable
fun <T> SegmentedControl(
    options: List<Pair<T, String>>,
    selection: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    height: Float = Control.c40,
    onShelf: Boolean = false,
) {
    val ink = if (onShelf) Ink.shelfInk else Ink.ink
    val ground = if (onShelf) Ink.shelf else Ink.bg
    Row(modifier.fillMaxWidth().height(maxOf(height, Control.c44).dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.fillMaxWidth().height(height.dp).border(Border.control.dp, ink)) {
            options.forEachIndexed { i, (value, title) ->
                val selected = value == selection
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .background(if (selected) ink else Color.Transparent)
                        .selectable(selected, role = Role.Tab) { onSelect(value) }
                        .tag("segment.$title"),
                    contentAlignment = Alignment.Center,
                ) {
                    TokenText(title, TypeScale.buttonS, if (selected) ground else ink, maxLines = 1)
                }
                if (i < options.size - 1) Box(Modifier.width(Border.control.dp).fillMaxSize().background(ink))
            }
        }
    }
}

/** A labelled switch row (Settings, Remove's "Also delete saves and states"). */
@Composable
fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, onShelf: Boolean = false) {
    val ink = if (onShelf) Ink.shelfInk else Ink.ink
    val ground = if (onShelf) Ink.shelf else Ink.bg
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = Control.c46.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TokenText(label, TypeScale.ui, ink, Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ground,
                checkedTrackColor = ink,
                checkedBorderColor = ink,
                uncheckedThumbColor = ink,
                uncheckedTrackColor = ground,
                uncheckedBorderColor = ink,
            ),
        )
    }
}

/** A radio row (Sort, Settings choices). */
@Composable
fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, detail: String? = null, leading: (@Composable () -> Unit)? = null) {
    val ink = Ink.ink
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = Control.c46.dp)
            .selectable(selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s12.dp),
    ) {
        Canvas(Modifier.size(22.dp)) {
            val s = Border.strong.dp.toPx()
            drawCircle(ink, radius = size.minDimension / 2 - s / 2, style = Stroke(s))
            if (selected) drawCircle(ink, radius = 5.dp.toPx())
        }
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            TokenText(label, TypeScale.ui, ink)
            if (detail != null) TokenText(detail, TypeScale.dataS, Ink.muted)
        }
    }
}

/** Section heading inside lists: eyebrow in muted. */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = Ink.muted) =
    TokenText(text, TypeScale.eyebrow, color, modifier)

/** Hairline rule. */
@Composable
fun Rule(color: Color = Ink.rule, thickness: Float = Border.hairline) =
    Box(Modifier.fillMaxWidth().height(thickness.dp).background(color))

/** A fact: field label over a value. */
@Composable
fun FactRow(label: String, modifier: Modifier = Modifier, onShelf: Boolean = false, value: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.s6.dp)) {
        TokenText(label, TypeScale.fieldLabel, if (onShelf) Ink.shelfMuted else Ink.muted)
        value()
    }
}

@Composable
fun FactRow(label: String, value: String, modifier: Modifier = Modifier, onShelf: Boolean = false, data: Boolean = false) =
    FactRow(label, modifier, onShelf) {
        TokenText(value, if (data) TypeScale.data else TypeScale.bodyS, if (onShelf) Ink.shelfInk else Ink.ink)
    }

/** A path that wraps after each "/" rather than mid-word. */
fun breakablePath(path: String) = path.replace("/", "/​")

/**
 * A title that may wrap breaks after its hyphens, as on iOS ("STARFRUIT-" / "HELLO"), never
 * mid-word ("STARFRUIT-HEL" / "LO"): a zero-width space after each hyphen, as [breakablePath]
 * does after slashes. Only words longer than the whole line still break inside.
 */
fun breakableTitle(title: String) = title.replace("-", "-\u200B")

/** Facts in a two-column grid under a hairline (Game sheet); one column at large text sizes. */
@Composable
fun FactGrid(facts: List<@Composable () -> Unit>, modifier: Modifier = Modifier, columns: Int = 2) {
    Column(
        modifier
            .fillMaxWidth()
            .topRule(Ink.rule, Border.hairline)
            .padding(top = Spacing.s14.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.s14.dp),
    ) {
        for (row in facts.chunked(columns)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s14.dp)) {
                for (f in row) Box(Modifier.weight(1f)) { f() }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Status toast: panel fill, 2 dp ink border, optional thumbnail and action (UI-SPEC 4.5). */
@Composable
fun Toast(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    thumbnail: Bitmap? = null,
    thumbnailAspect: Float = 1.5f,
    actionTitle: String? = null,
    action: (() -> Unit)? = null,
) {
    Row(
        modifier
            .widthIn(max = 380.dp)
            .background(Ink.panel)
            .border(Border.strong.dp, Ink.ink)
            .padding(horizontal = Spacing.s14.dp, vertical = Spacing.s10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s12.dp),
    ) {
        if (thumbnail != null) {
            PixelImage(
                remember(thumbnail) { thumbnail.asImageBitmap() },
                Modifier.size((36 * thumbnailAspect).dp, 36.dp).border(Border.hairline.dp, Ink.ink),
            )
        }
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TokenText(title, TypeScale.buttonM, Ink.ink)
            if (detail != null) TokenText(detail, TypeScale.dataS, Ink.muted)
        }
        if (actionTitle != null && action != null) {
            Spacer(Modifier.weight(1f, fill = false))
            SecondaryButton(actionTitle, action, Modifier.tag("toast.action"))
        }
    }
}

/** Pixel art, never smoothed, cropped to fill. */
@Composable
fun PixelImage(bitmap: ImageBitmap, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    Image(
        BitmapPainter(bitmap, filterQuality = FilterQuality.None),
        contentDescription = null,
        modifier = modifier.clipToBounds(),
        contentScale = contentScale,
    )
}

@Composable
fun PixelImage(@DrawableRes id: Int, modifier: Modifier = Modifier, alpha: Float = 1f) {
    Image(
        BitmapPainter(ImageBitmap.imageResource(id), filterQuality = FilterQuality.None),
        contentDescription = null,
        modifier = modifier,
        alpha = alpha,
    )
}

/** A PNG file as an image bitmap, decoded once per file and modification time. */
@Composable
fun rememberPng(file: File?, stamp: Any? = null): ImageBitmap? = remember(file?.path, stamp, file?.lastModified()) {
    file?.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
}

/** The four shades of a DMG palette side by side, lightest first. */
@Composable
fun PaletteSwatch(palette: DmgPalette, modifier: Modifier = Modifier) {
    Row(modifier) {
        for (shade in palette.shades) Box(Modifier.weight(1f).fillMaxSize().background(Color(0xFF000000 or shade.toLong())))
    }
}

/**
 * A save-state slot (UI-SPEC 4.3/4.4): the thumbnail at the fruit's slot aspect; a filled slot
 * has a 2 dp border, an empty one a dashed rule; the selected slot gets the 3 dp outline.
 */
@Composable
fun StateSlotTile(number: Int, aspect: Float, thumbnail: ImageBitmap?, savedAt: String?, selected: Boolean, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.s6.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .then(if (selected) Modifier.border(Border.heavy.dp, Ink.shelfInk).padding(Border.heavy.dp) else Modifier)
                .aspectRatio(aspect)
                .then(
                    if (thumbnail != null) Modifier.border(Border.strong.dp, Ink.shelfInk)
                    else Modifier.dashedBorder(Ink.shelfRule, Border.hairline, 4f, 3f),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (thumbnail != null) PixelImage(thumbnail, Modifier.fillMaxSize())
            else TokenText("Empty", TypeScale.fieldLabel, Ink.shelfMuted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s6.dp)) {
            TokenText("State $number", TypeScale.fieldLabel, Ink.shelfInk, maxLines = 1)
            if (savedAt != null) TokenText(savedAt, TypeScale.dataS, Ink.shelfMuted, maxLines = 1)
        }
    }
}

/** State-slot thumbnail aspect: the native picture, square pixels (UI-SPEC 4). */
val Fruit.slotAspect: Float
    get() = when (this) {
        Fruit.STRAWBERRY -> 240f / 160f
        Fruit.CRABAPPLE -> 256f / 240f
        Fruit.OLIVE -> 160f / 144f
        Fruit.MULBERRY -> 256f / 224f
        Fruit.PEAR -> 256f / 384f // 2:3, both DS screens as the frame stacks them
        Fruit.FIG -> 4f / 3f // the 4:3 picture, whatever the frame size
        Fruit.COCONUT -> 4f / 3f // the 4:3 window (UI-SPEC 15)
        Fruit.KIWI -> 256f / 240f // the base picture (UI-SPEC 16)
        Fruit.CHERRY -> 256f / 224f // a Master System; Game Gear games use Game.slotAspect's 10:9
        Fruit.DURIAN -> 4f / 3f // the 4:3 picture (UI-SPEC 18)
        Fruit.PLUM -> 4f / 3f // the 4:3 picture (UI-SPEC 19)
        Fruit.KUMQUAT -> 480f / 272f // 30:17, square pixels (UI-SPEC 20)
        Fruit.STARFRUIT -> 4f / 3f // the 4:3 picture, whatever the frame size (UI-SPEC 21)
    }

/** A game's thumbnail aspect: its fruit's, or 10:9 for a Game Gear game (UI-SPEC 17). */
val net.ethanaldrich.fruitbasket.storage.Game.slotAspect: Float
    get() = if (isGameGear) 160f / 144f else fruit.slotAspect

/** 16 px pixel mark, with its night variant. */
val Fruit.spriteRes: Int
    @Composable get() {
        val night = LocalNight.current
        return when (this) {
            Fruit.STRAWBERRY -> if (night) R.drawable.sprite_strawberry_night else R.drawable.sprite_strawberry
            Fruit.CRABAPPLE -> if (night) R.drawable.sprite_crabapple_night else R.drawable.sprite_crabapple
            Fruit.OLIVE -> if (night) R.drawable.sprite_olive_night else R.drawable.sprite_olive
            Fruit.MULBERRY -> if (night) R.drawable.sprite_mulberry_night else R.drawable.sprite_mulberry
            Fruit.PEAR -> if (night) R.drawable.sprite_pear_night else R.drawable.sprite_pear
            Fruit.FIG -> R.drawable.sprite_fig // fig's 16 px favicon, Paper and Night alike (UI-SPEC 14)
            Fruit.COCONUT -> R.drawable.sprite_coconut // coconut's 16 px favicon, likewise (UI-SPEC 15)
            Fruit.KIWI -> R.drawable.sprite_kiwi // kiwi's 16 px favicon, likewise
            Fruit.CHERRY -> R.drawable.sprite_cherry // cherry's 16 px favicon, likewise
            Fruit.DURIAN -> R.drawable.sprite_durian // durian's 16 px favicon, likewise
            Fruit.PLUM -> R.drawable.sprite_plum // plum's 16 px favicon, likewise
            Fruit.KUMQUAT -> if (night) R.drawable.sprite_kumquat_night else R.drawable.sprite_kumquat
            // both quantized from starfruit's 16 px favicon into Kumquat's palettes (scripts/night-sprite.py)
            Fruit.STARFRUIT -> if (night) R.drawable.sprite_starfruit_night else R.drawable.sprite_starfruit
        }
    }

/** The always-dark shelf's sprite (night variant). */
val Fruit.shelfSpriteRes: Int
    get() = when (this) {
        Fruit.STRAWBERRY -> R.drawable.sprite_strawberry_night
        Fruit.CRABAPPLE -> R.drawable.sprite_crabapple_night
        Fruit.OLIVE -> R.drawable.sprite_olive_night
        Fruit.MULBERRY -> R.drawable.sprite_mulberry_night
        Fruit.PEAR -> R.drawable.sprite_pear_night
        Fruit.FIG -> R.drawable.sprite_fig
        Fruit.COCONUT -> R.drawable.sprite_coconut
        Fruit.KIWI -> R.drawable.sprite_kiwi
        Fruit.CHERRY -> R.drawable.sprite_cherry
        Fruit.DURIAN -> R.drawable.sprite_durian
        Fruit.PLUM -> R.drawable.sprite_plum
        Fruit.KUMQUAT -> R.drawable.sprite_kumquat_night
        Fruit.STARFRUIT -> R.drawable.sprite_starfruit_night
    }

/** 256 px icon for the Basket card. */
val Fruit.iconRes: Int
    get() = when (this) {
        Fruit.STRAWBERRY -> R.drawable.icon_strawberry
        Fruit.CRABAPPLE -> R.drawable.icon_crabapple
        Fruit.OLIVE -> R.drawable.icon_olive
        Fruit.MULBERRY -> R.drawable.icon_mulberry
        Fruit.PEAR -> R.drawable.icon_pear
        Fruit.FIG -> R.drawable.icon_fig
        Fruit.COCONUT -> R.drawable.icon_coconut
        Fruit.KIWI -> R.drawable.icon_kiwi
        Fruit.CHERRY -> R.drawable.icon_cherry
        Fruit.DURIAN -> R.drawable.icon_durian
        Fruit.PLUM -> R.drawable.icon_plum
        Fruit.KUMQUAT -> R.drawable.icon_kumquat
        Fruit.STARFRUIT -> R.drawable.icon_starfruit
    }

/**
 * A game cover (UI-SPEC 3.1): the captured title frame, or a placeholder in the title's
 * cover-NN colour under a 135° hatch, with the console and the title in on-cover.
 */
@Composable
fun CoverView(game: Game, image: ImageBitmap?, modifier: Modifier = Modifier, compact: Boolean = false, system: String? = null) {
    Box(modifier.clipToBounds()) {
        if (image != null) {
            PixelImage(image, Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().background(Ink.coverToken(game.title).color).hatch())
            if (!compact) {
                Column(Modifier.fillMaxSize().padding(Spacing.s10.dp)) {
                    TokenText(system ?: game.fruit.system, TypeScale.coverSystem, Ink.onCover.copy(alpha = 0.85f))
                    Spacer(Modifier.weight(1f))
                    TokenText(breakableTitle(game.title), TypeScale.coverTitle, Ink.onCover, maxLines = 4)
                }
            }
        }
    }
}

/** 135° hatch: 1 px dark lines every 15 dp. */
fun Modifier.hatch(): Modifier = drawBehind {
    val step = 15.dp.toPx()
    var x = -size.height
    while (x < size.width) {
        drawLine(Color.Black.copy(alpha = 0.12f), Offset(x, size.height), Offset(x + size.height, 0f), 1f)
        x += step
    }
}

/** A dashed rectangular border (empty slots, First run tiles, still-growing fruits). */
fun Modifier.dashedBorder(color: Color, width: Float, dash: Float, gap: Float): Modifier = drawBehind {
    val w = width.dp.toPx()
    drawRect(
        color,
        topLeft = Offset(w / 2, w / 2),
        size = Size(size.width - w, size.height - w),
        style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash.dp.toPx(), gap.dp.toPx()))),
    )
}

/** A rule along the top edge (headers, sheets). */
fun Modifier.topRule(color: Color, width: Float): Modifier = drawBehind {
    drawRect(color, size = Size(size.width, width.dp.toPx()))
}

/** A rule along the bottom edge (the 3 dp header rule). */
fun Modifier.bottomRule(color: Color, width: Float): Modifier = drawBehind {
    val w = width.dp.toPx()
    drawRect(color, topLeft = Offset(0f, size.height - w), size = Size(size.width, w))
}

/** Cartridge silhouette: the top-right corner clipped (UI-SPEC 1.1). */
object CartridgeShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val cut = minOf(size.width, size.height) * 0.18f
        return Outline.Generic(
            Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width - cut, 0f)
                lineTo(size.width, cut)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            },
        )
    }
}

/** Glyphs drawn in place of an icon font. */
enum class Glyph { PLAY, FIND, CLOSE, CHEVRON, CHECK }

@Composable
fun GlyphIcon(glyph: Glyph, color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val stroke = Stroke(s * 0.14f, cap = StrokeCap.Square)
        when (glyph) {
            Glyph.PLAY -> drawPath(
                Path().apply { moveTo(s * 0.18f, s * 0.08f); lineTo(s * 0.92f, s * 0.5f); lineTo(s * 0.18f, s * 0.92f); close() },
                color,
            )
            Glyph.FIND -> {
                drawCircle(color, radius = s * 0.3f, center = Offset(s * 0.42f, s * 0.42f), style = stroke)
                drawLine(color, Offset(s * 0.64f, s * 0.64f), Offset(s * 0.92f, s * 0.92f), s * 0.14f, StrokeCap.Square)
            }
            Glyph.CLOSE -> {
                drawLine(color, Offset(s * 0.15f, s * 0.15f), Offset(s * 0.85f, s * 0.85f), s * 0.14f, StrokeCap.Square)
                drawLine(color, Offset(s * 0.85f, s * 0.15f), Offset(s * 0.15f, s * 0.85f), s * 0.14f, StrokeCap.Square)
            }
            Glyph.CHEVRON -> drawPath(
                Path().apply { moveTo(s * 0.35f, s * 0.15f); lineTo(s * 0.7f, s * 0.5f); lineTo(s * 0.35f, s * 0.85f) },
                color,
                style = stroke,
            )
            // The mockup's tick (Launcher-Updating: M5 12.5l4.5 4.5L19 7.5 on 24).
            Glyph.CHECK -> drawPath(
                Path().apply { moveTo(s * 5 / 24, s * 12.5f / 24); lineTo(s * 9.5f / 24, s * 17 / 24); lineTo(s * 19 / 24, s * 7.5f / 24) },
                color,
                style = Stroke(s * 2.6f / 24, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

/**
 * A bottom sheet in the Fruit Basket style (UI-SPEC 3.2, 3.3, 4.3): over the scrim, square, a
 * grabber, an optional Close link, and a 3 dp top rule (2 dp on the shelf). `height` is the
 * mockup height in dp; the sheet never exceeds the window and its content scrolls itself.
 */
@Composable
fun BoxScope.FbSheet(
    onDismiss: () -> Unit,
    height: Float?,
    modifier: Modifier = Modifier,
    showsClose: Boolean = true,
    onShelf: Boolean = false,
    bottomInset: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .matchParentSize()
            .background(Ink.scrim)
            .clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss),
    )
    val ground = if (onShelf) Ink.shelf else Ink.bg
    Column(
        modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .then(if (height != null) Modifier.heightIn(max = height.dp + bottomInset) else Modifier)
            .background(ground)
            // Swallows taps so they don't reach the scrim. Not clickable(): that would merge the
            // whole sheet into one node for accessibility.
            .pointerInput(Unit) { detectTapGestures {} }
            .topRule(if (onShelf) Ink.shelfInk else Ink.ink, if (onShelf) Border.strong else Border.heavy)
            .padding(bottom = bottomInset + Spacing.s8.dp)
            // The keyboard pushes the sheet up (the cheats field).
            .imePadding(),
    ) {
        Box(Modifier.fillMaxWidth().height(Control.c44.dp).padding(horizontal = Spacing.s16.dp)) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(40.dp, 4.dp)
                    .background(if (onShelf) Ink.shelfRule else Ink.rule),
            )
            if (showsClose) LinkButton("Close", onDismiss, Modifier.align(Alignment.CenterEnd).tag("sheet.close"))
        }
        content()
    }
}

/** A centred toast-style message pinned to the bottom of a box. */
@Composable
fun BoxScope.BottomMessage(text: String, modifier: Modifier = Modifier) {
    Toast(text, modifier.align(Alignment.BottomCenter).padding(Spacing.s16.dp))
}

/** A row of content with the standard gutter. */
@Composable
fun GutterRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth().padding(horizontal = Spacing.s16.dp), verticalAlignment = Alignment.CenterVertically, content = content)

/** Test tag (the iOS accessibility identifiers, same names). */
fun Modifier.tag(id: String): Modifier = testTag(id)
