package net.ethanaldrich.fruitbasket.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer

/**
 * Every core through the Kotlin `FruitCore` layer and JNI, on the device, against the free ROMs
 * in fruit-basket-ios/test-roms (copied into the test APK's assets by `copyTestRoms`). A port of
 * iOS `CoreTests.swift`; the golden hashes must equal rust/fbandroid/tests/golden.rs and the
 * iOS values.
 */
@RunWith(AndroidJUnit4::class)
class CoreTests {
    companion object {
        const val GBA_HELLO_FRAMES = 120
        const val GBA_HELLO_HASH = 0x62b7_6c0e_0223_a81cUL
        const val NES_ACCURACYCOIN_FRAMES = 120
        const val NES_ACCURACYCOIN_HASH = 0x16b5_b204_31f5_1a16UL
        const val GB_ACID2_FRAMES = 120
        const val GB_DMG_ACID2_HASH = 0x1dac_1c5c_9f6a_5e95UL
        const val GB_CGB_ACID2_HASH = 0x71a4_a863_fe5b_cde0UL
        const val SNES_INIDISP_FRAMES = 120
        const val SNES_INIDISP_HASH = 0xdea0_5beb_39c0_2aa9UL

        // Pear: pear's own golden (docs/ffi-v1.2.md). The ROM counts frames on the top screen,
        // so the frame count is part of it.
        const val NDS_HELLO_FRAMES = 60
        const val NDS_HELLO_HASH = 0xc3f6_e200_6a48_abcdUL
    }

    // The test APK's own assets (androidTest), not the app's.
    private fun rom(path: String): ByteArray =
        InstrumentationRegistry.getInstrumentation().context.assets.open("test-roms/$path").use { it.readBytes() }

    private fun run(core: FruitCore, frames: Int) = repeat(frames) { core.runFrame() }

    private fun hash(core: FruitCore): ULong = fnv1a64(core.framebuffer())

    private fun hex(h: ULong) = "got %016x".format(h.toLong())

    private fun <T : FruitCore> T.use(block: (T) -> Unit) = try { block(this) } finally { close() }

    @Test
    fun abiVersions() {
        assertEquals(1, GbaNative.abiVersion())
        assertEquals(1, NesNative.abiVersion())
        assertEquals(1, NativeBuild.abiVersion())
        assertEquals(0, GbaNative.abiMinor())
        assertEquals(0, NesNative.abiMinor())
        assertEquals(1, GbNative.abiVersion())
        assertEquals("Olive is a CORE-ABI v1.1 core", 1, GbNative.abiMinor())
        assertEquals(1, SnesNative.abiVersion())
        assertEquals(1, SnesNative.abiMinor())
        assertEquals(1, PearNative.abiVersion())
        assertEquals("Pear is a CORE-ABI v1.2 core", 2, PearNative.abiMinor())
        assertEquals(1, CoconutNative.abiVersion())
        assertEquals("Coconut is a CORE-ABI v1.3 core", 3, CoconutNative.abiMinor())
        assertEquals(1, KiwiNative.abiVersion())
        assertEquals("Kiwi was mapped against v1.3", 3, KiwiNative.abiMinor())
        assertEquals(1, CherryNative.abiVersion())
        assertEquals("Cherry was mapped against v1.3", 3, CherryNative.abiMinor())
        assertEquals(1, DurianNative.abiVersion())
        assertEquals("Durian is a CORE-ABI v1.4 core", 4, DurianNative.abiMinor())
        assertEquals(1, PlumNative.abiVersion())
        assertEquals("Plum takes the 4:3 flag from v1.3", 3, PlumNative.abiMinor())
        assertEquals(1, KumquatNative.abiVersion())
        assertEquals("Kumquat is a CORE-ABI v1.6 core", 6, KumquatNative.abiMinor())
        assertEquals(1, StarfruitNative.abiVersion())
        assertEquals("Starfruit is a CORE-ABI v1.5 core", 5, StarfruitNative.abiMinor())
        for (fruit in Fruit.entries) assertTrue(fruit.coreVersion, "+" in fruit.coreVersion)
    }

