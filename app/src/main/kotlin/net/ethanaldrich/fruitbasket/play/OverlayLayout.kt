package net.ethanaldrich.fruitbasket.play

import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.layout.Box
import net.ethanaldrich.fruitbasket.layout.Insets
import net.ethanaldrich.fruitbasket.layout.Pt
import net.ethanaldrich.fruitbasket.layout.SymmetricInsets
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/** What a touch-overlay control does. */
sealed interface OverlayControl {
    data object Dpad : OverlayControl
    data class Button(val bit: InputMask) : OverlayControl

    /** NES Turbo toggle under a face button (tap to flip). */
    data class Turbo(val bit: InputMask) : OverlayControl
    data object Pause : OverlayControl

    /** GBA / GB / SNES fast-forward toggle (landscape overlay; portrait has it in the top bar). */
    data object FastForward : OverlayControl

    /** NES rewind, active while held. */
    data object Rewind : OverlayControl

    /**
     * Kumquat's analog nub (UI-SPEC 20), Starfruit's stick (21): a virtual stick. A touch that
     * starts on it stays bound to it; its offset from the centre, clamped to the circle, is the
     * left stick.
     */
    data object Stick : OverlayControl

    /** Stable id fragment for test tags ("pause", "a", "turbo.b", "dpad"). */
    val identifier: String
        get() = when (this) {
            Dpad -> "dpad"
            is Button -> buttonName(bit)
            is Turbo -> "turbo.${buttonName(bit)}"
            Pause -> "pause"
            FastForward -> "fastForward"
            Rewind -> "rewind"
            Stick -> "nub"
        }

    val accessibilityName: String
        get() = when (this) {
            Dpad -> "D-pad"
            is Button -> when (bit) {
                InputMask.C_UP -> "C up"
                InputMask.C_DOWN -> "C down"
                InputMask.C_LEFT -> "C left"
                InputMask.C_RIGHT -> "C right"
                else -> buttonName(bit).replaceFirstChar { it.uppercase() }
            }
            is Turbo -> "Turbo ${buttonName(bit).uppercase()}"
            Pause -> "Pause"
            FastForward -> "Fast forward"
            Rewind -> "Rewind"
            Stick -> "Analog nub"
        }

    companion object {
        /** Name of a single button bit. */
        fun buttonName(bit: InputMask): String = when (bit) {
            InputMask.A -> "a"
            InputMask.B -> "b"
            InputMask.SELECT -> "select"
            InputMask.START -> "start"
            InputMask.RIGHT -> "right"
            InputMask.LEFT -> "left"
            InputMask.UP -> "up"
            InputMask.DOWN -> "down"
            InputMask.R -> "r"
            InputMask.L -> "l"
            InputMask.X -> "x"
            InputMask.Y -> "y"
            InputMask.L2 -> "l2"
            InputMask.R2 -> "r2"
            InputMask.L3 -> "l3"
            InputMask.R3 -> "r3"
            InputMask.ANALOG -> "analog"
            InputMask.C_UP -> "cUp"
            InputMask.C_DOWN -> "cDown"
            InputMask.C_LEFT -> "cLeft"
            InputMask.C_RIGHT -> "cRight"
            else -> "mask${bit.raw}"
        }
    }
}

enum class OverlayShape { CIRCLE, RECT, SHOULDER_LEFT, SHOULDER_RIGHT, CROSS, STICK }

data class OverlayItem(
    val control: OverlayControl,
    /** Full-screen coordinates, dp. */
    val frame: Box,
    val shape: OverlayShape,
    val label: String,
)

/**
 * One finger on the overlay. A touch that starts on the d-pad stays bound to it while it slides
 * (UI-SPEC 4.1: slide between directions without lifting), even past the d-pad's edge; one that
 * starts on the nub stays bound to the nub (UI-SPEC 20).
 */
data class OverlayTouch(val point: Pt, val startedOnDpad: Boolean, val startedOnStick: Boolean = false)

/**
 * Touch-control positions for a fruit and orientation (UI-SPEC 4.1/4.2), in full-screen dp,
 * anchored to the safe area: portrait offsets are measured up from the safe-area bottom, and
 * landscape controls sit inside the symmetric inset (UI-SPEC 1.3). Pure, so tests can cover
 * placement and hit-testing. A port of iOS `OverlayLayout` (points become dp).
 */
