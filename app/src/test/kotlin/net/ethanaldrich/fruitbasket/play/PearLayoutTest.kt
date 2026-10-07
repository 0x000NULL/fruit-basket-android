package net.ethanaldrich.fruitbasket.play

import net.ethanaldrich.fruitbasket.core.CoreScreen
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.launcher.GrowingFruit
import net.ethanaldrich.fruitbasket.layout.Box
import net.ethanaldrich.fruitbasket.layout.Insets
import net.ethanaldrich.fruitbasket.render.ScaleMode
import net.ethanaldrich.fruitbasket.render.ScreenArrangement
import net.ethanaldrich.fruitbasket.render.ScreenLayout
import net.ethanaldrich.fruitbasket.render.ScreenMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pear (Nintendo DS, CORE-ABI v1.2) on the JVM: the fruit, `FbScreens`, the screen layouts, the
 * stylus mapping and the overlay. Ports of iOS PearTests with the same numbers (iPhone 15 points
 * as dp, @3x device pixels); the core-backed ones are in androidTest `PearTest`.
 */
class PearLayoutTest {
    private val top = CoreScreen(0, 0, 256, 192, touch = false)
    private val bottom = CoreScreen(0, 192, 256, 192, touch = true)
    private val ds = listOf(top, bottom)

    // ---- The fruit ----

    @Test
    fun ndsIsPearNumberTen() {
        assertEquals(Fruit.PEAR, Fruit.forExtension("nds"))
        assertEquals(Fruit.PEAR, Fruit.forExtension("NDS"))
        assertEquals(10, Fruit.PEAR.number)
        assertEquals("DS", Fruit.PEAR.system)
        assertEquals("Pear", Fruit.PEAR.title)
        assertEquals("sav", Fruit.PEAR.saveExtension)
        assertFalse("Pear is in the app, not still growing", GrowingFruit.entries.any { it.title == "Pear" })
    }

    // ---- FbScreens ----

    /** `[u32; 21]` from the JNI side: only the first `count` entries are screens. */
    @Test
    fun screensListTakesCountEntries() {
        fun flat(count: Int, vararg rects: IntArray) = IntArray(21).also { a ->
            a[0] = count
            rects.forEachIndexed { i, r -> r.copyInto(a, 1 + i * 5) }
        }
        val t = intArrayOf(0, 0, 256, 192, 0)
        val b = intArrayOf(0, 192, 256, 192, 1)
        val x = intArrayOf(0, 7, 256, 192, 1)
        assertEquals(ds, CoreScreen.list(flat(2, t, b, x)))
        assertEquals("never past FB_MAX_SCREENS", 4, CoreScreen.list(flat(9, t, b, x, t)).size)
        assertEquals(emptyList<CoreScreen>(), CoreScreen.list(IntArray(21)))
    }

    // ---- Layouts (device pixels) ----

    /** Portrait stacks the screens as the frame does, at 4x in the region above the controls. */
    @Test
    fun portraitStacksAt4x() {
        val overlay = OverlayLayout.make(Fruit.PEAR, 393f, 852f, Insets(59f, 0f, 34f, 0f))
        val regionHeight = 852 - 34 - overlay.reservedBottom - (59 + 44)
        val layout = ScreenLayout.fit(ds, ScreenArrangement.STACKED, 393.0 * 3, regionHeight * 3.0, ScaleMode.INTEGER)
        assertEquals(4, layout.scale)
        val t = layout.placements[0].rect
        val b = layout.placements[1].rect
        assertEquals(1024f to 768f, t.width to t.height)
        assertEquals(1024f to 768f, b.width to b.height)
        assertEquals("touching, as in the frame", t.maxY, b.minY)
        assertEquals(t.minX, b.minX)
        assertEquals("centred", ((1179 - 1024) / 2).toFloat(), t.minX)
        assertEquals(bottom, layout.touchPlacement?.screen)
    }

    /**
     * Landscape Top large: the top screen at 3x and the touch screen beside it at 2x, both clear
     * of the controls; Side by side fits 2x.
     */
    @Test
    fun landscapeArrangementsClearTheControls() {
        val overlay = OverlayLayout.make(Fruit.PEAR, 852f, 393f, Insets(0f, 59f, 21f, 0f))
        val region = overlay.clearRegion(Box(59f, 0f, 852f - 118, 393f - 21), 852f)
        val w = region.width * 3.0
        val h = region.height * 3.0

        val large = ScreenLayout.fit(ds, ScreenArrangement.TOP_LARGE, w, h, ScaleMode.INTEGER)
        assertEquals("region $region", 3, large.scale)
        val (lt, lb) = large.placements.map { it.rect }
        assertEquals(768f to 576f, lt.width to lt.height)
        assertEquals("half of 3x rounds up to 2x", 512f to 384f, lb.width to lb.height)
        assertEquals(lt.maxX, lb.minX)
        assertEquals("bottom-aligned", lt.maxY, lb.maxY)

        val side = ScreenLayout.fit(ds, ScreenArrangement.SIDE_BY_SIDE, w, h, ScaleMode.INTEGER)
        assertEquals(2, side.scale)
        val (st, sb) = side.placements.map { it.rect }
        assertEquals(st.maxX, sb.minX)
        assertEquals(st.minY, sb.minY)

        for (layout in listOf(large, side)) {
            for (p in layout.placements) {
                val r = p.rect
                val dp = Box(region.minX + r.minX / 3, region.minY + r.minY / 3, r.width / 3, r.height / 3)
                for (item in overlay.items) assertFalse("${item.label} covers a screen", dp.intersects(item.frame))
            }
        }
    }

