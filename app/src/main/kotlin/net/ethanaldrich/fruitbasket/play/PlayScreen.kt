package net.ethanaldrich.fruitbasket.play

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.emulation.PlaySession
import net.ethanaldrich.fruitbasket.layout.Box as LBox
import net.ethanaldrich.fruitbasket.layout.Insets
import net.ethanaldrich.fruitbasket.layout.SymmetricInsets
import net.ethanaldrich.fruitbasket.render.GameGLView
import net.ethanaldrich.fruitbasket.render.ScaleMode
import net.ethanaldrich.fruitbasket.theme.Border
import net.ethanaldrich.fruitbasket.theme.Control
import net.ethanaldrich.fruitbasket.theme.Ink
import net.ethanaldrich.fruitbasket.theme.Palette
import net.ethanaldrich.fruitbasket.theme.Spacing
import net.ethanaldrich.fruitbasket.theme.TypeScale
import net.ethanaldrich.fruitbasket.theme.TypeToken
import net.ethanaldrich.fruitbasket.theme.cased
import net.ethanaldrich.fruitbasket.theme.style

private val ground = Palette.bg.night.color
private const val TOP_BAR_HEIGHT = Control.c44

/**
 * Play (UI-SPEC 4.1/4.2; iOS `PlayScreen`): the picture at integer scale, the touch overlay, and
 * in portrait the top bar. Works in full-screen dp and positions everything from the safe-area
 * insets itself. A2 subset: Pause is a plain Resume / Quit panel until A4's PauseView.
 */
@Composable
fun PlayScreen(
    session: PlaySession,
    quit: () -> Unit,
    /** Settings › Controls…: overlay opacity and haptics on touch presses. */
    controlOpacity: Float = 1f,
    controlHaptics: Boolean = true,
) {
    val showingPause = session.pauseShown
    val hidden = session.controlsHidden

    LaunchedEffect(showingPause) {
        session.paused = showingPause
        if (showingPause) session.releaseAll()
    }
    // Notices clear themselves after 3 s (UI-SPEC 4.5).
    LaunchedEffect(session.notice) {
        val n = session.notice ?: return@LaunchedEffect
        delay(3000)
        if (session.notice == n) session.notice = null
    }

    fun handle(control: OverlayControl, began: Boolean) {
        when (control) {
            OverlayControl.Pause -> if (began) session.pauseShown = true
            OverlayControl.FastForward -> if (began) session.toggleFastForward()
            OverlayControl.Rewind -> session.holdRewind(began)
            is OverlayControl.Turbo -> if (began) session.toggleTurbo(control.bit)
            OverlayControl.Dpad, is OverlayControl.Button -> Unit
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(ground).testTag("play.root")) {
        val density = LocalDensity.current
        val dir = LocalLayoutDirection.current
        val wi = WindowInsets.safeDrawing
        val safe = with(density) {
            val left = wi.getLeft(this, dir).toDp().value
            val right = wi.getRight(this, dir).toDp().value
            Insets(
                top = wi.getTop(this).toDp().value,
                leading = if (dir == LayoutDirection.Ltr) left else right,
                bottom = wi.getBottom(this).toDp().value,
                trailing = if (dir == LayoutDirection.Ltr) right else left,
            )
        }
        val fullW = maxWidth.value
        val fullH = maxHeight.value
        val landscape = fullW > fullH
        val layout = remember(session.fruit, fullW, fullH, safe) {
            OverlayLayout.make(session.fruit, fullW, fullH, safe)
        }
        val region = gameRegion(fullW, fullH, safe, landscape, layout, session.mode, controlsHidden = hidden)

        AndroidView(
            factory = { ctx ->
                GameGLView(ctx, session.loop.frames).apply {
                    display = session.display
                    onScale = session::reportScale
                }
            },
            update = {
                it.mode = session.mode
                it.par = session.par
            },
            modifier = Modifier
                .offset(region.x.dp, region.y.dp)
                .size(region.width.dp, region.height.dp)
                .testTag("play.screen"),
        )
        // A tap on the picture brings hidden touch controls back (UI-SPEC 4.6). The GL view
        // doesn't take touches, so a transparent layer over it does.
        if (hidden) {
            Box(
                Modifier
                    .offset(region.x.dp, region.y.dp)
                    .size(region.width.dp, region.height.dp)
                    .clickable { session.controlsHidden = false },
            )
        }

        if (!landscape) {
            TopBar(
                session = session,
                rewinding = session.rewinding,
                onPause = { session.pauseShown = true },
                onRewind = session::holdRewind,
                modifier = Modifier
                    .offset((safe.leading + Spacing.s16).dp, safe.top.dp)
                    .size((fullW - safe.leading - safe.trailing - 2 * Spacing.s16).dp, TOP_BAR_HEIGHT.dp),
            )
        }

        if (!hidden) {
            TouchOverlay(
                layout = layout,
                pressed = session.touchMask,
                turbo = session.turbo,
                fastForward = session.fastForward,
                rewinding = session.rewinding,
                // Only Fill lets the picture run under the controls (UI-SPEC 4.2).
                opacity = controlOpacity * (if (landscape && session.mode == ScaleMode.FILL) 0.75f else 1f),
                haptics = controlHaptics,
                onInput = session::setTouch,
                onAction = ::handle,
            )
        } else {
            // UI-SPEC 4.6 footer: Menu pauses; a tap brings the touch controls back.
            Text(
                "☰ Pause · tap the screen to show touch controls",
                style = TypeScale.dataS.style(),
                color = Ink.shelfMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = (maxOf(safe.bottom, Spacing.s8) + Spacing.s6).dp)
                    .testTag("play.controllerFooter"),
            )
        }

        session.notice?.let { n ->
            Box(
                Modifier
                    .offset(region.x.dp, region.y.dp)
                    .size(region.width.dp, region.height.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Text(
                    n,
                    style = TypeScale.dataS.style(),
                    color = Ink.shelfInk,
                    modifier = Modifier
                        .padding(bottom = Spacing.s20.dp)
                        .background(Ink.shelf)
                        .border(Border.hairline.dp, Ink.shelfRule)
                        .padding(horizontal = Spacing.s14.dp, vertical = Spacing.s10.dp)
                        .widthIn(max = 380.dp)
                        .testTag("toast.notice"),
                )
            }
        }

        if (showingPause) {
            PausePanel(
                session = session,
                resume = { session.pauseShown = false },
                quit = quit,
            )
        }

        session.error?.let { e ->
            Box(Modifier.fillMaxSize().background(Palette.scrim.night.color), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.background(Ink.shelf).padding(Spacing.s24.dp),
                    verticalArrangement = Arrangement.spacedBy(Spacing.s16.dp),
                ) {
                    ShelfText("The core stopped", TypeScale.titleM)
                    ShelfText(e.name.lowercase(), TypeScale.dataS, Ink.shelfMuted)
                    ShelfButton("Quit", quit)
                }
            }
        }
    }
}