    @Test
    fun gbaHelloFramebufferHash() = GbaCore(rom("gba/hello.gba")).use { core ->
        assertEquals(240, core.info.width)
        assertEquals(160, core.info.height)
        assertEquals(48_000, core.info.sampleRate)
        run(core, GBA_HELLO_FRAMES)
        assertOpaque(core)
        assertEquals(hex(hash(core)), GBA_HELLO_HASH, hash(core))
    }

    @Test
    fun nesAccuracyCoinFramebufferHash() = NesCore(rom("nes/AccuracyCoin.nes")).use { core ->
        assertEquals(256, core.info.width)
        assertEquals(240, core.info.height)
        assertEquals(2, core.info.ports)
        run(core, NES_ACCURACYCOIN_FRAMES)
        assertOpaque(core)
        assertEquals(hex(hash(core)), NES_ACCURACYCOIN_HASH, hash(core))
    }

    /** Mulberry: the INIDISP test's fixed picture, at the base size, packed at 256 wide. */
    @Test
    fun snesInidispFramebufferHash() = MulberryCore(rom("snes/hdma-2100-glitch-2ch-0a.sfc")).use { core ->
        assertEquals(CoreInfo(256, 224, 39_375_000, 655_171, 48_000, 2), core.info)
        assertEquals(CoreDisplay(256, 224, 512, 478, 8, 7, true), core.display)
        assertEquals("", core.cartChip)
        run(core, SNES_INIDISP_FRAMES)
        assertEquals(256 to 224, core.frameSize)
        assertOpaque(core)
        assertEquals(hex(hash(core)), SNES_INIDISP_HASH, hash(core))
    }

    /** Pear: the stacked 256x384 frame of both DS screens, and the v1.2 screens. */
    @Test
    fun ndsHelloFramebufferHash() = PearCore(rom("nds/pear-hello.nds")).use { core ->
        assertEquals(CoreInfo(256, 384, 16_756_991, 280_095, 48_000, 1), core.info)
        assertEquals("fixed size, square pixels", CoreDisplay(256, 384, 256, 384, 1, 1, false), core.display)
        assertEquals(
            listOf(CoreScreen(0, 0, 256, 192, false), CoreScreen(0, 192, 256, 192, true)),
            core.screens,
        )
        assertEquals("a DS header doesn't give the save size", 0, core.sramSize)
        run(core, NDS_HELLO_FRAMES)
        assertEquals(256 to 384, core.frameSize)
        assertOpaque(core)
        assertEquals(hex(hash(core)), NDS_HELLO_HASH, hash(core))
    }

    /**
     * CORE-ABI test 3: about 48000 frames of audio per emulated second (±2%), measured after a
     * warm-up so a core's boot transient doesn't skew a short window.
     */
    @Test
    fun audioIs48kPerEmulatedSecond() {
        for (core in listOf(
            GbaCore(rom("gba/hello.gba")),
            NesCore(rom("nes/AccuracyCoin.nes")),
            MulberryCore(rom("snes/hdma-2100-glitch-2ch-0a.sfc")),
            PearCore(rom("nds/pear-hello.nds")),
            CoconutCore(rom("a26/coconut-hello.a26")),
            KiwiCore(rom("pce/kiwi-hello.pce")),
            CherryCore(rom("sms/cherry-hello.sms"), "cherry-hello.sms"),
            DurianCore(rom("neo/durian-hello.neo")),
            PlumCore(rom("md/plum-hello.md")),
            KumquatCore(rom("psp/kumquat-hello.pbp")),
            StarfruitCore(rom("n64/starfruit-hello.z64")),
        )) core.use {
            val warmUp = 10
            val frames = 120
            val buffer = ShortArray(1024 * 2)
            var total = 0
            for (i in 0 until warmUp + frames) {
                it.runFrame()
                while (true) {
                    val n = it.readAudio(buffer, 1024)
                    if (i >= warmUp) total += n
                    if (n < 1024) break
                }
            }
            val expected = 48_000.0 * frames / it.info.fps
            assertEquals("${it.fruit}", expected, total.toDouble(), expected * 0.02)
        }
    }

