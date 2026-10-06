package net.ethanaldrich.fruitbasket.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The core layer's pure-Kotlin parts on the JVM (no native code): the non-layout halves of iOS
 * OliveTests and MulberryTests, plus the input mask and status mapping.
 */
class CoreModelTest {
    private val snesVariable = CoreDisplay(256, 224, 512, 478, 8, 7, true)

    /** The shades come from the Olive mocks; Pea soup must match olive-ffi's PEA_SOUP. */
    @Test
    fun paletteBytes() {
        assertEquals(
            listOf(0x9B, 0xBC, 0x0F, 0x8B, 0xAC, 0x0F, 0x30, 0x62, 0x30, 0x0F, 0x38, 0x0F),
            DmgPalette.PEA_SOUP.rgb.map { it.toInt() and 0xFF },
        )
        for (p in DmgPalette.entries) assertEquals(p.title, 12, p.rgb.size)
        assertEquals(listOf("Pea soup", "Pocket", "Backlight", "Paper"), DmgPalette.entries.map { it.title })
        assertEquals(DmgPalette.PEA_SOUP, DmgPalette.DEFAULT)
    }

    @Test
    fun headerColorFlag() {
        val rom = ByteArray(0x150)
        assertFalse(GameBoyHeader.isColor(rom))
        rom[0x143] = 0x80.toByte()
        assertTrue(GameBoyHeader.isColor(rom))
        rom[0x143] = 0xC0.toByte()
        assertTrue(GameBoyHeader.isColor(rom))
        assertFalse("too short to have a header", GameBoyHeader.isColor(ByteArray(0x100)))
    }

    @Test
    fun fruitFacts() {
        assertEquals(Fruit.OLIVE, Fruit.forExtension("gb"))
        assertEquals(Fruit.OLIVE, Fruit.forExtension("GBC"))
        assertEquals(9, Fruit.OLIVE.number)
        assertEquals("GB · GBC", Fruit.OLIVE.consoles)
        assertEquals(Fruit.MULBERRY, Fruit.forExtension("sfc"))
        assertEquals(Fruit.MULBERRY, Fruit.forExtension("SMC"))
        assertEquals(8, Fruit.MULBERRY.number)
        assertEquals("SNES", Fruit.MULBERRY.system)
        assertEquals("srm", Fruit.MULBERRY.saveExtension)
        assertEquals("sav", Fruit.STRAWBERRY.saveExtension)
        assertEquals(Fruit.STRAWBERRY, Fruit.forExtension("gba"))
        assertEquals(Fruit.CRABAPPLE, Fruit.forExtension("nes"))
        assertEquals(null, Fruit.forExtension("zip"))
    }

    @Test
    fun hiresAndInterlacedFramesLandInTheBaseRectangle() {
        for ((frame, logical) in listOf(
            (256 to 224) to (256 to 224),
            (512 to 224) to (256 to 224),
            (512 to 448) to (256 to 224),
            (256 to 448) to (256 to 224),
            (256 to 239) to (256 to 239),
            (512 to 478) to (256 to 239),
        )) {
            assertEquals("$frame", logical, snesVariable.logicalSize(frame.first, frame.second))
        }
    }

    @Test
    fun fixedDisplaysAreUntouched() {
        val gba = CoreDisplay(240, 160, 240, 160, 1, 1, false)
        assertEquals(240 to 160, gba.logicalSize(240, 160))
        assertEquals(1.0, gba.tvPar, 0.0)
    }

    @Test
    fun pixelAspect() {
        assertEquals(1.0, PixelAspect.SQUARE.par(snesVariable), 0.0)
        assertEquals(8.0 / 7.0, PixelAspect.TV.par(snesVariable), 1e-12)
        assertEquals(PixelAspect.SQUARE, PixelAspect.DEFAULT)
        assertEquals("4:3 · TV", PixelAspect.TV.title)
    }

    @Test
    fun displayFlagsAndClampedPar() {
        val d = CoreDisplay.from(intArrayOf(256, 224, 512, 478, 0, 0, 1))
        assertTrue(d.variableSize)
        assertEquals(1, d.tvParNum)
        assertEquals(1, d.tvParDen)
    }

    @Test
    fun inputMaskIsTheGbaBitOrder() {
        assertEquals(1, InputMask.A.raw)
        assertEquals(1 shl 3, InputMask.START.raw)
        assertEquals(1 shl 9, InputMask.L.raw)
        assertEquals(1 shl 10, InputMask.X.raw)
        assertEquals(1 shl 11, InputMask.Y.raw)
        val m = InputMask.A + InputMask.UP + InputMask.Y
        assertTrue(InputMask.UP in m)
        assertFalse(InputMask.B in m)
        assertEquals(InputMask.A + InputMask.Y, m - InputMask.UP)
    }

    @Test
    fun statusMapping() {
        assertEquals(CoreError.ROM, CoreError.of(2))
        assertEquals(CoreError.PANIC, CoreError.of(6))
        assertEquals(CoreError.UNKNOWN, CoreError.of(42))
        CoreError.check(0)
        try {
            CoreError.check(4)
            error("unreachable")
        } catch (e: CoreException) {
            assertEquals(CoreError.STATE, e.error)
        }
    }

    @Test
    fun fpsIsUnsigned() {
        val snes = CoreInfo(256, 224, 39_375_000, 655_171, 48_000, 2)
        assertEquals(60.0988, snes.fps, 1e-4)
    }
}