    @Test
    fun fillKeepsEachScreensShape() {
        val layout = ScreenLayout.fit(ds, ScreenArrangement.TOP_LARGE, 2000.0, 900.0, ScaleMode.FILL)
        assertEquals(0, layout.scale)
        val (t, b) = layout.placements.map { it.rect }
        assertEquals(4.0 / 3.0, (t.width / t.height).toDouble(), 0.01)
        assertEquals((t.width / 2), b.width, 1f)
        assertTrue(b.maxX <= 2000)
        assertTrue(t.maxY <= 900)
    }

    // ---- Touch mapping ----

    @Test
    fun touchMapsToBottomScreenPixels() {
        val layout = ScreenLayout.fit(ds, ScreenArrangement.STACKED, 1024.0, 1536.0, ScaleMode.INTEGER)
        assertEquals(4, layout.scale)
        val b = layout.placements[1].rect
        assertEquals(128 to 96, layout.touchPixel(b.midX, b.midY))
        assertEquals(0 to 0, layout.touchPixel(b.minX + 1, b.minY + 1))
        assertNull("the top screen takes no touches", layout.touchPixel(10f, 10f))
        assertEquals("a stylus sliding off stays on the edge", 255 to 191, layout.touchPixel(b.maxX + 50, b.maxY + 50, clamp = true))
    }

    /** v1.2 rule f: the touch screen is found by its flag, not its index. */
    @Test
    fun touchScreenIsFoundByItsFlag() {
        val swapped = listOf(CoreScreen(0, 0, 256, 192, true), CoreScreen(0, 192, 256, 192, false))
        val layout = ScreenLayout.fit(swapped, ScreenArrangement.STACKED, 256.0, 384.0, ScaleMode.INTEGER)
        assertEquals(0, layout.touchPlacement?.screen?.y)
        assertNotNull(layout.touchPixel(5f, 5f))
        assertNull(layout.touchPixel(5f, 300f))
    }

    /** The stylus layer maps its own coordinates through the surface's proportions. */
    @Test
    fun screenMapScalesViewPointsToTheSurface() {
        val map = ScreenMap()
        map.update(ScreenLayout.fit(ds, ScreenArrangement.STACKED, 1024.0, 1536.0, ScaleMode.INTEGER), 1024, 1536)
        assertEquals(128 to 96, map.touchPixel(341.333f / 2, 512 * 0.75f, 341.333f, 512f))
    }

    @Test
    fun landscapeChoiceDefaultsToTopLarge() {
        assertEquals(ScreenArrangement.TOP_LARGE, ScreenArrangement.landscape(null))
        assertEquals(ScreenArrangement.SIDE_BY_SIDE, ScreenArrangement.landscape("sideBySide"))
        assertEquals("stacked isn't a landscape choice", ScreenArrangement.TOP_LARGE, ScreenArrangement.landscape("stacked"))
    }

    // ---- The stylus ----

    /** One finger is the stylus; it follows (clamped), sends only changes, and lifts with the finger. */
    @Test
    fun stylusFollowsOneFingerAndSendsChangesOnly() {
        val map = ScreenMap()
        map.update(ScreenLayout.fit(ds, ScreenArrangement.STACKED, 1024.0, 1536.0, ScaleMode.INTEGER), 1024, 1536)
        val sent = mutableListOf<Pair<Int, Int>?>()
        // The region sits at (10, 100) dp, 256 x 384 dp: one dp per DS pixel.
        val stylus = Stylus(map) { sent += it }
        stylus.region = Box(10f, 100f, 256f, 384f)

        assertFalse("the top screen takes no touches", stylus.down("a", 20f, 120f))
        assertTrue(stylus.down("b", 10f + 128, 100f + 192 + 96))
        assertFalse("one finger is the stylus", stylus.down("c", 10f + 5, 100f + 192 + 5))
        stylus.move("b", 10.4f + 128, 100f + 192 + 96) // same pixel: nothing sent
        stylus.move("b", 10f + 400, 100f + 1000) // off the edge: clamped
        stylus.move("c", 10f + 1, 100f + 192 + 1) // not the stylus
        stylus.up("b")
        assertEquals(listOf(128 to 96, 255 to 191, null), sent)
        assertFalse(stylus.owns("b"))

        stylus.lift() // nothing down: no extra lift
        assertEquals(3, sent.size)
    }

    // ---- The overlay (UI-SPEC 13) ----

    @Test
    fun overlayHasNoFastForwardAndNoOverlaps() {
        for ((w, h, safe) in listOf(
            Triple(393f, 852f, Insets(59f, 0f, 34f, 0f)),
            Triple(852f, 393f, Insets(0f, 59f, 21f, 0f)),
            Triple(852f, 393f, Insets(0f, 0f, 21f, 59f)),
        )) {
            val overlay = OverlayLayout.make(Fruit.PEAR, w, h, safe)
            val controls = overlay.items.map { it.control }
            assertFalse(OverlayControl.FastForward in controls)
            assertFalse(OverlayControl.Rewind in controls)
            for (bit in listOf("a", "b", "x", "y", "l", "r", "select", "start")) {
                assertTrue("$bit in $w x $h", controls.any { it.identifier == bit })
            }
            for ((i, a) in overlay.items.withIndex()) {
                for (b in overlay.items.drop(i + 1)) assertFalse("${a.label} overlaps ${b.label}", a.frame.intersects(b.frame))
                assertTrue("${a.label} inside the safe area", a.frame in Box(safe.leading, safe.top, w - safe.leading - safe.trailing, h - safe.top - safe.bottom))
            }
        }
        val portrait = OverlayLayout.make(Fruit.PEAR, 393f, 852f, Insets(59f, 0f, 34f, 0f))
        assertEquals("the controls fit in 200 dp", 200f, portrait.reservedBottom)
        assertTrue(portrait.items.all { it.frame.minY >= 852 - 34 - 200 })
    }
}
