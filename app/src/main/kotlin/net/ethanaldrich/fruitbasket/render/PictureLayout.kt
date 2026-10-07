package net.ethanaldrich.fruitbasket.render

import net.ethanaldrich.fruitbasket.core.CoreScreen
import net.ethanaldrich.fruitbasket.layout.Box
import net.ethanaldrich.fruitbasket.layout.Pt
import kotlin.math.floor
import kotlin.math.roundToLong

/** Screen setting from Pause (UI-SPEC 1.4). */
enum class ScaleMode(val id: String) { INTEGER("integer"), FILL("fill") }

/** Where the game picture goes inside the game region, in **device pixels** (iOS `PictureLayout`). */
data class PictureLayout(
    /** Whole-number factor in integer mode; 0 in fill mode. */
    val scale: Int,
    /** Picture rectangle in the surface, device pixels, origin top-left, whole pixels. */
    val rect: Box,
) {
    companion object {
        /**
         * UI-SPEC 1.4: `scale = max(1, floor(min(availW / w, availH / h)))` over device pixels.
         * Fill: the largest aspect-correct size that fits. Either way the picture is centred and
         * snapped to whole device pixels.
         *
         * `native` is the picture in base pixels (for SNES the 256x224 base, whatever the
         * frame's own size). `par` stretches it horizontally (Mulberry's 4:3 TV aspect, 8/7);
         * the scale stays whole vertically and the width is rounded to whole device pixels.
         */
        fun fit(nativeWidth: Int, nativeHeight: Int, par: Double = 1.0, width: Double, height: Double, mode: ScaleMode): PictureLayout {
            val nw = maxOf(nativeWidth, 1) * maxOf(par, 0.01)
            val nh = maxOf(nativeHeight, 1).toDouble()
            val aw = floor(width)
            val ah = floor(height)
            val w: Double
            val h: Double
            val scale: Int
            when (mode) {
                ScaleMode.INTEGER -> {
                    scale = maxOf(1, floor(minOf(aw / nw, ah / nh)).toInt())
                    w = (nw * scale).roundToLong().toDouble()
                    h = nh * scale
                }
                ScaleMode.FILL -> {
                    val f = minOf(aw / nw, ah / nh)
                    scale = 0
                    w = floor(nw * f)
                    h = floor(nh * f)
                }
            }
            val x = floor((aw - w) / 2)
            val y = floor((ah - h) / 2)
            return PictureLayout(scale, Box(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat()))
        }
    }
}

/**
 * Where a multi-screen fruit (Pear) puts its screens (iOS `ScreenArrangement`, UI-SPEC 13).
 * Portrait always stacks them as the core draws them; landscape offers the top screen large or
 * side by side (Pause › Screens in landscape).
 */
enum class ScreenArrangement(val id: String, /** Pause's segment titles. */ val title: String) {
    /** Top over bottom, as in the frame. */
    STACKED("stacked", "Stacked"),

    /** Left to right, in screen order (top, then bottom). */
    SIDE_BY_SIDE("sideBySide", "Side by side"),

    /**
     * The first (top) screen large, the others in a column to its right at half its scale,
     * bottom-aligned, so the touch screen sits low under the right thumb.
     */
    TOP_LARGE("topLarge", "Top large");

    companion object {
        /** The landscape choices, in Pause order. */
        val LANDSCAPE_CHOICES = listOf(TOP_LARGE, SIDE_BY_SIDE)

        /** The landscape choice for an id; Top large unless it names Side by side. */
        fun landscape(id: String?): ScreenArrangement =
            LANDSCAPE_CHOICES.firstOrNull { it.id == id } ?: TOP_LARGE
    }
}

/**
 * One screen's place: `screen` is the source rectangle in the frame (framebuffer pixels) and
 * `rect` its destination in the surface (device pixels, origin top-left, whole pixels).
 */
data class ScreenPlacement(val screen: CoreScreen, val rect: Box)

/**
 * The screens of a multi-screen frame laid out in the surface (iOS `ScreenLayout`; CORE-ABI
 * v1.2: the core draws one stacked frame, the app places each `FbScreenRect`). The same rules as
 * [PictureLayout]: in Integer mode every screen gets a whole-number scale counted in device
 * pixels, Fill takes the largest size that fits, and the group is centred and snapped to whole
 * pixels. Pixels are square (`tv_par` 1/1).
 */