    /** CORE-ABI test 4, through Kotlin: save, run, hash; load, run, same hash. */
    @Test
    fun stateRoundTrip() {
        for (core in listOf(
            GbaCore(rom("gba/hello.gba")),
            NesCore(rom("nes/AccuracyCoin.nes")),
            OliveCore(rom("gb/cgb-acid2.gbc")),
            MulberryCore(rom("snes/hdma-2100-glitch-2ch-0a.sfc")),
            PearCore(rom("nds/pear-hello.nds")),
            CoconutCore(rom("a26/coconut-hello.a26")),
            KiwiCore(rom("pce/kiwi-hello.pce")),
            CherryCore(rom("sms/cherry-hello.sms"), "cherry-hello.sms"),
            DurianCore(rom("neo/durian-hello.neo")),
            PlumCore(rom("md/plum-hello.md")),
            KumquatCore(rom("psp/kumquat-hello.pbp")),
            StarfruitCore(rom("n64/starfruit-hello.z64")),
        )) core.use {
            run(it, 60)
            val state = it.saveState()
            assertTrue(state.isNotEmpty())
            run(it, 60)
            val first = hash(it)
            it.loadState(state)
            run(it, 60)
            assertEquals("${it.fruit}", first, hash(it))
        }
    }

    @Test
    fun foreignStateIsRejected() = GbaCore(rom("gba/hello.gba")).use { gba ->
        NesCore(rom("nes/AccuracyCoin.nes")).use { nes ->
            run(nes, 1)
            assertCoreError(CoreError.STATE) { gba.loadState(nes.saveState()) }
            assertCoreError(CoreError.STATE) { gba.loadState(ByteArray(64) { 0xA5.toByte() }) }
        }
    }

    @Test
    fun gbDmgAcid2FramebufferHash() = OliveCore(rom("gb/dmg-acid2.gb")).use { core ->
        assertEquals(CoreInfo(160, 144, 262_144, 4389, 48_000, 1), core.info)
        assertEquals(CoreDisplay(160, 144, 160, 144, 1, 1, false), core.display)
        assertFalse(core.isColor)
        run(core, GB_ACID2_FRAMES)
        assertOpaque(core)
        assertEquals(hex(hash(core)), GB_DMG_ACID2_HASH, hash(core))
    }

    @Test
    fun gbCgbAcid2FramebufferHash() = OliveCore(rom("gb/cgb-acid2.gbc")).use { core ->
        assertTrue(core.isColor)
        run(core, GB_ACID2_FRAMES)
        assertOpaque(core)
        assertEquals(hex(hash(core)), GB_CGB_ACID2_HASH, hash(core))
    }

    /** v1.1 fb_gb_set_dmg_palette: Paper repaints a monochrome game in exactly its four shades. */
    @Test
    fun gbPaletteRepaintsAMonochromeGame() = OliveCore(rom("gb/dmg-acid2.gb")).use { core ->
        run(core, GB_ACID2_FRAMES)
        val before = hash(core)
        core.setPalette(DmgPalette.PAPER)
        core.runFrame()
        assertNotEquals(before, hash(core))
        val shades = DmgPalette.PAPER.shades.toSet()
        val px = core.framebuffer()
        var i = 0
        while (i < px.limit()) {
            val rgb = (px.get(i).toInt() and 0xFF shl 16) or (px.get(i + 1).toInt() and 0xFF shl 8) or
                (px.get(i + 2).toInt() and 0xFF)
            assertTrue("pixel %06x isn't a Paper shade".format(rgb), rgb in shades)
            i += 4
        }
    }