/**
 * Portrait: below the top bar and above the controls. Landscape: the safe area inside the
 * symmetric inset, narrowed in Integer mode so the controls never cover the picture.
 */
fun gameRegion(
    fullW: Float,
    fullH: Float,
    safe: Insets,
    landscape: Boolean,
    layout: OverlayLayout,
    mode: ScaleMode,
    controlsHidden: Boolean = false,
): LBox {
    if (landscape) {
        val i = SymmetricInsets.horizontal(safe.leading, safe.trailing, 0f)
        val safeRect = LBox(i, safe.top, fullW - 2 * i, fullH - safe.top - safe.bottom)
        if (controlsHidden || mode != ScaleMode.INTEGER) return safeRect
        return layout.clearRegion(safeRect, fullW)
    }
    val top = safe.top + TOP_BAR_HEIGHT
    // Without touch controls, the controls' space goes to the picture (UI-SPEC 1.4).
    val bottom = fullH - safe.bottom - (if (controlsHidden) 0f else layout.reservedBottom)
    return LBox(safe.leading, top, fullW - safe.leading - safe.trailing, maxOf(0f, bottom - top))
}

@Composable
private fun TopBar(
    session: PlaySession,
    rewinding: Boolean,
    onPause: () -> Unit,
    onRewind: (Boolean) -> Unit,
    modifier: Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s12.dp)) {
        ShelfButton("Pause", onPause, Modifier.testTag("play.pause"))
        Text(
            "${session.title} · ${"%.1f".format(session.info.fps)} fps",
            style = TypeScale.dataS.style(),
            color = Ink.shelfMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        when (session.fruit) {
            // Active while held (UI-SPEC 4.1).
            Fruit.CRABAPPLE -> ShelfButton(
                "Rewind", {},
                Modifier
                    .testTag("play.rewind")
                    .pointerInput(Unit) {
                        detectTapGestures(onPress = {
                            onRewind(true)
                            tryAwaitRelease()
                            onRewind(false)
                        })
                    },
                active = rewinding,
            )
            else -> ShelfButton(
                "FF", session::toggleFastForward, Modifier.testTag("play.fastForward"), active = session.fastForward,
            )
        }
    }
}

/** The A2 stand-in for PauseView: Resume and Quit on the shelf, over a scrim. */
@Composable
private fun PausePanel(session: PlaySession, resume: () -> Unit, quit: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(ground.copy(alpha = 0.5f)).clickable(onClick = resume),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.background(Ink.shelf).padding(Spacing.s24.dp).width(280.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.s12.dp),
        ) {
            ShelfText(session.fruit.title, TypeScale.nameM)
            ShelfText(session.title, TypeScale.dataS, Ink.shelfMuted)
            val scale = if (session.mode == ScaleMode.INTEGER) "Integer · ${session.scale}×" else "Fill"
            ShelfText(scale, TypeScale.dataS, Ink.shelfMuted)
            ShelfButton("Resume", resume, Modifier.testTag("pause.resume"))
            ShelfButton("Quit", quit, Modifier.testTag("pause.quit"))
        }
    }
}

@Composable
private fun ShelfText(text: String, token: TypeToken, color: Color = Ink.shelfInk) {
    Text(token.cased(text), style = token.style(), color = color)
}

/** The secondary button on the shelf: ink outline, filled when active (a toggle that's on). */
@Composable
private fun ShelfButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, active: Boolean = false) {
    Box(
        modifier
            .height(Control.c40.dp)
            .background(if (active) Ink.shelfInk else Color.Transparent)
            .border(Border.control.dp, Ink.shelfInk)
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.s12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            TypeScale.buttonS.cased(label),
            style = TypeScale.buttonS.style(),
            color = if (active) ground else Ink.shelfInk,
        )
    }
}
