package net.ethanaldrich.fruitbasket.play

import net.ethanaldrich.fruitbasket.layout.Box
import net.ethanaldrich.fruitbasket.render.ScreenMap

/**
 * The stylus on Pear's touch screen (iOS `TouchScreenView`, UI-SPEC 13). It claims only the
 * touches that land on the touch screen, wherever the renderer placed it ([ScreenMap]), and sends
 * them as touch-screen pixels. The touch controls keep their own hit areas: [TouchOverlay] offers
 * a touch here only when no control claimed it.
 *
 * One finger is the stylus: the first that lands on the screen. While it stays down it follows
 * the finger, clamped to the screen's edge if it slides off, and lifting it lifts the pen.
 * CORE-ABI v1.2 wants a call per change, so only a new pixel is sent. Coordinates are dp in the
 * full-screen space the overlay uses; [region] is where the picture sits in it.
 */
class Stylus(private val map: ScreenMap, private val onTouch: (Pair<Int, Int>?) -> Unit) {
    /** The game region (dp), set by PlayScreen on every layout. */
    @Volatile var region: Box = Box(0f, 0f, 0f, 0f)

    private var finger: Any? = null
    private var last: Pair<Int, Int>? = null

    private fun pixel(x: Float, y: Float, clamp: Boolean): Pair<Int, Int>? {
        val r = region
        return map.touchPixel(x - r.x, y - r.y, r.width, r.height, clamp)
    }

    /** A finger went down at (x, y). True if it became the stylus (it's on the touch screen). */
    fun down(id: Any, x: Float, y: Float): Boolean {
        if (finger != null) return false
        val p = pixel(x, y, clamp = false) ?: return false
        finger = id
        send(p)
        return true
    }

    /** True while `id` is the stylus. */
    fun owns(id: Any): Boolean = finger == id

    fun move(id: Any, x: Float, y: Float) {
        if (finger != id) return
        pixel(x, y, clamp = true)?.let(::send)
    }

    fun up(id: Any) {
        if (finger == id) lift()
    }

    /** Lifts the pen (finger up, Pause, backgrounding). */
    fun lift() {
        val wasDown = finger != null || last != null
        finger = null
        last = null
        if (wasDown) onTouch(null)
    }

    private fun send(p: Pair<Int, Int>) {
        if (p == last) return
        last = p
        onTouch(p)
    }
}
