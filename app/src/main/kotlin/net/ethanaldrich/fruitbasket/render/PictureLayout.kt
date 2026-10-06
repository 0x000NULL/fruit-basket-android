package net.ethanaldrich.fruitbasket.render

import net.ethanaldrich.fruitbasket.layout.Box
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
