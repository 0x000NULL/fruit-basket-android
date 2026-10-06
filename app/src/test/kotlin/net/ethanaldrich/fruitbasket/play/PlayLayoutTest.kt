package net.ethanaldrich.fruitbasket.play

import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.layout.Box
import net.ethanaldrich.fruitbasket.layout.Insets
import net.ethanaldrich.fruitbasket.layout.Pt
import net.ethanaldrich.fruitbasket.layout.SymmetricInsets
import net.ethanaldrich.fruitbasket.render.PictureLayout
import net.ethanaldrich.fruitbasket.render.ScaleMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ports of iOS PictureLayoutTests, OverlayLayoutTests and LayoutTests, with the same numbers
 * (iPhone 15 points are used as dp; the geometry is unit-free).
 */
class PlayLayoutTest {
    // iPhone 15: 393x852, Dynamic Island.
    private val portraitW = 393f
    private val portraitH = 852f
    private val portraitSafe = Insets(59f, 0f, 34f, 0f)
    private val landW = 852f
    private val landH = 393f
    private val cutoutLeft = Insets(0f, 59f, 21f, 0f)
    private val cutoutRight = Insets(0f, 0f, 21f, 59f)

    private fun OverlayLayout.item(c: OverlayControl) = items.first { it.control == c }
    private fun btn(bit: InputMask) = OverlayControl.Button(bit)

    // ---- PictureLayout (UI-SPEC 1.4, device pixels at @3x) ----

    @Test
    fun gbaPortraitIs4x() {
        val l = PictureLayout.fit(240, 160, width = 1170.0, height = 1200.0, mode = ScaleMode.INTEGER)
        assertEquals(4, l.scale)
        assertEquals(960f, l.rect.width)
        assertEquals(640f, l.rect.height)
        assertEquals(105f, l.rect.minX)
    }

    @Test
    fun gbaLandscapeIs7x() {
        val l = PictureLayout.fit(240, 160, width = 2532.0, height = 1170.0, mode = ScaleMode.INTEGER)
        assertEquals(7, l.scale)
        assertEquals(Box(l.rect.x, l.rect.y, 1680f, 1120f), l.rect)
    }

    @Test
    fun nesStays4xInLandscape() {
        val l = PictureLayout.fit(256, 240, width = 2532.0, height = 1170.0, mode = ScaleMode.INTEGER)
        assertEquals(4, l.scale)
        assertEquals(1024f, l.rect.width)
        assertEquals(960f, l.rect.height)
    }

    /** UI-SPEC 4.2: in landscape the integer scale is the largest that clears the controls. */
    @Test
    fun landscapeIntegerScaleClearsTheControls() {
        val safeRect = Box(59f, 0f, landW - 118, landH - 21)
        val cases = listOf(
            Triple(Fruit.STRAWBERRY, 240 to 160, 6),
            Triple(Fruit.CRABAPPLE, 256 to 240, 4),
            Triple(Fruit.OLIVE, 160 to 144, 7),
            Triple(Fruit.MULBERRY, 256 to 224, 4),
        )
        for ((fruit, native, expected) in cases) {
            val overlay = OverlayLayout.make(fruit, landW, landH, cutoutLeft)
            val region = overlay.clearRegion(safeRect, landW)
            val fit = PictureLayout.fit(
                native.first, native.second, width = region.width * 3.0, height = region.height * 3.0,
                mode = ScaleMode.INTEGER,
            )
            assertEquals("$fruit region $region", expected, fit.scale)
            val picture = Box(
                region.minX + fit.rect.minX / 3, region.minY + fit.rect.minY / 3,
                fit.rect.width / 3, fit.rect.height / 3,
            )
            for (item in overlay.items) {
                assertFalse("$fruit: ${item.label} covers the picture", picture.intersects(item.frame))
            }
        }
    }

    @Test
    fun atLeast1xWhenTooSmall() {
        assertEquals(1, PictureLayout.fit(256, 240, width = 100.0, height = 100.0, mode = ScaleMode.INTEGER).scale)
    }

    @Test
    fun fillKeepsAspectAndWholePixels() {
        val l = PictureLayout.fit(240, 160, width = 1170.0, height = 2000.0, mode = ScaleMode.FILL)
        assertEquals(0, l.scale)
        assertEquals(1170f, l.rect.width)
        assertEquals(780f, l.rect.height)
        assertEquals(Math.round(l.rect.minY).toFloat(), l.rect.minY)
    }