data class OverlayLayout(
    val items: List<OverlayItem>,
    /**
     * Portrait: height above the safe-area bottom that the controls occupy; the game region
     * ends there. Landscape: 0 (the controls overlay the margins).
     */
    val reservedBottom: Float,
) {
    val dpad: OverlayItem? get() = items.firstOrNull { it.control == OverlayControl.Dpad }

    /** Kumquat's nub, if the layout has one. */
    val stick: OverlayItem? get() = items.firstOrNull { it.control == OverlayControl.Stick }

    /**
     * The nub's position for the touches: the first one bound to it, as -1..1 on each axis (y
     * down), or null when no finger is on it (the stick springs back to the centre).
     */
    fun stickPosition(touches: List<OverlayTouch>): Pt? {
        val s = stick ?: return null
        val t = touches.firstOrNull { it.startedOnStick } ?: return null
        return stickOffset(s.frame, t.point)
    }

    /**
     * Landscape: the widest region centred on the screen that no control covers, inside
     * `safeRect` (UI-SPEC 4.2: in Integer mode the controls never cover the picture).
     */
    fun clearRegion(safeRect: Box, screenWidth: Float): Box {
        val mid = screenWidth / 2
        val leftLimit = items.filter { it.frame.midX < mid }.maxOfOrNull { it.frame.maxX } ?: safeRect.minX
        val rightLimit = items.filter { it.frame.midX >= mid }.minOfOrNull { it.frame.minX } ?: safeRect.maxX
        val half = maxOf(0f, minOf(mid - maxOf(leftLimit, safeRect.minX), minOf(rightLimit, safeRect.maxX) - mid))
        return Box(mid - half, safeRect.minY, 2 * half, safeRect.height)
    }

    /** The input bits for all current touches (d-pad and buttons; toggles and actions excluded). */
    fun mask(touches: List<OverlayTouch>): InputMask {
        var mask = InputMask.NONE
        val pad = dpad
        for (touch in touches) {
            if (touch.startedOnStick) continue
            if (touch.startedOnDpad && pad != null) {
                mask += directions(pad.frame, touch.point)
            } else {
                val c = control(touch.point)
                if (c is OverlayControl.Button) mask += c.bit
            }
        }
        return mask
    }

    /**
     * The control under a point: buttons and toggles by their slop-grown frames (nearest centre
     * wins on overlap), the d-pad by its frame (with half the slop).
     */
    fun control(point: Pt): OverlayControl? =
        items.filter { item ->
            val grow = if (item.control == OverlayControl.Dpad || item.control == OverlayControl.Stick) BUTTON_SLOP / 2 else BUTTON_SLOP
            point in item.frame.inset(-grow, -grow)
        }.minByOrNull { it.frame.center.distanceTo(point) }?.control

    companion object {
        /** Extra slop around buttons, so a thumb slightly off the drawing still counts. */
        const val BUTTON_SLOP = 8f

        /** Fraction of the d-pad radius with no direction. */
        const val DPAD_DEAD_ZONE = 0.18f

        /** Fraction of the nub's radius that reads as centred (UI-SPEC 20). */
        const val STICK_DEAD_ZONE = 0.10f

        /**
         * A finger's offset from the nub's centre, clamped to its circle, as -1..1 on each axis
         * (y down); (0, 0) inside the dead zone.
         */
        fun stickOffset(stick: Box, point: Pt): Pt {
            val radius = stick.width / 2
            var dx = (point.x - stick.midX) / radius
            var dy = (point.y - stick.midY) / radius
            val r = sqrt(dx * dx + dy * dy)
            if (r <= STICK_DEAD_ZONE) return Pt(0f, 0f)
            if (r > 1f) {
                dx /= r
                dy /= r
            }
            return Pt(dx, dy)
        }

        /** -1..1 as CORE-ABI's axis range, -32768..32767. */
        fun axisValue(v: Float): Short = (v.coerceIn(-1f, 1f) * if (v < 0) 32768f else 32767f).toInt().toShort()

        /**
         * Eight-way d-pad. Each cardinal covers 135 degrees, so the 45-degree wedges between two
         * cardinals give the diagonal; a small centre dead zone gives nothing.
         */
        fun directions(dpad: Box, point: Pt): InputMask {
            val dx = point.x - dpad.midX
            val dy = dpad.midY - point.y // y up
            val r = sqrt(dx * dx + dy * dy)
            if (r <= dpad.width / 2 * DPAD_DEAD_ZONE) return InputMask.NONE
            val angle = Math.toDegrees(atan2(dy, dx).toDouble()) // -180...180, 0 = right
            var mask = InputMask.NONE
            if (abs(angle) < 67.5) mask += InputMask.RIGHT
            if (abs(angle) > 112.5) mask += InputMask.LEFT
            if (angle > 22.5 && angle < 157.5) mask += InputMask.UP
            if (angle < -22.5 && angle > -157.5) mask += InputMask.DOWN
            return mask
        }

        /**
         * `sixButton`: Kiwi's Avenue Pad 6 (III-VI), Plum's 6-button pad (X Y Z, Mode). `gameGear`: Cherry's Game Gear (Start rather
         * than the Master System's Pause). `aes`: Durian's AES (Select rather than the MVS's Coin).
         * Ignored by the other fruits.
         */
        fun make(
            fruit: Fruit,
            width: Float,
            height: Float,
            safe: Insets,
            sixButton: Boolean = false,
            gameGear: Boolean = false,
            aes: Boolean = false,
        ): OverlayLayout {
            val landscape = width > height
            return when (fruit) {
                Fruit.STRAWBERRY -> if (landscape) gbaLandscape(width, height, safe) else gbaPortrait(width, height, safe)
                Fruit.OLIVE -> if (landscape) gbLandscape(width, height, safe) else gbPortrait(width, height, safe)
                Fruit.CRABAPPLE -> if (landscape) nesLandscape(width, height, safe) else nesPortrait(width, height, safe)
                Fruit.MULBERRY -> if (landscape) snesLandscape(width, height, safe) else snesPortrait(width, height, safe)
                Fruit.PEAR -> if (landscape) pearLandscape(width, height, safe) else pearPortrait(width, height, safe)
                Fruit.FIG -> if (landscape) figLandscape(width, height, safe) else figPortrait(width, height, safe)
                Fruit.COCONUT -> if (landscape) coconutLandscape(width, height, safe) else coconutPortrait(width, height, safe)
                Fruit.KIWI -> if (landscape) kiwiLandscape(width, height, safe, sixButton) else kiwiPortrait(width, height, safe, sixButton)
                Fruit.CHERRY -> if (landscape) cherryLandscape(width, height, safe, gameGear) else cherryPortrait(width, height, safe, gameGear)
                Fruit.DURIAN -> if (landscape) durianLandscape(width, height, safe, aes) else durianPortrait(width, height, safe, aes)
                Fruit.PLUM -> if (landscape) plumLandscape(width, height, safe, sixButton) else plumPortrait(width, height, safe, sixButton)
                Fruit.KUMQUAT -> if (landscape) kumquatLandscape(width, height, safe) else kumquatPortrait(width, height, safe)
                Fruit.STARFRUIT -> if (landscape) starfruitLandscape(width, height, safe) else starfruitPortrait(width, height, safe)
            }
        }

        // ---- Layouts (sizes from UI-SPEC 4.1/4.2; mockup offsets re-anchored to the safe area) ----

        private fun item(control: OverlayControl, x: Float, y: Float, w: Float, h: Float, shape: OverlayShape, label: String) =
            OverlayItem(control, Box(x, y, w, h), shape, label)

        private fun button(bit: InputMask, x: Float, y: Float, w: Float, h: Float, shape: OverlayShape, label: String) =
            item(OverlayControl.Button(bit), x, y, w, h, shape, label)

        private fun gbaPortrait(w: Float, h: Float, safe: Insets): OverlayLayout {
            val sb = h - safe.bottom // safe-area bottom
            val l = safe.leading + 20
            val r = w - safe.trailing - 20
            val face = Box(r - 170, sb - 170 - 170, 170f, 170f)
            val ssY = sb - 114 - 18
            return OverlayLayout(
                listOf(
                    button(InputMask.L, l, sb - 380 - 44, 112f, 44f, OverlayShape.SHOULDER_LEFT, "L"),
                    button(InputMask.R, r - 112, sb - 380 - 44, 112f, 44f, OverlayShape.SHOULDER_RIGHT, "R"),
                    item(OverlayControl.Dpad, l, sb - 178 - 156, 156f, 156f, OverlayShape.CROSS, ""),
                    button(InputMask.A, face.maxX - 76, face.minY, 76f, 76f, OverlayShape.CIRCLE, "A"),
                    button(InputMask.B, face.minX, face.maxY - 76, 76f, 76f, OverlayShape.CIRCLE, "B"),
                    button(InputMask.SELECT, w / 2 - 12 - 72, ssY, 72f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.START, w / 2 + 12, ssY, 72f, 36f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 380f + 44 + 8,
            )
        }

        /**
         * Olive-Play: d-pad 156 at left 20, A/B 76 in a 170 box at right 20 (A upper-right),
         * Select/Start below. No shoulders.
         */
        private fun gbPortrait(w: Float, h: Float, safe: Insets): OverlayLayout {
            val sb = h - safe.bottom
            val l = safe.leading + 20
            val r = w - safe.trailing - 20
            val face = Box(r - 170, sb - 146 - 170, 170f, 170f)
            val ssY = sb - 114 - 18
            return OverlayLayout(
                listOf(
                    item(OverlayControl.Dpad, l, sb - 154 - 156, 156f, 156f, OverlayShape.CROSS, ""),
                    button(InputMask.A, face.maxX - 76, face.minY, 76f, 76f, OverlayShape.CIRCLE, "A"),
                    button(InputMask.B, face.minX, face.maxY - 76, 76f, 76f, OverlayShape.CIRCLE, "B"),
                    button(InputMask.SELECT, w / 2 - 12 - 72, ssY, 72f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.START, w / 2 + 12, ssY, 72f, 36f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 146f + 170 + 8,
            )
        }

        /**
         * Olive-Play-Land: d-pad 150, A/B 72 in a 168x160 box, inside the symmetric inset.
         * Bottom row as on GBA: Pause + Select on the left, Start + FF on the right.
         */
        private fun gbLandscape(w: Float, h: Float, safe: Insets): OverlayLayout {
            val i = SymmetricInsets.horizontal(safe.leading, safe.trailing, 12f)
            val l = i
            val r = w - i
            val bottomRow = h - maxOf(safe.bottom, 8f) - 36 - 6
            val face = Box(r - 168, 112f, 168f, 160f)
            return OverlayLayout(
                listOf(
                    item(OverlayControl.Dpad, l, 112f, 150f, 150f, OverlayShape.CROSS, ""),
                    button(InputMask.A, face.maxX - 72, face.minY, 72f, 72f, OverlayShape.CIRCLE, "A"),
                    button(InputMask.B, face.minX, face.maxY - 72, 72f, 72f, OverlayShape.CIRCLE, "B"),
                    item(OverlayControl.Pause, l, bottomRow, 44f, 36f, OverlayShape.RECT, "Pause"),
                    button(InputMask.SELECT, l + 44 + 8, bottomRow, 64f, 36f, OverlayShape.RECT, "Select"),
                    item(OverlayControl.FastForward, r - 44, bottomRow, 44f, 36f, OverlayShape.RECT, "FF"),
                    button(InputMask.START, r - 44 - 8 - 64, bottomRow, 64f, 36f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 0f,
            )
        }

        /**
         * Coconut (2600) portrait (UI-SPEC 15): Olive's d-pad (156 at left 20), one round Fire
         * (bit A, 96) centred where Olive's A/B box sits, and Select (GAME SELECT) and Reset
         * (GAME RESET, bit Start) centred below. The difficulty and TV TYPE switches are in Pause.
         */
        private fun coconutPortrait(w: Float, h: Float, safe: Insets): OverlayLayout {
            val sb = h - safe.bottom
            val l = safe.leading + 20
            val r = w - safe.trailing - 20
            val face = Box(r - 170, sb - 146 - 170, 170f, 170f)
            val ssY = sb - 114 - 18
            return OverlayLayout(
                listOf(
                    item(OverlayControl.Dpad, l, sb - 154 - 156, 156f, 156f, OverlayShape.CROSS, ""),
                    button(InputMask.A, face.midX - 48, face.midY - 48, 96f, 96f, OverlayShape.CIRCLE, "Fire"),
                    button(InputMask.SELECT, w / 2 - 12 - 72, ssY, 72f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.START, w / 2 + 12, ssY, 72f, 36f, OverlayShape.RECT, "Reset"),
                ),
                reservedBottom = 146f + 170 + 8,
            )
        }

        /**
         * Coconut (2600) landscape, Olive's pattern: the d-pad (150) and Fire (96) at the sides,
         * Pause + Select bottom left, Reset + FF bottom right, inside the symmetric inset.
         */
        private fun coconutLandscape(w: Float, h: Float, safe: Insets): OverlayLayout {
            val i = SymmetricInsets.horizontal(safe.leading, safe.trailing, 12f)
            val l = i
            val r = w - i
            val bottomRow = h - maxOf(safe.bottom, 8f) - 36 - 6
            val face = Box(r - 168, 112f, 168f, 160f)
            return OverlayLayout(
                listOf(
                    item(OverlayControl.Dpad, l, 112f, 150f, 150f, OverlayShape.CROSS, ""),
                    button(InputMask.A, face.midX - 48, face.midY - 48, 96f, 96f, OverlayShape.CIRCLE, "Fire"),
                    item(OverlayControl.Pause, l, bottomRow, 44f, 36f, OverlayShape.RECT, "Pause"),
                    button(InputMask.SELECT, l + 44 + 8, bottomRow, 64f, 36f, OverlayShape.RECT, "Select"),
                    item(OverlayControl.FastForward, r - 44, bottomRow, 44f, 36f, OverlayShape.RECT, "FF"),
                    button(InputMask.START, r - 44 - 8 - 64, bottomRow, 64f, 36f, OverlayShape.RECT, "Reset"),
                ),
                reservedBottom = 0f,
            )
        }

        /**
         * Kiwi (PC Engine) portrait (UI-SPEC 16), NES-like: the 150 d-pad at left 22, II (B) and
         * I (A) at 72 on the right, Select and Run (Start) centred below. With the Avenue Pad 6,
         * two rows of three (54): III II I below, IV V VI above (III = X, IV = Y, V = L, VI = R),
         * and a 132 d-pad so the rows fit a 360 dp phone.
         */
        private fun kiwiPortrait(w: Float, h: Float, safe: Insets, six: Boolean): OverlayLayout {
            val sb = h - safe.bottom
            val l = safe.leading + 22
            val r = w - safe.trailing - 22
            val pad = if (six) 132f else 150f
            val dpad = Box(l, sb - 190 - 150 + (150 - pad) / 2, pad, pad)
            val ssY = sb - 134 - 18
            val faces = if (six) {
                sixButtonRows(r, dpad.midY + 4 - 27)
            } else {
                val a = Box(r - 72, dpad.midY - 36 - 14, 72f, 72f)
                listOf(
                    button(InputMask.B, a.minX - 16 - 72, a.minY, 72f, 72f, OverlayShape.CIRCLE, "II"),
                    button(InputMask.A, a.minX, a.minY, 72f, 72f, OverlayShape.CIRCLE, "I"),
                )
            }
            return OverlayLayout(
                listOf(OverlayItem(OverlayControl.Dpad, dpad, OverlayShape.CROSS, "")) + faces + listOf(
                    button(InputMask.SELECT, w / 2 - 12 - 72, ssY, 72f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.START, w / 2 + 12, ssY, 72f, 36f, OverlayShape.RECT, "Run"),
                ),
                reservedBottom = 190f + 150 + 12,
            )
        }

        /**
         * Kiwi (PC Engine) landscape: Pause + FF top left, the 150 d-pad, II and I (or the two rows
         * of the Avenue Pad 6) on the right, Select and Run in the bottom corners.
         */
        private fun kiwiLandscape(w: Float, h: Float, safe: Insets, six: Boolean): OverlayLayout {
            val i = SymmetricInsets.horizontal(safe.leading, safe.trailing, 12f)
            val l = i
            val r = w - i
            val bottomRow = h - maxOf(safe.bottom, 8f) - 36 - 6
            val faces = if (six) {
                sixButtonRows(r, 180f)
            } else {
                val a = Box(r - 72, 140f, 72f, 72f)
                listOf(
                    button(InputMask.B, a.minX - 12 - 72, 160f, 72f, 72f, OverlayShape.CIRCLE, "II"),
                    button(InputMask.A, a.minX, a.minY, 72f, 72f, OverlayShape.CIRCLE, "I"),
                )
            }
            return OverlayLayout(
                listOf(
                    item(OverlayControl.Pause, l, 14f, 44f, 36f, OverlayShape.RECT, "Pause"),
                    item(OverlayControl.FastForward, l + 44 + 8, 14f, 44f, 36f, OverlayShape.RECT, "FF"),
                    item(OverlayControl.Dpad, l, 112f, 150f, 150f, OverlayShape.CROSS, ""),
                ) + faces + listOf(
                    button(InputMask.SELECT, l, bottomRow, 64f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.START, r - 64, bottomRow, 64f, 36f, OverlayShape.RECT, "Run"),
                ),
                reservedBottom = 0f,
            )
        }

        /**
         * The Avenue Pad 6's buttons (54, 8 apart) ending at `right`: III II I with its top at
         * `bottomY`, IV V VI one row above.
         */
        private fun sixButtonRows(right: Float, bottomY: Float): List<OverlayItem> {
            val d = 54f
            val gap = 8f
            val x0 = right - 3 * d - 2 * gap
            val topY = bottomY - d - 10
            fun col(n: Int) = x0 + n * (d + gap)
            return listOf(
                button(InputMask.X, col(0), bottomY, d, d, OverlayShape.CIRCLE, "III"),
                button(InputMask.B, col(1), bottomY, d, d, OverlayShape.CIRCLE, "II"),
                button(InputMask.A, col(2), bottomY, d, d, OverlayShape.CIRCLE, "I"),
                button(InputMask.Y, col(0), topY, d, d, OverlayShape.CIRCLE, "IV"),
                button(InputMask.L, col(1), topY, d, d, OverlayShape.CIRCLE, "V"),
                button(InputMask.R, col(2), topY, d, d, OverlayShape.CIRCLE, "VI"),
            )
        }

        /**
         * Cherry (Master System / Game Gear) portrait (UI-SPEC 17), on Olive's offsets: the 156
         * d-pad at left 20, 1 (bit B) and 2 (bit A, the right one) side by side (76, 10 apart) at
         * the right of Olive's 170 box, so a 360 dp phone fits, and one key centred below: the Master System's Pause or the Game Gear's Start
         * (both bit Start). No Select.
         */
        private fun cherryPortrait(w: Float, h: Float, safe: Insets, gameGear: Boolean): OverlayLayout {
            val sb = h - safe.bottom
            val l = safe.leading + 20
            val r = w - safe.trailing - 20
            val face = Box(r - 170, sb - 146 - 170, 170f, 170f)
            val y = face.midY - 38
            val ssY = sb - 114 - 18
            return OverlayLayout(
                listOf(
                    item(OverlayControl.Dpad, l, sb - 154 - 156, 156f, 156f, OverlayShape.CROSS, ""),
                    button(InputMask.B, face.maxX - 76 - 10 - 76, y, 76f, 76f, OverlayShape.CIRCLE, "1"),
                    button(InputMask.A, face.maxX - 76, y, 76f, 76f, OverlayShape.CIRCLE, "2"),
                    button(InputMask.START, w / 2 - 36, ssY, 72f, 36f, OverlayShape.RECT, if (gameGear) "Start" else "Pause"),
                ),
                reservedBottom = 146f + 170 + 8,
            )
        }

        /**
         * Cherry landscape, Olive's pattern: the d-pad (150) and 1 / 2 (72) at the sides, Pause
         * bottom left, FF and the console key (Pause / Start) bottom right.
         */
        private fun cherryLandscape(w: Float, h: Float, safe: Insets, gameGear: Boolean): OverlayLayout {
            val i = SymmetricInsets.horizontal(safe.leading, safe.trailing, 12f)
            val l = i
            val r = w - i
            val bottomRow = h - maxOf(safe.bottom, 8f) - 36 - 6
            val face = Box(r - 168, 112f, 168f, 160f)
            val y = face.midY - 36
            return OverlayLayout(
                listOf(
                    item(OverlayControl.Dpad, l, 112f, 150f, 150f, OverlayShape.CROSS, ""),
                    button(InputMask.B, face.minX, y, 72f, 72f, OverlayShape.CIRCLE, "1"),
                    button(InputMask.A, face.maxX - 72, y, 72f, 72f, OverlayShape.CIRCLE, "2"),
                    item(OverlayControl.Pause, l, bottomRow, 44f, 36f, OverlayShape.RECT, "Pause"),
                    item(OverlayControl.FastForward, r - 44, bottomRow, 44f, 36f, OverlayShape.RECT, "FF"),
                    button(InputMask.START, r - 44 - 8 - 64, bottomRow, 64f, 36f, OverlayShape.RECT, if (gameGear) "Start" else "Pause"),
                ),
                reservedBottom = 0f,
            )
        }

        /** The Neo Geo pad's arc by position: north D (bit X), east B (A), south A (B), west C (Y). */
        private val NEO_LABELS = listOf("D", "B", "A", "C")

        /** Durian's left key below the pad: Coin (bit L) on an MVS, Select on an AES (UI-SPEC 18). */
        private fun durianLeftKey(aes: Boolean, x: Float, y: Float, w: Float) =
            if (aes) button(InputMask.SELECT, x, y, w, 36f, OverlayShape.RECT, "Select") else button(InputMask.L, x, y, w, 36f, OverlayShape.RECT, "Coin")

        /**
         * Durian (Neo Geo) portrait (UI-SPEC 18): Mulberry's 156 d-pad and 184 diamond (60) without
         * the shoulders, labelled A-D by position, and Coin (MVS) or Select (AES) and Start below.
         * SERVICE (L3) is controller only. Where the two don't fit side by side (a 360 dp phone),
         * a 140 d-pad and a 172 diamond (56).
         */
        private fun durianPortrait(w: Float, h: Float, safe: Insets, aes: Boolean): OverlayLayout {
            val sb = h - safe.bottom
            val l = safe.leading + 20
            val r = w - safe.trailing - 16
            val compact = r - (l + 156) < 184 + 8
            val pad = if (compact) 140f else 156f
            val box = if (compact) 172f else 184f
            val face = Box(r - box, sb - 302 + (184 - box) / 2, box, box)
            val ssY = sb - 86
            return OverlayLayout(
                listOf(item(OverlayControl.Dpad, l, sb - 288 + (156 - pad) / 2, pad, pad, OverlayShape.CROSS, "")) +
                    diamond(face, if (compact) 56f else 60f, NEO_LABELS) + listOf(
                        durianLeftKey(aes, w / 2 - 12 - 80, ssY, 80f),
                        button(InputMask.START, w / 2 + 12, ssY, 80f, 36f, OverlayShape.RECT, "Start"),
                    ),
                reservedBottom = 302f + 8,
            )
        }

        /**
         * Durian landscape: Pause + FF top left, the 132 d-pad and the 148 diamond (48) at the
         * sides, Coin / Select bottom left and Start bottom right, inside the symmetric inset.
         */
        private fun durianLandscape(w: Float, h: Float, safe: Insets, aes: Boolean): OverlayLayout {
            val i = SymmetricInsets.horizontal(safe.leading, safe.trailing, 12f)
            val l = i
            val r = w - i
            val bottomRow = h - maxOf(safe.bottom, 8f) - 36 - 6
            return OverlayLayout(
                listOf(
                    item(OverlayControl.Pause, l, 16f, 44f, 44f, OverlayShape.RECT, "Pause"),
                    item(OverlayControl.FastForward, l + 44 + 8, 16f, 44f, 44f, OverlayShape.RECT, "FF"),
                    item(OverlayControl.Dpad, l, 130f, 132f, 132f, OverlayShape.CROSS, ""),
                ) + diamond(Box(r - 148, 122f, 148f, 148f), 48f, NEO_LABELS) + listOf(
                    durianLeftKey(aes, l, bottomRow, 70f),
                    button(InputMask.START, r - 70, bottomRow, 70f, 36f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 0f,
            )
        }

        /** The Genesis pad's bottom row A B C (bits Y, B, A: west, south, east) and top row X Y Z (L, X, R). */
        private val GENESIS_BOTTOM = listOf(InputMask.Y to "A", InputMask.B to "B", InputMask.A to "C")
        private val GENESIS_TOP = listOf(InputMask.L to "X", InputMask.X to "Y", InputMask.R to "Z")

        /** Rows of three round buttons (`d`, `gap` apart) ending at `right`: `bottom` with its top at `bottomY`, `top` one row above. */
        private fun rowsOfThree(
            right: Float,
            bottomY: Float,
            d: Float,
            gap: Float,
            bottom: List<Pair<InputMask, String>>,
            top: List<Pair<InputMask, String>>?,
        ): List<OverlayItem> {
            val x0 = right - 3 * d - 2 * gap
            fun row(y: Float, keys: List<Pair<InputMask, String>>) =
                keys.mapIndexed { i, (bit, label) -> button(bit, x0 + i * (d + gap), y, d, d, OverlayShape.CIRCLE, label) }
            return row(bottomY, bottom) + (top?.let { row(bottomY - d - gap, it) } ?: emptyList())
        }

        /**
         * Plum (Genesis) portrait (UI-SPEC 19): the d-pad, A B C (56, 6 apart) at right, X Y Z
         * directly above on a 6-button pad, and Start (with Mode beside it on a 6-button pad)
         * centred below. A 132 d-pad where a 150 one doesn't fit (a 360 dp phone).
         */
        private fun plumPortrait(w: Float, h: Float, safe: Insets, six: Boolean): OverlayLayout {
            val sb = h - safe.bottom
            val l = safe.leading + 22
            val r = w - safe.trailing - 22
            val rowsW = 3 * 56f + 2 * 6
            val pad = if (r - rowsW < l + 150 + 6) 132f else 150f
            val dpad = Box(l, sb - 190 - 150 + (150 - pad) / 2, pad, pad)
            val ssY = sb - 134 - 18
            val keys = if (six) {
                listOf(
                    button(InputMask.SELECT, w / 2 - 12 - 72, ssY, 72f, 36f, OverlayShape.RECT, "Mode"),
                    button(InputMask.START, w / 2 + 12, ssY, 72f, 36f, OverlayShape.RECT, "Start"),
                )
            } else {
                listOf(button(InputMask.START, w / 2 - 36, ssY, 72f, 36f, OverlayShape.RECT, "Start"))
            }
            return OverlayLayout(
                listOf(OverlayItem(OverlayControl.Dpad, dpad, OverlayShape.CROSS, "")) +
                    rowsOfThree(r, dpad.midY - 28 + (if (six) 31 else 0), 56f, 6f, GENESIS_BOTTOM, if (six) GENESIS_TOP else null) +
                    keys,
                reservedBottom = 190f + 150 + 12,
            )
        }

        /**
         * Plum landscape: Pause + FF top left, the 150 d-pad, A B C (52) and X Y Z above on a
         * 6-button pad at right, Mode bottom left (6-button) and Start bottom right.
         */
        private fun plumLandscape(w: Float, h: Float, safe: Insets, six: Boolean): OverlayLayout {
            val i = SymmetricInsets.horizontal(safe.leading, safe.trailing, 12f)
            val l = i
            val r = w - i
            val bottomRow = h - maxOf(safe.bottom, 8f) - 36 - 6
            return OverlayLayout(
                listOf(
                    item(OverlayControl.Pause, l, 14f, 44f, 36f, OverlayShape.RECT, "Pause"),
                    item(OverlayControl.FastForward, l + 44 + 8, 14f, 44f, 36f, OverlayShape.RECT, "FF"),
                    item(OverlayControl.Dpad, l, 112f, 150f, 150f, OverlayShape.CROSS, ""),
                ) + rowsOfThree(r, 180f, 52f, 6f, GENESIS_BOTTOM, if (six) GENESIS_TOP else null) +
                    listOfNotNull(
                        if (six) button(InputMask.SELECT, l, bottomRow, 64f, 36f, OverlayShape.RECT, "Mode") else null,
                        button(InputMask.START, r - 64, bottomRow, 64f, 36f, OverlayShape.RECT, "Start"),
                    ),
                reservedBottom = 0f,
            )
        }

        private fun nesPortrait(w: Float, h: Float, safe: Insets): OverlayLayout {
            val sb = h - safe.bottom
            val l = safe.leading + 22
            val r = w - safe.trailing - 22
            val dpad = Box(l, sb - 190 - 150, 150f, 150f)
            val faceY = dpad.midY - 36 - 14
            val a = Box(r - 72, faceY, 72f, 72f)
            val b = Box(a.minX - 16 - 72, faceY, 72f, 72f)
            val ssY = sb - 134 - 18
            return OverlayLayout(
                listOf(
                    OverlayItem(OverlayControl.Dpad, dpad, OverlayShape.CROSS, ""),
                    OverlayItem(OverlayControl.Button(InputMask.B), b, OverlayShape.CIRCLE, "B"),
                    OverlayItem(OverlayControl.Button(InputMask.A), a, OverlayShape.CIRCLE, "A"),
                    item(OverlayControl.Turbo(InputMask.B), b.minX, b.maxY + 8, 72f, 28f, OverlayShape.RECT, "Turbo"),
                    item(OverlayControl.Turbo(InputMask.A), a.minX, a.maxY + 8, 72f, 28f, OverlayShape.RECT, "Turbo"),
                    button(InputMask.SELECT, w / 2 - 12 - 72, ssY, 72f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.START, w / 2 + 12, ssY, 72f, 36f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 190f + 150 + 12,
            )
        }

        private fun gbaLandscape(w: Float, h: Float, safe: Insets): OverlayLayout {
            val i = SymmetricInsets.horizontal(safe.leading, safe.trailing, 12f)
            val l = i
            val r = w - i
            val bottomRow = h - maxOf(safe.bottom, 8f) - 36 - 6
            val face = Box(r - 124, 112f, 124f, 136f)
            return OverlayLayout(
                listOf(
                    button(InputMask.L, l, 14f, 104f, 40f, OverlayShape.SHOULDER_LEFT, "L"),
                    button(InputMask.R, r - 104, 14f, 104f, 40f, OverlayShape.SHOULDER_RIGHT, "R"),
                    item(OverlayControl.Dpad, l, 120f, 120f, 120f, OverlayShape.CROSS, ""),
                    button(InputMask.A, face.maxX - 62, face.minY, 62f, 62f, OverlayShape.CIRCLE, "A"),
                    button(InputMask.B, face.minX, face.maxY - 62, 62f, 62f, OverlayShape.CIRCLE, "B"),
                    item(OverlayControl.Pause, l, bottomRow, 44f, 36f, OverlayShape.RECT, "Pause"),
                    button(InputMask.SELECT, l + 44 + 8, bottomRow, 64f, 36f, OverlayShape.RECT, "Select"),
                    item(OverlayControl.FastForward, r - 44, bottomRow, 44f, 36f, OverlayShape.RECT, "FF"),
                    button(InputMask.START, r - 44 - 8 - 64, bottomRow, 64f, 36f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 0f,
            )
        }

        /**
         * Mulberry-Play: L/R 112x44 above the pads, d-pad 156 at left 20, the four faces (60) in
         * a 184 diamond at right 16 (X north, A east, B south, Y west), Select/Start centred.
         */
        private fun snesPortrait(w: Float, h: Float, safe: Insets): OverlayLayout {
            val sb = h - safe.bottom
            val l = safe.leading + 16
            val r = w - safe.trailing - 16
            val face = Box(r - 184, sb - 302, 184f, 184f)
            val ssY = sb - 86
            return OverlayLayout(
                listOf(
                    button(InputMask.L, l, sb - 378, 112f, 44f, OverlayShape.SHOULDER_LEFT, "L"),
                    button(InputMask.R, r - 112, sb - 378, 112f, 44f, OverlayShape.SHOULDER_RIGHT, "R"),
                    item(OverlayControl.Dpad, safe.leading + 20, sb - 288, 156f, 156f, OverlayShape.CROSS, ""),
                ) + diamond(face, 60f) + listOf(
                    button(InputMask.SELECT, w / 2 - 12 - 80, ssY, 80f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.START, w / 2 + 12, ssY, 80f, 36f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 378f + 8,
            )
        }

        /**
         * Mulberry-Play-Land: Pause + FF top left, L/R 136x44 below them, d-pad 140, the faces
         * (52) in a 168 diamond, Select/Start in the bottom corners. Inside the symmetric inset.
         */
        private fun snesLandscape(w: Float, h: Float, safe: Insets): OverlayLayout {
            val i = SymmetricInsets.horizontal(safe.leading, safe.trailing, 12f)
            val l = i
            val r = w - i
            val bottomRow = h - maxOf(safe.bottom, 8f) - 36 - 6
            val face = Box(r - 168, 130f, 168f, 168f)
            return OverlayLayout(
                listOf(
                    item(OverlayControl.Pause, l, 16f, 44f, 44f, OverlayShape.RECT, "Pause"),
                    item(OverlayControl.FastForward, l + 44 + 8, 16f, 44f, 44f, OverlayShape.RECT, "FF"),
                    button(InputMask.L, l, 72f, 136f, 44f, OverlayShape.SHOULDER_LEFT, "L"),
                    button(InputMask.R, r - 136, 72f, 136f, 44f, OverlayShape.SHOULDER_RIGHT, "R"),
                    item(OverlayControl.Dpad, l, 140f, 140f, 140f, OverlayShape.CROSS, ""),
                ) + diamond(face, 52f) + listOf(
                    button(InputMask.SELECT, l, bottomRow, 76f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.START, r - 76, bottomRow, 76f, 36f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 0f,
            )
        }

        /**
         * Fig (PS1) portrait (UI-SPEC 14): L2 (112x40) over L1 (112x44) at left, R2 over R1 at
         * right; the 156 d-pad at left 20; the faces (60) in a 184 diamond at right 16 (X north =
         * Triangle, A east = Circle, B south = Cross, Y west = Square), labelled as on the pad;
         * Select, Analog and Start (72x36) centred below. Analog sends bit 16 and lights while
         * the pad is in analog mode.
         */
        private fun figPortrait(w: Float, h: Float, safe: Insets): OverlayLayout {
            val sb = h - safe.bottom
            val l = safe.leading + 16
            val r = w - safe.trailing - 16
            val face = Box(r - 184, sb - 302, 184f, 184f)
            val ssY = sb - 86
            val l1Y = sb - 378
            val l2Y = l1Y - 6 - 40
            return OverlayLayout(
                listOf(
                    button(InputMask.L2, l, l2Y, 112f, 40f, OverlayShape.SHOULDER_LEFT, "L2"),
                    button(InputMask.L, l, l1Y, 112f, 44f, OverlayShape.SHOULDER_LEFT, "L1"),
                    button(InputMask.R2, r - 112, l2Y, 112f, 40f, OverlayShape.SHOULDER_RIGHT, "R2"),
                    button(InputMask.R, r - 112, l1Y, 112f, 44f, OverlayShape.SHOULDER_RIGHT, "R1"),
                    item(OverlayControl.Dpad, safe.leading + 20, sb - 288, 156f, 156f, OverlayShape.CROSS, ""),
                ) + diamond(face, 60f, PS_LABELS) + listOf(
                    button(InputMask.SELECT, w / 2 - 36 - 12 - 72, ssY, 72f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.ANALOG, w / 2 - 36, ssY, 72f, 36f, OverlayShape.RECT, "Analog"),
                    button(InputMask.START, w / 2 + 36 + 12, ssY, 72f, 36f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 378f + 6 + 40 + 8,
            )
        }

        /**
         * Fig (PS1) landscape (UI-SPEC 14): Pause + FF top left; L2 over L1 and R2 over R1
         * (120x40) below the top edge; the 132 d-pad and the face diamond (148, 48 faces) at the
         * sides; Select bottom left, Analog + Start bottom right. Inside the symmetric inset and
         * at most 148 dp in from it.
         */
        private fun figLandscape(w: Float, h: Float, safe: Insets): OverlayLayout {
            val i = SymmetricInsets.horizontal(safe.leading, safe.trailing, 12f)
            val l = i
            val r = w - i
            val bottomRow = h - maxOf(safe.bottom, 8f) - 36 - 6
            return OverlayLayout(
                listOf(
                    item(OverlayControl.Pause, l, 16f, 44f, 44f, OverlayShape.RECT, "Pause"),
                    item(OverlayControl.FastForward, l + 44 + 8, 16f, 44f, 44f, OverlayShape.RECT, "FF"),
                    button(InputMask.L2, l, 68f, 120f, 40f, OverlayShape.SHOULDER_LEFT, "L2"),
                    button(InputMask.L, l, 114f, 120f, 40f, OverlayShape.SHOULDER_LEFT, "L1"),
                    button(InputMask.R2, r - 120, 68f, 120f, 40f, OverlayShape.SHOULDER_RIGHT, "R2"),
                    button(InputMask.R, r - 120, 114f, 120f, 40f, OverlayShape.SHOULDER_RIGHT, "R1"),
                    item(OverlayControl.Dpad, l, 166f, 132f, 132f, OverlayShape.CROSS, ""),
                ) + diamond(Box(r - 148, 162f, 148f, 148f), 48f, PS_LABELS) + listOf(
                    button(InputMask.SELECT, l, bottomRow, 70f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.ANALOG, r - 70 - 8 - 70, bottomRow, 70f, 36f, OverlayShape.RECT, "Analog"),
                    button(InputMask.START, r - 70, bottomRow, 70f, 36f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 0f,
            )
        }

        /**
         * Kumquat (PSP) portrait (UI-SPEC 20): L and R (112x44) at the top corners, 440 dp above the
         * safe-area bottom; the d-pad (140) at left 20 below L, the nub (104) under it and centred
         * on it; the face diamond (168, 56 faces) at right 16, level with the d-pad; Select and
         * Start (72x36) centred along the bottom. The faces by position: triangle north (X),
         * circle east (A), cross south (B), square west (Y).
         */
        private fun kumquatPortrait(w: Float, h: Float, safe: Insets): OverlayLayout {
            val sb = h - safe.bottom
            val l = safe.leading + 20
            val r = w - safe.trailing - 16
            val topY = sb - 440
            val padY = topY + 44 + 16 // the 168 diamond, centred on the d-pad, clears R
            val pad = Box(l, padY, 140f, 140f)
            val ssY = sb - 86
            return OverlayLayout(
                listOf(
                    button(InputMask.L, l, topY, 112f, 44f, OverlayShape.SHOULDER_LEFT, "L"),
                    button(InputMask.R, w - safe.trailing - 20 - 112, topY, 112f, 44f, OverlayShape.SHOULDER_RIGHT, "R"),
                    item(OverlayControl.Dpad, pad.x, pad.y, pad.width, pad.height, OverlayShape.CROSS, ""),
                    item(OverlayControl.Stick, pad.midX - 52, pad.maxY + 12, 104f, 104f, OverlayShape.STICK, ""),
                ) + diamond(Box(r - 168, padY - 14, 168f, 168f), 56f, PS_LABELS) + listOf(
                    button(InputMask.SELECT, w / 2 - 12 - 72, ssY, 72f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.START, w / 2 + 12, ssY, 72f, 36f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 440f + 8,
            )
        }

        /**
         * Kumquat (PSP) landscape (UI-SPEC 20): Pause + FF top left; L and R (120x40) below the top
         * edge; the d-pad (120) under L with the nub (88) under it; the diamond (120, 40 faces)
         * under R; Select + Start bottom right. Inside the symmetric inset and at most 120 dp in
         * from it, so the 3x picture fits between the controls.
         */
        private fun kumquatLandscape(w: Float, h: Float, safe: Insets): OverlayLayout {
            val i = SymmetricInsets.horizontal(safe.leading, safe.trailing, 12f)
            val l = i
            val r = w - i
            val bottomRow = h - maxOf(safe.bottom, 8f) - 36 - 6
            val pad = Box(l, 116f, 120f, 120f)
            return OverlayLayout(
                listOf(
                    item(OverlayControl.Pause, l, 16f, 44f, 44f, OverlayShape.RECT, "Pause"),
                    item(OverlayControl.FastForward, l + 44 + 8, 16f, 44f, 44f, OverlayShape.RECT, "FF"),
                    button(InputMask.L, l, 68f, 120f, 40f, OverlayShape.SHOULDER_LEFT, "L"),
                    button(InputMask.R, r - 120, 68f, 120f, 40f, OverlayShape.SHOULDER_RIGHT, "R"),
                    item(OverlayControl.Dpad, pad.x, pad.y, pad.width, pad.height, OverlayShape.CROSS, ""),
                    item(OverlayControl.Stick, pad.midX - 44, pad.maxY + 8, 88f, 88f, OverlayShape.STICK, ""),
                ) + diamond(Box(r - 120, 116f, 120f, 120f), 40f, PS_LABELS) + listOf(
                    // 56 wide, so the pair stays within 120 of the inset too.
                    button(InputMask.SELECT, r - 56 - 8 - 56, bottomRow, 56f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.START, r - 56, bottomRow, 56f, 36f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 0f,
            )
        }

        /**
         * Starfruit (N64) portrait (UI-SPEC 21), from the top, 440 dp above the safe-area bottom: L
         * and R (88x44) at the top corners, Z (88x44) under L; the d-pad (120) at left 20 with the
         * stick (128) under it, centred on it; the C buttons (a 132 diamond of 44 keys) at right 16,
         * level with the d-pad, and under them B (52) up and left of A (64), as on the pad; Start
         * (72x36) centred along the bottom. A is bit B (south) and B is bit Y (west), by position.
         */
        private fun starfruitPortrait(w: Float, h: Float, safe: Insets): OverlayLayout {
            val sb = h - safe.bottom
            val l = safe.leading + 20
            val r = w - safe.trailing - 16
            val topY = sb - 440
            val pad = Box(l, topY + 104, 120f, 120f)
            val c = Box(r - 132, pad.midY - 66, 132f, 132f)
            val a = Box(r - 64, c.maxY + 20, 64f, 64f)
            val b = Box(a.minX - 8 - 52, c.maxY + 8, 52f, 52f)
            return OverlayLayout(
                listOf(
                    button(InputMask.L, l, topY, 88f, 44f, OverlayShape.SHOULDER_LEFT, "L"),
                    button(InputMask.R, w - safe.trailing - 20 - 88, topY, 88f, 44f, OverlayShape.SHOULDER_RIGHT, "R"),
                    button(InputMask.L2, l, topY + 44 + 8, 88f, 44f, OverlayShape.SHOULDER_LEFT, "Z"),
                    item(OverlayControl.Dpad, pad.x, pad.y, pad.width, pad.height, OverlayShape.CROSS, ""),
                    item(OverlayControl.Stick, pad.midX - 64, pad.maxY + 8, 128f, 128f, OverlayShape.STICK, ""),
                ) + cButtons(c, 44f) + listOf(
                    OverlayItem(OverlayControl.Button(InputMask.Y), b, OverlayShape.CIRCLE, "B"),
                    OverlayItem(OverlayControl.Button(InputMask.B), a, OverlayShape.CIRCLE, "A"),
                    button(InputMask.START, w / 2 - 36, sb - 36 - 12, 72f, 36f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 440f + 8,
            )
        }

        /**
         * Starfruit (N64) landscape (UI-SPEC 21): Pause + FF top left; L and Z (72x36) side by side
         * below them, R (72x36) at right; the d-pad (100) under L and the stick (108) under it; the
         * C diamond (112, 36 keys) under R with B (44) and A (56) under it; Start (64x32) bottom
         * right. Inside the symmetric inset and at most 150 dp in from it, so the 4:3 picture fits
         * between the controls.
         */
        private fun starfruitLandscape(w: Float, h: Float, safe: Insets): OverlayLayout {
            val i = SymmetricInsets.horizontal(safe.leading, safe.trailing, 12f)
            val l = i
            val r = w - i
            val bottomRow = h - maxOf(safe.bottom, 8f) - 32 - 6
            val stick = Box(l, 112f + 100 + 8, 108f, 108f)
            val c = Box(r - 112, 112f, 112f, 112f)
            val a = Box(r - 56, c.maxY + 10, 56f, 56f)
            val b = Box(a.minX - 6 - 44, c.maxY + 4, 44f, 44f)
            return OverlayLayout(
                listOf(
                    item(OverlayControl.Pause, l, 16f, 44f, 44f, OverlayShape.RECT, "Pause"),
                    item(OverlayControl.FastForward, l + 44 + 8, 16f, 44f, 44f, OverlayShape.RECT, "FF"),
                    button(InputMask.L, l, 68f, 72f, 36f, OverlayShape.SHOULDER_LEFT, "L"),
                    // A shoulder like portrait's Z, so its label matches L's.
                    button(InputMask.L2, l + 72 + 6, 68f, 72f, 36f, OverlayShape.SHOULDER_LEFT, "Z"),
                    button(InputMask.R, r - 72, 68f, 72f, 36f, OverlayShape.SHOULDER_RIGHT, "R"),
                    item(OverlayControl.Dpad, stick.midX - 50, 112f, 100f, 100f, OverlayShape.CROSS, ""),
                    OverlayItem(OverlayControl.Stick, stick, OverlayShape.STICK, ""),
                ) + cButtons(c, 36f) + listOf(
                    OverlayItem(OverlayControl.Button(InputMask.Y), b, OverlayShape.CIRCLE, "B"),
                    OverlayItem(OverlayControl.Button(InputMask.B), a, OverlayShape.CIRCLE, "A"),
                    button(InputMask.START, r - 64, bottomRow, 64f, 32f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 0f,
            )
        }

        /** The N64's C buttons as a diamond: C-Up north, C-Right east, C-Down south, C-Left west. */
        private fun cButtons(box: Box, d: Float): List<OverlayItem> {
            val midX = box.midX - d / 2
            val midY = box.midY - d / 2
            return listOf(
                button(InputMask.C_UP, midX, box.minY, d, d, OverlayShape.CIRCLE, "▲"),
                button(InputMask.C_RIGHT, box.maxX - d, midY, d, d, OverlayShape.CIRCLE, "▶"),
                button(InputMask.C_DOWN, midX, box.maxY - d, d, d, OverlayShape.CIRCLE, "▼"),
                button(InputMask.C_LEFT, box.minX, midY, d, d, OverlayShape.CIRCLE, "◀"),
            )
        }

        /** The PlayStation's face symbols for the diamond's north, east, south and west. */
        private val PS_LABELS = listOf("△", "○", "✕", "□")

        /**
         * Pear (DS) portrait (UI-SPEC 13): the two stacked screens need the height, so the
         * controls fit in 200 dp above the safe-area bottom. Top row: L, Select, Start, R; below
         * it the d-pad (132) at left 16 and the four faces (48, DS order: X north, A east, B
         * south, Y west) in a 148 diamond at right 12. Nothing covers the bottom screen, which
         * takes the stylus. (A diamond needs its box at least 3x the button, so 48.)
         */
        private fun pearPortrait(w: Float, h: Float, safe: Insets): OverlayLayout {
            val sb = h - safe.bottom
            val l = safe.leading + 16
            val r = w - safe.trailing - 16
            val rowY = sb - 196
            return OverlayLayout(
                listOf(
                    button(InputMask.L, l, rowY, 88f, 40f, OverlayShape.SHOULDER_LEFT, "L"),
                    button(InputMask.R, r - 88, rowY, 88f, 40f, OverlayShape.SHOULDER_RIGHT, "R"),
                    button(InputMask.SELECT, w / 2 - 6 - 72, rowY + 2, 72f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.START, w / 2 + 6, rowY + 2, 72f, 36f, OverlayShape.RECT, "Start"),
                    item(OverlayControl.Dpad, l, sb - 148, 132f, 132f, OverlayShape.CROSS, ""),
                ) + diamond(Box(w - safe.trailing - 12 - 148, sb - 156, 148f, 148f), 48f),
                reservedBottom = 196f + 4,
            )
        }

        /**
         * Pear (DS) landscape: L/R 120x40 on top, the d-pad (132) and the face diamond (148, 48
         * faces) at the sides, Pause + Select bottom left, Start bottom right, all inside the
         * symmetric inset and at most 148 dp in from it, so the screens get the middle. No
         * fast-forward: a DS frame takes too long to run two per tick.
         */
        private fun pearLandscape(w: Float, h: Float, safe: Insets): OverlayLayout {
            val i = SymmetricInsets.horizontal(safe.leading, safe.trailing, 12f)
            val l = i
            val r = w - i
            val bottomRow = h - maxOf(safe.bottom, 8f) - 36 - 6
            return OverlayLayout(
                listOf(
                    button(InputMask.L, l, 14f, 120f, 40f, OverlayShape.SHOULDER_LEFT, "L"),
                    button(InputMask.R, r - 120, 14f, 120f, 40f, OverlayShape.SHOULDER_RIGHT, "R"),
                    item(OverlayControl.Dpad, l, 120f, 132f, 132f, OverlayShape.CROSS, ""),
                    item(OverlayControl.Pause, l, bottomRow, 44f, 36f, OverlayShape.RECT, "Pause"),
                    button(InputMask.SELECT, l + 44 + 8, bottomRow, 64f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.START, r - 64, bottomRow, 64f, 36f, OverlayShape.RECT, "Start"),
                ) + diamond(Box(r - 148, 108f, 148f, 148f), 48f),
                reservedBottom = 0f,
            )
        }

        /**
         * SNES (and DS, PS1) face buttons in a diamond filling `box`: X north, A east, B south,
         * Y west. `labels` in that order (north, east, south, west).
         */
        private fun diamond(box: Box, d: Float, labels: List<String> = listOf("X", "A", "B", "Y")): List<OverlayItem> {
            val midX = box.midX - d / 2
            val midY = box.midY - d / 2
            return listOf(
                button(InputMask.X, midX, box.minY, d, d, OverlayShape.CIRCLE, labels[0]),
                button(InputMask.A, box.maxX - d, midY, d, d, OverlayShape.CIRCLE, labels[1]),
                button(InputMask.B, midX, box.maxY - d, d, d, OverlayShape.CIRCLE, labels[2]),
                button(InputMask.Y, box.minX, midY, d, d, OverlayShape.CIRCLE, labels[3]),
            )
        }

        private fun nesLandscape(w: Float, h: Float, safe: Insets): OverlayLayout {
            val i = SymmetricInsets.horizontal(safe.leading, safe.trailing, 12f)
            val l = i
            val r = w - i
            val bottomRow = h - maxOf(safe.bottom, 8f) - 36 - 6
            val a = Box(r - 72, 140f, 72f, 72f)
            val b = Box(a.minX - 12 - 72, 160f, 72f, 72f)
            return OverlayLayout(
                listOf(
                    item(OverlayControl.Pause, l, 14f, 44f, 36f, OverlayShape.RECT, "Pause"),
                    item(OverlayControl.Rewind, l + 44 + 8, 14f, 72f, 36f, OverlayShape.RECT, "Rewind"),
                    item(OverlayControl.Dpad, l, 112f, 150f, 150f, OverlayShape.CROSS, ""),
                    OverlayItem(OverlayControl.Button(InputMask.B), b, OverlayShape.CIRCLE, "B"),
                    OverlayItem(OverlayControl.Button(InputMask.A), a, OverlayShape.CIRCLE, "A"),
                    item(OverlayControl.Turbo(InputMask.B), b.minX, b.maxY + 6, 72f, 28f, OverlayShape.RECT, "Turbo"),
                    item(OverlayControl.Turbo(InputMask.A), a.minX, a.maxY + 6, 72f, 28f, OverlayShape.RECT, "Turbo"),
                    button(InputMask.SELECT, l, bottomRow, 64f, 36f, OverlayShape.RECT, "Select"),
                    button(InputMask.START, r - 64, bottomRow, 64f, 36f, OverlayShape.RECT, "Start"),
                ),
                reservedBottom = 0f,
            )
        }
    }
}
