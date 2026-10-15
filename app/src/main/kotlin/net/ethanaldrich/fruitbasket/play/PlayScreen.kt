package net.ethanaldrich.fruitbasket.play

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import net.ethanaldrich.fruitbasket.launcher.slotTime
import net.ethanaldrich.fruitbasket.storage.Prefs
import net.ethanaldrich.fruitbasket.ui.FbSheet
import net.ethanaldrich.fruitbasket.ui.Toast
import net.ethanaldrich.fruitbasket.ui.slotAspect
import net.ethanaldrich.fruitbasket.ui.tag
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
import net.ethanaldrich.fruitbasket.render.ScreenArrangement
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
 * insets itself.
 */
@Composable
fun PlayScreen(
    session: PlaySession,
    quit: () -> Unit,
    /** Settings: overlay opacity and haptics (Controls…), live. Null in tests: the defaults. */
    prefs: Prefs? = null,
) {
    val showingPause = session.pauseShown
    val hidden = session.controlsHidden
    prefs?.version
    val controlOpacity = prefs?.controlOpacity ?: 1f
    val controlHaptics = prefs?.controlHaptics ?: true
    var showingControls by remember { mutableStateOf(false) }
    // Pear: the stylus on the bottom screen (UI-SPEC 13).
    val stylus = remember(session) { if (session.hasTouchScreen) Stylus(session.screenMap, session::setStylus) else null }

    LaunchedEffect(showingPause) {
        session.paused = showingPause
        if (showingPause) {
            session.releaseAll()
            stylus?.lift() // Pause and backgrounding lift the pen
        }
    }
    // The Saved toast lasts 4 s; until then its slot's old files are kept for Undo (UI-SPEC 4.5).
    LaunchedEffect(session.savedToast?.id) {
        val t = session.savedToast ?: return@LaunchedEffect
        delay(4000)
        if (session.savedToast?.id == t.id) session.dismissSavedToast()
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
            OverlayControl.Dpad, is OverlayControl.Button, OverlayControl.Stick -> Unit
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
        val layout = remember(session.fruit, fullW, fullH, safe, session.sixButton) {
            OverlayLayout.make(session.fruit, fullW, fullH, safe, session.sixButton, session.isGameGear, session.durianMachine.aes)
        }
        val region = gameRegion(fullW, fullH, safe, landscape, layout, session.mode, controlsHidden = hidden)
        stylus?.region = region

        AndroidView(
            factory = { ctx ->
                GameGLView(ctx, session.loop.frames).apply {
                    display = session.display
                    screens = session.screens
                    screenMap = session.screenMap
                    onScale = session::reportScale
                }
            },
            update = {
                it.mode = session.mode
                it.par = session.par
                // Portrait stacks the DS screens; landscape uses the Pause › Screens choice.
                it.arrangement = if (landscape) session.landscapeScreens else ScreenArrangement.STACKED
            },
            modifier = Modifier
                .offset(region.x.dp, region.y.dp)
                .size(region.width.dp, region.height.dp)
                .testTag("play.screen"),
        )
        // A tap on the picture brings hidden touch controls back (UI-SPEC 4.6). The GL view
        // doesn't take touches, so a transparent layer over it does. Pear's touch screen keeps
        // taking the stylus there; a tap anywhere else brings the controls back.
        if (hidden) {
            Box(
                Modifier
                    .offset(region.x.dp, region.y.dp)
                    .size(region.width.dp, region.height.dp)
                    .then(
                        if (stylus == null) {
                            Modifier.clickable { session.controlsHidden = false }
                        } else {
                            Modifier.pointerInput(stylus) { stylusOrShowControls(stylus, region) { session.controlsHidden = false } }
                        },
                    ),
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
                stylus = stylus,
                analogOn = session.padAnalog,
                onStick = session::setStick,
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

        // After the overlay: its Canvas covers the screen and would take these touches.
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

        Toasts(session, region)

        if (showingPause) {
            val resume = {
                showingControls = false
                session.pauseShown = false
            }
            if (landscape) {
                // A right-side panel over a scrim (UI-SPEC 4.4).
                Box(Modifier.fillMaxSize().background(ground.copy(alpha = 0.5f)).clickable(onClick = resume))
                PauseView(
                    session, landscape = true, resume = resume, quit = quit, showControls = { showingControls = true },
                    modifier = Modifier.align(Alignment.CenterEnd).landscapePausePanel(safe.trailing).tag("pause.panel"),
                )
            } else {
                // The bottom sheet (UI-SPEC 4.3).
                FbSheet(resume, pauseSheetHeight(session), Modifier.tag("pause.sheet"), showsClose = false, onShelf = true, bottomInset = safe.bottom.dp) {
                    PauseView(session, landscape = false, resume = resume, quit = quit, showControls = { showingControls = true })
                }
            }
            if (showingControls) {
                FbSheet({ showingControls = false }, 360f, Modifier.tag("controls.sheet"), onShelf = true, bottomInset = safe.bottom.dp) {
                    ControlsSettings(session, prefs)
                }
            }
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
 * With the touch controls hidden (Pear): a finger on the touch screen is the stylus; a tap
 * anywhere else brings the controls back. Positions arrive relative to the game region.
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.stylusOrShowControls(
    stylus: Stylus,
    region: LBox,
    showControls: () -> Unit,
) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            for (change in event.changes) {
                // The overlay's full-screen dp space, as the Stylus expects.
                val x = region.x + change.position.x / density
                val y = region.y + change.position.y / density
                when {
                    stylus.owns(change.id) -> if (change.pressed) stylus.move(change.id, x, y) else stylus.up(change.id)
                    change.pressed && !change.previousPressed -> if (!stylus.down(change.id, x, y)) showControls()
                }
                change.consume()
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
                // No click handler: clickable would consume the press before onPress sees it.
                "Rewind", null,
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
            // No fast-forward or rewind for DS; keep the title centred (UI-SPEC 13).
            Fruit.PEAR -> Spacer(Modifier.size(Control.c44.dp, Control.c40.dp))
            else -> ShelfButton(
                "FF", session::toggleFastForward, Modifier.testTag("play.fastForward"), active = session.fastForward,
            )
        }
    }
}

/** The Saved toast (with Undo) and notices, over the bottom of the game region (UI-SPEC 4.5). */
@Composable
private fun Toasts(session: PlaySession, region: LBox) {
    val saved = session.savedToast
    val notice = session.notice
    if (saved == null && notice == null) return
    Box(
        Modifier
            .offset(region.x.dp, region.y.dp)
            .size(region.width.dp, region.height.dp)
            .padding(horizontal = Spacing.s16.dp, vertical = Spacing.s20.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (saved != null) {
            val detail = saved.replaced?.let { "${slotTime(saved.savedAt)} · replaced ${slotTime(it)}" } ?: "${slotTime(saved.savedAt)} · new"
            Toast(
                "State ${saved.slot} saved",
                Modifier.tag("toast.saved"),
                detail = detail,
                thumbnail = saved.thumbnail,
                thumbnailAspect = session.game.slotAspect,
                actionTitle = "Undo",
                action = session::undoLastSave,
            )
        } else if (notice != null) {
            Toast(notice, Modifier.tag("toast.notice"))
        }
    }
}

@Composable
private fun ShelfText(text: String, token: TypeToken, color: Color = Ink.shelfInk) {
    Text(token.cased(text), style = token.style(), color = color)
}

/** The secondary button on the shelf: ink outline, filled when active (a toggle that's on). */
@Composable
private fun ShelfButton(label: String, onClick: (() -> Unit)?, modifier: Modifier = Modifier, active: Boolean = false) {
    Box(
        modifier
            .height(Control.c40.dp)
            .background(if (active) Ink.shelfInk else Color.Transparent)
            .border(Border.control.dp, Ink.shelfInk)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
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
