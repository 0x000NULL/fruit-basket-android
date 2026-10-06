package net.ethanaldrich.fruitbasket.layout

import kotlin.math.sqrt

/**
 * A rectangle, origin top-left (iOS `CGRect` in the ported layout code). Plain Kotlin, so the
 * layouts are unit-testable on the JVM; units are whatever the caller uses (dp for the overlay,
 * device pixels for the picture).
 */
data class Box(val x: Float, val y: Float, val width: Float, val height: Float) {
    val minX get() = x
    val minY get() = y
    val maxX get() = x + width
    val maxY get() = y + height
    val midX get() = x + width / 2
    val midY get() = y + height / 2
    val center get() = Pt(midX, midY)

    /** Grows (negative) or shrinks (positive) every side. */
    fun inset(dx: Float, dy: Float) = Box(x + dx, y + dy, width - 2 * dx, height - 2 * dy)

    operator fun contains(p: Pt) = p.x >= minX && p.x < maxX && p.y >= minY && p.y < maxY

    /** `other` lies wholly inside (edges may touch). */
    operator fun contains(other: Box) =
        other.minX >= minX && other.maxX <= maxX && other.minY >= minY && other.maxY <= maxY

    /** The interiors overlap; rectangles that only share an edge don't intersect (as CGRect). */
    fun intersects(o: Box) = minX < o.maxX && o.minX < maxX && minY < o.maxY && o.minY < maxY
}

data class Pt(val x: Float, val y: Float) {
    fun distanceTo(o: Pt): Float = sqrt((x - o.x) * (x - o.x) + (y - o.y) * (y - o.y))
}

/** Safe-area insets, in the layout's units. */
data class Insets(val top: Float = 0f, val leading: Float = 0f, val bottom: Float = 0f, val trailing: Float = 0f)

/**
 * Landscape edge insets applied to **both** sides (UI-SPEC 1.3): the larger of the two
 * safe-area insets, and at least `minimum`, so controls clear the cutout whichever side it is
 * on and the picture stays centred.
 */
object SymmetricInsets {
    fun horizontal(leading: Float, trailing: Float, minimum: Float): Float = maxOf(leading, trailing, minimum)
}