    @Test
    fun garbageRomIsRefused() {
        val garbage = ByteArray(4096)
        assertCoreError(CoreError.ROM) { GbaCore(garbage) }
        assertCoreError(CoreError.ROM) { NesCore(garbage) }
        assertCoreError(null) { OliveCore(ByteArray(0)) }
        assertCoreError(CoreError.ROM) { MulberryCore(garbage) }
        assertCoreError(null) { GbaCore(ByteArray(0)) }
        // pear v0.2.0 checks the header, so the same 4096 zero bytes are refused.
        assertCoreError(CoreError.ROM) { PearCore(garbage) }
        // So does Coconut: their reset vector $0000 points outside the cartridge.
        assertCoreError(CoreError.ROM) { CoconutCore(garbage) }
        // And Kiwi: 4096 bytes aren't a whole 8 KB bank.
        assertCoreError(CoreError.ROM) { KiwiCore(garbage) }
        // And Cherry: under 8 KB.
        assertCoreError(CoreError.ROM) { CherryCore(garbage) }
        // And Durian: not a .neo.
        assertCoreError(CoreError.ROM) { DurianCore(garbage) }
        // And Plum: no SEGA header.
        assertCoreError(CoreError.ROM) { PlumCore(garbage) }
        // And Kumquat: neither a PBP nor an ELF.
        assertCoreError(CoreError.ROM) { KumquatCore(garbage) }
        // And Starfruit: no byte-order mark in the first word.
        assertCoreError(CoreError.ROM) { StarfruitCore(garbage) }
    }

    /** NULL handles through JNI are harmless (CORE-ABI: every function accepts NULL). */
    @Test
    fun nullHandleIsHarmless() {
        val ints = IntArray(7)
        for (n in listOf(GbaNative, NesNative, GbNative, SnesNative, PearNative, CoconutNative, KiwiNative, CherryNative, DurianNative, PlumNative, KumquatNative, StarfruitNative)) {
            assertEquals(CoreError.ARGUMENT.status, n.runFrame(0))
            assertEquals(0, n.sramSize(0))
            assertEquals(0, n.sramRead(0).size)
            assertEquals(0, n.copyFramebuffer(0, ByteBuffer.allocateDirect(16)))
            n.frameSize(0, ints)
            n.destroy(0)
        }
        assertEquals("", SnesNative.cartChip(0))
        assertFalse(GbNative.isColor(0))
        val screens = IntArray(21) { 7 }
        PearNative.screens(0, screens)
        assertEquals(0, screens[0])
        PearNative.setTouch(0, true, 0, 0)
        PearNative.setLid(0, true)
        CoconutNative.setAxes(0, 0, shortArrayOf(1, 2, 3, 4))
        KiwiNative.setRegion(0, false)
        KiwiNative.setSixButton(0, true)
    }

    private fun assertOpaque(core: FruitCore) {
        val px = core.framebuffer()
        val (w, h) = core.frameSize
        assertEquals(w * h * 4, px.limit())
        var i = 3
        while (i < px.limit()) {
            if (px.get(i) != 0xFF.toByte()) fail("alpha at byte $i")
            i += 4
        }
    }

    /** Throws a [CoreException] with `error`, or any `CoreException` when `error` is null. */
    private fun assertCoreError(error: CoreError?, block: () -> Unit) {
        try {
            block()
        } catch (e: CoreException) {
            if (error != null) assertEquals(error, e.error)
            return
        }
        fail("expected CoreException ${error ?: ""}")
    }
}

/** FNV-1a 64 over the buffer's remaining bytes, the same as golden.rs and CoreTests.swift. */
fun fnv1a64(buf: ByteBuffer): ULong {
    var h = 0xcbf2_9ce4_8422_2325UL
    for (i in buf.position() until buf.limit()) {
        h = (h xor (buf.get(i).toULong() and 0xFFUL)) * 0x0000_0100_0000_01b3UL
    }
    return h
}