    /** iOS MulberryTests: 4:3 TV is 8/7 wider at the same whole scale. */
    @Test
    fun tvAspectStretchesTheWidthAndKeepsAWholeScale() {
        val square = PictureLayout.fit(256, 224, 1.0, 1179.0, 987.0, ScaleMode.INTEGER)
        assertEquals(4, square.scale)
        assertEquals(1024f, square.rect.width)
        assertEquals(896f, square.rect.height)
        val tv = PictureLayout.fit(256, 224, 8.0 / 7.0, 1179.0, 987.0, ScaleMode.INTEGER)
        assertEquals(4, tv.scale)
        assertEquals(1170f, tv.rect.width)
        assertEquals(896f, tv.rect.height)
        assertEquals(4f, tv.rect.minX) // floor((1179 - 1170) / 2)
    }

    // ---- D-pad ----

    @Test
    fun dpadCardinalsDiagonalsAndDeadZone() {
        val pad = Box(0f, 0f, 150f, 150f)
        fun d(x: Float, y: Float) = OverlayLayout.directions(pad, Pt(x, y))
        assertEquals(InputMask.RIGHT, d(140f, 75f))
        assertEquals(InputMask.UP, d(75f, 5f))
        assertEquals(InputMask.LEFT, d(10f, 75f))
        assertEquals(InputMask.DOWN, d(75f, 145f))
        assertEquals(InputMask.UP + InputMask.RIGHT, d(140f, 10f))
        assertEquals(InputMask.DOWN + InputMask.LEFT, d(10f, 140f))
        assertEquals("centre dead zone", InputMask.NONE, d(77f, 76f))
    }

    @Test
    fun dpadThumbKeepsSteeringPastTheEdge() {
        val layout = OverlayLayout.make(Fruit.STRAWBERRY, portraitW, portraitH, portraitSafe)
        val pad = layout.item(OverlayControl.Dpad).frame
        val farRight = Pt(pad.maxX + 40, pad.midY)
        assertEquals(InputMask.RIGHT, layout.mask(listOf(OverlayTouch(farRight, true))))
        assertNotEquals(InputMask.RIGHT, layout.mask(listOf(OverlayTouch(farRight, false))))
    }

    // ---- Buttons ----

    @Test
    fun buttonsHitAndMultiTouchUnion() {
        val layout = OverlayLayout.make(Fruit.STRAWBERRY, portraitW, portraitH, portraitSafe)
        val touches = listOf(InputMask.A, InputMask.B, InputMask.L)
            .map { OverlayTouch(layout.item(btn(it)).frame.center, false) }
        assertEquals(InputMask.A + InputMask.B + InputMask.L, layout.mask(touches))
    }

    @Test
    fun slopCountsANearMiss() {
        val layout = OverlayLayout.make(Fruit.STRAWBERRY, portraitW, portraitH, portraitSafe)
        val start = layout.item(btn(InputMask.START)).frame
        assertEquals(btn(InputMask.START), layout.control(Pt(start.midX, start.maxY + 5)))
        assertNull("picture area is not a control", layout.control(Pt(portraitW / 2, 200f)))
    }

    /** Mulberry-Play: four faces in a diamond, X north, A east, B south, Y west. */
    @Test
    fun snesFaceDiamond() {
        for ((size, safe) in listOf((portraitW to portraitH) to portraitSafe, (landW to landH) to cutoutLeft)) {
            val layout = OverlayLayout.make(Fruit.MULBERRY, size.first, size.second, safe)
            val x = layout.item(btn(InputMask.X)).frame
            val a = layout.item(btn(InputMask.A)).frame
            val b = layout.item(btn(InputMask.B)).frame
            val y = layout.item(btn(InputMask.Y)).frame
            assertEquals(x.midX, b.midX, 0.5f)
            assertEquals(y.midY, a.midY, 0.5f)
            assertTrue(x.midY < a.midY)
            assertTrue(b.midY > a.midY)
            assertTrue(y.midX < x.midX)
            assertTrue(a.midX > x.midX)
            val mask = layout.mask(
                listOf(x, y, layout.item(btn(InputMask.L)).frame).map { OverlayTouch(it.center, false) },
            )
            assertEquals(InputMask.X + InputMask.Y + InputMask.L, mask)
        }
    }

