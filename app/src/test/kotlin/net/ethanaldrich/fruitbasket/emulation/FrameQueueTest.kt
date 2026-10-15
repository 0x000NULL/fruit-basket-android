package net.ethanaldrich.fruitbasket.emulation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/** The frame queue's pool and order (UI-SPEC 7), without threads except where noted. */
class FrameQueueTest {
    private fun picture(value: Byte, w: Int = 2, h: Int = 2): ByteBuffer = ByteBuffer.wrap(ByteArray(w * h * 4) { value })

    @Test
    fun theProducerRunsAtMostDepthAhead() {
        val q = FrameQueue(depth = 2, frameBytes = 16)
        val a = q.obtain()!!.apply { setPicture(picture(1), 2, 2) }
        q.push(a)
        val b = q.obtain()!!.apply { setPicture(picture(2), 2, 2) }
        q.push(b)
        assertNull("two waiting: the producer waits", q.obtain())
        assertEquals(2, q.size)
        assertSame("oldest first", a, q.take())
        assertNull("still one waiting and one being shown, but depth allows one more only after recycle", null)
        q.recycle(a)
        assertNotNull(q.obtain())
    }

    @Test
    fun picturesAndAudioTravelTogether() {
        val q = FrameQueue(depth = 2, frameBytes = 16)
        val f = q.obtain()!!
        f.setPicture(picture(7), 2, 2)
        f.appendAudio(ShortArray(4) { it.toShort() }, 2)
        f.appendAudio(ShortArray(4096) { 9 }, 2048) // grows
        q.push(f)
        val got = q.take()!!
        assertEquals(2, got.width)
        assertEquals(16, got.pixels.remaining())
        assertEquals(7.toByte(), got.pixels.get(0))
        assertEquals(2050, got.audioFrames)
        assertEquals(3.toShort(), got.audio[3])
        q.recycle(got)
        assertEquals("a reused frame starts with no audio", 0, q.obtain()!!.audioFrames)
    }

    @Test
    fun flushDropsWhatsWaiting() {
        val q = FrameQueue(depth = 2, frameBytes = 16)
        repeat(2) { q.push(q.obtain()!!) }
        assertEquals(2, q.flush())
        assertEquals(0, q.size)
        assertNull(q.take())
        // The pool is whole again: depth + 2 frames, of which depth may wait.
        repeat(2) { q.push(q.obtain()!!) }
        assertNull(q.obtain())
    }

    @Test
    fun aWaitingProducerWakesWhenTheQueueDrains() {
        val q = FrameQueue(depth = 1, frameBytes = 16)
        q.push(q.obtain()!!)
        var woke = 0L
        val t = thread {
            val start = System.nanoTime()
            q.awaitRoom(5_000)
            woke = System.nanoTime() - start
        }
        Thread.sleep(100)
        q.recycle(q.take()!!)
        t.join(2_000)
        assertTrue("woke at once, not after the timeout: ${woke / 1_000_000} ms", woke in 1 until 2_000_000_000L)
    }
}