data class ScreenLayout(
    /** The largest screen's whole-number factor in Integer mode; 0 in Fill. */
    val scale: Int,
    val placements: List<ScreenPlacement>,
) {
    /** The touch screen's placement, found by its touch flag (v1.2 rule f), not by index. */
    val touchPlacement: ScreenPlacement? get() = placements.firstOrNull { it.screen.touch }

    /**
     * The touch screen's pixel under a surface point, clamped to the screen when `clamp` (a
     * stylus that started on the screen and slid past its edge stays on the edge); null when the
     * point is off the touch screen and not clamped, or there is no touch screen.
     */
    fun touchPixel(x: Float, y: Float, clamp: Boolean = false): Pair<Int, Int>? {
        val p = touchPlacement ?: return null
        val r = p.rect
        if (r.width <= 0 || r.height <= 0) return null
        if (!clamp && Pt(x, y) !in r) return null
        val px = floor((x - r.x) / r.width * p.screen.width).toInt()
        val py = floor((y - r.y) / r.height * p.screen.height).toInt()
        return px.coerceIn(0, p.screen.width - 1) to py.coerceIn(0, p.screen.height - 1)
    }

    companion object {
        val EMPTY = ScreenLayout(0, emptyList())

        fun fit(
            screens: List<CoreScreen>,
            arrangement: ScreenArrangement,
            width: Double,
            height: Double,
            mode: ScaleMode,
        ): ScreenLayout {
            if (screens.isEmpty()) return EMPTY
            val aw = floor(width)
            val ah = floor(height)
            val scale: Int
            var rects: List<Rect>
            when (mode) {
                ScaleMode.INTEGER -> {
                    // The largest factor whose group fits; 1 when nothing does.
                    scale = (64 downTo 1).firstOrNull { k ->
                        val (w, h) = bounds(arrange(screens, arrangement, k.toDouble(), halfScale(k).toDouble()))
                        w <= aw && h <= ah
                    } ?: 1
                    rects = arrange(screens, arrangement, scale.toDouble(), halfScale(scale).toDouble())
                }
                ScaleMode.FILL -> {
                    val (uw, uh) = bounds(arrange(screens, arrangement, 1.0, 0.5))
                    val f = minOf(aw / maxOf(uw, 1.0), ah / maxOf(uh, 1.0))
                    scale = 0
                    rects = arrange(screens, arrangement, f, f / 2).map {
                        Rect(floor(it.x), floor(it.y), floor(it.w), floor(it.h))
                    }
                }
            }
            val (w, h) = bounds(rects)
            val dx = floor((aw - w) / 2)
            val dy = floor((ah - h) / 2)
            return ScreenLayout(
                scale,
                screens.zip(rects).map { (s, r) ->
                    ScreenPlacement(s, Box((r.x + dx).toFloat(), (r.y + dy).toFloat(), r.w.toFloat(), r.h.toFloat()))
                },
            )
        }

        /**
         * Top large's small screens: half the large scale, rounded up, so a 3x top keeps a 2x
         * (touchable) bottom rather than 1x.
         */
        private fun halfScale(k: Int) = maxOf(1, (k + 1) / 2)

        /** Doubles, so Fill's fractional scales stay exact until they're snapped. */
        private data class Rect(val x: Double, val y: Double, val w: Double, val h: Double)

        /** Each screen's rectangle at the given scales, from the origin. */
        private fun arrange(screens: List<CoreScreen>, a: ScreenArrangement, large: Double, small: Double): List<Rect> =
            when (a) {
                ScreenArrangement.STACKED -> {
                    // Where the frame has them, so the picture is the core's own.
                    val minX = screens.minOf { it.x }
                    val minY = screens.minOf { it.y }
                    screens.map { s -> Rect((s.x - minX) * large, (s.y - minY) * large, s.width * large, s.height * large) }
                }
                ScreenArrangement.SIDE_BY_SIDE -> {
                    var x = 0.0
                    screens.map { s -> Rect(x, 0.0, s.width * large, s.height * large).also { x += s.width * large } }
                }
                ScreenArrangement.TOP_LARGE -> {
                    val first = screens[0]
                    val big = Rect(0.0, 0.0, first.width * large, first.height * large)
                    val rest = screens.drop(1)
                    var y = maxOf(big.h - rest.sumOf { it.height * small }, 0.0)
                    listOf(big) + rest.map { s ->
                        Rect(big.w, y, s.width * small, s.height * small).also { y += s.height * small }
                    }
                }
            }

        private fun bounds(rects: List<Rect>): Pair<Double, Double> =
            (rects.maxOfOrNull { it.x + it.w } ?: 0.0) to (rects.maxOfOrNull { it.y + it.h } ?: 0.0)
    }
}
