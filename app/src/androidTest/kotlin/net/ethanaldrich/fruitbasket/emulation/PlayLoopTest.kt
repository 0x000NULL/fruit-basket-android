package net.ethanaldrich.fruitbasket.emulation

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.fnv1a64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The A2 play loop on the device: a [PlaySession] on hello.gba runs paced by the loop thread's
 * Choreographer, publishes frames, feeds the audio ring and takes jobs, and pauses for real.
 */
@RunWith(AndroidJUnit4::class)
class PlayLoopTest {
    private val ctx = InstrumentationRegistry.getInstrumentation()

    private fun rom(path: String) = ctx.context.assets.open("test-roms/$path").use { it.readBytes() }

    private fun session(): PlaySession {
        val save = File(ctx.targetContext.cacheDir, "playloop-test.sav").apply { delete() }
        return PlaySession(Fruit.STRAWBERRY, "hello", rom("gba/hello.gba"), save)
    }

    @Test
    fun runsAtTheCoreRateAndPublishesThePicture() {
        val s = session()
        s.start()
        try {
            Thread.sleep(500) // warm-up: the first vsyncs, JIT
            assertTrue("jobs run on the loop thread", s.loop.performSync { })
            // Count published frames through the FrameStore's generation over ~2 s.
            var gen = s.loop.frames.read(0) { _, _, _ -> }
            val start = gen
            val t0 = System.nanoTime()
            Thread.sleep(2000)
            gen = s.loop.frames.read(gen) { px, w, h ->
                assertEquals(240, w)
                assertEquals(160, h)
                assertEquals(240 * 160 * 4, px.remaining())
            }
            val seconds = (System.nanoTime() - t0) / 1e9
            val rate = (gen - start) / seconds
            // A publish per vsync tick that ran a frame: ~59.7/s on a 60 Hz display. The AVD's
            // vsync is software, so allow a wide band; the point is "paced", not "free-running".
            assertTrue("published $rate frames/s", rate in 40.0..70.0)
        } finally {
            s.stop()
        }
    }

    @Test
    fun pausingStopsTheGameAndTheGoldenPictureIsShown() {
        val s = session()
        s.start()
        try {
            Thread.sleep(3000) // past the 120 frames of the golden
            s.paused = true
            Thread.sleep(200)
            val g1 = s.loop.frames.read(0) { _, _, _ -> }
            Thread.sleep(500)
            val g2 = s.loop.frames.read(0) { _, _, _ -> }
            assertEquals("no frames while paused", g1, g2)
            // hello.gba's picture is static after boot: the golden hash, through the store.
            var hash = 0UL
            s.loop.frames.read(0) { px, _, _ -> hash = fnv1a64(px) }
            assertEquals(0x62b7_6c0e_0223_a81cUL, hash)
        } finally {
            s.stop()
        }
    }

    @Test
    fun stopIsCleanAndTheCoreIsReleased() {
        val s = session()
        s.start()
        Thread.sleep(300)
        s.stop()
        assertFalse("the loop thread is gone", s.loop.performSync { })
    }
}