    @Test
    fun turboTogglesAreNotInputBits() {
        val layout = OverlayLayout.make(Fruit.CRABAPPLE, portraitW, portraitH, portraitSafe)
        val turboA = layout.item(OverlayControl.Turbo(InputMask.A)).frame.center
        assertEquals(OverlayControl.Turbo(InputMask.A), layout.control(turboA))
        assertEquals(InputMask.NONE, layout.mask(listOf(OverlayTouch(turboA, false))))
    }

    // ---- Placement ----

    @Test
    fun everyLayoutStaysOnScreenWithoutOverlaps() {
        val cases = listOf(
            Triple(Fruit.STRAWBERRY, false, portraitSafe), Triple(Fruit.CRABAPPLE, false, portraitSafe),
            Triple(Fruit.STRAWBERRY, true, cutoutLeft), Triple(Fruit.CRABAPPLE, true, cutoutRight),
            Triple(Fruit.OLIVE, false, portraitSafe), Triple(Fruit.OLIVE, true, cutoutLeft),
            Triple(Fruit.MULBERRY, false, portraitSafe), Triple(Fruit.MULBERRY, true, cutoutLeft),
        )
        for ((fruit, land, safe) in cases) {
            val (w, h) = if (land) landW to landH else portraitW to portraitH
            val layout = OverlayLayout.make(fruit, w, h, safe)
            val screen = Box(0f, 0f, w, h)
            layout.items.forEachIndexed { i, a ->
                assertTrue("$fruit ${a.label} off screen: ${a.frame}", a.frame in screen)
                for (b in layout.items.drop(i + 1)) {
                    assertFalse("$fruit ${a.label} overlaps ${b.label}", a.frame.intersects(b.frame))
                }
            }
        }
    }

    /** UI-SPEC 1.3: nothing sits in the cutout, and the layout is the same both ways round. */
    @Test
    fun landscapeClearsTheCutoutOnEitherSide() {
        for (fruit in Fruit.entries) {
            val left = OverlayLayout.make(fruit, landW, landH, cutoutLeft)
            val right = OverlayLayout.make(fruit, landW, landH, cutoutRight)
            for (item in left.items) {
                assertTrue("$fruit ${item.label}", item.frame.minX >= 59)
                assertTrue("$fruit ${item.label}", item.frame.maxX <= landW - 59)
            }
            assertEquals("$fruit", left.items.map { it.frame }, right.items.map { it.frame })
        }
    }

    /** Portrait leaves room above the controls for the picture at 4x on @3x (UI-SPEC 1.4). */
    @Test
    fun portraitLeavesRoomForTheIntegerPicture() {
        val cases = listOf(
            Fruit.STRAWBERRY to (240 to 160), Fruit.CRABAPPLE to (256 to 240),
            Fruit.OLIVE to (160 to 144), Fruit.MULBERRY to (256 to 224),
        )
        for ((fruit, native) in cases) {
            val layout = OverlayLayout.make(fruit, portraitW, portraitH, portraitSafe)
            val regionH = portraitH - portraitSafe.bottom - layout.reservedBottom - (portraitSafe.top + 44)
            val fit = PictureLayout.fit(
                native.first, native.second, width = portraitW * 3.0, height = regionH * 3.0, mode = ScaleMode.INTEGER,
            )
            assertTrue("$fruit region $regionH", fit.scale >= 4)
        }
    }

    /** The play screen's region uses the same numbers (PlayScreen.gameRegion). */
    @Test
    fun gameRegionPortraitSitsBetweenTopBarAndControls() {
        val layout = OverlayLayout.make(Fruit.STRAWBERRY, portraitW, portraitH, portraitSafe)
        val r = gameRegion(portraitW, portraitH, portraitSafe, false, layout, ScaleMode.INTEGER)
        assertEquals(59f + 44, r.minY)
        assertEquals(portraitH - 34 - layout.reservedBottom, r.maxY)
        val land = OverlayLayout.make(Fruit.STRAWBERRY, landW, landH, cutoutLeft)
        val lr = gameRegion(landW, landH, cutoutLeft, true, land, ScaleMode.INTEGER)
        for (item in land.items) assertFalse(item.label, lr.intersects(item.frame))
    }

    // ---- Insets ----

    @Test
    fun symmetricInsetUsesTheLargerSideWithAFloor() {
        assertEquals(59f, SymmetricInsets.horizontal(59f, 0f, 12f))
        assertEquals(59f, SymmetricInsets.horizontal(0f, 59f, 12f))
        assertEquals(12f, SymmetricInsets.horizontal(0f, 0f, 12f))
    }
}
